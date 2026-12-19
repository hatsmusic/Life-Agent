package me.botswork.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Map;

/**
 * Native HTTP client for botswork.me.
 *
 * Auth contract (server, parallel batch):
 *   POST /api/app/login {email,password,deviceId,deviceName}
 *     -> {ok,token,expiresAt,user{id,email,displayName}} + Set-Cookie session
 *   GET  /api/app/me
 *   POST /api/app/logout
 * Hosted chat APIs (existing): /agent/hosted/* with the session
 * cookie + site CSRF token (header X-CSRF-Token, refreshed from
 * GET /agent/hosted/csrf). The app token also rides as
 * Authorization: Bearer so either server-side check passes.
 *
 * Every connection goes through the in-app proxy when enabled
 * (ProxyManager.httpProxy), same as WebView traffic.
 */
public final class Api {
    public static final String BASE = AppConfig.BASE_URL;
    public static final String LOCAL_BOT_ID = "mlfai-main";
    private static final String TAG = "Api";
    private static volatile String csrf = "";

    private Api() {}

    public static final class Result {
        public int status;
        public JSONObject json;      // parsed body when JSON
        public String text = "";     // raw body
        public String setCookie = ""; // merged "name=value; ..." from Set-Cookie
        public boolean ok() { return status >= 200 && status < 300; }
        public String errorCode() {
            return json == null ? "" : json.optString("error", "");
        }
        public String message() {
            if (json != null) {
                String m = json.optString("message", "");
                if (m.length() > 0) return m;
                m = json.optString("error", "");
                if (m.length() > 0) return m;
            }
            return "请求失败（" + status + "）";
        }
    }

    public static final class ApiException extends Exception {
        public final int status;
        public final String code;
        public ApiException(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code == null ? "" : code;
        }
    }

