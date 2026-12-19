package me.lifebrowser.app;

import android.app.Activity;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Native start page (2.0.0): replaces assets/home.html in both engines.
 * Shortcut grid with favicons, most-visited (deduped by host,
 * long-press removes the site), bookmarks. No HTML, no JS bridge.
 * 2.1.7: greeting / subtitle / globe tile / engine row / its own
 * search pill removed — the address bar is the single search entry
 * (always visible, top or bottom per setting) and the search-engine
 * choice lives in Settings only, not on the homepage.
 */
public final class StartPage {

    public interface Callback {
        void onOpen(String input);
        void onRemoveHost(String host);
        void onOpenBookmarks();
    }

    private static final String[][] SHORTCUTS = {
            {"Google", "https://www.google.com/"},
            {"必应国内版", "https://cn.bing.com/"},
            {"维基百科", "https://www.wikipedia.org/"},
            {"GitHub", "https://github.com/"},
            {"YouTube", "https://www.youtube.com/"},
            {"哔哩哔哩", "https://www.bilibili.com/"},
            {"知乎", "https://www.zhihu.com/"},
            {"百度新闻", "https://news.baidu.com/"},
    };

    private final Activity activity;
    private final SharedPreferences prefs;
    private final boolean dark;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScrollView root;
    private LinearLayout content;

    public StartPage(Activity activity, boolean dark, Callback callback) {
        this.activity = activity;
        this.prefs = activity.getSharedPreferences("life_browser", Activity.MODE_PRIVATE);
        this.dark = dark;
        this.callback = callback;
    }

    private int dp(int v) {
        return (int) (v * activity.getResources().getDisplayMetrics().density + 0.5f);
    }
    private int bg() { return dark ? 0xFF101216 : 0xFFF7F8FA; }
    private int surface() { return dark ? 0xFF1B1E25 : 0xFFFFFFFF; }
    private int accent() { return dark ? 0xFFF2F4F7 : 0xFF171A21; }
    private int fg() { return dark ? 0xFFF2F4F7 : 0xFF171A21; }
    private int sub() { return dark ? 0xFF9AA3B2 : 0xFF68707D; }
    private int pill() { return dark ? 0xFF22262F : 0xFFEEF1F5; }

