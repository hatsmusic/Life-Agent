package me.lifebrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.Manifest;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.JavascriptInterface;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.SslErrorHandler;
import android.net.http.SslError;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.net.IDN;
import java.util.HashSet;
import java.util.Set;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

/**
 * Life Explore 1.0.3 — standalone browser, Chromium kernel via system WebView.
 *
 * 1.0.1 fixes (user-tested on a test device, Android 13):
 * 1. Omnibox search could not fire. Root causes found in 1.0.0 code:
 *    - The address bar was an AutoCompleteTextView whose OnEditorActionListener
 *      only accepted IME_ACTION_GO or Enter ACTION_DOWN. Chinese keyboards
 *      (some OEM / Sogou / Baidu) send IME_ACTION_SEARCH / DONE, or Enter as
 *      ACTION_UP / no KeyEvent at all — so pressing search did nothing.
 *    - Worse, refreshSuggestions() rebuilt the dropdown on every keystroke
 *      (unfiltered: ALL history + bookmarks + top sites), and Android
 *      consumes Enter to pick/dismiss that dropdown, so the editor action
 *      never fired while typing.
 *    Fix: plain EditText + our own suggestion ListView (never steals Enter),
 *    editor-action handler accepts EVERY action id, plus an OnKeyListener
 *    fallback for KEYCODE_ENTER, plus the search button. Suggestions are
 *    filtered by what was typed and tapping one navigates immediately.
 * 2. Search "failed" in China: default engine Google is unreachable without
 *    a VPN, and 1.0.0 only showed a Toast and left a blank page. Fix: a
 *    real error page (retry / switch to Bing and retry / home). Google stays
 *    the default engine; Bing/DuckDuckGo remain selectable in Settings.
 * 3. Frontend was bare: tab close was long-press-only, menu was a plain
 *    dialog list, no bottom bar, no lock icon, no error page, no long-press
 *    link menu, window.open tabs had no JS bridge/clients. All fixed here.
 * 4. window.open tabs now share the same WebView setup (bridge + clients +
 *    download listener + long-press) via setupTabWebView().
 *
 * 1.0.2 fixes (user re-tested 1.0.1, search still failed):
 *    - Default engine was STILL Google (searchUrl/Settings/HomeBridge/
 *      home.html all fell back to "google"). In mainland China without a
 *      VPN google.com/search never loads, and onReceivedError often does
 *      not fire promptly for a blocked main-frame load (long timeout /
 *      blank page), so the 1.0.1 error page + "换 Bing" button frequently
 *      never appeared. Fix: default engine is now Bing everywhere, plus a
 *      one-time migration that forces existing installs to Bing once
 *      (user can re-select Google afterwards and it sticks), plus
 *      auto-fallback: a Google/DuckDuckGo search that errors or does not
 *      finish within 8s is automatically retried on Bing with a toast.
 *    - The tap-to-search button existed (btn_go) but was a 32dp magnifier glyph
 *      with a transparent background — effectively invisible / hard to tap
 *      on the blue toolbar. Fix: a 56dp "搜索" text button with a solid
 *      teal background, always visible, so search works by tap even if
 *      the keyboard Enter never fires.
 * 1.0.3 audit fixes: JS bridge gated to the start page only (any website
 *    could previously read history/bookmarks via window.Life), Google
 *    engine selection actually saves, WebView debugging off, unknown
 *    URL schemes (weixin:// etc.) go to external apps instead of a blank
 *    error page, HTTP 4xx/5xx pages are shown instead of hidden behind
 *    the error overlay, error overlay is per-tab, search-fallback timer
 *    no longer hijacks a tab the user navigated away from, window.open
 *    respects the 8-tab cap and incognito, camera/mic asks per site.
 * Explicitly NOT in 1.0.3: extensions, Google account sync, cloud password
 * manager, cross-device reading-list sync. See BUILD.md roadmap.
 */
public class MainActivity extends Activity {

    public static final String HOME_PAGE = "about:life-home"; // 2.0.0 native start page
    private static final String TAG = "LifeBrowser";
    private static final int MAX_TABS = 8;
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int CAMERA_MIC_PERMISSION_REQUEST = 1002;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Safari/537.36";

    private static final String[] TOP_SITES = {
            "https://www.google.com/", "https://cn.bing.com/",
            "https://www.wikipedia.org/", "https://github.com/",
            "https://www.youtube.com/", "https://www.bilibili.com/",
            "https://www.zhihu.com/", "https://news.baidu.com/"
    };

    private static class Tab {
        WebView webView;
        String title = "新标签";
        String url = HOME_PAGE;
        String defaultUa;
        boolean desktop;
        boolean reader;
        boolean incognito;
        boolean loading;
        long loadSeq;
        String errorText;
        Bitmap favicon;
        Bitmap thumbnail;
        int themeColor; // 2.1.1 site theme-color, 0 = none/default chrome
        boolean popupPending; // window.open tab: first http load is a link open
        String group; // 2.1.2 tab group name (null = group by host)
        boolean pendingLoad; // 2.1.3 restored tab not loaded until first shown
    }

    private SharedPreferences prefs;
    private final List<Tab> tabs = new ArrayList<Tab>();
    private int currentTab = -1;

    private EditText addressBar;
    private ImageView lockIcon;
    private android.widget.ImageButton clearAddressBtn;
    private android.widget.ImageButton bookmarkStarBtn;
    private static final int BOOKMARKS_REQUEST = 3201;
    private ListView suggestionsList;
    private ArrayAdapter<String> suggestionsAdapter;
    private final List<String> suggestionTargets = new ArrayList<String>();
    private final List<Integer> suggestionIcons = new ArrayList<Integer>();
    private final List<String> suggestionFills = new ArrayList<String>();
    private TextView tabCountView;
    private ProgressBar progressBar;
    private FrameLayout webContainer;
    private LinearLayout toolbar;
    private LinearLayout errorView;
    private TextView errorMsg;
    private View addressContainer;
    private View toolbarSpacer;

    // Guards / state for the omnibox fix.
    private boolean suppressSuggestions = false; // true while setting text programmatically
    private boolean showingError = false;
    private String errorUrl = null;
    private String lastSearchQuery = null;
    // Bare domains typed in the omnibox are upgraded to https; if that
    // fails (site only serves http / broken TLS) retry http once.
    private final Set<String> httpsUpgradedUrls = new HashSet<String>();
    private final Set<String> httpFallbackTried = new HashSet<String>();
    // 1.0.2 search auto-fallback (Google/DuckDuckGo unreachable in China):
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearchTimeout = null;
    private int pendingSearchGen = 0;
    private String pendingSearchQuery = null;
    private String pendingSearchEngine = null;
    private Tab pendingSearchTab = null;
    private boolean pendingSearchCommitted = false;
    // 2.1.3 speed: spare pre-warmed WebView, preconnect throttle,
    // parsed history/bookmark cache, cookie-flush throttle.
    private WebView spareWebView = null;
    private final Map<String, Long> prewarmAt = new HashMap<String, Long>();
    private List<String[]> cachedHistory = null;
    private List<String[]> cachedBookmarks = null;
    private long lastCookieFlush = 0;
    private int suggestionGen = 0;

    private ValueCallback<Uri[]> filePathCallback;
    private Uri cameraPhotoUri;
    private android.webkit.PermissionRequest pendingPermissionRequest;
    // S8a: filtered (audio/video only) resources for the pending
    // system-permission round-trip; never grant request.getResources()
    // verbatim, it may carry non-capture resources.
    private String[] pendingPermissionResources;
    private android.webkit.PermissionRequest permissionDialogRequest;
    private AlertDialog permissionDialog;
    private boolean darkMode;
    private int displayedChromeColor; // 2.1.1 animated chrome tint
    private android.animation.ValueAnimator chromeAnimator;
    private String lastWebDarkPref = "";
    private final Runnable themePoll = new Runnable() {
        @Override public void run() {
            Tab t = currentTab();
            if (t != null) extractThemeColor(t);
            mainHandler.postDelayed(this, 3000);
        }
    };
    private String lastProxySignature = "";
    private StartPage startPage;
    private View startPageView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WebView.setWebContentsDebuggingEnabled(false); // 1.0.3: was true in release
        prefs = getSharedPreferences("life_browser", MODE_PRIVATE);
        IconTheme.apply(this);
        // 2.0.0 dual engine (Gecko edition only): if user picked Gecko
        // kernel, hand off to GeckoActivity (same prefs/bookmarks/proxy).
        if (EngineFlavor.HAS_GECKO && "gecko".equals(prefs.getString("kernel_engine", "webview"))
                && !getIntent().getBooleanExtra("force_webview", false)) {
            Intent gi = new Intent(); gi.setClassName(this, "me.lifebrowser.app.GeckoActivity");
            gi.setData(getIntent().getData());
            gi.setAction(getIntent().getAction());
            gi.putExtra(Intent.EXTRA_TEXT, getIntent().getStringExtra(Intent.EXTRA_TEXT));
            startActivity(gi);
            finish();
            return;
        }
        // 2.1.7 address bar default: bottom for NEW installs only.
        // A fresh install (or cleared data) has empty prefs here,
        // before the migrations below write their markers; every
        // existing install that ever launched already has those
        // markers, so it keeps the top bar unless the user chose
        // bottom in Settings. Decided once, then the pref is explicit.
        if (!prefs.contains("address_bar_bottom")) {
            boolean freshInstall = prefs.getAll().isEmpty();
            prefs.edit().putBoolean("address_bar_bottom", freshInstall).apply();
        }
        // 1.0.2 one-time migration: existing installs defaulted to Google,
        // which is unreachable in mainland China without a VPN, so search
        // appeared broken. Force Bing once; if the user later picks Google
        // in Settings / home-page chips, that choice sticks (flag stays set).
        if (!prefs.getBoolean("engine_default_bing_v102", false)) {
            prefs.edit().putString("search_engine", "bing")
                    .putBoolean("engine_default_bing_v102", true).apply();
        }
        // 1.1.4: Baidu added (was missing entirely) and becomes default.
        // mainland-tested Bing/Google/DuckDuckGo all failing without
        // VPN; Baidu is reliable. One-time migration: installs still on
        // the old forced Bing default move to Baidu; an explicit Google/
        // DuckDuckGo choice is respected.
        if (!prefs.getBoolean("engine_default_baidu_v114", false)) {
            String cur = prefs.getString("search_engine", "baidu");
            if ("bing".equals(cur))
                prefs.edit().putString("search_engine", "baidu").apply();
            prefs.edit().putBoolean("engine_default_baidu_v114", true).apply();
        }
        // 1.1.6: Bing split into 必应国内版 (cn.bing.com) and
        // 必应海外版 (www.bing.com, 非自由网络下可能打不开).
        // Existing "bing" choice meant the CN endpoint -> bing_cn.
        if ("bing".equals(prefs.getString("search_engine", "baidu")))
            prefs.edit().putString("search_engine", "bing_cn").apply();
        // Theme: default FOLLOW SYSTEM (phone is dark, app was
        // entirely white because night mode defaulted off). Tri-state
        // pref dark_mode_pref = system/on/off. Migration: users who
        // never toggled (old boolean absent/false) -> system; old
        // explicit true -> on.
        if (!prefs.contains("dark_mode_pref")) {
            prefs.edit().putString("dark_mode_pref",
                    prefs.getBoolean("dark_mode", false) ? "on" : "system").apply();
        }
        darkMode = effectiveDarkMode();
        displayedChromeColor = darkMode ? 0xFF171A21 : 0xFFFFFFFF;
        lastWebDarkPref = prefs.getString(SiteTheme.PREF_WEB_DARK, "system");
        // Built-in proxy (1.1.0): apply saved proxy before tabs load.
        lastProxySignature = ProxyManager.configSignature(this);
        ProxyManager.apply(this, new ProxyManager.Callback() {
            @Override public void onDone(boolean ok, String message) {
                if (!ok) Toast.makeText(MainActivity.this, message, Toast.LENGTH_LONG).show();
                Tab t = currentTab();
                if (t != null && ProxyManager.isEnabled(MainActivity.this)) t.webView.reload();
            }
        });
        setContentView(R.layout.activity_main);
        UpdateManager.checkOnStartup(this);

