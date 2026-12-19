package me.botswork.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Native login session storage. Token + session cookie (+ cookie
 * attributes) are encrypted with the same AndroidKeyStore AES-GCM
 * scheme as proxy credentials (ProxyManager.encrypt/decrypt).
 * deviceId is a stable random UUID.
 *
 * 2.0.24 persistent-session rules:
 *  - logged in means token AND a non-empty bw_session cookie AND
 *    not past expiresAt (the old OR check let half-dead sessions
 *    into the main UI as zombies);
 *  - save/clear commit() synchronously, so a kill right after
 *    login/logout cannot resurrect or lose the session;
 *  - encryption failure never falls back to plaintext: save()
 *    returns false and the caller sends the user to re-login;
 *  - legacy "plain:" values are migrated to encrypted on sight;
 *  - clear() keeps device_id, the email prefill and local chat
 *    metadata; proxy profiles live in their own prefs and are
 *    never touched here.
 */
public final class SessionStore {
    private static final String PREFS = "native_session";

    private SessionStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static String deviceId(Context ctx) {
        String id = prefs(ctx).getString("device_id", "");
        if (id == null || id.length() == 0) {
            id = UUID.randomUUID().toString();
            prefs(ctx).edit().putString("device_id", id).commit();
        }
        return id;
    }

    public static String deviceName() {
        String m = Build.MODEL == null ? "" : Build.MODEL.trim();
        return m.length() > 0 ? m : "Android";
    }

    /**
     * Atomically persist a fresh session (login or refresh).
     * Returns false when encryption failed or the commit failed;
     * nothing is written in that case (never plaintext).
     * cookieAttrsJson may be null to keep the stored attributes.
     */
    public static boolean save(Context ctx, String token, String cookie,
                               String cookieAttrsJson,
                               String userId, String email,
                               String displayName, long expiresAtMs) {
        String encToken = ProxyManager.encrypt(token == null ? "" : token);
        String encCookie = ProxyManager.encrypt(cookie == null ? "" : cookie);
        if ((token != null && token.length() > 0 && encToken.length() == 0)
                || (cookie != null && cookie.length() > 0
                    && encCookie.length() == 0)) {
            return false;
        }
        SharedPreferences.Editor e = prefs(ctx).edit()
                .putString("token", encToken)
                .putString("cookie", encCookie)
                .putString("user_id", userId == null ? "" : userId)
                .putString("email", email == null ? "" : email)
                .putString("display_name",
                        displayName == null ? "" : displayName)
                .putLong("expires_at", expiresAtMs)
                // Fresh session (login or rotation) landed: any
                // rotation-pending marker for the old token is
                // resolved in this same commit, and the save time
                // throttles an immediate redundant re-rotation.
                .remove("rotation_pending")
                .putLong("last_session_saved_at",
                        System.currentTimeMillis());
        if (cookieAttrsJson != null) {
            String encAttrs = ProxyManager.encrypt(cookieAttrsJson);
            if (cookieAttrsJson.length() > 0 && encAttrs.length() == 0) {
                return false;
            }
            e.putString("cookie_attrs", encAttrs);
        }
        return e.commit();
    }

    /** Back-compat wrapper (keeps stored cookie attributes). */
    public static boolean save(Context ctx, String token, String cookie,
                               String userId, String email,
                               String displayName, long expiresAtMs) {
        return save(ctx, token, cookie, null, userId, email,
                displayName, expiresAtMs);
    }

    /**
     * Update only the cookie pair string (+ attributes when given).
     * Used by web-cookie sync-back and Set-Cookie absorption; a
     * bw_session change commits, the rest applies.
     */
    public static void updateCookie(Context ctx, String cookie,
                                    String cookieAttrsJson) {
        if (cookie == null) return;
        String enc = ProxyManager.encrypt(cookie);
        if (cookie.length() > 0 && enc.length() == 0) return;
        String old = cookie(ctx);
        boolean sessionChanged = !sessionValue(old).equals(sessionValue(cookie));
        SharedPreferences.Editor e = prefs(ctx).edit().putString("cookie", enc);
        if (cookieAttrsJson != null) {
            String encAttrs = ProxyManager.encrypt(cookieAttrsJson);
            if (cookieAttrsJson.length() == 0 || encAttrs.length() > 0) {
                e.putString("cookie_attrs", encAttrs);
            }
        }
        if (sessionChanged) e.commit(); else e.apply();
    }

    public static void updateCookie(Context ctx, String cookie) {
        updateCookie(ctx, cookie, null);
    }

