package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Native login. Quick sign-in first, password as the fallback
 * (Life 2.0.26, competitor behaviour: one-tap main path):
 *
 *  1. "Sign in with your website account" -- OAuth authorization
 *     code + PKCE in the system browser, which already holds
 *     the website session, so consent is one tap. The callback
 *     deep link returns here and the code is exchanged for the
 *     same session shape as password login. (The old scan entry
 *     had the direction backwards for this: scanning signs the
 *     *website* in with the app, so it is demoted to a quiet
 *     bottom entry labelled as such.)
 *  2. Email sign-in link / Telegram sign-in rows. A 501 from
 *     the server (channel not configured) explains plainly and
 *     hides that entry persistently instead of leaving a dead
 *     button.
 *  3. Email + password, kept below with the email prefill.
 *
 * Every session-issuing response ({ok,token,expiresAt,
 * csrfToken,user} + Set-Cookie) is saved through the same
 * atomic commit as password login. Proxy settings stay
 * reachable here: on a non-free network the user may need the
 * in-app proxy before login can even reach the server.
 */
public class LoginActivity extends Activity {
    private Ui ui;
    private EditText emailInput;
    private EditText passwordInput;
    private TextView errorView;
    private TextView loginButton;
    private LinearLayout oauthButton;
    private LinearLayout magicButton;
    private LinearLayout tgButton;
    private TextView magicLabel;
    private LinearLayout tgPendingBlock;
    private ProgressBar progress;
    private boolean busy = false;
    private boolean safeMode = false;
    private TextView safeContinueButton;
    private TextView safeClearButton;
    private String lastProxySignature = "";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private long magicCooldownUntil = 0;
    private String tgCode = "";
    private long tgDeadline = 0;
    private boolean tgPolling = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        safeMode = getIntent() != null
                && getIntent().getBooleanExtra("safe_mode", false);
        // Start the saved proxy right away so the login request can
        // ride it (Api also waits for the local port when enabled).
        // Guarded: a proxy/engine failure must never take the
        // login page (the recovery surface) down with it.
        try {
            lastProxySignature = ProxyManager.configSignature(this);
            ProxyManager.apply(this, null);
        } catch (Throwable ignored) {}
        // Chromium warm-up in parallel with typing (no network).
        try { WebActivity.prewarm(this); } catch (Throwable ignored) {}
        buildUi();
        // Login page is up: this boot reached a stable screen.
        CrashGuard.markBootOkDelayed(this);
        if (getIntent() != null && getIntent().getBooleanExtra("open_proxy_settings", false)) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
        }
        String email = SessionStore.email(this);
        if (email.length() > 0) emailInput.setText(email);
        if (getIntent() != null) {
            int notice = getIntent().getIntExtra("notice_key", -1);
            if (notice >= 0) showNotice(AuthStrings.t(this, notice));
            else if (getIntent().getBooleanExtra(
                    "biometric_fallback", false)) {
                showNotice(AuthStrings.t(this, AuthStrings.BIO_FAILED));
            }
            handleDeepLink(getIntent().getData());
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent == null) return;
        setIntent(intent);
        handleDeepLink(intent.getData());
    }

    // ---------------- UI ----------------

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(Ui.dp(this, 28), Ui.dp(this, 56),
                Ui.dp(this, 28), Ui.dp(this, 32));
        scroll.addView(root);

        TextView logo = new TextView(this);
        logo.setText("Life");
        logo.setTextColor(ui.fg);
        logo.setTextSize(34);
        logo.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logo.setGravity(Gravity.CENTER);
        root.addView(logo);

        TextView sub = new TextView(this);
        sub.setText("登录你的 BotWork 账号");
        sub.setTextColor(ui.sub);
        sub.setTextSize(15);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 28));
        root.addView(sub);

        if (safeMode) buildSafeModeBlock(root);

        // 1) Quick sign-in main path: website account via the
        // system browser (shares its signed-in session).
        oauthButton = rowButton(Ui.ICON_GLOBE,
                AuthStrings.t(this, AuthStrings.OAUTH_BTN), true);
        oauthButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startOAuth(); }
        });
        root.addView(oauthButton);

        TextView oauthSub = new TextView(this);
        oauthSub.setText(AuthStrings.t(this, AuthStrings.OAUTH_SUB));
        oauthSub.setTextColor(ui.hint);
        oauthSub.setTextSize(13);
        oauthSub.setGravity(Gravity.CENTER);
        oauthSub.setPadding(Ui.dp(this, 8), Ui.dp(this, 8),
                Ui.dp(this, 8), 0);
        root.addView(oauthSub);

        // 2) Secondary quick rows. Hidden persistently once the
        // server says the channel is unavailable (501).
        magicButton = rowButton(Ui.ICON_MAIL,
                AuthStrings.t(this, AuthStrings.MAGIC_BTN), false);
        magicLabel = (TextView) magicButton.getChildAt(1);
        magicButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { requestMagic(); }
        });
        LinearLayout.LayoutParams magicLp = rowLp(16);
        magicButton.setLayoutParams(magicLp);
        if (QuickLogin.magicHidden(this)) {
            magicButton.setVisibility(View.GONE);
        }
        root.addView(magicButton);

        tgButton = rowButton(Ui.ICON_SEND,
                AuthStrings.t(this, AuthStrings.TG_BTN), false);
        tgButton.setLayoutParams(rowLp(10));
        tgButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startTelegram(); }
        });
        if (QuickLogin.telegramHidden(this)) {
            tgButton.setVisibility(View.GONE);
        }
        root.addView(tgButton);

        // Telegram waiting state: visible while polling, with a
        // cancel that stops the poll for good.
        tgPendingBlock = new LinearLayout(this);
        tgPendingBlock.setOrientation(LinearLayout.VERTICAL);
        tgPendingBlock.setGravity(Gravity.CENTER_HORIZONTAL);
        tgPendingBlock.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 8));
        tgPendingBlock.setBackground(ui.box(ui.card, ui.border, 16, this));
        tgPendingBlock.setLayoutParams(rowLp(10));
        tgPendingBlock.setVisibility(View.GONE);
        TextView tgWaiting = new TextView(this);
        tgWaiting.setText(AuthStrings.t(this, AuthStrings.TG_WAITING));
        tgWaiting.setTextColor(ui.sub);
        tgWaiting.setTextSize(14);
        tgWaiting.setLineSpacing(0, 1.35f);
        tgWaiting.setGravity(Gravity.CENTER);
        tgPendingBlock.addView(tgWaiting);
        TextView tgCancel = new TextView(this);
        tgCancel.setText(AuthStrings.t(this, AuthStrings.QR_CANCEL));
        tgCancel.setTextColor(ui.fg);
        tgCancel.setTextSize(15);
        tgCancel.setGravity(Gravity.CENTER);
        tgCancel.setMinHeight(Ui.dp(this, 48));
        tgCancel.setPadding(Ui.dp(this, 16), Ui.dp(this, 12),
                Ui.dp(this, 16), Ui.dp(this, 12));
        tgCancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { cancelTelegram(); }
        });
        tgPendingBlock.addView(tgCancel);
        root.addView(tgPendingBlock);

        // 3) Password fallback, below the quick paths.
        TextView orText = new TextView(this);
        orText.setText(AuthStrings.t(this, AuthStrings.OR_PASSWORD));
        orText.setTextColor(ui.hint);
        orText.setTextSize(13);
        orText.setGravity(Gravity.CENTER);
        orText.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 14));
        root.addView(orText);

        emailInput = input("邮箱", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        emailInput.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        root.addView(emailInput);

        passwordInput = input("密码", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        passwordInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        passwordInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId,
                                                    android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) { doLogin(); return true; }
                return false;
            }
        });
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pwLp.topMargin = Ui.dp(this, 14);
        passwordInput.setLayoutParams(pwLp);
        root.addView(passwordInput);

        errorView = new TextView(this);
        errorView.setTextColor(ui.danger);
        errorView.setTextSize(14);
        errorView.setLineSpacing(0, 1.35f);
        errorView.setVisibility(View.GONE);
        errorView.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), 0);
        root.addView(errorView);

        loginButton = new TextView(this);
        loginButton.setText("登录");
        loginButton.setTextColor(ui.fg);
        loginButton.setTextSize(16);
        loginButton.setGravity(Gravity.CENTER);
        loginButton.setMinHeight(Ui.dp(this, 52));
        loginButton.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        loginButton.setBackground(ui.box(ui.card, ui.border, 14, this));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = Ui.dp(this, 18);
        loginButton.setLayoutParams(btnLp);
        loginButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doLogin(); }
        });
        root.addView(loginButton);

        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        LinearLayout.LayoutParams progLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        progLp.topMargin = Ui.dp(this, 18);
        progLp.gravity = Gravity.CENTER_HORIZONTAL;
        progress.setLayoutParams(progLp);
        root.addView(progress);

        TextView hint = new TextView(this);
        hint.setText("在非自由网络下可能连不上服务器，可以先在下面打开代理设置。");
        hint.setTextColor(ui.hint);
        hint.setTextSize(13);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(Ui.dp(this, 8), Ui.dp(this, 28), Ui.dp(this, 8), 0);
        root.addView(hint);

        LinearLayout links = new LinearLayout(this);
        links.setOrientation(LinearLayout.HORIZONTAL);
        links.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams linksLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        linksLp.topMargin = Ui.dp(this, 10);
        links.setLayoutParams(linksLp);
        links.addView(linkButton("代理设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(LoginActivity.this, ProxySettingsActivity.class));
            }
        }));
        TextView sep = new TextView(this);
        sep.setText(" · ");
        sep.setTextColor(ui.hint);
        links.addView(sep);
        links.addView(linkButton("打开网页版", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(WebActivity.intent(LoginActivity.this,
                        AppConfig.HOME_URL, "网页版"));
            }
        }));
        TextView sep2 = new TextView(this);
        sep2.setText(" · ");
        sep2.setTextColor(ui.hint);
        links.addView(sep2);
        links.addView(linkButton("App 设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(LoginActivity.this, SettingsActivity.class));
            }
        }));
        root.addView(links);

        // Scan-to-sign-in on the website, demoted to a quiet
        // bottom entry with its direction spelled out: it needs
        // an app session first and helps the *website* sign in.
        // Signed out, tapping only explains that (weak notice,
        // never a red error).
        TextView scanEntry = new TextView(this);
        scanEntry.setText(AuthStrings.t(this, AuthStrings.QR_TITLE)
                + " · " + AuthStrings.t(this, AuthStrings.QR_AFTER_LOGIN));
        scanEntry.setTextColor(ui.hint);
        scanEntry.setTextSize(13);
        scanEntry.setGravity(Gravity.CENTER);
        scanEntry.setMinHeight(Ui.dp(this, 48));
        scanEntry.setPadding(Ui.dp(this, 12), Ui.dp(this, 14),
                Ui.dp(this, 12), Ui.dp(this, 14));
        LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        scanLp.topMargin = Ui.dp(this, 8);
        scanLp.gravity = Gravity.CENTER_HORIZONTAL;
        scanEntry.setLayoutParams(scanLp);
        scanEntry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (SessionStore.isLoggedIn(LoginActivity.this)) {
                    startActivity(new Intent(LoginActivity.this,
                            QrScanActivity.class));
                } else {
                    showNotice(AuthStrings.t(LoginActivity.this,
                            AuthStrings.QR_NEED_LOGIN));
                }
            }
        });
        root.addView(scanEntry);

        setContentView(scroll);
    }

    private LinearLayout.LayoutParams rowLp(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, topDp);
        return lp;
    }

    /** Full-width icon+label row, >=52dp. Primary = accent fill. */
    private LinearLayout rowButton(int iconKind, String label,
                                   boolean primary) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        row.setMinimumHeight(Ui.dp(this, 52));
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        row.setBackground(primary
                ? ui.box(ui.accent, 0, 14, this)
                : ui.box(ui.card, ui.border, 14, this));
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        Ui.IconView icon = new Ui.IconView(this, iconKind,
                primary ? ui.onAccent : ui.fg).glyph(21);
        row.addView(icon, new LinearLayout.LayoutParams(
                Ui.dp(this, 28), Ui.dp(this, 28)));
        TextView text = new TextView(this);
        text.setText(label);
        text.setTextColor(primary ? ui.onAccent : ui.fg);
        text.setTextSize(primary ? 17 : 16);
        if (primary) {
            text.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        }
        text.setPadding(Ui.dp(this, 8), 0, 0, 0);
        row.addView(text);
        return row;
    }

    /**
     * Safe mode (2.0.25): previous launch crashed during
     * startup. Explain plainly and offer both recoveries --
     * continue with the kept session, or clear the saved
     * sign-in on this device and sign in fresh. Neither touches
     * the email prefill or proxy settings.
     */
    private void buildSafeModeBlock(LinearLayout root) {
        TextView body = new TextView(this);
        body.setText(AuthStrings.t(this, AuthStrings.SAFE_MODE));
        body.setTextColor(ui.sub);
        body.setTextSize(14);
        body.setLineSpacing(0, 1.35f);
        body.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        body.setBackground(ui.box(ui.card, ui.border, 16, this));
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyLp.bottomMargin = Ui.dp(this, 14);
        body.setLayoutParams(bodyLp);
        root.addView(body);

        if (SessionStore.isLoggedIn(this)) {
            safeContinueButton = secondaryButton(
                    AuthStrings.t(this, AuthStrings.SAFE_CONTINUE));
            safeContinueButton.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    CrashGuard.clearSafeMode(LoginActivity.this);
                    Intent i = new Intent(LoginActivity.this,
                            MainActivity.class);
                    i.putExtra("bypass_safe_mode", true);
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                            | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    finish();
                }
            });
            root.addView(safeContinueButton);
        }
        safeClearButton = secondaryButton(
                AuthStrings.t(this, AuthStrings.SAFE_CLEAR));
        safeClearButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { SessionStore.clear(LoginActivity.this); }
                catch (Throwable ignored) {}
                try { WebActivity.clearWebSessionData(LoginActivity.this); }
                catch (Throwable ignored) {}
                CrashGuard.clearSafeMode(LoginActivity.this);
                if (safeContinueButton != null) {
                    safeContinueButton.setVisibility(View.GONE);
                }
                safeClearButton.setVisibility(View.GONE);
                showNotice(AuthStrings.t(LoginActivity.this,
                        AuthStrings.SAFE_CLEARED));
            }
        });
        LinearLayout.LayoutParams clearLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clearLp.topMargin = Ui.dp(this, 10);
        clearLp.bottomMargin = Ui.dp(this, 20);
        safeClearButton.setLayoutParams(clearLp);
        root.addView(safeClearButton);
    }

    private TextView secondaryButton(String label) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(ui.fg);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Ui.dp(this, 52));
        b.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 14));
        b.setBackground(ui.box(ui.card, ui.border, 14, this));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        return b;
    }

    private EditText input(String hintText, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hintText);
        e.setHintTextColor(ui.hint);
        e.setTextColor(ui.fg);
        e.setTextSize(16);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setMinHeight(Ui.dp(this, 52));
        e.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        e.setBackground(ui.box(ui.card, ui.border, 14, this));
        e.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private TextView linkButton(String label, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(ui.sub);
        t.setTextSize(15);
        t.setMinHeight(Ui.dp(this, 48));
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        t.setOnClickListener(click);
        return t;
    }

    private void showError(String msg) {
        errorView.setTextColor(ui.danger);
        errorView.setText(msg);
        errorView.setVisibility(View.VISIBLE);
    }

    /** Non-error guidance in secondary colour (never red). */
    private void showNotice(String msg) {
        errorView.setTextColor(ui.sub);
        errorView.setText(msg);
        errorView.setVisibility(View.VISIBLE);
    }

    private void setBusy(boolean b) {
        busy = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        loginButton.setEnabled(!b);
        loginButton.setAlpha(b ? 0.55f : 1f);
        loginButton.setText(b ? "正在登录…" : "登录");
        setRowEnabled(oauthButton, !b);
        setRowEnabled(magicButton, !b);
        setRowEnabled(tgButton, !b);
    }

    private void setRowEnabled(View row, boolean enabled) {
        if (row == null) return;
        row.setEnabled(enabled);
        row.setAlpha(enabled ? 1f : 0.55f);
    }

    // ---------------- network helper ----------------

    private interface ResultCallback {
        void onResult(Api.Result r);
        void onNetworkError();
    }

    /** POST JSON without absorbing Set-Cookie (session responses
     *  are saved atomically by onLoginOk). */
    private void post(final String path, final JSONObject body,
                      final ResultCallback cb) {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    final Api.Result r = Api.request(LoginActivity.this,
                            "POST", path, body, false, 15000, 30000);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing()) cb.onResult(r);
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (!isFinishing()) cb.onNetworkError();
                        }
                    });
                }
            }
        }, "quick-login").start();
    }

    private JSONObject deviceBody() throws Exception {
        JSONObject body = new JSONObject();
        body.put("deviceId", SessionStore.deviceId(this));
        body.put("deviceName", SessionStore.deviceName());
        return body;
    }

    private void showNetworkError() {
        showError(AuthStrings.t(this, AuthStrings.QR_NETWORK));
    }

    /**
     * Shared handling for session-issuing responses. expiredKey
     * is the human copy for a dead/replayed credential
     * (400/401/409/410); anything else keeps the server message
     * out of the UI and uses the same copy, since raw error
     * codes help nobody on a login page.
     */
    private void handleSessionResult(Api.Result r, String email,
                                     int expiredKey) {
        setBusy(false);
        if (r.ok() && r.json != null && r.json.optBoolean("ok", true)
                && r.json.optString("token", "").length() > 0) {
            onLoginOk(r, email);
        } else if (r.status == 429) {
            showError("尝试次数太多，请稍后再试");
        } else {
            showError(AuthStrings.t(this, expiredKey));
        }
    }

    // ---------------- OAuth ----------------

    private void startOAuth() {
        if (busy) return;
        errorView.setVisibility(View.GONE);
        String url = QuickLogin.beginOAuth(this);
        if (url == null) {
            showError(AuthStrings.t(this, AuthStrings.SESSION_BROKEN));
            return;
        }
        // System browser / Custom Tab: shares the browser's
        // website session. Never a WebView.
        if (!QuickLogin.openInBrowser(this, url)) {
            QuickLogin.clearPending(this);
            showError(AuthStrings.t(this, AuthStrings.BROWSER_FAILED));
        }
    }

    private void handleDeepLink(Uri uri) {
        if (uri == null) return;
        if (QuickLogin.isOAuthCallback(uri)) {
            handleOAuthCallback(uri);
        } else if (QuickLogin.isMagicLink(uri)) {
            String token = QuickLogin.magicToken(uri);
            if (token.length() == 0) {
                showError(AuthStrings.t(this, AuthStrings.MAGIC_EXPIRED));
            } else if (SessionStore.isLoggedIn(this)) {
                confirmMagicSwitch(token);
            } else {
                redeemMagic(token);
            }
        }
        // Anything else is not ours; the login page just shows.
    }

    private void handleOAuthCallback(Uri uri) {
        QuickLogin.Callback cb = QuickLogin.parseOAuthCallback(this, uri);
        if (cb.expired) {
            showNotice(AuthStrings.t(this, AuthStrings.OAUTH_FAILED));
            return;
        }
        if (!cb.stateOk) {
            // Forged/stale callback: refuse, keep the real
            // pending flow (if any) untouched.
            showNotice(AuthStrings.t(this, AuthStrings.OAUTH_MISMATCH));
            return;
        }
        if ("access_denied".equals(cb.error)) {
            showNotice(AuthStrings.t(this, AuthStrings.OAUTH_CANCELLED));
            return;
        }
        if (cb.code.length() == 0 || cb.verifier.length() == 0) {
            showError(AuthStrings.t(this, AuthStrings.OAUTH_FAILED));
            return;
        }
        setBusy(true);
        showNotice(AuthStrings.t(this, AuthStrings.SIGNING_IN));
        try {
            JSONObject body = deviceBody();
            body.put("code", cb.code);
            body.put("code_verifier", cb.verifier);
            body.put("redirect_uri", AppConfig.OAUTH_REDIRECT_URI);
            post(AppConfig.OAUTH_TOKEN_PATH, body, new ResultCallback() {
                @Override public void onResult(Api.Result r) {
                    handleSessionResult(r, "", AuthStrings.OAUTH_FAILED);
                }
                @Override public void onNetworkError() {
                    setBusy(false);
                    showNetworkError();
                }
            });
        } catch (Exception e) {
            setBusy(false);
            showError(AuthStrings.t(this, AuthStrings.OAUTH_FAILED));
        }
    }

    // ---------------- magic link ----------------

    private void requestMagic() {
        if (busy) return;
        final String email = emailInput.getText().toString().trim();
        errorView.setVisibility(View.GONE);
        if (email.length() == 0 || !email.contains("@")) {
            showNotice("请输入正确的邮箱地址");
            emailInput.requestFocus();
            return;
        }
        long waitMs = magicCooldownUntil - System.currentTimeMillis();
        if (waitMs > 0) {
            showNotice(AuthStrings.t(this, AuthStrings.MAGIC_WAIT)
                    + " " + ((waitMs + 999) / 1000) + "s");
            return;
        }
        setBusy(true);
        try {
            JSONObject body = new JSONObject();
            body.put("email", email);
            post(AppConfig.MAGIC_REQUEST_PATH, body, new ResultCallback() {
                @Override public void onResult(Api.Result r) {
                    setBusy(false);
                    if (r.status == 501
                            || "magic_unavailable".equals(r.errorCode())) {
                        QuickLogin.markMagicUnavailable(
                                LoginActivity.this);
                        magicButton.setVisibility(View.GONE);
                        showNotice(AuthStrings.t(LoginActivity.this,
                                AuthStrings.MAGIC_UNAVAILABLE));
                        return;
                    }
                    if (r.status == 429) {
                        showError("尝试次数太多，请稍后再试");
                        return;
                    }
                    // Constant success copy either way: never
                    // reveal whether the email is registered.
                    magicCooldownUntil =
                            System.currentTimeMillis() + 60000;
                    tickMagicCooldown();
                    showNotice(AuthStrings.t(LoginActivity.this,
                            AuthStrings.MAGIC_SENT));
                }
                @Override public void onNetworkError() {
                    setBusy(false);
                    showNetworkError();
                }
            });
        } catch (Exception e) {
            setBusy(false);
            showNetworkError();
        }
    }

    private void tickMagicCooldown() {
        long waitMs = magicCooldownUntil - System.currentTimeMillis();
        if (waitMs <= 0) {
            magicLabel.setText(AuthStrings.t(this, AuthStrings.MAGIC_BTN));
            setRowEnabled(magicButton, !busy);
            return;
        }
        magicLabel.setText(AuthStrings.t(this, AuthStrings.MAGIC_BTN)
                + " (" + ((waitMs + 999) / 1000) + "s)");
        setRowEnabled(magicButton, false);
        handler.postDelayed(new Runnable() {
            @Override public void run() { tickMagicCooldown(); }
        }, 1000);
    }

    private void confirmMagicSwitch(final String token) {
        new AlertDialog.Builder(this)
                .setTitle(AuthStrings.t(this, AuthStrings.MAGIC_BTN))
                .setMessage(AuthStrings.t(this, AuthStrings.MAGIC_SWITCH))
                .setPositiveButton(
                        AuthStrings.t(this, AuthStrings.QR_CONFIRM),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    DialogInterface d, int w) {
                                redeemMagic(token);
                            }
                        })
                .setNegativeButton(
                        AuthStrings.t(this, AuthStrings.QR_CANCEL), null)
                .show();
    }

    private void redeemMagic(String token) {
        if (busy) return;
        setBusy(true);
        showNotice(AuthStrings.t(this, AuthStrings.SIGNING_IN));
        try {
            JSONObject body = deviceBody();
            body.put("token", token);
            post(AppConfig.MAGIC_REDEEM_PATH, body, new ResultCallback() {
                @Override public void onResult(Api.Result r) {
                    handleSessionResult(r, "", AuthStrings.MAGIC_EXPIRED);
                }
                @Override public void onNetworkError() {
                    setBusy(false);
                    showNetworkError();
                }
            });
        } catch (Exception e) {
            setBusy(false);
            showError(AuthStrings.t(this, AuthStrings.MAGIC_EXPIRED));
        }
    }

    // ---------------- Telegram ----------------

    private void startTelegram() {
        if (busy || tgCode.length() > 0) return;
        errorView.setVisibility(View.GONE);
        setBusy(true);
        try {
            post(AppConfig.TELEGRAM_START_PATH, deviceBody(),
                    new ResultCallback() {
                @Override public void onResult(Api.Result r) {
                    setBusy(false);
                    if (r.status == 501
                            || "telegram_unavailable".equals(
                                    r.errorCode())) {
                        QuickLogin.markTelegramUnavailable(
                                LoginActivity.this);
                        tgButton.setVisibility(View.GONE);
                        showNotice(AuthStrings.t(LoginActivity.this,
                                AuthStrings.TG_UNAVAILABLE));
                        return;
                    }
                    String code = r.json == null ? ""
                            : r.json.optString("code", "");
                    String url = r.json == null ? ""
                            : r.json.optString("url", "");
                    if (!r.ok() || code.length() == 0
                            || url.length() == 0) {
                        showError(AuthStrings.t(LoginActivity.this,
                                AuthStrings.TG_EXPIRED));
                        return;
                    }
                    long expiresIn = r.json.optLong("expiresIn", 300);
                    if (expiresIn <= 0) expiresIn = 300;
                    tgCode = code;
                    tgDeadline = System.currentTimeMillis()
                            + expiresIn * 1000L;
                    tgPendingBlock.setVisibility(View.VISIBLE);
                    // t.me opens the Telegram app when installed,
                    // the browser otherwise.
                    if (!QuickLogin.openInBrowser(
                            LoginActivity.this, url)) {
                        showError(AuthStrings.t(LoginActivity.this,
                                AuthStrings.BROWSER_FAILED));
                    }
                    scheduleTelegramPoll(2000);
                }
                @Override public void onNetworkError() {
                    setBusy(false);
                    showNetworkError();
                }
            });
        } catch (Exception e) {
            setBusy(false);
            showNetworkError();
        }
    }

    private void scheduleTelegramPoll(long delayMs) {
        if (tgCode.length() == 0 || tgPolling) return;
        tgPolling = true;
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                tgPolling = false;
                pollTelegram();
            }
        }, delayMs);
    }

    private void pollTelegram() {
        if (tgCode.length() == 0 || isFinishing()) return;
        if (System.currentTimeMillis() > tgDeadline) {
            endTelegram();
            showNotice(AuthStrings.t(this, AuthStrings.TG_EXPIRED));
            return;
        }
        final String code = tgCode;
        try {
            JSONObject body = deviceBody();
            body.put("code", code);
            post(AppConfig.TELEGRAM_REDEEM_PATH, body, new ResultCallback() {
                @Override public void onResult(Api.Result r) {
                    if (!code.equals(tgCode)) return; // cancelled
                    if (r.status == 202) {
                        scheduleTelegramPoll(2000);
                        return;
                    }
                    endTelegram();
                    if (r.ok() && r.json != null
                            && r.json.optString("token", "").length() > 0) {
                        setBusy(true);
                        handleSessionResult(r, "", AuthStrings.TG_EXPIRED);
                    } else if (r.status == 410) {
                        showNotice(AuthStrings.t(LoginActivity.this,
                                AuthStrings.TG_EXPIRED));
                    } else if (r.status == 403
                            || "denied".equals(r.errorCode())
                            || "access_denied".equals(r.errorCode())) {
                        showNotice(AuthStrings.t(LoginActivity.this,
                                AuthStrings.TG_DENIED));
                    } else {
                        showError(AuthStrings.t(LoginActivity.this,
                                AuthStrings.TG_EXPIRED));
                    }
                }
                @Override public void onNetworkError() {
                    if (!code.equals(tgCode)) return;
                    // Transient: keep polling until the ticket
                    // deadline; the waiting block stays up.
                    scheduleTelegramPoll(2000);
                }
            });
        } catch (Exception e) {
            scheduleTelegramPoll(2000);
        }
    }

    private void cancelTelegram() {
        endTelegram();
        showNotice(AuthStrings.t(this, AuthStrings.QR_CANCELLED));
    }

    private void endTelegram() {
        tgCode = "";
        tgDeadline = 0;
        if (tgPendingBlock != null) {
            tgPendingBlock.setVisibility(View.GONE);
        }
    }

    // ---------------- password login ----------------

    private void doLogin() {
        if (busy) return;
        final String email = emailInput.getText().toString().trim();
        final String password = passwordInput.getText().toString();
        errorView.setVisibility(View.GONE);
        if (email.length() == 0 || !email.contains("@")) {
            showError("请输入正确的邮箱地址");
            emailInput.requestFocus();
            return;
        }
        if (password.length() == 0) {
            showError("请输入密码");
            passwordInput.requestFocus();
            return;
        }
        setBusy(true);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("email", email);
                    body.put("password", password);
                    body.put("deviceId", SessionStore.deviceId(LoginActivity.this));
                    body.put("deviceName", SessionStore.deviceName());
                    final Api.Result r = Api.request(LoginActivity.this,
                            "POST", "/api/app/login", body,
                            false, 15000, 30000);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            setBusy(false);
                            if (r.ok() && r.json != null && r.json.optBoolean("ok", true)) {
                                onLoginOk(r, email);
                            } else if (r.status == 401 || r.status == 403) {
                                showError("邮箱或密码不对，请检查后重试");
                            } else if (r.status == 429) {
                                showError("尝试次数太多，请稍后再试");
                            } else if (r.status == 404) {
                                showError("登录接口还没上线（404），请稍后再试，或先打开网页版");
                            } else {
                                showError(r.message());
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            setBusy(false);
                            showError("连不上服务器，请检查网络。"
                                    + (ProxyManager.isEnabled(LoginActivity.this)
                                        ? "你开启了代理，可能是节点连不上，可以在代理设置里测试连接。"
                                        : "在非自由网络下可能需要先打开代理设置。"));
                        }
                    });
                }
            }
        }, "login").start();
    }

    private void onLoginOk(Api.Result r, String email) {
        JSONObject j = r.json;
        String token = j.optString("token", "");
        JSONObject user = j.optJSONObject("user");
        String userId = user == null ? "" : user.optString("id", "");
        String userEmail = user == null ? email : user.optString("email", email);
        String displayName = user == null ? "" : user.optString("displayName", "");
        long expiresAt = SessionStore.parseExpiresAt(j);
        // Fresh session state from this response only (attributes
        // preserved); saved atomically with the token. The old
        // account's cookies never merge into the new login.
        String[] merged = Api.mergedCookieState("", null, r.rawSetCookies);
        if (token.length() == 0
                || SessionStore.sessionValue(merged[0]).length() == 0) {
            showError(AuthStrings.t(this, AuthStrings.SESSION_BROKEN));
            return;
        }
        boolean saved = SessionStore.save(this, token, merged[0], merged[1],
                userId, userEmail, displayName, expiresAt);
        if (!saved) {
            // Encryption failed: never fall back to plaintext.
            showError(AuthStrings.t(this, AuthStrings.SESSION_BROKEN));
            return;
        }
        Api.resetCsrf();
        Api.setCsrf(j.optString("csrfToken", ""));
        BiometricGate.markUnlocked();
        CrashGuard.clearSafeMode(this);
        endTelegram();
        WebActivity.injectSessionCookie(this);
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show();
        Intent i = new Intent(this, MainActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Returning from proxy settings: re-apply only when changed
        // (apply restarts the engine; do not churn it every resume).
        String sig = ProxyManager.configSignature(this);
        if (!sig.equals(lastProxySignature)) {
            lastProxySignature = sig;
            ProxyManager.apply(this, null);
        }
        // Back from Telegram: poll right away instead of waiting
        // out the interval.
        if (tgCode.length() > 0) scheduleTelegramPoll(300);
        if (magicCooldownUntil > System.currentTimeMillis()) {
            tickMagicCooldown();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        // Polling only while the page is visible; onResume
        // re-arms it. The ticket deadline still applies.
        handler.removeCallbacksAndMessages(null);
        tgPolling = false;
    }
}
