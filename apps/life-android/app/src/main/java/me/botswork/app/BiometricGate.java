package me.botswork.app;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;

import java.util.concurrent.Executor;

/**
 * Optional biometric unlock (Life 2.0.24), framework
 * BiometricPrompt only (API 28+), no AndroidX dependency.
 *
 * Scope, honestly: this is a local UI gate in front of an
 * already signed-in session. It stops someone picking up the
 * unlocked phone and opening Life; it does not re-key the
 * stored token/cookie (that would need a user-auth-bound
 * KeyStore key and a separate migration batch). The session is
 * never cleared and the account never locked by a failed or
 * cancelled prompt: "use account password" always remains.
 *
 * Default off. Turning it on requires one successful prompt.
 * Devices without biometrics get an honest disabled state.
 */
public final class BiometricGate {
    private static final String PREFS = "life_biometric";
    private static final String K_ENABLED = "enabled";
    /** Re-lock after this long in the background. */
    public static final long RELOCK_AFTER_MS = 5L * 60 * 1000;

    public static final int AVAILABLE = 0;
    public static final int NO_HARDWARE = 1;
    public static final int NONE_ENROLLED = 2;
    public static final int UNAVAILABLE = 3;

    public interface Callback {
        void onSuccess();
        /** Cancel / negative button / error. message may be "". */
        void onFallback(String message);
    }

    private static volatile long unlockedAt = 0;
    private static volatile long backgroundAt = 0;

    private BiometricGate() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean(K_ENABLED, false);
    }

    public static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean(K_ENABLED, on).commit();
        if (on) markUnlocked();
    }

    public static void markUnlocked() {
        unlockedAt = System.currentTimeMillis();
        backgroundAt = 0;
    }

    public static void resetUnlock() {
        unlockedAt = 0;
        backgroundAt = 0;
    }

    public static boolean unlockedThisProcess() {
        return unlockedAt > 0;
    }

    public static void noteBackground() {
        if (backgroundAt == 0) backgroundAt = System.currentTimeMillis();
    }

    /** Cold start, or foreground return after the timeout. */
    public static boolean shouldPrompt(Context ctx) {
        if (!isEnabled(ctx)) return false;
        if (unlockedAt == 0) return true;
        return backgroundAt > 0
                && System.currentTimeMillis() - backgroundAt
                        > RELOCK_AFTER_MS;
    }

    public static int availability(Context ctx) {
        if (Build.VERSION.SDK_INT < 28) return NO_HARDWARE;
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                BiometricManager bm = (BiometricManager)
                        ctx.getSystemService(Context.BIOMETRIC_SERVICE);
                if (bm == null) return UNAVAILABLE;
                int r = Build.VERSION.SDK_INT >= 30
                        ? bm.canAuthenticate(
                                BiometricManager.Authenticators
                                        .BIOMETRIC_STRONG)
                        : bm.canAuthenticate();
                if (r == BiometricManager.BIOMETRIC_SUCCESS) {
                    return AVAILABLE;
                }
                if (r == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED) {
                    return NONE_ENROLLED;
                }
                if (r == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE) {
                    return NO_HARDWARE;
                }
                return UNAVAILABLE;
            }
            // API 28: no BiometricManager; feature + enrollment
            // via the deprecated fingerprint service.
            PackageManager pm = ctx.getPackageManager();
            boolean hw = pm.hasSystemFeature(
                    PackageManager.FEATURE_FINGERPRINT)
                    || pm.hasSystemFeature("android.hardware.biometrics.face")
                    || pm.hasSystemFeature("android.hardware.biometrics.iris");
            if (!hw) return NO_HARDWARE;
            android.hardware.fingerprint.FingerprintManager fm =
                    (android.hardware.fingerprint.FingerprintManager)
                            ctx.getSystemService(Context.FINGERPRINT_SERVICE);
            if (fm == null || !fm.isHardwareDetected()) return NO_HARDWARE;
            return fm.hasEnrolledFingerprints()
                    ? AVAILABLE : NONE_ENROLLED;
        } catch (Exception e) {
            return UNAVAILABLE;
        }
    }

    public static String unavailableText(Context ctx, int availability) {
        return AuthStrings.t(ctx, availability == NONE_ENROLLED
                ? AuthStrings.BIO_NONE_ENROLLED
                : AuthStrings.BIO_UNAVAILABLE);
    }

    /**
     * Show the system prompt. Strong biometrics only, with an
     * explicit "use account password" negative button, so the
     * fallback the user asked for is always one tap away and a
     * failure never clears the session.
     */
    public static void prompt(final Activity activity, String subtitle,
                              final Callback cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.onFallback(unavailableText(activity, NO_HARDWARE));
            return;
        }
        final boolean[] answered = {false};
        Executor main = new Executor() {
            @Override public void execute(Runnable r) {
                activity.runOnUiThread(r);
            }
        };
        BiometricPrompt prompt = new BiometricPrompt.Builder(activity)
                .setTitle(AuthStrings.t(activity, AuthStrings.BIO_TITLE))
                .setSubtitle(subtitle)
                .setNegativeButton(
                        AuthStrings.t(activity,
                                AuthStrings.BIO_USE_PASSWORD),
                        main,
                        new android.content.DialogInterface.OnClickListener() {
                            @Override public void onClick(
                                    android.content.DialogInterface d, int w) {
                                if (!answered[0]) {
                                    answered[0] = true;
                                    cb.onFallback("");
                                }
                            }
                        })
                .build();
        prompt.authenticate(new CancellationSignal(), main,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(
                            BiometricPrompt.AuthenticationResult result) {
                        if (!answered[0]) {
                            answered[0] = true;
                            markUnlocked();
                            cb.onSuccess();
                        }
                    }

                    @Override public void onAuthenticationError(
                            int errorCode, CharSequence errString) {
                        if (!answered[0]) {
                            answered[0] = true;
                            cb.onFallback(errString == null ? ""
                                    : errString.toString());
                        }
                    }
                    // onAuthenticationFailed: one bad read; the
                    // system prompt stays up for another try.
                });
    }
}
