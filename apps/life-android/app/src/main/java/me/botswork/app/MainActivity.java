package me.botswork.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

/**
 * Life 2.0.4 entry point. Design decision: reuse the website frontend directly —
 * the main UI is the website frontend in a WebView
 * (botswork.me chat — exactly the web drawer/header/composer),
 * not a native reimplementation. This activity only decides
 * where to land:
 *   - no valid session -> native LoginActivity (token login,
 *     no web Turnstile); a leftover web session cookie from the
 *     1.0.x shell also counts, so upgraders are not kicked out;
 *   - otherwise -> WebActivity main mode with the session cookie
 *     injected, landing on the chat (or the deep-link target).
 * Proxy, link routing, update check and the MLFProxy bridge all
 * live in WebActivity / LinkRouter / ProxyManager.
 */
public class MainActivity extends WebActivity {
    // No hardcoded version: settings/update read PackageInfo live
    // (UpdateChecker.installedVersionName/Code). Manifest is the
    // single source; aapt2 flags do not override it.

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent intent = getIntent();
        boolean openProxy = intent != null
                && intent.getBooleanExtra("open_proxy_settings", false);
        boolean loggedIn = SessionStore.isLoggedIn(this)
                || WebActivity.hasWebSessionCookie();
        if (!loggedIn) {
            // Warm Chromium while the user types their password,
            // so the post-login WebView paints immediately.
            WebActivity.prewarm(this);
            // Native login first; proxy settings stay reachable
            // from the login screen (and the icon shortcut lands
            // there too when logged out).
            Intent login = new Intent(this, LoginActivity.class);
            if (openProxy) login.putExtra("open_proxy_settings", true);
            startActivity(login);
            finish();
            return;
        }
        // Normalise into WebActivity main mode.
        Intent main = new Intent(intent);
        main.putExtra(WebActivity.EXTRA_MAIN, true);
        String deep = deepLinkUrl(intent);
        main.putExtra(WebActivity.EXTRA_URL, deep != null ? deep : WebActivity.HOME_URL);
        setIntent(main);
        super.onCreate(savedInstanceState);
        if (openProxy) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        // Deep link / shortcut while already running.
        if (intent != null && intent.getBooleanExtra("open_proxy_settings", false)) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
            return;
        }
        String deep = deepLinkUrl(intent);
        if (deep != null) {
            Intent main = new Intent(intent);
            main.putExtra(WebActivity.EXTRA_MAIN, true);
            main.putExtra(WebActivity.EXTRA_URL, deep);
            super.onNewIntent(main);
        }
    }

    /** botswork.me https deep link, or mlfai://open?url=<botswork https>. */
    private String deepLinkUrl(Intent intent) {
        try {
            if (intent == null || intent.getData() == null) return null;
            Uri data = intent.getData();
            if ("mlfai".equals(data.getScheme())) {
                String inner = data.getQueryParameter("url");
                if (inner != null && isBotsworkHttps(Uri.parse(inner))) return inner;
                return null;
            }
            if (isBotsworkHttps(data)) return data.toString();
        } catch (Exception ignored) {}
        return null;
    }

    private boolean isBotsworkHttps(Uri uri) {
        return uri != null && "https".equals(uri.getScheme())
                && LinkRouter.isBotsworkHost(uri.getHost());
    }
}
