package me.botswork.app;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Bitmap;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebStorage;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * WebView engine for Life 2.0.4. The main UI is the website
 * frontend itself (botswork.me chat, exactly the web drawer /
 * header / composer) in main mode: no native chrome at all.
 * The same activity in browser mode is the built-in browser
 * panel for external links (back/forward/refresh/address/close
 * + overflow: external browser / copy / share).
 *
 * Native layer only provides: session-cookie injection from the
 * native login (no web login / Turnstile on launch), the in-app
 * proxy (ProxyController override, ProxyManager), link routing
 * (LinkRouter), the MLFProxy JS bridge for the web '+' drawer
 * proxy row, downloads, file chooser, camera/mic permission,
 * and a loading/error overlay with proxy escapes so the user is
 * never trapped on a dead page.
 */
public class WebActivity extends Activity {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_EMBEDDED = "embedded"; // true: no top bar
    public static final String EXTRA_BROWSER = "browser";   // true: link panel
    public static final String EXTRA_MAIN = "main";         // true: website frontend
    public static final String EXTRA_ASK_TEXT = "ask_text"; // prefill composer (ask-bot fallback)
    public static final String EXTRA_FLOATING = "floating"; // true: floating-assistant card
    public static final String EXTRA_EXT_APP = "ext_app";
    public static final String EXTRA_EXT_ACTION = "ext_action";
    public static final String HOME_URL = "https://botswork.me/";

    private static final String TAG = "WebActivity";
    private static final int FILE_CHOOSER_REQUEST = 1001;
    private static final int CAMERA_MIC_PERMISSION_REQUEST = 1002;
    private static final long LOAD_TIMEOUT_MS = 25000;
    // S1 (2.0.20): MLFBlob one-time nonce. A JavascriptInterface method
    // cannot see the calling origin, and legitimate blob downloads come
    // from arbitrary pages the user is viewing, so a host gate would
    // break them. Instead downloadBlob() issues a single-use token and
    // only the JS it injects knows it; unsolicited bridge calls (any
    // page script calling MLFBlob directly) have no valid token and are
    // silently dropped.
    private static final long BLOB_NONCE_TTL_MS = 60000L;
    private static final long BLOB_UI_THROTTLE_MS = 2000L;
    // Base64 expands 3 bytes to 4 chars; reject longer payloads before
    // decoding so an oversize blob cannot spike memory first (96MB cap,
    // same value as Downloads.BLOB_CAP / the in-page size check).
    private static final int BLOB_MAX_B64_LEN = (int) ((96L * 1024 * 1024 * 4 / 3) + 4);

    private Ui ui;
    private View rootView;
    private View browserBarView;
    private WebView webView;
    private FrameLayout webFrame;
    private int renderGoneCount = 0;
    private long renderGoneWindowStart = 0;
    private View loadingView;
    private TextView loadingTitle;
    private TextView loadingText;
    private ProgressBar loadingSpinner;
    private View errorView;
    private TextView errorMsg;
    private EditText addressView;
    private Ui.IconView backBtn;
    private Ui.IconView forwardBtn;
    private String homeUrl;
    private String pageTitle = "";
    private boolean browserMode = false;
    private boolean mainMode = false;
    private boolean floatingMode = false;
    private View floatingBarView;
    private boolean firstLoadDone = false;
    private volatile String currentUrl = "";
    private String lastProxySignature = "";
    private ValueCallback<Uri[]> filePathCallback;
    private Uri cameraPhotoUri;
    private android.webkit.PermissionRequest pendingPermissionRequest;
    private android.webkit.GeolocationPermissions.Callback pendingGeoCallback;
    private String pendingGeoOrigin;
    private String[] pendingNeededPermissions;
    private int pendingPermissionKind = PermissionSheet.KIND_MIC;
    private String pendingPermissionLang = "zh";
    private Dialog permissionSheet;
    private UpdateChecker updateChecker;
    private ExtSpaceAction extSpaceAction;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private long loadSeq = 0;
    private long loadStartedAt = 0;
    private int lastProgress = 0;
    private boolean pageStarted = false;
    private boolean pageLoading = false;
    private boolean loadTimeoutArmed = false;
    // Outstanding MLFBlob nonces, keyed by token. Guarded by itself:
    // bridge calls arrive on the JS bridge thread, issuance on the UI
    // thread, and single-use must hold under concurrent replay.
    private final java.util.Map<String, BlobNonce> blobNonces =
            new java.util.HashMap<String, BlobNonce>();
    private final java.security.SecureRandom blobRandom =
            new java.security.SecureRandom();
    private long lastBlobToastAt = 0;
    // bw_session value when the current page started loading;
    // guards web-logout detection against a refresh rotation
    // that landed mid-load (old cookie cleared by the server,
    // new one already saved natively).
    private String sessionValueAtPageStart = "";
    private boolean relockPromptShowing = false;
    // 2.0.25: MainActivity defers web-UI init until the cold-start
    // decision (login / lock / refresh) lands on the main UI.
    // Activity.onCreate still runs synchronously via super below;
    // only the WebView construction is deferred. Lifecycle
    // callbacks before init must skip web logic (webView == null).
    private boolean webInitDone = false;
    private int lastBlobToastKind = 0;
    private long lastBlobDownloadsOpenAt = 0;

    private static class BlobNonce {
        final String name;      // expected filename, decided natively
        final String srcUrl;    // currentUrl when the download started
        final long expiresAt;   // System.currentTimeMillis() deadline
        BlobNonce(String name, String srcUrl, long expiresAt) {
            this.name = name;
            this.srcUrl = srcUrl;
            this.expiresAt = expiresAt;
        }
    }

