package me.lifebrowser.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.FileWriter;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import org.mozilla.geckoview.AllowOrDeny;
import org.mozilla.geckoview.GeckoResult;
import org.mozilla.geckoview.GeckoRuntime;
import org.mozilla.geckoview.GeckoRuntimeSettings;
import org.mozilla.geckoview.GeckoSession;
import org.mozilla.geckoview.GeckoSessionSettings;
import org.mozilla.geckoview.GeckoView;
import org.mozilla.geckoview.WebRequestError;
import org.mozilla.geckoview.WebResponse;

/**
 * Gecko kernel side of the dual-engine Life Explore 2.0.0 (Gecko
 * edition only; lite edition never compiles/loads this class at
 * runtime — MainActivity only redirects here when HAS_GECKO).
 * Shares prefs/bookmarks/history/proxy profiles with MainActivity.
 * Proxy: local Xray/forwarding port written into geckoview-config.yaml
 * prefs before runtime creation; changing proxy needs an app restart
 * (Gecko runtime is process-wide), prompted honestly.
 */
public class GeckoActivity extends Activity {

    private static class GTab {
        GeckoSession session;
        String title = "新标签";
        String url = MainActivity.HOME_PAGE;
        boolean incognito;
        boolean desktop;
        boolean canGoBack;
        boolean canGoForward;
        int themeColor; // 2.1.1 site theme-color, 0 = default chrome
        boolean pendingLoad; // 2.1.3 lazy restored tab
    }

