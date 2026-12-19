package me.botswork.app;

/**
 * Single place for every service endpoint the app talks to.
 *
 * The defaults point at the public BotWork service
 * (https://botswork.me). To run Life against your own deployment,
 * change BASE_URL / SERVICE_HOST here (and the deep-link host in
 * AndroidManifest.xml plus the shortcut URLs in res/xml/shortcuts.xml,
 * which cannot reference Java constants), then rebuild. No other
 * source file hard-codes a service host.
 *
 * Optional endpoints default to empty (disabled) in this open-source
 * tree: the store front, a mirror/rescue entry, and the companion
 * browser download page are deployment-specific and are not part of
 * the public service. Set them to your own URLs to enable the
 * corresponding buttons; empty values fall back to HOME_URL (or, for
 * the download page, to a plain "not installed" message).
 */
public final class AppConfig {
    /** Public service origin, no trailing slash. */
    public static final String BASE_URL = "https://botswork.me";
    /** Host of BASE_URL, used for host classification / proxy bypass. */
    public static final String SERVICE_HOST = "botswork.me";
    /** Cookie domain suffix for SERVICE_HOST and its subdomains. */
    public static final String SERVICE_DOMAIN_SUFFIX = ".botswork.me";

    public static final String HOME_URL = BASE_URL + "/";
    public static final String ACCOUNT_URL = BASE_URL + "/account/zh";
    /** In-app update manifest; set to "" to disable update checks. */
    public static final String UPDATE_URL = BASE_URL + "/app-version.json";

    /** Optional store front URL; "" = disabled (falls back to home). */
    public static final String STORE_URL = "";
    /** Optional mirror/rescue entry; "" = retry the home URL. */
    public static final String MIRROR_URL = "";
    /** Optional companion-browser download page; "" = no download page. */
    public static final String COMPANION_BROWSER_DOWNLOAD_URL = "";

    private AppConfig() {}

    public static String storeUrl() {
        return STORE_URL.length() > 0 ? STORE_URL : HOME_URL;
    }

    public static String mirrorUrl() {
        return MIRROR_URL.length() > 0 ? MIRROR_URL : HOME_URL;
    }
}