    public static String token(Context ctx) {
        return ProxyManager.decrypt(prefs(ctx).getString("token", ""));
    }

    /** "name=value; name2=value2" Cookie header value, or "". */
    public static String cookie(Context ctx) {
        return ProxyManager.decrypt(prefs(ctx).getString("cookie", ""));
    }

    /** Encrypted-at-rest cookie attributes JSON, or "" when unknown. */
    public static String cookieAttrs(Context ctx) {
        return ProxyManager.decrypt(prefs(ctx).getString("cookie_attrs", ""));
    }

    public static String userId(Context ctx) { return prefs(ctx).getString("user_id", ""); }
    public static String email(Context ctx) { return prefs(ctx).getString("email", ""); }
    public static String displayName(Context ctx) { return prefs(ctx).getString("display_name", ""); }

    /** Token expiry as epoch millis; 0 when the server did not say. */
    public static long expiresAt(Context ctx) {
        return normalizeEpochMs(prefs(ctx).getLong("expires_at", 0));
    }

    /**
     * Accept epoch seconds or millis (the stored value predates any
     * client use, so its unit was never pinned down): values below
     * 1e11 are seconds, above are millis. 0 stays 0 (unknown).
     */
    public static long normalizeEpochMs(long v) {
        if (v <= 0) return 0;
        return v < 100000000000L ? v * 1000L : v;
    }

    /** Parse expiresAt from a login/refresh JSON body, any shape. */
    public static long parseExpiresAt(JSONObject j) {
        if (j == null) return 0;
        Object v = j.opt("expiresAt");
        if (v instanceof Number) {
            return normalizeEpochMs(((Number) v).longValue());
        }
        if (v instanceof String) {
            String s = ((String) v).trim();
            try {
                return normalizeEpochMs(Long.parseLong(s));
            } catch (Exception ignored) {}
            try {
                // ISO-8601, e.g. 2027-03-19T00:00:00.000Z
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                return f.parse(s).getTime();
            } catch (Exception ignored) {}
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(
                        "yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
                f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
                return f.parse(s).getTime();
            } catch (Exception ignored) {}
        }
        return 0;
    }

    /** Value of bw_session in a cookie pair string, or "". */
    public static String sessionValue(String cookie) {
        if (cookie == null) return "";
        for (String part : cookie.split(";")) {
            String p = part.trim();
            if (p.startsWith("bw_session=")) return p.substring(11).trim();
        }
        return "";
    }

    public static boolean hasTokenAndCookie(Context ctx) {
        return token(ctx).length() > 0
                && sessionValue(cookie(ctx)).length() > 0;
    }

    public static boolean isExpired(Context ctx) {
        long exp = expiresAt(ctx);
        return exp > 0 && System.currentTimeMillis() >= exp;
    }

    /** True when expiry is known and within the refresh window. */
    public static boolean nearExpiry(Context ctx) {
        long exp = expiresAt(ctx);
        if (exp <= 0) return false;
        long left = exp - System.currentTimeMillis();
        // Refresh inside the last 7 days (token life is ~90 days);
        // cold-start refresh normally keeps this from ever biting.
        return left < 7L * 24 * 3600 * 1000;
    }

    public static boolean isLoggedIn(Context ctx) {
        return hasTokenAndCookie(ctx) && !isExpired(ctx);
    }

    /** Something session-shaped is stored, even if half-dead. */
    public static boolean hasAnySessionData(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String t = p.getString("token", "");
        String c = p.getString("cookie", "");
        return (t != null && t.length() > 0) || (c != null && c.length() > 0);
    }

    /**
     * True when stored ciphertext exists but no longer decrypts
     * (KeyStore loss/ROM change): the user must re-login, and the
     * login page should say the saved sign-in is damaged rather
     * than silently pretending they never logged in.
     */
    public static boolean isLocallyBroken(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String t = p.getString("token", "");
        String c = p.getString("cookie", "");
        boolean stored = (t != null && t.startsWith("enc:"))
                || (c != null && c.startsWith("enc:"));
        return stored && token(ctx).length() == 0
                && sessionValue(cookie(ctx)).length() == 0;
    }

    /**
     * Migrate legacy plaintext ("plain:") token/cookie/attrs to
     * encrypted, in one commit. Returns false when a plaintext
     * value exists but cannot be encrypted now; the caller then
     * clears the session (re-login) instead of keeping plaintext.
     */
    public static boolean migratePlaintext(Context ctx) {
        SharedPreferences p = prefs(ctx);
        String[] keys = {"token", "cookie", "cookie_attrs"};
        SharedPreferences.Editor e = null;
        for (String k : keys) {
            String stored = p.getString(k, "");
            if (stored != null && stored.startsWith("plain:")) {
                String plain = stored.substring(6);
                String enc = ProxyManager.encrypt(plain);
                if (plain.length() > 0 && enc.length() == 0) return false;
                if (e == null) e = p.edit();
                e.putString(k, enc);
            }
        }
        return e == null || e.commit();
    }

