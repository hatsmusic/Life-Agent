package me.lifebrowser.app;

/**
 * Deployment-specific endpoints. The defaults point at the public
 * Life Explore distribution; forks should override them at build time
 * (see README: OWN_DOMAIN / UPDATE_BASE_URL / COMPANION_PACKAGE /
 * COMPANION_NAME environment variables for build.sh) or edit this
 * file. Set UPDATE_BASE_URL to "" to disable update checks, and
 * OWN_DOMAIN to "" to disable own-domain special handling.
 */
public final class AppConfig {
    /** Own site domain: built-in-first links + optional proxy bypass. */
    public static final String OWN_DOMAIN = "botswork.me";
    /** Base URL (ending in "/") serving version.json and update APKs. */
    public static final String UPDATE_BASE_URL =
            "";
    /** Companion app package offered as an explicit link target. */
    public static final String COMPANION_PACKAGE = "me.botswork.app";
    /** Companion app display name used in menus. */
    public static final String COMPANION_NAME = "Life";

    private AppConfig() { }
}
