package me.botswork.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.UUID;

/**
 * Native login session storage. Token + session cookie are encrypted
 * with the same AndroidKeyStore AES-GCM scheme as proxy credentials
 * (ProxyManager.encrypt/decrypt). deviceId is a stable random UUID.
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
            prefs(ctx).edit().putString("device_id", id).apply();
        }
        return id;
    }

    public static String deviceName() {
        String m = Build.MODEL == null ? "" : Build.MODEL.trim();
        return m.length() > 0 ? m : "Android";
    }

    public static void save(Context ctx, String token, String cookie,
                            String userId, String email, String displayName, long expiresAt) {
        prefs(ctx).edit()
                .putString("token", ProxyManager.encrypt(token == null ? "" : token))
                .putString("cookie", ProxyManager.encrypt(cookie == null ? "" : cookie))
                .putString("user_id", userId == null ? "" : userId)
                .putString("email", email == null ? "" : email)
                .putString("display_name", displayName == null ? "" : displayName)
                .putLong("expires_at", expiresAt)
                .apply();
    }

    public static void updateCookie(Context ctx, String cookie) {
        if (cookie == null || cookie.length() == 0) return;
        prefs(ctx).edit().putString("cookie", ProxyManager.encrypt(cookie)).apply();
    }

    public static String token(Context ctx) {
        return ProxyManager.decrypt(prefs(ctx).getString("token", ""));
    }

    /** "name=value; name2=value2" Cookie header value, or "". */
    public static String cookie(Context ctx) {
        return ProxyManager.decrypt(prefs(ctx).getString("cookie", ""));
    }

    public static String userId(Context ctx) { return prefs(ctx).getString("user_id", ""); }
    public static String email(Context ctx) { return prefs(ctx).getString("email", ""); }
    public static String displayName(Context ctx) { return prefs(ctx).getString("display_name", ""); }
    public static long expiresAt(Context ctx) { return prefs(ctx).getLong("expires_at", 0); }

    public static boolean isLoggedIn(Context ctx) {
        return token(ctx).length() > 0 || cookie(ctx).length() > 0;
    }

    public static void clear(Context ctx) {
        // Keep device_id stable across logins.
        String dev = deviceId(ctx);
        prefs(ctx).edit().clear().putString("device_id", dev).apply();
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
