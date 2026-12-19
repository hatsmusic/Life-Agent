package me.botswork.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.util.Base64;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.List;

/**
 * Quick-login plumbing (Life 2.0.26): OAuth PKCE + state,
 * pending-flow storage, deep-link validation, browser opening,
 * and the persistent "channel unavailable" marks for the magic
 * / Telegram entries. UI and network orchestration live in
 * LoginActivity; everything here is small and auditable.
 *
 * Security notes:
 *  - state and code_verifier are 256-bit SecureRandom values;
 *    only the S256 challenge leaves the device before consent.
 *  - pending state/verifier live in private prefs, encrypted
 *    with the same KeyStore AES-GCM as the session when that
 *    works, and expire after 10 minutes; a callback whose
 *    state does not match is refused and does not consume the
 *    pending flow (a forged callback cannot DoS a real one).
 *  - deep links are validated on exact scheme/host/path before
 *    any parameter is trusted.
 */
public final class QuickLogin {
    private static final String PREFS = "quick_login";
    private static final String K_STATE = "oauth_state";
    private static final String K_VERIFIER = "oauth_verifier";
    private static final String K_EXPIRES = "oauth_expires_at";
    private static final String K_HIDE_MAGIC = "hide_magic_at";
    private static final String K_HIDE_TG = "hide_telegram_at";
    private static final long PENDING_TTL_MS = 10L * 60 * 1000;
    /** A 501-hidden entry is re-probed after this long, so a
     *  channel the operator enables later comes back on its own
     *  instead of being hidden until reinstall. */
    private static final long HIDE_TTL_MS = 7L * 24 * 3600 * 1000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private QuickLogin() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- PKCE / state ----------

