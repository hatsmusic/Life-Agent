package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import java.util.Locale;

/**
 * Single link-routing policy for the whole app (product rule, 2026-12-12:
 * every link opened inside the app goes to the built-in browser
 * first; the external browser is an explicit option).
 *
 * Default: http/https opens in the in-app browser panel
 * (WebActivity browser mode: back/forward/refresh/address/close +
 * overflow with external/copy/share). A persisted setting can flip
 * external sites to the system browser. Exceptions that always
 * leave the panel: .apk downloads, tel/mailto/sms, t.me when
 * Telegram is installed (long-press still offers in-app),
 * payment/OAuth app schemes and other unknown schemes (target app
 * after a friendly prompt). BotWork's own pages and the OAuth
 * hosts that must share the app session always stay in-app, so
 * the store/account pages keep the native login state.
 */
public final class LinkRouter {
    private static final String PREFS = "mlf_link_prefs";
    private static final String KEY_EXTERNAL = "open_links_external";

    private static final String[] TELEGRAM_PACKAGES = {
        "org.telegram.messenger", "org.telegram.messenger.web",
        "org.thunderdog.challegram"
    };

    /** OAuth / challenge hosts that must stay in-app (session cookies). */
    private static final String[] SESSION_HOSTS = {
        "github.com", "api.github.com",
        "accounts.google.com", "oauth2.googleapis.com", "accounts.youtube.com",
        "oauth.telegram.org", "challenges.cloudflare.com"
    };

    private LinkRouter() {}

    // ---------------- preference ----------------

