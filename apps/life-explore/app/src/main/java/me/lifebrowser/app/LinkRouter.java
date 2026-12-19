package me.lifebrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.0.2 link behaviour : links open in the
 * built-in browser FIRST; an external browser is only an explicit
 * option (menu / long-press), or the user's settings choice
 * 打开链接：内置浏览器（默认）/ 外部浏览器. Shared by both engines
 * (WebView + Gecko) and both editions via the life_browser prefs.
 *
 * Exceptions that still leave the app: .apk downloads, tel/mailto/
 * sms/geo/market, payment-app schemes (alipay/weixin/...), t.me when
 * Telegram is installed (long-press keeps 在内置浏览器打开), and
 * unknown schemes after a friendly prompt. The configured own
 * domain (AppConfig.OWN_DOMAIN) opens in a Life Explore tab;
 * opening it in the companion app is an explicit menu/long-press
 * option.
 */
public final class LinkRouter {

    public static final String PREF_MODE = "link_open_mode"; // internal|external
    public static final String COMPANION_PACKAGE = AppConfig.COMPANION_PACKAGE;
    private static final String[] TELEGRAM_PKGS = {
            "org.telegram.messenger", "org.telegram.messenger.web",
            "org.thunderdog.challegram", "tw.nekomimi.nekogram"};
    // Schemes that are unambiguously "hand to that app" (dialer, mail,
    // payment apps, OAuth app callbacks). Anything else unknown gets
    // a prompt first instead of a silent jump.
    private static final String[] DIRECT_SCHEMES = {
            "tel", "mailto", "sms", "smsto", "geo", "market",
            "alipay", "alipays", "weixin", "wechat", "unionpay", "uppay",
            "mqqapi", "mqq", "qqmap", "baidumap", "amapuri", "androidamap",
            "tg", "telegram", "whatsapp", "line", "intent"};

    private LinkRouter() { }

    public static boolean externalByDefault(Context c) {
        return "external".equals(c.getSharedPreferences("life_browser",
                Context.MODE_PRIVATE).getString(PREF_MODE, "internal"));
    }

    public static String host(String url) {
        try {
            String h = Uri.parse(url).getHost();
            return h == null ? null : h.toLowerCase();
        } catch (Exception e) { return null; }
    }

    public static boolean isHttp(String url) {
        if (url == null) return false;
        String u = url.toLowerCase();
        return u.startsWith("http://") || u.startsWith("https://");
    }

    public static boolean isOwnSite(String url) {
        String h = host(url);
        String own = AppConfig.OWN_DOMAIN;
        return h != null && own.length() > 0
                && (h.equals(own) || h.endsWith("." + own));
    }

    public static boolean isTelegramLink(String url) {
        String h = host(url);
        return h != null && (h.equals("t.me") || h.equals("telegram.me")
                || h.equals("telegram.dog") || h.endsWith(".t.me"));
    }

    public static boolean isApk(String url) {
        if (!isHttp(url)) return false;
        try {
            String p = Uri.parse(url).getPath();
            return p != null && p.toLowerCase().endsWith(".apk");
        } catch (Exception e) { return false; }
    }

    /** https payment/OAuth endpoints: offer external, never force it
     *  (forcing breaks return-to-app login flows). */
    public static boolean isPaymentOrOauth(String url) {
        String h = host(url);
        if (h == null) return false;
        return h.equals("mapi.alipay.com") || h.equals("openapi.alipay.com")
                || h.equals("wx.tenpay.com") || h.endsWith(".tenpay.com")
                || h.equals("accounts.google.com")
                || h.equals("appleid.apple.com")
                || h.equals("login.microsoftonline.com")
                || h.equals("graph.facebook.com")
                || h.equals("api.twitter.com") && url.contains("/oauth");
    }

    public static boolean isDirectScheme(String scheme) {
        if (scheme == null) return false;
        for (String s : DIRECT_SCHEMES) if (s.equals(scheme)) return true;
        return false;
    }

    public static boolean appInstalled(Context c, String pkg) {
        try {
            c.getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Exception e) { return false; }
    }

    public static String telegramPackage(Context c) {
        for (String p : TELEGRAM_PKGS) if (appInstalled(c, p)) return p;
        return null;
    }

