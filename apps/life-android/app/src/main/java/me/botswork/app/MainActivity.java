package me.botswork.app;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Life entry point. The main UI is the website frontend in a
 * WebView (WebActivity main mode); this activity decides where
 * to land and, since 2.0.24, runs the persistent-session
 * cold-start sequence first:
 *
 *   1. migrate any legacy plaintext session values to encrypted
 *      (failure -> clear + re-login, never keep plaintext);
 *   2. zombie cleanup: half a session (token xor cookie),
 *      expired, or locally undecryptable -> clear (email/proxy
 *      kept) and go to native login with a plain reason;
 *   3. biometric gate when enabled (failure/cancel -> password
 *      login, session kept);
 *   4. refresh the token+cookie (POST /api/app/refresh) with a
 *      short wait that never blocks entry: on timeout the main
 *      UI opens with the current cookie and the refresh lands
 *      in the background; only a 401 clears to login, network
 *      failure keeps the session with a weak hint.
 *
 * A leftover web-only session cookie (1.0.x shell) no longer
 * counts as logged in by itself: without a native token there
 * is nothing to refresh, and the old OR check was the zombie
 * source. Such users sign in once natively and are persistent
 * from then on.
 */
public class MainActivity extends WebActivity {
    private static final long REFRESH_WAIT_MS = 3000;

    private boolean proceeded = false;
    private boolean openProxy = false;
    private String qrTicket = null;
    private final Handler handler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Intent intent = getIntent();
        openProxy = intent != null
                && intent.getBooleanExtra("open_proxy_settings", false);
        qrTicket = qrTicketFromIntent(intent);