    public static boolean preferExternal(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_EXTERNAL, false);
    }

    public static void setPreferExternal(Context ctx, boolean external) {
        SharedPreferences.Editor e = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        e.putBoolean(KEY_EXTERNAL, external);
        e.apply();
    }

    public static String preferenceLabel(Context ctx) {
        return preferExternal(ctx) ? "外部浏览器" : "内置浏览器";
    }

    /** Settings row action: 打开链接 内置浏览器（默认）/ 外部浏览器. */
    public static void showSettingDialog(final Activity activity, final Runnable onChanged) {
        final String[] items = {
            "内置浏览器（默认）",
            "外部浏览器"
        };
        int checked = preferExternal(activity) ? 1 : 0;
        new AlertDialog.Builder(activity)
                .setTitle("打开链接")
                .setSingleChoiceItems(items, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        setPreferExternal(activity, which == 1);
                        d.dismiss();
                        Toast.makeText(activity,
                                which == 1 ? "外部网站链接将用外部浏览器打开"
                                           : "链接将先用内置浏览器打开",
                                Toast.LENGTH_SHORT).show();
                        if (onChanged != null) onChanged.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    // ---------------- classification ----------------

    public static boolean isBotsworkHost(String host) {
        return host != null && (host.equals(AppConfig.SERVICE_HOST)
                || host.endsWith(AppConfig.SERVICE_DOMAIN_SUFFIX));
    }

    public static boolean isTelegramHost(String host) {
        return host != null && (host.equals("t.me") || host.equals("telegram.me")
                || host.endsWith(".t.me") || host.endsWith(".telegram.me"));
    }

    public static boolean isSessionHost(String host) {
        if (host == null) return false;
        for (String h : SESSION_HOSTS) {
            if (host.equals(h) || host.endsWith("." + h)) return true;
        }
        return false;
    }

    public static boolean isApkUrl(String url) {
        if (url == null) return false;
        try {
            String path = Uri.parse(url).getPath();
            return path != null && path.toLowerCase(Locale.US).endsWith(".apk");
        } catch (Exception e) {
            String lower = url.toLowerCase(Locale.US);
            return lower.endsWith(".apk") || lower.contains(".apk?");
        }
    }

    public static String telegramPackage(Context ctx) {
        for (String pkg : TELEGRAM_PACKAGES) {
            try {
                ctx.getPackageManager().getPackageInfo(pkg, 0);
                return pkg;
            } catch (Exception ignored) {}
        }
        return null;
    }

    // ---------------- entry points ----------------

    /** Open a link tapped on a native screen (chat, settings, ...). */
    public static void open(Activity activity, String url) {
        open(activity, url, "");
    }

    public static void open(final Activity activity, String url, String title) {
        if (url == null || url.trim().length() == 0) return;
        url = url.trim();
        Uri uri = Uri.parse(url);
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.US);
        if ("http".equals(scheme) || "https".equals(scheme)) {
            if (isApkUrl(url)) {
                WebActivity.downloadUrl(activity, url);
                return;
            }
            if (isTelegramHost(uri.getHost())) {
                String pkg = telegramPackage(activity);
                if (pkg != null && openInPackage(activity, url, pkg)) return;
                // No Telegram installed: fall through to the normal
                // rule (in-app by default) instead of dumping the
                // link into whatever external browser exists.
            }
            if (isBotsworkHost(uri.getHost()) || isSessionHost(uri.getHost())) {
                openInApp(activity, url, title);
                return;
            }
            if (preferExternal(activity)) {
                if (openExternal(activity, url)) return;
                Toast.makeText(activity, "没有可用的外部浏览器，已用内置浏览器打开",
                        Toast.LENGTH_SHORT).show();
            }
            openInApp(activity, url, title);
            return;
        }
        if (isDirectScheme(scheme)) {
            openDirect(activity, url);
            return;
        }
        if ("lifebrowser".equals(scheme)) {
            openLifeBrowser(activity, uri);
            return;
        }
        if ("mlfspace".equals(scheme) || "cloudspace".equals(scheme)) {
            openMlfSpace(activity, uri);
            return;
        }
        if ("intent".equals(scheme)) {
            openIntentScheme(activity, url);
            return;
        }
        promptUnknownScheme(activity, url, scheme);
    }

    /**
     * Navigation inside a WebView (store / account / web escape /
     * browser panel / popup). Returns true when handled here and
     * the WebView must not load it.
     *
     * browserMode: this WebView already IS the built-in browser
     * panel, so ordinary http/https navigation stays in the panel
     * regardless of the preference (the user is already browsing
     * in-app; the overflow menu offers the external browser).
     * On internal surfaces (web chat/store/account) a user-tapped
     * link to another site opens the panel (or external browser
     * per preference); redirects and
     * same-host navigation always stay, so payment/OAuth returns
     * and store checkout flows are never kicked out mid-flow.
     */
    public static boolean handleWebNavigation(Activity activity, Uri uri,
                                              boolean hasGesture, boolean browserMode,
                                              String currentHost) {
        if (uri == null || uri.getScheme() == null) return false;
        String scheme = uri.getScheme().toLowerCase(Locale.US);
        String url = uri.toString();
        if ("about".equals(scheme) || "blob".equals(scheme) || "data".equals(scheme)
                || "javascript".equals(scheme)) {
            return false;
        }
        if ("http".equals(scheme) || "https".equals(scheme)) {
            if (isApkUrl(url)) {
                WebActivity.downloadUrl(activity, url);
                return true;
            }
            String host = uri.getHost();
            if (isTelegramHost(host)) {
                String pkg = telegramPackage(activity);
                if (pkg != null && openInPackage(activity, url, pkg)) return true;
                return false; // no Telegram: load t.me in the panel
            }
            if (browserMode || isBotsworkHost(host) || isSessionHost(host)) return false;
            // Internal surface (web chat / store / account): a
            // user-tapped link to another site opens in the
            // built-in browser panel by default (external browser
            // only when the setting says so), so the chat page
            // underneath is never navigated away. Redirects
            // (no gesture) and same-host navigation stay in place,
            // so payment/OAuth return flows are not kicked out.
            if (hasGesture && host != null && !host.equals(currentHost)) {
                if (preferExternal(activity)) {
                    if (openExternal(activity, url)) return true;
                }
                openInApp(activity, url, "");
                return true;
            }
            return false;
        }
        if (isDirectScheme(scheme)) {
            openDirect(activity, url);
            return true;
        }
        if ("lifebrowser".equals(scheme)) {
            openLifeBrowser(activity, uri);
            return true;
        }
        if ("mlfspace".equals(scheme) || "cloudspace".equals(scheme)) {
            openMlfSpace(activity, uri);
            return true;
        }
        if ("intent".equals(scheme)) {
            openIntentScheme(activity, url);
            return true;
        }
        promptUnknownScheme(activity, url, scheme);
        return true;
    }

    /** Force the built-in browser panel, ignoring the preference. */
    public static void openInApp(Activity activity, String url, String title) {
        Intent i = WebActivity.intent(activity, url, title == null ? "" : title);
        i.putExtra(WebActivity.EXTRA_BROWSER, true);
        activity.startActivity(i);
    }

    /**
     * Force the external browser. Returns false when no external
     * browser can take it. Our own deep-link activity is excluded
     * so a botswork.me link cannot loop back into Life.
     */
    public static boolean openExternal(Activity activity, String url) {
        try {
            Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            view.addCategory(Intent.CATEGORY_BROWSABLE);
            Intent chooser = Intent.createChooser(view, "用外部浏览器打开");
            chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new ComponentName[]{
                    new ComponentName(activity, MainActivity.class)});
            activity.startActivity(chooser);
            return true;
        } catch (ActivityNotFoundException e) {
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------------- long-press / overflow menu ----------------

    /** Long-press menu for a link (chat bubble, web page anchor). */
    public static void showLinkMenu(final Activity activity, final String url) {
        if (url == null || url.length() == 0) return;
        final boolean apk = isApkUrl(url);
        String[] items = apk
                ? new String[]{"下载", "复制链接", "分享"}
                : new String[]{"用内置浏览器打开", "用外部浏览器打开", "复制链接", "分享"};
        new AlertDialog.Builder(activity)
                .setTitle(url)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (apk) {
                            if (which == 0) WebActivity.downloadUrl(activity, url);
                            else if (which == 1) copyLink(activity, url);
                            else shareLink(activity, url);
                        } else if (which == 0) {
                            openInApp(activity, url, "");
                        } else if (which == 1) {
                            if (!openExternal(activity, url)) {
                                Toast.makeText(activity, "没有可用的外部浏览器",
                                        Toast.LENGTH_SHORT).show();
                            }
                        } else if (which == 2) {
                            copyLink(activity, url);
                        } else {
                            shareLink(activity, url);
                        }
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    public static void copyLink(Activity activity, String url) {
        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("链接", url));
        Toast.makeText(activity, "链接已复制", Toast.LENGTH_SHORT).show();
    }

    public static void shareLink(Activity activity, String url) {
        try {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_TEXT, url);
            activity.startActivity(Intent.createChooser(send, "分享链接"));
        } catch (Exception e) {
            Toast.makeText(activity, "没有可用的分享应用", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------- exceptions ----------------

    private static boolean isDirectScheme(String scheme) {
        return "tel".equals(scheme) || "mailto".equals(scheme)
                || "sms".equals(scheme) || "smsto".equals(scheme);
    }

    private static void openDirect(Activity activity, String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            Toast.makeText(activity, "没有能打开这个链接的应用", Toast.LENGTH_SHORT).show();
        }
    }

    private static boolean openInPackage(Activity activity, String url, String pkg) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.setPackage(pkg);
            activity.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void openLifeBrowser(final Activity activity, Uri uri) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, uri);
            i.setPackage("me.lifebrowser.app");
            activity.startActivity(i);
        } catch (Exception e) {
            if (AppConfig.COMPANION_BROWSER_DOWNLOAD_URL.length() > 0) {
                Toast.makeText(activity, "还没装生命浏览器，正在打开下载页", Toast.LENGTH_LONG).show();
                openInApp(activity, AppConfig.COMPANION_BROWSER_DOWNLOAD_URL, "生命浏览器");
            } else {
                Toast.makeText(activity, "还没装生命浏览器", Toast.LENGTH_LONG).show();
            }
        }
    }

    /**
     * Life independent space (product rule, 2026-12-13): external apps
     * open inside Life itself, never via the Cloud Space app.
     * mlfspace://app/<id> opens the app's web session in the
     * built-in browser container (device cookies/downloads);
     * legacy cloudspace:// links from cached frontends map here
     * too, with no generic dialog. Native-only apps fall back to
     * their official page/download inside Life; we do not claim
     * a native APK runs virtualised inside Life.
     */
    private static void openMlfSpace(final Activity activity, Uri uri) {
        String id = uri.getLastPathSegment() == null ? "" : uri.getLastPathSegment();
        String name = "Life 空间";
        String url = null;
        if ("telegram".equals(id) || "org.telegram.messenger.web".equals(id)) { name = "Telegram"; url = "https://web.telegram.org/"; }
        else if ("whatsapp".equals(id) || "com.whatsapp".equals(id)) { name = "WhatsApp"; url = "https://web.whatsapp.com/"; }
        else if ("wechat".equals(id) || "com.tencent.mm".equals(id)) { name = "微信"; url = "https://wx.qq.com/"; }
        else if ("qq".equals(id) || "com.tencent.mobileqq".equals(id)) { name = "QQ"; url = "https://im.qq.com/download/"; }
        else if ("douyin".equals(id) || "com.ss.android.ugc.aweme".equals(id)) { name = "抖音"; url = "https://www.douyin.com/"; }
        else if ("tiktok".equals(id) || "com.zhiliaoapp.musically".equals(id)) { name = "TikTok"; url = "https://www.tiktok.com/"; }
        else if ("instagram".equals(id) || "com.instagram.android".equals(id)) { name = "Instagram"; url = "https://www.instagram.com/"; }
        else if ("facebook".equals(id) || "com.facebook.katana".equals(id)) { name = "Facebook"; url = "https://www.facebook.com/"; }
        if (url == null) {
            Toast.makeText(activity, "这个应用暂不支持在 Life 空间打开", Toast.LENGTH_LONG).show();
            return;
        }
        String action = uri.getQueryParameter("action");
        if (action != null && action.length() > 0) {
            Intent i = WebActivity.intent(activity, url, name);
            i.putExtra(WebActivity.EXTRA_BROWSER, true);
            i.putExtra(WebActivity.EXTRA_EXT_APP, id);
            i.putExtra(WebActivity.EXTRA_EXT_ACTION, action);
            activity.startActivity(i);
            return;
        }
        openInApp(activity, url, name);
    }

    /** intent:// links (payment / app jumps) with browser fallback. */
    private static void openIntentScheme(final Activity activity, String url) {
        try {
            Intent intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME);
            String fallback = intent.getStringExtra("browser_fallback_url");
            String pkg = intent.getPackage() == null ? "" : intent.getPackage();
            String[][] extPkg = {
                {"com.tencent.mm", "微信", "https://wx.qq.com/"},
                {"com.tencent.mobileqq", "QQ", "https://im.qq.com/download/"},
                {"com.instagram", "Instagram", "https://www.instagram.com/"},
                {"com.facebook", "Facebook", "https://www.facebook.com/"},
                {"com.zhiliaoapp", "TikTok", "https://www.tiktok.com/"},
                {"com.ss.android.ugc.aweme", "抖音", "https://www.douyin.com/"},
                {"com.whatsapp", "WhatsApp", "https://web.whatsapp.com/"},
                {"org.telegram", "Telegram", "https://web.telegram.org/"},
            };
            for (String[] e : extPkg) {
                if (pkg.startsWith(e[0])) { openInApp(activity, fallback != null && fallback.startsWith("http") ? fallback : e[2], e[1]); return; }
            }
            try {
                activity.startActivity(intent);
            } catch (Exception e) {
                if (fallback != null && fallback.length() > 0) open(activity, fallback);
                else promptUnknownScheme(activity, url, "intent");
            }
        } catch (Exception e) {
            promptUnknownScheme(activity, url, "intent");
        }
    }

    /**
     * Unknown scheme (alipays://, weixin://, other app links):
     * ask first, then hand to the target app; never fail silently.
     */
    private static void promptUnknownScheme(final Activity activity, final String url,
                                            String scheme) {
        // External-app icons live in Life independent space:
        // their web pages try to bounce into native apps
        // (weixin://, mqq://, instagram://, fb:// ...). Never show
        // the other-app dialog for them; stay in the internal
        // browser / space. External is a long-press choice only.
        String[][] ext = {
            {"weixin", "微信", "https://wx.qq.com/"},
            {"wechat", "微信", "https://wx.qq.com/"},
            {"mqq", "QQ", "https://im.qq.com/download/"},
            {"qq", "QQ", "https://im.qq.com/download/"},
            {"instagram", "Instagram", "https://www.instagram.com/"},
            {"fb", "Facebook", "https://www.facebook.com/"},
            {"snssdk1233", "TikTok", "https://www.tiktok.com/"},
            {"aweme", "抖音", "https://www.douyin.com/"},
            {"whatsapp", "WhatsApp", "https://web.whatsapp.com/"},
            {"tg", "Telegram", "https://web.telegram.org/"},
        };
        for (String[] e : ext) {
            if (scheme.startsWith(e[0])) { openInApp(activity, e[2], e[1]); return; }
        }
        new AlertDialog.Builder(activity)
                .setTitle("在其他应用里打开？")
                .setMessage("这个链接需要在其他应用里打开"
                        + (scheme.length() > 0 ? "（" + scheme + "://）" : "")
                        + "，例如支付或登录跳转。")
                .setPositiveButton("打开", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        try {
                            activity.startActivity(
                                    new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                        } catch (Exception e) {
                            Toast.makeText(activity, "没有能打开这个链接的应用，可能还没装对应的应用",
                                    Toast.LENGTH_LONG).show();
                        }
                    }
                })
                .setNeutralButton("复制链接", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        copyLink(activity, url);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