    /** Explicit open-in-companion. Returns false when it is absent. */
    public static boolean openInCompanion(Context c, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage(COMPANION_PACKAGE);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            Toast.makeText(c, "还没装 " + AppConfig.COMPANION_NAME + "，已留在内置浏览器", Toast.LENGTH_LONG).show();
            return false;
        }
    }

    /** t.me jump, only when Telegram is actually installed. */
    public static boolean openInTelegram(Context c, String url) {
        String pkg = telegramPackage(c);
        if (pkg == null) return false;
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage(pkg);
            c.startActivity(i);
            return true;
        } catch (Exception e) { return false; }
    }

    /**
     * Explicit 用外部浏览器打开: picker over real browsers, Life
     * itself excluded so it can never loop back into the built-in
     * browser. One browser -> launch it; several -> labelled dialog;
     * none -> friendly toast (caller keeps the page in-app).
     */
    public static void openExternalBrowser(final Activity a, final String url) {
        if (url == null || !isHttp(url)) {
            openOtherApp(a, url);
            return;
        }
        Intent probe = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
        probe.addCategory(Intent.CATEGORY_BROWSABLE);
        List<ResolveInfo> found;
        try {
            found = a.getPackageManager().queryIntentActivities(probe,
                    PackageManager.MATCH_ALL);
        } catch (Exception e) { found = new ArrayList<ResolveInfo>(); }
        final List<ResolveInfo> browsers = new ArrayList<ResolveInfo>();
        for (ResolveInfo ri : found) {
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(a.getPackageName())) continue; // never ourselves
            if (pkg.equals(COMPANION_PACKAGE)) continue; // companion is its own option
            boolean dup = false;
            for (ResolveInfo b : browsers)
                if (b.activityInfo.packageName.equals(pkg)) dup = true;
            if (!dup) browsers.add(ri);
        }
        if (browsers.isEmpty()) {
            Toast.makeText(a, "手机上没有其他浏览器，已留在内置浏览器打开",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (browsers.size() == 1) {
            launch(a, browsers.get(0), url);
            return;
        }
        String[] labels = new String[browsers.size()];
        for (int i = 0; i < browsers.size(); i++)
            labels[i] = String.valueOf(browsers.get(i).loadLabel(a.getPackageManager()));
        new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                .setTitle("用外部浏览器打开")
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        launch(a, browsers.get(which), url);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void launch(Activity a, ResolveInfo ri, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setClassName(ri.activityInfo.packageName, ri.activityInfo.name);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "外部浏览器打不开这个链接，已留在内置浏览器",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Non-http scheme hand-off (tel:, alipay:, intent:, ...). */
    public static void openOtherApp(Context c, String url) {
        if (url == null) return;
        try {
            Uri uri = Uri.parse(url);
            Intent i;
            if ("intent".equals(uri.getScheme())) {
                i = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
                i.setComponent(null);
                i.setSelector(null);
                i.addCategory(Intent.CATEGORY_BROWSABLE);
            } else {
                i = new Intent(Intent.ACTION_VIEW, uri);
            }
            c.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(c, "这个链接需要其他应用打开，手机上还没装能打开它的应用",
                    Toast.LENGTH_LONG).show();
        }
    }

    /** Unknown scheme: ask first, offer copy, never a blank page. */
    public static void promptUnknownScheme(final Activity a, final String url) {
        new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                .setTitle("用其他应用打开？")
                .setMessage("这个链接不是普通网页，需要其他应用打开：\n" + url)
                .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        openOtherApp(a, url);
                    }
                })
                .setNeutralButton("复制链接", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        ClipboardManager cm = (ClipboardManager)
                                a.getSystemService(Context.CLIPBOARD_SERVICE);
                        cm.setPrimaryClip(ClipData.newPlainText("url", url));
                        Toast.makeText(a, "链接已复制", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** Payment/OAuth https: built-in stays the recommendation. */
    public static void promptPaymentOrOauth(final Activity a, final String url,
                                           final Runnable openInApp) {
        new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                .setTitle("支付 / 登录页面")
                .setMessage("这是支付或第三方登录页面。留在内置浏览器打开，"
                        + "登录状态和返回都更稳；也可以用外部浏览器打开。")
                .setPositiveButton("内置浏览器打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (openInApp != null) openInApp.run();
                    }
                })
                .setNeutralButton("用外部浏览器打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        openExternalBrowser(a, url);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
