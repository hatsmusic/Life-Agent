package me.botswork.cloudspace;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.CookieManager;
import android.webkit.DownloadListener;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/** In-app browser: links open here by default; external browser is an explicit option. */
public class BrowserActivity extends Activity {
    public static final String EXTRA_URL = "url";

    private WebView web;
    private EditText address;
    private ProgressBar progress;
    private IconButton backBtn, fwdBtn;
    private boolean dark;
    private int bg, bar, line, text, sub;
    private long lastDownloadId = -1;
    private String lastDownloadName = "";

    private final BroadcastReceiver downloadReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            long id = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id != lastDownloadId) return;
            boolean apk = lastDownloadName.toLowerCase(Locale.US).endsWith(".apk");
            new AlertDialog.Builder(BrowserActivity.this)
                .setTitle("下载完成")
                .setMessage(apk
                    ? lastDownloadName + " 已下载到下载文件夹。回到云空间，点对应项的「导入到云空间」，选择刚下载的文件即可。"
                    : lastDownloadName + " 已下载到下载文件夹。")
                .setPositiveButton(apk ? "回到云空间" : "知道了", (d, w) -> { if (apk) finish(); })
                .setNegativeButton("留在此页", null)
                .show();
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = night == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xFF0E0E0E : 0xFFF3F3F3;
        bar = dark ? 0xFF1B1B1B : 0xFFFFFFFF;
        line = dark ? 0xFF2A2A2A : 0xFFE2E2E2;
        text = dark ? 0xFFF2F2F2 : 0xFF161616;
        sub = dark ? 0xFF9A9A9A : 0xFF6B6B6B;
        buildUi();
        registerReceiver(downloadReceiver, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
        String url = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_URL);
        if (saved != null && web.restoreState(saved) != null) { /* restored */ }
        else if (url != null) web.loadUrl(url);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (web != null) web.saveState(out);
    }

    @Override protected void onDestroy() {
        try { unregisterReceiver(downloadReceiver); } catch (Exception ignored) {}
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(bar);
        toolbar.setPadding(dp(4), dp(6), dp(4), dp(6));

        backBtn = new IconButton(this, IconButton.BACK);
        backBtn.setContentDescription("后退");
        backBtn.setOnClickListener(v -> { if (web.canGoBack()) web.goBack(); });
        fwdBtn = new IconButton(this, IconButton.FORWARD);
        fwdBtn.setContentDescription("前进");
        fwdBtn.setOnClickListener(v -> { if (web.canGoForward()) web.goForward(); });
        IconButton refresh = new IconButton(this, IconButton.REFRESH);
        refresh.setContentDescription("刷新");
        refresh.setOnClickListener(v -> web.reload());

        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(13);
        address.setTextColor(text);
        address.setHintTextColor(sub);
        address.setHint("输入网址");
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(dark ? 0xFF262626 : 0xFFECECEC);
        pill.setCornerRadius(dp(18));
        address.setBackground(pill);
        address.setPadding(dp(14), dp(8), dp(14), dp(8));
        address.setImeOptions(EditorInfo.IME_ACTION_GO);
        address.setOnEditorActionListener((v, actionId, ev) -> {
            String s = address.getText().toString().trim();
            if (s.isEmpty()) return true;
            if (!s.contains("://")) s = "https://" + s;
            web.loadUrl(s);
            address.clearFocus();
            return true;
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(0, -2, 1f);
        alp.setMargins(dp(4), 0, dp(4), 0);
        address.setLayoutParams(alp);

        IconButton close = new IconButton(this, IconButton.CLOSE);
        close.setContentDescription("关闭");
        close.setOnClickListener(v -> finish());
        IconButton more = new IconButton(this, IconButton.MORE);
        more.setContentDescription("更多");
        more.setOnClickListener(this::showOverflow);

        toolbar.addView(backBtn); toolbar.addView(fwdBtn); toolbar.addView(refresh);
        toolbar.addView(address); toolbar.addView(more); toolbar.addView(close);
        root.addView(toolbar);

        View divider = new View(this);
        divider.setBackgroundColor(line);
        divider.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
        root.addView(divider);

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        progress.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(3)));
        root.addView(progress);

        web = new WebView(this);
        web.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        if (Build.VERSION.SDK_INT >= 21) s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) cm.setAcceptThirdPartyCookies(web, true);

        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                return handleNavigation(req.getUrl().toString());
            }
            @SuppressWarnings("deprecation")
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleNavigation(url);
            }
            @Override public void onPageFinished(WebView view, String url) {
                updateChrome(url);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest req, WebResourceError err) {
                if (req.isForMainFrame()) showError(req.getUrl().toString());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
                updateChrome(view.getUrl());
            }
            @Override public void onReceivedTitle(WebView view, String title) { updateChrome(view.getUrl()); }
        });
        web.setDownloadListener(new DownloadListener() {
            @Override public void onDownloadStart(String url, String ua, String disposition,
                                                  String mime, long length) {
                startDownload(url, ua, disposition, mime);
            }
        });
        root.addView(web);
        setContentView(root);
        updateChrome(null);
    }

    private void updateChrome(String url) {
        if (url != null && !address.hasFocus()) address.setText(url);
        backBtn.setEnabledState(web != null && web.canGoBack());
        fwdBtn.setEnabledState(web != null && web.canGoForward());
    }

    /** Returns true if handled outside WebView. http/https stay in-app. */
    private boolean handleNavigation(String url) {
        if (url == null) return true;
        String lower = url.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            String path = Uri.parse(url).getPath();
            if (path != null && path.toLowerCase(Locale.US).endsWith(".apk")) {
                startDownload(url, web.getSettings().getUserAgentString(), null,
                        "application/vnd.android.package-archive");
                return true;
            }
            return false; // stay in built-in browser
        }
        if (lower.startsWith("tel:") || lower.startsWith("mailto:") || lower.startsWith("sms:")
                || lower.startsWith("smsto:") || lower.startsWith("geo:")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (Exception e) { toast("这台手机没有能打开这个链接的应用"); }
            return true;
        }
        if (lower.startsWith("intent://")) {
            try {
                Intent i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                String fallback = i.getStringExtra("browser_fallback_url");
                try { startActivity(i); }
                catch (Exception e) {
                    if (fallback != null) web.loadUrl(fallback);
                    else toast("这台手机没有能打开这个链接的应用");
                }
            } catch (Exception e) { toast("这个链接打不开"); }
            return true;
        }
        if (lower.startsWith("about:") || lower.startsWith("data:") || lower.startsWith("blob:")) return false;
        // Unknown scheme: friendly prompt, never silently jump out.
        new AlertDialog.Builder(this)
            .setTitle("这个链接需要在其他应用打开")
            .setMessage(url)
            .setPositiveButton("去打开", (d, w) -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { toast("这台手机没有能打开这个链接的应用"); }
            })
            .setNegativeButton("取消", null)
            .show();
        return true;
    }

    private void startDownload(String url, String ua, String disposition, String mime) {
        try {
            String name = URLUtil.guessFileName(url, disposition, mime);
            DownloadManager.Request r = new DownloadManager.Request(Uri.parse(url));
            r.setTitle(name);
            r.setDescription("云空间下载");
            if (mime != null) r.setMimeType(mime);
            if (ua != null) r.addRequestHeader("User-Agent", ua);
            String cookies = CookieManager.getInstance().getCookie(url);
            if (cookies != null) r.addRequestHeader("Cookie", cookies);
            r.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            r.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            lastDownloadId = dm.enqueue(r);
            lastDownloadName = name;
            toast("开始下载 " + name + "，下载完回云空间点导入");
        } catch (Exception e) {
            toast("下载没能开始，可以点右上角更多，用外部浏览器打开");
        }
    }

    private void showOverflow(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, "用外部浏览器打开");
        menu.getMenu().add(0, 2, 1, "复制链接");
        menu.getMenu().add(0, 3, 2, "刷新");
        menu.setOnMenuItemClickListener(item -> {
            String url = web.getUrl();
            if (item.getItemId() == 1) openExternal(url);
            else if (item.getItemId() == 2) copyLink(url);
            else if (item.getItemId() == 3) web.reload();
            return true;
        });
        menu.show();
    }

    private void openExternal(String url) {
        if (url == null) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { toast("没有找到外部浏览器，链接已可复制"); copyLink(url); }
    }

    private void copyLink(String url) {
        if (url == null) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", url));
        toast("链接已复制");
    }

    private void showError(final String url) {
        new AlertDialog.Builder(this)
            .setTitle("页面打不开")
            .setMessage("在非自由网络下这个网站可能打不开。可以检查网络或代理后重试。")
            .setPositiveButton("重新加载", (d, w) -> web.loadUrl(url))
            .setNeutralButton("用外部浏览器打开", (d, w) -> openExternal(url))
            .setNegativeButton("取消", null)
            .show();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK && web != null && web.canGoBack()) {
            web.goBack();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    /** Self-drawn vector toolbar icon (no emoji). */
    private class IconButton extends View {
        static final int BACK = 0, FORWARD = 1, REFRESH = 2, CLOSE = 3, MORE = 4;
        private final int kind;
        private boolean enabledState = true;
        IconButton(Context c, int kind) {
            super(c);
            this.kind = kind;
            setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
            setClickable(true);
            setFocusable(true);
        }
        void setEnabledState(boolean e) { enabledState = e; invalidate(); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(enabledState ? text : sub);
            p.setStrokeWidth(dp(2));
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            float cx = getWidth() / 2f, cy = getHeight() / 2f, r = dp(8);
            Path path = new Path();
            switch (kind) {
                case BACK:
                    path.moveTo(cx + r * 0.5f, cy - r); path.lineTo(cx - r * 0.5f, cy); path.lineTo(cx + r * 0.5f, cy + r);
                    canvas.drawPath(path, p); break;
                case FORWARD:
                    path.moveTo(cx - r * 0.5f, cy - r); path.lineTo(cx + r * 0.5f, cy); path.lineTo(cx - r * 0.5f, cy + r);
                    canvas.drawPath(path, p); break;
                case REFRESH:
                    canvas.drawArc(new RectF(cx - r, cy - r, cx + r, cy + r), -60, 300, false, p);
                    path.moveTo(cx + r * 0.2f, cy - r - dp(1));
                    path.lineTo(cx + r + dp(1), cy - r + dp(1));
                    path.lineTo(cx + r * 0.4f, cy - r * 0.35f);
                    canvas.drawPath(path, p); break;
                case CLOSE:
                    canvas.drawLine(cx - r * 0.7f, cy - r * 0.7f, cx + r * 0.7f, cy + r * 0.7f, p);
                    canvas.drawLine(cx + r * 0.7f, cy - r * 0.7f, cx - r * 0.7f, cy + r * 0.7f, p); break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, cy - dp(7), dp(2), p);
                    canvas.drawCircle(cx, cy, dp(2), p);
                    canvas.drawCircle(cx, cy + dp(7), dp(2), p); break;
            }
        }
    }
}
