package me.botswork.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * Crash containment (Life 2.0.25 hotfix).
 *
 * 2.0.24 crashed on every cold start: MainActivity returned from
 * onCreate without synchronously calling super.onCreate (the
 * login / lock / splash branches never called it, the main-UI
 * branch called it asynchronously after the refresh wait), so
 * Android threw SuperNotCalledException and the process died
 * right after the login page appeared; every reopen looped.
 * That root cause is fixed in MainActivity/WebActivity. This
 * guard is the belt behind it so no future startup failure can
 * loop forever with no way in:
 *
 *  - a global uncaught-exception handler records "next launch
 *    goes to safe mode" (class + short message only, never
 *    session data) and then delegates to the previous handler,
 *    so the process still dies cleanly instead of limping on in
 *    a half-broken state;
 *  - a boot-in-progress marker catches deaths the handler cannot
 *    see (native crash, ANR kill) during startup: if the marker
 *    is still set on the next cold start, that start is treated
 *    as a crashed boot;
 *  - safe mode lands directly on the native login page, which
 *    offers "continue into Life" (session kept) and "clear the
 *    saved sign-in on this device" (session + web cookies
 *    cleared, email/proxy kept) as recovery entries.
 *
 * The marker is cleared shortly after a stable screen (login,
 * lock, or main UI) is up, so normal use, background kills and
 * quick re-logins never trip safe mode.
 */
public final class CrashGuard {
    private static final String TAG = "CrashGuard";
    private static final String PREFS = "life_crash_guard";
    private static final String K_BOOT_AT = "boot_started_at";
    private static final String K_SAFE_NEXT = "safe_mode_next";
    private static final String K_LAST_CRASH = "last_crash";
    private static final String K_CRASH_COUNT = "crash_count";
    /** A leftover boot marker younger than this is a fast
     *  in-process hand-off (login success -> MainActivity), not
     *  a crashed boot. */
    private static final long BOOT_GRACE_MS = 1500;
    private static boolean installed = false;

    private CrashGuard() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Install once, from LifeApp.onCreate (every entry point). */
    public static synchronized void install(final Context ctx) {
        if (installed) return;
        installed = true;
        final Context app = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous =
                Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(
                new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                try {
                    String what = e == null ? "unknown"
                            : e.getClass().getName();
                    String msg = e == null || e.getMessage() == null
                            ? "" : e.getMessage();
                    if (msg.length() > 160) msg = msg.substring(0, 160);
                    SharedPreferences p = prefs(app);
                    p.edit()
                            .putBoolean(K_SAFE_NEXT, true)
                            .putString(K_LAST_CRASH, what + ": " + msg)
                            .putInt(K_CRASH_COUNT,
                                    p.getInt(K_CRASH_COUNT, 0) + 1)
                            .commit();
                    Log.e(TAG, "uncaught; next launch safe mode", e);
                } catch (Throwable ignored) {
                    // Recording must never mask the real crash.
                }
                if (previous != null) {
                    previous.uncaughtException(t, e);
                } else {
                    android.os.Process.killProcess(
                            android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
    }

    /**
     * Cold-start bookkeeping. Returns true when this launch must
     * go to safe mode (a crash was recorded, or the previous
     * boot never reached a stable screen). Always (re)arms the
     * boot marker for this launch.
     */
    public static boolean beginBoot(Context ctx) {
        try {
            SharedPreferences p = prefs(ctx);
            long now = System.currentTimeMillis();
            boolean safe = p.getBoolean(K_SAFE_NEXT, false);
            long bootAt = p.getLong(K_BOOT_AT, 0);
            if (!safe && bootAt > 0 && now - bootAt > BOOT_GRACE_MS) {
                // Previous boot died before any stable screen and
                // no Java handler ran (native crash / kill).
                safe = true;
            }
            p.edit()
                    .putBoolean(K_SAFE_NEXT, false)
                    .putLong(K_BOOT_AT, now)
                    .commit();
            return safe;
        } catch (Throwable t) {
            Log.w(TAG, "beginBoot failed", t);
            return false;
        }
    }

    /** A stable screen is up: this boot did not crash. */
    public static void markBootOk(Context ctx) {
        try {
            prefs(ctx).edit().remove(K_BOOT_AT).commit();
        } catch (Throwable ignored) {}
    }

    /** Mark boot OK after a short stable window. */
    public static void markBootOkDelayed(final Context ctx) {
        final Context app = ctx.getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() { markBootOk(app); }
        }, BOOT_GRACE_MS);
    }

    /** Startup code caught its own failure: next launch (and the
     *  login page we are about to show) uses safe mode. */
    public static void requestSafeMode(Context ctx, Throwable t) {
        try {
            Log.e(TAG, "startup failure; safe mode", t);
            prefs(ctx).edit().putBoolean(K_SAFE_NEXT, true).commit();
        } catch (Throwable ignored) {}
    }

    /** User recovered (signed in / chose to continue): forget it. */
    public static void clearSafeMode(Context ctx) {
        try {
            prefs(ctx).edit()
                    .putBoolean(K_SAFE_NEXT, false)
                    .remove(K_BOOT_AT)
                    .commit();
        } catch (Throwable ignored) {}
    }
}