    public static Intent intent(Context ctx, String url, String title) {
        Intent i = new Intent(ctx, WebActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
        return i;
    }

    private static WebView warmUpView;

    /**
     * Warm Chromium up before the real WebView exists (called from
     * the login screen, so post-login first paint does not pay the
     * engine start-up cost). Deliberately no network preconnect:
     * the in-app proxy override may not be applied yet, and a direct
     * TLS attempt to botswork.me on a non-free network would just
     * hang in the background. The throwaway view is kept for the
     * process lifetime on the application context (no activity leak).
     */
    public static void prewarm(Context ctx) {
        if (warmUpView != null || ctx == null) return;
        try {
            warmUpView = new WebView(ctx.getApplicationContext());
            warmUpView.loadUrl("about:blank");
        } catch (Exception ignored) {
            warmUpView = null;
        }
    }

    /**
     * Inject the native session cookie so web pages are logged
     * in. 2.0.24: one write per cookie (the old Domain +
     * host-only double write left same-name shadows), replaying
     * the stored server attributes (Domain/Path/Secure/
     * HttpOnly/SameSite/remaining Max-Age) instead of dropping
     * them, which had made the session JS-readable and
     * expiry-less inside the WebView.
     */
    public static void injectSessionCookie(Context ctx) {
        String cookie = SessionStore.cookie(ctx);
        if (cookie.length() == 0) return;
        org.json.JSONObject attrs =
                Api.parseAttrs(SessionStore.cookieAttrs(ctx));
        long now = System.currentTimeMillis();
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        for (Map.Entry<String, String> e
                : SessionStore.parsePairs(cookie).entrySet()) {
            String name = e.getKey();
            org.json.JSONObject a = attrs.optJSONObject(name);
            long exp = a == null ? 0 : a.optLong("expiresAtMs", 0);
            if (exp > 0 && exp <= now) continue; // expired: do not revive
            String domain = a == null ? ".botswork.me"
                    : a.optString("domain", ".botswork.me");
            String path = a == null ? "/" : a.optString("path", "/");
            boolean httpOnly = a != null
                    ? a.optBoolean("httpOnly", false)
                    : isKnownHttpOnly(name);
            String sameSite = a == null ? "Lax"
                    : a.optString("sameSite", "");
            StringBuilder sb = new StringBuilder();
            sb.append(name).append('=').append(e.getValue());
            if (domain.length() > 0) sb.append("; Domain=").append(domain);
            sb.append("; Path=").append(path.length() > 0 ? path : "/");
            sb.append("; Secure");
            if (httpOnly) sb.append("; HttpOnly");
            if (sameSite.length() > 0) {
                sb.append("; SameSite=").append(sameSite);
            }
            long maxAge = 0;
            if (exp > now) maxAge = (exp - now) / 1000L;
            else if ("bw_session".equals(name)) {
                long tokenExp = SessionStore.expiresAt(ctx);
                if (tokenExp > now) maxAge = (tokenExp - now) / 1000L;
            }
            if (maxAge > 0) sb.append("; Max-Age=").append(maxAge);
            cm.setCookie(HOME_URL, sb.toString());
        }
        cm.flush();
    }

    /** Server cookies known HttpOnly (audit 2026-12-19). */
    private static boolean isKnownHttpOnly(String name) {
        return "bw_session".equals(name) || "bw_browser".equals(name)
                || "bw_anon".equals(name);
    }

    /** True when a web session cookie already exists (1.0.x shell users). */
    public static boolean hasWebSessionCookie() {
        try {
            String c = CookieManager.getInstance().getCookie(HOME_URL);
            return c != null
                    && SessionStore.sessionValue(c).length() > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Delete only BotWork cookies (domain + host variants),
     * leaving third-party sites in the built-in browser signed
     * in. The old removeAllCookies kicked every site out.
     */
    public static void clearBotsworkCookies(Context ctx) {
        try {
            CookieManager cm = CookieManager.getInstance();
            java.util.Set<String> names =
                    new java.util.LinkedHashSet<String>();
            if (ctx != null) {
                names.addAll(SessionStore.parsePairs(
                        SessionStore.cookie(ctx)).keySet());
            }
            String[] urls = {HOME_URL, "https://store.botswork.me/",
                    "https://auth.botswork.me/"};
            for (String u : urls) {
                String live = cm.getCookie(u);
                if (live != null) {
                    names.addAll(SessionStore.parsePairs(live).keySet());
                }
            }
            names.add("bw_session");
            names.add("bw_browser");
            names.add("bw_anon");
            for (String name : names) {
                for (String u : urls) {
                    cm.setCookie(u, name
                            + "=; Domain=.botswork.me; Path=/; Secure"
                            + "; HttpOnly; Max-Age=0");
                    cm.setCookie(u, name
                            + "=; Path=/; Secure; Max-Age=0");
                }
            }
            cm.flush();
        } catch (Exception ignored) {}
    }

    /**
     * Full web-session teardown on logout / session death:
     * BotWork cookies plus DOM storage (localStorage /
     * IndexedDB), so the next account on this device cannot
     * read the previous account's web state. Proxy settings
     * and the email prefill are native and stay.
     */
    public static void clearWebSessionData(Context ctx) {
        clearBotsworkCookies(ctx);
        try {
            WebStorage.getInstance().deleteAllData();
        } catch (Exception ignored) {}
    }

    /** Back-compat name; now BotWork-scoped, not all sites. */
    public static void clearWebCookies() {
        clearWebSessionData(null);
    }

    /**
     * Keep the encrypted store in sync with the live web
     * session, and write a web logout back to native storage
     * (2.0.24: previously a missing bw_session just returned,
     * so the old cookie was revived on the next cold start).
     */
    private void syncSessionCookieBack(boolean fromPageFinished) {
        try {
            String host = Uri.parse(currentUrl).getHost();
            if (!LinkRouter.isBotsworkHost(host)) return;
            String live = CookieManager.getInstance().getCookie(currentUrl);
            String liveSession = SessionStore.sessionValue(live);
            if (liveSession.length() == 0) {
                if (fromPageFinished) maybeWebLogout();
                return;
            }
            LinkedHashMap<String, String> map = SessionStore.parsePairs(
                    SessionStore.cookie(this));
            LinkedHashMap<String, String> liveMap =
                    SessionStore.parsePairs(live);
            // At the site root, a known bw_* cookie that vanished
            // from the live jar was deleted/expired server-side;
            // prune it instead of growing the store forever.
            String path = Uri.parse(currentUrl).getPath();
            if ("botswork.me".equals(host)
                    && (path == null || path.length() == 0
                        || "/".equals(path))) {
                java.util.Iterator<String> it = map.keySet().iterator();
                while (it.hasNext()) {
                    String name = it.next();
                    if (name.startsWith("bw_")
                            && !liveMap.containsKey(name)) {
                        it.remove();
                    }
                }
            }
            map.putAll(liveMap);
            // If the web rotated bw_session, the stored
            // attributes still carry the old expiry; refresh
            // them from the token expiry so injection does not
            // skip a live cookie as "expired".
            org.json.JSONObject attrs =
                    Api.parseAttrs(SessionStore.cookieAttrs(this));
            try {
                org.json.JSONObject a = attrs.optJSONObject("bw_session");
                if (a == null) {
                    a = new org.json.JSONObject();
                    a.put("domain", ".botswork.me");
                    a.put("path", "/");
                    a.put("secure", true);
                    a.put("httpOnly", true);
                    a.put("sameSite", "Lax");
                    attrs.put("bw_session", a);
                }
                long tokenExp = SessionStore.expiresAt(this);
                if (tokenExp > 0) a.put("expiresAtMs", tokenExp);
            } catch (Exception ignored) {}
            SessionStore.updateCookie(this, SessionStore.joinPairs(map),
                    attrs.toString());
        } catch (Exception ignored) {}
    }

    private void maybeWebLogout() {
        // Only a real native session can be logged out from web.
        if (!SessionStore.hasTokenAndCookie(this)) return;
        // A refresh rotation mid-load also makes the live jar
        // miss bw_session (server cleared the old cookie while
        // the new pair is already saved): never clear then.
        if (SessionRefresher.inFlight()) return;
        String stored = SessionStore.sessionValue(
                SessionStore.cookie(this));
        if (sessionValueAtPageStart.length() > 0
                && !stored.equals(sessionValueAtPageStart)) {
            injectSessionCookie(this);
            if (currentUrl != null && currentUrl.contains("/login")
                    && webView != null) {
                currentUrl = HOME_URL;
                webView.loadUrl(HOME_URL);
            }
            return;
        }
        SessionStore.clear(this);
        Api.resetCsrf();
        BiometricGate.resetUnlock();
        clearWebSessionData(this);
        Toast.makeText(this,
                AuthStrings.t(this, AuthStrings.SESSION_EXPIRED),
                Toast.LENGTH_LONG).show();
        goLogin(false);
    }

    /** MainActivity overrides: decide login/lock/main first. */
    protected boolean deferWebInit() { return false; }

    protected final boolean webInitDone() { return webInitDone; }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // MUST stay synchronous and unconditional: returning from
        // onCreate without super.onCreate throws
        // SuperNotCalledException (the 2.0.24 cold-start crash).
        super.onCreate(savedInstanceState);
        if (!deferWebInit()) initWebUi(savedInstanceState);
    }

    /** Build the WebView UI. Runs once, from onCreate normally
     *  or from MainActivity.proceedToMain after the cold-start
     *  decision; never a second super.onCreate. */
    protected final void initWebUi(Bundle savedInstanceState) {
        if (webInitDone) return;
        webInitDone = true;
        ui = Ui.of(this);
        Intent intent = getIntent();
        mainMode = intent != null && intent.getBooleanExtra(EXTRA_MAIN, false);
        floatingMode = intent != null
                && intent.getBooleanExtra(EXTRA_FLOATING, false);
        browserMode = intent != null && intent.getBooleanExtra(EXTRA_BROWSER, false);
        boolean embedded = mainMode || (intent != null
                && intent.getBooleanExtra(EXTRA_EMBEDDED, false));
        homeUrl = intent == null ? null : intent.getStringExtra(EXTRA_URL);
        if (homeUrl == null || homeUrl.length() == 0) homeUrl = HOME_URL;
        pageTitle = intent == null ? "" : intent.getStringExtra(EXTRA_TITLE);
        if (intent != null) pendingAskText = intent.getStringExtra(EXTRA_ASK_TEXT);
        extSpaceAction = new ExtSpaceAction(this, null,
                intent == null ? "" : intent.getStringExtra(EXTRA_EXT_APP),
                intent == null ? "" : intent.getStringExtra(EXTRA_EXT_ACTION));
        if (pageTitle == null) pageTitle = "";

        applyWindowChrome();
        LinearLayout root = new LinearLayout(this);
        rootView = root;
        if (!floatingMode) applySafeAreaInsets(root);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        if (!embedded) {
            browserBarView = buildBrowserBar();
            root.addView(browserBarView);
        }

        FrameLayout frame = new FrameLayout(this);
        webFrame = frame;
        frame.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        webView = new WebView(this);
        if (extSpaceAction != null && extSpaceAction.active()) {
            extSpaceAction = new ExtSpaceAction(this, webView,
                    getIntent().getStringExtra(EXTRA_EXT_APP),
                    getIntent().getStringExtra(EXTRA_EXT_ACTION));
        }
        // Match the page/window background so the first paint is
        // never a white flash (esp. in dark mode).
        webView.setBackgroundColor(ui.bg);
        frame.addView(webView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        loadingView = buildLoading();
        frame.addView(loadingView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        errorView = buildError();
        errorView.setVisibility(View.GONE);
        frame.addView(errorView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(frame);
        if (floatingMode) {
            setContentView(buildFloatingCard(root));
        } else {
            setContentView(root);
        }
        // Arm the load timeout immediately, not only onPageStarted:
        // if proxy application hangs before the first navigation,
        // the user must still reach the error escapes in 15s
        // instead of staring at the splash forever.
        scheduleLoadTimeout(true);

        setupWebView();
        injectSessionCookie(this);
        // One-time cache clear on the first 2.0.3 run so stale
        // 1.0.x/2.0.x web assets cannot shadow the fresh frontend.
        // Cookies and DOM storage (login state) are untouched.
        android.content.SharedPreferences prefs =
                getSharedPreferences("mlf_link_prefs", MODE_PRIVATE);
        if (!prefs.getBoolean("cache_cleared_203", false)) {
            webView.clearCache(true);
            prefs.edit().putBoolean("cache_cleared_203", true).apply();
        }
        lastProxySignature = ProxyManager.configSignature(this);
        final Bundle saved = savedInstanceState;
        ProxyManager.apply(this, new ProxyManager.Callback() {
            @Override public void onDone(boolean ok, String message) {
                if (!ok) Toast.makeText(WebActivity.this, message, Toast.LENGTH_LONG).show();
                if (saved != null && webView.restoreState(saved) != null) {
                    firstLoadDone = true;
                    hideLoading();
                    return;
                }
                currentUrl = homeUrl;
                webView.loadUrl(homeUrl);
            }
        });
        if (mainMode) {
            updateChecker = new UpdateChecker(this);
            updateChecker.check(false);
            validateSession();
            // Floating assistant enabled but service gone (reboot /
            // process kill): bring the bubble back from this
            // foreground surface. No-op when disabled (default).
            FloatingAssistant.ensureServiceIfEnabled(this);
        }
        CrashGuard.markBootOkDelayed(this);
    }

    /**
     * Safe area, done natively: on Liam's MyOS phone the WebView
     * painted under the status bar (decorFits was not honoured and
     * env(safe-area-inset-top) reported ~0), so the floating
     * three-segment top was clipped by the status bar. API 30+:
     * edge-to-edge window + root padding from the real
     * systemBars/cutout insets, bottom padding max(nav, IME) so
     * the composer still rides the keyboard exactly once.
     * Pre-30 keeps decorFits + adjustResize.
     */
    private void applySafeAreaInsets(final View root) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        root.setOnApplyWindowInsetsListener(
                new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v,
                    WindowInsets insets) {
                Insets bars = insets.getInsets(
                        WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout());
                Insets ime = insets.getInsets(WindowInsets.Type.ime());
                v.setPadding(bars.left, bars.top, bars.right,
                        Math.max(bars.bottom, ime.bottom));
                return insets;
            }
        });
        root.requestApplyInsets();
    }

    /**
     * Status/nav bars + window background locked to Ui.bg (same
     * colour as the theme and the web page). API 30+ is
     * edge-to-edge with applySafeAreaInsets padding the root, so
     * content never slides under the status bar; the bar area
     * itself shows the root background (Ui.bg), matching the page.
     */
    private void applyWindowChrome() {
        try {
            Window w = getWindow();
            if (floatingMode) {
                // Translucent card over the other app: transparent
                // window + dim behind, card carries ui.bg. No
                // opaque bars, no white flash (theme is
                // translucent with a transparent background).
                w.setBackgroundDrawable(new ColorDrawable(0x00000000));
                w.setStatusBarColor(0x00000000);
                w.setNavigationBarColor(0x00000000);
                w.addFlags(android.view.WindowManager.LayoutParams
                        .FLAG_DIM_BEHIND);
                android.view.WindowManager.LayoutParams lp =
                        w.getAttributes();
                lp.dimAmount = 0.32f;
                w.setAttributes(lp);
            } else {
                w.setBackgroundDrawable(new ColorDrawable(ui.bg));
                w.setStatusBarColor(ui.bg);
                w.setNavigationBarColor(ui.bg);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                w.setDecorFitsSystemWindows(false);
            }
            int flags = w.getDecorView().getSystemUiVisibility();
            if (ui.dark) {
                flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            } else {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                }
            }
            w.getDecorView().setSystemUiVisibility(flags);
        } catch (Exception ignored) {}
    }

    /**
     * uiMode is in configChanges so toggling dark mode does not
     * destroy/reload the WebView (the web page follows via its own
     * media query); just repaint the native chrome to match.
     */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Ui next = Ui.of(this);
        if (next.dark == ui.dark) return;
        ui = next;
        applyWindowChrome();
        if (rootView != null) {
            if (floatingMode) {
                rootView.setBackground(ui.box(ui.bg, ui.border, 24, this));
            } else {
                rootView.setBackgroundColor(ui.bg);
            }
        }
        if (webView != null) webView.setBackgroundColor(ui.bg);
        if (loadingView != null) loadingView.setBackgroundColor(ui.bg);
        if (loadingTitle != null) loadingTitle.setTextColor(ui.fg);
        if (loadingText != null) loadingText.setTextColor(ui.sub);
        if (loadingSpinner != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            loadingSpinner.setIndeterminateTintList(
                    android.content.res.ColorStateList.valueOf(ui.fg));
        }
        if (errorView != null) errorView.setBackgroundColor(ui.bg);
        if (addressView != null) {
            addressView.setTextColor(ui.fg);
            addressView.setHintTextColor(ui.hint);
            addressView.setBackground(ui.box(ui.card, ui.border, 999, this));
        }
        recolorIcons(browserBarView);
        if (floatingBarView instanceof ViewGroup) {
            ViewGroup bar = (ViewGroup) floatingBarView;
            if (bar.getChildCount() == 2) {
                TextView collapse = (TextView) bar.getChildAt(0);
                collapse.setBackground(ui.box(ui.chip, 0, 999, this));
                collapse.setTextColor(ui.fg);
                TextView open = (TextView) bar.getChildAt(1);
                open.setBackground(ui.box(ui.accent, 0, 999, this));
                open.setTextColor(ui.onAccent);
            }
        }
    }

