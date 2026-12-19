package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * Small native settings / escape page. The main UI is the website
 * frontend; this page only carries what the web UI cannot:
 * link-opening preference, proxy settings, update check, version,
 * and logout. Reachable from the error overlay, the browser
 * panel overflow, and the login screen — never a trap.
 */
public class SettingsActivity extends Activity {
    private Ui ui;
    private UpdateChecker updateChecker;
    private TextView linkRowSub;
    private TextView floatingRowSub;
    private TextView biometricRowSub;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        updateChecker = new UpdateChecker(this);
        buildUi();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 24));
        scroll.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Ui.IconView back = new Ui.IconView(this, Ui.ICON_BACK, ui.fg).glyph(19);
        back.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        head.addView(back);
        TextView title = new TextView(this);
        title.setText("App 设置");
        title.setTextColor(ui.fg);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(Ui.dp(this, 6), 0, 0, 0);
        head.addView(title);
        root.addView(head);

        String name = SessionStore.displayName(this);
        String email = SessionStore.email(this);
        if (name.length() > 0 || email.length() > 0) {
            TextView acct = new TextView(this);
            acct.setText(name.length() > 0 ? name + "  ·  " + email : email);
            acct.setTextColor(ui.sub);
            acct.setTextSize(14);
            acct.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), 0, 0);
            root.addView(acct);
        }

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.box(ui.card, ui.border, 14, this));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = Ui.dp(this, 18);
        card.setLayoutParams(cardLp);

        linkRowSub = new TextView(this);
        card.addView(row(Ui.ICON_GLOBE, "打开链接", linkSubText(), linkRowSub,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        LinkRouter.showSettingDialog(SettingsActivity.this, new Runnable() {
                            @Override public void run() {
                                linkRowSub.setText(linkSubText());
                            }
                        });
                    }
                }));
        card.addView(divider());
        card.addView(row(Ui.ICON_PROXY, "代理设置", ProxyManager.statusText(this), null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                ProxySettingsActivity.class));
                    }
                }));
        card.addView(divider());
        floatingRowSub = new TextView(this);
        card.addView(row(Ui.ICON_CHAT,
                FloatingAssistant.t(this, FloatingAssistant.S_TITLE),
                FloatingAssistant.statusText(this), floatingRowSub,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                FloatingSettingsActivity.class));
                    }
                }));
        card.addView(divider());
        card.addView(row(Ui.ICON_DOWNLOAD,
                Downloads.t(this, Downloads.S_TITLE),
                Downloads.t(this, Downloads.S_LOCATION) + ": "
                        + Downloads.get(this).storageLabel(), null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(SettingsActivity.this,
                                DownloadsActivity.class));
                    }
                }));
        card.addView(divider());
        biometricRowSub = new TextView(this);
        card.addView(row(Ui.ICON_FINGERPRINT,
                AuthStrings.t(this, AuthStrings.BIO_SETTING),
                biometricSubText(), biometricRowSub,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        toggleBiometric();
                    }
                }));
        card.addView(divider());
        card.addView(row(Ui.ICON_QR,
                AuthStrings.t(this, AuthStrings.QR_TITLE),
                AuthStrings.t(this, AuthStrings.QR_SETTING_SUB), null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (SessionStore.isLoggedIn(SettingsActivity.this)) {
                            startActivity(new Intent(
                                    SettingsActivity.this,
                                    QrScanActivity.class));
                        } else {
                            Toast.makeText(SettingsActivity.this,
                                    AuthStrings.t(SettingsActivity.this,
                                            AuthStrings.LOGIN_FIRST),
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                }));
        card.addView(divider());
        card.addView(row(Ui.ICON_REFRESH, "检查更新",
                "当前版本 " + updateChecker.installedVersionName(), null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Toast.makeText(SettingsActivity.this, "正在检查更新…",
                                Toast.LENGTH_SHORT).show();
                        updateChecker.check(true);
                    }
                }));
        card.addView(divider());
        card.addView(row(Ui.ICON_INFO, "关于 Life",
                "版本 " + updateChecker.installedVersionName()
                        + "（网站前端 + 原生登录/代理）", null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        new AlertDialog.Builder(SettingsActivity.this)
                                .setTitle("Life " + updateChecker.installedVersionName())
                                .setMessage("主界面直接使用 BotWork 网站前端，"
                                        + "原生层提供登录、代理和链接打开方式。"
                                        + "\n在非自由网络下可能打不开，可以在代理设置里配置节点。")
                                .setPositiveButton("知道了", null)
                                .show();
                    }
                }));
        root.addView(card);

        if (SessionStore.isLoggedIn(this)) {
            TextView logout = new TextView(this);
            logout.setText("退出登录");
            logout.setTextColor(ui.danger);
            logout.setTextSize(16);
            logout.setGravity(Gravity.CENTER);
            logout.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
            logout.setBackground(ui.box(ui.card, ui.border, 14, this));
            LinearLayout.LayoutParams logoutLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            logoutLp.topMargin = Ui.dp(this, 16);
            logout.setLayoutParams(logoutLp);
            logout.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { confirmLogout(); }
            });
            root.addView(logout);
        }
        setContentView(scroll);
    }

    private String linkSubText() {
        return LinkRouter.preferExternal(this)
                ? "外部浏览器（BotWork 站内页面始终在 App 内）"
                : "内置浏览器（默认，外部浏览器在链接菜单里选）";
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(ui.border);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1)));
        lp.leftMargin = Ui.dp(this, 48);
        d.setLayoutParams(lp);
        return d;
    }

    private View row(int icon, String label, String sub, TextView subOut,
                     View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 13), Ui.dp(this, 12), Ui.dp(this, 13));
        row.setMinimumHeight(Ui.dp(this, 56));
        Ui.IconView iv = new Ui.IconView(this, icon, ui.fg).glyph(20);
        iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        row.addView(iv);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textsLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsLp.leftMargin = Ui.dp(this, 12);
        texts.setLayoutParams(textsLp);
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(ui.fg);
        l.setTextSize(16);
        texts.addView(l);
        TextView s = subOut != null ? subOut : new TextView(this);
        s.setText(sub);
        s.setTextColor(ui.sub);
        s.setTextSize(13);
        s.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(s);
        row.addView(texts);
        Ui.IconView chevron = new Ui.IconView(this, Ui.ICON_CHEVRON, ui.hint).glyph(16);
        chevron.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        row.addView(chevron);
        row.setOnClickListener(click);
        return row;
    }

    private String biometricSubText() {
        if (!SessionStore.isLoggedIn(this)) {
            return AuthStrings.t(this, AuthStrings.LOGIN_FIRST);
        }
        int avail = BiometricGate.availability(this);
        if (avail != BiometricGate.AVAILABLE
                && !BiometricGate.isEnabled(this)) {
            return BiometricGate.unavailableText(this, avail);
        }
        return AuthStrings.t(this, BiometricGate.isEnabled(this)
                ? AuthStrings.BIO_SUB_ON : AuthStrings.BIO_SUB_OFF);
    }

    private void toggleBiometric() {
        if (!SessionStore.isLoggedIn(this)) {
            Toast.makeText(this,
                    AuthStrings.t(this, AuthStrings.LOGIN_FIRST),
                    Toast.LENGTH_LONG).show();
            return;
        }
        final boolean turningOn = !BiometricGate.isEnabled(this);
        int avail = BiometricGate.availability(this);
        if (avail != BiometricGate.AVAILABLE) {
            if (!turningOn) {
                // Biometrics vanished (enrollment removed): let
                // the user turn the gate off instead of trapping
                // it on; password login remains the way in.
                BiometricGate.setEnabled(this, false);
                refreshBiometricRow();
                Toast.makeText(this,
                        AuthStrings.t(this, AuthStrings.BIO_OFF_TOAST),
                        Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this,
                        BiometricGate.unavailableText(this, avail),
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        // Enabling verifies once; disabling also verifies, so
        // someone holding the unlocked phone cannot silently
        // remove the gate. Failure changes nothing.
        BiometricGate.prompt(this,
                AuthStrings.t(this, turningOn
                        ? AuthStrings.BIO_VERIFY_ENABLE
                        : AuthStrings.BIO_SUB),
                new BiometricGate.Callback() {
            @Override public void onSuccess() {
                BiometricGate.setEnabled(SettingsActivity.this, turningOn);
                refreshBiometricRow();
                Toast.makeText(SettingsActivity.this,
                        AuthStrings.t(SettingsActivity.this, turningOn
                                ? AuthStrings.BIO_ON_TOAST
                                : AuthStrings.BIO_OFF_TOAST),
                        Toast.LENGTH_SHORT).show();
            }
            @Override public void onFallback(String message) {
                if (message != null && message.length() > 0) {
                    Toast.makeText(SettingsActivity.this, message,
                            Toast.LENGTH_LONG).show();
                }
            }
        });
    }

    private void refreshBiometricRow() {
        if (biometricRowSub != null) {
            biometricRowSub.setText(biometricSubText());
        }
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this)
                .setTitle("退出登录")
                .setMessage("退出后需要重新输入邮箱和密码登录。代理设置会保留。")
                .setPositiveButton("退出", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { doLogout(); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doLogout() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Api.request(SettingsActivity.this, "POST", "/api/app/logout",
                            new JSONObject());
                } catch (Exception ignored) {}
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        // Session only: email prefill + proxy stay,
                        // BotWork cookies + localStorage are cleared,
                        // third-party browser logins are kept.
                        SessionStore.clear(SettingsActivity.this);
                        Api.resetCsrf();
                        BiometricGate.resetUnlock();
                        WebActivity.clearWebSessionData(
                                SettingsActivity.this);
                        Intent i = new Intent(SettingsActivity.this, LoginActivity.class);
                        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                | Intent.FLAG_ACTIVITY_NEW_TASK);
                        startActivity(i);
                        finish();
                    }
                });
            }
        }, "logout").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (floatingRowSub != null) {
            floatingRowSub.setText(FloatingAssistant.statusText(this));
        }
        refreshBiometricRow();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (updateChecker != null) updateChecker.onActivityResult(requestCode);
    }

    @Override
    protected void onDestroy() {
        if (updateChecker != null) updateChecker.destroy();
        super.onDestroy();
    }
}
