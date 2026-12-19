package me.lifebrowser.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.1.1 site theme-color support (GitHub screenshot, "为什么浏览器
 * 不会告诉目标网站主题颜色？我记得谷歌和必应都会的吧").
 *
 * Two directions, like Chrome:
 * 1. Site -> browser: read <meta name="theme-color"> (including
 *    media="(prefers-color-scheme: dark/light)" variants) and tint the
 *    browser chrome (top bar / address pill / status bar / bottom bar)
 *    with a readable foreground chosen by contrast ratio.
 * 2. Browser -> site: tell sites the preferred colour scheme
 *    (prefers-color-scheme) from the 网页深色 setting, so sites that
 *    support dark mode (GitHub/Google/Bing) render dark themselves
 *    instead of being algorithmically inverted.
 */
final class SiteTheme {

    static final String PREF_WEB_DARK = "web_dark_mode"; // system/light/dark/invert

    private SiteTheme() { }

    /** Effective app dark: manual pref (dark_mode_pref on/off) wins,
     *  otherwise follow the system night mode. Same rule Main /
     *  Gecko / Settings / Bookmarks each used to copy inline. */
    static boolean effectiveDark(Context ctx) {
        String pref = ctx.getSharedPreferences("life_browser",
                Context.MODE_PRIVATE).getString("dark_mode_pref", "system");
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        return (ctx.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /** 2.1.7 dialog theme unification: every AlertDialog /
     *  ProgressDialog in the app uses this, so a manual dark/light
     *  choice that differs from the system no longer leaves white
     *  dialogs on a dark app (or the reverse). */
    static int dialogTheme(Context ctx) {
        return effectiveDark(ctx)
                ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert;
    }

    /** Effective dark for web content given the app chrome mode. */
    static boolean effectiveWebDark(Context ctx, boolean appDark) {
        SharedPreferences p = ctx.getSharedPreferences("life_browser",
                Context.MODE_PRIVATE);
        String v = p.getString(PREF_WEB_DARK, "system");
        if ("light".equals(v)) return false;
        if ("dark".equals(v) || "invert".equals(v)) return true;
        return appDark; // system = follow app/system theme
    }

    static boolean invertWeb(Context ctx) {
        return "invert".equals(ctx.getSharedPreferences("life_browser",
                Context.MODE_PRIVATE).getString(PREF_WEB_DARK, "system"));
    }

    static String webDarkLabel(Context ctx) {
        String v = ctx.getSharedPreferences("life_browser",
                Context.MODE_PRIVATE).getString(PREF_WEB_DARK, "system");
        if ("light".equals(v)) return "浅色";
        if ("dark".equals(v)) return "深色";
        if ("invert".equals(v)) return "自动反色";
        return "跟随系统";
    }

    /**
     * JS run in the page (WebView engine): returns
     * "themeColor|colorScheme|bodyBg". Media-specific theme-color
     * that matches the current scheme wins over the plain one;
     * body/html background is the fallback when a site declares no
     * theme-color at all (still tints chrome like Chrome does).
     */
    static final String JS_EXTRACT =
            "(function(){try{"
            + "var ms=document.querySelectorAll('meta[name=\"theme-color\" i]');"
            + "var best='',plain='';"
            + "for(var i=0;i<ms.length;i++){var m=ms[i];"
            + "var c=(m.getAttribute('content')||'').trim();if(!c)continue;"
            + "var media=(m.getAttribute('media')||'').trim();"
            + "if(!media){if(!plain)plain=c;}"
            + "else{try{if(window.matchMedia(media).matches)best=c;}catch(e){}}}"
            + "var cs='';try{cs=getComputedStyle(document.documentElement).colorScheme||'';}catch(e){}"
            + "var bg='';try{bg=getComputedStyle(document.body||document.documentElement).backgroundColor||'';"
            + "if(!bg||bg==='transparent'||bg==='rgba(0, 0, 0, 0)')"
            + "bg=getComputedStyle(document.documentElement).backgroundColor||'';}catch(e){}"
            + "return (best||plain)+'|'+cs+'|'+bg;"
            + "}catch(e){return '';}})()";

    /** Parse the JS_EXTRACT result (evaluateJavascript returns JSON-quoted). */
    static int parseExtract(String raw) {
        if (raw == null) return 0;
        String s = raw.trim();
        if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) {
            s = s.substring(1, s.length() - 1)
                    .replace("\\\"", "\"").replace("\\\\", "\\");
        }
        if ("null".equals(s) || s.length() == 0) return 0;
        String[] parts = s.split("\\|", -1);
        int c = parts.length > 0 ? parseColor(parts[0]) : 0;
        if (c != 0) return c;
        // No theme-color declared: fall back to page background.
        return parts.length > 2 ? parseColor(parts[2]) : 0;
    }

    private static final Pattern META_TAG =
            Pattern.compile("<meta\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern ATTR = Pattern.compile(
            "(\\w[\\w-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))",
            Pattern.CASE_INSENSITIVE);

    /**
     * Gecko engine has no JS-eval / theme-color delegate, so fetch
     * the document head and parse meta theme-color server-side style.
     * Blocking: call on a background thread. Respects the in-app
     * proxy local port. Returns 0 when none found / fetch fails
     * (login-walled pages may differ; chrome just keeps default).
     */
    static int fetchThemeColor(String url, boolean dark, int proxyPort) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            if (proxyPort > 0) {
                Proxy proxy = new Proxy(Proxy.Type.HTTP,
                        new InetSocketAddress("127.0.0.1", proxyPort));
                conn = (HttpURLConnection) u.openConnection(proxy);
            } else {
                conn = (HttpURLConnection) u.openConnection();
            }
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
            conn.setRequestProperty("Accept", "text/html");
            if (conn.getResponseCode() >= 400) return 0;
            StringBuilder sb = new StringBuilder();
            InputStream in = conn.getInputStream();
            BufferedReader br = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            char[] buf = new char[8192];
            int n;
            while ((n = br.read(buf)) > 0) {
                sb.append(buf, 0, n);
                String low = sb.toString().toLowerCase();
                if (sb.length() > 262144 || low.contains("</head>")) break;
            }
            br.close();
            return parseHeadThemeColor(sb.toString(), dark);
        } catch (Exception e) {
            return 0;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static int parseHeadThemeColor(String html, boolean dark) {
        if (html == null) return 0;
        String best = null, plain = null;
        Matcher tags = META_TAG.matcher(html);
        while (tags.find()) {
            Map<String, String> attrs = new HashMap<String, String>();
            Matcher am = ATTR.matcher(tags.group());
            while (am.find()) {
                String v = am.group(2) != null ? am.group(2)
                        : am.group(3) != null ? am.group(3) : am.group(4);
                attrs.put(am.group(1).toLowerCase(), v == null ? "" : v);
            }
            if (!"theme-color".equalsIgnoreCase(attrs.get("name"))) continue;
            String content = attrs.get("content");
            if (content == null || content.trim().length() == 0) continue;
            String media = attrs.get("media");
            if (media == null || media.trim().length() == 0) {
                if (plain == null) plain = content.trim();
            } else {
                String m = media.toLowerCase();
                boolean wantsDark = m.contains("prefers-color-scheme")
                        && m.contains("dark");
                boolean wantsLight = m.contains("prefers-color-scheme")
                        && m.contains("light");
                if ((wantsDark && dark) || (wantsLight && !dark))
                    best = content.trim();
            }
        }
        int c = parseColor(best);
        return c != 0 ? c : parseColor(plain);
    }

    // ---------- colour parsing / contrast ----------

    private static final Map<String, Integer> NAMED = new HashMap<String, Integer>();
    static {
        NAMED.put("white", 0xFFFFFFFF); NAMED.put("black", 0xFF000000);
        NAMED.put("red", 0xFFFF0000); NAMED.put("green", 0xFF008000);
        NAMED.put("blue", 0xFF0000FF); NAMED.put("gray", 0xFF808080);
        NAMED.put("grey", 0xFF808080); NAMED.put("silver", 0xFFC0C0C0);
        NAMED.put("navy", 0xFF000080); NAMED.put("teal", 0xFF008080);
        NAMED.put("orange", 0xFFFFA500); NAMED.put("purple", 0xFF800080);
    }

    /** CSS colour -> ARGB int, 0 = unparseable/transparent. */
    static int parseColor(String s) {
        if (s == null) return 0;
        s = s.trim().toLowerCase();
        if (s.length() == 0 || "transparent".equals(s)) return 0;
        Integer named = NAMED.get(s);
        if (named != null) return named;
        try {
            if (s.startsWith("#")) {
                String h = s.substring(1);
                if (h.length() == 3) {
                    int r = Integer.parseInt("" + h.charAt(0) + h.charAt(0), 16);
                    int g = Integer.parseInt("" + h.charAt(1) + h.charAt(1), 16);
                    int b = Integer.parseInt("" + h.charAt(2) + h.charAt(2), 16);
                    return 0xFF000000 | (r << 16) | (g << 8) | b;
                }
                if (h.length() == 4) { // #rgba
                    int a = Integer.parseInt("" + h.charAt(3) + h.charAt(3), 16);
                    if (a < 16) return 0;
                    int r = Integer.parseInt("" + h.charAt(0) + h.charAt(0), 16);
                    int g = Integer.parseInt("" + h.charAt(1) + h.charAt(1), 16);
                    int b = Integer.parseInt("" + h.charAt(2) + h.charAt(2), 16);
                    return 0xFF000000 | (r << 16) | (g << 8) | b;
                }
                if (h.length() == 6) return 0xFF000000 | Integer.parseInt(h, 16);
                if (h.length() == 8) { // #rrggbbaa
                    long v = Long.parseLong(h, 16);
                    int a = (int) (v & 0xFF);
                    if (a < 16) return 0;
                    return 0xFF000000 | (int) (v >> 8);
                }
                return 0;
            }
            Matcher m = Pattern.compile(
                    "rgba?\\(\\s*(\\d+)\\s*,\\s*(\\d+)\\s*,\\s*(\\d+)"
                    + "\\s*(?:,\\s*([0-9.]+)\\s*)?\\)").matcher(s);
            if (m.matches()) {
                if (m.group(4) != null
                        && Double.parseDouble(m.group(4)) < 0.06) return 0;
                int r = clamp255(Integer.parseInt(m.group(1)));
                int g = clamp255(Integer.parseInt(m.group(2)));
                int b = clamp255(Integer.parseInt(m.group(3)));
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            }
            m = Pattern.compile(
                    "hsla?\\(\\s*([0-9.]+)(?:deg)?\\s*,\\s*([0-9.]+)%\\s*,"
                    + "\\s*([0-9.]+)%\\s*(?:,\\s*([0-9.]+)\\s*)?\\)").matcher(s);
            if (m.matches()) {
                if (m.group(4) != null
                        && Double.parseDouble(m.group(4)) < 0.06) return 0;
                double h = Double.parseDouble(m.group(1)) / 360.0;
                double sat = Double.parseDouble(m.group(2)) / 100.0;
                double lig = Double.parseDouble(m.group(3)) / 100.0;
                return hslToRgb(h, sat, lig);
            }
        } catch (Exception ignored) { }
        return 0;
    }

    private static int clamp255(int v) { return Math.max(0, Math.min(255, v)); }

    private static int hslToRgb(double h, double s, double l) {
        double r, g, b;
        if (s == 0) { r = g = b = l; }
        else {
            double q = l < 0.5 ? l * (1 + s) : l + s - l * s;
            double p = 2 * l - q;
            r = hue(p, q, h + 1.0 / 3); g = hue(p, q, h); b = hue(p, q, h - 1.0 / 3);
        }
        return 0xFF000000 | (clamp255((int) Math.round(r * 255)) << 16)
                | (clamp255((int) Math.round(g * 255)) << 8)
                | clamp255((int) Math.round(b * 255));
    }

    private static double hue(double p, double q, double t) {
        if (t < 0) t += 1;
        if (t > 1) t -= 1;
        if (t < 1.0 / 6) return p + (q - p) * 6 * t;
        if (t < 1.0 / 2) return q;
        if (t < 2.0 / 3) return p + (q - p) * (2.0 / 3 - t) * 6;
        return p;
    }

    /** WCAG relative luminance 0..1. */
    static double luminance(int c) {
        return 0.2126 * lin((c >> 16) & 0xFF)
                + 0.7152 * lin((c >> 8) & 0xFF)
                + 0.0722 * lin(c & 0xFF);
    }

    private static double lin(int v) {
        double x = v / 255.0;
        return x <= 0.03928 ? x / 12.92 : Math.pow((x + 0.055) / 1.055, 2.4);
    }

    static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        double hi = Math.max(la, lb), lo = Math.min(la, lb);
        return (hi + 0.05) / (lo + 0.05);
    }

    /** Black or white, whichever reads better on bg. */
    static int readableFg(int bg) {
        return contrast(bg, 0xFFFFFFFF) >= contrast(bg, 0xFF171A21)
                ? 0xFFFFFFFF : 0xFF171A21;
    }

    static boolean isDark(int c) { return luminance(c) < 0.35; }

    /** Blend a -> b by t (0..1), opaque result. */
    static int blend(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) * (1 - t) + ((b >> 16) & 0xFF) * t);
        int g = Math.round(((a >> 8) & 0xFF) * (1 - t) + ((b >> 8) & 0xFF) * t);
        int bl = Math.round((a & 0xFF) * (1 - t) + (b & 0xFF) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | bl;
    }
}