    private void recolorIcons(View v) {
        if (v == null) return;
        if (v instanceof Ui.IconView) ((Ui.IconView) v).setColor(ui.fg);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) recolorIcons(g.getChildAt(i));
        }
    }

    /**
     * Session check on main-mode entry: refresh (rotating the
     * token+cookie) instead of the old /api/app/me probe that
     * kept zombie sessions whenever a web cookie existed.
     * MainActivity already refreshed on cold start; this call
     * is throttled there and covers direct WebActivity entry.
     * Network failure keeps the session (weak hint inside
     * SessionRefresher); only a 401 sends the user to login.
     */
    private void validateSession() {
        if (!SessionStore.isLoggedIn(this)) return;
        SessionRefresher.refresh(this, false,
                new SessionRefresher.Callback() {
            @Override public void onResult(int outcome) {
                if (isFinishing()) return;
                if (outcome == SessionRefresher.AUTH_DEAD) {
                    Toast.makeText(WebActivity.this,
                            AuthStrings.t(WebActivity.this,
                                    AuthStrings.SESSION_EXPIRED),
                            Toast.LENGTH_LONG).show();
                    clearWebSessionData(WebActivity.this);
                    goLogin(false);
                } else if (outcome == SessionRefresher.OK
                        && currentUrl != null
                        && currentUrl.contains("/login")
                        && webView != null) {
                    // Page had landed on web login with the old
                    // cookie; the fresh one is injected already.
                    currentUrl = HOME_URL;
                    webView.loadUrl(HOME_URL);
                }
            }
        });
    }

    void goLogin(boolean biometricFallback) {
        Intent i = new Intent(this, LoginActivity.class);
        if (biometricFallback) i.putExtra("biometric_fallback", true);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
        finish();
    }

    // ---------------- floating-assistant card ----------------

    /**
     * Wrap the normal WebView root in a rounded card floating over
     * the other app, with the sketch's bottom bar below the card:
     * 收起 (collapse back to the bubble) / 在 Life 中打开 (hand the
     * same session to the main app). The WebView itself, its
     * session cookie and the proxy are untouched.
     */
    private View buildFloatingCard(LinearLayout root) {
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 12), Ui.dp(this, 44),
                Ui.dp(this, 12), Ui.dp(this, 14));
        // Keyboard: edge-to-edge window, so pad the wrapper by the
        // IME inset; the card shrinks and the composer + bottom
        // bar ride above the keyboard exactly once.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            final int baseBottom = Ui.dp(this, 14);
            wrap.setOnApplyWindowInsetsListener(
                    new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v,
                        WindowInsets insets) {
                    Insets ime = insets.getInsets(WindowInsets.Type.ime());
                    v.setPadding(Ui.dp(WebActivity.this, 12),
                            Ui.dp(WebActivity.this, 44),
                            Ui.dp(WebActivity.this, 12),
                            Math.max(baseBottom, ime.bottom
                                    + Ui.dp(WebActivity.this, 8)));
                    return insets;
                }
            });
            wrap.requestApplyInsets();
        }
        root.setBackground(ui.box(ui.bg, ui.border, 24, this));
        root.setClipToOutline(true);
        root.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View view,
                    android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(),
                        view.getHeight(), Ui.dp(WebActivity.this, 24));
            }
        });
        root.setElevation(Ui.dp(this, 10));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        wrap.addView(root, cardLp);
        floatingBarView = buildFloatingBar();
        wrap.addView(floatingBarView);
        return wrap;
    }

    private View buildFloatingBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        barLp.topMargin = Ui.dp(this, 10);
        bar.setLayoutParams(barLp);
        TextView collapse = floatingBarButton(
                FloatingAssistant.t(this, FloatingAssistant.S_COLLAPSE),
                ui.chip, ui.fg, new View.OnClickListener() {
                    @Override public void onClick(View v) { finish(); }
                });
        bar.addView(collapse);
        TextView open = floatingBarButton(
                FloatingAssistant.t(this, FloatingAssistant.S_OPEN_IN_LIFE),
                ui.accent, ui.onAccent, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        Intent main = new Intent(WebActivity.this,
                                MainActivity.class);
                        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                        startActivity(main);
                        finish();
                    }
                });
        LinearLayout.LayoutParams openLp = (LinearLayout.LayoutParams)
                open.getLayoutParams();
        openLp.leftMargin = Ui.dp(this, 10);
        bar.addView(open);
        return bar;
    }

    private TextView floatingBarButton(String label, int fill, int fg,
            View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(16);
        b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setBackground(ui.box(fill, 0, 999, this));
        b.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));
        b.setOnClickListener(click);
        return b;
    }

    // ---------------- browser panel bar ----------------

    private View buildBrowserBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        backBtn = barButton(Ui.ICON_BACK, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView != null && webView.canGoBack()) webView.goBack();
                else finish();
            }
        });
        bar.addView(backBtn);
        forwardBtn = barButton(Ui.ICON_CHEVRON, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView != null && webView.canGoForward()) webView.goForward();
            }
        });
        bar.addView(forwardBtn);
        bar.addView(barButton(Ui.ICON_REFRESH, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (webView == null) return;
                if (pageLoading) webView.stopLoading();
                else webView.reload();
            }
        }));
        addressView = new EditText(this);
        addressView.setText(homeUrl);
        addressView.setTextColor(ui.fg);
        addressView.setHintTextColor(ui.hint);
        addressView.setTextSize(13);
        addressView.setSingleLine(true);
        addressView.setSelectAllOnFocus(true);
        addressView.setImeOptions(EditorInfo.IME_ACTION_GO);
        addressView.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        addressView.setBackground(ui.box(ui.card, ui.border, 999, this));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        alp.leftMargin = Ui.dp(this, 4);
        alp.rightMargin = Ui.dp(this, 4);
        addressView.setLayoutParams(alp);
        addressView.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, KeyEvent e) {
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    loadAddressInput();
                    return true;
                }
                return false;
            }
        });
        bar.addView(addressView);
        bar.addView(barButton(Ui.ICON_MORE, new View.OnClickListener() {
            @Override public void onClick(View v) { showOverflow(); }
        }));
        bar.addView(barButton(Ui.ICON_CLOSE, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(bar);
        View divider = new View(this);
        divider.setBackgroundColor(ui.border);
        divider.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));
        wrap.addView(divider);
        return wrap;
    }

    /** 38dp touch target, 19dp glyph (web .icon-b geometry). */
    private Ui.IconView barButton(int icon, final View.OnClickListener click) {
        Ui.IconView b = new Ui.IconView(this, icon, ui.fg).glyph(19);
        b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                click.onClick(v);
            }
        });
        return b;
    }

    private void loadAddressInput() {
        String text = addressView.getText().toString().trim();
        if (text.length() == 0 || webView == null) return;
        String url;
        if (text.startsWith("http://") || text.startsWith("https://")) url = text;
        else if (!text.contains(" ") && text.contains(".")) url = "https://" + text;
        else {
            try {
                url = "https://www.baidu.com/s?wd="
                        + java.net.URLEncoder.encode(text, "UTF-8");
            } catch (Exception e) {
                url = "https://www.baidu.com/";
            }
        }
        addressView.clearFocus();
        webView.loadUrl(url);
    }

    private void showOverflow() {
        final String url = currentUrl.length() > 0 ? currentUrl : homeUrl;
        String[] items = {Downloads.t(this, Downloads.S_TITLE),
                "用外部浏览器打开", "复制链接", "分享",
                "打开链接：" + LinkRouter.preferenceLabel(this), "代理设置"};
        new AlertDialog.Builder(this)
                .setTitle(pageTitle.length() > 0 ? pageTitle : url)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            startActivity(new Intent(WebActivity.this,
                                    DownloadsActivity.class));
                        } else if (which == 1) {
                            if (!LinkRouter.openExternal(WebActivity.this, url)) {
                                Toast.makeText(WebActivity.this, "没有可用的外部浏览器",
                                        Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 2) {
                            LinkRouter.copyLink(WebActivity.this, url);
                        } else if (which == 3) {
                            LinkRouter.shareLink(WebActivity.this, url);
                        } else if (which == 4) {
                            LinkRouter.showSettingDialog(WebActivity.this, null);
                        } else {
                            startActivity(new Intent(WebActivity.this,
                                    ProxySettingsActivity.class));
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void refreshBarState() {
        if (addressView != null && !addressView.hasFocus()
                && currentUrl.length() > 0) {
            addressView.setText(currentUrl);
        }
        if (backBtn != null) {
            backBtn.setAlpha(webView != null && webView.canGoBack() ? 1f : 0.45f);
        }
        if (forwardBtn != null) {
            forwardBtn.setAlpha(webView != null && webView.canGoForward() ? 1f : 0.35f);
        }
    }

    // ---------------- loading / error overlays ----------------

    /**
     * Centered splash: logo + name + spinner + status, stacked on
     * both axes. Every child gets explicit WRAP_CONTENT params with
     * CENTER_HORIZONTAL layout gravity: a vertical LinearLayout's
     * default child width is MATCH_PARENT, which is exactly what
     * left the 2.0.5 status text hugging (and clipping at) the
     * left edge while the spinner arc sat off-centre. Safe side
     * padding keeps text clear of edges/cutouts at any size or
     * orientation; background is ui.bg (web theme, light/dark).
     */
    private View buildLoading() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(ui.bg);
        l.setPadding(Ui.dp(this, 32), Ui.dp(this, 24),
                Ui.dp(this, 32), Ui.dp(this, 24));

        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        logo.setContentDescription("Life");
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 72), Ui.dp(this, 72));
        logoLp.gravity = Gravity.CENTER_HORIZONTAL;
        logo.setLayoutParams(logoLp);
        l.addView(logo);

        loadingTitle = new TextView(this);
        loadingTitle.setText("Life");
        loadingTitle.setTextColor(ui.fg);
        loadingTitle.setTextSize(22);
        loadingTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        loadingTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.gravity = Gravity.CENTER_HORIZONTAL;
        titleLp.topMargin = Ui.dp(this, 16);
        loadingTitle.setLayoutParams(titleLp);
        l.addView(loadingTitle);

        loadingSpinner = new ProgressBar(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            loadingSpinner.setIndeterminateTintList(
                    android.content.res.ColorStateList.valueOf(ui.fg));
        }
        LinearLayout.LayoutParams spinLp = new LinearLayout.LayoutParams(
                Ui.dp(this, 36), Ui.dp(this, 36));
        spinLp.gravity = Gravity.CENTER_HORIZONTAL;
        spinLp.topMargin = Ui.dp(this, 24);
        loadingSpinner.setLayoutParams(spinLp);
        l.addView(loadingSpinner);

        loadingText = new TextView(this);
        loadingText.setText("正在加载 Life…");
        loadingText.setTextColor(ui.sub);
        loadingText.setTextSize(15);
        loadingText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        textLp.gravity = Gravity.CENTER_HORIZONTAL;
        textLp.topMargin = Ui.dp(this, 14);
        loadingText.setLayoutParams(textLp);
        l.addView(loadingText);

        l.setClickable(false);
        return l;
    }

    private View buildError() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER);
        l.setBackgroundColor(ui.bg);
        l.setPadding(Ui.dp(this, 32), Ui.dp(this, 24),
                Ui.dp(this, 32), Ui.dp(this, 24));
        TextView t = new TextView(this);
        t.setText("页面加载失败");
        t.setTextColor(ui.fg);
        t.setTextSize(17);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.gravity = Gravity.CENTER_HORIZONTAL;
        t.setLayoutParams(titleLp);
        l.addView(t);
        errorMsg = new TextView(this);
        errorMsg.setTextColor(ui.sub);
        errorMsg.setTextSize(14);
        errorMsg.setGravity(Gravity.CENTER);
        errorMsg.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 18));
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        msgLp.gravity = Gravity.CENTER_HORIZONTAL;
        errorMsg.setLayoutParams(msgLp);
        l.addView(errorMsg);
        l.addView(errorButton("重试", new View.OnClickListener() {
            @Override public void onClick(View v) {
                errorView.setVisibility(View.GONE);
                if (!firstLoadDone) { showLoading(); scheduleLoadTimeout(true); }
                webView.loadUrl(currentUrl.length() > 0 ? currentUrl : homeUrl);
            }
        }));
        l.addView(errorButton("关闭代理并重试", new View.OnClickListener() {
            @Override public void onClick(View v) {
                ProxyManager.setEnabled(WebActivity.this, false);
                errorView.setVisibility(View.GONE);
                if (!firstLoadDone) { showLoading(); scheduleLoadTimeout(true); }
                ProxyManager.apply(WebActivity.this, new ProxyManager.Callback() {
                    @Override public void onDone(boolean ok, String message) {
                        lastProxySignature = ProxyManager.configSignature(WebActivity.this);
                        Toast.makeText(WebActivity.this, "代理已关闭，正在直连重试",
                                Toast.LENGTH_SHORT).show();
                        webView.loadUrl(homeUrl);
                    }
                });
            }
        }));
        l.addView(errorButton("打开代理设置", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(WebActivity.this, ProxySettingsActivity.class));
            }
        }));
        if (!mainMode) {
            l.addView(errorButton("用外部浏览器打开", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String u = currentUrl.length() > 0 ? currentUrl : homeUrl;
                    if (!LinkRouter.openExternal(WebActivity.this, u)) {
                        Toast.makeText(WebActivity.this, "没有可用的外部浏览器",
                                Toast.LENGTH_SHORT).show();
                    }
                }
            }));
            l.addView(errorButton("韩国备用入口重试", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    errorView.setVisibility(View.GONE);
                    firstLoadDone = false;
                    showLoading();
                    scheduleLoadTimeout(true);
                    currentUrl = "https://kr.botswork.me/";
                    webView.loadUrl(currentUrl);
                }
            }));
            l.addView(errorButton("App 设置", new View.OnClickListener() {
                @Override public void onClick(View v) {
                    startActivity(new Intent(WebActivity.this, SettingsActivity.class));
                }
            }));
        }
        // Scrollable so every escape stays reachable in landscape
        // or on short screens; fillViewport keeps it centred when
        // the content is shorter than the screen.
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        scroll.addView(l, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        return scroll;
    }

    private TextView errorButton(String label, final View.OnClickListener click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(ui.fg);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        b.setBackground(ui.box(ui.card, ui.border, 10, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 10);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                click.onClick(v);
            }
        });
        return b;
    }

    /** Fade the first-paint overlay out instead of snapping it away. */
    private void hideLoading() {
        if (loadingView == null || loadingView.getVisibility() != View.VISIBLE) return;
        loadingView.animate().cancel();
        loadingView.animate().alpha(0f).setDuration(160)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        loadingView.setVisibility(View.GONE);
                        loadingView.setAlpha(1f);
                    }
                }).start();
    }

    private void showLoading() {
        if (loadingView == null) return;
        loadingView.animate().cancel();
        loadingView.setAlpha(1f);
        loadingView.setVisibility(View.VISIBLE);
    }

    /**
     * 15s first-load watchdog. Armed on create and re-armed on
     * each page start until the first load finishes; on expiry
     * the error overlay (retry / disable proxy / proxy settings /
     * App settings) replaces the splash so nobody is trapped.
     */
    private void scheduleLoadTimeout(boolean force) {
        // The 15s budget runs from cold start (or a manual retry),
        // not from whenever navigation eventually begins: a slow
        // proxy apply must not silently extend the splash.
        if (loadTimeoutArmed && !force) return;
        loadTimeoutArmed = true;
        loadStartedAt = System.currentTimeMillis();
        lastProgress = 0;
        pageStarted = false;
        final long seq = ++loadSeq;
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (seq != loadSeq || firstLoadDone || !pageLoading) return;
                long sec = (System.currentTimeMillis() - loadStartedAt) / 1000;
                if (loadingText != null) {
                    loadingText.setText(!pageStarted
                        ? "正在连接服务器… " + sec + " 秒"
                        : "页面已到达，正在打开… " + lastProgress + "% · " + sec + " 秒");
                }
                uiHandler.postDelayed(this, 1000);
            }
        }, 1000);
        pageLoading = true;
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (seq == loadSeq) loadTimeoutArmed = false;
                if (seq == loadSeq && pageLoading && !firstLoadDone) {
                    pageLoading = false;
                    showLoadError("加载超时（阶段："
                            + (!pageStarted ? "还没连上服务器" : "页面已到达但没打开完，进度 " + lastProgress + "%")
                            + "）。"
                            + (ProxyManager.isEnabled(WebActivity.this)
                                ? "你开启了代理，可能是节点连不上，可以关闭代理重试。"
                                : "在非自由网络下可能打不开，请检查网络后重试。"));
                }
            }
        }, LOAD_TIMEOUT_MS);
    }

    private void pollDomReady() {
        if (firstLoadDone) return;
        final long seq = loadSeq;
        uiHandler.postDelayed(new Runnable() {
            @Override public void run() {
                if (firstLoadDone || seq != loadSeq) return;
                try {
                    webView.evaluateJavascript(
                        "(document.readyState!=='loading'&&document.body&&document.body.innerText.length>20)?'1':'0'",
                        new android.webkit.ValueCallback<String>() {
                            @Override public void onReceiveValue(String v) {
                                if (v != null && v.contains("1") && !firstLoadDone) {
                                    firstLoadDone = true;
                                    pageLoading = false;
                                    loadTimeoutArmed = false;
                                    loadSeq++;
                                    hideLoading();
                                    errorView.setVisibility(View.GONE);
                                } else if (!firstLoadDone && seq == loadSeq) {
                                    uiHandler.postDelayed(new Runnable() {
                                        @Override public void run() { pollDomReady(); }
                                    }, 700);
                                }
                            }
                        });
                } catch (Exception ignored) {}
            }
        }, 700);
    }

    private void showLoadError(String msg) {
        loadingView.animate().cancel();
        loadingView.setAlpha(1f);
        loadingView.setVisibility(View.GONE);
        if (errorMsg != null) errorMsg.setText(msg);
        errorView.setVisibility(View.VISIBLE);
    }

    // ---------------- WebView setup ----------------

    private void setupWebView() {
        // S1 (2.0.20): was true in release; align with Life Explore.
        // No debug-build switch (this build has no build types, a
        // switch would just be a backdoor) - flip locally to debug.
        WebView.setWebContentsDebuggingEnabled(false);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            cm.setAcceptThirdPartyCookies(webView, true);
        }
        configureWebView(webView);
        webView.addJavascriptInterface(new MLFProxyBridge(), "MLFProxy");
        webView.addJavascriptInterface(new MLFBlobBridge(), "MLFBlob");
        if (extSpaceAction != null) webView.addJavascriptInterface(extSpaceAction.new Bridge(), "MLFExtAction");
        // Long-press a link: built-in / external / copy / share.
        webView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                WebView.HitTestResult hit = webView.getHitTestResult();
                if (hit != null && (hit.getType() == WebView.HitTestResult.SRC_ANCHOR_TYPE
                        || hit.getType() == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE)
                        && hit.getExtra() != null && hit.getExtra().length() > 0) {
                    LinkRouter.showLinkMenu(WebActivity.this, hit.getExtra());
                    return true;
                }
                return false;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
                return handleUrl(req.getUrl(), req.hasGesture());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return handleUrl(Uri.parse(url), true);
            }
            @Override public void onPageStarted(WebView v, String url, Bitmap favicon) {
                pageStarted = true;
                sessionValueAtPageStart = SessionStore.sessionValue(
                        SessionStore.cookie(WebActivity.this));
                if (url != null) currentUrl = url;
                pollDomReady();
                errorView.setVisibility(View.GONE);
                if (!firstLoadDone) showLoading();
                refreshBarState();
                if (!firstLoadDone) scheduleLoadTimeout(false);
                else pageLoading = true;
            }
            @Override public void onPageFinished(WebView v, String url) {
                if (url != null) currentUrl = url;
                pageLoading = false;
                firstLoadDone = true;
                loadTimeoutArmed = false;
                loadSeq++;
                hideLoading();
                errorView.setVisibility(View.GONE);
                CookieManager.getInstance().flush();
                syncSessionCookieBack(true);
                refreshBarState();
                maybePrefillAskText();
                if (extSpaceAction != null) extSpaceAction.maybeRun(url);
            }
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
                if (url != null) currentUrl = url;
                refreshBarState();
                super.doUpdateVisitedHistory(v, url, isReload);
            }
            @Override public boolean onRenderProcessGone(WebView v,
                    RenderProcessGoneDetail detail) {
                // 2.0.23: renderer reclaimed in background (MyOS)
                // used to leave a permanent black surface. Rebuild
                // the WebView in place and reload the current URL;
                // cookies/DOM storage survive (separate store).
                Log.w(TAG, "render process gone, crashed="
                        + (detail != null && detail.didCrash()));
                recoverFromRenderGone(v);
                return true;
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest req,
                                                      WebResourceResponse err) {
                if (req != null && req.isForMainFrame() && err != null
                        && err.getStatusCode() >= 400) {
                    pageLoading = false;
                    showLoadError("服务器返回错误 " + err.getStatusCode() + "，请稍后再试。");
                }
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest req,
                                                  WebResourceError err) {
                if (req != null && req.isForMainFrame()) {
                    pageLoading = false;
                    String desc = err != null && err.getDescription() != null
                            ? err.getDescription().toString() : "";
                    showLoadError("页面加载失败，请检查网络连接。"
                            + (desc.length() > 0 ? "\n" + desc : "")
                            + (ProxyManager.isEnabled(WebActivity.this)
                                ? "\n你开启了代理，可能是节点连不上，可以关闭代理重试。" : ""));
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int progress) {
                lastProgress = progress;
                if (progress >= 50 && !firstLoadDone) {
                    // Content has painted; disarm the watchdog so a
                    // slow onPageFinished cannot error over it.
                    firstLoadDone = true;
                    pageLoading = false;
                    loadTimeoutArmed = false;
                    loadSeq++;
                    hideLoading();
                }
            }
            @Override public void onReceivedTitle(WebView v, String title) {
                if (title != null && title.length() > 0) pageTitle = title;
            }
            @Override public boolean onConsoleMessage(ConsoleMessage m) {
                Log.d(TAG, "console " + m.messageLevel() + ": " + m.message());
                return true;
            }
            @Override public boolean onCreateWindow(WebView v, boolean isDialog,
                                                    boolean isUserGesture, Message resultMsg) {
                // window.open popups (OAuth / payment) stay in-app.
                final WebView popup = new WebView(WebActivity.this);
                popup.setBackgroundColor(ui.bg);
                configureWebView(popup);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    CookieManager.getInstance().setAcceptThirdPartyCookies(popup, true);
                }
                popup.setWebViewClient(new WebViewClient() {
                    @Override public boolean onRenderProcessGone(WebView pv,
                            RenderProcessGoneDetail detail) {
                        try { pv.destroy(); } catch (Exception ignored) {}
                        return true;
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView pv, WebResourceRequest req) {
                        return LinkRouter.handleWebNavigation(WebActivity.this,
                                req.getUrl(), req.hasGesture(), true,
                                Uri.parse(currentUrl).getHost());
                    }
                    @Override public boolean shouldOverrideUrlLoading(WebView pv, String url) {
                        return LinkRouter.handleWebNavigation(WebActivity.this,
                                Uri.parse(url), true, true,
                                Uri.parse(currentUrl).getHost());
                    }
                });
                popup.setDownloadListener(new DownloadListener() {
                    @Override public void onDownloadStart(String url, String ua, String cd,
                                                          String mime, long len) {
                        download(url, ua, cd, mime);
                    }
                });
                final AlertDialog dialog = new AlertDialog.Builder(WebActivity.this)
                        .setView(popup)
                        .setNegativeButton("关闭", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                popup.destroy();
                                d.dismiss();
                            }
                        }).create();
                popup.setWebChromeClient(new WebChromeClient() {
                    @Override public void onPermissionRequest(
                            android.webkit.PermissionRequest request) {
                        handlePermissionRequest(request);
                    }
                    @Override public void onPermissionRequestCanceled(
                            android.webkit.PermissionRequest request) {
                        handlePermissionRequestCanceled(request);
                    }
                    @Override public void onGeolocationPermissionsShowPrompt(
                            String origin,
                            android.webkit.GeolocationPermissions.Callback callback) {
                        handleGeolocationPrompt(origin, callback);
                    }
                    @Override public void onCloseWindow(WebView window) {
                        try { dialog.dismiss(); } catch (Exception ignored) {}
                        window.destroy();
                    }
                });
                dialog.show();
                WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
                transport.setWebView(popup);
                resultMsg.sendToTarget();
                return true;
            }
            @Override public void onPermissionRequest(android.webkit.PermissionRequest request) {
                handlePermissionRequest(request);
            }
            @Override public void onPermissionRequestCanceled(
                    android.webkit.PermissionRequest request) {
                handlePermissionRequestCanceled(request);
            }
            @Override public void onGeolocationPermissionsShowPrompt(
                    String origin,
                    android.webkit.GeolocationPermissions.Callback callback) {
                handleGeolocationPrompt(origin, callback);
            }
            @Override public boolean onShowFileChooser(WebView wv, ValueCallback<Uri[]> callback,
                                                       FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                Intent content = new Intent(Intent.ACTION_GET_CONTENT);
                content.addCategory(Intent.CATEGORY_OPENABLE);
                content.setType("*/*");
                String[] mimes = params.getAcceptTypes();
                if (mimes != null && mimes.length > 0 && mimes[0] != null && !mimes[0].isEmpty()) {
                    content.setType(mimes[0]);
                    if (mimes.length > 1) content.putExtra(Intent.EXTRA_MIME_TYPES, mimes);
                }
                Intent chooser = new Intent(Intent.ACTION_CHOOSER);
                chooser.putExtra(Intent.EXTRA_INTENT, content);
                try {
                    ContentValues values = new ContentValues();
                    values.put(MediaStore.Images.Media.DISPLAY_NAME, "botwork_upload.jpg");
                    values.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES);
                    }
                    cameraPhotoUri = getContentResolver().insert(
                            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                    if (cameraPhotoUri != null) {
                        Intent camera = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                        camera.putExtra(MediaStore.EXTRA_OUTPUT, cameraPhotoUri);
                        chooser.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{camera});
                    }
                } catch (Exception ignored) {
                    cameraPhotoUri = null;
                }
                try {
                    startActivityForResult(chooser, FILE_CHOOSER_REQUEST);
                } catch (ActivityNotFoundException e) {
                    filePathCallback = null;
                    Toast.makeText(WebActivity.this, "没有可用的文件选择器", Toast.LENGTH_SHORT).show();
                    return false;
                }
                return true;
            }
        });

        webView.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String userAgent,
                                                  String contentDisposition, String mimeType,
                                                  long contentLength) {
                download(url, userAgent, contentDisposition, mimeType);
            }
        });
    }

    private boolean handleUrl(Uri uri, boolean hasGesture) {
        String currentHost = null;
        try { currentHost = Uri.parse(currentUrl).getHost(); } catch (Exception ignored) {}
        return LinkRouter.handleWebNavigation(this, uri, hasGesture, browserMode, currentHost);
    }

    /**
     * Download entry (main WebView, popup WebView, link router).
     * Everything goes through the in-app download manager: list,
     * progress, pause/resume, retry, APK install prompt. blob:
     * links are fetched inside the page (only the page can read
     * them) and handed over as bytes; data: is decoded natively.
     */
    public void download(final String url, String userAgent,
                         String contentDisposition, String mimeType) {
        if (url == null || url.length() == 0) return;
        if (url.startsWith("blob:")) {
            downloadBlob(url, contentDisposition, mimeType);
            return;
        }
        requestNotificationPermission();
        Downloads d = Downloads.get(this);
        int r = d.enqueue(url, userAgent, contentDisposition, mimeType,
                currentUrl, false);
        if (r == Downloads.ENQ_ALREADY_ACTIVE) {
            Toast.makeText(this, Downloads.t(this, Downloads.S_ALREADY),
                    Toast.LENGTH_SHORT).show();
            startActivity(new Intent(this, DownloadsActivity.class));
        } else if (r == Downloads.ENQ_ALREADY_DONE) {
            final String ua = userAgent, cd = contentDisposition, mt = mimeType;
            new AlertDialog.Builder(this)
                    .setMessage(Downloads.t(this, Downloads.S_ALREADY_DONE))
                    .setPositiveButton(Downloads.t(this, Downloads.S_VIEW),
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dlg, int w) {
                                    startActivity(new Intent(WebActivity.this,
                                            DownloadsActivity.class));
                                }
                            })
                    .setNeutralButton(Downloads.t(this, Downloads.S_DOWNLOAD_AGAIN),
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface dlg, int w) {
                                    Downloads.get(WebActivity.this)
                                            .enqueue(url, ua, cd, mt, currentUrl, true);
                                    Toast.makeText(WebActivity.this,
                                            Downloads.t(WebActivity.this, Downloads.S_STARTED),
                                            Toast.LENGTH_SHORT).show();
                                }
                            })
                    .setNegativeButton(Downloads.t(this, Downloads.S_CANCEL), null)
                    .show();
        } else {
            Toast.makeText(this, Downloads.t(this, Downloads.S_STARTED)
                    + " · " + d.storageLabel(), Toast.LENGTH_SHORT).show();
        }
    }

    /** Issue a single-use MLFBlob token (256-bit, 60s) for one download. */
    private String issueBlobNonce(String name) {
        byte[] raw = new byte[32];
        StringBuilder sb = new StringBuilder(64);
        synchronized (blobNonces) {
            pruneBlobNoncesLocked();
            String token;
            do {
                blobRandom.nextBytes(raw);
                sb.setLength(0);
                for (byte b : raw) sb.append(String.format("%02x", b & 0xff));
                token = sb.toString();
            } while (blobNonces.containsKey(token));
            blobNonces.put(token, new BlobNonce(name, currentUrl,
                    System.currentTimeMillis() + BLOB_NONCE_TTL_MS));
            return token;
        }
    }

    /**
     * Validate and immediately consume a token. Returns the nonce only
     * for a known, unexpired, first use; null otherwise (unknown /
     * expired / replayed), and the caller must drop the call silently:
     * no toast, no downloads page, no file.
     */
    private BlobNonce consumeBlobNonce(String token) {
        if (token == null || token.length() == 0) return null;
        synchronized (blobNonces) {
            pruneBlobNoncesLocked();
            BlobNonce nonce = blobNonces.remove(token);
            if (nonce == null
                    || System.currentTimeMillis() > nonce.expiresAt) {
                return null;
            }
            return nonce;
        }
    }

    /** Caller must hold the blobNonces lock. */
    private void pruneBlobNoncesLocked() {
        long now = System.currentTimeMillis();
        java.util.Iterator<java.util.Map.Entry<String, BlobNonce>> it =
                blobNonces.entrySet().iterator();
        while (it.hasNext()) {
            if (now > it.next().getValue().expiresAt) it.remove();
        }
    }

    /** Same-kind blob toasts within 2s merge into one. UI thread only. */
    private void blobToast(int kind, int duration) {
        long now = System.currentTimeMillis();
        if (kind == lastBlobToastKind
                && now - lastBlobToastAt < BLOB_UI_THROTTLE_MS) return;
        lastBlobToastKind = kind;
        lastBlobToastAt = now;
        Toast.makeText(this, Downloads.t(this, kind), duration).show();
    }

    /** Open the downloads page at most once per 2s. UI thread only. */
    private void openDownloadsThrottled() {
        long now = System.currentTimeMillis();
        if (now - lastBlobDownloadsOpenAt < BLOB_UI_THROTTLE_MS) return;
        lastBlobDownloadsOpenAt = now;
        startActivity(new Intent(this, DownloadsActivity.class));
    }

    private void downloadBlob(final String url, String contentDisposition,
                              final String mimeType) {
        final String name = Downloads.guessName(url, contentDisposition, mimeType);
        final String token = issueBlobNonce(name);
        final String qToken = org.json.JSONObject.quote(token);
        String js = "(function(){fetch(" + org.json.JSONObject.quote(url)
                + ").then(function(r){return r.blob();}).then(function(b){"
                + "if(b.size>" + (96 * 1024 * 1024) + "){MLFBlob.tooBig("
                + qToken + ");return;}"
                + "var fr=new FileReader();fr.onload=function(){"
                + "var s=String(fr.result);var i=s.indexOf(',');"
                + "MLFBlob.save(" + qToken + ","
                + org.json.JSONObject.quote(name)
                + ",b.type||'',s.substring(i+1));};"
                + "fr.onerror=function(){MLFBlob.failed(" + qToken + ");};"
                + "fr.readAsDataURL(b);}).catch(function(){MLFBlob.failed("
                + qToken + ");});})()";
        if (webView != null) {
            webView.evaluateJavascript(js, null);
        } else {
            consumeBlobNonce(token);
        }
    }

    /**
     * Receives blob: payloads fetched inside the page. Every method
     * requires the one-time token downloadBlob() issued; calls without
     * a valid token (page script invoking the bridge on its own) are
     * silently dropped. The filename is the native expected name from
     * the nonce, never the JS-supplied one.
     */
    public class MLFBlobBridge {
        @android.webkit.JavascriptInterface
        public void save(final String token, final String name,
                         final String mime, final String b64) {
            final BlobNonce nonce = consumeBlobNonce(token);
            if (nonce == null) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        if (b64 == null) {
                            blobToast(Downloads.S_FAILED_ST, Toast.LENGTH_LONG);
                            openDownloadsThrottled();
                            return;
                        }
                        if (b64.length() > BLOB_MAX_B64_LEN) {
                            blobToast(Downloads.S_TOO_BIG, Toast.LENGTH_LONG);
                            return;
                        }
                        byte[] data = android.util.Base64.decode(b64,
                                android.util.Base64.DEFAULT);
                        if (Downloads.blobTooBig(data.length)) {
                            blobToast(Downloads.S_TOO_BIG, Toast.LENGTH_LONG);
                            return;
                        }
                        Downloads.get(WebActivity.this)
                                .enqueueBytes(nonce.name, mime, data,
                                        nonce.srcUrl);
                        blobToast(Downloads.S_DONE_ST, Toast.LENGTH_SHORT);
                    } catch (Exception e) {
                        blobToast(Downloads.S_FAILED_ST, Toast.LENGTH_LONG);
                        openDownloadsThrottled();
                    }
                }
            });
        }
        @android.webkit.JavascriptInterface
        public void tooBig(final String token) {
            if (consumeBlobNonce(token) == null) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    blobToast(Downloads.S_TOO_BIG, Toast.LENGTH_LONG);
                }
            });
        }
        @android.webkit.JavascriptInterface
        public void failed(final String token) {
            if (consumeBlobNonce(token) == null) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    blobToast(Downloads.S_FAILED_ST, Toast.LENGTH_LONG);
                    openDownloadsThrottled();
                }
            });
        }
    }

    private void requestNotificationPermission() {
        try {
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                            != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(
                        new String[]{"android.permission.POST_NOTIFICATIONS"}, 1003);
            }
        } catch (Exception ignored) {}
    }

    /** Static helper for native screens: download an .apk / file URL. */
    public static void downloadUrl(Context ctx, String url) {
        Downloads d = Downloads.get(ctx);
        int r = d.enqueue(url, null, null,
                LinkRouter.isApkUrl(url)
                        ? "application/vnd.android.package-archive" : null,
                null, false);
        if (r == Downloads.ENQ_ALREADY_ACTIVE) {
            Toast.makeText(ctx, Downloads.t(ctx, Downloads.S_ALREADY),
                    Toast.LENGTH_SHORT).show();
        } else if (r == Downloads.ENQ_ALREADY_DONE) {
            Toast.makeText(ctx, Downloads.t(ctx, Downloads.S_ALREADY_DONE),
                    Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(ctx, Downloads.t(ctx, Downloads.S_STARTED)
                    + " · " + d.storageLabel(), Toast.LENGTH_SHORT).show();
        }
        d.openList(ctx);
    }

    private String pendingAskText;

    /**
     * Ask-bot fallback: put the prepared prompt into the composer
     * (best-effort DOM fill, never auto-send). The same text is on
     * the clipboard, so a miss here is one paste away.
     */
    private void maybePrefillAskText() {
        if (pendingAskText == null || webView == null) return;
        final String text = pendingAskText;
        pendingAskText = null;
        String js = "(function(){var t=" + org.json.JSONObject.quote(text) + ";"
                + "var el=document.querySelector('textarea')"
                + "||document.querySelector('[contenteditable=\"true\"]');"
                + "if(!el)return 'none';el.focus();"
                + "if(el.tagName==='TEXTAREA'||el.tagName==='INPUT'){"
                + "var s=Object.getOwnPropertyDescriptor("
                + "Object.getPrototypeOf(el),'value');"
                + "if(s&&s.set)s.set.call(el,t);else el.value=t;"
                + "}else{el.textContent=t;}"
                + "el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "return 'ok';})()";
        webView.evaluateJavascript(js, null);
    }

    /**
     * Smoothness settings (2.0.4). Hardware layer + offscreen
     * pre-raster so scroll/drawer animation composites on the GPU
     * and off-screen content is rasterised before it slides in;
     * renderer kept IMPORTANT even when not visible so returning
     * to the app does not pay a renderer restart/repaint (cost:
     * more memory held while backgrounded). No overscroll glow,
     * no scrollbars, no pinch zoom: the page is an app UI, and
     * zoom gestures fighting the drawer/composer is exactly the
     * linkage jank being fixed. Safe Browsing off for speed:
     * note the built-in browser panel loses Google Safe Browsing
     * warnings on external links.
     */
    private void configureWebView(WebView v) {
        // 2.0.23: no forced LAYER_TYPE_HARDWARE. The window is
        // already hardware-accelerated; forcing a layer made
        // accessibility/screenshot capture return black frames
        // on some OEM builds while the eye saw a normal page.
        v.setOverScrollMode(View.OVER_SCROLL_NEVER);
        v.setVerticalScrollBarEnabled(false);
        v.setHorizontalScrollBarEnabled(false);
        v.setScrollbarFadingEnabled(true);
        v.setFocusable(true);
        v.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true);
        }
        WebSettings s = v.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        // File/content access stays as before; file-origin pages
        // still cannot reach other files or the network.
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setLoadsImagesAutomatically(true);
        s.setBlockNetworkImage(false);
        v.setNetworkAvailable(true);
        // LOAD_DEFAULT honours the site's cache headers, so fresh
        // web assets arrive without a stale shell cache.
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        v.setInitialScale(0);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setDefaultTextEncodingName("UTF-8");
        // minSdk 24, so API 23+ offscreen pre-raster is always there.
        // 2.0.23: pre-raster held extra offscreen tiles in
        // background, raising MyOS reclaim odds; recovery above
        // is the safety net instead.
        s.setOffscreenPreRaster(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            s.setSafeBrowsingEnabled(false);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }
        // Default WebView UA, never overridden: it contains "wv",
        // which the Cloudflare login-challenge rule exempts, and a
        // stock UA is what Turnstile is tested against.
        // Exception: WhatsApp Web is a built-in comm app. With a
        // mobile UA it serves an app-download page instead of the
        // linked-device login; a desktop UA gets the real client
        // (link by phone-number code on the same phone, no need to
        // scan your own screen). Cookies/DOM storage persist, so
        // the linked session survives restarts. Zoom on: the
        // desktop layout is wide on a phone.
        try {
            String host = homeUrl == null ? "" : Uri.parse(homeUrl).getHost();
            if ("web.whatsapp.com".equals(host)) {
                s.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/131.0.0.0 Safari/537.36");
                s.setSupportZoom(true);
                s.setBuiltInZoomControls(true);
                s.setDisplayZoomControls(false);
            }
        } catch (Exception ignored) {}
    }

    // ---------------- lifecycle ----------------

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null) {
            String ask = intent.getStringExtra(EXTRA_ASK_TEXT);
            if (ask != null && ask.length() > 0) {
                pendingAskText = ask;
                maybePrefillAskText();
                return;
            }
        }
        if (intent != null && intent.getBooleanExtra("open_proxy_settings", false)) {
            startActivity(new Intent(this, ProxySettingsActivity.class));
            return;
        }
        String url = intent == null ? null : intent.getStringExtra(EXTRA_URL);
        if (url != null && url.length() > 0 && webView != null) {
            homeUrl = url;
            currentUrl = url;
            webView.loadUrl(url);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (updateChecker != null) updateChecker.onActivityResult(requestCode);
        if (requestCode != FILE_CHOOSER_REQUEST || filePathCallback == null) return;
        Uri[] results = null;
        if (resultCode == Activity.RESULT_OK) {
            if (data != null && data.getData() != null) results = new Uri[]{data.getData()};
            else if (cameraPhotoUri != null) results = new Uri[]{cameraPhotoUri};
        }
        filePathCallback.onReceiveValue(results);
        filePathCallback = null;
        cameraPhotoUri = null;
    }

    /**
     * Voice/camera permission flow (2.0.9). Triggered only by the
     * page asking (user tapped the mic/camera in the web UI);
     * never on launch. Order: our explanation sheet first (what
     * the microphone is for, only while speaking, declining is
     * fine), then the Android system dialog. External sites get
     * the sheet naming the host even when the system permission
     * is already granted, so a random page in the built-in
     * browser can never silently take the mic.
     */
    private void handlePermissionRequest(
            final android.webkit.PermissionRequest request) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.LOLLIPOP) {
            request.deny();
            return;
        }
        if (pendingPermissionRequest != null) { request.deny(); return; }
        boolean wantsMic = false, wantsCam = false;
        final java.util.List<String> grantable = new java.util.ArrayList<String>();
        for (String r : request.getResources()) {
            if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                wantsMic = true; grantable.add(r);
            } else if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                wantsCam = true; grantable.add(r);
            }
            // Anything else (MIDI, protected media, ...) is not
            // granted: voice/camera are the only web captures
            // this app supports.
        }
        if (!wantsMic && !wantsCam) { request.deny(); return; }
        final int kind = wantsMic && wantsCam ? PermissionSheet.KIND_BOTH
                : wantsMic ? PermissionSheet.KIND_MIC : PermissionSheet.KIND_CAMERA;
        final java.util.List<String> needed = new java.util.ArrayList<String>();
        if (wantsCam && checkSelfPermission(Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.CAMERA);
        }
        if (wantsMic && checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO);
        }
        String host = null;
        try { host = request.getOrigin().getHost(); } catch (Exception ignored) {}
        final boolean ownPage = host == null || LinkRouter.isBotsworkHost(host);
        if (needed.isEmpty() && ownPage) {
            request.grant(grantable.toArray(new String[0]));
            return;
        }
        pendingPermissionRequest = request;
        pendingPermissionKind = kind;
        pendingNeededPermissions = needed.toArray(new String[0]);
        final String sheetHost = ownPage ? null : host;
        final boolean systemNext = !needed.isEmpty();
        // Show the sheet in the language the web UI is using;
        // fall back to the device language if the page does not
        // answer quickly.
        final boolean[] shown = {false};
        final Runnable show = new Runnable() {
            @Override public void run() {
                if (shown[0] || pendingPermissionRequest != request) return;
                shown[0] = true;
                permissionSheet = PermissionSheet.showExplanation(
                        WebActivity.this, ui, pendingPermissionLang, kind,
                        sheetHost, systemNext,
                        new PermissionSheet.Callback() {
                            @Override public void onContinue() {
                                permissionSheet = null;
                                if (pendingNeededPermissions.length == 0) {
                                    android.webkit.PermissionRequest req =
                                            pendingPermissionRequest;
                                    pendingPermissionRequest = null;
                                    if (req != null) {
                                        req.grant(grantable.toArray(new String[0]));
                                    }
                                } else {
                                    // Only now, after the explanation
                                    // and the user's tap, does the
                                    // Android system dialog appear.
                                    requestPermissions(pendingNeededPermissions,
                                            CAMERA_MIC_PERMISSION_REQUEST);
                                }
                            }
                            @Override public void onDecline() {
                                permissionSheet = null;
                                android.webkit.PermissionRequest req =
                                        pendingPermissionRequest;
                                pendingPermissionRequest = null;
                                if (req != null) req.deny();
                            }
                        });
            }
        };
        pendingPermissionLang = PermissionSheet.normalizeLang(null);
        if (webView != null) {
            try {
                webView.evaluateJavascript(
                        "(document.documentElement.lang||navigator.language||'')",
                        new ValueCallback<String>() {
                            @Override public void onReceiveValue(String value) {
                                pendingPermissionLang =
                                        PermissionSheet.normalizeLang(value);
                                show.run();
                            }
                        });
                uiHandler.postDelayed(show, 600);
            } catch (Exception e) {
                show.run();
            }
        } else {
            show.run();
        }
    }

    /**
     * Rebuild the main WebView after its renderer died. Bounded:
     * more than 3 deaths in a minute lands on the error page with
     * escapes instead of a rebuild loop.
     */
    private void recoverFromRenderGone(final WebView dead) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (isFinishing() || webFrame == null) return;
                long now = System.currentTimeMillis();
                if (now - renderGoneWindowStart > 60000L) {
                    renderGoneWindowStart = now;
                    renderGoneCount = 0;
                }
                renderGoneCount++;
                String url = currentUrl != null && currentUrl.length() > 0
                        ? currentUrl : homeUrl;
                try {
                    if (dead != null) {
                        ViewGroup parent = (ViewGroup) dead.getParent();
                        if (parent != null) parent.removeView(dead);
                        dead.removeAllViews();
                        dead.destroy();
                    }
                } catch (Exception ignored) {}
                if (renderGoneCount > 3) {
                    webView = null;
                    showLoadError("页面渲染进程反复被系统回收，请关闭后台占用后重试。");
                    return;
                }
                webView = new WebView(WebActivity.this);
                webView.setBackgroundColor(ui.bg);
                webFrame.addView(webView, 0, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                if (extSpaceAction != null && extSpaceAction.active()) {
                    extSpaceAction = new ExtSpaceAction(WebActivity.this,
                            webView,
                            getIntent().getStringExtra(EXTRA_EXT_APP),
                            getIntent().getStringExtra(EXTRA_EXT_ACTION));
                }
                setupWebView();
                injectSessionCookie(WebActivity.this);
                firstLoadDone = false;
                pageStarted = false;
                showLoading();
                scheduleLoadTimeout(true);
                final String target = url;
                ProxyManager.apply(WebActivity.this,
                        new ProxyManager.Callback() {
                    @Override public void onDone(boolean ok, String message) {
                        if (webView != null) webView.loadUrl(target);
                    }
                });
            }
        });
    }

    /* Location (2.0.23): only BotWork pages may ask, and only
       after the Android runtime grant. External pages in the
       built-in browser are denied here, never silently located. */
    private void handleGeolocationPrompt(
            String origin,
            android.webkit.GeolocationPermissions.Callback callback) {
        String host = null;
        try { host = Uri.parse(origin).getHost(); } catch (Exception ignored) {}
        if (host == null || !LinkRouter.isBotsworkHost(host)) {
            callback.invoke(origin, false, false);
            return;
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            callback.invoke(origin, true, false);
            return;
        }
        if (pendingGeoCallback != null) {
            callback.invoke(origin, false, false);
            return;
        }
        pendingGeoCallback = callback;
        pendingGeoOrigin = origin;
        requestPermissions(new String[]{
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION}, 1004);
    }

    private void handlePermissionRequestCanceled(
            android.webkit.PermissionRequest request) {
        if (pendingPermissionRequest == request) {
            pendingPermissionRequest = null;
            if (permissionSheet != null) {
                try { permissionSheet.dismiss(); } catch (Exception ignored) {}
                permissionSheet = null;
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == 1004) {
            android.webkit.GeolocationPermissions.Callback cb = pendingGeoCallback;
            String origin = pendingGeoOrigin;
            pendingGeoCallback = null;
            pendingGeoOrigin = null;
            boolean ok = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
            if (cb != null) cb.invoke(origin, ok, false);
            return;
        }
        if (requestCode != CAMERA_MIC_PERMISSION_REQUEST) return;
        if (pendingPermissionRequest == null) {
            // Retry from the denied sheet: no web request is
            // waiting any more, just confirm so the user knows
            // to tap the mic again.
            boolean allGranted = grantResults.length > 0;
            for (int g : grantResults) {
                if (g != PackageManager.PERMISSION_GRANTED) allGranted = false;
            }
            if (allGranted) {
                Toast.makeText(this,
                        PermissionSheet.grantedToast(pendingPermissionLang),
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        android.webkit.PermissionRequest req = pendingPermissionRequest;
        pendingPermissionRequest = null;
        boolean ok = true;
        java.util.List<String> grantable = new java.util.ArrayList<String>();
        for (String r : req.getResources()) {
            if (android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                grantable.add(r);
                if (checkSelfPermission(Manifest.permission.CAMERA)
                        != PackageManager.PERMISSION_GRANTED) ok = false;
            }
            if (android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                grantable.add(r);
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                        != PackageManager.PERMISSION_GRANTED) ok = false;
            }
        }
        if (ok) {
            req.grant(grantable.toArray(new String[0]));
            return;
        }
        req.deny();
        // Denied: explain how to turn it on instead of leaving
        // the mic button silently dead. While Android still
        // allows asking again, offer a retry; the web request
        // itself is already denied, so after enabling the user
        // taps the mic again.
        boolean canRetry = false;
        if (pendingNeededPermissions != null) {
            for (String perm : pendingNeededPermissions) {
                if (shouldShowRequestPermissionRationale(perm)) canRetry = true;
            }
        }
        final String[] retryPerms = pendingNeededPermissions;
        permissionSheet = PermissionSheet.showDenied(this, ui,
                pendingPermissionLang, pendingPermissionKind, canRetry,
                new Runnable() {
                    @Override public void run() {
                        permissionSheet = null;
                        if (retryPerms != null && retryPerms.length > 0) {
                            requestPermissions(retryPerms,
                                    CAMERA_MIC_PERMISSION_REQUEST);
                        }
                    }
                });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!webInitDone) return; // lock/splash/login decision pending
        // Bubble hides while Life itself (main) or the floating
        // card is in front; it returns when the user leaves.
        if (floatingMode) FloatingBubbleService.setCardOpen(true);
        else if (mainMode) FloatingBubbleService.setMainForeground(true);
        // Keep the page alive across backgrounding: timers are
        // never paused (streaming chat keeps running, return is
        // instant), we only re-assert resume here. No reload on
        // resume unless the proxy config actually changed below.
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
        String sig = ProxyManager.configSignature(this);
        if (!sig.equals(lastProxySignature)) {
            lastProxySignature = sig;
            ProxyManager.apply(this, new ProxyManager.Callback() {
                @Override public void onDone(boolean ok, String message) {
                    Toast.makeText(WebActivity.this, message, Toast.LENGTH_SHORT).show();
                    if (webView != null) webView.reload();
                }
            });
        }
        if (mainMode && !floatingMode) {
            maybeBiometricRelock();
            SessionRefresher.maybeRefreshOnResume(this,
                    new SessionRefresher.Callback() {
                @Override public void onResult(int outcome) {
                    if (outcome == SessionRefresher.AUTH_DEAD
                            && !isFinishing()) {
                        Toast.makeText(WebActivity.this,
                                AuthStrings.t(WebActivity.this,
                                        AuthStrings.SESSION_EXPIRED),
                                Toast.LENGTH_LONG).show();
                        clearWebSessionData(WebActivity.this);
                        goLogin(false);
                    }
                }
            });
        }
    }

    /**
     * Foreground return after the relock timeout: prompt again.
     * Failure/cancel goes to password login with the session
     * kept (never cleared, account never locked).
     */
    private void maybeBiometricRelock() {
        if (relockPromptShowing || isFinishing()) return;
        if (!SessionStore.isLoggedIn(this)) return;
        if (!BiometricGate.shouldPrompt(this)) return;
        int avail = BiometricGate.availability(this);
        if (avail != BiometricGate.AVAILABLE) {
            Toast.makeText(this,
                    BiometricGate.unavailableText(this, avail),
                    Toast.LENGTH_LONG).show();
            goLogin(true);
            return;
        }
        relockPromptShowing = true;
        BiometricGate.prompt(this,
                AuthStrings.t(this, AuthStrings.BIO_SUB),
                new BiometricGate.Callback() {
            @Override public void onSuccess() {
                relockPromptShowing = false;
            }
            @Override public void onFallback(String message) {
                relockPromptShowing = false;
                if (message != null && message.length() > 0) {
                    Toast.makeText(WebActivity.this, message,
                            Toast.LENGTH_LONG).show();
                }
                goLogin(true);
            }
        });
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (!webInitDone) return;
        if (mainMode) FloatingBubbleService.setMainForeground(false);
        // No webView.onPause()/pauseTimers(): pausing on every
        // transient pause (file chooser, permission dialog) is
        // what made returning feel like a reload. Just persist
        // cookies (flush is async) and the live session.
        syncSessionCookieBack(false);
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!webInitDone) return;
        if (floatingMode) FloatingBubbleService.setCardOpen(false);
        if (mainMode && !floatingMode) BiometricGate.noteBackground();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!webInitDone) return;
        // Only worth saving once a real page exists; restoring an
        // empty state would suppress the initial load.
        if (webView != null && firstLoadDone) webView.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (!webInitDone) { super.onDestroy(); return; }
        if (permissionSheet != null) {
            try { permissionSheet.dismiss(); } catch (Exception ignored) {}
            permissionSheet = null;
        }
        if (pendingPermissionRequest != null) {
            try { pendingPermissionRequest.deny(); } catch (Exception ignored) {}
            pendingPermissionRequest = null;
        }
        if (updateChecker != null) updateChecker.destroy();
        if (webView != null) {
            webView.stopLoading();
            ViewGroup parent = (ViewGroup) webView.getParent();
            if (parent != null) parent.removeView(webView);
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) webView.goBack();
        else if (mainMode) moveTaskToBack(true);
        else super.onBackPressed();
    }

    /** JS bridge for the web chat '+' drawer proxy row (botswork.me only). */
    public class MLFProxyBridge {
        private boolean isBotsworkPage() {
            try {
                return LinkRouter.isBotsworkHost(Uri.parse(currentUrl).getHost());
            } catch (Exception e) { return false; }
        }

        @android.webkit.JavascriptInterface
        public void openProxySettings() {
            if (!isBotsworkPage()) {
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        Toast.makeText(WebActivity.this,
                                "代理设置只能在 BotWork 页面打开", Toast.LENGTH_LONG).show();
                    }
                });
                return;
            }
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        startActivity(new Intent(WebActivity.this, ProxySettingsActivity.class));
                    } catch (Exception e) {
                        Toast.makeText(WebActivity.this, "代理设置打开失败，请重试",
                                Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        // App-only settings row (web account page): current version
        // + manual update check. Only on botswork pages; plain web
        // has no bridge, so the row never renders there.
        @android.webkit.JavascriptInterface
        public String getAppVersion() {
            try {
                if (!isBotsworkPage()) return "";
                return new UpdateChecker(WebActivity.this).installedVersionName();
            } catch (Exception e) { return ""; }
        }

        @android.webkit.JavascriptInterface
        public void checkForUpdate() {
            if (!isBotsworkPage()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        if (updateChecker == null) {
                            updateChecker = new UpdateChecker(WebActivity.this);
                        }
                        Toast.makeText(WebActivity.this, "正在检查更新…",
                                Toast.LENGTH_SHORT).show();
                        updateChecker.check(true);
                    } catch (Exception e) {
                        Toast.makeText(WebActivity.this,
                                "检查更新失败，请稍后再试", Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        // In-chat browser escape hatch: sites that forbid framing
        // (X-Frame-Options / CSP frame-ancestors, e.g. chat.z.ai)
        // are reopened top-level in the native browser panel, which
        // is a real top-level WebView and not subject to frame rules.
        // BotWork pages only; http/https only.
        @android.webkit.JavascriptInterface
        public boolean openInternalBrowser(final String url) {
            if (!isBotsworkPage() || url == null) return false;
            final String u = url.trim();
            if (!u.toLowerCase(java.util.Locale.US).startsWith("http://")
                    && !u.toLowerCase(java.util.Locale.US).startsWith("https://")) return false;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try { LinkRouter.openInApp(WebActivity.this, u, ""); }
                    catch (Exception e) {
                        Toast.makeText(WebActivity.this,
                                "内置浏览器打开失败，请重试", Toast.LENGTH_LONG).show();
                    }
                }
            });
            return true;
        }

        @android.webkit.JavascriptInterface
        public void openDownloads() {
            if (!isBotsworkPage()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        startActivity(new Intent(WebActivity.this,
                                DownloadsActivity.class));
                    } catch (Exception ignored) {}
                }
            });
        }

        @android.webkit.JavascriptInterface
        public int getActiveDownloadCount() {
            try {
                if (!isBotsworkPage()) return 0;
                return Downloads.get(WebActivity.this).activeCount();
            } catch (Exception e) { return 0; }
        }

        // Permission status rows (2.0.23): Android is the source
        // of truth, WebView permissions.query often cannot answer.
        // BotWork pages only; names are an allowlist, never a raw
        // permission string from the page.
        @android.webkit.JavascriptInterface
        public String getPermissionState(String name) {
            try {
                if (!isBotsworkPage() || name == null) return "unknown";
                String perm = null;
                if ("microphone".equals(name)) perm = Manifest.permission.RECORD_AUDIO;
                else if ("camera".equals(name)) perm = Manifest.permission.CAMERA;
                else if ("notifications".equals(name)) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        perm = "android.permission.POST_NOTIFICATIONS";
                    } else {
                        android.app.NotificationManager nm =
                                (android.app.NotificationManager) getSystemService(
                                        Context.NOTIFICATION_SERVICE);
                        return nm != null && nm.areNotificationsEnabled()
                                ? "granted" : "denied";
                    }
                } else if ("geolocation".equals(name)) {
                    return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED
                            || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                            == PackageManager.PERMISSION_GRANTED
                            ? "granted" : "prompt";
                } else return "unknown";
                return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
                        ? "granted" : "prompt";
            } catch (Exception e) { return "unknown"; }
        }

        @android.webkit.JavascriptInterface
        public void openAppSettings() {
            if (!isBotsworkPage()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    try {
                        Intent i = new Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(WebActivity.this,
                                "系统设置打开失败，请在手机设置里打开 Life",
                                Toast.LENGTH_LONG).show();
                    }
                }
            });
        }

        // Floating true signal (2.0.23): the web frontend is the
        // only side that knows a run is actually executing or an
        // approval is waiting. It reports here (heartbeat while
        // running); the bubble dot/badge show only on this real
        // signal, never as a presence decoration.
        @android.webkit.JavascriptInterface
        public void setAssistantState(final boolean running,
                                      final int approvals) {
            if (!isBotsworkPage()) return;
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    FloatingAssistant.setAssistantState(
                            WebActivity.this, running, approvals);
                }
            });
        }

        @android.webkit.JavascriptInterface
        public String getProxyStatus() {
            try {
                if (!isBotsworkPage()) return "";
                return ProxyManager.statusText(WebActivity.this);
            } catch (Exception e) { return ""; }
        }
    }

    // Referenced to keep the File import honest for future cache use.
    @SuppressWarnings("unused")
    private File cacheDirFile() { return getCacheDir(); }
}
