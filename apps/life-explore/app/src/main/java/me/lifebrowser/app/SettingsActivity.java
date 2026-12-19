package me.lifebrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

/** Life Explore settings page: search engine, homepage, clear data, about. */
public class SettingsActivity extends Activity {

    private SharedPreferences prefs;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        prefs = getSharedPreferences("life_browser", MODE_PRIVATE);
        applyTheme();
        try {
            android.view.ViewGroup page0 = (android.view.ViewGroup)
                    ((android.view.ViewGroup) findViewById(android.R.id.content)).getChildAt(0);
            android.widget.Button updBtn = new android.widget.Button(this);
            updBtn.setText("检查更新（当前 " + UpdateManager.currentVersion(this) + "）");
            updBtn.setAllCaps(false);
            updBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            updBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            updBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { UpdateManager.checkManual(SettingsActivity.this); }
            });
            page0.addView(updBtn, 1);
            final android.widget.Button iconBtn = new android.widget.Button(this);
            iconBtn.setAllCaps(false);
            iconBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            iconBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            final Runnable[] label = new Runnable[1];
            label[0] = new Runnable() {
                @Override public void run() {
                    String v = IconTheme.pref(SettingsActivity.this);
                    iconBtn.setText("桌面图标："
                            + ("dark".equals(v) ? "黑色" : "light".equals(v) ? "白色" : "跟随系统")
                            + "（点按切换）");
                }
            };
            label[0].run();
            iconBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String cur = IconTheme.pref(SettingsActivity.this);
                    String next = "auto".equals(cur) ? "light"
                            : "light".equals(cur) ? "dark" : "auto";
                    IconTheme.setPref(SettingsActivity.this, next);
                    label[0].run();
                    Toast.makeText(SettingsActivity.this,
                            "桌面图标已切换，回到桌面看看", Toast.LENGTH_SHORT).show();
                }
            });
            page0.addView(iconBtn, 2);
        } catch (Exception ignored) { }

        final RadioGroup rg = findViewById(R.id.rg_engine);
        String engine = prefs.getString("search_engine", "baidu"); // 1.1.4: Baidu default
        if ("baidu".equals(engine)) ((RadioButton) findViewById(R.id.rb_baidu)).setChecked(true);
        else if ("bing_cn".equals(engine) || "bing".equals(engine)) ((RadioButton) findViewById(R.id.rb_bing)).setChecked(true);
        else if ("bing_global".equals(engine)) ((RadioButton) findViewById(R.id.rb_bing_global)).setChecked(true);
        else if ("duckduckgo".equals(engine)) ((RadioButton) findViewById(R.id.rb_duck)).setChecked(true);
        else ((RadioButton) findViewById(R.id.rb_google)).setChecked(true);
        rg.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup group, int checkedId) {
                String e = "baidu";
                if (checkedId == R.id.rb_bing) e = "bing_cn";
                else if (checkedId == R.id.rb_bing_global) e = "bing_global";
                else if (checkedId == R.id.rb_google) e = "google";
                else if (checkedId == R.id.rb_duck) e = "duckduckgo";
                prefs.edit().putString("search_engine", e).apply();
                Toast.makeText(SettingsActivity.this, "默认搜索引擎已保存", Toast.LENGTH_SHORT).show();
            }
        });

        final EditText etHomepage = findViewById(R.id.et_homepage);
        etHomepage.setText(prefs.getString("homepage", ""));
        etHomepage.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (!hasFocus) {
                    prefs.edit().putString("homepage", etHomepage.getText().toString().trim()).apply();
                }
            }
        });

        // 2.0.1 保持登录状态: default keeps Cookie + site data.
        // Clear-cache previously called WebStorage.deleteAllData(),
        // wiping localStorage login tokens -> 登录态会掉. Cache clear
        // now touches cache only; cookie/site-data are separate,
        // warned, confirmed actions.
        try {
            android.view.ViewGroup rootView0 =
                    (android.view.ViewGroup) findViewById(R.id.btn_clear_history).getParent();
            TextView keepNote = new TextView(this);
            keepNote.setText("保持登录状态（默认开启）：Cookie 和网站数据会一直保留，"
                    + "重启、更新、切换内核都不会退出登录。清缓存不会影响登录；"
                    + "只有清除 Cookie 或网站数据才会退出已登录的网站。");
            keepNote.setTextSize(13);
            keepNote.setTextColor(effectiveDark() ? 0xFF9AA3B2 : 0xFF68707D);
            keepNote.setPadding(0, 8, 0, 8);
            rootView0.addView(keepNote,
                    rootView0.indexOfChild(findViewById(R.id.btn_clear_history)));
            android.widget.Button bmBtn = new android.widget.Button(this);
            bmBtn.setText("常驻书签页（" + BookmarkStore.load(this).size() + "）");
            bmBtn.setAllCaps(false);
            bmBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            bmBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            bmBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(new android.content.Intent(
                            SettingsActivity.this, BookmarksActivity.class));
                }
            });
            rootView0.addView(bmBtn,
                    rootView0.indexOfChild(findViewById(R.id.btn_clear_history)));
        } catch (Exception ignored) { }
        findViewById(R.id.btn_clear_history).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().putString("history", "").commit();
                Toast.makeText(SettingsActivity.this, "历史记录已清空（不影响登录）",
                        Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btn_clear_cookies).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(SettingsActivity.this, SiteTheme.dialogTheme(SettingsActivity.this))
                        .setTitle("清除 Cookie？")
                        .setMessage("会退出系统内核里已登录的网站。Gecko 内核的登录是分开存的，不受影响。确定清除吗？")
                        .setPositiveButton("清除", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                CookieManager.getInstance().removeAllCookies(null);
                                CookieManager.getInstance().flush();
                                Toast.makeText(SettingsActivity.this, "Cookie 已清除",
                                        Toast.LENGTH_SHORT).show();
                            }
                        })
                        .setNegativeButton("取消", null).show();
            }
        });
        findViewById(R.id.btn_clear_cache).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Cache ONLY. Never WebStorage.deleteAllData() here:
                // that deletes localStorage/IndexedDB login tokens.
                try { new WebView(SettingsActivity.this).clearCache(true); }
                catch (Exception ignored) { }
                Toast.makeText(SettingsActivity.this, "网页缓存已清除（登录状态保留）",
                        Toast.LENGTH_SHORT).show();
            }
        });
        try {
            android.view.ViewGroup rootView1 =
                    (android.view.ViewGroup) findViewById(R.id.btn_clear_cache).getParent();
            android.widget.Button siteBtn = new android.widget.Button(this);
            siteBtn.setText("清除网站数据（会退出登录，慎用）");
            siteBtn.setAllCaps(false);
            siteBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            siteBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            siteBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new AlertDialog.Builder(SettingsActivity.this, SiteTheme.dialogTheme(SettingsActivity.this))
                            .setTitle("清除网站数据？")
                            .setMessage("会删掉系统内核的 localStorage 等网站数据，很多网站会退出登录。确定清除吗？")
                            .setPositiveButton("清除", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    WebStorage.getInstance().deleteAllData();
                                    Toast.makeText(SettingsActivity.this,
                                            "网站数据已清除", Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("取消", null).show();
                }
            });
            rootView1.addView(siteBtn,
                    rootView1.indexOfChild(findViewById(R.id.btn_clear_cache)) + 1);
        } catch (Exception ignored) { }

        // 2.1.2: address bar position + single-site data clear.
        try {
            android.view.ViewGroup rootView69 =
                    (android.view.ViewGroup) findViewById(R.id.btn_clear_cache).getParent();
            final android.widget.Button addrBtn = new android.widget.Button(this);
            addrBtn.setAllCaps(false);
            addrBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            addrBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            addrBtn.setText("地址栏位置：" + (prefs.getBoolean("address_bar_bottom", false) ? "底部" : "顶部") + "（点按切换）");
            addrBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    boolean bottom = !prefs.getBoolean("address_bar_bottom", false);
                    prefs.edit().putBoolean("address_bar_bottom", bottom).apply();
                    addrBtn.setText("地址栏位置：" + (bottom ? "底部" : "顶部") + "（点按切换）");
                    Toast.makeText(SettingsActivity.this, "已保存，返回浏览器生效", Toast.LENGTH_SHORT).show();
                }
            });
            rootView69.addView(addrBtn, rootView69.indexOfChild(findViewById(R.id.btn_clear_cache)) + 2);
            android.widget.Button singleBtn = new android.widget.Button(this);
            singleBtn.setText("清除单个网站数据（按域名）");
            singleBtn.setAllCaps(false);
            singleBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            singleBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            singleBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    final EditText et = new EditText(SettingsActivity.this);
                    et.setHint("example.com");
                    new AlertDialog.Builder(SettingsActivity.this, SiteTheme.dialogTheme(SettingsActivity.this))
                            .setTitle("清除单个网站数据")
                            .setMessage("只清除该域名的网站数据与 Cookie（会退出该站登录），其他网站不受影响。Gecko 内核数据分开存，不受影响。")
                            .setView(et)
                            .setPositiveButton("清除", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    String host = et.getText().toString().trim().toLowerCase()
                                            .replace("https://", "").replace("http://", "");
                                    int slash = host.indexOf('/');
                                    if (slash >= 0) host = host.substring(0, slash);
                                    if (host.length() == 0) return;
                                    try {
                                        WebStorage.getInstance().deleteOrigin("https://" + host);
                                        WebStorage.getInstance().deleteOrigin("http://" + host);
                                    } catch (Exception ignored) { }
                                    try {
                                        CookieManager cm = CookieManager.getInstance();
                                        String cookies = cm.getCookie("https://" + host);
                                        if (cookies != null) {
                                            for (String pair : cookies.split(";")) {
                                                String name = pair.split("=", 2)[0].trim();
                                                if (name.length() > 0) {
                                                    cm.setCookie("https://" + host,
                                                            name + "=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/");
                                                    cm.setCookie("https://" + host,
                                                            name + "=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/; Domain=" + host);
                                                }
                                            }
                                        }
                                        cm.flush();
                                    } catch (Exception ignored) { }
                                    Toast.makeText(SettingsActivity.this,
                                            "已清除 " + host + " 的网站数据", Toast.LENGTH_SHORT).show();
                                }
                            })
                            .setNegativeButton("取消", null).show();
                }
            });
            rootView69.addView(singleBtn, rootView69.indexOfChild(addrBtn) + 1);
        } catch (Exception ignored) { }

        String version = "1.0.0";
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            version = pi.versionName + " (" + pi.versionCode + ")";
        } catch (PackageManager.NameNotFoundException ignored) { }
        ((TextView) findViewById(R.id.tv_about)).setText(
                "Life Explore " + version + (EngineFlavor.HAS_GECKO ? " 双引擎版" : " 轻量版") + "\n"
                + (EngineFlavor.HAS_GECKO
                    ? "双内核：系统 WebView（Chromium）/ Gecko（火狐），设置里可切换\n"
                    : "独立浏览器，内核为系统 WebView（Chromium）\n")
                + "无账号同步、无扩展、无云端密码管理（见 BUILD.md 路线图）\n"
                + "书签 / 历史记录只保存在本机，不上传到任何服务器。");

        // Kernel selector (2.0.0, Gecko edition only): WebView vs Gecko.
        if (EngineFlavor.HAS_GECKO) {
            try {
                android.view.ViewGroup rootView2 = (android.view.ViewGroup) findViewById(R.id.btn_back).getParent();
                TextView kLabel = new TextView(this);
                kLabel.setText("浏览器内核");
                kLabel.setTextSize(16);
                kLabel.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
                kLabel.setPadding(0, 24, 0, 0);
                RadioGroup rgKernel = new RadioGroup(this);
                rgKernel.setOrientation(RadioGroup.VERTICAL);
                final String[] kvals = {"webview", "gecko"};
                final String[] knames = {
                    "系统内核（Chromium，兼容性好，推荐大陆用户）",
                    "Gecko 内核（火狐，隐私/扩展更好，海外用户可选）"};
                String kcur = prefs.getString("kernel_engine", "webview");
                for (int i = 0; i < kvals.length; i++) {
                    RadioButton rb = new RadioButton(this);
                    rb.setId(2000 + i);
                    rb.setText(knames[i]);
                    rb.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
                    if (kvals[i].equals(kcur)) rb.setChecked(true);
                    rgKernel.addView(rb);
                }
                rgKernel.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(RadioGroup g, int checkedId) {
                        prefs.edit().putString("kernel_engine", kvals[checkedId - 2000]).apply();
                        Toast.makeText(SettingsActivity.this,
                                "内核已保存，返回浏览器后切换（页面会重新打开）",
                                Toast.LENGTH_LONG).show();
                    }
                });
                int idx = rootView2.indexOfChild(findViewById(R.id.btn_back));
                rootView2.addView(rgKernel, idx);
                rootView2.addView(kLabel, idx);
            } catch (Exception ignored) { }
        }

        // 2.0.2 打开链接: built-in first by default; external is the
        // user's explicit choice. Shared prefs = both engines and
        // both editions follow the same setting.
        try {
            android.view.ViewGroup rootView3 = (android.view.ViewGroup) findViewById(R.id.btn_back).getParent();
            TextView linkLabel = new TextView(this);
            linkLabel.setText("打开链接");
            linkLabel.setTextSize(16);
            linkLabel.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            linkLabel.setPadding(0, 24, 0, 0);
            RadioGroup rgLink = new RadioGroup(this);
            rgLink.setOrientation(RadioGroup.VERTICAL);
            final String[] lvals = {"internal", "external"};
            final String[] lnames = {
                "内置浏览器（默认，链接先在 Life Explore 里打开）",
                "外部浏览器（点链接跳到手机上的其他浏览器）"};
            String lcur = prefs.getString(LinkRouter.PREF_MODE, "internal");
            for (int i = 0; i < lvals.length; i++) {
                RadioButton rb = new RadioButton(this);
                rb.setId(3000 + i);
                rb.setText(lnames[i]);
                rb.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
                if (lvals[i].equals(lcur)) rb.setChecked(true);
                rgLink.addView(rb);
            }
            rgLink.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(RadioGroup g, int checkedId) {
                    prefs.edit().putString(LinkRouter.PREF_MODE,
                            lvals[checkedId - 3000]).apply();
                    Toast.makeText(SettingsActivity.this,
                            "打开链接方式已保存", Toast.LENGTH_SHORT).show();
                }
            });
            TextView linkNote = new TextView(this);
            linkNote.setText("不管选哪种：长按链接和菜单里都能临时改用另一种打开；"
                    + AppConfig.OWN_DOMAIN + " 默认在内置浏览器打开，可在菜单选「用 " + AppConfig.COMPANION_NAME + " 打开」；"
                    + "t.me 链接装了 Telegram 会跳 Telegram（长按可选内置打开）；"
                    + "电话/邮箱/支付 App 链接和 .apk 下载按系统方式处理。");
            linkNote.setTextSize(13);
            linkNote.setTextColor(effectiveDark() ? 0xFF9AA3B2 : 0xFF68707D);
            linkNote.setPadding(0, 8, 0, 8);
            Button dlBtn = new Button(this);
            dlBtn.setText("下载 / 帮助页（内置浏览器打开，长按用外部浏览器）");
            dlBtn.setAllCaps(false);
            dlBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            dlBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            dlBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    android.content.Intent i = new android.content.Intent(
                            SettingsActivity.this, MainActivity.class);
                    i.setAction(android.content.Intent.ACTION_VIEW);
                    i.setData(android.net.Uri.parse(
                            AppConfig.UPDATE_BASE_URL));
                    startActivity(i);
                    finish();
                }
            });
            dlBtn.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    LinkRouter.openExternalBrowser(SettingsActivity.this,
                            AppConfig.UPDATE_BASE_URL);
                    return true;
                }
            });
            int idx3 = rootView3.indexOfChild(findViewById(R.id.btn_back));
            rootView3.addView(dlBtn, idx3);
            rootView3.addView(linkNote, idx3);
            rootView3.addView(rgLink, idx3);
            rootView3.addView(linkLabel, idx3);
        } catch (Exception ignored) { }

        // Proxy settings entry (1.1.0)
        try {
            android.view.ViewGroup rootView = (android.view.ViewGroup) findViewById(R.id.btn_back).getParent();
            Button proxyBtn = new Button(this);
            proxyBtn.setText("代理设置（" + ProxyManager.statusText(this) + "）");
            proxyBtn.setAllCaps(false);
            proxyBtn.setTextColor(effectiveDark() ? 0xFFF2F4F7 : 0xFF171A21);
            proxyBtn.setBackgroundColor(effectiveDark() ? 0xFF22262F : 0xFFEEF1F5);
            proxyBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(new android.content.Intent(
                            SettingsActivity.this, ProxySettingsActivity.class));
                }
            });
            rootView.addView(proxyBtn, rootView.indexOfChild(findViewById(R.id.btn_back)));
        } catch (Exception ignored) { }

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
    }

    private boolean effectiveDark() {
        boolean systemDark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        String pref = prefs.getString("dark_mode_pref", "system");
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        return systemDark;
    }

    /** Recolour the whole settings page for dark/light (layout was
     *  hardcoded light). Also adds 主题 tri-state selector. */
    private void applyTheme() {
        final boolean dark = effectiveDark();
        final int bg = dark ? 0xFF101216 : 0xFFF7F8FA;
        final int fg = dark ? 0xFFF2F4F7 : 0xFF171A21;
        final int sub = dark ? 0xFF9AA3B2 : 0xFF68707D;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        android.view.View root = findViewById(android.R.id.content);
        recolour(root, bg, fg, sub, dark);
        // Theme selector inserted at top of the page.
        try {
            android.view.ViewGroup page = (android.view.ViewGroup)
                    ((android.view.ViewGroup) root).getChildAt(0);
            TextView label = new TextView(this);
            label.setText("主题");
            label.setTextSize(16);
            label.setTextColor(fg);
            label.setPadding(0, 24, 0, 0);
            RadioGroup rgTheme = new RadioGroup(this);
            rgTheme.setOrientation(RadioGroup.VERTICAL);
            final String[] vals = {"system", "off", "on"};
            final String[] names = {"跟随系统（默认）", "浅色", "深色"};
            String cur = prefs.getString("dark_mode_pref", "system");
            for (int i = 0; i < vals.length; i++) {
                RadioButton rb = new RadioButton(this);
                rb.setId(1000 + i);
                rb.setText(names[i]);
                rb.setTextColor(fg);
                if (vals[i].equals(cur)) rb.setChecked(true);
                rgTheme.addView(rb);
            }
            rgTheme.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(RadioGroup g, int checkedId) {
                    prefs.edit().putString("dark_mode_pref", vals[checkedId - 1000]).apply();
                    Toast.makeText(SettingsActivity.this, "主题已保存，返回浏览器生效",
                            Toast.LENGTH_SHORT).show();
                    recreate();
                }
            });
            page.addView(rgTheme, 1);
            page.addView(label, 1);
            // 2.1.1 网页深色: tell sites prefers-color-scheme; sites
            // with own dark theme render dark, others can invert.
            TextView wLabel = new TextView(this);
            wLabel.setText("网页深色");
            wLabel.setTextSize(16);
            wLabel.setTextColor(fg);
            wLabel.setPadding(0, 24, 0, 0);
            RadioGroup rgWeb = new RadioGroup(this);
            rgWeb.setOrientation(RadioGroup.VERTICAL);
            final String[] wvals = {"system", "light", "dark", "invert"};
            final String[] wnames = {
                "跟随系统（默认，告诉网站你的深浅色偏好）",
                "浅色（网站始终浅色）",
                "深色（支持深色的网站变深色，如 GitHub/谷歌/必应）",
                "自动反色（不支持深色的网站也强制变深）"};
            String wcur = prefs.getString(SiteTheme.PREF_WEB_DARK, "system");
            for (int i = 0; i < wvals.length; i++) {
                RadioButton rb = new RadioButton(this);
                rb.setId(4000 + i);
                rb.setText(wnames[i]);
                rb.setTextColor(fg);
                if (wvals[i].equals(wcur)) rb.setChecked(true);
                rgWeb.addView(rb);
            }
            rgWeb.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(RadioGroup g, int checkedId) {
                    prefs.edit().putString(SiteTheme.PREF_WEB_DARK,
                            wvals[checkedId - 4000]).apply();
                    Toast.makeText(SettingsActivity.this,
                            "网页深色已保存，返回浏览器后当前页会重新打开",
                            Toast.LENGTH_SHORT).show();
                }
            });
            TextView wNote = new TextView(this);
            wNote.setText("浏览器顶栏还会跟随网站的主题色（theme-color）变色，"
                    + "像谷歌/必应那样；Gecko 内核自动反色按深色处理。");
            wNote.setTextSize(13);
            wNote.setTextColor(sub);
            wNote.setPadding(0, 8, 0, 8);
            page.addView(wNote, 2);
            page.addView(rgWeb, 2);
            page.addView(wLabel, 2);
        } catch (Exception ignored) {}
    }

    private void recolour(android.view.View v, int bg, int fg, int sub, boolean dark) {
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            // Only the page root gets the bg; inner groups stay transparent.
            if (g.getParent() instanceof android.view.View
                    && ((android.view.View) g.getParent()).getId() == android.R.id.content)
                g.setBackgroundColor(bg);
            for (int i = 0; i < g.getChildCount(); i++)
                recolour(g.getChildAt(i), bg, fg, sub, dark);
            return;
        }
        if (v instanceof Button) {
            ((Button) v).setTextColor(fg);
            ((Button) v).setBackgroundColor(dark ? 0xFF22262F : 0xFFEEF1F5);
        } else if (v instanceof EditText) {
            ((EditText) v).setTextColor(fg);
            ((EditText) v).setHintTextColor(sub);
        } else if (v instanceof TextView) {
            ((TextView) v).setTextColor(
                    ((TextView) v).getTextSize() < 15 * getResources().getDisplayMetrics().scaledDensity
                            ? sub : fg);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        EditText etHomepage = findViewById(R.id.et_homepage);
        if (etHomepage != null) {
            prefs.edit().putString("homepage", etHomepage.getText().toString().trim()).apply();
        }
    }
}