    public View build() {
        root = new ScrollView(activity);
        root.setBackgroundColor(bg());
        root.setFillViewport(true);
        content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(20), dp(22), dp(36));
        root.addView(content);
        refresh();
        return root;
    }

    public void refresh() {
        if (content == null) return;
        content.removeAllViews();

        // 常驻书签页入口 (2.0.1): one tap from the start page, always
        // visible even with zero bookmarks.
        final int bmCount = BookmarkStore.load(activity).size();
        LinearLayout bmRow = new LinearLayout(activity);
        bmRow.setOrientation(LinearLayout.HORIZONTAL);
        bmRow.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bmBg = new GradientDrawable();
        bmBg.setColor(surface());
        bmBg.setCornerRadius(dp(20));
        bmRow.setBackground(bmBg);
        bmRow.setPadding(dp(18), dp(15), dp(18), dp(15));
        bmRow.setElevation(dp(1));
        ImageView bmIcon = new ImageView(activity);
        bmIcon.setImageResource(R.drawable.ic_star);
        bmIcon.setColorFilter(fg());
        bmRow.addView(bmIcon, new LinearLayout.LayoutParams(dp(20), dp(20)));
        TextView bmText = new TextView(activity);
        bmText.setText("常驻书签页（" + bmCount + "）");
        bmText.setTextSize(15);
        bmText.setTextColor(fg());
        bmText.setPadding(dp(12), 0, 0, 0);
        bmRow.addView(bmText, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView bmArrow = new TextView(activity);
        bmArrow.setText("查看全部");
        bmArrow.setTextSize(13);
        bmArrow.setTextColor(sub());
        bmRow.addView(bmArrow);
        bmRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { callback.onOpenBookmarks(); }
        });
        LinearLayout.LayoutParams bmLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        bmLp.topMargin = dp(4);
        content.addView(bmRow, bmLp);

        addSection("常用网站");
        GridLayout grid = newGrid();
        for (String[] s : SHORTCUTS) grid.addView(tile(s[0], s[1], null));
        content.addView(grid);

        List<String[]> most = mostVisited();
        if (!most.isEmpty()) {
            addSection("最常访问（长按删除该站）");
            GridLayout g2 = newGrid();
            for (String[] h : most) g2.addView(tile(h[0], h[1], hostKey(h[1])));
            content.addView(g2);
        }

        List<String[]> bookmarks = BookmarkStore.load(activity);
        if (!bookmarks.isEmpty()) {
            addSection("书签（置顶优先，全部在常驻书签页）");
            GridLayout g3 = newGrid();
            int shown = 0;
            for (String[] b : bookmarks) {
                if (shown++ >= 8) break;
                g3.addView(tile(b[1], b[2], null));
            }
            content.addView(g3);
        }
    }



    private void addSection(String text) {
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(16);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setTextColor(fg());
        t.setPadding(dp(2), dp(30), 0, dp(14));
        content.addView(t);
    }

    private GridLayout newGrid() {
        GridLayout g = new GridLayout(activity);
        g.setColumnCount(4);
        return g;
    }

    private View tile(final String label, final String url, final String removeHost) {
        LinearLayout cell = new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(dp(4), dp(14), dp(4), dp(12));
        GradientDrawable cellBg = new GradientDrawable();
        cellBg.setColor(surface());
        cellBg.setCornerRadius(dp(20));
        cell.setBackground(cellBg);
        cell.setElevation(dp(1));
        int w = (activity.getResources().getDisplayMetrics().widthPixels - dp(40)) / 4;
        GridLayout.LayoutParams cellLp = new GridLayout.LayoutParams(
                new android.view.ViewGroup.LayoutParams(w - dp(8),
                        android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
        cellLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        cell.setLayoutParams(cellLp);

        final ImageView icon = new ImageView(activity);
        GradientDrawable circle = new GradientDrawable();
        circle.setCornerRadius(dp(15));
        circle.setColor(dark ? 0xFF22262F : 0xFFEEF1F5);
        icon.setBackground(circle);
        icon.setPadding(dp(13), dp(13), dp(13), dp(13));
        icon.setImageResource(R.drawable.ic_globe);
        icon.setColorFilter(accent());
        cell.addView(icon, new LinearLayout.LayoutParams(dp(50), dp(50)));
        loadFavicon(icon, url);

        TextView tv = new TextView(activity);
        tv.setText(label == null || label.length() == 0 ? hostKey(url) : label);
        tv.setTextSize(12);
        tv.setTextColor(fg());
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setPadding(0, dp(6), 0, 0);
        cell.addView(tv);

        cell.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { callback.onOpen(url); }
        });
        if (removeHost != null) {
            cell.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    callback.onRemoveHost(removeHost);
                    Toast.makeText(activity, "已从最常访问删除 " + removeHost,
                            Toast.LENGTH_SHORT).show();
                    refresh();
                    return true;
                }
            });
        }
        return cell;
    }

    private void loadFavicon(final ImageView icon, String url) {
        final String host = hostKey(url);
        if (host == null || host.length() == 0 || !host.contains(".")) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection)
                            new URL("https://" + host + "/favicon.ico").openConnection();
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(4000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0");
                    InputStream in = c.getInputStream();
                    final Bitmap bmp = BitmapFactory.decodeStream(in);
                    in.close();
                    if (bmp != null) main.post(new Runnable() {
                        @Override public void run() {
                            icon.setColorFilter(null);
                            icon.setImageBitmap(bmp);
                        }
                    });
                } catch (Exception ignored) { }
            }
        }).start();
    }

    static String hostKey(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return url == null ? "" : url;
            host = host.toLowerCase();
            if (host.startsWith("www.")) host = host.substring(4);
            return host;
        } catch (Exception e) { return url == null ? "" : url; }
    }

    private List<String[]> loadHistory() {
        List<String[]> out = new ArrayList<String[]>();
        String raw = prefs.getString("history", "");
        if (raw.length() == 0) return out;
        for (String line : raw.split("\n")) {
            String[] p = line.split("\t", 2);
            if (p.length == 2) out.add(p);
        }
        return out;
    }


    /** Deduped by host, ranked by visits then recency, cap 8. */
    private List<String[]> mostVisited() {
        LinkedHashMap<String, String[]> byHost = new LinkedHashMap<String, String[]>();
        final HashMap<String, Integer> counts = new HashMap<String, Integer>();
        final HashMap<String, Integer> recency = new HashMap<String, Integer>();
        int idx = 0;
        for (String[] h : loadHistory()) {
            idx++;
            if (h[1] == null || !h[1].startsWith("http")) continue;
            String t = h[0] == null ? "" : h[0].trim();
            if (t.equals("网页无法打开") || t.equals("页面无法打开")
                    || t.startsWith("Coming soon")) continue;
            String key = hostKey(h[1]);
            Integer c = counts.get(key);
            counts.put(key, c == null ? 1 : c + 1);
            if (!byHost.containsKey(key)) {
                byHost.put(key, h);
                recency.put(key, idx);
            }
        }
        List<String> keys = new ArrayList<String>(byHost.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) {
                int ca = counts.get(a), cb = counts.get(b);
                if (ca != cb) return cb - ca;
                return recency.get(a) - recency.get(b);
            }
        });
        List<String[]> out = new ArrayList<String[]>();
        for (String k : keys) {
            if (out.size() >= 8) break;
            out.add(byHost.get(k));
        }
        return out;
    }
}