    private static HttpURLConnection open(Context ctx, String url) throws Exception {
        ProxyManager.awaitReady(ctx, 8000);
        HttpURLConnection c = (HttpURLConnection) new URL(url)
                .openConnection(ProxyManager.httpProxy(ctx));
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        String cookie = SessionStore.cookie(ctx);
        if (cookie.length() > 0) c.setRequestProperty("Cookie", cookie);
        String token = SessionStore.token(ctx);
        if (token.length() > 0) c.setRequestProperty("Authorization", "Bearer " + token);
        return c;
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static String collectSetCookie(HttpURLConnection c) {
        StringBuilder sb = new StringBuilder();
        Map<String, List<String>> headers = c.getHeaderFields();
        if (headers == null) return "";
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String v : e.getValue()) {
                if (v == null) continue;
                String pair = v.split(";", 2)[0].trim();
                if (pair.length() == 0 || pair.endsWith("=")) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(pair);
            }
        }
        return sb.toString();
    }

    /** Merge fresh Set-Cookie pairs into the stored cookie string. */
    private static void absorbCookies(Context ctx, Result r) {
        if (r.setCookie.length() == 0) return;
        java.util.LinkedHashMap<String, String> map = new java.util.LinkedHashMap<String, String>();
        for (String src : new String[]{SessionStore.cookie(ctx), r.setCookie}) {
            for (String part : src.split(";")) {
                String p = part.trim();
                int eq = p.indexOf('=');
                if (eq > 0) map.put(p.substring(0, eq), p.substring(eq + 1));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        SessionStore.updateCookie(ctx, sb.toString());
    }

    private static Result finish(Context ctx, HttpURLConnection c) throws Exception {
        Result r = new Result();
        r.status = c.getResponseCode();
        r.setCookie = collectSetCookie(c);
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        try { r.text = readAll(in); } catch (Exception ignored) { r.text = ""; }
        if (r.text.trim().startsWith("{")) {
            try { r.json = new JSONObject(r.text); } catch (Exception ignored) {}
        }
        absorbCookies(ctx, r);
        return r;
    }

    /** Plain JSON request (no CSRF). Used for /api/app/* contract. */
    public static Result request(Context ctx, String method, String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(ctx, BASE + path);
        c.setRequestMethod(method);
        if (body != null) {
            byte[] bytes = body.toString().getBytes("UTF-8");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = c.getOutputStream();
            os.write(bytes);
            os.close();
        }
        return finish(ctx, c);
    }

    private static String fetchCsrf(Context ctx) {
        try {
            Result r = request(ctx, "GET", "/agent/hosted/csrf", null);
            if (r.ok() && r.json != null) {
                csrf = r.json.optString("csrf", "");
            }
        } catch (Exception e) {
            Log.w(TAG, "csrf fetch failed: " + e.getMessage());
        }
        return csrf;
    }

    /**
     * Hosted gateway request with CSRF header; on a 403 csrf refusal
     * the token is refreshed once and the request retried (same
     * behaviour as the web client).
     */
    public static Result hosted(Context ctx, String method, String path, JSONObject body) throws Exception {
        boolean mutating = !"GET".equals(method);
        if (mutating && csrf.length() == 0) fetchCsrf(ctx);
        Result r = hostedOnce(ctx, method, path, body);
        if (mutating && r.status == 403 && "csrf".equals(r.errorCode())) {
            csrf = "";
            fetchCsrf(ctx);
            r = hostedOnce(ctx, method, path, body);
        }
        return r;
    }

    private static Result hostedOnce(Context ctx, String method, String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(ctx, BASE + path);
        c.setRequestMethod(method);
        if (!"GET".equals(method) && csrf.length() > 0) {
            c.setRequestProperty("X-CSRF-Token", csrf);
        }
        if (body != null) {
            byte[] bytes = body.toString().getBytes("UTF-8");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = c.getOutputStream();
            os.write(bytes);
            os.close();
        }
        return finish(ctx, c);
    }

    /** Raw-bytes upload: POST /agent/hosted/uploads?bot=mlfai-main */
    public static Result upload(Context ctx, String fileName, String mime, byte[] bytes) throws Exception {
        if (csrf.length() == 0) fetchCsrf(ctx);
        Result r = uploadOnce(ctx, fileName, mime, bytes);
        if (r.status == 403 && "csrf".equals(r.errorCode())) {
            csrf = "";
            fetchCsrf(ctx);
            r = uploadOnce(ctx, fileName, mime, bytes);
        }
        return r;
    }

    private static Result uploadOnce(Context ctx, String fileName, String mime, byte[] bytes) throws Exception {
        String path = "/agent/hosted/uploads?bot=" + URLEncoder.encode(LOCAL_BOT_ID, "UTF-8");
        HttpURLConnection c = open(ctx, BASE + path);
        c.setReadTimeout(120000);
        c.setRequestMethod("POST");
        if (csrf.length() > 0) c.setRequestProperty("X-CSRF-Token", csrf);
        c.setRequestProperty("x-file-name", URLEncoder.encode(fileName, "UTF-8"));
        c.setRequestProperty("Content-Type", mime == null || mime.length() == 0
                ? "application/octet-stream" : mime);
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(bytes.length);
        OutputStream os = c.getOutputStream();
        os.write(bytes);
        os.close();
        return finish(ctx, c);
    }

    public interface EventSink {
        /** Return false to stop reading. */
        boolean onEvent(JSONObject ev);
    }

    /**
     * SSE: GET /agent/hosted/sessions/{id}/events[?fromSeq=n].
     * Blocks until the stream closes, a terminal event arrives, or
     * the sink returns false. Returns the last seq seen.
     * Throws ApiException on a non-200 (non-5xx) refusal.
     */
    public static long streamEvents(Context ctx, String sessionId, long fromSeq,
                                    EventSink sink) throws Exception {
        String path = "/agent/hosted/sessions/" + URLEncoder.encode(sessionId, "UTF-8")
                + "/events" + (fromSeq > 0 ? "?fromSeq=" + fromSeq : "");
        HttpURLConnection c = open(ctx, BASE + path);
        c.setRequestMethod("GET");
        c.setRequestProperty("Accept", "text/event-stream");
        c.setReadTimeout(90000); // framework heartbeats every ~15s
        int status = c.getResponseCode();
        if (status != 200) {
            String text = "";
            try { text = readAll(c.getErrorStream()); } catch (Exception ignored) {}
            String code = "", msg = "事件流连接失败（" + status + "）";
            try {
                JSONObject j = new JSONObject(text);
                code = j.optString("error", "");
                if (j.optString("message", "").length() > 0) msg = j.optString("message");
            } catch (Exception ignored) {}
            throw new ApiException(status, code, msg);
        }
        long lastSeq = fromSeq;
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(c.getInputStream(), "UTF-8"));
        StringBuilder data = new StringBuilder();
        try {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.length() == 0) {
                    if (data.length() > 0) {
                        JSONObject ev = null;
                        try { ev = new JSONObject(data.toString()); } catch (Exception ignored) {}
                        data.setLength(0);
                        if (ev != null) {
                            long seq = ev.optLong("seq", 0);
                            if (seq > lastSeq) lastSeq = seq;
                            boolean keep = sink.onEvent(ev);
                            String type = ev.optString("type", "");
                            if (!keep || "RUN_FINISHED".equals(type) || "RUN_ERROR".equals(type)) {
                                return lastSeq;
                            }
                        }
                    }
                } else if (line.startsWith("data:")) {
                    if (data.length() > 0) data.append('\n');
                    data.append(line.substring(5).trim());
                }
                // ':' heartbeat comments and other fields are ignored.
            }
            // Unterminated tail block (gateway flush) still counts.
            if (data.length() > 0) {
                try {
                    JSONObject ev = new JSONObject(data.toString());
                    long seq = ev.optLong("seq", 0);
                    if (seq > lastSeq) lastSeq = seq;
                    sink.onEvent(ev);
                } catch (Exception ignored) {}
            }
        } finally {
            try { reader.close(); } catch (Exception ignored) {}
            c.disconnect();
        }
        return lastSeq;
    }

    public static void resetCsrf() { csrf = ""; }

    /** Ensure the native bot exists server-side (idempotent). */
    public static void ensureBot(Context ctx) throws Exception {
        JSONObject body = new JSONObject();
        body.put("localBotId", LOCAL_BOT_ID);
        body.put("name", "Life");
        Result r = hosted(ctx, "POST", "/agent/hosted/bots/ensure", body);
        if (!r.ok()) throw new ApiException(r.status, r.errorCode(), r.message());
    }
}
