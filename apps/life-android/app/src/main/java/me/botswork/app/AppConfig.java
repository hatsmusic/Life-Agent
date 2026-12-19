package me.botswork.app;

/**
 * Single home for service endpoints (open-source sync
 * convention: a fork repoints the app by editing this file
 * only). Quick-login contract (Life 2.0.26):
 *
 *  - OAuth: GET {AUTH_BASE}/oauth/app-authorize?client_id=
 *    life-android&redirect_uri=me.botswork.app://oauth/callback
 *    &state=&code_challenge=&code_challenge_method=S256&device=
 *    in the system browser (shares the browser's signed-in
 *    session; never a WebView), callback
 *    me.botswork.app://oauth/callback?code=&state= or
 *    ?error=access_denied&state=, then
 *    POST /api/app/oauth/token {code,code_verifier,
 *    redirect_uri,deviceId,deviceName}.
 *  - Magic link: POST /api/app/magic/request {email} (always
 *    ok; 501 magic_unavailable when no mail channel), emailed
 *    link lands on /app-magic and deep-links
 *    me.botswork.app://magic?t=, then
 *    POST /api/app/magic/redeem {token,deviceId,deviceName}.
 *  - Telegram: POST /api/app/telegram/start {deviceId,
 *    deviceName} -> {code,url,expiresIn} (501
 *    telegram_unavailable), poll POST /api/app/telegram/redeem
 *    {code,deviceId,deviceName} -> 202 pending / 200 session /
 *    410 expired.
 *  All session-issuing responses share the login shape:
 *  {ok,token,expiresAt,csrfToken,user} + Set-Cookie bw_session.
 */
public final class AppConfig {
    private AppConfig() {}

    public static final String BASE_URL = "https://botswork.me";
    public static final String AUTH_BASE = "https://auth.botswork.me";
    public static final String HOME_URL = BASE_URL + "/";

    public static final String OAUTH_CLIENT_ID = "life-android";
    public static final String OAUTH_REDIRECT_URI =
            "me.botswork.app://oauth/callback";
    public static final String OAUTH_AUTHORIZE_URL =
            AUTH_BASE + "/oauth/app-authorize";
    public static final String OAUTH_TOKEN_PATH = "/api/app/oauth/token";

    public static final String MAGIC_REQUEST_PATH = "/api/app/magic/request";
    public static final String MAGIC_REDEEM_PATH = "/api/app/magic/redeem";

    public static final String TELEGRAM_START_PATH =
            "/api/app/telegram/start";
    public static final String TELEGRAM_REDEEM_PATH =
            "/api/app/telegram/redeem";

    /** Deep-link scheme shared by OAuth callback + magic link. */
    public static final String DEEP_LINK_SCHEME = "me.botswork.app";
}
