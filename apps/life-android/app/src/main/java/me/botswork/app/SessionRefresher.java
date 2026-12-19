package me.botswork.app;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Cold-start / near-expiry session refresh (Life 2.0.24).
 *
 * Contract: POST /api/app/refresh with Authorization: Bearer
 * <token> -> {token, expiresAt, csrfToken, user} + Set-Cookie;
 * the old token is invalidated immediately, so the new
 * token+cookie are saved atomically (commit) before the cookie
 * is injected into the WebView, and Set-Cookie is NOT absorbed
 * into the store ahead of that save.
 *
 * Failure grading:
 *  - 401: session is really dead -> clear it (email/proxy kept),
 *    caller sends the user to login.
 *  - network error / timeout / 5xx / 404 (endpoint not live yet)
 *    / 403 (may be an edge challenge, not auth): keep the
 *    session, enter the main UI, weak hint at most once per
 *    process, retry on a later cold start / resume.
 */
public final class SessionRefresher {
    public static final int OK = 1;
    public static final int AUTH_DEAD = 2;
    public static final int KEPT = 3;      // kept session, retry later
    public static final int SKIPPED = 4;   // nothing to refresh

    public interface Callback {
        void onResult(int outcome);
    }

    private static final Object LOCK = new Object();
    private static boolean inFlight = false;
    private static final List<Callback> waiters = new ArrayList<Callback>();
    private static long lastSuccessAt = 0;
    private static long lastAttemptAt = 0;
    private static boolean weakHintShown = false;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private SessionRefresher() {}

    public static boolean inFlight() {
        synchronized (LOCK) { return inFlight; }
    }

    public static long lastSuccessAt() { return lastSuccessAt; }

    /**
     * Refresh when there is a token. Throttled: a success within
     * the last minute, or an attempt within the last 30s, answers
     * immediately unless force. Callbacks run on the main thread.
     */
    public static void refresh(final Context ctx, boolean force,
                               final Callback cb) {
        final Context app = ctx.getApplicationContext();
        if (SessionStore.token(app).length() == 0) {
            deliver(cb, SKIPPED);
            return;
        }
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            if (inFlight) {
                if (cb != null) waiters.add(cb);
                return;
            }
            if (!force && now - lastSuccessAt < 60000) {
                deliver(cb, OK);
                return;
            }
            if (!force && now - lastAttemptAt < 30000) {
                deliver(cb, KEPT);
                return;
            }
            inFlight = true;
            lastAttemptAt = now;
            if (cb != null) waiters.add(cb);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                int outcome;
                try {
                    outcome = doRefresh(app);
                } catch (Exception e) {
                    outcome = KEPT;
                }
                List<Callback> done;
                synchronized (LOCK) {
                    inFlight = false;
                    if (outcome == OK) {
                        lastSuccessAt = System.currentTimeMillis();
                    }
                    done = new ArrayList<Callback>(waiters);
                    waiters.clear();
                }
                for (Callback c : done) deliver(c, outcome);
            }
        }, "session-refresh").start();
    }

    /**
     * Resume-time policy: refresh when near expiry, or when the
     * last success is over 6h old. Never blocks the UI.
     */
    public static void maybeRefreshOnResume(Context ctx, Callback cb) {
        if (!SessionStore.isLoggedIn(ctx)) {
            deliver(cb, SKIPPED);
            return;
        }
        long now = System.currentTimeMillis();
        if (SessionStore.nearExpiry(ctx)
                || now - lastSuccessAt > 6L * 3600 * 1000) {
            refresh(ctx, false, cb);
        } else {
            deliver(cb, OK);
        }
    }

    private static void deliver(final Callback cb, final int outcome) {
        if (cb == null) return;
        if (Looper.myLooper() == Looper.getMainLooper()) {
            cb.onResult(outcome);
        } else {
            MAIN.post(new Runnable() {
                @Override public void run() { cb.onResult(outcome); }
            });
        }
    }

    private static int doRefresh(Context app) {
        Api.Result r;
        try {
            // Short timeouts: cold start must not hang on refresh.
            r = Api.request(app, "POST", "/api/app/refresh",
                    new JSONObject(), false, 6000, 8000);
        } catch (Exception e) {
            weakHint(app);
            return KEPT;
        }
        if (r.status == 401) {
            SessionStore.clear(app);
            Api.resetCsrf();
            WebActivity.clearBotsworkCookies(app);
            return AUTH_DEAD;
        }
        if (!r.ok() || r.json == null) {
            // 404 = endpoint not deployed yet; 403 may be an edge
            // challenge; 5xx is transient. Keep the session.
            if (r.status != 404) weakHint(app);
            return KEPT;
        }
        String token = r.json.optString("token", "");
        if (token.length() == 0) {
            weakHint(app);
            return KEPT;
        }
        String[] merged = Api.mergedCookieState(SessionStore.cookie(app),
                SessionStore.cookieAttrs(app), r.rawSetCookies);
        String cookie = merged[0];
        if (SessionStore.sessionValue(cookie).length() == 0) {
            // Contract promises Set-Cookie; without a session
            // cookie the new token alone cannot log the WebView
            // in, so keep the old pair rather than half-saving.
            weakHint(app);
            return KEPT;
        }
        JSONObject user = r.json.optJSONObject("user");
        String userId = user == null ? SessionStore.userId(app)
                : user.optString("id", SessionStore.userId(app));
        String email = user == null ? SessionStore.email(app)
                : user.optString("email", SessionStore.email(app));
        String name = user == null ? SessionStore.displayName(app)
                : user.optString("displayName",
                        SessionStore.displayName(app));
        long expiresAt = SessionStore.parseExpiresAt(r.json);
        if (expiresAt == 0) expiresAt = SessionStore.expiresAt(app);
        boolean saved = SessionStore.save(app, token, cookie, merged[1],
                userId, email, name, expiresAt);
        if (!saved) {
            // Encryption/commit failed: do not keep a half-rotated
            // session. The old token is already dead server-side,
            // so this is a re-login, said plainly by the caller.
            SessionStore.clear(app);
            Api.resetCsrf();
            WebActivity.clearBotsworkCookies(app);
            return AUTH_DEAD;
        }
        Api.setCsrf(r.json.optString("csrfToken", ""));
        // Inject only after the atomic save above.
        MAIN.post(new Runnable() {
            @Override public void run() {
                WebActivity.injectSessionCookie(app);
            }
        });
        return OK;
    }

    private static void weakHint(final Context app) {
        synchronized (LOCK) {
            if (weakHintShown) return;
            weakHintShown = true;
        }
        MAIN.post(new Runnable() {
            @Override public void run() {
                Toast.makeText(app,
                        AuthStrings.t(app, AuthStrings.SESSION_WEAK),
                        Toast.LENGTH_LONG).show();
            }
        });
    }
}
