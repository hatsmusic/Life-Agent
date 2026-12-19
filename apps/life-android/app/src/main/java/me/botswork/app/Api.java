package me.botswork.app;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;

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
 * Auth contract:
 *   POST /api/app/login {email,password,deviceId,deviceName}
 *     -> {ok,token,expiresAt,csrfToken,user{id,email,displayName}}
 *        + Set-Cookie session
 *   POST /api/app/refresh (Bearer) -> {token,expiresAt,csrfToken,
 *        user} + Set-Cookie; the old token dies immediately
 *   POST /api/auth/qr/scan {ticket} (Bearer) -> browser/device info
 *   POST /api/auth/qr/confirm {ticket,approve} (Bearer)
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
        // Raw Set-Cookie headers, attributes intact (2.0.24: the
        // old code kept only name=value and dropped Max-Age /
        // HttpOnly / SameSite / Domain, and ignored deletions).
        public java.util.List<String> rawSetCookies =
                new ArrayList<String>();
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
        return open(ctx, url, 15000, 30000, 8000);
    }

    private static HttpURLConnection open(Context ctx, String url,
            int connectMs, int readMs, long proxyWaitMs) throws Exception {
        return open(ctx, url, connectMs, readMs, proxyWaitMs, false);
    }

    /**
     * The request may have reached the server but no usable
     * answer came back (read timeout / connection drop after
     * sending). For refresh this is the dangerous case: the
     * server may already have rotated the token, so the old
     * token must never be presented again.
     */
    public static final class UncertainException extends Exception {
        public UncertainException(Throwable cause) { super(cause); }
    }

    private static HttpURLConnection open(Context ctx, String url,
            int connectMs, int readMs, long proxyWaitMs,
            boolean forceBearer) throws Exception {
        ProxyManager.awaitReady(ctx, proxyWaitMs);
        HttpURLConnection c = (HttpURLConnection) new URL(url)
                .openConnection(ProxyManager.httpProxy(ctx));
        c.setConnectTimeout(connectMs);
        c.setReadTimeout(readMs);
        c.setInstanceFollowRedirects(false);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        // Cookie/Bearer attach at send time (attachAuth), not
        // here: a connection opened before a refresh rotation
        // but sent after it would otherwise present the rotated
        // old token. forceBearer is carried by the caller.
        return c;
    }

    /**
     * Attach the freshest cookie + Bearer right before sending.
     * While a refresh rotation is in flight, other requests ride
     * the cookie only: presenting the about-to-die token after
     * rotation reads as token reuse server-side (family
     * revocation). The refresh call itself forces it.
     */
    private static void attachAuth(Context ctx, HttpURLConnection c,
            boolean forceBearer) {
        String cookie = liveCookieHeader(ctx);
        if (cookie.length() > 0) c.setRequestProperty("Cookie", cookie);
        String token = SessionStore.token(ctx);
        if (token.length() > 0
                && (forceBearer || !SessionRefresher.inFlight())) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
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

    /** Cookie header with attribute-expired pairs filtered out. */
    public static String liveCookieHeader(Context ctx) {
        LinkedHashMap<String, String> pairs =
                SessionStore.parsePairs(SessionStore.cookie(ctx));
        JSONObject attrs = parseAttrs(SessionStore.cookieAttrs(ctx));
        long now = System.currentTimeMillis();
        java.util.Iterator<Map.Entry<String, String>> it =
                pairs.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, String> e = it.next();
            JSONObject a = attrs.optJSONObject(e.getKey());
            if (a != null) {
                long exp = a.optLong("expiresAtMs", 0);
                if (exp > 0 && exp <= now) it.remove();
            }
        }
        return SessionStore.joinPairs(pairs);
    }

    public static JSONObject parseAttrs(String json) {
        if (json == null || json.length() == 0) return new JSONObject();
        try { return new JSONObject(json); } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void collectSetCookie(HttpURLConnection c, Result r) {
        StringBuilder sb = new StringBuilder();
        Map<String, List<String>> headers = c.getHeaderFields();
        if (headers == null) return;
        for (Map.Entry<String, List<String>> e : headers.entrySet()) {
            if (e.getKey() == null
                    || !"Set-Cookie".equalsIgnoreCase(e.getKey())) continue;
            for (String v : e.getValue()) {
                if (v == null || v.trim().length() == 0) continue;
                r.rawSetCookies.add(v);
                String pair = v.split(";", 2)[0].trim();
                int eq = pair.indexOf('=');
                if (eq <= 0 || eq == pair.length() - 1) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(pair);
            }
        }
        r.setCookie = sb.toString();
    }

    private static long parseCookieExpires(String v) {
        String[] patterns = {
            "EEE, dd MMM yyyy HH:mm:ss zzz",
            "EEE, dd-MMM-yyyy HH:mm:ss zzz",
            "EEE MMM dd HH:mm:ss yyyy"};
        for (String pat : patterns) {
            try {
                java.text.SimpleDateFormat f =
                        new java.text.SimpleDateFormat(pat,
                                java.util.Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                return f.parse(v.trim()).getTime();
            } catch (Exception ignored) {}
        }
        return 0;
    }

    /**
     * Merge raw Set-Cookie headers into a base pair string +
     * attributes JSON. Deletion instructions (empty value,
     * Max-Age<=0, past Expires) remove the pair and its
     * attributes. Returns {pairs, attrsJson}.
     */
    public static String[] mergedCookieState(String basePairs,
            String baseAttrsJson, List<String> rawSetCookies) {
        LinkedHashMap<String, String> pairs =
                SessionStore.parsePairs(basePairs);
        JSONObject attrs = parseAttrs(baseAttrsJson);
        long now = System.currentTimeMillis();
        if (rawSetCookies != null) {
            for (String raw : rawSetCookies) {
                if (raw == null) continue;
                String[] parts = raw.split(";");
                if (parts.length == 0) continue;
                String pair = parts[0].trim();
                int eq = pair.indexOf('=');
                if (eq <= 0) continue;
                String name = pair.substring(0, eq).trim();
                String value = pair.substring(eq + 1).trim();
                JSONObject a = new JSONObject();
                long expiresAtMs = 0;
                boolean delete = value.length() == 0;
                try {
                    // No Domain attribute = host-only cookie;
                    // preserve that instead of widening scope.
                    a.put("domain", "");
                    a.put("path", "/");
                    a.put("secure", true);
                    for (int i = 1; i < parts.length; i++) {
                        String at = parts[i].trim();
                        int aeq = at.indexOf('=');
                        String k = (aeq > 0 ? at.substring(0, aeq)
                                : at).trim().toLowerCase(java.util.Locale.US);
                        String av = aeq > 0
                                ? at.substring(aeq + 1).trim() : "";
                        if ("domain".equals(k) && av.length() > 0) {
                            a.put("domain", av.startsWith(".") ? av : "." + av);
                        } else if ("path".equals(k) && av.length() > 0) {
                            a.put("path", av);
                        } else if ("secure".equals(k)) {
                            a.put("secure", true);
                        } else if ("httponly".equals(k)) {
                            a.put("httpOnly", true);
                        } else if ("samesite".equals(k) && av.length() > 0) {
                            a.put("sameSite", av);
                        } else if ("max-age".equals(k)) {
                            try {
                                long ma = Long.parseLong(av);
                                if (ma <= 0) delete = true;
                                else expiresAtMs = now + ma * 1000L;
                            } catch (Exception ignored) {}
                        } else if ("expires".equals(k)) {
                            long ex = parseCookieExpires(av);
                            if (ex > 0) {
                                if (ex <= now) delete = true;
                                else if (expiresAtMs == 0) expiresAtMs = ex;
                            }
                        }
                    }
                    if (expiresAtMs > 0) a.put("expiresAtMs", expiresAtMs);
                } catch (Exception ignored) {}
                if (delete) {
                    pairs.remove(name);
                    attrs.remove(name);
                } else {
                    pairs.put(name, value);
                    try { attrs.put(name, a); } catch (Exception ignored) {}
                }
            }
        }
        return new String[]{SessionStore.joinPairs(pairs), attrs.toString()};
    }

    /** Merge fresh Set-Cookie headers into the stored cookie state. */
    private static void absorbCookies(Context ctx, Result r) {
        if (r.rawSetCookies.isEmpty()) return;
        String[] merged = mergedCookieState(SessionStore.cookie(ctx),
                SessionStore.cookieAttrs(ctx), r.rawSetCookies);
        SessionStore.updateCookie(ctx, merged[0], merged[1]);
    }

    private static Result finish(Context ctx, HttpURLConnection c) throws Exception {
        return finish(ctx, c, true);
    }

    private static Result finish(Context ctx, HttpURLConnection c,
                                 boolean absorb) throws Exception {
        Result r = new Result();
        r.status = c.getResponseCode();
        collectSetCookie(c, r);
        InputStream in = r.status >= 400 ? c.getErrorStream() : c.getInputStream();
        try { r.text = readAll(in); } catch (Exception ignored) { r.text = ""; }
        if (r.text.trim().startsWith("{")) {
            try { r.json = new JSONObject(r.text); } catch (Exception ignored) {}
        }
        if (absorb) absorbCookies(ctx, r);
        return r;
    }

    /** Plain JSON request (no CSRF). Used for /api/app/* contract. */
    public static Result request(Context ctx, String method, String path, JSONObject body) throws Exception {
        return request(ctx, method, path, body, true, 15000, 30000);
    }

    /**
     * Variant for login/refresh: absorb=false keeps Set-Cookie
     * out of the store until the caller saves token+cookie
     * atomically (absorbing first would leave new cookie + old,
     * already-invalidated token if the process died in between).
     */
    public static Result request(Context ctx, String method, String path,
            JSONObject body, boolean absorb,
            int connectMs, int readMs) throws Exception {
        boolean forceBearer = "/api/app/refresh".equals(path);
        HttpURLConnection c = open(ctx, BASE + path, connectMs, readMs,
                Math.min(8000, connectMs), forceBearer);
        c.setRequestMethod(method);
        attachAuth(ctx, c, forceBearer);
        boolean sent = false;
        try {
            if (body != null) {
                byte[] bytes = body.toString().getBytes("UTF-8");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setFixedLengthStreamingMode(bytes.length);
                // From here the request may reach the server:
                // failures are uncertain, not "never sent".
                sent = true;
                OutputStream os = c.getOutputStream();
                os.write(bytes);
                os.close();
            } else {
                sent = true;
            }
            return finish(ctx, c, absorb);
        } catch (Exception e) {
            if (sent && !definitelyNotSent(e)) {
                throw new UncertainException(e);
            }
            throw e;
        }
    }

    /**
     * Connect-phase failures prove the request never reached the
     * server (offline / DNS / proxy down / connect timeout), so a
     * refresh token presented in it is still safe to present
     * again. Read-phase timeouts prove nothing.
     */
    private static boolean definitelyNotSent(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof java.net.ConnectException
                    || t instanceof java.net.UnknownHostException
                    || t instanceof java.net.NoRouteToHostException) {
                return true;
            }
            if (t instanceof java.net.SocketTimeoutException) {
                String m = t.getMessage();
                if (m != null && m.contains("failed to connect")) {
                    return true;
                }
            }
        }
        return false;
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
        attachAuth(ctx, c, false);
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
        attachAuth(ctx, c, false);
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
        attachAuth(ctx, c, false);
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

    /** Adopt the csrfToken returned by login/refresh, when given. */
    public static void setCsrf(String v) {
        if (v != null && v.length() > 0) csrf = v;
    }

    /** Ensure the native bot exists server-side (idempotent). */
    public static void ensureBot(Context ctx) throws Exception {
        JSONObject body = new JSONObject();
        body.put("localBotId", LOCAL_BOT_ID);
        body.put("name", "Life");
        Result r = hosted(ctx, "POST", "/agent/hosted/bots/ensure", body);
        if (!r.ok()) throw new ApiException(r.status, r.errorCode(), r.message());
    }
}