        toolbar = findViewById(R.id.toolbar);
        applyAddressBarPosition();
        addressContainer = findViewById(R.id.address_container);
        toolbarSpacer = findViewById(R.id.toolbar_spacer);
        addressBar = findViewById(R.id.address_bar);
        lockIcon = findViewById(R.id.lock_icon);
        clearAddressBtn = findViewById(R.id.btn_clear_address);
        bookmarkStarBtn = findViewById(R.id.btn_bookmark_star);
        suggestionsList = findViewById(R.id.suggestions_list);
        tabCountView = findViewById(R.id.tab_count);
        progressBar = findViewById(R.id.progress_bar);
        webContainer = findViewById(R.id.web_container);
        errorView = findViewById(R.id.error_view);
        errorMsg = findViewById(R.id.error_msg);
        startPage = new StartPage(this, darkMode, new StartPage.Callback() {
            @Override public void onOpen(String input) { openLinkOrInput(input); }
            @Override public void onRemoveHost(String host) { removeHistoryHost(host); }
            @Override public void onOpenBookmarks() { openBookmarksPage(); }
        });
        startPageView = startPage.build();
        startPageView.setVisibility(View.GONE);
        ((FrameLayout) webContainer.getParent()).addView(startPageView,
                new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));

        // ---- Omnibox: our own suggestions list (never steals Enter) ----
        suggestionsAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>()) {
            @Override public View getView(final int pos, View convert, ViewGroup parent) {
                // Chrome-style suggestion row: icon | text | fill arrow (↗
                // puts the text into the omnibox instead of navigating).
                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(10), dp(8), dp(10));
                row.setMinimumHeight(dp(48));
                row.setBackgroundColor(darkMode ? 0xFF171A21 : 0xFFFFFFFF);
                ImageView icon = new ImageView(MainActivity.this);
                icon.setImageResource(pos < suggestionIcons.size()
                        ? suggestionIcons.get(pos) : R.drawable.ic_search);
                icon.setColorFilter(darkMode ? 0xFF9AA3B2 : 0xFF68707D);
                LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(20), dp(20));
                iconLp.rightMargin = dp(14);
                row.addView(icon, iconLp);
                TextView tv = new TextView(MainActivity.this);
                tv.setText(getItem(pos));
                tv.setTextSize(15);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tv.setTextColor(darkMode ? 0xFFF2F4F7 : 0xFF171A21);
                row.addView(tv, new LinearLayout.LayoutParams(0,
                        LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                ImageView fill = new ImageView(MainActivity.this);
                fill.setImageResource(R.drawable.ic_arrow_up_right);
                fill.setColorFilter(darkMode ? 0xFF9AA3B2 : 0xFF68707D);
                fill.setPadding(dp(14), dp(14), dp(14), dp(14));
                fill.setMinimumWidth(dp(48));
                fill.setMinimumHeight(dp(48));
                fill.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (pos < suggestionFills.size()) {
                            suppressSuggestions = true;
                            addressBar.setText(suggestionFills.get(pos));
                            suppressSuggestions = false;
                            addressBar.requestFocus();
                            addressBar.setSelection(addressBar.getText().length());
                            refreshSuggestions(addressBar.getText().toString());
                            showKeyboard();
                        }
                    }
                });
                row.addView(fill);
                return row;
            }
        };
        suggestionsList.setAdapter(suggestionsAdapter);
        suggestionsList.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                if (pos >= 0 && pos < suggestionTargets.size()) {
                    openLinkOrInput(suggestionTargets.get(pos));
                }
            }
        });
        addressBar.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (suppressSuggestions) return;
                final int gen = ++suggestionGen;
                final String text = s.toString();
                mainHandler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (gen == suggestionGen && !suppressSuggestions)
                            refreshSuggestions(text);
                    }
                }, 50);
                prewarmHost(engineHost(currentEngine()));
                clearAddressBtn.setVisibility(s.length() > 0 ? View.VISIBLE : View.GONE);
            }
        });
        // Accept EVERY editor action (GO / SEARCH / DONE / SEND / NEXT / ...):
        // Chinese keyboards rarely send IME_ACTION_GO.
        addressBar.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER) {
                    if (event.getAction() == KeyEvent.ACTION_DOWN) {
                        loadInput(addressBar.getText().toString());
                        return true;
                    }
                    return true; // swallow ACTION_UP too, don't let it fall through
                }
                // Any IME action (GO, SEARCH, DONE, SEND, NEXT, UNSPECIFIED) = go.
                loadInput(addressBar.getText().toString());
                return true;
            }
        });
        // Fallback for keyboards that deliver a raw Enter key event instead
        // of an editor action.
        addressBar.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (keyCode == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN) {
                    loadInput(addressBar.getText().toString());
                    return true;
                }
                return false;
            }
        });
        addressBar.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override public void onFocusChange(View v, boolean hasFocus) {
                if (hasFocus) {
                    // 1.0.2: select-all only for a loaded URL (Chrome-style
                    // replace). If the user already typed a query and taps
                    // back into the box, keep their text and put the cursor
                    // at the end instead of selecting (and risking wiping) it.
                    String cur = addressBar.getText().toString();
                    if (cur.startsWith("http://") || cur.startsWith("https://")) {
                        addressBar.selectAll();
                    } else {
                        addressBar.setSelection(cur.length());
                    }
                    refreshSuggestions(cur);
                    prewarmHost(engineHost(currentEngine()));
                } else {
                    // Hide suggestions when the omnibox loses focus, but
                    // delayed so a tap on a suggestion still registers.
                    mainHandler.postDelayed(new Runnable() {
                        @Override public void run() {
                            if (!addressBar.hasFocus()) hideSuggestions();
                        }
                    }, 250);
                }
            }
        });
        clearAddressBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                addressBar.setText("");
                addressBar.requestFocus();
                showKeyboard();
            }
        });

        if (bookmarkStarBtn != null) bookmarkStarBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleBookmarkCurrent(); }
        });
        findViewById(R.id.btn_home).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { goHome(); }
        });
        findViewById(R.id.btn_menu).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(); }
        });
        tabCountView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showTabsDialog(); }
        });
        // 2.1.0 bottom toolbar
        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                Tab t = currentTab(); if (t != null && t.webView.canGoBack()) t.webView.goBack(); }
        });
        findViewById(R.id.btn_forward).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
                Tab t = currentTab(); if (t != null && t.webView.canGoForward()) t.webView.goForward(); }
        });
        findViewById(R.id.btn_bottom_home).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); goHome(); }
        });
        findViewById(R.id.btn_bottom_tabs).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); showTabsDialog(); }
        });
        findViewById(R.id.btn_new_tab).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); newTab(false); }
        });

        // ---- Error page buttons ----
        findViewById(R.id.btn_error_retry).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Tab t = currentTab();
                if (t != null) {
                    hideError();
                    t.webView.reload();
                }
            }
        });
        findViewById(R.id.btn_error_bing).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                prefs.edit().putString("search_engine", "baidu").apply();
                hideError();
                Tab t = currentTab();
                if (t == null) return;
                String q = lastSearchQuery;
                if ((q == null || q.length() == 0) && errorUrl != null) {
                    try { q = Uri.parse(errorUrl).getHost(); } catch (Exception ignored) { }
                }
                if (q != null && q.length() > 0) {
                    lastSearchQuery = q;
                    t.webView.loadUrl(searchUrlFor("baidu", q));
                } else {
                    t.webView.reload();
                }
                Toast.makeText(MainActivity.this, "已用百度搜索", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btn_error_home).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideError(); goHome(); }
        });
        View proxySettingsBtn = findViewById(R.id.btn_error_proxy_settings);
        if (proxySettingsBtn != null) {
            proxySettingsBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this,
                            ProxySettingsActivity.class));
                }
            });
        }
        // Escape hatch: dead proxy node must not trap the user.
        findViewById(R.id.btn_error_disable_proxy).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ProxyManager.setEnabled(MainActivity.this, false);
                final String retryUrl = errorUrl;
                hideError();
                ProxyManager.apply(MainActivity.this, new ProxyManager.Callback() {
                    @Override public void onDone(boolean ok, String message) {
                        lastProxySignature = ProxyManager.configSignature(MainActivity.this);
                        Toast.makeText(MainActivity.this, "代理已关闭，正在直连重试",
                                Toast.LENGTH_SHORT).show();
                        Tab t = currentTab();
                        if (t != null) {
                            if (retryUrl != null && retryUrl.startsWith("http"))
                                t.webView.loadUrl(retryUrl);
                            else t.webView.reload();
                        }
                    }
                });
            }
        });

        applyDarkMode();
        if (savedInstanceState != null) {
            newTab(false);
            Tab t = currentTab();
            if (t != null) t.webView.restoreState(savedInstanceState);
        } else if (!restoreSessionTabs()) {
            newTab(false);
        }
        // Launched from outside (Bot Work "+" drawer deep link, browser link,
        // or share): open the requested URL instead of the start page.
        handleExternalIntent(getIntent());
        scheduleWarmup();
    }

    /** 2.1.3: after first paint, pay WebView renderer init + engine
     *  DNS/TLS in idle time so first search / new tab is instant. */
    private void scheduleWarmup() {
        mainHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (isFinishing()) return;
                if (spareWebView == null) {
                    try {
                        spareWebView = new WebView(MainActivity.this);
                        configureWebViewSettings(spareWebView);
                    } catch (Exception ignored) { spareWebView = null; }
                }
                prewarmHost(engineHost(currentEngine()));
                prewarmHost("www.baidu.com");
            }
        }, 1600);
    }

    private String engineHost(String engine) {
        if ("google".equals(engine)) return "www.google.com";
        if ("duckduckgo".equals(engine)) return "duckduckgo.com";
        if ("bing_global".equals(engine)) return "www.bing.com";
        if ("bing_cn".equals(engine) || "bing".equals(engine)) return "cn.bing.com";
        return "www.baidu.com";
    }

    /** DNS + TLS preconnect (HEAD /) in background, throttled 5 min
     *  per host, through the in-app proxy when it is on. Warms the
     *  resolver and proves reachability; WebView reuses DNS cache. */
    private void prewarmHost(final String host) {
        if (host == null || host.length() == 0) return;
        long now = System.currentTimeMillis();
        Long last = prewarmAt.get(host);
        if (last != null && now - last < 5 * 60 * 1000) return;
        prewarmAt.put(host, now);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    java.net.InetAddress.getAllByName(host);
                    java.net.Proxy proxy = java.net.Proxy.NO_PROXY;
                    if (ProxyManager.isEnabled(MainActivity.this)
                            && ProxyManager.activeLocalPort() > 0) {
                        proxy = new java.net.Proxy(java.net.Proxy.Type.HTTP,
                                new java.net.InetSocketAddress("127.0.0.1",
                                        ProxyManager.activeLocalPort()));
                    }
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection)
                            new java.net.URL("https://" + host + "/").openConnection(proxy);
                    c.setRequestMethod("HEAD");
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(4000);
                    c.setInstanceFollowRedirects(false);
                    c.getResponseCode();
                    c.disconnect();
                } catch (Exception ignored) { }
            }
        }).start();
    }

    private WebView obtainWebView() {
        if (spareWebView != null) {
            WebView wv = spareWebView;
            spareWebView = null;
            scheduleWarmup();
            return wv;
        }
        return new WebView(this);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleExternalIntent(intent);
    }

    /**
     * Integration hook for the Bot Work chat "+" drawer (and any other app):
     * - lifebrowser://open?url=<url-encoded url>  -> open that URL
     * - http(s)://... VIEW intent                 -> open that URL
     * - ACTION_SEND text/plain                     -> open the shared URL/text
     * Plain MAIN/LAUNCHER intents (no data) just open the start page.
     * Called from onCreate and onNewIntent (activity is singleTask).
     */
    private void handleExternalIntent(Intent intent) {
        if (intent == null) return;
        String target = null;
        Uri data = intent.getData();
        if (data != null) {
            if ("lifebrowser".equals(data.getScheme())) {
                target = data.getQueryParameter("url");
                if (target == null) target = data.getQueryParameter("q");
            } else if ("http".equals(data.getScheme()) || "https".equals(data.getScheme())) {
                target = data.toString();
            }
        }
        if (target == null && Intent.ACTION_SEND.equals(intent.getAction())) {
            String text = intent.getStringExtra(Intent.EXTRA_TEXT);
            if (text != null) target = extractUrl(text);
        }
        if (target != null && target.trim().length() > 0) {
            // Explicitly sent to Life (lifebrowser://, VIEW chooser,
            // share): always built-in, even own-domain / t.me links and
            // even when 打开链接=外部浏览器.
            loadInput(target.trim());
        }
    }

    private String extractUrl(String text) {
        for (String tok : text.split("\\s+")) {
            if (tok.startsWith("http://") || tok.startsWith("https://")) return tok;
        }
        return text.trim();
    }

    // ---------------- tabs ----------------

    private Tab currentTab() {
        if (currentTab < 0 || currentTab >= tabs.size()) return null;
        return tabs.get(currentTab);
    }

    private void newTab(boolean incognito) {
        if (tabs.size() >= MAX_TABS) {
            Toast.makeText(this, "最多只能开 " + MAX_TABS + " 个标签页，请先关闭一个（点标签页上的 ×）",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final Tab tab = new Tab();
        tab.incognito = incognito;
        if (incognito) {
            tab.title = "无痕";
            Toast.makeText(this, "无痕标签页：不记录历史。系统内核的 Cookie 与普通标签共用，"
                    + "关闭无痕不会清除普通登录状态；要真隔离请用 Gecko 内核无痕",
                    Toast.LENGTH_LONG).show();
        }
        WebView wv = obtainWebView();
        tab.webView = wv;
        configureWebViewSettings(wv);
        tab.defaultUa = wv.getSettings().getUserAgentString();
        setupTabWebView(tab, wv);
        tabs.add(tab);
        webContainer.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        switchTab(tabs.size() - 1);
        String hp = homepageUrl();
        if (HOME_PAGE.equals(hp)) showStartPage(tab); else wv.loadUrl(hp);
    }

    /** Used by window.open: create the tab without loading the homepage. */
    private Tab newTabInternal(boolean incognito) {
        final Tab tab = new Tab();
        tab.incognito = incognito;
        tab.title = incognito ? "无痕" : "新标签";
        WebView wv = obtainWebView();
        tab.webView = wv;
        configureWebViewSettings(wv);
        tab.defaultUa = wv.getSettings().getUserAgentString();
        setupTabWebView(tab, wv);
        tabs.add(tab);
        webContainer.addView(wv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        return tab;
    }

    /**
     * Shared WebView wiring for every tab (1.0.1: window.open tabs used to
     * miss the JS bridge, clients, download listener and long-press menu).
     */
    private void setupTabWebView(final Tab tab, final WebView wv) {
        // 2.0.0: no JS bridge at all (native start page replaced home.html)
        wv.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return handleUrl(tab, request.getUrl(),
                        request.hasGesture(), request.isRedirect());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(tab, Uri.parse(url), true, false);
            }
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if ("about:blank".equals(url) && HOME_PAGE.equals(tab.url)) {
                    // Internal placeholder only: never show in omnibox,
                    // never hide the native start page.
                    if (tab == currentTab()) {
                        updateChromeForUrl(HOME_PAGE);
                        setAddressBarText("");
                        progressBar.setVisibility(View.GONE);
                    }
                    return;
                }
                tab.url = url;
                tab.errorText = null;
                tab.loading = true;
                tab.themeColor = 0; // new navigation: reset tint
                if (tab == currentTab()) applyChromeTheme(tab, true);
                final long seq = ++tab.loadSeq;
                final String startedUrl = url;
                // Dead proxy node / unreachable host: surface the error
                // page (with 关闭代理并重试) instead of spinning forever.
                mainHandler.postDelayed(new Runnable() {
                    @Override public void run() {
                        if (tab.loading && tab.loadSeq == seq && tab == currentTab()
                                && startedUrl != null && startedUrl.startsWith("http")) {
                            tab.loading = false;
                            progressBar.setVisibility(View.GONE);
                            showError(errorExplanation(-8, "", startedUrl), startedUrl);
                        }
                    }
                }, 20000);
                if (pendingSearchTab == tab && isUnreachableSearchUrl(url)) {
                    pendingSearchCommitted = true; // engine responded
                } else if (pendingSearchTab == tab && !isUnreachableSearchUrl(url)) {
                    cancelPendingSearchFallback();
                }
                tab.reader = false;
                if (url != null && url.startsWith("http") && tab == currentTab()
                        && startPageView != null) startPageView.setVisibility(View.GONE);
                hideSuggestions();
                if (tab == currentTab()) {
                    hideError();
                    updateChromeForUrl(url);
                    progressBar.setVisibility(HOME_PAGE.equals(url)
                            ? View.GONE : View.VISIBLE);
                    progressBar.setProgress(0);
                    setAddressBarText(HOME_PAGE.equals(url) ? "" : url);
                    updateLockIcon(url);
                }
            }
            @Override
            public void onPageFinished(WebView view, String url) {
                if ("about:blank".equals(url) && HOME_PAGE.equals(tab.url)) {
                    tab.loading = false;
                    if (tab == currentTab()) {
                        updateChromeForUrl(HOME_PAGE);
                        setAddressBarText("");
                        progressBar.setVisibility(View.GONE);
                    }
                    return;
                }
                tab.url = url;
                tab.loading = false;
                // A finished search page cancels the auto-fallback timer.
                if (pendingSearchTab == tab && pendingSearchQuery != null && url != null
                        && (url.contains("google.com/search")
                            || url.contains("duckduckgo.com")
                            || url.contains("bing.com/search")
                            || url.contains("baidu.com/s"))) {
                    cancelPendingSearchFallback();
                }
                if (tab == currentTab()) progressBar.setVisibility(View.GONE);
                if (HOME_PAGE.equals(url)) {
                    // Home tab is "起始页", never the page title "Life Explore"
                    // (which truncates to "Life Brows..." in the tab bar).
                    tab.title = "起始页";
                    if (tab == currentTab()) rebuildTabs();
                } else if (tab.title == null || tab.title.equals("新标签") || tab.title.equals("无痕")) {
                    tab.title = view.getTitle() != null ? view.getTitle() : url;
                    if (tab == currentTab()) rebuildTabs();
                }
                if (!tab.incognito && url != null && url.startsWith("http")) {
                    recordHistory(view.getTitle(), url);
                }
                long nowFlush = System.currentTimeMillis();
                if (nowFlush - lastCookieFlush > 10000) {
                    lastCookieFlush = nowFlush;
                    CookieManager.getInstance().flush();
                }
                if (tab == currentTab()) updateBookmarkStar();
                saveSession(false);
                extractThemeColor(tab);
                mainHandler.postDelayed(new Runnable() {
                    @Override public void run() { extractThemeColor(tab); }
                }, 700);
            }
            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                            WebResourceResponse errorResponse) {
                // 1.0.3: do NOT cover the page with our error overlay for
                // HTTP 4xx/5xx — the site's own error page (404 etc.) is
                // more useful, and covering it made retry loop forever.
            }
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request == null || !request.isForMainFrame()) return;
                String failUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                int code = error != null ? error.getErrorCode() : -1;
                String desc = "";
                if (error != null && error.getDescription() != null)
                    desc = error.getDescription().toString();
                // Failed non-Baidu SEARCH -> retry on Baidu immediately.
                if (pendingSearchQuery != null && isUnreachableSearchUrl(failUrl)) {
                    String q = pendingSearchQuery;
                    cancelPendingSearchFallback();
                    fallbackSearchToBing(tab, q);
                    return;
                }
                // Bare domain we upgraded to https failed: try http once
                // (many small sites still only serve http / broken TLS).
                if (failUrl.startsWith("https://")
                        && httpsUpgradedUrls.contains(failUrl)
                        && !httpFallbackTried.contains(failUrl)
                        && (code == WebViewClient.ERROR_CONNECT
                            || code == WebViewClient.ERROR_IO
                            || code == WebViewClient.ERROR_TIMEOUT
                            || code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE
                            || desc.contains("ERR_CONNECTION")
                            || desc.contains("ERR_SSL")
                            || desc.contains("ERR_TIMED_OUT"))) {
                    httpFallbackTried.add(failUrl);
                    String httpUrl = "http://" + failUrl.substring("https://".length());
                    Toast.makeText(MainActivity.this,
                            "这个网站的 https 打不开，改用 http 打开（不加密，勿输入密码）",
                            Toast.LENGTH_LONG).show();
                    view.loadUrl(httpUrl);
                    return;
                }
                if (tab != currentTab()) return;
                tab.loading = false;
                progressBar.setVisibility(View.GONE);
                showError(errorExplanation(code, desc, failUrl), failUrl);
            }
            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler,
                                           SslError error) {
                // Never silently proceed past a bad certificate; show a
                // plain-Chinese error page instead of a blank page.
                handler.cancel();
                if (tab != currentTab()) return;
                tab.loading = false;
                progressBar.setVisibility(View.GONE);
                String url = error != null ? error.getUrl() : tab.url;
                String reason = "网站的安全证书有问题（过期、域名对不上或不被信任），已停止打开，防止被冒充。";
                if (error != null && error.getPrimaryError() == SslError.SSL_EXPIRED)
                    reason = "网站的安全证书已过期，已停止打开。";
                else if (error != null && error.getPrimaryError() == SslError.SSL_IDMISMATCH)
                    reason = "网站的安全证书和域名对不上，已停止打开，防止被冒充。";
                showError(reason + proxyStateHint(url), url);
            }
        });
        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                Tab cur = currentTab();
                if (cur != null && view == cur.webView) {
                    progressBar.setProgress(newProgress);
                    if (newProgress >= 50 && pendingSearchTab == cur)
                        cancelPendingSearchFallback(); // results rendering
                    if (newProgress >= 70) extractThemeColor(cur);
                    if (newProgress >= 100) progressBar.setVisibility(View.GONE);
                }
            }
            @Override
            public void onReceivedIcon(WebView view, Bitmap icon) {
                if (icon != null) tab.favicon = icon;
            }
            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && title.length() > 0) {
                    // Never let the start page's <title> ("Life Explore")
                    // become the tab label.
                    tab.title = HOME_PAGE.equals(tab.url) ? "起始页" : title;
                    if (tab == currentTab()) rebuildTabs();
                }
            }
            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture,
                                          android.os.Message resultMsg) {
                if (resultMsg == null || resultMsg.obj == null) return false;
                if (tabs.size() >= MAX_TABS) {
                    Toast.makeText(MainActivity.this,
                            "最多只能开 " + MAX_TABS + " 个标签页，请先关闭一个",
                            Toast.LENGTH_LONG).show();
                    return false;
                }
                Tab nt = newTabInternal(tab.incognito);
                nt.popupPending = true;
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(nt.webView);
                resultMsg.sendToTarget();
                switchTab(tabs.size() - 1);
                return true;
            }
            @Override
            public void onPermissionRequest(android.webkit.PermissionRequest request) {
                // S8a: only audio/video capture may ever be granted.
                // Any other resource (MIDI, protected media, ...) is
                // stripped; a request with no capture resource is
                // denied outright, without a dialog or system prompt.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
                    request.deny();
                    return;
                }
                String[] toGrant = filterCaptureResources(request.getResources());
                if (toGrant.length == 0) {
                    request.deny();
                    return;
                }
                // One site prompt at a time: a second request while
                // one is showing is denied (the site may retry),
                // instead of stacking dialogs the user cannot tell
                // apart by origin.
                if (permissionDialog != null && permissionDialog.isShowing()) {
                    request.deny();
                    return;
                }
                showSitePermissionDialog(request, toGrant);
            }
            @Override
            public void onPermissionRequestCanceled(
                    android.webkit.PermissionRequest request) {
                // Page navigated away / request withdrawn: close the
                // prompt and drop any pending system round-trip so a
                // later tap or result cannot grant a dead request.
                if (request == permissionDialogRequest && permissionDialog != null) {
                    permissionDialog.dismiss();
                }
                if (request == pendingPermissionRequest) {
                    pendingPermissionRequest = null;
                    pendingPermissionResources = null;
                }
                request.deny();
            }
            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                Intent contentIntent = new Intent(Intent.ACTION_GET_CONTENT);
                contentIntent.addCategory(Intent.CATEGORY_OPENABLE);
                contentIntent.setType("*/*");
                String[] mimeTypes = params.getAcceptTypes();
                if (mimeTypes != null && mimeTypes.length > 0 && mimeTypes[0] != null
                        && !mimeTypes[0].isEmpty()) {
                    contentIntent.setType(mimeTypes[0]);
                    if (mimeTypes.length > 1) {
                        contentIntent.putExtra(Intent.EXTRA_MIME_TYPES, mimeTypes);
                    }
                }
                Intent chooser = new Intent(Intent.ACTION_CHOOSER);
                chooser.putExtra(Intent.EXTRA_INTENT, contentIntent);
                try {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "life_upload.jpg");
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES);
                    }
                    cameraPhotoUri = getContentResolver().insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (cameraPhotoUri != null) {
                        Intent cameraIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                        cameraIntent.putExtra(MediaStore.EXTRA_OUTPUT, cameraPhotoUri);
                        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{cameraIntent});
                    }
                } catch (Exception ignored) { cameraPhotoUri = null; }
                try {
                    startActivityForResult(chooser, FILE_CHOOSER_REQUEST);
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(MainActivity.this, "没有可用的文件选择器", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });
        wv.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String userAgent, String contentDisposition,
                                        String mimeType, long contentLength) {
                if (url != null && (url.startsWith("blob:") || url.startsWith("data:"))) {
                    Toast.makeText(MainActivity.this,
                            "这个下载是网页临时生成的，暂时无法直接下载",
                            Toast.LENGTH_LONG).show();
                    return;
                }
                startDownload(url, userAgent, contentDisposition, mimeType);
            }
        });
        // Long-press a link: built-in first, external/companion/Telegram explicit.
        wv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                WebView.HitTestResult r = wv.getHitTestResult();
                if (r != null && r.getExtra() != null
                        && (r.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE
                            || r.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                            || r.getType() == WebView.HitTestResult.IMAGE_ANCHOR_TYPE)) {
                    final String link = r.getExtra();
                    final java.util.List<String> items = new java.util.ArrayList<String>();
                    items.add("在新标签页中打开（内置浏览器）");
                    items.add("在当前标签页打开（内置浏览器）");
                    if (LinkRouter.isHttp(link)) items.add("用外部浏览器打开");
                    if (LinkRouter.isOwnSite(link)) items.add("用 " + AppConfig.COMPANION_NAME + " 打开");
                    if (LinkRouter.isTelegramLink(link)
                            && LinkRouter.telegramPackage(MainActivity.this) != null)
                        items.add("用 Telegram 打开");
                    items.add("复制链接");
                    items.add("分享链接");
                    new AlertDialog.Builder(MainActivity.this, dialogTheme())
                            .setTitle(link)
                            .setItems(items.toArray(new String[0]),
                                    new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int which) {
                                    String act = items.get(which);
                                    if (act.startsWith("在新标签页")) {
                                        newTab(tab.incognito);
                                        Tab t = currentTab();
                                        if (t != null) t.webView.loadUrl(link);
                                    } else if (act.startsWith("在当前标签页")) {
                                        tab.webView.loadUrl(link);
                                    } else if (act.equals("用外部浏览器打开")) {
                                        LinkRouter.openExternalBrowser(
                                                MainActivity.this, link);
                                    } else if (act.equals("用 " + AppConfig.COMPANION_NAME + " 打开")) {
                                        if (!LinkRouter.openInCompanion(MainActivity.this, link))
                                            tab.webView.loadUrl(link);
                                    } else if (act.equals("用 Telegram 打开")) {
                                        if (!LinkRouter.openInTelegram(
                                                MainActivity.this, link))
                                            tab.webView.loadUrl(link);
                                    } else if (act.equals("复制链接")) {
                                        ClipboardManager cm = (ClipboardManager) getSystemService(
                                                Context.CLIPBOARD_SERVICE);
                                        cm.setPrimaryClip(ClipData.newPlainText("link", link));
                                        Toast.makeText(MainActivity.this, "链接已复制",
                                                Toast.LENGTH_SHORT).show();
                                    } else {
                                        Intent i = new Intent(Intent.ACTION_SEND);
                                        i.setType("text/plain");
                                        i.putExtra(Intent.EXTRA_TEXT, link);
                                        startActivity(Intent.createChooser(i, "分享链接"));
                                    }
                                }
                            })
                            .show();
                    return true;
                }
                return false; // let WebView handle text selection etc.
            }
        });
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /** Small page thumbnail for the tab-overview grid. Best-effort:
     *  any failure just leaves the previous thumbnail / placeholder. */
    private void captureThumbnail(Tab t) {
        if (t == null || t.webView == null) return;
        try {
            int w = t.webView.getWidth(), h = t.webView.getHeight();
            if (w <= 0 || h <= 0) return;
            float scale = 270f / w;
            int th = Math.max(1, (int) (h * scale));
            if (th > 480) th = 480;
            Bitmap bmp = Bitmap.createBitmap(270, th, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bmp);
            canvas.scale(scale, scale);
            t.webView.draw(canvas);
            t.thumbnail = bmp;
        } catch (Exception ignored) { }
    }

    private void switchTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (index != currentTab) captureThumbnail(currentTab());
        currentTab = index;
        for (int i = 0; i < tabs.size(); i++) {
            tabs.get(i).webView.setVisibility(i == index ? View.VISIBLE : View.GONE);
        }
        Tab t = tabs.get(index);
        if (t.pendingLoad) {
            t.pendingLoad = false;
            if (!HOME_PAGE.equals(t.url)) t.webView.loadUrl(t.url);
        }
        updateChromeForUrl(t.url);
        setAddressBarText(HOME_PAGE.equals(t.url) || "about:blank".equals(t.url) ? "" : t.url);
        updateLockIcon(t.url);
        if (t.errorText != null) {
            showingError = true;
            errorMsg.setText(t.errorText);
            View disableProxy = findViewById(R.id.btn_error_disable_proxy);
            if (disableProxy != null)
                disableProxy.setVisibility(
                        ProxyManager.isEnabled(this) ? View.VISIBLE : View.GONE);
            errorView.setVisibility(View.VISIBLE);
        } else {
            showingError = false;
            errorView.setVisibility(View.GONE);
        }
        hideSuggestions();
        hideKeyboard();
        rebuildTabs();
        updateBookmarkStar();
        applyChromeTheme(t, true); // per-tab theme colour restored
        saveSession(false);
    }

    private void closeTab(int index) {
        if (index < 0 || index >= tabs.size()) return;
        if (tabs.size() <= 1) {
            Toast.makeText(this, "只剩一个标签页了", Toast.LENGTH_SHORT).show();
            return;
        }
        Tab t = tabs.remove(index);
        webContainer.removeView(t.webView);
        t.webView.destroy();
        if (t.incognito) {
            // 2.0.1 login-drop fix: WebView has ONE CookieManager for
            // all tabs, so removeAllCookies() here used to sign every
            // normal tab out (登录态会掉). Never wipe normal
            // cookies for an incognito tab; Gecko private mode is
            // the truly isolated path.
            CookieManager.getInstance().flush();
            Toast.makeText(this, "无痕标签已关闭，普通登录状态已保留",
                    Toast.LENGTH_SHORT).show();
        }
        saveSession(false);
        if (index < currentTab) currentTab--;
        if (currentTab >= tabs.size()) currentTab = tabs.size() - 1;
        if (currentTab < 0) currentTab = 0;
        switchTab(currentTab);
    }

    /** Chrome-style: no tab strip; the square button in the top bar
     *  shows the count and opens the tab-overview grid. */
    private void rebuildTabs() {
        tabCountView.setText(String.valueOf(tabs.size()));
        Tab t = currentTab();
        View back = findViewById(R.id.btn_back);
        View fwd = findViewById(R.id.btn_forward);
        if (back != null) back.setAlpha(t != null && t.webView.canGoBack() ? 1f : 0.3f);
        if (fwd != null) fwd.setAlpha(t != null && t.webView.canGoForward() ? 1f : 0.3f);
    }

    // 2.1.2 address bar position: top or bottom above the bottom
    // toolbar (2.1.7: bottom is the new-install default, existing
    // installs keep their position). Moves the whole toolbar row;
    // setting lives in Settings (pref address_bar_bottom). The
    // suggestions list moves with it: below the bar in top mode,
    // directly above the bar in bottom mode, so suggestions never
    // appear at the opposite end of the screen from the typing.
    private void applyAddressBarPosition() {
        try {
            View toolbarView = findViewById(R.id.toolbar);
            View bottomBar = findViewById(R.id.bottom_bar);
            View suggestions = findViewById(R.id.suggestions_list);
            if (toolbarView == null || bottomBar == null) return;
            android.view.ViewGroup root = (android.view.ViewGroup) toolbarView.getParent();
            if (root == null) return;
            boolean bottom = prefs.getBoolean("address_bar_bottom", false);
            if (bottom) {
                if (root.indexOfChild(toolbarView) < root.indexOfChild(bottomBar)) {
                    root.removeView(toolbarView);
                    root.addView(toolbarView, root.indexOfChild(bottomBar));
                }
                if (suggestions != null
                        && root.indexOfChild(suggestions)
                                != root.indexOfChild(toolbarView) - 1) {
                    root.removeView(suggestions);
                    root.addView(suggestions, root.indexOfChild(toolbarView));
                }
            } else {
                if (root.indexOfChild(toolbarView) > 0) {
                    root.removeView(toolbarView);
                    root.addView(toolbarView, 0);
                }
                if (suggestions != null
                        && root.indexOfChild(suggestions) != 1) {
                    root.removeView(suggestions);
                    root.addView(suggestions, 1);
                }
            }
        } catch (Exception ignored) { }
    }

    private String tabGroupLabel(Tab t) {
        if (t.group != null && t.group.length() > 0) return t.group;
        try {
            String host = Uri.parse(t.url == null ? "" : t.url).getHost();
            if (host != null && host.length() > 0) {
                String saved = prefs.getString("tab_group_" + host, "");
                return saved.length() > 0 ? saved : host;
            }
        } catch (Exception ignored) { }
        return "未分组";
    }

    private void showTabsDialog() {
        if (tabs.isEmpty()) return;
        captureThumbnail(currentTab());
        final int bg = darkMode ? 0xFF171A21 : 0xFFEEF1F5;
        final int cardBg = darkMode ? 0xFF22262F : 0xFFFFFFFF;
        final int fg = darkMode ? 0xFFF2F4F7 : 0xFF171A21;
        final int sub = darkMode ? 0xFF9AA3B2 : 0xFF68707D;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));
        final EditText search = new EditText(this);
        search.setHint("搜索标签页");
        search.setSingleLine(true);
        search.setTextColor(fg);
        search.setHintTextColor(sub);
        search.setBackground(pill(darkMode ? 0xFF22262F : 0xFFFFFFFF,
                darkMode ? 0xFF68707D : 0xFFDFE3EA));
        search.setPadding(dp(16), dp(8), dp(16), dp(8));
        root.addView(search, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        ScrollView scroll = new ScrollView(this);
        final GridLayout grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(0, dp(10), 0, 0);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        Button newTabBtn = new Button(this);
        newTabBtn.setText("＋ 新标签页");
        newTabBtn.setAllCaps(false);
        newTabBtn.setTextColor(fg);
        newTabBtn.setBackground(pill(cardBg, darkMode ? 0xFF68707D : 0xFFDFE3EA));
        root.addView(newTabBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        Button bookmarksBtn = new Button(this);
        bookmarksBtn.setText("常驻书签页");
        bookmarksBtn.setAllCaps(false);
        bookmarksBtn.setTextColor(fg);
        bookmarksBtn.setBackground(pill(cardBg, darkMode ? 0xFF68707D : 0xFFDFE3EA));
        root.addView(bookmarksBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        final AlertDialog dlg = new AlertDialog.Builder(this, dialogTheme())
                .setTitle("标签页（" + tabs.size() + "/" + MAX_TABS + "）")
                .setView(root)
                .setNegativeButton("关闭", null)
                .create();
        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = new Runnable() {
            @Override public void run() {
                grid.removeAllViews();
                String q = search.getText().toString().trim().toLowerCase();
                int colW = (getResources().getDisplayMetrics().widthPixels - dp(48)) / 2;
                for (int i = 0; i < tabs.size(); i++) {
                    final int idx = i;
                    final Tab t = tabs.get(i);
                    String title = t.title == null ? "新标签" : t.title;
                    String url = t.url == null ? "" : t.url;
                    if (q.length() > 0 && !title.toLowerCase().contains(q)
                            && !url.toLowerCase().contains(q)
                            && !tabGroupLabel(t).toLowerCase().contains(q)) continue;
                    LinearLayout card = new LinearLayout(MainActivity.this);
                    card.setOrientation(LinearLayout.VERTICAL);
                    GradientDrawable cardShape = new GradientDrawable();
                    cardShape.setColor(cardBg);
                    cardShape.setCornerRadius(dp(20));
                    cardShape.setStroke(dp(idx == currentTab ? 2 : 1),
                            idx == currentTab ? (darkMode ? 0xFFF2F4F7 : 0xFF171A21)
                                    : (darkMode ? 0xFF68707D : 0xFFDFE3EA));
                    card.setBackground(cardShape);
                    card.setPadding(dp(14), dp(12), dp(8), dp(14));
                    LinearLayout head = new LinearLayout(MainActivity.this);
                    head.setOrientation(LinearLayout.HORIZONTAL);
                    head.setGravity(Gravity.CENTER_VERTICAL);
                    if (t.favicon != null) {
                        ImageView iv = new ImageView(MainActivity.this);
                        iv.setImageBitmap(t.favicon);
                        head.addView(iv, new LinearLayout.LayoutParams(dp(18), dp(18)));
                    } else {
                        ImageView globe = new ImageView(MainActivity.this);
                        globe.setImageResource(t.incognito
                                ? R.drawable.ic_incognito : R.drawable.ic_globe);
                        globe.setColorFilter(sub);
                        head.addView(globe, new LinearLayout.LayoutParams(dp(18), dp(18)));
                    }
                    TextView tv = new TextView(MainActivity.this);
                    tv.setText((t.incognito ? "无痕 · " : "") + title + "  [" + tabGroupLabel(t) + "]");
                    tv.setTextSize(13);
                    tv.setSingleLine(true);
                    tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    tv.setTextColor(fg);
                    tv.setPadding(dp(8), 0, dp(4), 0);
                    head.addView(tv, new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                    TextView x = new TextView(MainActivity.this);
                    x.setText("×");
                    x.setTextSize(19);
                    x.setTextColor(sub);
                    x.setGravity(Gravity.CENTER);
                    x.setMinWidth(dp(48));
                    x.setMinHeight(dp(48));
                    x.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            closeTab(idx);
                            if (tabs.size() <= 1) { dlg.dismiss(); return; }
                            rebuild[0].run();
                        }
                    });
                    head.addView(x);
                    card.addView(head);
                    if (t.thumbnail != null) {
                        ImageView thumb = new ImageView(MainActivity.this);
                        thumb.setImageBitmap(t.thumbnail);
                        thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
                        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT, dp(150));
                        tp.topMargin = dp(8);
                        card.addView(thumb, tp);
                    } else {
                        TextView urlTv = new TextView(MainActivity.this);
                        urlTv.setText(HOME_PAGE.equals(url) ? "起始页" : url);
                        urlTv.setTextSize(12);
                        urlTv.setTextColor(sub);
                        urlTv.setMaxLines(3);
                        urlTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                        urlTv.setPadding(0, dp(10), dp(4), dp(10));
                        card.addView(urlTv);
                    }
                    card.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            switchTab(idx);
                        }
                    });
                    card.setOnLongClickListener(new View.OnLongClickListener() {
                        @Override public boolean onLongClick(View v) {
                            final EditText et = new EditText(MainActivity.this);
                            et.setHint("分组名称（留空按网站分组）");
                            et.setText(tabGroupLabel(t));
                            new AlertDialog.Builder(MainActivity.this, dialogTheme())
                                    .setTitle("标签分组")
                                    .setView(et)
                                    .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface d, int w) {
                                            String g = et.getText().toString().trim();
                                            t.group = g.length() > 0 ? g : null;
                                            try {
                                                String host = Uri.parse(t.url == null ? "" : t.url).getHost();
                                                if (host != null) prefs.edit().putString("tab_group_" + host, g).apply();
                                            } catch (Exception ignored) { }
                                            rebuild[0].run();
                                        }
                                    })
                                    .setNegativeButton("取消", null).show();
                            return true;
                        }
                    });
                    GridLayout.LayoutParams gp = new GridLayout.LayoutParams();
                    gp.width = colW;
                    gp.setMargins(dp(4), dp(4), dp(4), dp(4));
                    grid.addView(card, gp);
                }
            }
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) { rebuild[0].run(); }
        });
        newTabBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); newTab(false); }
        });
        bookmarksBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dlg.dismiss(); openBookmarksPage(); }
        });
        rebuild[0].run();
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                    (int) (getResources().getDisplayMetrics().heightPixels * 0.85f));
        }
    }

    // ---------------- navigation ----------------

    private void configureWebViewSettings(WebView wv) {
        WebSettings s = wv.getSettings();
        // Cookies: many sites (login, CDN, captcha) need third-party
        // cookies; without this they loop or blank (1.1.6 audit).
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP)
            cm.setAcceptThirdPartyCookies(wv, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            s.setSafeBrowsingEnabled(true);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);   // file:// access off by default; uploads use content URIs
        s.setAllowContentAccess(true);
        s.setLoadsImagesAutomatically(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        // 2.1.3 Cloudflare/Turnstile friendliness (no bypass): drop the
        // "; wv" WebView marker that makes challenges loop, keep the real
        // Chrome version; persistent cookies + third-party cookies above
        // let a completed challenge stick (cf_clearance) across restarts.
        String ua = s.getUserAgentString();
        if (ua != null && ua.contains("; wv)"))
            s.setUserAgentString(ua.replace("; wv)", ")"));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
            s.setOffscreenPreRaster(true);
        applyWebDarkSettings(s);
    }

    private String homepageUrl() {
        String hp = prefs.getString("homepage", "");
        if (hp == null) return HOME_PAGE;
        hp = hp.trim();
        if (hp.length() == 0 || hp.contains(" ")) return HOME_PAGE;
        if (hp.startsWith("http://") || hp.startsWith("https://")) return hp;
        if (hp.matches("^[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+([/?#].*)?$")) return "https://" + hp;
        return HOME_PAGE;
    }


    /**
     * 2.1.7 single search: the start page no longer carries its own
     * search pill / greeting / engine row, so the address bar (top
     * or bottom per setting) stays visible on the start page too —
     * it is the one search entry everywhere, like Safari. Home icon
     * and tab-count/menu keep their places.
     */
    private void updateChromeForUrl(String url) {
        boolean home = HOME_PAGE.equals(url) || "about:blank".equals(url);
        if (addressContainer != null)
            addressContainer.setVisibility(View.VISIBLE);
        View homeBtn = findViewById(R.id.btn_home);
        if (homeBtn != null) homeBtn.setVisibility(View.VISIBLE);
        if (toolbarSpacer != null)
            toolbarSpacer.setVisibility(View.GONE);
        if (home) hideSuggestions();
        if (startPageView != null) {
            startPageView.setVisibility(home ? View.VISIBLE : View.GONE);
            if (home && startPage != null) startPage.refresh();
        }
    }

    private void showStartPage(Tab t) {
        t.url = HOME_PAGE;
        t.title = t.incognito ? "无痕" : "起始页";
        t.loading = false;
        // 2.0.1 regression fix: do NOT loadUrl("about:blank") here.
        // onPageStarted treated about:blank as a real page, hid the
        // native start page and left a white page with about:blank in
        // the omnibox on launch (screenshot 2026-12-12 20:42).
        // The start page view covers the WebView; just stop loading.
        try { t.webView.stopLoading(); } catch (Exception ignored) { }
        if (t == currentTab()) {
            hideError();
            updateChromeForUrl(HOME_PAGE);
            setAddressBarText("");
            progressBar.setVisibility(View.GONE);
            rebuildTabs();
            t.themeColor = 0;
            applyChromeTheme(t, true); // start page: default chrome
        }
    }

    private void goHome() {
        Tab t = currentTab();
        if (t == null) return;
        String hp = homepageUrl();
        if (HOME_PAGE.equals(hp)) showStartPage(t); else t.webView.loadUrl(hp);
    }

    private void goBack() {
        Tab t = currentTab();
        if (t != null && t.webView.canGoBack()) t.webView.goBack();
        else if (tabs.size() > 1) closeTab(currentTab);
        else finish();
    }

    private String currentEngine() {
        // 1.1.4: Baidu is the default (reliable in mainland China
        // without VPN/proxy; Bing/Google/DuckDuckGo all failed // mainland test). Bing uses cn.bing.com. Others selectable.
        return prefs.getString("search_engine", "baidu");
    }

    private String searchUrl(String q) {
        return searchUrlFor(currentEngine(), q);
    }

    private String searchUrlFor(String engine, String q) {
        String enc = urlEncode(q);
        if ("google".equals(engine)) return "https://www.google.com/search?q=" + enc;
        if ("duckduckgo".equals(engine)) return "https://duckduckgo.com/?q=" + enc;
        if ("bing_global".equals(engine)) return "https://www.bing.com/search?q=" + enc;
        // bing_cn, and legacy "bing" stored before 1.1.6, both mean 国内版.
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
        pendingSearchEngine = null;
        pendingSearchTab = null;
        pendingSearchCommitted = false;
        if (pendingSearchTimeout != null) {
            mainHandler.removeCallbacks(pendingSearchTimeout);
            pendingSearchTimeout = null;
        }
    }

    /** Retry the same query on Baidu and tell the user (1.1.4). */
    private void fallbackSearchToBing(Tab tab, String query) {
        if (tab == null || query == null || query.length() == 0) return;
        hideError();
        progressBar.setVisibility(View.VISIBLE);
        Toast.makeText(this, "这个搜索引擎在非自由网络下打不开，已自动用百度搜索", Toast.LENGTH_LONG).show();
        tab.webView.loadUrl(searchUrlFor("baidu", query));
    }

    /**
     * If a Google/DuckDuckGo search has not finished within 8 seconds
     * (blocked main-frame loads in China often hang with no
     * onReceivedError), automatically retry it on Bing.
     */
    private void scheduleSearchFallback(final Tab tab, final String query, String engine) {
        cancelPendingSearchFallback();
        if ("baidu".equals(engine)) return; // Baidu is the fallback; nothing to fall back to
        pendingSearchQuery = query;
        pendingSearchEngine = engine;
        pendingSearchTab = tab;
        pendingSearchCommitted = false;
        final int gen = ++pendingSearchGen;
        // Parallel race: also preconnect Baidu now so fallback is warm.
        prewarmHost("www.baidu.com");
        pendingSearchTimeout = new Runnable() {
            @Override public void run() {
                if (gen != pendingSearchGen) return;
                if (!pendingSearchCommitted) {
                    // No response at all in 3.5s: engine unreachable in
                    // this network, do not make the user wait 8s.
                    String q = pendingSearchQuery;
                    cancelPendingSearchFallback();
                    if (q != null && tab == currentTab()) fallbackSearchToBing(tab, q);
                    return;
                }
                // Engine responded but page still not rendering: give it
                // until 8s total, then fall back.
                pendingSearchTimeout = new Runnable() {
                    @Override public void run() {
                        if (gen != pendingSearchGen) return;
                        String q = pendingSearchQuery;
                        cancelPendingSearchFallback();
                        if (q != null && tab == currentTab()
                                && isUnreachableSearchUrl(tab.url)) {
                            fallbackSearchToBing(tab, q);
                        }
                    }
                };
                mainHandler.postDelayed(pendingSearchTimeout, 4500);
            }
        };
        mainHandler.postDelayed(pendingSearchTimeout, 3500);
    }

    private String urlEncode(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); }
        catch (UnsupportedEncodingException e) { return s.replace(" ", "%20"); }
    }

    /**
     * Omnibox routing (1.0.1): URL with or without scheme, domain, IP,
     * localhost -> navigate directly; anything else -> default search engine,
     * query URL-encoded. Accepts paths / query strings / fragments after
     * the host (1.0.0's regex rejected "example.com?x=1" etc.).
     */
    private void loadInput(String input) {
        Tab t = currentTab();
        if (t == null) return;
        String text = input == null ? "" : input.trim();
        if (text.length() == 0) return;
        hideKeyboard();
        hideSuggestions();
        if (startPageView != null) startPageView.setVisibility(View.GONE);
        String url;
        String lowerText = text.toLowerCase();
        if (lowerText.startsWith("http://") || lowerText.startsWith("https://")) {
            url = encodeUrlSpaces(idnEncodeUrl(text));
        } else if (!text.contains(" ")
                && text.matches("^(www\\.)?[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}(:[0-9]+)?([/?#].*)?$")) {
            url = "https://" + encodeUrlSpaces(text);
            httpsUpgradedUrls.add(url);
        } else if (!text.contains(" ")
                && (text.matches("^\\d{1,3}(\\.\\d{1,3}){3}(:[0-9]+)?([/?#].*)?$")
                    || text.matches("^localhost(:[0-9]+)?([/?#].*)?$"))) {
            url = "http://" + encodeUrlSpaces(text); // LAN/localhost rarely has valid HTTPS
        } else if (!text.contains(" ") && looksLikeIdnHost(text)) {
            // Chinese / internationalised domain, e.g. 中文域名.中国
            String ascii = idnEncodeUrl("https://" + text);
            if (ascii != null) {
                url = encodeUrlSpaces(ascii);
                httpsUpgradedUrls.add(url);
            } else {
                lastSearchQuery = text;
                url = searchUrl(text);
                scheduleSearchFallback(t, text, currentEngine());
                t.webView.loadUrl(url);
                return;
            }
        } else {
            lastSearchQuery = text;
            url = searchUrl(text);
            scheduleSearchFallback(t, text, currentEngine());
            t.webView.loadUrl(url);
            return;
        }
        // Direct URL navigation: no search fallback pending.
        cancelPendingSearchFallback();
        t.webView.loadUrl(url);
    }

    /** Host part contains non-ASCII and a dot: likely an IDN domain. */
    private boolean looksLikeIdnHost(String text) {
        String host = text;
        int cut = host.length();
        for (char c : new char[]{'/', '?', '#', ':'}) {
            int i = host.indexOf(c);
            if (i >= 0 && i < cut) cut = i;
        }
        host = host.substring(0, cut);
        if (!host.contains(".")) return false;
        for (int i = 0; i < host.length(); i++)
            if (host.charAt(i) > 127) return true;
        return false;
    }

    /** Convert the host of a URL to punycode; null if it cannot. */
    private String idnEncodeUrl(String url) {
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null) return url;
            boolean nonAscii = false;
            for (int i = 0; i < host.length(); i++)
                if (host.charAt(i) > 127) nonAscii = true;
            if (!nonAscii) return url;
            String ascii = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED);
            return url.replaceFirst(java.util.regex.Pattern.quote(host),
                    java.util.regex.Matcher.quoteReplacement(ascii));
        } catch (Exception e) {
            return null;
        }
    }

    private String encodeUrlSpaces(String url) {
        return url == null ? null : url.replace(" ", "%20");
    }

    /**
     * 2.0.2 link routing: http/https stays in the built-in browser
     * (current tab; window.open/target=_blank already made a new
     * tab). External only when the user explicitly chose it (menu /
     * long-press / settings 打开链接=外部浏览器, user-gesture clicks
     * only — redirects and login flows never get thrown out).
     * Exceptions: .apk -> download prompt, t.me -> Telegram when
     * installed, payment/OAuth https -> prompt (built-in recommended),
     * tel/mailto/sms/payment-app schemes -> that app, unknown
     * schemes -> friendly prompt. own-domain links stay in Life Explore by
     * default; the companion app is an explicit option only.
     */
    private boolean handleUrl(final Tab tab, Uri uri, boolean hasGesture,
                              boolean isRedirect) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        if (scheme == null) return false;
        scheme = scheme.toLowerCase();
        final String url = uri.toString();
        if ("about".equals(scheme) || "data".equals(scheme)
                || "blob".equals(scheme)) {
            return false;
        }
        if ("file".equals(scheme) || "content".equals(scheme)
                || "javascript".equals(scheme)) {
            Toast.makeText(this, "已拦截本地文件链接", Toast.LENGTH_SHORT).show();
            return true;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            boolean popup = tab != null && tab.popupPending;
            if (tab != null) tab.popupPending = false;
            boolean userLink = hasGesture || popup;
            if (!userLink || isRedirect) return false; // in-app navigation
            if (LinkRouter.isApk(url)) { promptApkDownload(tab, url); return true; }
            if (LinkRouter.isTelegramLink(url)
                    && LinkRouter.openInTelegram(this, url)) return true;
            if (LinkRouter.isPaymentOrOauth(url)) {
                LinkRouter.promptPaymentOrOauth(this, url, new Runnable() {
                    @Override public void run() {
                        if (tab != null) tab.webView.loadUrl(url);
                    }
                });
                return true;
            }
            if (LinkRouter.externalByDefault(this)) {
                LinkRouter.openExternalBrowser(this, url);
                if (popup) closePopupTab(tab);
                return true;
            }
            return false; // built-in browser, current/new tab as clicked
        }
        if ("intent".equals(scheme)) {
            try {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.setComponent(null);
                i.setSelector(null);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(i);
            } catch (Exception e) {
                String fallback = null;
                try {
                    fallback = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)
                            .getStringExtra("browser_fallback_url");
                } catch (Exception ignored) { }
                if (fallback != null && fallback.startsWith("http")) {
                    if (tab != null) tab.webView.loadUrl(fallback);
                } else {
                    Toast.makeText(this, "没有可以打开这个链接的应用",
                            Toast.LENGTH_SHORT).show();
                }
            }
            return true;
        }
        if (LinkRouter.isDirectScheme(scheme)) {
            LinkRouter.openOtherApp(this, url);
            return true;
        }
        LinkRouter.promptUnknownScheme(this, url);
        return true;
    }

    private void closePopupTab(Tab tab) {
        int idx = tabs.indexOf(tab);
        if (idx >= 0 && tabs.size() > 1) closeTab(idx);
        else if (tab != null) showStartPage(tab);
    }

    private void promptApkDownload(final Tab tab, final String url) {
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("下载安装包？")
                .setMessage("这个链接是 Android 安装包（.apk），将用系统下载保存到 Download 文件夹：\n" + url)
                .setPositiveButton("开始下载", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        startDownload(url, null, null, "application/vnd.android.package-archive");
                    }
                })
                .setNeutralButton("在内置浏览器打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (tab != null) tab.webView.loadUrl(url);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Shared DownloadManager path (download listener + .apk links). */
    private void startDownload(String url, String userAgent,
                               String contentDisposition, String mimeType) {
        try {
            String fileName = URLUtil.guessFileName(url, contentDisposition, mimeType);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            if (mimeType != null) req.setMimeType(mimeType);
            if (userAgent != null) req.addRequestHeader("User-Agent", userAgent);
            try {
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && cookie.length() > 0)
                    req.addRequestHeader("Cookie", cookie);
            } catch (Exception ignored) { }
            req.setTitle(fileName);
            req.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
            long id = dm.enqueue(req);
            recordDownload(fileName, id);
            Toast.makeText(this, "开始下载：" + fileName, Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "下载失败", Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Link surfaces outside the page (start-page shortcuts, most-
     * visited, suggestions, bookmarks, history): same policy as a
     * page link click. Search queries / typed addresses are not
     * links and always stay in-app via loadInput.
     */
    private void openLinkOrInput(String input) {
        if (input != null && LinkRouter.isHttp(input.trim())) {
            openLink(input.trim());
        } else {
            loadInput(input);
        }
    }

    private void openLink(final String url) {
        final Tab t = currentTab();
        if (t == null) return;
        if (LinkRouter.isApk(url)) { promptApkDownload(t, url); return; }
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

    /** Explicit menu 用外部浏览器打开 (never the companion app by stealth). */
    private void openExternal(String url) {
        if (url == null || !url.startsWith("http")) {
            Toast.makeText(this, "当前页没有可外部打开的链接", Toast.LENGTH_SHORT).show();
            return;
        }
        LinkRouter.openExternalBrowser(this, url);
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.hideSoftInputFromWindow(addressBar.getWindowToken(), 0);
        } catch (Exception ignored) { }
    }

    private void showKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(addressBar, InputMethodManager.SHOW_IMPLICIT);
        } catch (Exception ignored) { }
    }

    private void setAddressBarText(String text) {
        suppressSuggestions = true;
        addressBar.setText(text);
        suppressSuggestions = false;
        clearAddressBtn.setVisibility(text != null && text.length() > 0 ? View.VISIBLE : View.GONE);
    }

    private void updateLockIcon(String url) {
        if (url != null && url.startsWith("https://"))
            lockIcon.setImageResource(R.drawable.ic_lock);
        else if (url != null && url.startsWith("http://"))
            lockIcon.setImageResource(R.drawable.ic_globe);
        else
            lockIcon.setImageResource(R.drawable.ic_search);
    }

    // ---------------- error page ----------------

    private void showError(String msg, String url) {
        Tab cur = currentTab();
        if (cur != null) cur.errorText = msg;
        showingError = true;
        errorUrl = url;
        errorMsg.setText(msg);
        View disableProxy = findViewById(R.id.btn_error_disable_proxy);
        if (disableProxy != null)
            disableProxy.setVisibility(
                    ProxyManager.isEnabled(this) ? View.VISIBLE : View.GONE);
        View proxySettings = findViewById(R.id.btn_error_proxy_settings);
        if (proxySettings != null) proxySettings.setVisibility(View.VISIBLE);
        errorView.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.GONE);
    }

    private void hideError() {
        Tab cur = currentTab();
        if (cur != null) cur.errorText = null;
        showingError = false;
        errorUrl = null;
        errorView.setVisibility(View.GONE);
    }

    /** Current proxy state line for the error page (1.1.6). */
    private String proxyStateHint(String url) {
        if (ProxyManager.isEnabled(this)) {
            return "\n当前代理：已开启。如果很多网站都打不开，可能是节点连不上，"
                    + "可以点「关闭代理并重试」，或进代理设置换个节点再测试连接。";
        }
        return "\n当前代理：已关闭。国外网站在非自由网络下可能打不开，"
                + "可以开启代理后再试。";
    }

    /** Plain-Chinese likely reason per WebView error (1.1.6). */
    private String errorExplanation(int code, String desc, String url) {
        String reason;
        String d = desc == null ? "" : desc;
        if (code == WebViewClient.ERROR_HOST_LOOKUP || d.contains("ERR_NAME_NOT_RESOLVED")
                || d.contains("ERR_DNS")) {
            reason = "找不到这个网站的地址（域名解析失败）。可能是网址写错了，"
                    + "或这个域名已经不存在。";
        } else if (d.contains("ERR_CONNECTION_CLOSED") || d.contains("ERR_CONNECTION_RESET")
                || d.contains("ERR_EMPTY_RESPONSE")) {
            reason = "连接被对方断开了。可能是这个网站本身坏了、拒绝访问，"
                    + "或在非自由网络下被拦下。";
        } else if (code == WebViewClient.ERROR_TIMEOUT || d.contains("ERR_TIMED_OUT")) {
            reason = "等太久没响应（超时）。可能是网络慢、网站太慢，"
                    + "或在非自由网络下连不上。";
        } else if (code == WebViewClient.ERROR_CONNECT || d.contains("ERR_CONNECTION_REFUSED")) {
            reason = "连不上这个网站的服务器（连接被拒绝或不可达）。";
        } else if (code == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE
                || d.contains("ERR_SSL") || d.contains("ERR_CERT")) {
            reason = "和网站建立加密连接失败（证书或加密方式有问题），已停止打开。";
        } else if (code == WebViewClient.ERROR_REDIRECT_LOOP) {
            reason = "这个网站一直在来回跳转，停不下来，已停止打开。";
        } else if (code == WebViewClient.ERROR_TOO_MANY_REQUESTS) {
            reason = "请求太频繁，网站暂时不让访问，过一会儿再试。";
        } else if (code == WebViewClient.ERROR_BAD_URL
                || code == WebViewClient.ERROR_UNSUPPORTED_SCHEME) {
            reason = "这个链接的格式不对，或者需要其他应用才能打开。";
        } else {
            reason = "页面加载失败。";
        }
        StringBuilder sb = new StringBuilder(reason);
        if (url != null && url.contains("google.com"))
            sb.append("\n提示：Google 在非自由网络下可能打不开，可以换百度搜索。");
        sb.append(proxyStateHint(url));
        if (d.length() > 0) sb.append("\n").append(d);
        return sb.toString();
    }

    // ---------------- suggestions (own ListView) ----------------

    private void refreshSuggestions(String query) {
        suggestionTargets.clear();
        suggestionIcons.clear();
        suggestionFills.clear();
        List<String> labels = new ArrayList<String>();
        String q = query == null ? "" : query.trim();
        if (q.length() == 0) {
            hideSuggestions();
            return;
        }
        // Row 1: always offer to search for exactly what was typed.
        suggestionTargets.add(q);
        suggestionIcons.add(R.drawable.ic_search);
        suggestionFills.add(q);
        labels.add("搜索 “" + q + "”");
        String lower = q.toLowerCase();
        int added = 0;
        for (String[] h : loadHistoryCached()) {
            if (added >= 8) break;
            if (h[0].toLowerCase().contains(lower) || h[1].toLowerCase().contains(lower)) {
                suggestionTargets.add(h[1]);
                suggestionIcons.add(R.drawable.ic_history);
                suggestionFills.add(h[1]);
                labels.add(h[0]);
                added++;
            }
        }
        for (String[] b : loadBookmarksCached()) {
            if (added >= 8) break;
            if (b[1].toLowerCase().contains(lower) || b[2].toLowerCase().contains(lower)) {
                suggestionTargets.add(b[2]);
                suggestionIcons.add(R.drawable.ic_star);
                suggestionFills.add(b[2]);
                labels.add(b[1]);
                added++;
            }
        }
        for (String s : TOP_SITES) {
            if (added >= 8) break;
            if (s.toLowerCase().contains(lower)) {
                suggestionTargets.add(s);
                suggestionIcons.add(R.drawable.ic_globe);
                suggestionFills.add(s);
                labels.add(s);
                added++;
            }
        }
        suggestionsAdapter.clear();
        suggestionsAdapter.addAll(labels);
        suggestionsAdapter.notifyDataSetChanged();
        suggestionsList.setVisibility(View.VISIBLE);
    }

    private void hideSuggestions() {
        suggestionsList.setVisibility(View.GONE);
    }

    // ---------------- storage: history / bookmarks / downloads ----------------

    private List<String[]> loadHistoryCached() {
        if (cachedHistory == null) cachedHistory = loadHistory();
        return cachedHistory;
    }

    private List<String[]> loadBookmarksCached() {
        if (cachedBookmarks == null) cachedBookmarks = loadBookmarks();
        return cachedBookmarks;
    }

    private List<String[]> loadHistory() {
        List<String[]> out = new ArrayList<String[]>();
        String raw = prefs.getString("history", "");
        if (raw.length() == 0) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 2);
            if (p.length == 2) out.add(p);
        }
        return out;
    }

    private static String hostKey(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return url;
            host = host.toLowerCase();
            if (host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (Exception e) { return url; }
    }

    private static boolean isErrorTitle(String title) {
        if (title == null) return false;
        String t = title.trim();
        return t.equals("网页无法打开") || t.equals("页面无法打开")
                || t.equalsIgnoreCase("Coming soon") || t.startsWith("Coming soon");
    }

    private void recordHistory(String title, String url) {
        if (url == null || url.startsWith("file://")) return;
        if (isErrorTitle(title)) return; // error pages are not visits
        List<String[]> h = loadHistory();
        // Consecutive same-host + same-title reloads are one visit.
        if (!h.isEmpty() && hostKey(h.get(0)[1]).equals(hostKey(url))
                && h.get(0)[0].equals(title == null ? url : title)) return;
        List<String[]> kept = new ArrayList<String[]>();
        for (String[] e : h) if (!e[1].equals(url)) kept.add(e);
        kept.add(0, new String[]{title == null ? url : title, url});
        while (kept.size() > 100) kept.remove(kept.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String[] e : kept) sb.append(e[0].replace("\n", " ").replace("\t", " ")).append("\t").append(e[1]).append("\n");
        prefs.edit().putString("history", sb.toString()).apply();
        cachedHistory = null;
    }

    private List<String[]> loadBookmarks() {
        return BookmarkStore.load(this);
    }

    private void saveBookmarks(List<String[]> list) {
        BookmarkStore.save(this, list);
        cachedBookmarks = null;
    }

    private void recordDownload(String name, long id) {
        String raw = prefs.getString("downloads", "");
        prefs.edit().putString("downloads", name + "\t" + id + "\n" + raw).apply();
    }

    private String jsonEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ").replace("\t", " ");
    }

    private String bookmarksJson() {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String[] b : loadBookmarks()) {
            if (!first) sb.append(",");
            first = false;
            sb.append("{\"folder\":\"").append(jsonEscape(b[0]))
              .append("\",\"title\":\"").append(jsonEscape(b[1]))
              .append("\",\"url\":\"").append(jsonEscape(b[2])).append("\"}");
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * Most-visited for the start page, consolidated by site: one entry
     * per host (www. stripped), most recent page of that site kept,
     * ranked by visit count then recency, cap 8. Error pages excluded.
     * (same site shown 3x -- DuckDuckGo x3, own site x3.)
     */
    private String historyJson() {
        java.util.LinkedHashMap<String, String[]> byHost =
                new java.util.LinkedHashMap<String, String[]>();
        java.util.HashMap<String, Integer> counts = new java.util.HashMap<String, Integer>();
        java.util.HashMap<String, Integer> recency = new java.util.HashMap<String, Integer>();
        int idx = 0;
        for (String[] h : loadHistory()) {
            idx++;
            if (h[1] == null || h[1].startsWith("file://")) continue;
            if (isErrorTitle(h[0])) continue;
            String key = hostKey(h[1]);
            Integer c = counts.get(key);
            counts.put(key, c == null ? 1 : c + 1);
            if (!byHost.containsKey(key)) { // history is newest-first
                byHost.put(key, h);
                recency.put(key, idx);
            }
        }
        List<String> keys = new ArrayList<String>(byHost.keySet());
        java.util.Collections.sort(keys, new java.util.Comparator<String>() {
            @Override public int compare(String a, String b) {
                int ca = counts.get(a), cb = counts.get(b);
                if (ca != cb) return cb - ca;
                return recency.get(a) - recency.get(b);
            }
        });
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        int n = 0;
        for (String key : keys) {
            if (n++ >= 8) break;
            String[] h = byHost.get(key);
            if (!first) sb.append(",");
            first = false;
            sb.append("{\"title\":\"").append(jsonEscape(h[0]))
              .append("\",\"url\":\"").append(jsonEscape(h[1]))
              .append("\",\"host\":\"").append(jsonEscape(key)).append("\"}");
        }
        sb.append("]");
        return sb.toString();
    }

    /** Remove all history entries for one host (long-press on NTP). */
    private void removeHistoryHost(String host) {
        if (host == null) return;
        List<String[]> kept = new ArrayList<String[]>();
        for (String[] e : loadHistory())
            if (!hostKey(e[1]).equals(host)) kept.add(e);
        StringBuilder sb = new StringBuilder();
        for (String[] e : kept)
            sb.append(e[0].replace("\n", " ").replace("\t", " "))
              .append("\t").append(e[1]).append("\n");
        prefs.edit().putString("history", sb.toString()).apply();
    }

    // ---------------- menu (Chrome-style popup) ----------------

    private void showMenu() {
        // Custom menu dialog: self-drawn vector icons + labels, theme
        // tinted. (Standing rule: no emoji as UI icons.)
        final Tab t = currentTab();
        final int[] ids = {18, 19, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17};
        final int[] icons = {
            R.drawable.ic_refresh, R.drawable.ic_forward, R.drawable.ic_plus,
            R.drawable.ic_incognito, R.drawable.ic_star, R.drawable.ic_star,
            R.drawable.ic_history, R.drawable.ic_download, R.drawable.ic_search,
            R.drawable.ic_desktop, R.drawable.ic_text_size, R.drawable.ic_book,
            R.drawable.ic_globe, R.drawable.ic_link, R.drawable.ic_share,
            R.drawable.ic_external, R.drawable.ic_moon, R.drawable.ic_settings,
            R.drawable.ic_shield};
        final String[] labels = {
            "刷新", "前进", "新标签页", "新建无痕标签页",
            (t != null && BookmarkStore.isBookmarked(this, t.url)
                    ? "已收藏（点击取消收藏）" : "添加当前页为书签"),
            "常驻书签页", "历史记录", "下载管理", "页内查找",
            "电脑版网站 " + (t != null && t.desktop ? "（已开）" : "（已关）"),
            "网页字号",
            "阅读模式 " + (t != null && t.reader ? "（已开）" : "（已关）"),
            "翻译本页（非自由网络下可能不可用）", "复制链接", "分享当前页", "用外部浏览器打开",
            "主题（" + darkModeLabel() + "）",
            "设置", "代理设置（" + ProxyManager.statusText(this) + "）"};
        final int fg = darkMode ? 0xFFF2F4F7 : 0xFF171A21;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(darkMode ? 0xFF171A21 : 0xFFFFFFFF);
        root.setPadding(0, dp(8), 0, dp(8));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        final AlertDialog dlg = new AlertDialog.Builder(this, dialogTheme()).setView(scroll).create();
        for (int i = 0; i < ids.length; i++) {
            final int id = ids[i];
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(22), dp(13), dp(22), dp(13));
            row.setMinimumHeight(dp(48));
            ImageView iv = new ImageView(this);
            iv.setImageResource(icons[i]);
            iv.setColorFilter(fg);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(22), dp(22));
            ivLp.rightMargin = dp(18);
            row.addView(iv, ivLp);
            TextView tv = new TextView(this);
            tv.setText(labels[i]);
            tv.setTextSize(15);
            tv.setTextColor(fg);
            row.addView(tv);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    onMenuAction(id, t);
                }
            });
            root.addView(row);
        }
        if (EngineFlavor.HAS_GECKO) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(22), dp(13), dp(22), dp(13));
            row.setMinimumHeight(dp(48));
            ImageView iv = new ImageView(this);
            iv.setImageResource(R.drawable.ic_globe);
            iv.setColorFilter(fg);
            LinearLayout.LayoutParams ivLp = new LinearLayout.LayoutParams(dp(22), dp(22));
            ivLp.rightMargin = dp(18);
            row.addView(iv, ivLp);
            TextView tv = new TextView(this);
            tv.setText("用 Gecko 内核打开本页");
            tv.setTextSize(15);
            tv.setTextColor(fg);
            row.addView(tv);
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    dlg.dismiss();
                    prefs.edit().putString("kernel_engine", "gecko").apply();
                    Intent gi = new Intent(); gi.setClassName(MainActivity.this, "me.lifebrowser.app.GeckoActivity");
                    Tab ct = currentTab();
                    if (ct != null && ct.url != null && ct.url.startsWith("http"))
                        gi.setData(Uri.parse(ct.url));
                    startActivity(gi);
                    finish();
                }
            });
            root.addView(row);
        }
        // Explicit app options for the current page (2.0.2): the companion app /
        // Telegram are choices, never the silent default.
        if (t != null && LinkRouter.isOwnSite(t.url))
            addMenuRow(root, fg, R.drawable.ic_external, "用 " + AppConfig.COMPANION_NAME + " 打开本页",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            LinkRouter.openInCompanion(MainActivity.this, t.url);
                        }
                    });
        if (t != null && LinkRouter.isTelegramLink(t.url)
                && LinkRouter.telegramPackage(this) != null)
            addMenuRow(root, fg, R.drawable.ic_external, "用 Telegram 打开本页",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            dlg.dismiss();
                            LinkRouter.openInTelegram(MainActivity.this, t.url);
                        }
                    });
        dlg.show();
    }

    private void addMenuRow(LinearLayout root, int fg, int icon, String label,
                            View.OnClickListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(22), dp(13), dp(22), dp(13));
            row.setMinimumHeight(dp(48));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(fg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
        lp.rightMargin = dp(18);
        row.addView(iv, lp);
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(15);
        tv.setTextColor(fg);
        row.addView(tv);
        row.setOnClickListener(listener);
        root.addView(row);
    }

    private void onMenuAction(int id, Tab t) {
        switch (id) {
            case 18: { Tab rt = currentTab(); if (rt != null) rt.webView.reload(); return; }
            case 19: { Tab ft = currentTab(); if (ft != null && ft.webView.canGoForward()) ft.webView.goForward(); return; }
            case 1: newTab(false); return;
            case 2: newTab(true); return;
            case 3: toggleBookmarkCurrent(); return;
            case 4: openBookmarksPage(); return;
            case 5: showHistoryDialog(); return;
            case 6: showDownloadsDialog(); return;
            case 7: findInPageDialog(); return;
            case 8: toggleDesktopSite(); return;
            case 9: textZoomDialog(); return;
            case 10: toggleReaderMode(); return;
            case 11: translatePage(); return;
            case 12: copyLink(); return;
            case 13: sharePage(); return;
            case 14: if (t != null) openExternal(t.url); return;
            case 15: toggleDarkMode(); return;
            case 16: openSettings(); return;
            case 17: startActivity(new Intent(MainActivity.this, ProxySettingsActivity.class)); return;
            default: return;
        }
    }

    private void openSettings() {
        startActivity(new Intent(this, SettingsActivity.class));
    }

    private void toggleDesktopSite() {
        Tab t = currentTab();
        if (t == null) return;
        t.desktop = !t.desktop;
        t.webView.getSettings().setUserAgentString(t.desktop ? DESKTOP_UA : t.defaultUa);
        t.webView.getSettings().setUseWideViewPort(true);
        t.webView.getSettings().setLoadWithOverviewMode(true);
        t.webView.reload();
        Toast.makeText(this, t.desktop ? "已切换到电脑版网站" : "已切换回手机版网站",
                Toast.LENGTH_SHORT).show();
    }

    private void toggleReaderMode() {
        Tab t = currentTab();
        if (t == null) return;
        t.reader = !t.reader;
        if (t.reader) {
            String js = "javascript:(function(){var s=document.createElement('style');"
                    + "s.innerHTML='header,nav,aside,footer,.ad,.ads,.sidebar{display:none!important}"
                    + "body{font-size:19px!important;line-height:1.9!important;max-width:760px;"
                    + "margin:0 auto!important;padding:16px!important;background:#fff!important}"
                    + "img{max-width:100%!important;height:auto!important}';"
                    + "document.head.appendChild(s);})()";
            t.webView.loadUrl(js);
            Toast.makeText(this, "阅读模式已开（简化排版）", Toast.LENGTH_SHORT).show();
        } else {
            t.webView.reload();
        }
    }

    private void translatePage() {
        Tab t = currentTab();
        if (t == null || t.url == null || !t.url.startsWith("http")) {
            Toast.makeText(this, "当前页无法翻译", Toast.LENGTH_SHORT).show();
            return;
        }
        String url = "https://translate.google.com/translate?sl=auto&tl=zh-CN&u="
                + urlEncode(t.url);
        t.webView.loadUrl(url);
    }

    private void copyLink() {
        Tab t = currentTab();
        if (t == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("link", t.url));
        Toast.makeText(this, "链接已复制", Toast.LENGTH_SHORT).show();
    }

    private void sharePage() {
        Tab t = currentTab();
        if (t == null) return;
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, t.url);
        i.putExtra(Intent.EXTRA_SUBJECT, t.title);
        startActivity(Intent.createChooser(i, "分享"));
    }

    private boolean systemDark() {
        return (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    private boolean effectiveDarkMode() {
        String pref = prefs.getString("dark_mode_pref", "system");
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        return systemDark();
    }

    private String darkModeLabel() {
        String pref = prefs.getString("dark_mode_pref", "system");
        if ("on".equals(pref)) return "深色";
        if ("off".equals(pref)) return "浅色";
        return "跟随系统";
    }

    @Override
    public void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // System theme flipped while running: follow it live.
        boolean now = effectiveDarkMode();
        if (now != darkMode) {
            darkMode = now;
            applyDarkMode();
            for (Tab t : tabs) {
                applyWebDarkSettings(t.webView.getSettings());
                if (HOME_PAGE.equals(t.url)) t.webView.reload();
            }
        }
    }

    private void toggleDarkMode() {
        // Cycle 跟随系统 -> 深色 -> 浅色 -> 跟随系统
        String pref = prefs.getString("dark_mode_pref", "system");
        String next = "system".equals(pref) ? "on" : "on".equals(pref) ? "off" : "system";
        prefs.edit().putString("dark_mode_pref", next).apply();
        darkMode = effectiveDarkMode();
        applyDarkMode();
        for (Tab t : tabs) {
            applyWebDarkSettings(t.webView.getSettings());
            t.webView.reload();
        }
        Toast.makeText(this, "主题：" + darkModeLabel(), Toast.LENGTH_SHORT).show();
    }

    private GradientDrawable pill(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke((int) (getResources().getDisplayMetrics().density + 0.5f), stroke);
        d.setCornerRadius(24 * getResources().getDisplayMetrics().density);
        return d;
    }

    private void tintBtn(int id, int textColor) {
        View v = findViewById(id);
        if (v instanceof ImageView) ((ImageView) v).setColorFilter(textColor);
        else if (v instanceof TextView) ((TextView) v).setTextColor(textColor);
    }

    /** 1.1.1 neutral chrome: light grey/white bars + dark text in light
     *  mode, dark neutral bars + light text in dark mode. Every native
     *  control recoloured explicitly — no saturated blue, no
     *  white-on-white / black-on-black in either mode. */
    /** 1.1.2 Chrome-style unified chrome: dark #202124 surfaces with
     *  #303134 omnibox pill, light white with #F0F4F9 pill; status and
     *  navigation bars match. Every control recoloured explicitly. */
    private int dialogTheme() {
        // 2.1.7: one dialog theme for the whole app (SiteTheme).
        return SiteTheme.dialogTheme(this);
    }

    private void applyDarkMode() {
        int barBg = darkMode ? 0xFF171A21 : 0xFFFFFFFF;
        int fg = darkMode ? 0xFFF2F4F7 : 0xFF171A21;
        int sub = darkMode ? 0xFF9AA3B2 : 0xFF68707D;
        toolbar.setBackgroundColor(barBg);
        suggestionsList.setBackgroundColor(barBg);
        suggestionsList.setDivider(new android.graphics.drawable.ColorDrawable(
                darkMode ? 0xFF2A2F3A : 0xFFF2F4F7));
        suggestionsList.setDividerHeight(1);
        if (suggestionsAdapter != null) suggestionsAdapter.notifyDataSetChanged();
        tabCountView.setTextColor(fg);
        GradientDrawable square = new GradientDrawable();
        square.setColor(0x00000000);
        square.setStroke(dp(2), fg);
        square.setCornerRadius(dp(9));
        tabCountView.setBackground(new android.graphics.drawable.InsetDrawable(
                    square, dp(9), dp(9), dp(9), dp(9)));
        addressContainer.setBackground(darkMode
                ? pill(0xFF22262F, 0xFF22262F) : pill(0xFFEEF1F5, 0xFFEEF1F5));
        addressBar.setTextColor(fg);
        addressBar.setHintTextColor(sub);
        lockIcon.setColorFilter(sub);
        clearAddressBtn.setColorFilter(sub);
        tintBtn(R.id.btn_home, fg);
        tintBtn(R.id.btn_menu, fg);
        View bottomBar = findViewById(R.id.bottom_bar);
        if (bottomBar != null) bottomBar.setBackgroundColor(darkMode ? 0xFF171A21 : 0xFFFFFFFF);
        tintBtn(R.id.btn_back, fg); tintBtn(R.id.btn_forward, fg);
        tintBtn(R.id.btn_bottom_home, fg); tintBtn(R.id.btn_bottom_tabs, fg);
        tintBtn(R.id.btn_new_tab, fg);
        // Error page follows the mode too.
        errorView.setBackgroundColor(barBg);
        TextView errTitle = findViewById(R.id.error_title);
        if (errTitle != null) errTitle.setTextColor(fg);
        errorMsg.setTextColor(sub);
        Button retry = findViewById(R.id.btn_error_retry);
        retry.setBackground(pill(darkMode ? 0xFFF2F4F7 : 0xFF171A21,
                darkMode ? 0xFFF2F4F7 : 0xFF171A21));
        retry.setTextColor(darkMode ? 0xFF171A21 : 0xFFFFFFFF);
        Button bing = findViewById(R.id.btn_error_bing);
        bing.setBackground(pill(darkMode ? 0xFF22262F : 0xFFEEF1F5,
                darkMode ? 0xFF22262F : 0xFFEEF1F5));
        bing.setTextColor(fg);
        Button home = findViewById(R.id.btn_error_home);
        home.setBackground(pill(darkMode ? 0xFF22262F : 0xFFEEF1F5,
                darkMode ? 0xFF22262F : 0xFFEEF1F5));
        home.setTextColor(fg);
        Button disableProxy = findViewById(R.id.btn_error_disable_proxy);
        if (disableProxy != null) {
            disableProxy.setBackground(pill(darkMode ? 0xFF22262F : 0xFFEEF1F5,
                    darkMode ? 0xFF22262F : 0xFFEEF1F5));
            disableProxy.setTextColor(fg);
        }
        Button proxySettings = findViewById(R.id.btn_error_proxy_settings);
        if (proxySettings != null) {
            proxySettings.setBackground(pill(darkMode ? 0xFF22262F : 0xFFEEF1F5,
                    darkMode ? 0xFF22262F : 0xFFEEF1F5));
            proxySettings.setTextColor(fg);
        }
        // Status / navigation bars match the chrome.
        getWindow().setStatusBarColor(barBg);
        getWindow().setNavigationBarColor(barBg);
        int flags = getWindow().getDecorView().getSystemUiVisibility();
        if (darkMode) {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        rebuildTabs();
        Tab ct = currentTab();
        if (ct != null) applyChromeTheme(ct, false);
    }

    // ---------- 2.1.1 site theme-color ----------

    /** Tell sites the preferred scheme (prefers-color-scheme) and
     *  control algorithmic darkening per the web-dark setting.
     *  Prefer the site's own dark theme (GitHub/Google/Bing) over
     *  inversion; invert forces user-agent darkening. */
    private void applyWebDarkSettings(WebSettings s) {
        boolean webDark = SiteTheme.effectiveWebDark(this, darkMode);
        boolean invert = SiteTheme.invertWeb(this);
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.FORCE_DARK)) {
                androidx.webkit.WebSettingsCompat.setForceDark(s, webDark
                        ? androidx.webkit.WebSettingsCompat.FORCE_DARK_ON
                        : androidx.webkit.WebSettingsCompat.FORCE_DARK_OFF);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                s.setForceDark(webDark ? WebSettings.FORCE_DARK_ON
                        : WebSettings.FORCE_DARK_OFF);
            }
            if (androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.FORCE_DARK_STRATEGY)) {
                androidx.webkit.WebSettingsCompat.setForceDarkStrategy(s, invert
                        ? androidx.webkit.WebSettingsCompat
                                .DARK_STRATEGY_USER_AGENT_DARKENING_ONLY
                        : androidx.webkit.WebSettingsCompat
                                .DARK_STRATEGY_PREFER_WEB_THEME_OVER_USER_AGENT_DARKENING);
            }
            if (androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING)) {
                androidx.webkit.WebSettingsCompat
                        .setAlgorithmicDarkeningAllowed(s, webDark);
            }
        } catch (Exception ignored) { }
    }

    private void extractThemeColor(final Tab tab) {
        if (tab == null || tab.url == null || !tab.url.startsWith("http")) return;
        final String forUrl = tab.url;
        try {
            tab.webView.evaluateJavascript(SiteTheme.JS_EXTRACT,
                    new ValueCallback<String>() {
                @Override public void onReceiveValue(String raw) {
                    if (!forUrl.equals(tab.url)) return; // navigated away
                    int c = SiteTheme.parseExtract(raw);
                    if (c != tab.themeColor) {
                        tab.themeColor = c;
                        if (tab == currentTab()) applyChromeTheme(tab, true);
                    }
                }
            });
        } catch (Exception ignored) { }
    }

    private int defaultChromeColor() {
        return darkMode ? 0xFF171A21 : 0xFFFFFFFF;
    }

    /** Tint top bar / address pill / status+nav bars / bottom bar to
     *  the site theme colour (default on start page), contrast-
     *  readable foreground, smoothly animated. */
    private void applyChromeTheme(Tab tab, boolean animate) {
        if (toolbar == null) return;
        boolean home = tab == null || HOME_PAGE.equals(tab.url)
                || "about:blank".equals(tab.url);
        final int target = (!home && tab.themeColor != 0)
                ? tab.themeColor : defaultChromeColor();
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
        toolbar.setBackgroundColor(barBg);
        View bottomBar = findViewById(R.id.bottom_bar);
        if (bottomBar != null) bottomBar.setBackgroundColor(barBg);
        if (addressContainer != null)
            addressContainer.setBackground(pill(pillBg, pillBg));
        if (addressBar != null) {
            addressBar.setTextColor(fg);
            addressBar.setHintTextColor(sub);
        }
        if (lockIcon != null) lockIcon.setColorFilter(sub);
        if (clearAddressBtn != null) clearAddressBtn.setColorFilter(sub);
        tintBtn(R.id.btn_home, fg);
        tintBtn(R.id.btn_menu, fg);
        tintBtn(R.id.btn_back, fg); tintBtn(R.id.btn_forward, fg);
        tintBtn(R.id.btn_bottom_home, fg); tintBtn(R.id.btn_bottom_tabs, fg);
        tintBtn(R.id.btn_new_tab, fg);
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
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        getWindow().getDecorView().setSystemUiVisibility(flags);
        updateBookmarkStar();
    }

    private void textZoomDialog() {
        final Tab t = currentTab();
        if (t == null) return;
        final String[] labels = {"小 75%", "标准 100%", "大 125%", "更大 150%", "特大 175%"};
        final int[] zooms = {75, 100, 125, 150, 175};
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("网页字号")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        t.webView.getSettings().setTextZoom(zooms[which]);
                    }
                })
                .show();
    }

    private void findInPageDialog() {
        final Tab t = currentTab();
        if (t == null) return;
        final EditText input = new EditText(this);
        input.setHint("输入要查找的文字");
        input.setTextColor(0xFF171A21);
        input.setHintTextColor(0xFF9AA3B2);
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("页内查找")
                .setView(input)
                .setPositiveButton("查找", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String q = input.getText().toString();
                        if (q.length() > 0) t.webView.findAllAsync(q);
                    }
                })
                .setNeutralButton("下一个", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        t.webView.findNext(true);
                    }
                })
                .setNegativeButton("关闭", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        t.webView.clearMatches();
                    }
                })
                .show();
    }

    // ---------------- bookmarks ----------------

    private void addBookmarkDialog() {
        final Tab t = currentTab();
        if (t == null || t.url == null || !t.url.startsWith("http")) {
            Toast.makeText(this, "当前页不能收藏", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(48, 24, 48, 0);
        final EditText etTitle = new EditText(this);
        etTitle.setHint("标题");
        etTitle.setTextColor(0xFF171A21);
        etTitle.setHintTextColor(0xFF9AA3B2);
        etTitle.setText(t.title == null ? t.url : t.title);
        final EditText etFolder = new EditText(this);
        etFolder.setHint("文件夹（留空 = 默认收藏夹）");
        etFolder.setTextColor(0xFF171A21);
        etFolder.setHintTextColor(0xFF9AA3B2);
        layout.addView(etTitle);
        layout.addView(etFolder);
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("添加书签")
                .setView(layout)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String folder = etFolder.getText().toString().trim();
                        if (folder.length() == 0) folder = "默认收藏夹";
                        if (!BookmarkStore.add(MainActivity.this, folder,
                                etTitle.getText().toString(), t.url)) {
                            Toast.makeText(MainActivity.this, "已经收藏过了", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        updateBookmarkStar();
                        if (startPage != null) startPage.refresh();
                        Toast.makeText(MainActivity.this, "已收藏到「" + folder + "」", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void showBookmarksDialog() {
        openBookmarksPage();
    }

    private void openBookmarksPage() {
        Intent i = new Intent(this, BookmarksActivity.class);
        i.putExtra(BookmarksActivity.EXTRA_FROM_ENGINE, true);
        startActivityForResult(i, BOOKMARKS_REQUEST);
    }

    private void toggleBookmarkCurrent() {
        Tab t = currentTab();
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
            addBookmarkDialog();
        }
    }

    private void updateBookmarkStar() {
        if (bookmarkStarBtn == null) return;
        Tab t = currentTab();
        boolean marked = t != null && BookmarkStore.isBookmarked(this, t.url);
        bookmarkStarBtn.setColorFilter(marked ? SiteTheme.readableFg(displayedChromeColor)
                : SiteTheme.blend(displayedChromeColor,
                        SiteTheme.readableFg(displayedChromeColor), 0.62f));
        bookmarkStarBtn.setContentDescription(marked ? "已收藏，点击取消" : "收藏当前页");
    }

    // ---- session restore (2.0.1): tabs survive kill/update/engine switch ----
    private void saveSession(boolean commit) {
        if (tabs.isEmpty()) return;
        List<String[]> out = new ArrayList<String[]>();
        int cur = 0;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            if (t.incognito) continue;
            if (i == currentTab) cur = out.size();
            out.add(new String[]{t.url == null ? HOME_PAGE : t.url,
                    t.title == null ? "" : t.title});
        }
        if (!out.isEmpty()) SessionStore.save(this, out, cur, commit);
    }

    private boolean restoreSessionTabs() {
        List<String[]> saved = SessionStore.load(this);
        if (saved.isEmpty()) return false;
        for (String[] e : saved) {
            Tab tab = newTabInternal(false);
            if (e[0].length() == 0) {
                tab.url = HOME_PAGE;
                tab.title = "起始页";
            } else {
                tab.url = e[0];
                tab.title = e[1].length() == 0 ? e[0] : e[1];
            }
        }
        int cur = SessionStore.current(this);
        if (cur < 0 || cur >= tabs.size()) cur = 0;
        // 2.1.3 cold start: only the visible tab loads now; restored
        // background tabs load lazily on first switch (was: every tab
        // fetched at startup, competing for CPU/network).
        for (int i = 0; i < tabs.size(); i++) {
            Tab tab = tabs.get(i);
            if (!HOME_PAGE.equals(tab.url) && i != cur) tab.pendingLoad = true;
        }
        switchTab(cur);
        Tab ct = currentTab();
        if (ct != null) {
            if (HOME_PAGE.equals(ct.url)) showStartPage(ct);
            else ct.webView.loadUrl(ct.url);
        }
        return true;
    }

    // ---------------- history / downloads ----------------

    private void showHistoryDialog() {
        final List<String[]> all = loadHistory();
        if (all.isEmpty()) {
            Toast.makeText(this, "还没有历史记录", Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        final EditText etSearch = new EditText(this);
        etSearch.setHint("搜索历史记录…");
        etSearch.setTextColor(0xFF171A21);
        etSearch.setHintTextColor(0xFF9AA3B2);
        final ListView lv = new ListView(this);
        layout.addView(etSearch);
        layout.addView(lv);
        final List<String[]> shown = new ArrayList<String[]>(all);
        final ArrayAdapter<String> adapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_list_item_1, labelsOf(shown));
        lv.setAdapter(adapter);
        etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString().toLowerCase();
                shown.clear();
                for (String[] e : all) {
                    if (e[0].toLowerCase().contains(q) || e[1].toLowerCase().contains(q)) shown.add(e);
                }
                adapter.clear();
                adapter.addAll(labelsOf(shown));
                adapter.notifyDataSetChanged();
            }
        });
        final AlertDialog dlg = new AlertDialog.Builder(this, dialogTheme())
                .setTitle("历史记录")
                .setView(layout)
                .setPositiveButton("清空历史", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        prefs.edit().putString("history", "").apply();
                        Toast.makeText(MainActivity.this, "历史记录已清空", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("关闭", null)
                .create();
        lv.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> p, View v, int pos, long id) {
                dlg.dismiss();
                Tab t = currentTab();
                if (pos >= 0 && pos < shown.size()) openLink(shown.get(pos)[1]);
            }
        });
        lv.setOnItemLongClickListener(new android.widget.AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(android.widget.AdapterView<?> p,
                    View v, int pos, long id) {
                if (pos < 0 || pos >= shown.size()) return false;
                final String url = shown.get(pos)[1];
                final java.util.List<String> items = new java.util.ArrayList<String>();
                items.add("在内置浏览器打开");
                items.add("用外部浏览器打开");
                if (LinkRouter.isOwnSite(url)) items.add("用 " + AppConfig.COMPANION_NAME + " 打开");
                new AlertDialog.Builder(MainActivity.this, dialogTheme())
                        .setTitle(url)
                        .setItems(items.toArray(new String[0]),
                                new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                String act = items.get(which);
                                dlg.dismiss();
                                if (act.equals("用外部浏览器打开"))
                                    LinkRouter.openExternalBrowser(MainActivity.this, url);
                                else if (act.equals("用 " + AppConfig.COMPANION_NAME + " 打开"))
                                    LinkRouter.openInCompanion(MainActivity.this, url);
                                else loadInput(url);
                            }
                        }).show();
                return true;
            }
        });
        dlg.show();
    }

    private List<String> labelsOf(List<String[]> list) {
        List<String> out = new ArrayList<String>();
        for (String[] e : list) out.add(e[0] + "\n" + e[1]);
        return out;
    }

    private void showDownloadsDialog() {
        String raw = prefs.getString("downloads", "");
        if (raw.length() == 0) {
            Toast.makeText(this, "还没有下载", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> names = new ArrayList<String>();
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 2);
            if (p.length == 2) names.add(p[0]);
        }
        new AlertDialog.Builder(this, dialogTheme())
                .setTitle("下载（保存在 Download 文件夹）")
                .setItems(names.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        try { startActivity(new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)); }
                        catch (Exception ignored) { }
                    }
                })
                .setPositiveButton("打开下载文件夹", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        Intent i = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
                        try { startActivity(i); } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    // ---------------- home-page JS bridge ----------------

    private class HomeBridge {
        private final Tab tab;
        HomeBridge(Tab tab) { this.tab = tab; }
        /** 1.0.3 SECURITY: the bridge is injected into every WebView, so
         *  every method must refuse unless this tab is currently showing
         *  the built-in start page. In 1.0.2 any website could call
         *  Life.getHistoryJson() / getBookmarksJson() and read the user's
         *  history and bookmarks. tab.url is set in onPageStarted before
         *  page JS runs, so a navigated-to site fails this check. */
        private boolean isHome() {
            return tab != null && HOME_PAGE.equals(tab.url);
        }
        @JavascriptInterface
        public void search(final String q) {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { loadInput(q); }
            });
        }
        @JavascriptInterface
        public void goUrl(final String u) {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { openLinkOrInput(u); }
            });
        }
        @JavascriptInterface
        public void openBookmarks() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { showBookmarksDialog(); }
            });
        }
        @JavascriptInterface
        public void openHistory() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { showHistoryDialog(); }
            });
        }
        @JavascriptInterface
        public void newTab() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() { MainActivity.this.newTab(false); }
            });
        }
        @JavascriptInterface
        public void openSettings() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                // 1.0.3: was openSettings() — that resolved to this bridge
                // method itself, recursing forever; Settings never opened
                // from the start page. Qualify with MainActivity.this.
                @Override public void run() { MainActivity.this.openSettings(); }
            });
        }
        @JavascriptInterface
        public void setEngine(final String e) {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    String v = "baidu";
                    if ("google".equals(e)) v = "google";
                    else if ("duckduckgo".equals(e)) v = "duckduckgo";
                    else if ("bing_cn".equals(e) || "bing".equals(e)) v = "bing_cn";
                    else if ("bing_global".equals(e)) v = "bing_global";
                    prefs.edit().putString("search_engine", v).apply();
                    Toast.makeText(MainActivity.this, "默认搜索引擎已切换", Toast.LENGTH_SHORT).show();
                }
            });
        }
        @JavascriptInterface
        public String getEngine() {
            if (!isHome()) return "baidu";
            return prefs.getString("search_engine", "baidu");
        }
        @JavascriptInterface
        public boolean isDark() {
            return isHome() && darkMode;
        }
        @JavascriptInterface
        public String getBookmarksJson() {
            if (!isHome()) return "[]";
            return bookmarksJson();
        }
        @JavascriptInterface
        public String getHistoryJson() {
            if (!isHome()) return "[]";
            return historyJson();
        }
        @JavascriptInterface
        public void removeVisited(final String host) {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    removeHistoryHost(host);
                    Toast.makeText(MainActivity.this, "已从最常访问移除",
                            Toast.LENGTH_SHORT).show();
                    Tab t = currentTab();
                    if (t != null) t.webView.reload();
                }
            });
        }
        @JavascriptInterface
        public void retry() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    Tab t = currentTab();
                    if (t != null) { hideError(); t.webView.reload(); }
                }
            });
        }
        @JavascriptInterface
        public void switchToBingAndRetry() {
            if (!isHome()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    prefs.edit().putString("search_engine", "baidu").apply();
                    hideError();
                    Tab t = currentTab();
                    if (t == null) return;
                    if (lastSearchQuery != null && lastSearchQuery.length() > 0) {
                        t.webView.loadUrl(searchUrl(lastSearchQuery));
                    } else {
                        t.webView.reload();
                    }
                }
            });
        }
    }

    // ---------------- lifecycle ----------------

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == BOOKMARKS_REQUEST) {
            if (startPage != null) startPage.refresh();
            updateBookmarkStar();
            if (resultCode == Activity.RESULT_OK && data != null) {
                String url = data.getStringExtra(BookmarksActivity.EXTRA_OPEN_URL);
                boolean forceInApp = data.getBooleanExtra(
                        BookmarksActivity.EXTRA_FORCE_IN_APP, false);
                if (url != null && url.startsWith("http")) {
                    if (forceInApp) loadInput(url); else openLink(url);
                }
            }
            return;
        }
        if (requestCode != FILE_CHOOSER_REQUEST || filePathCallback == null) return;
        Uri[] results = null;
        if (resultCode == Activity.RESULT_OK) {
            if (data != null && data.getData() != null) {
                results = new Uri[]{data.getData()};
            } else if (cameraPhotoUri != null) {
                results = new Uri[]{cameraPhotoUri};
            }
        }
        filePathCallback.onReceiveValue(results);
        filePathCallback = null;
        cameraPhotoUri = null;
    }

    /** S8a: keep only audio/video capture resources, de-duplicated. */
    private static String[] filterCaptureResources(String[] resources) {
        List<String> out = new ArrayList<String>();
        if (resources != null) {
            for (String r : resources) {
                if ((android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                        || android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r))
                        && !out.contains(r)) {
                    out.add(r);
                }
            }
        }
        return out.toArray(new String[0]);
    }

    /** System permissions still missing for the given capture resources. */
    private List<String> missingCapturePermissions(String[] captureResources) {
        List<String> needed = new ArrayList<String>();
        for (String r : captureResources) {
            if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                    && checkSelfPermission(Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED
                    && !needed.contains(Manifest.permission.CAMERA)) {
                needed.add(Manifest.permission.CAMERA);
            }
            if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                    != PackageManager.PERMISSION_GRANTED
                    && !needed.contains(Manifest.permission.RECORD_AUDIO)) {
                needed.add(Manifest.permission.RECORD_AUDIO);
            }
        }
        return needed;
    }

    /** Subset of capture resources whose system permission is granted. */
    private String[] grantedCaptureSubset(String[] captureResources) {
        List<String> out = new ArrayList<String>();
        if (captureResources != null) {
            for (String r : captureResources) {
                if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)
                        && checkSelfPermission(Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED) {
                    out.add(r);
                }
                if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)
                        && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    out.add(r);
                }
            }
        }
        return out.toArray(new String[0]);
    }

    /**
     * S8a per-site confirmation, shown BEFORE any system permission
     * prompt (same order as the Gecko engine): the user approves this
     * origin first, then Android asks for the app permission if it is
     * still missing, and only the filtered capture resources whose
     * system permission ended up granted are handed to the site.
     * Deny and dialog-cancel both deny the request.
     */
    private void showSitePermissionDialog(
            final android.webkit.PermissionRequest req, final String[] toGrant) {
        String origin = req.getOrigin() != null ? req.getOrigin().toString() : "";
        if (origin.isEmpty()) origin = "未知来源";
        permissionDialogRequest = req;
        permissionDialog = new AlertDialog.Builder(MainActivity.this, dialogTheme())
                .setTitle("网站请求摄像头 / 麦克风")
                .setMessage(origin + "\n\n允许这个网站使用摄像头 / 麦克风吗？")
                .setPositiveButton("允许", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        List<String> needed = missingCapturePermissions(toGrant);
                        if (needed.isEmpty()) {
                            req.grant(toGrant);
                        } else {
                            if (pendingPermissionRequest != null) {
                                pendingPermissionRequest.deny();
                            }
                            pendingPermissionRequest = req;
                            pendingPermissionResources = toGrant;
                            requestPermissions(needed.toArray(new String[0]),
                                    CAMERA_MIC_PERMISSION_REQUEST);
                        }
                    }
                })
                .setNegativeButton("拒绝", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { req.deny(); }
                })
                .setOnCancelListener(new DialogInterface.OnCancelListener() {
                    @Override public void onCancel(DialogInterface d) { req.deny(); }
                })
                .setOnDismissListener(new DialogInterface.OnDismissListener() {
                    @Override public void onDismiss(DialogInterface d) {
                        if (permissionDialogRequest == req) {
                            permissionDialogRequest = null;
                            permissionDialog = null;
                        }
                    }
                })
                .show();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == CAMERA_MIC_PERMISSION_REQUEST && pendingPermissionRequest != null) {
            android.webkit.PermissionRequest req = pendingPermissionRequest;
            String[] toGrant = pendingPermissionResources;
            pendingPermissionRequest = null;
            pendingPermissionResources = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                // S8a: grant only the filtered subset the system
                // actually granted (e.g. camera yes, mic no grants
                // video only); nothing granted means deny.
                String[] granted = grantedCaptureSubset(toGrant);
                if (granted.length > 0) req.grant(granted); else req.deny();
            } else {
                req.deny();
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        Tab t = currentTab();
        if (t != null) t.webView.saveState(outState);
    }

    @Override
    public void onBackPressed() {
        hideSuggestions();
        Tab t = currentTab();
        if (t != null && t.webView.canGoBack()) {
            t.webView.goBack();
            return;
        }
        if (tabs.size() > 1) {
            closeTab(currentTab);
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IconTheme.apply(this);
        if (startPage != null) startPage.refresh();
        applyAddressBarPosition();
        mainHandler.removeCallbacks(themePoll);
        mainHandler.postDelayed(themePoll, 1200);
        String wd = prefs.getString(SiteTheme.PREF_WEB_DARK, "system");
        if (!wd.equals(lastWebDarkPref)) {
            lastWebDarkPref = wd;
            for (Tab t : tabs) applyWebDarkSettings(t.webView.getSettings());
            Tab ct = currentTab();
            if (ct != null && ct.url != null && ct.url.startsWith("http"))
                ct.webView.reload(); // let site re-render in new scheme
        }
        updateBookmarkStar();
        String sig = ProxyManager.configSignature(this);
        if (!sig.equals(lastProxySignature)) {
            lastProxySignature = sig;
            ProxyManager.apply(this, new ProxyManager.Callback() {
                @Override public void onDone(boolean ok, String message) {
                    Toast.makeText(MainActivity.this, message, Toast.LENGTH_SHORT).show();
                    Tab t = currentTab();
                    if (t != null) t.webView.reload();
                }
            });
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        mainHandler.removeCallbacks(themePoll);
        CookieManager.getInstance().flush();
        saveSession(true);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        for (Tab t : tabs) {
            try { t.webView.destroy(); } catch (Exception ignored) { }
        }
    }
}
