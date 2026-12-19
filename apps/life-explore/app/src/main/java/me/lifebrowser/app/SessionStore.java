package me.lifebrowser.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.List;

/**
 * Open-tab session restore (2.0.1), shared by both engines so
 * switching kernel / updating / process kill keeps the same tabs.
 * Only normal tabs are stored (incognito never persisted).
 * Format per line: url \t title ; home tab stored as empty url.
 */
public final class SessionStore {

    private SessionStore() { }

    public static void save(Context ctx, List<String[]> tabs, int current, boolean commit) {
        StringBuilder sb = new StringBuilder();
        int cur = 0;
        int idx = 0;
        for (String[] t : tabs) {
            if (idx == current) cur = countLines(sb);
            idx++;
            String url = t[0] == null ? "" : t[0];
            if (MainActivity.HOME_PAGE.equals(url)) url = "";
            if (url.length() > 0 && !url.startsWith("http")) continue;
            String title = t[1] == null ? "" : t[1].replace("\n", " ").replace("\t", " ");
            sb.append(url).append("\t").append(title).append("\n");
        }
        SharedPreferences.Editor ed = ctx
                .getSharedPreferences("life_browser", Context.MODE_PRIVATE).edit()
                .putString("session_tabs", sb.toString())
                .putInt("session_current", cur);
        if (commit) ed.commit(); else ed.apply();
    }

    private static int countLines(StringBuilder sb) {
        int n = 0;
        for (int i = 0; i < sb.length(); i++) if (sb.charAt(i) == '\n') n++;
        return n;
    }

    /** @return list of [url,title]; url "" means start page. */
    public static List<String[]> load(Context ctx) {
        List<String[]> out = new ArrayList<String[]>();
        String raw = ctx.getSharedPreferences("life_browser", Context.MODE_PRIVATE)
                .getString("session_tabs", "");
        if (raw == null || raw.length() == 0) return out;
        for (String line : raw.split("\n")) {
            if (line.length() == 0) continue;
            String[] p = line.split("\t", 2);
            String url = p[0].trim();
            if (url.length() > 0 && !url.startsWith("http")) continue;
            out.add(new String[]{url, p.length > 1 ? p[1] : ""});
            if (out.size() >= 8) break;
        }
        return out;
    }

    public static int current(Context ctx) {
        return ctx.getSharedPreferences("life_browser", Context.MODE_PRIVATE)
                .getInt("session_current", 0);
    }
}
