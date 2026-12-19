package me.lifebrowser.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared bookmarks storage for both engines / both editions.
 * Format per line: folder \t title \t url [\t pinned(1/0)]
 * The pinned column is optional so pre-2.0.1 data loads unchanged.
 * Writes use commit() (not apply()) so a bookmark survives an
 * immediate process kill / update.
 */
public final class BookmarkStore {

    private BookmarkStore() { }

    public static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("life_browser", Context.MODE_PRIVATE);
    }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace("\n", " ").replace("\t", " ").trim();
    }

    /** Pinned first, then stored order (newest first). */
    public static List<String[]> load(Context ctx) {
        List<String[]> out = new ArrayList<String[]>();
        String raw = prefs(ctx).getString("bookmarks", "");
        if (raw == null || raw.length() == 0) return out;
        for (String line : raw.split("\n")) {
            if (line.trim().length() == 0) continue;
            String[] p = line.split("\t", 4);
            if (p.length >= 3 && p[2].startsWith("http")) {
                out.add(new String[]{p[0], p[1], p[2],
                        p.length >= 4 && "1".equals(p[3].trim()) ? "1" : "0"});
            }
        }
        Collections.sort(out, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) {
                return "1".equals(b[3]) ? ("1".equals(a[3]) ? 0 : 1)
                        : ("1".equals(a[3]) ? -1 : 0);
            }
        });
        return out;
    }

    public static boolean save(Context ctx, List<String[]> list) {
        StringBuilder sb = new StringBuilder();
        for (String[] e : list) {
            sb.append(clean(e[0].length() == 0 ? "默认收藏夹" : e[0])).append("\t")
              .append(clean(e[1].length() == 0 ? e[2] : e[1])).append("\t")
              .append(e[2].trim()).append("\t")
              .append(e.length >= 4 && "1".equals(e[3]) ? "1" : "0").append("\n");
        }
        return prefs(ctx).edit().putString("bookmarks", sb.toString()).commit();
    }

    public static boolean isBookmarked(Context ctx, String url) {
        if (url == null) return false;
        for (String[] e : load(ctx)) if (e[2].equals(url)) return true;
        return false;
    }

    /** @return true if added, false if already present. */
    public static boolean add(Context ctx, String folder, String title, String url) {
        if (url == null || !url.startsWith("http")) return false;
        List<String[]> list = load(ctx);
        for (String[] e : list) if (e[2].equals(url)) return false;
        list.add(0, new String[]{
                folder == null || folder.trim().length() == 0 ? "默认收藏夹" : folder.trim(),
                title == null || title.trim().length() == 0 ? url : title.trim(),
                url, "0"});
        save(ctx, list);
        return true;
    }

    public static boolean remove(Context ctx, String url) {
        List<String[]> list = load(ctx);
        boolean removed = false;
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i)[2].equals(url)) { list.remove(i); removed = true; }
        }
        if (removed) save(ctx, list);
        return removed;
    }

    private static String jsonEsc(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", " ").replace("\r", " ").replace("\t", " ");
    }

    private static String htmlEsc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Netscape bookmark HTML (Chrome/Firefox importable) + JSON in comment-free form. */
    public static String exportHtml(Context ctx) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE NETSCAPE-Bookmark-file-1>\n")
          .append("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">\n")
          .append("<TITLE>Life Explore 书签</TITLE>\n<H1>Life Explore 书签</H1>\n<DL><p>\n");
        for (String[] e : load(ctx)) {
            sb.append("    <DT><A HREF=\"").append(htmlEsc(e[2]))
              .append("\" LIFE_FOLDER=\"").append(htmlEsc(e[0]))
              .append("\" LIFE_PINNED=\"").append(e[3]).append("\">")
              .append(htmlEsc(e[1])).append("</A>\n");
        }
        sb.append("</DL><p>\n");
        return sb.toString();
    }

    public static String exportJson(Context ctx) {
        StringBuilder sb = new StringBuilder("{\"bookmarks\":[");
        boolean first = true;
        for (String[] e : load(ctx)) {
            if (!first) sb.append(",");
            first = false;
            sb.append("{\"folder\":\"").append(jsonEsc(e[0]))
              .append("\",\"title\":\"").append(jsonEsc(e[1]))
              .append("\",\"url\":\"").append(jsonEsc(e[2]))
              .append("\",\"pinned\":").append("1".equals(e[3])).append("}");
        }
        return sb.append("]}").toString();
    }

    private static String unescape(String s) {
        if (s == null) return "";
        return s.replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&amp;", "&")
                .replace("\\\"", "\"").replace("\\/", "/").replace("\\\\", "\\")
                .replaceAll("<[^>]+>", "").trim();
    }

    /**
     * Import Netscape HTML or our JSON. Existing URLs are kept
     * (dedupe by URL). @return number newly added, -1 on parse failure.
     */
    public static int importText(Context ctx, String text) {
        if (text == null || text.trim().length() == 0) return -1;
        List<String[]> incoming = new ArrayList<String[]>();
        // HTML: <A HREF="url" ...>title</A>
        Matcher m = Pattern.compile(
                "<A\\s+[^>]*HREF\\s*=\\s*\"([^\"]+)\"[^>]*>(.*?)</A>",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(text);
        while (m.find()) {
            String url = unescape(m.group(1));
            if (!url.startsWith("http")) continue;
            String whole = m.group(0);
            String folder = "导入书签";
            Matcher fm = Pattern.compile("LIFE_FOLDER\\s*=\\s*\"([^\"]*)\"",
                    Pattern.CASE_INSENSITIVE).matcher(whole);
            if (fm.find() && fm.group(1).length() > 0) folder = unescape(fm.group(1));
            String pinned = whole.toUpperCase().contains("LIFE_PINNED=\"1\"") ? "1" : "0";
            String title = unescape(m.group(2));
            incoming.add(new String[]{folder,
                    title.length() == 0 ? url : title, url, pinned});
        }
        if (incoming.isEmpty()) {
            // JSON objects with url/title/folder in any order: pull urls,
            // then look backwards/forwards in the same object chunk.
            Matcher um = Pattern.compile("\"url\"\\s*:\\s*\"([^\"]+)\"").matcher(text);
            while (um.find()) {
                String url = unescape(um.group(1));
                if (!url.startsWith("http")) continue;
                int from = Math.max(0, text.lastIndexOf('{', um.start()));
                int to = text.indexOf('}', um.end());
                if (to < 0) to = text.length();
                String chunk = text.substring(from, to);
                String title = url, folder = "导入书签";
                Matcher tm = Pattern.compile("\"title\"\\s*:\\s*\"([^\"]*)\"").matcher(chunk);
                if (tm.find() && tm.group(1).length() > 0) title = unescape(tm.group(1));
                Matcher fm2 = Pattern.compile("\"folder\"\\s*:\\s*\"([^\"]*)\"").matcher(chunk);
                if (fm2.find() && fm2.group(1).length() > 0) folder = unescape(fm2.group(1));
                String pinned = chunk.contains("\"pinned\":true")
                        || chunk.contains("\"pinned\": true") ? "1" : "0";
                incoming.add(new String[]{folder, title, url, pinned});
            }
        }
        if (incoming.isEmpty()) return -1;
        List<String[]> list = load(ctx);
        int added = 0;
        for (String[] e : incoming) {
            boolean exists = false;
            for (String[] cur : list) if (cur[2].equals(e[2])) { exists = true; break; }
            if (!exists) { list.add(e); added++; }
        }
        if (added > 0) save(ctx, list);
        return added;
    }
}
