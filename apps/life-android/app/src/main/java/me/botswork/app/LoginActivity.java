package me.botswork.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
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
 * Native login: POST /api/app/login {email,password,deviceId,
 * deviceName} -> {ok,token,expiresAt,user{...}} + Set-Cookie.
 * Token + cookie are stored encrypted (SessionStore). Proxy
 * settings stay reachable here: on a non-free network the user may
 * need the in-app proxy before login can even reach the server.
 */
public class LoginActivity extends Activity {
    private Ui ui;
    private EditText emailInput;
    private EditText passwordInput;
    private TextView errorView;
    private TextView loginButton;
    private ProgressBar progress;
    private boolean busy = false;
    private String lastProxySignature = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        // Start the saved proxy right away so the login request can
        // ride it (Api also waits for the local port when enabled).
        lastProxySignature = ProxyManager.configSignature(this);
        ProxyManager.apply(this, null);
        // Chromium warm-up in parallel with typing (no network).
        WebActivity.prewarm(this);
        buildUi();
        if (getIntent() != null && getIntent().getBooleanExtra("open_proxy_settings", false)) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
        }
        String email = SessionStore.email(this);
        if (email.length() > 0) emailInput.setText(email);
        if (getIntent() != null) {
            int notice = getIntent().getIntExtra("notice_key", -1);
            if (notice >= 0) showError(AuthStrings.t(this, notice));
            else if (getIntent().getBooleanExtra(
                    "biometric_fallback", false)) {
                showError(AuthStrings.t(this, AuthStrings.BIO_FAILED));
            }
        }
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(Ui.dp(this, 28), Ui.dp(this, 72), Ui.dp(this, 28), Ui.dp(this, 32));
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
        sub.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 36));
        root.addView(sub);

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
        errorView.setVisibility(View.GONE);
        errorView.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), 0);
        root.addView(errorView);

        loginButton = new TextView(this);
        loginButton.setText("登录");
        loginButton.setTextColor(ui.onAccent);
        loginButton.setTextSize(17);
        loginButton.setGravity(Gravity.CENTER);
        loginButton.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        loginButton.setBackground(ui.box(ui.accent, 0, 12, this));
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnLp.topMargin = Ui.dp(this, 24);
        loginButton.setLayoutParams(btnLp);
        loginButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { doLogin(); }
        });
        root.addView(loginButton);

        // Scan-to-sign-in on the website (2.0.24). Confirming
        // needs this app's Bearer token, so when signed out the
        // entry explains that plainly instead of dead-ending;
        // with a kept session (biometric fallback) it scans.
        TextView scanButton = new TextView(this);
        scanButton.setText(AuthStrings.t(this, AuthStrings.QR_TITLE));
        scanButton.setTextColor(ui.fg);
        scanButton.setTextSize(16);
        scanButton.setGravity(Gravity.CENTER);
        scanButton.setMinHeight(Ui.dp(this, 52));
        scanButton.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        scanButton.setBackground(ui.box(ui.card, ui.border, 12, this));
        LinearLayout.LayoutParams scanLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        scanLp.topMargin = Ui.dp(this, 12);
        scanButton.setLayoutParams(scanLp);
        scanButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (SessionStore.isLoggedIn(LoginActivity.this)) {
                    startActivity(new Intent(LoginActivity.this,
                            QrScanActivity.class));
                } else {
                    showError(AuthStrings.t(LoginActivity.this,
                            AuthStrings.QR_NEED_LOGIN));
                }
            }
        });
        root.addView(scanButton);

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
        linksLp.topMargin = Ui.dp(this, 14);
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

        setContentView(scroll);
    }

    private EditText input(String hintText, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hintText);
        e.setHintTextColor(ui.hint);
        e.setTextColor(ui.fg);
        e.setTextSize(16);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        e.setBackground(ui.box(ui.card, ui.border, 12, this));
        e.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return e;
    }

    private TextView linkButton(String label, View.OnClickListener click) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(ui.sub);
        t.setTextSize(15);
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        t.setOnClickListener(click);
        return t;
    }

    private void showError(String msg) {
        errorView.setText(msg);
        errorView.setVisibility(View.VISIBLE);
    }

    private void setBusy(boolean b) {
        busy = b;
        progress.setVisibility(b ? View.VISIBLE : View.GONE);
        loginButton.setEnabled(!b);
        loginButton.setAlpha(b ? 0.55f : 1f);
        loginButton.setText(b ? "正在登录…" : "登录");
    }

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
    }
}