    private SharedPreferences prefs;
    private boolean dark;
    private GeckoRuntime runtime;
    private GeckoView geckoView;
    private FrameLayout container;
    private EditText addressBar;
    private TextView tabCountView;
    private ProgressBar progressBar;
    private LinearLayout errorView;
    private TextView errorMsg;
    private String errorUrl;
    private StartPage startPage;
    private View startPageView;
    private View addressContainer;
    private View toolbarSpacer;
    private View homeBtn;
    private ImageButton bookmarkStarBtn;
    private View toolbarView;
    private View bottomView;
    private LinearLayout rootView;
    private ImageView lockIcon;
    private ImageButton menuBtn;
    private final java.util.List<ImageButton> bottomBtns =
            new java.util.ArrayList<ImageButton>();
    private int displayedChromeColor;
    private android.animation.ValueAnimator chromeAnimator;
    private String lastWebDarkPref = "";
    private static final int BOOKMARKS_REQUEST = 3201;
    private final List<GTab> tabs = new ArrayList<GTab>();
    private int current = -1;
    private String lastSearchQuery;
    private final android.os.Handler mainHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable pendingSearchTimeout = null;
    private int pendingSearchGen = 0;
    private String pendingSearchQuery = null;
    private GTab pendingSearchTab = null;
    private boolean pendingSearchCommitted = false;
    private String proxySignatureAtStart = "";
    private GeckoSession.PromptDelegate.FilePrompt pendingFilePrompt;
    // S8a: Gecko permission callback held until the Android system
    // permission result arrives; grant()/reject() only then.
    private static final int GECKO_PERMISSION_REQUEST = 2002;
    private GeckoSession.PermissionDelegate.Callback pendingGeckoPermissionCallback;
    private String[] pendingGeckoPermissions;
    private GeckoResult<GeckoSession.PromptDelegate.PromptResponse> pendingFileResult;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
    private int bg() { return dark ? 0xFF101216 : 0xFFF7F8FA; }
    private int fg() { return dark ? 0xFFF2F4F7 : 0xFF171A21; }
    private int sub() { return dark ? 0xFF9AA3B2 : 0xFF68707D; }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("life_browser", MODE_PRIVATE);
        IconTheme.apply(this);
        dark = effectiveDark();
        displayedChromeColor = dark ? 0xFF171A21 : 0xFFFFFFFF;
        lastWebDarkPref = prefs.getString(SiteTheme.PREF_WEB_DARK, "system");
        buildUi();
        UpdateManager.checkOnStartup(this);
        proxySignatureAtStart = ProxyManager.configSignature(this);
        // Start local proxy first so we know the port for Gecko prefs.
        ProxyManager.apply(this, new ProxyManager.Callback() {
            @Override public void onDone(boolean ok, String message) {
                if (!ok) Toast.makeText(GeckoActivity.this, message, Toast.LENGTH_LONG).show();
                initRuntimeAndTabs();
            }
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

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        rootView = root;
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());
        getWindow().setStatusBarColor(bg());
        getWindow().setNavigationBarColor(bg());

        LinearLayout toolbar = new LinearLayout(this);
        toolbarView = toolbar;
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(4), 0, dp(4), 0);
        root.addView(toolbar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(64)));

        homeBtn = iconBtn(R.drawable.ic_home, "主页", new View.OnClickListener() {
            @Override public void onClick(View v) { showStart(); }
        });
        toolbar.addView(homeBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        addressContainer = new LinearLayout(this);
        LinearLayout ac = (LinearLayout) addressContainer;
        ac.setOrientation(LinearLayout.HORIZONTAL);
        ac.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable acBg = new GradientDrawable();
        acBg.setColor(dark ? 0xFF22262F : 0xFFEEF1F5); acBg.setCornerRadius(dp(23));
        ac.setBackground(acBg);
        ac.setPadding(dp(12), 0, dp(8), 0);
        ImageView lock = new ImageView(this);
        lockIcon = lock;
        lock.setImageResource(R.drawable.ic_search);
        lock.setColorFilter(sub());
        ac.addView(lock, new LinearLayout.LayoutParams(dp(18), dp(18)));
        addressBar = new EditText(this);
        addressBar.setHint("搜索或输入网址");
        addressBar.setHintTextColor(sub());
        addressBar.setTextColor(fg());
        addressBar.setTextSize(15);
        addressBar.setSingleLine(true);
        addressBar.setBackgroundColor(0x00000000);
        addressBar.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        addressBar.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        addressBar.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                loadInput(addressBar.getText().toString());
                return true;
            }
        });
        ac.addView(addressBar, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.MATCH_PARENT, 1));
        bookmarkStarBtn = iconBtn(R.drawable.ic_star, "收藏当前页",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { toggleBookmark(); }
                });
        ac.addView(bookmarkStarBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        toolbar.addView(ac, new LinearLayout.LayoutParams(0, dp(48), 1));

        toolbarSpacer = new View(this);
        toolbarSpacer.setVisibility(View.GONE);
        toolbar.addView(toolbarSpacer, new LinearLayout.LayoutParams(0, dp(1), 1));

        tabCountView = new TextView(this);
        tabCountView.setText("1");
        tabCountView.setTextSize(14);
        tabCountView.setTextColor(fg());
        tabCountView.setGravity(Gravity.CENTER);
        tabCountView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTabsDialog(); }
        });
        toolbar.addView(tabCountView, new LinearLayout.LayoutParams(dp(48), dp(48)));
        menuBtn = iconBtn(R.drawable.ic_menu, "菜单", new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });
        toolbar.addView(menuBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setVisibility(View.GONE);
        root.addView(progressBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(3)));

        FrameLayout frame = new FrameLayout(this);
        root.addView(frame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        container = new FrameLayout(this);
        frame.addView(container, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        errorView = new LinearLayout(this);
        errorView.setOrientation(LinearLayout.VERTICAL);
        errorView.setGravity(Gravity.CENTER);
        errorView.setBackgroundColor(bg());
        errorView.setPadding(dp(32), dp(32), dp(32), dp(32));
        errorView.setVisibility(View.GONE);
        TextView et = new TextView(this);
        et.setText("页面无法打开");
        et.setTextSize(20);
        et.setTextColor(fg());
        et.setGravity(Gravity.CENTER);
        errorView.addView(et);
        errorMsg = new TextView(this);
        errorMsg.setTextSize(14);
        errorMsg.setTextColor(sub());
        errorMsg.setGravity(Gravity.CENTER);
        errorMsg.setPadding(0, dp(12), 0, dp(20));
        errorView.addView(errorMsg);
        errorView.addView(errorBtn("重新加载", new View.OnClickListener() {
            @Override public void onClick(View v) {
                hideError();
                GTab t = cur();
                if (t != null && errorUrl != null) t.session.loadUri(errorUrl);
            }
        }));
        errorView.addView(errorBtn("换百度搜索这个词", new View.OnClickListener() {
            @Override public void onClick(View v) {
                hideError();
                String q = lastSearchQuery;
                if (q == null && errorUrl != null) q = Uri.parse(errorUrl).getHost();
                if (q != null) loadInput(searchUrlFor("baidu", q));
            }
        }));
        errorView.addView(errorBtn("用系统内核打开本页", new View.OnClickListener() {
            @Override public void onClick(View v) { switchToWebView(errorUrl); }
        }));
        errorView.addView(errorBtn("打开代理设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(GeckoActivity.this, ProxySettingsActivity.class));
            }
        }));
        errorView.addView(errorBtn("回到起始页", new View.OnClickListener() {
            @Override public void onClick(View v) { hideError(); showStart(); }
        }));
        frame.addView(errorView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        startPage = new StartPage(this, dark, new StartPage.Callback() {
            @Override public void onOpen(String input) { openLinkOrInput(input); }
            @Override public void onRemoveHost(String host) { removeHistoryHost(host); }
            @Override public void onOpenBookmarks() { openBookmarksPage(); }
        });
        startPageView = startPage.build();
        frame.addView(startPageView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout bottom = new LinearLayout(this);
        bottomView = bottom;
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(18), 0, dp(18), 0);
        bottom.setBackgroundColor(dark ? 0xFF171A21 : 0xFFFFFFFF);
        bottom.addView(trackBottom(iconBtn(R.drawable.ic_back, "后退", new View.OnClickListener() {
            @Override public void onClick(View v) { GTab t = cur(); if (t != null) t.session.goBack(); }
        })), new LinearLayout.LayoutParams(0, dp(48), 1));
        bottom.addView(trackBottom(iconBtn(R.drawable.ic_forward, "前进", new View.OnClickListener() {
            @Override public void onClick(View v) { GTab t = cur(); if (t != null) t.session.goForward(); }
        })), new LinearLayout.LayoutParams(0, dp(48), 1));
        bottom.addView(trackBottom(iconBtn(R.drawable.ic_home, "主页", new View.OnClickListener() {
            @Override public void onClick(View v) { showStart(); }
        })), new LinearLayout.LayoutParams(0, dp(48), 1));
        bottom.addView(trackBottom(iconBtn(R.drawable.ic_tabs, "标签页", new View.OnClickListener() {
            @Override public void onClick(View v) { showTabsDialog(); }
        })), new LinearLayout.LayoutParams(0, dp(48), 1));
        bottom.addView(trackBottom(iconBtn(R.drawable.ic_plus, "新标签页", new View.OnClickListener() {
            @Override public void onClick(View v) { newTab(false); }
        })), new LinearLayout.LayoutParams(0, dp(48), 1));
        root.addView(bottom, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(60)));

        setContentView(root);
        applyAddressBarPosition();
        updateChrome(true);
    }

    private ImageButton trackBottom(ImageButton b) { bottomBtns.add(b); return b; }

    private ImageButton iconBtn(int res, String desc, View.OnClickListener l) {
        ImageButton b = new ImageButton(this);
        b.setImageResource(res);
        b.setContentDescription(desc);
        b.setBackgroundColor(0x00000000);
        b.setPadding(dp(13), dp(13), dp(13), dp(13));
        b.setColorFilter(fg());
        b.setOnClickListener(l);
        return b;
    }

    private Button errorBtn(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(fg());
        b.setBackgroundColor(dark ? 0xFF22262F : 0xFFEEF1F5);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(240), dp(48));
        lp.topMargin = dp(10);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        b.setLayoutParams(lp);
        return b;
    }

    // ---------- runtime / proxy config ----------

    private File writeGeckoConfig() {
        try {
            File f = new File(getFilesDir(), "geckoview-config.yaml");
            StringBuilder sb = new StringBuilder("prefs:\n");
            // 2.0.1 keep-login: accept cookies (incl. third-party SSO),
            // DOM storage on, never sanitize on shutdown. Private mode
            // stays isolated by Gecko itself.
            sb.append("  network.cookie.cookieBehavior: 0\n");
            sb.append("  dom.storage.enabled: true\n");
            sb.append("  privacy.sanitize.sanitizeOnShutdown: false\n");
            sb.append("  privacy.clearOnShutdown.cookies: false\n");
            sb.append("  privacy.clearOnShutdown.siteSettings: false\n");
            sb.append("  browser.privatebrowsing.autostart: false\n");
            // 2.1.3 speed: DNS prefetch + speculative connections +
            // disk cache on (cookies/storage above stay persistent so
            // Cloudflare/Turnstile clearance survives restarts).
            sb.append("  network.dns.disablePrefetch: false\n");
            sb.append("  network.prefetch-next: true\n");
            sb.append("  network.http.speculative-parallel-limit: 6\n");
            sb.append("  network.predictor.enabled: true\n");
            sb.append("  browser.cache.disk.enable: true\n");
            sb.append("  browser.cache.memory.enable: true\n");
            // 2.1.1 tell sites preferred scheme: 0=dark 1=light 2=system
            boolean webDarkCfg = SiteTheme.effectiveWebDark(this, dark);
            sb.append("  layout.css.prefers-color-scheme.content-override: ")
              .append(webDarkCfg ? 0 : 1).append("\n");
            int port = ProxyManager.activeLocalPort();
            if (ProxyManager.isEnabled(this) && port > 0) {
                ProxyManager.Profile p = ProxyManager.activeProfile(this);
                String noProxy = "127.0.0.1, localhost";
                if (p != null && p.bypassOwn && AppConfig.OWN_DOMAIN.length() > 0)
                    noProxy += ", ." + AppConfig.OWN_DOMAIN + ", " + AppConfig.OWN_DOMAIN;
                sb.append("  network.proxy.type: 1\n");
                sb.append("  network.proxy.http: \"127.0.0.1\"\n");
                sb.append("  network.proxy.http_port: ").append(port).append("\n");
                sb.append("  network.proxy.ssl: \"127.0.0.1\"\n");
                sb.append("  network.proxy.ssl_port: ").append(port).append("\n");
                sb.append("  network.proxy.socks: \"127.0.0.1\"\n");
                sb.append("  network.proxy.socks_port: ").append(port).append("\n");
                sb.append("  network.proxy.socks_version: 5\n");
                sb.append("  network.proxy.share_proxy_settings: true\n");
                sb.append("  network.proxy.no_proxies_on: \"").append(noProxy).append("\"\n");
            } else {
                sb.append("  network.proxy.type: 0\n");
            }
            FileWriter w = new FileWriter(f);
            w.write(sb.toString());
            w.close();
            return f;
        } catch (Exception e) {
            return null;
        }
    }

    private void initRuntimeAndTabs() {
        if (runtime != null) return;
        try {
            File cfg = writeGeckoConfig();
            GeckoRuntimeSettings.Builder b = new GeckoRuntimeSettings.Builder();
            if (cfg != null) b.configFilePath(cfg.getAbsolutePath());
            b.preferredColorScheme(SiteTheme.effectiveWebDark(this, dark)
                    ? GeckoRuntimeSettings.COLOR_SCHEME_DARK
                    : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
            runtime = GeckoRuntime.create(this, b.build());
        } catch (Exception e) {
            Toast.makeText(this, "Gecko 内核启动失败，已切回系统内核", Toast.LENGTH_LONG).show();
            switchToWebView(null);
            return;
        }
        geckoView = new GeckoView(this);
        container.addView(geckoView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (!restoreSessionTabs()) newTab(false);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null || runtime == null) return;
        Uri data = intent.getData();
        String target = null;
        if (data != null) {
            if ("lifebrowser".equals(data.getScheme())) {
                target = data.getQueryParameter("url");
                if (target == null) target = data.getQueryParameter("q");
            } else if ("http".equals(data.getScheme()) || "https".equals(data.getScheme())) {
                target = data.toString();
            }
        }
        if (target == null && Intent.ACTION_SEND.equals(intent.getAction())) {
            target = intent.getStringExtra(Intent.EXTRA_TEXT);
        }
        // Explicitly sent to Life: always built-in, even own-domain links
        // / t.me and even when 打开链接=外部浏览器.
        if (target != null && target.trim().length() > 0) loadInput(target.trim());
    }

    // ---------- tabs ----------

    private GTab cur() {
        return current >= 0 && current < tabs.size() ? tabs.get(current) : null;
    }

    private void newTab(boolean incognito) {
        if (tabs.size() >= 8) {
            Toast.makeText(this, "最多只能开 8 个标签页", Toast.LENGTH_SHORT).show();
            return;
        }
        final GTab tab = new GTab();
        tab.incognito = incognito;
        tab.title = incognito ? "无痕" : "起始页";
        GeckoSessionSettings settings = new GeckoSessionSettings.Builder()
                .usePrivateMode(incognito)
                .useTrackingProtection(incognito)
                .build();
        tab.session = new GeckoSession(settings);
        wireSession(tab);
        tab.session.open(runtime);
        tabs.add(tab);
        switchTab(tabs.size() - 1);
        showStart();
        if (incognito) Toast.makeText(this,
                "无痕标签页（Gecko 真隔离）：不记录历史，关闭后清除本次会话数据",
                Toast.LENGTH_LONG).show();
    }

    private void switchTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        current = index;
        GTab t = tabs.get(index);
        if (geckoView != null) geckoView.setSession(t.session);
        if (t.pendingLoad) {
            t.pendingLoad = false;
            if (!MainActivity.HOME_PAGE.equals(t.url)) t.session.loadUri(t.url);
        }
        tabCountView.setText(String.valueOf(tabs.size()));
        boolean home = MainActivity.HOME_PAGE.equals(t.url)
                || "about:blank".equals(t.url);
        updateChrome(home);
        addressBar.setText(home ? "" : t.url);
        hideError();
        updateBookmarkStar();
        applyChromeTheme(t, true); // per-tab theme colour restored
        saveSession(false);
    }

    private void closeTab(int index) {
        if (tabs.size() <= 1) {
            Toast.makeText(this, "只剩一个标签页了", Toast.LENGTH_SHORT).show();
            return;
        }
        GTab t = tabs.remove(index);
        // Private session close only clears private data (Gecko
        // isolation); normal profile/login untouched.
        try { t.session.close(); } catch (Exception ignored) { }
        saveSession(false);
        if (index < current) current--;
        if (current >= tabs.size()) current = tabs.size() - 1;
        switchTab(current);
    }

    private void showTabsDialog() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());
        root.setPadding(dp(8), dp(8), dp(8), dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        final AlertDialog dlg = new AlertDialog.Builder(this, SiteTheme.dialogTheme(this)).setView(scroll).create();
        for (int i = 0; i < tabs.size(); i++) {
            final int idx = i;
            GTab t = tabs.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(12), dp(12), dp(12));
            row.setMinimumHeight(dp(48));
            TextView tv = new TextView(this);
            tv.setText((i == current ? "● " : "") + t.title + "\n"
                    + (MainActivity.HOME_PAGE.equals(t.url) ? "起始页" : t.url));
            tv.setTextColor(fg());
            tv.setTextSize(14);
            row.addView(tv, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            TextView close = new TextView(this);
            close.setText("关闭");
            close.setTextColor(sub());
            close.setGravity(Gravity.CENTER);
            close.setMinWidth(dp(48));
            close.setMinHeight(dp(48));
            close.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); closeTab(idx); }
            });
            row.addView(close);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); switchTab(idx); }
            });
            root.addView(row);
        }
        Button add = errorBtn("新标签页", new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); newTab(false); }
        });
        root.addView(add);
        Button bm = errorBtn("常驻书签页", new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); openBookmarksPage(); }
        });
        root.addView(bm);
        dlg.show();
    }

    private void wireSession(final GTab tab) {
        tab.session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override
            public void onLocationChange(GeckoSession s, String url,
                    List<GeckoSession.PermissionDelegate.ContentPermission> perms,
                    Boolean hasUserGesture) {
                if (url != null && url.startsWith("http")) {
                    if (!url.equals(tab.url)) {
                        tab.themeColor = 0;
                        if (tab == cur()) applyChromeTheme(tab, true);
                    }
                    tab.url = url;
                    fetchThemeColor(tab, url);
                    if (tab == cur()) {
                        addressBar.setText(url);
                        updateChrome(false);
                        startPageView.setVisibility(View.GONE);
                    }
                    if (!tab.incognito) recordHistory(tab.title, url);
                    if (tab == cur()) updateBookmarkStar();
                    saveSession(false);
                }
            }
            @Override public void onCanGoBack(GeckoSession s, boolean can) { tab.canGoBack = can; }
            @Override public void onCanGoForward(GeckoSession s, boolean can) { tab.canGoForward = can; }
            @Override
            public GeckoResult<AllowOrDeny> onLoadRequest(GeckoSession s,
                    GeckoSession.NavigationDelegate.LoadRequest req) {
                // 2.0.2: same link policy as the WebView engine.
                // Built-in first; external only explicit/settings
                // (user-gesture, non-redirect); .apk download, t.me
                // Telegram, payment/OAuth prompt, app schemes out,
                // unknown schemes prompt. own-domain links stay in Life Explore.
                String uri = req.uri;
                if (uri == null) return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                if (LinkRouter.isHttp(uri)) {
                    if (!req.hasUserGesture || req.isRedirect)
                        return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                    if (LinkRouter.isApk(uri)) {
                        promptApkDownload(uri);
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    }
                    if (LinkRouter.isTelegramLink(uri)
                            && LinkRouter.openInTelegram(GeckoActivity.this, uri))
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    if (LinkRouter.isPaymentOrOauth(uri)) {
                        final String u = uri;
                        LinkRouter.promptPaymentOrOauth(GeckoActivity.this, u,
                                new Runnable() {
                            @Override public void run() { loadInput(u); }
                        });
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    }
                    if (LinkRouter.externalByDefault(GeckoActivity.this)) {
                        LinkRouter.openExternalBrowser(GeckoActivity.this, uri);
                        return GeckoResult.fromValue(AllowOrDeny.DENY);
                    }
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                }
                if (uri.startsWith("about:") || uri.startsWith("data:")
                        || uri.startsWith("blob:"))
                    return GeckoResult.fromValue(AllowOrDeny.ALLOW);
                String scheme = Uri.parse(uri).getScheme();
                if (scheme != null) scheme = scheme.toLowerCase();
                if ("file".equals(scheme) || "content".equals(scheme)
                        || "javascript".equals(scheme)) {
                    Toast.makeText(GeckoActivity.this, "已拦截本地文件链接",
                            Toast.LENGTH_SHORT).show();
                } else if (LinkRouter.isDirectScheme(scheme)) {
                    LinkRouter.openOtherApp(GeckoActivity.this, uri);
                } else {
                    LinkRouter.promptUnknownScheme(GeckoActivity.this, uri);
                }
                return GeckoResult.fromValue(AllowOrDeny.DENY);
            }
            @Override
            public GeckoResult<GeckoSession> onNewSession(GeckoSession s, String uri) {
                if (uri != null && LinkRouter.isHttp(uri)) {
                    if (LinkRouter.isApk(uri)) {
                        promptApkDownload(uri);
                        return GeckoResult.fromValue(null);
                    }
                    if (LinkRouter.isTelegramLink(uri)
                            && LinkRouter.openInTelegram(GeckoActivity.this, uri))
                        return GeckoResult.fromValue(null);
                    if (LinkRouter.externalByDefault(GeckoActivity.this)) {
                        LinkRouter.openExternalBrowser(GeckoActivity.this, uri);
                        return GeckoResult.fromValue(null);
                    }
                }
                newTab(tab.incognito);
                GTab nt = cur();
                if (nt != null && uri != null) {
                    nt.url = uri;
                    startPageView.setVisibility(View.GONE);
                    updateChrome(false);
                }
                return GeckoResult.fromValue(nt != null ? nt.session : null);
            }
            @Override
            public GeckoResult<String> onLoadError(GeckoSession s, String uri,
                    WebRequestError error) {
                if (tab == cur()) {
                    errorUrl = uri;
                    showError(errorText(error, uri));
                }
                return GeckoResult.fromValue("about:blank");
            }
        });
        tab.session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession s, String url) {
                if (pendingSearchTab == tab && isUnreachableSearchUrl(url))
                    pendingSearchCommitted = true;
                if (tab == cur()) {
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.setProgress(0);
                }
            }
            @Override public void onPageStop(GeckoSession s, boolean success) {
                if (success && pendingSearchTab == tab) cancelPendingSearchFallback();
                if (tab == cur()) progressBar.setVisibility(View.GONE);
                if (success && tab.url != null && tab.url.startsWith("http"))
                    fetchThemeColor(tab, tab.url);
            }
            @Override public void onProgressChange(GeckoSession s, int progress) {
                if (progress >= 50 && pendingSearchTab == tab)
                    cancelPendingSearchFallback();
                if (tab == cur()) progressBar.setProgress(progress);
            }
        });
        tab.session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onTitleChange(GeckoSession s, String title) {
                if (title != null && title.length() > 0
                        && !MainActivity.HOME_PAGE.equals(tab.url)) {
                    tab.title = title;
                    if (!tab.incognito && tab.url != null && tab.url.startsWith("http"))
                        recordHistory(title, tab.url);
                }
            }
            @Override public void onContextMenu(GeckoSession s, int screenX, int screenY,
                    GeckoSession.ContentDelegate.ContextElement element) {
                if (element == null || element.linkUri == null) return;
                showLinkMenu(element.linkUri, tab);
            }
            @Override public void onExternalResponse(GeckoSession s, WebResponse response) {
                download(response.uri);
            }
            @Override public void onCrash(GeckoSession s) {
                if (tab == cur()) showError("页面进程崩溃了，点重新加载试试；"
                        + "反复崩溃可以换系统内核打开本页。");
            }
        });
        tab.session.setPromptDelegate(new GeckoSession.PromptDelegate() {
            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onFilePrompt(
                    GeckoSession s, GeckoSession.PromptDelegate.FilePrompt prompt) {
                pendingFilePrompt = prompt;
                pendingFileResult = new GeckoResult<GeckoSession.PromptDelegate.PromptResponse>();
                Intent pick = new Intent(Intent.ACTION_GET_CONTENT);
                pick.setType("*/*");
                pick.addCategory(Intent.CATEGORY_OPENABLE);
                try {
                    startActivityForResult(Intent.createChooser(pick, "选择文件"), 2001);
                } catch (ActivityNotFoundException e) {
                    pendingFileResult.complete(prompt.dismiss());
                    pendingFilePrompt = null;
                    pendingFileResult = null;
                }
                return pendingFileResult;
            }
            @Override
            public GeckoResult<GeckoSession.PromptDelegate.PromptResponse> onAlertPrompt(
                    GeckoSession s, GeckoSession.PromptDelegate.AlertPrompt prompt) {
                final GeckoResult<GeckoSession.PromptDelegate.PromptResponse> r =
                        new GeckoResult<GeckoSession.PromptDelegate.PromptResponse>();
                new AlertDialog.Builder(GeckoActivity.this, SiteTheme.dialogTheme(GeckoActivity.this))
                        .setMessage(prompt.message)
                        .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                r.complete(prompt.dismiss());
                            }
                        })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override public void onCancel(DialogInterface d) {
                                r.complete(prompt.dismiss());
                            }
                        }).show();
                return r;
            }
        });
        tab.session.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override
            public void onAndroidPermissionsRequest(GeckoSession s, String[] permissions,
                    GeckoSession.PermissionDelegate.Callback callback) {
                // S8a: this callback carries no requesting origin, so
                // the prompt must say the origin is unknown instead of
                // showing the tab URL as if it were the requester
                // (a subframe/third party may be asking). Only camera
                // / microphone Android permissions are ever approved;
                // anything else is rejected without a prompt. The
                // callback is held until onRequestPermissionsResult:
                // grant() only if the system actually granted every
                // requested permission, reject() otherwise. Dialog
                // cancel is a rejection.
                List<String> perms = new ArrayList<String>();
                if (permissions != null) {
                    for (String p : permissions) {
                        if (!Manifest.permission.CAMERA.equals(p)
                                && !Manifest.permission.RECORD_AUDIO.equals(p)) {
                            callback.reject();
                            return;
                        }
                        if (!perms.contains(p)) perms.add(p);
                    }
                }
                if (perms.isEmpty() || pendingGeckoPermissionCallback != null) {
                    // Empty request, or another prompt/system round-trip
                    // already in flight: reject rather than stack.
                    callback.reject();
                    return;
                }
                final String[] requested = perms.toArray(new String[0]);
                final GeckoSession.PermissionDelegate.Callback cb = callback;
                pendingGeckoPermissionCallback = cb;
                pendingGeckoPermissions = requested;
                new AlertDialog.Builder(GeckoActivity.this, SiteTheme.dialogTheme(GeckoActivity.this))
                        .setTitle("网站请求权限")
                        .setMessage("未知来源\n请求使用摄像头/麦克风权限，允许吗？")
                        .setPositiveButton("允许", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                List<String> missing = new ArrayList<String>();
                                for (String p : requested) {
                                    if (checkSelfPermission(p)
                                            != PackageManager.PERMISSION_GRANTED) {
                                        missing.add(p);
                                    }
                                }
                                if (missing.isEmpty()) {
                                    // System permission already held and
                                    // the user just approved this site.
                                    pendingGeckoPermissionCallback = null;
                                    pendingGeckoPermissions = null;
                                    cb.grant();
                                } else {
                                    // Do NOT grant yet: wait for
                                    // onRequestPermissionsResult.
                                    requestPermissions(missing.toArray(new String[0]),
                                            GECKO_PERMISSION_REQUEST);
                                }
                            }
                        })
                        .setNegativeButton("拒绝", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                pendingGeckoPermissionCallback = null;
                                pendingGeckoPermissions = null;
                                cb.reject();
                            }
                        })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override public void onCancel(DialogInterface d) {
                                pendingGeckoPermissionCallback = null;
                                pendingGeckoPermissions = null;
                                cb.reject();
                            }
                        }).show();
            }
            @Override
            public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s,
                    GeckoSession.PermissionDelegate.ContentPermission perm) {
                return GeckoResult.fromValue(
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT);
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions,
            int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != GECKO_PERMISSION_REQUEST
                || pendingGeckoPermissionCallback == null) {
            return;
        }
        GeckoSession.PermissionDelegate.Callback cb = pendingGeckoPermissionCallback;
        String[] requested = pendingGeckoPermissions;
        pendingGeckoPermissionCallback = null;
        pendingGeckoPermissions = null;
        // S8a: Gecko's callback is all-or-nothing, so grant only when
        // every requested Android permission is now held; a system
        // denial (or interrupted request) rejects the site request.
        boolean ok = requested != null && requested.length > 0;
        if (ok) {
            for (String p : requested) {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                    ok = false;
                    break;
                }
            }
        }
        if (ok) cb.grant(); else cb.reject();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == BOOKMARKS_REQUEST) {
            if (startPage != null) startPage.refresh();
            updateBookmarkStar();
            if (resultCode == RESULT_OK && data != null) {
                String url = data.getStringExtra(BookmarksActivity.EXTRA_OPEN_URL);
                boolean forceInApp = data.getBooleanExtra(
                        BookmarksActivity.EXTRA_FORCE_IN_APP, false);
                if (url != null && url.startsWith("http")) {
                    if (forceInApp) loadInput(url); else openLink(url);
                }
            }
            return;
        }
        if (requestCode == 2001 && pendingFilePrompt != null && pendingFileResult != null) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                pendingFileResult.complete(pendingFilePrompt.confirm(this, data.getData()));
            } else {
                pendingFileResult.complete(pendingFilePrompt.dismiss());
            }
            pendingFilePrompt = null;
            pendingFileResult = null;
        }
    }

    // ---------- navigation / search ----------

    private void updateChrome(boolean home) {
        // 2.1.7 single search: address bar stays visible on the
        // start page (its own search pill/greeting/engine row are
        // gone), same as the WebView engine.
        addressContainer.setVisibility(View.VISIBLE);
        homeBtn.setVisibility(View.VISIBLE);
        toolbarSpacer.setVisibility(View.GONE);
        if (startPageView != null)
            startPageView.setVisibility(home ? View.VISIBLE : View.GONE);
        if (home && startPage != null) startPage.refresh();
    }

    /** 2.1.7: honour the same address_bar_bottom pref as the
     *  WebView engine (bottom = new-install default, existing
     *  installs keep top; decided once in MainActivity). Moves the
     *  toolbar row above the bottom bar, or back to the top. */
    private void applyAddressBarPosition() {
        try {
            if (rootView == null || toolbarView == null || bottomView == null)
                return;
            boolean bottom = prefs.getBoolean("address_bar_bottom", false);
            int toolbarIdx = rootView.indexOfChild(toolbarView);
            int bottomIdx = rootView.indexOfChild(bottomView);
            if (bottom && toolbarIdx < bottomIdx) {
                rootView.removeView(toolbarView);
                rootView.addView(toolbarView, rootView.indexOfChild(bottomView));
            } else if (!bottom && toolbarIdx > 0) {
                rootView.removeView(toolbarView);
                rootView.addView(toolbarView, 0);
            }
        } catch (Exception ignored) { }
    }

    private void showStart() {
        GTab t = cur();
        if (t != null) {
            t.url = MainActivity.HOME_PAGE;
            t.title = t.incognito ? "无痕" : "起始页";
        }
        hideError();
        addressBar.setText("");
        if (t != null) { t.themeColor = 0; applyChromeTheme(t, true); }
        updateChrome(true);
        updateBookmarkStar();
        saveSession(false);
    }

    private void saveSession(boolean commit) {
        if (tabs.isEmpty()) return;
        List<String[]> out = new ArrayList<String[]>();
        int cur = 0;
        for (int i = 0; i < tabs.size(); i++) {
            GTab t = tabs.get(i);
            if (t.incognito) continue;
            if (i == current) cur = out.size();
            out.add(new String[]{t.url == null ? MainActivity.HOME_PAGE : t.url,
                    t.title == null ? "" : t.title});
        }
        if (!out.isEmpty()) SessionStore.save(this, out, cur, commit);
    }

    private boolean restoreSessionTabs() {
        List<String[]> saved = SessionStore.load(this);
        if (saved.isEmpty()) return false;
        for (String[] e : saved) {
            newTab(false);
            GTab t = cur();
            if (t == null) continue;
            if (e[0].length() == 0) {
                t.url = MainActivity.HOME_PAGE;
                t.title = "起始页";
            } else {
                t.url = e[0];
                t.title = e[1].length() == 0 ? e[0] : e[1];
                t.pendingLoad = true; // 2.1.3 lazy: load on first show
            }
        }
        int cur = SessionStore.current(this);
        if (cur < 0 || cur >= tabs.size()) cur = 0;
        switchTab(cur);
        if (MainActivity.HOME_PAGE.equals(tabs.get(cur).url)) showStart();
        return true;
    }

    private void openBookmarksPage() {
        Intent i = new Intent(this, BookmarksActivity.class);
        i.putExtra(BookmarksActivity.EXTRA_FROM_ENGINE, true);
        startActivityForResult(i, BOOKMARKS_REQUEST);
    }

    private void toggleBookmark() {
        GTab t = cur();
        if (t == null || t.url == null || !t.url.startsWith("http")) {
            Toast.makeText(this, "当前页不能收藏", Toast.LENGTH_SHORT).show();
            return;
        }
        if (BookmarkStore.isBookmarked(this, t.url)) {
            BookmarkStore.remove(this, t.url);
            Toast.makeText(this, "已取消收藏", Toast.LENGTH_SHORT).show();
            updateBookmarkStar();
            if (startPage != null) startPage.refresh();
        } else {
            addBookmark();
        }
    }

    private void updateBookmarkStar() {
        if (bookmarkStarBtn == null) return;
        GTab t = cur();
        boolean marked = t != null && BookmarkStore.isBookmarked(this, t.url);
        bookmarkStarBtn.setColorFilter(marked ? SiteTheme.readableFg(displayedChromeColor)
                : SiteTheme.blend(displayedChromeColor,
                        SiteTheme.readableFg(displayedChromeColor), 0.62f));
        bookmarkStarBtn.setContentDescription(marked ? "已收藏，点击取消" : "收藏当前页");
    }

    private String searchUrlFor(String engine, String q) {
        String enc;
        try { enc = URLEncoder.encode(q, "UTF-8"); }
        catch (Exception e) { enc = q.replace(" ", "%20"); }
        if ("google".equals(engine)) return "https://www.google.com/search?q=" + enc;
        if ("duckduckgo".equals(engine)) return "https://duckduckgo.com/?q=" + enc;
        if ("bing_global".equals(engine)) return "https://www.bing.com/search?q=" + enc;
        if ("bing_cn".equals(engine) || "bing".equals(engine))
            return "https://cn.bing.com/search?q=" + enc;
        return "https://www.baidu.com/s?wd=" + enc;
    }

    private boolean isUnreachableSearchUrl(String url) {
        return url != null && (url.contains("google.com/search")
                || url.contains("duckduckgo.com")
                || url.contains("bing.com/search"));
    }

    private void cancelPendingSearchFallback() {
        pendingSearchGen++;
        pendingSearchQuery = null;
        pendingSearchTab = null;
        pendingSearchCommitted = false;
        if (pendingSearchTimeout != null) {
            mainHandler.removeCallbacks(pendingSearchTimeout);
            pendingSearchTimeout = null;
        }
    }

    /** 2.1.3: same adaptive race as WebView side — no response in
     *  3.5s falls back to Baidu (preconnected in parallel), responded
     *  but not rendering gets until 8s. Gecko previously waited forever. */
    private void scheduleSearchFallback(final GTab tab, final String query, String engine) {
        cancelPendingSearchFallback();
        if ("baidu".equals(engine)) return;
        pendingSearchQuery = query;
        pendingSearchTab = tab;
        pendingSearchCommitted = false;
        final int gen = ++pendingSearchGen;
        new Thread(new Runnable() {
            @Override public void run() {
                try { java.net.InetAddress.getAllByName("www.baidu.com"); }
                catch (Exception ignored) { }
            }
        }).start();
        pendingSearchTimeout = new Runnable() {
            @Override public void run() {
                if (gen != pendingSearchGen) return;
                if (!pendingSearchCommitted) {
                    String q = pendingSearchQuery;
                    cancelPendingSearchFallback();
                    if (q != null && tab == cur()) {
                        Toast.makeText(GeckoActivity.this,
                                "这个搜索引擎在非自由网络下打不开，已自动用百度搜索",
                                Toast.LENGTH_LONG).show();
                        tab.session.loadUri(searchUrlFor("baidu", q));
                    }
                    return;
                }
                pendingSearchTimeout = new Runnable() {
                    @Override public void run() {
                        if (gen != pendingSearchGen) return;
                        String q = pendingSearchQuery;
                        cancelPendingSearchFallback();
                        if (q != null && tab == cur()
                                && isUnreachableSearchUrl(tab.url)) {
                            Toast.makeText(GeckoActivity.this,
                                    "这个搜索引擎在非自由网络下打不开，已自动用百度搜索",
                                    Toast.LENGTH_LONG).show();
                            tab.session.loadUri(searchUrlFor("baidu", q));
                        }
                    }
                };
                mainHandler.postDelayed(pendingSearchTimeout, 4500);
            }
        };
        mainHandler.postDelayed(pendingSearchTimeout, 3500);
    }

    private void loadInput(String input) {
        GTab t = cur();
        if (t == null || input == null) return;
        String text = input.trim();
        if (text.length() == 0) return;
        hideKeyboard();
        hideError();
        String url;
        String lower = text.toLowerCase();
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            url = text.replace(" ", "%20");
        } else if (!text.contains(" ")
                && text.matches("^(www\\.)?[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}(:[0-9]+)?([/?#].*)?$")) {
            url = "https://" + text;
        } else if (!text.contains(" ")
                && (text.matches("^\\d{1,3}(\\.\\d{1,3}){3}(:[0-9]+)?([/?#].*)?$")
                    || text.matches("^localhost(:[0-9]+)?([/?#].*)?$"))) {
            url = "http://" + text;
        } else {
            lastSearchQuery = text;
            String engine = prefs.getString("search_engine", "baidu");
            url = searchUrlFor(engine, text);
            scheduleSearchFallback(t, text, engine);
        }
        t.url = url;
        startPageView.setVisibility(View.GONE);
        updateChrome(false);
        addressBar.setText(url);
        t.session.loadUri(url);
    }

    /** Explicit menu 用外部浏览器打开 (never the companion app by stealth). */
    private void openExternal(String uri) {
        if (uri == null || !uri.startsWith("http")) {
            Toast.makeText(this, "当前页没有可外部打开的链接", Toast.LENGTH_SHORT).show();
            return;
        }
        LinkRouter.openExternalBrowser(this, uri);
    }

    private void openLinkOrInput(String input) {
        if (input != null && LinkRouter.isHttp(input.trim())) openLink(input.trim());
        else loadInput(input);
    }

    private void openLink(final String url) {
        if (LinkRouter.isApk(url)) { promptApkDownload(url); return; }
        if (LinkRouter.isTelegramLink(url)
                && LinkRouter.openInTelegram(this, url)) return;
        if (LinkRouter.isPaymentOrOauth(url)) {
            LinkRouter.promptPaymentOrOauth(this, url, new Runnable() {
                @Override public void run() { loadInput(url); }
            });
            return;
        }
        if (LinkRouter.externalByDefault(this)) {
            LinkRouter.openExternalBrowser(this, url);
            return;
        }
        loadInput(url); // built-in first, incl. the own domain
    }

    private void promptApkDownload(final String url) {
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle("下载安装包？")
                .setMessage("这个链接是 Android 安装包（.apk），将用系统下载保存到 Download 文件夹：\n" + url)
                .setPositiveButton("开始下载", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { download(url); }
                })
                .setNeutralButton("在内置浏览器打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { loadInput(url); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Long-press link menu: built-in first, external explicit. */
    private void showLinkMenu(final String link, final GTab fromTab) {
        final java.util.List<String> items = new java.util.ArrayList<String>();
        items.add("在新标签页中打开（内置浏览器）");
        items.add("在当前标签页打开（内置浏览器）");
        if (LinkRouter.isHttp(link)) items.add("用外部浏览器打开");
        if (LinkRouter.isOwnSite(link)) items.add("用 " + AppConfig.COMPANION_NAME + " 打开");
        if (LinkRouter.isTelegramLink(link)
                && LinkRouter.telegramPackage(this) != null)
            items.add("用 Telegram 打开");
        items.add("复制链接");
        items.add("分享链接");
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle(link)
                .setItems(items.toArray(new String[0]),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String act = items.get(which);
                        if (act.startsWith("在新标签页")) {
                            newTab(fromTab != null && fromTab.incognito);
                            loadInput(link);
                        } else if (act.startsWith("在当前标签页")) {
                            loadInput(link);
                        } else if (act.equals("用外部浏览器打开")) {
                            LinkRouter.openExternalBrowser(GeckoActivity.this, link);
                        } else if (act.equals("用 " + AppConfig.COMPANION_NAME + " 打开")) {
                            if (!LinkRouter.openInCompanion(GeckoActivity.this, link))
                                loadInput(link);
                        } else if (act.equals("用 Telegram 打开")) {
                            if (!LinkRouter.openInTelegram(GeckoActivity.this, link))
                                loadInput(link);
                        } else if (act.equals("复制链接")) {
                            ClipboardManager cm = (ClipboardManager)
                                    getSystemService(CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("url", link));
                            Toast.makeText(GeckoActivity.this, "链接已复制",
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Intent share = new Intent(Intent.ACTION_SEND);
                            share.setType("text/plain");
                            share.putExtra(Intent.EXTRA_TEXT, link);
                            startActivity(Intent.createChooser(share, "分享链接"));
                        }
                    }
                }).show();
    }

    private void download(String url) {
        if (url == null) return;
        try {
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            String name = Uri.parse(url).getLastPathSegment();
            if (name == null || name.length() == 0) name = "download";
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            req.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            long id = dm.enqueue(req);
            String raw = prefs.getString("downloads", "");
            prefs.edit().putString("downloads", name + "\t" + id + "\n" + raw).apply();
            Toast.makeText(this, "开始下载：" + name, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "下载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private String errorText(WebRequestError error, String url) {
        String reason = "页面加载失败，请检查网络连接。";
        if (error != null) {
            switch (error.code) {
                case WebRequestError.ERROR_UNKNOWN_HOST:
                    reason = "找不到这个网站（域名解析失败），地址可能写错了。"; break;
                case WebRequestError.ERROR_NET_TIMEOUT:
                    reason = "连接超时，网站太慢或网络不通。"; break;
                case WebRequestError.ERROR_CONNECTION_REFUSED:
                    reason = "网站拒绝了连接，可能没开 https 或服务停了。"; break;
                case WebRequestError.ERROR_NET_RESET:
                case WebRequestError.ERROR_NET_INTERRUPT:
                    reason = "连接被对方断开，网站可能只支持 http 或已下线。"; break;
                case WebRequestError.ERROR_SECURITY_BAD_CERT:
                case WebRequestError.ERROR_SECURITY_SSL:
                    reason = "网站的安全证书有问题，已停止打开，防止被冒充。"; break;
                case WebRequestError.ERROR_PROXY_CONNECTION_REFUSED:
                case WebRequestError.ERROR_UNKNOWN_PROXY_HOST:
                    reason = "代理连不上，节点可能已失效，去代理设置测试连接看看。"; break;
                case WebRequestError.ERROR_OFFLINE:
                    reason = "当前没有网络连接。"; break;
                case WebRequestError.ERROR_REDIRECT_LOOP:
                    reason = "网站跳转循环，打不开。"; break;
                default: break;
            }
        }
        String hint = ProxyManager.isEnabled(this)
                ? "\n当前代理已开启，也可能是节点连不上。"
                : "\n当前代理已关闭，国外网站在非自由网络下可能打不开，可开启代理再试。";
        return reason + hint + "\n" + (url == null ? "" : url);
    }

    private void showError(String msg) {
        errorMsg.setText(msg);
        errorView.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.GONE);
    }
    private void hideError() { errorView.setVisibility(View.GONE); }

    private void switchToWebView(String url) {
        prefs.edit().putString("kernel_engine", "webview").apply();
        Intent i = new Intent(this, MainActivity.class);
        i.putExtra("force_webview", true);
        if (url != null && url.startsWith("http")) i.setData(Uri.parse(url));
        startActivity(i);
        finish();
    }

    // ---------- menu ----------

    private void showMenu() {
        final GTab t = cur();
        final String[] labels = {
                "刷新", "前进", "新标签页", "新建无痕标签页",
                (t != null && BookmarkStore.isBookmarked(this, t.url)
                        ? "已收藏（点击取消收藏）" : "添加当前页为书签"),
                "常驻书签页", "历史记录", "页内查找",
                "电脑版网站 " + (t != null && t.desktop ? "（已开）" : "（已关）"),
                "复制链接", "分享当前页", "用外部浏览器打开",
                "用系统内核打开本页", "设置",
                "代理设置（" + ProxyManager.statusText(this) + "）"};
        final int[] icons = {
                R.drawable.ic_refresh, R.drawable.ic_forward, R.drawable.ic_plus,
                R.drawable.ic_incognito, R.drawable.ic_star, R.drawable.ic_star,
                R.drawable.ic_history, R.drawable.ic_search, R.drawable.ic_desktop,
                R.drawable.ic_link, R.drawable.ic_share, R.drawable.ic_external,
                R.drawable.ic_globe, R.drawable.ic_settings, R.drawable.ic_shield};
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());
        root.setPadding(0, dp(8), 0, dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        final AlertDialog dlg = new AlertDialog.Builder(this, SiteTheme.dialogTheme(this)).setView(scroll).create();
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(20), dp(11), dp(20), dp(11));
            row.setMinimumHeight(dp(48));
            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            iv.setColorFilter(fg());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.rightMargin = dp(18);
            row.addView(iv, lp);
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(15);
            tv.setTextColor(fg());
            row.addView(tv);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { dlg.dismiss(); onMenu(idx); }
            });
            root.addView(row);
        }
        addMenuRow(root, "阅读/翻译暂不支持，可用系统内核打开", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                switchToWebView(t != null ? t.url : null);
            }
        });
        if (t != null && LinkRouter.isOwnSite(t.url))
            addMenuRow(root, "用 " + AppConfig.COMPANION_NAME + " 打开本页", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    LinkRouter.openInCompanion(GeckoActivity.this, t.url);
                }
            });
        if (t != null && LinkRouter.isTelegramLink(t.url)
                && LinkRouter.telegramPackage(this) != null)
            addMenuRow(root, "用 Telegram 打开本页", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    LinkRouter.openInTelegram(GeckoActivity.this, t.url);
                }
            });
        dlg.show();
    }

    private void addMenuRow(LinearLayout root, String label,
                            View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(11), dp(20), dp(11));
            row.setMinimumHeight(dp(48));
        ImageView iv = new ImageView(this);
        iv.setImageResource(R.drawable.ic_external);
        iv.setColorFilter(fg());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
        lp.rightMargin = dp(18);
        row.addView(iv, lp);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(15);
        tv.setTextColor(fg());
        row.addView(tv);
        row.setOnClickListener(listener);
        root.addView(row);
    }

    private void onMenu(int idx) {
        GTab t = cur();
        switch (idx) {
            case 0: if (t != null) t.session.reload(); break;
            case 1: if (t != null && t.canGoForward) t.session.goForward(); break;
            case 2: newTab(false); break;
            case 3: newTab(true); break;
            case 4: toggleBookmark(); break;
            case 5: openBookmarksPage(); break;
            case 6: showListDialog(false); break;
            case 7: findInPage(); break;
            case 8:
                if (t != null) {
                    t.desktop = !t.desktop;
                    t.session.getSettings().setUserAgentMode(t.desktop
                            ? GeckoSessionSettings.USER_AGENT_MODE_DESKTOP
                            : GeckoSessionSettings.USER_AGENT_MODE_MOBILE);
                    t.session.getSettings().setViewportMode(t.desktop
                            ? GeckoSessionSettings.VIEWPORT_MODE_DESKTOP
                            : GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
                    t.session.reload();
                    Toast.makeText(this, t.desktop ? "已切换到电脑版网站" : "已切换回手机版网站",
                            Toast.LENGTH_SHORT).show();
                }
                break;
            case 9:
                if (t != null) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("url", t.url));
                    Toast.makeText(this, "链接已复制", Toast.LENGTH_SHORT).show();
                }
                break;
            case 10:
                if (t != null) {
                    Intent share = new Intent(Intent.ACTION_SEND);
                    share.setType("text/plain");
                    share.putExtra(Intent.EXTRA_TEXT, t.url);
                    startActivity(Intent.createChooser(share, "分享当前页"));
                }
                break;
            case 11: if (t != null) openExternal(t.url); break;
            case 12: switchToWebView(t != null ? t.url : null); break;
            case 13: startActivity(new Intent(this, SettingsActivity.class)); break;
            case 14: startActivity(new Intent(this, ProxySettingsActivity.class)); break;
            default: break;
        }
    }

    private void addBookmark() {
        GTab t = cur();
        if (t == null || t.url == null || !t.url.startsWith("http")) {
            Toast.makeText(this, "当前页不能加书签", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean added = BookmarkStore.add(this, "默认收藏夹", t.title, t.url);
        Toast.makeText(this, added ? "已添加书签" : "已经收藏过了",
                Toast.LENGTH_SHORT).show();
        updateBookmarkStar();
        if (startPage != null) startPage.refresh();
    }

    private void showListDialog(boolean bookmarks) {
        List<String[]> items = new ArrayList<String[]>();
        String raw = prefs.getString(bookmarks ? "bookmarks" : "history", "");
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", bookmarks ? 3 : 2);
            if (bookmarks && p.length == 3) items.add(new String[]{p[1], p[2]});
            else if (!bookmarks && p.length == 2) items.add(p);
        }
        if (items.isEmpty()) {
            Toast.makeText(this, bookmarks ? "还没有书签" : "还没有历史记录",
                    Toast.LENGTH_SHORT).show();
            return;
        }
        final List<String[]> list = items;
        String[] labels = new String[list.size()];
        for (int i = 0; i < list.size(); i++) labels[i] = list.get(i)[0] + "\n" + list.get(i)[1];
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle(bookmarks ? "书签" : "历史记录")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        openLink(list.get(which)[1]);
                    }
                }).show();
    }

    private void findInPage() {
        final EditText input = new EditText(this);
        input.setHint("查找文字");
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle("页内查找")
                .setView(input)
                .setPositiveButton("查找", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        GTab t = cur();
                        String q = input.getText().toString();
                        if (t != null && q.length() > 0) {
                            t.session.getFinder().find(q,
                                    GeckoSession.FINDER_FIND_FORWARD
                                            | GeckoSession.FINDER_DISPLAY_HIGHLIGHT_ALL);
                        }
                    }
                })
                .setNegativeButton("取消", null).show();
    }

    // ---------- history (shared format with MainActivity) ----------

    private void recordHistory(String title, String url) {
        if (url == null || !url.startsWith("http")) return;
        String t = title == null || title.length() == 0 ? url : title;
        if (t.equals("网页无法打开") || t.equals("页面无法打开")) return;
        List<String[]> kept = new ArrayList<String[]>();
        String raw = prefs.getString("history", "");
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 2);
            if (p.length == 2 && !p[1].equals(url)) kept.add(p);
        }
        kept.add(0, new String[]{t, url});
        while (kept.size() > 100) kept.remove(kept.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String[] e : kept)
            sb.append(e[0].replace("\n", " ").replace("\t", " "))
              .append("\t").append(e[1]).append("\n");
        prefs.edit().putString("history", sb.toString()).apply();
    }

    private void removeHistoryHost(String host) {
        StringBuilder sb = new StringBuilder();
        String raw = prefs.getString("history", "");
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 2);
            if (p.length == 2 && !StartPage.hostKey(p[1]).equals(host))
                sb.append(line).append("\n");
        }
        prefs.edit().putString("history", sb.toString()).apply();
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager)
                    getSystemService(Context.INPUT_METHOD_SERVICE);
            if (getCurrentFocus() != null)
                imm.hideSoftInputFromWindow(getCurrentFocus().getWindowToken(), 0);
        } catch (Exception ignored) { }
    }

    @Override
    public void onBackPressed() {
        GTab t = cur();
        if (errorView.getVisibility() == View.VISIBLE) { hideError(); return; }
        if (t != null && !MainActivity.HOME_PAGE.equals(t.url) && t.canGoBack) {
            t.session.goBack();
        } else if (t != null && !MainActivity.HOME_PAGE.equals(t.url)) {
            showStart();
        } else if (tabs.size() > 1) {
            closeTab(current);
        } else {
            super.onBackPressed();
        }
    }

    // ---------- 2.1.1 site theme-color (Gecko: head fetch, no JS eval) ----------

    private void fetchThemeColor(final GTab tab, final String url) {
        final boolean webDark = SiteTheme.effectiveWebDark(this, dark);
        final int port = ProxyManager.isEnabled(this)
                ? ProxyManager.activeLocalPort() : 0;
        new Thread(new Runnable() {
            @Override public void run() {
                final int c = SiteTheme.fetchThemeColor(url, webDark, port);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (!url.equals(tab.url)) return;
                        if (c != tab.themeColor) {
                            tab.themeColor = c;
                            if (tab == cur()) applyChromeTheme(tab, true);
                        }
                    }
                });
            }
        }).start();
    }

    private void applyChromeTheme(GTab tab, boolean animate) {
        if (toolbarView == null) return;
        boolean home = tab == null
                || MainActivity.HOME_PAGE.equals(tab.url)
                || "about:blank".equals(tab.url);
        final int target = (!home && tab.themeColor != 0)
                ? tab.themeColor : (dark ? 0xFF171A21 : 0xFFFFFFFF);
        if (chromeAnimator != null) chromeAnimator.cancel();
        if (!animate || target == displayedChromeColor) {
            displayedChromeColor = target;
            paintChrome(target);
            return;
        }
        chromeAnimator = android.animation.ValueAnimator.ofObject(
                new android.animation.ArgbEvaluator(),
                displayedChromeColor, target);
        chromeAnimator.setDuration(280);
        chromeAnimator.addUpdateListener(
                new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(
                    android.animation.ValueAnimator a) {
                displayedChromeColor = (Integer) a.getAnimatedValue();
                paintChrome(displayedChromeColor);
            }
        });
        chromeAnimator.start();
    }

    private void paintChrome(int barBg) {
        int fg = SiteTheme.readableFg(barBg);
        int sub = SiteTheme.blend(barBg, fg, 0.62f);
        int pillBg = SiteTheme.blend(barBg, fg, 0.10f);
        if (toolbarView != null) toolbarView.setBackgroundColor(barBg);
        if (bottomView != null) bottomView.setBackgroundColor(barBg);
        if (addressContainer != null) {
            GradientDrawable d = new GradientDrawable();
            d.setColor(pillBg); d.setCornerRadius(dp(23));
            addressContainer.setBackground(d);
        }
        if (addressBar != null) {
            addressBar.setTextColor(fg);
            addressBar.setHintTextColor(sub);
        }
        if (lockIcon != null) lockIcon.setColorFilter(sub);
        if (homeBtn instanceof ImageButton)
            ((ImageButton) homeBtn).setColorFilter(fg);
        if (menuBtn != null) menuBtn.setColorFilter(fg);
        for (ImageButton b : bottomBtns) b.setColorFilter(fg);
        if (tabCountView != null) {
            tabCountView.setTextColor(fg);
            GradientDrawable square = new GradientDrawable();
            square.setColor(0x00000000);
            square.setStroke(dp(2), fg);
            square.setCornerRadius(dp(9));
            tabCountView.setBackground(new android.graphics.drawable.InsetDrawable(
                square, dp(9), dp(9), dp(9), dp(9)));
        }
        getWindow().setStatusBarColor(barBg);
        getWindow().setNavigationBarColor(barBg);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (SiteTheme.isDark(barBg)) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT
                    >= android.os.Build.VERSION_CODES.O)
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (android.os.Build.VERSION.SDK_INT
                    >= android.os.Build.VERSION_CODES.O)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        updateBookmarkStar();
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveSession(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyAddressBarPosition();
        if (startPage != null) startPage.refresh();
        updateBookmarkStar();
        String wd = prefs.getString(SiteTheme.PREF_WEB_DARK, "system");
        if (!wd.equals(lastWebDarkPref)) {
            lastWebDarkPref = wd;
            if (runtime != null) {
                try {
                    runtime.getSettings().setPreferredColorScheme(
                            SiteTheme.effectiveWebDark(this, dark)
                            ? GeckoRuntimeSettings.COLOR_SCHEME_DARK
                            : GeckoRuntimeSettings.COLOR_SCHEME_LIGHT);
                } catch (Exception ignored) { }
            }
            GTab ct = cur();
            if (ct != null && ct.url != null && ct.url.startsWith("http"))
                ct.session.reload();
        }
        // Proxy changed while in settings: Gecko runtime prefs are
        // fixed at creation, so a process restart is required.
        String sig = ProxyManager.configSignature(this);
        if (runtime != null && !sig.equals(proxySignatureAtStart)) {
            proxySignatureAtStart = sig;
            new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                    .setTitle("代理已变更")
                    .setMessage("Gecko 内核的代理在启动时固定，重启 App 后新代理才生效。")
                    .setPositiveButton("立即重启", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            Intent i = getPackageManager()
                                    .getLaunchIntentForPackage(getPackageName());
                            if (i != null) {
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                        | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                                startActivity(i);
                            }
                            Runtime.getRuntime().exit(0);
                        }
                    })
                    .setNegativeButton("稍后", null).show();
        }
        // Kernel switched back to WebView in settings.
        if (!"gecko".equals(prefs.getString("kernel_engine", "webview"))) {
            switchToWebView(cur() != null ? cur().url : null);
        }
    }
}
