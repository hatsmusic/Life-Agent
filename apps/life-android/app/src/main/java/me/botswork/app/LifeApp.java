package me.botswork.app;

import android.app.Application;

/**
 * Application entry (Life 2.0.25). Only job today: install the
 * crash guard before any activity runs, whichever entry point
 * (launcher, deep link, floating card, download service) starts
 * the process, so a startup crash always leaves a safe-mode
 * recovery path instead of a crash loop.
 */
public class LifeApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashGuard.install(this);
    }
}