    /**
     * Clear the session only: token, cookie, attributes, user id,
     * display name, expiry. Keeps device_id (stable across logins),
     * email (login prefill) and local chat metadata. Proxy
     * profiles are a separate prefs file and stay untouched.
     */
    public static void clear(Context ctx) {
        prefs(ctx).edit()
                .remove("token")
                .remove("cookie")
                .remove("cookie_attrs")
                .remove("user_id")
                .remove("display_name")
                .remove("expires_at")
                .remove("rotation_pending")
                .remove("last_session_saved_at")
                .commit();
    }

    /**
     * Rotation guard (2.0.26): before a refresh request is sent,
     * the SHA-256 of the token being rotated is committed here.
     * If the outcome is uncertain (read timeout after the server
     * may have rotated, 5xx, unusable 200, process death before
     * the new token was saved), the marker survives and that
     * token must never be presented again: re-presenting a
     * rotated token reads as theft server-side and revokes the
     * whole device family. Definitive non-rotation answers and
     * a successful save() clear it.
     */
    public static boolean markRotationPending(Context ctx, String tokenHash) {
        return prefs(ctx).edit()
                .putString("rotation_pending", tokenHash).commit();
    }

    public static String rotationPendingHash(Context ctx) {
        String v = prefs(ctx).getString("rotation_pending", "");
        return v == null ? "" : v;
    }

    public static void clearRotationPending(Context ctx) {
        prefs(ctx).edit().remove("rotation_pending").commit();
    }

    /** When a fresh session was last saved (login or rotation). */
    public static long lastSessionSavedAt(Context ctx) {
        return prefs(ctx).getLong("last_session_saved_at", 0);
    }

    /** Parse a cookie pair string into an ordered map. */
    public static LinkedHashMap<String, String> parsePairs(String cookie) {
        LinkedHashMap<String, String> map =
                new LinkedHashMap<String, String>();
        if (cookie == null) return map;
        for (String part : cookie.split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0) map.put(p.substring(0, eq).trim(),
                    p.substring(eq + 1).trim());
        }
        return map;
    }

    public static String joinPairs(Map<String, String> map) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : map.entrySet()) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    // ---- local chat titles (sessionId -> first user message) ----
    public static void saveTitle(Context ctx, String sessionId, String title) {
        if (sessionId == null || title == null || title.trim().length() == 0) return;
        String t = title.trim().replaceAll("\\s+", " ");
        if (t.length() > 60) t = t.substring(0, 60);
        prefs(ctx).edit().putString("title_" + sessionId, t).apply();
    }

    public static String title(Context ctx, String sessionId) {
        return prefs(ctx).getString("title_" + sessionId, "");
    }

    public static void savePreview(Context ctx, String sessionId, String preview) {
        if (sessionId == null || preview == null) return;
        String t = preview.trim().replaceAll("\\s+", " ");
        if (t.length() > 120) t = t.substring(0, 120);
        prefs(ctx).edit().putString("preview_" + sessionId, t).apply();
    }
    public static String preview(Context ctx, String sessionId) {
        return prefs(ctx).getString("preview_" + sessionId, "");
    }
    public static boolean pinned(Context ctx, String sessionId) {
        return prefs(ctx).getBoolean("pin_" + sessionId, false);
    }
    public static void setPinned(Context ctx, String sessionId, boolean v) {
        prefs(ctx).edit().putBoolean("pin_" + sessionId, v).apply();
    }
    public static void saveLastSession(Context ctx, String sessionId, String title) {
        if (sessionId == null || sessionId.length() == 0) return;
        prefs(ctx).edit().putString("last_session_id", sessionId)
                .putString("last_session_title", title == null ? "" : title).apply();
    }
    public static String lastSessionId(Context ctx) {
        return prefs(ctx).getString("last_session_id", "");
    }
    public static String lastSessionTitle(Context ctx) {
        return prefs(ctx).getString("last_session_title", "");
    }
    public static boolean hidden(Context ctx, String sessionId) {
        return prefs(ctx).getBoolean("hide_" + sessionId, false);
    }
    public static void setHidden(Context ctx, String sessionId, boolean v) {
        prefs(ctx).edit().putBoolean("hide_" + sessionId, v).apply();
    }
}