        // 1) Plaintext migration / local damage.
        if (!SessionStore.migratePlaintext(this)) {
            SessionStore.clear(this);
            clearWebSessionData(this);
            goLoginWithNotice(AuthStrings.SESSION_BROKEN);
            return;
        }
        if (SessionStore.isLocallyBroken(this)) {
            SessionStore.clear(this);
            clearWebSessionData(this);
            goLoginWithNotice(AuthStrings.SESSION_BROKEN);
            return;
        }
        // 2) Zombie / expired cleanup (AND判定 in isLoggedIn).
        if (!SessionStore.isLoggedIn(this)) {
            if (SessionStore.hasAnySessionData(this)) {
                boolean expired = SessionStore.isExpired(this);
                SessionStore.clear(this);
                clearWebSessionData(this);
                goLoginWithNotice(expired
                        ? AuthStrings.SESSION_EXPIRED : -1);
            } else {
                goLoginWithNotice(-1);
            }
            return;
        }
        // 3) Biometric gate, then 4) refresh, then main UI.
        if (BiometricGate.shouldPrompt(this)) {
            showLockScreen();
            promptBiometric();
        } else {
            refreshThenProceed(savedInstanceState);
        }
    }

    private void goLoginWithNotice(int noticeKey) {
        WebActivity.prewarm(this);
        Intent login = new Intent(this, LoginActivity.class);
        if (openProxy) login.putExtra("open_proxy_settings", true);
        if (noticeKey >= 0) login.putExtra("notice_key", noticeKey);
        startActivity(login);
        finish();
    }

    private void showLockScreen() {
        Ui ui = Ui.of(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(ui.bg);
        int pad = Ui.dp(this, 28);
        root.setPadding(pad, pad, pad, pad);
        TextView logo = new TextView(this);
        logo.setText("Life");
        logo.setTextColor(ui.fg);
        logo.setTextSize(34);
        logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);
        TextView sub = new TextView(this);
        sub.setText(AuthStrings.t(this, AuthStrings.BIO_SUB));
        sub.setTextColor(ui.sub);
        sub.setTextSize(15);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 28));
        root.addView(sub);
        TextView unlock = new TextView(this);
        unlock.setText(AuthStrings.t(this, AuthStrings.UNLOCK));
        unlock.setTextColor(ui.onAccent);
        unlock.setTextSize(17);
        unlock.setGravity(Gravity.CENTER);
        unlock.setMinHeight(Ui.dp(this, 52));
        unlock.setPadding(Ui.dp(this, 28), Ui.dp(this, 14),
                Ui.dp(this, 28), Ui.dp(this, 14));
        unlock.setBackground(ui.box(ui.accent, 0, 999, this));
        unlock.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) {
                promptBiometric();
            }
        });
        root.addView(unlock);
        TextView password = new TextView(this);
        password.setText(AuthStrings.t(this,
                AuthStrings.BIO_USE_PASSWORD));
        password.setTextColor(ui.sub);
        password.setTextSize(15);
        password.setGravity(Gravity.CENTER);
        password.setMinHeight(Ui.dp(this, 48));
        password.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        password.setOnClickListener(new android.view.View.OnClickListener() {
            @Override public void onClick(android.view.View v) {
                goLogin(true);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        password.setLayoutParams(lp);
        root.addView(password);
        setContentView(root);
    }

    private void promptBiometric() {
        int avail = BiometricGate.availability(this);
        if (avail != BiometricGate.AVAILABLE) {
            Toast.makeText(this,
                    BiometricGate.unavailableText(this, avail),
                    Toast.LENGTH_LONG).show();
            goLogin(true);
            return;
        }
        BiometricGate.prompt(this,
                AuthStrings.t(this, AuthStrings.BIO_SUB),
                new BiometricGate.Callback() {
            @Override public void onSuccess() {
                refreshThenProceed(null);
            }
            @Override public void onFallback(String message) {
                if (message != null && message.length() > 0) {
                    Toast.makeText(MainActivity.this, message,
                            Toast.LENGTH_LONG).show();
                }
                // Stay on the lock screen: retry unlock, or tap
                // "use account password". Session is untouched.
            }
        });
    }

    private void refreshThenProceed(final Bundle savedInstanceState) {
        if (proceeded) return;
        showSplash();
        final boolean[] answered = {false};
        final Runnable timeout = new Runnable() {
            @Override public void run() {
                if (answered[0]) return;
                answered[0] = true;
                // Do not block entry on a slow network: open the
                // main UI with the current cookie; the refresh
                // callback below still lands (inject / 401).
                proceedToMain(savedInstanceState);
            }
        };
        handler.postDelayed(timeout, REFRESH_WAIT_MS);
        SessionRefresher.refresh(this, true,
                new SessionRefresher.Callback() {
            @Override public void onResult(int outcome) {
                if (outcome == SessionRefresher.AUTH_DEAD) {
                    handler.removeCallbacks(timeout);
                    if (!isFinishing()) {
                        Toast.makeText(MainActivity.this,
                                AuthStrings.t(MainActivity.this,
                                        AuthStrings.SESSION_EXPIRED),
                                Toast.LENGTH_LONG).show();
                        clearWebSessionData(MainActivity.this);
                        goLogin(false);
                    }
                    return;
                }
                if (answered[0]) {
                    // Late success: cookie already injected by
                    // SessionRefresher; if the page landed on
                    // web login meanwhile, validateSession's
                    // callback path reloads home. Nothing else
                    // to interrupt the user for.
                    return;
                }
                answered[0] = true;
                handler.removeCallbacks(timeout);
                proceedToMain(savedInstanceState);
            }
        });
    }

    private void showSplash() {
        Ui ui = Ui.of(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(ui.bg);
        TextView logo = new TextView(this);
        logo.setText("Life");
        logo.setTextColor(ui.fg);
        logo.setTextSize(34);
        logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);
        ProgressBar progress = new ProgressBar(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 22);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        progress.setLayoutParams(lp);
        root.addView(progress);
        setContentView(root);
    }

    private void proceedToMain(Bundle savedInstanceState) {
        if (proceeded || isFinishing()) return;
        proceeded = true;
        if (qrTicket != null && qrTicket.length() > 0) {
            Intent scan = new Intent(this, QrScanActivity.class);
            scan.putExtra(QrScanActivity.EXTRA_TICKET, qrTicket);
            startActivity(scan);
            finish();
            return;
        }
        Intent intent = getIntent();
        Intent main = new Intent(intent);
        main.putExtra(WebActivity.EXTRA_MAIN, true);
        String deep = deepLinkUrl(intent);
        main.putExtra(WebActivity.EXTRA_URL,
                deep != null ? deep : WebActivity.HOME_URL);
        setIntent(main);
        super.onCreate(savedInstanceState);
        if (openProxy) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        if (intent != null
                && intent.getBooleanExtra("open_proxy_settings", false)) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
            return;
        }
        String ticket = qrTicketFromIntent(intent);
        if (ticket != null && SessionStore.isLoggedIn(this)) {
            Intent scan = new Intent(this, QrScanActivity.class);
            scan.putExtra(QrScanActivity.EXTRA_TICKET, ticket);
            startActivity(scan);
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

    /** <service>/qr-login?t=<ticket> deep link. */
    private String qrTicketFromIntent(Intent intent) {
        try {
            if (intent == null || intent.getData() == null) return null;
            return QrScanActivity.ticketFromUrl(intent.getData().toString());
        } catch (Exception e) {
            return null;
        }
    }

    /** botswork.me https deep link, or mlfai://open?url=<botswork https>. */
    private String deepLinkUrl(Intent intent) {
        try {
            if (intent == null || intent.getData() == null) return null;
            Uri data = intent.getData();
            if ("mlfai".equals(data.getScheme())) {
                String inner = data.getQueryParameter("url");
                if (inner != null && isBotsworkHttps(Uri.parse(inner))) {
                    return inner;
                }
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