    static String randomToken() {
        byte[] b = new byte[32];
        RANDOM.nextBytes(b);
        return Base64.encodeToString(b,
                Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
    }

    static String challengeFor(String verifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(verifier.getBytes("US-ASCII"));
            return Base64.encodeToString(digest,
                    Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (Exception e) {
            return "";
        }
    }

    private static String enc(String v) {
        String e = ProxyManager.encrypt(v);
        // Private prefs are the floor (AppAuth does the same);
        // encryption is used whenever KeyStore cooperates.
        return e.length() > 0 ? e : "priv:" + v;
    }

    private static String dec(String stored) {
        if (stored == null || stored.length() == 0) return "";
        if (stored.startsWith("priv:")) return stored.substring(5);
        return ProxyManager.decrypt(stored);
    }

    /**
     * Start an OAuth flow: mint state + verifier, stash them
     * (10-minute expiry), return the authorize URL to open in
     * the system browser. Null when PKCE cannot be computed.
     */
    public static String beginOAuth(Context ctx) {
        String state = randomToken();
        String verifier = randomToken();
        String challenge = challengeFor(verifier);
        if (challenge.length() == 0) return null;
        prefs(ctx).edit()
                .putString(K_STATE, enc(state))
                .putString(K_VERIFIER, enc(verifier))
                .putLong(K_EXPIRES,
                        System.currentTimeMillis() + PENDING_TTL_MS)
                .commit();
        try {
            return AppConfig.OAUTH_AUTHORIZE_URL
                    + "?client_id=" + enc8(AppConfig.OAUTH_CLIENT_ID)
                    + "&redirect_uri=" + enc8(AppConfig.OAUTH_REDIRECT_URI)
                    + "&state=" + enc8(state)
                    + "&code_challenge=" + enc8(challenge)
                    + "&code_challenge_method=S256"
                    + "&device=" + enc8(SessionStore.deviceName());
        } catch (UnsupportedEncodingException e) {
            return null;
        }
    }

    private static String enc8(String v)
            throws UnsupportedEncodingException {
        return URLEncoder.encode(v, "UTF-8");
    }

    public static final class Callback {
        public String code = "";
        public String error = "";
        public String verifier = "";
        /** state matched a live pending flow. */
        public boolean stateOk = false;
        /** pending flow existed but had expired. */
        public boolean expired = false;
    }

    /**
     * Validate an OAuth callback URI. Exact scheme/host/path,
     * then state must equal the pending one (constant-time
     * compare) and be inside its 10-minute window. On success
     * the pending flow is consumed (single use) and the
     * verifier returned for the token exchange.
     */
    public static Callback parseOAuthCallback(Context ctx, Uri uri) {
        Callback cb = new Callback();
        if (!isOAuthCallback(uri)) return cb;
        cb.code = nullToEmpty(uri.getQueryParameter("code"));
        cb.error = nullToEmpty(uri.getQueryParameter("error"));
        String state = nullToEmpty(uri.getQueryParameter("state"));
        SharedPreferences p = prefs(ctx);
        String want = dec(p.getString(K_STATE, ""));
        long expires = p.getLong(K_EXPIRES, 0);
        if (want.length() == 0 || state.length() == 0) return cb;
        if (!constantTimeEquals(want, state)) return cb;
        if (System.currentTimeMillis() > expires) {
            cb.expired = true;
            clearPending(ctx);
            return cb;
        }
        cb.stateOk = true;
        cb.verifier = dec(p.getString(K_VERIFIER, ""));
        clearPending(ctx);
        return cb;
    }

    public static void clearPending(Context ctx) {
        prefs(ctx).edit()
                .remove(K_STATE).remove(K_VERIFIER).remove(K_EXPIRES)
                .commit();
    }

    private static boolean constantTimeEquals(String a, String b) {
        try {
            return MessageDigest.isEqual(
                    a.getBytes("UTF-8"), b.getBytes("UTF-8"));
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- deep-link shape ----------

    public static boolean isOAuthCallback(Uri uri) {
        return uri != null
                && AppConfig.DEEP_LINK_SCHEME.equals(uri.getScheme())
                && "oauth".equals(uri.getHost())
                && "/callback".equals(uri.getPath());
    }

    public static boolean isMagicLink(Uri uri) {
        if (uri == null
                || !AppConfig.DEEP_LINK_SCHEME.equals(uri.getScheme())
                || !"magic".equals(uri.getHost())) {
            return false;
        }
        String path = uri.getPath();
        return path == null || path.length() == 0 || "/".equals(path);
    }

    /** Magic token from a validated deep link, "" when absent
     *  or not token-shaped. */
    public static String magicToken(Uri uri) {
        if (!isMagicLink(uri)) return "";
        String t = nullToEmpty(uri.getQueryParameter("t"));
        if (t.length() < 8 || t.length() > 512) return "";
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            boolean ok = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                    || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '~' || c == '-';
            if (!ok) return "";
        }
        return t;
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    // ---------- browser opening ----------

    /**
     * Open a URL in the system browser so it shares the
     * browser's signed-in session (the whole point of OAuth
     * quick login; a WebView would have its own empty session).
     * Prefers a Custom Tab when a browser offering one is
     * installed (zero-dependency: service lookup + session
     * extra), falls back to a plain VIEW intent. Returns false
     * when nothing can open it.
     */
    public static boolean openInBrowser(Context ctx, String url) {
        Uri uri = Uri.parse(url);
        Intent view = new Intent(Intent.ACTION_VIEW, uri);
        view.addCategory(Intent.CATEGORY_BROWSABLE);
        String customTabPackage = customTabPackage(ctx, view);
        if (customTabPackage != null) {
            try {
                Intent tab = new Intent(Intent.ACTION_VIEW, uri);
                tab.setPackage(customTabPackage);
                // Marks the intent as a Custom Tab session. The
                // IBinder putExtra overload is a hidden API, so
                // the (null) session binder goes in via Bundle,
                // which is where CustomTabsIntent puts it too.
                android.os.Bundle session = new android.os.Bundle();
                session.putBinder(
                        "android.support.customtabs.extra.SESSION", null);
                tab.putExtras(session);
                tab.putExtra("android.support.customtabs.extra.TITLE_VISIBILITY",
                        1);
                ctx.startActivity(tab);
                return true;
            } catch (Exception ignored) {
                // Fall through to the plain browser intent.
            }
        }
        try {
            ctx.startActivity(view);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String customTabPackage(Context ctx, Intent view) {
        try {
            PackageManager pm = ctx.getPackageManager();
            List<ResolveInfo> browsers = pm.queryIntentActivities(
                    view, PackageManager.MATCH_ALL);
            Intent service = new Intent(
                    "android.support.customtabs.action.CustomTabsService");
            for (ResolveInfo ri : browsers) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                service.setPackage(pkg);
                if (pm.resolveService(service, 0) != null) return pkg;
            }
        } catch (Exception ignored) {}
        return null;
    }

    // ---------- unavailable-channel marks ----------

    public static void markMagicUnavailable(Context ctx) {
        prefs(ctx).edit()
                .putLong(K_HIDE_MAGIC, System.currentTimeMillis())
                .commit();
    }

    public static void markTelegramUnavailable(Context ctx) {
        prefs(ctx).edit()
                .putLong(K_HIDE_TG, System.currentTimeMillis())
                .commit();
    }

    public static boolean magicHidden(Context ctx) {
        return hidden(prefs(ctx).getLong(K_HIDE_MAGIC, 0));
    }

    public static boolean telegramHidden(Context ctx) {
        return hidden(prefs(ctx).getLong(K_HIDE_TG, 0));
    }

    private static boolean hidden(long at) {
        return at > 0
                && System.currentTimeMillis() - at < HIDE_TTL_MS;
    }
}
