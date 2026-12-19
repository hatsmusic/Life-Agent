package me.lifebrowser.app;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;

/** 2.1.4 H-icon black/white variants. Android launchers have no
 *  standard light/dark icon switch (monochrome themed icons aside,
 *  which we also ship); activity-aliases let us switch the launcher
 *  icon ourselves. "auto" follows system night mode, applied when
 *  the app runs — an OEM launcher will not flip it while the app is
 *  closed, so the change lands on next open. */
public final class IconTheme {
    private IconTheme() { }

    public static String pref(Context ctx) {
        return ctx.getSharedPreferences("life_browser", Context.MODE_PRIVATE)
                .getString("icon_theme", "auto");
    }

    public static void setPref(Context ctx, String v) {
        ctx.getSharedPreferences("life_browser", Context.MODE_PRIVATE)
                .edit().putString("icon_theme", v).apply();
        apply(ctx);
    }

    public static boolean systemDark(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    public static void apply(Context ctx) {
        String p = pref(ctx);
        boolean dark = "dark".equals(p) || ("auto".equals(p) && systemDark(ctx));
        PackageManager pm = ctx.getPackageManager();
        ComponentName light = new ComponentName(ctx,
                "me.lifebrowser.app.MainActivityLight");
        ComponentName darkC = new ComponentName(ctx,
                "me.lifebrowser.app.MainActivityDark");
        try {
            int lightState = pm.getComponentEnabledSetting(light);
            boolean lightOn = lightState == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    || lightState == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
            if (dark == !lightOn) return; // already correct
            pm.setComponentEnabledSetting(dark ? darkC : light,
                    PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                    PackageManager.DONT_KILL_APP);
            pm.setComponentEnabledSetting(dark ? light : darkC,
                    PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Exception ignored) { }
    }
}
