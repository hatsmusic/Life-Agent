package me.botswork.app;

import android.content.Intent;
import android.os.Bundle;

/**
 * Floating-assistant expanded card (P0).
 *
 * A translucent Activity (separate task, not in recents) reusing
 * WebActivity wholesale: same WebView frontend, same injected
 * session cookie, same in-app proxy, same DOM storage — so it
 * lands back on the current session instead of a new chat, and
 * keyboard/focus/login behaviour is exactly the main app's.
 * WebActivity's floating mode adds the rounded card frame and the
 * bottom 收起 / 在 Life 中打开 bar; everything else is shared.
 *
 * Not main mode: no update check or session validation dialog
 * pops over another app. If the session is gone entirely, fall
 * back to the normal entry (native login) instead of a web login
 * page inside the card.
 */
public class FloatingActivity extends WebActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // 2.0.24: AND判定, and the biometric gate covers the
        // floating card too (it reuses the same session).
        boolean loggedIn = SessionStore.isLoggedIn(this)
                && !BiometricGate.shouldPrompt(this);
        if (!loggedIn) {
            Intent main = new Intent(this, MainActivity.class);
            main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            startActivity(main);
            finish();
            // Still run super with a harmless intent so the
            // activity lifecycle stays well-formed while finishing.
        }
        Intent intent = new Intent(getIntent());
        intent.putExtra(WebActivity.EXTRA_MAIN, false);
        intent.putExtra(WebActivity.EXTRA_BROWSER, false);
        intent.putExtra(WebActivity.EXTRA_EMBEDDED, true);
        intent.putExtra(WebActivity.EXTRA_FLOATING, true);
        intent.putExtra(WebActivity.EXTRA_URL, WebActivity.HOME_URL);
        setIntent(intent);
        super.onCreate(savedInstanceState);
    }
}
