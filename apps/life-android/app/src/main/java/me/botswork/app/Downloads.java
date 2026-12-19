package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.webkit.CookieManager;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-app download manager (Life). Replaces the old fire-and-forget
 * system DownloadManager hand-off, which gave the user no list, no
 * progress, no pause/retry and silently failed on blob:/data: links
 * and on anything needing the page's cookies.
 *
 * Engine: own HTTP threads (max 3), manual redirects so cookies are
 * re-read per hop from the WebView cookie store, Range resume with
 * If-Range, pause/cancel flags checked per chunk. Files land in the
 * public Download/Life folder through MediaStore on Android 10+
 * (visible in the system Files/Downloads, no storage permission);
 * older Android falls back to the app external files dir served
 * through DownloadFileProvider. Records persist as JSON in the
 * private files dir; cookies are never persisted (re-read live).
 *
 * A foreground DownloadService keeps the process alive while any
 * download is active and carries pause/resume/cancel actions.
 */
public final class Downloads {

    public static final String ST_QUEUED = "queued";
    public static final String ST_RUNNING = "running";
    public static final String ST_PAUSED = "paused";
    public static final String ST_FAILED = "failed";
    public static final String ST_DONE = "done";
    public static final String ST_CANCELLED = "cancelled";

    public static final int ENQ_STARTED = 0;
    public static final int ENQ_ALREADY_ACTIVE = 1;
    public static final int ENQ_ALREADY_DONE = 2;

    private static final int MAX_PARALLEL = 3;
    private static final String CHANNEL = "mlf_downloads";
    private static final long BLOB_CAP = 96L * 1024 * 1024;

    public static final class Item {
        public String id, url, name, mime, status, error, uri, path, ua, referer, etag;
        public long total = -1, done = 0, created = 0, speed = 0;
        volatile boolean pauseFlag, cancelFlag;
        volatile HttpURLConnection conn;

        public boolean isApk() {
            return "application/vnd.android.package-archive".equals(mime)
                    || (name != null && name.toLowerCase(Locale.US).endsWith(".apk"));
        }
        public boolean active() {
            return ST_QUEUED.equals(status) || ST_RUNNING.equals(status);
        }
        JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("url", url); o.put("name", name);
            o.put("mime", mime); o.put("status", status); o.put("error", error);
            o.put("uri", uri); o.put("path", path); o.put("ua", ua);
            o.put("referer", referer); o.put("etag", etag);
            o.put("total", total); o.put("done", done); o.put("created", created);
            return o;
        }
        static Item fromJson(JSONObject o) {
            Item it = new Item();
            it.id = o.optString("id"); it.url = o.optString("url");
            it.name = o.optString("name"); it.mime = o.optString("mime");
            it.status = o.optString("status", ST_FAILED);
            it.error = o.optString("error"); it.uri = o.optString("uri");
            it.path = o.optString("path"); it.ua = o.optString("ua");
            it.referer = o.optString("referer"); it.etag = o.optString("etag");
            it.total = o.optLong("total", -1); it.done = o.optLong("done", 0);
            it.created = o.optLong("created", 0);
            // A download that was running when the process died is
            // resumable, not lost: park it as paused.
            if (ST_RUNNING.equals(it.status) || ST_QUEUED.equals(it.status)) {
                it.status = ST_PAUSED;
            }
            return it;
        }
    }

    private static Downloads instance;
    private final Context app;
    private final List<Item> items = new ArrayList<Item>();
    private final ConcurrentHashMap<String, Item> byId =
            new ConcurrentHashMap<String, Item>();
    private boolean loaded = false;

    private Downloads(Context ctx) { app = ctx.getApplicationContext(); }

    public static synchronized Downloads get(Context ctx) {
        if (instance == null) instance = new Downloads(ctx);
        instance.ensureLoaded();
        return instance;
    }

    // ---------------- store ----------------

    private File storeFile() { return new File(app.getFilesDir(), "downloads.json"); }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        try {
            File f = storeFile();
            if (!f.exists()) return;
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] buf = new byte[(int) Math.min(f.length(), 4 * 1024 * 1024)];
            int n = in.read(buf); in.close();
            if (n <= 0) return;
            JSONArray arr = new JSONArray(new String(buf, 0, n, "UTF-8"));
            for (int i = 0; i < arr.length(); i++) {
                Item it = Item.fromJson(arr.getJSONObject(i));
                if (it.id.length() == 0) continue;
                items.add(it); byId.put(it.id, it);
            }
        } catch (Exception ignored) {}
    }

    private synchronized void saveLocked() {
        try {
            JSONArray arr = new JSONArray();
            for (Item it : items) arr.put(it.toJson());
            File tmp = new File(app.getFilesDir(), "downloads.json.tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            out.write(arr.toString().getBytes("UTF-8"));
            out.close();
            if (!tmp.renameTo(storeFile())) {
                FileOutputStream out2 = new FileOutputStream(storeFile());
                out2.write(arr.toString().getBytes("UTF-8"));
                out2.close(); tmp.delete();
            }
        } catch (Exception ignored) {}
    }

    public synchronized List<Item> list() {
        List<Item> copy = new ArrayList<Item>(items);
        java.util.Collections.sort(copy, new java.util.Comparator<Item>() {
            @Override public int compare(Item a, Item b) {
                return Long.compare(b.created, a.created);
            }
        });
        return copy;
    }

    public Item byId(String id) { return id == null ? null : byId.get(id); }

    public synchronized int activeCount() {
        int n = 0;
        for (Item it : items) if (it.active()) n++;
        return n;
    }

    // ---------------- enqueue ----------------

    /**
     * @return ENQ_* ; on ENQ_ALREADY_DONE the caller may offer
     * open / download-again (force=true skips the duplicate check).
     */
    public int enqueue(String url, String ua, String disposition,
                       String mime, String referer, boolean force) {
        if (url == null || url.length() == 0) return ENQ_STARTED;
        synchronized (this) {
            if (!force) {
                for (Item it : items) {
                    if (url.equals(it.url)) {
                        if (it.active() || ST_PAUSED.equals(it.status)) {
                            return ENQ_ALREADY_ACTIVE;
                        }
                        if (ST_DONE.equals(it.status) && fileExists(it)) {
                            return ENQ_ALREADY_DONE;
                        }
                    }
                }
            }
            Item it = new Item();
            it.id = UUID.randomUUID().toString();
            it.url = url; it.ua = ua == null ? "" : ua;
            it.referer = referer == null ? "" : referer;
            it.mime = cleanMime(mime);
            it.name = guessName(url, disposition, it.mime);
            if (it.mime.length() == 0) it.mime = mimeForName(it.name);
            it.status = ST_QUEUED; it.error = ""; it.uri = ""; it.path = "";
            it.etag = ""; it.created = System.currentTimeMillis();
            items.add(it); byId.put(it.id, it);
            saveLocked();
        }
        pump();
        return ENQ_STARTED;
    }

    /** Save an in-page blob:/data: payload already decoded by the page. */
    public void enqueueBytes(String name, String mime, byte[] data, String srcUrl) {
        Item it = new Item();
        it.id = UUID.randomUUID().toString();
        it.url = srcUrl == null ? "" : srcUrl;
        it.name = sanitize(name == null || name.length() == 0 ? "download" : name);
        it.mime = cleanMime(mime);
        if (it.mime.length() == 0) it.mime = mimeForName(it.name);
        it.status = ST_RUNNING; it.error = ""; it.uri = ""; it.path = "";
        it.ua = ""; it.referer = ""; it.etag = "";
        it.total = data.length; it.done = 0;
        it.created = System.currentTimeMillis();
        synchronized (this) { items.add(it); byId.put(it.id, it); saveLocked(); }
        final byte[] payload = data;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    OutputStream out = openTarget(it, false);
                    out.write(payload); out.flush(); out.close();
                    it.done = payload.length;
                    finishOk(it);
                } catch (Exception e) {
                    fail(it, String.valueOf(e.getMessage()));
                }
            }
        }, "mlf-download-blob").start();
    }

    public static boolean blobTooBig(long bytes) { return bytes > BLOB_CAP; }

    // ---------------- controls ----------------

    public void pause(String id) {
        Item it = byId(id); if (it == null) return;
        it.pauseFlag = true;
        if (ST_QUEUED.equals(it.status)) {
            it.status = ST_PAUSED; saveSoon(); notifyItem(it);
        }
        HttpURLConnection c = it.conn;
        // Disconnect so a stalled read unblocks now, not at the
        // 60s read timeout; the catch path parks it as paused.
        if (c != null) { try { c.disconnect(); } catch (Exception ignored) {} }
    }

    public void resume(String id) {
        Item it = byId(id); if (it == null) return;
        if (ST_DONE.equals(it.status) || it.active()) return;
        it.pauseFlag = false; it.cancelFlag = false; it.error = "";
        it.status = ST_QUEUED; saveSoon(); notifyItem(it);
        pump();
    }

    public void cancel(String id) {
        Item it = byId(id); if (it == null) return;
        it.cancelFlag = true;
        HttpURLConnection c = it.conn;
        if (c != null) { try { c.disconnect(); } catch (Exception ignored) {} }
        if (!ST_RUNNING.equals(it.status)) {
            deletePartial(it);
            it.status = ST_CANCELLED; it.done = 0; it.speed = 0;
            saveSoon(); notifyItem(it); pump();
        }
    }

    /** Remove the record; optionally delete the downloaded file too. */
    public void remove(String id, boolean deleteFile) {
        Item it = byId(id); if (it == null) return;
        it.cancelFlag = true;
        if (deleteFile) deletePartial(it);
        synchronized (this) {
            items.remove(it); byId.remove(it.id); saveLocked();
        }
        cancelNotification(it);
    }

    public void clearFinished() {
        synchronized (this) {
            List<Item> keep = new ArrayList<Item>();
            for (Item it : items) {
                if (ST_DONE.equals(it.status) || ST_CANCELLED.equals(it.status)
                        || ST_FAILED.equals(it.status)) {
                    byId.remove(it.id); cancelNotification(it);
                } else keep.add(it);
            }
            items.clear(); items.addAll(keep); saveLocked();
        }
    }

    private void saveSoon() { synchronized (this) { saveLocked(); } }

    // ---------------- engine ----------------

    private void pump() {
        List<Item> start = new ArrayList<Item>();
        synchronized (this) {
            int running = 0;
            for (Item it : items) if (ST_RUNNING.equals(it.status)) running++;
            for (Item it : items) {
                if (running >= MAX_PARALLEL) break;
                if (ST_QUEUED.equals(it.status)) {
                    it.status = ST_RUNNING; running++; start.add(it);
                }
            }
            if (!start.isEmpty()) saveLocked();
        }
        for (final Item it : start) {
            new Thread(new Runnable() {
                @Override public void run() { runDownload(it); }
            }, "mlf-download").start();
        }
        if (activeCount() > 0) DownloadService.ensureRunning(app);
    }

    private void runDownload(Item it) {
        notifyItem(it);
        try {
            if (it.url.startsWith("data:")) { runDataUrl(it); return; }
            long offset = it.done;
            if (offset > 0 && !partialExists(it)) offset = 0;
            HttpURLConnection conn = openFollowingRedirects(it, offset);
            it.conn = conn;
            int code = conn.getResponseCode();
            if (code == 416 && it.total > 0 && offset >= it.total) {
                conn.disconnect(); finishOk(it); return;
            }
            boolean append = false;
            if (code == 206) {
                append = offset > 0;
                long len = conn.getContentLength();
                if (len >= 0) it.total = offset + len;
            } else if (code >= 200 && code < 300) {
                append = false; offset = 0; it.done = 0;
                long len = conn.getContentLength();
                it.total = len >= 0 ? len : -1;
            } else {
                String msg = "HTTP " + code;
                conn.disconnect();
                fail(it, msg); return;
            }
            String etag = conn.getHeaderField("ETag");
            if (etag != null) it.etag = etag;
            String cd = conn.getHeaderField("Content-Disposition");
            if (cd != null && (it.name == null || it.name.startsWith("download"))) {
                String better = nameFromDisposition(cd);
                if (better != null && better.length() > 0) it.name = better;
            }
            String ctype = cleanMime(conn.getContentType());
            if (ctype.length() > 0 && !"application/octet-stream".equals(ctype)) {
                it.mime = ctype;
            }
            if (it.isApk()) it.mime = "application/vnd.android.package-archive";
            saveSoon();

            InputStream in = new BufferedInputStream(conn.getInputStream(), 64 * 1024);
            OutputStream out = new BufferedOutputStream(openTarget(it, append), 64 * 1024);
            byte[] buf = new byte[64 * 1024];
            long lastNotify = 0, lastBytes = it.done, lastTime = System.currentTimeMillis();
            int n;
            while ((n = in.read(buf)) != -1) {
                if (it.cancelFlag || it.pauseFlag) break;
                out.write(buf, 0, n);
                it.done += n;
                long now = System.currentTimeMillis();
                if (now - lastTime >= 1000) {
                    it.speed = Math.max(0, (it.done - lastBytes) * 1000 / (now - lastTime));
                    lastBytes = it.done; lastTime = now;
                }
                if (now - lastNotify >= 700) { lastNotify = now; notifyItem(it); }
            }
            out.flush(); out.close(); in.close(); conn.disconnect();
            it.conn = null; it.speed = 0;
            if (it.cancelFlag) {
                deletePartial(it);
                it.status = ST_CANCELLED; it.done = 0;
                saveSoon(); notifyItem(it);
            } else if (it.pauseFlag) {
                it.pauseFlag = false;
                it.status = ST_PAUSED;
                saveSoon(); notifyItem(it);
            } else if (it.total > 0 && it.done < it.total) {
                fail(it, "connection closed early (" + it.done + "/" + it.total + ")");
            } else {
                finishOk(it);
            }
        } catch (Exception e) {
            it.conn = null; it.speed = 0;
            if (it.cancelFlag) {
                deletePartial(it);
                it.status = ST_CANCELLED; it.done = 0;
                saveSoon(); notifyItem(it);
            } else if (it.pauseFlag) {
                it.pauseFlag = false; it.status = ST_PAUSED;
                saveSoon(); notifyItem(it);
            } else {
                String m = e.getMessage();
                fail(it, m == null ? e.getClass().getSimpleName() : m);
            }
        } finally {
            pump();
            if (activeCount() == 0) DownloadService.stop(app);
        }
    }

    private void runDataUrl(Item it) throws Exception {
        int comma = it.url.indexOf(',');
        if (comma < 0) { fail(it, "bad data URL"); return; }
        String head = it.url.substring(5, comma);
        String body = it.url.substring(comma + 1);
        byte[] data;
        if (head.toLowerCase(Locale.US).contains(";base64")) {
            data = Base64.decode(body, Base64.DEFAULT);
        } else {
            data = URLDecoder.decode(body, "UTF-8").getBytes("UTF-8");
        }
        if (blobTooBig(data.length)) { fail(it, "file too large"); return; }
        it.total = data.length;
        OutputStream out = openTarget(it, false);
        out.write(data); out.flush(); out.close();
        it.done = data.length;
        finishOk(it);
    }

    private HttpURLConnection openFollowingRedirects(Item it, long offset)
            throws Exception {
        String url = it.url;
        // Ride the same in-app proxy as the WebView; a direct
        // connection would hang on a non-free network while the
        // page itself loaded fine through the proxy.
        ProxyManager.awaitReady(app, 8000);
        java.net.Proxy proxy = ProxyManager.httpProxy(app);
        for (int hop = 0; hop < 8; hop++) {
            HttpURLConnection c = (HttpURLConnection)
                    new URL(url).openConnection(proxy);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (it.ua != null && it.ua.length() > 0) {
                c.setRequestProperty("User-Agent", it.ua);
            }
            if (it.referer != null && it.referer.length() > 0) {
                c.setRequestProperty("Referer", it.referer);
            }
            try {
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null && cookie.length() > 0) {
                    c.setRequestProperty("Cookie", cookie);
                }
            } catch (Exception ignored) {}
            if (offset > 0) {
                c.setRequestProperty("Range", "bytes=" + offset + "-");
                if (it.etag != null && it.etag.length() > 0) {
                    c.setRequestProperty("If-Range", it.etag);
                }
            }
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null) throw new java.io.IOException("redirect without location");
                url = new URL(new URL(url), loc).toString();
                continue;
            }
            return c;
        }
        throw new java.io.IOException("too many redirects");
    }

    private void finishOk(Item it) {
        publish(it);
        it.status = ST_DONE; it.error = ""; it.speed = 0;
        if (it.total < 0) it.total = it.done;
        saveSoon();
        notifyItem(it);
        DownloadService.maybeStop(app);
    }

    private void fail(Item it, String msg) {
        it.status = ST_FAILED; it.error = msg == null ? "" : msg; it.speed = 0;
        saveSoon();
        notifyItem(it);
        DownloadService.maybeStop(app);
    }

    // ---------------- storage ----------------

    public String storageLabel() {
        return Build.VERSION.SDK_INT >= 29 ? "Download/Life"
                : "Android/data/" + app.getPackageName() + "/files/Download";
    }

    private boolean useMediaStore() { return Build.VERSION.SDK_INT >= 29; }

    private OutputStream openTarget(Item it, boolean append) throws Exception {
        if (useMediaStore()) {
            if (it.uri == null || it.uri.length() == 0) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.DISPLAY_NAME, it.name);
                if (it.mime != null && it.mime.length() > 0) {
                    v.put(MediaStore.Downloads.MIME_TYPE, it.mime);
                }
                v.put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/Life");
                v.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = app.getContentResolver().insert(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                if (uri == null) throw new java.io.IOException("cannot create file");
                it.uri = uri.toString(); it.path = "";
                saveSoon();
                return app.getContentResolver().openOutputStream(uri, "wt");
            }
            Uri uri = Uri.parse(it.uri);
            OutputStream out;
            try {
                out = app.getContentResolver()
                        .openOutputStream(uri, append ? "wa" : "wt");
            } catch (Exception e) {
                if (append) {
                    // Append unsupported for this item: drop the
                    // partial so the next retry starts clean
                    // instead of failing forever at the same spot.
                    deletePartial(it); it.done = 0; saveSoon();
                }
                throw e;
            }
            if (out == null) throw new java.io.IOException("cannot open file");
            return out;
        }
        File dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(app.getFilesDir(), "Download");
        if (!dir.exists()) dir.mkdirs();
        File f;
        if (it.path != null && it.path.length() > 0) {
            f = new File(it.path);
        } else {
            f = uniqueFile(dir, it.name);
            it.path = f.getAbsolutePath();
            it.uri = DownloadFileProvider.uriFor(app, f).toString();
            saveSoon();
        }
        return new FileOutputStream(f, append);
    }

    private void publish(Item it) {
        if (useMediaStore() && it.uri != null && it.uri.length() > 0) {
            try {
                ContentValues v = new ContentValues();
                v.put(MediaStore.Downloads.IS_PENDING, 0);
                // MediaStore may have renamed on collision; adopt the
                // real display name so the list matches the file.
                app.getContentResolver().update(Uri.parse(it.uri), v, null, null);
                Cursor c = app.getContentResolver().query(Uri.parse(it.uri),
                        new String[]{MediaStore.Downloads.DISPLAY_NAME}, null, null, null);
                if (c != null) {
                    if (c.moveToFirst() && !c.isNull(0)) it.name = c.getString(0);
                    c.close();
                }
            } catch (Exception ignored) {}
        }
    }

    private boolean partialExists(Item it) {
        return fileExists(it);
    }

    public boolean fileExists(Item it) {
        try {
            if (it.path != null && it.path.length() > 0) {
                return new File(it.path).exists();
            }
            if (it.uri != null && it.uri.length() > 0) {
                Cursor c = app.getContentResolver().query(Uri.parse(it.uri),
                        new String[]{MediaStore.Downloads._ID}, null, null, null);
                if (c == null) return false;
                boolean ok = c.moveToFirst(); c.close();
                return ok;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private void deletePartial(Item it) {
        try {
            if (it.path != null && it.path.length() > 0) new File(it.path).delete();
            if (useMediaStore() && it.uri != null && it.uri.length() > 0) {
                app.getContentResolver().delete(Uri.parse(it.uri), null, null);
            }
        } catch (Exception ignored) {}
        it.uri = ""; it.path = "";
    }

    private static File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int i = 1; i < 1000; i++) {
            f = new File(dir, base + " (" + i + ")" + ext);
            if (!f.exists()) return f;
        }
        return f;
    }

    // ---------------- file actions ----------------

    public Uri fileUri(Item it) {
        if (it.uri != null && it.uri.length() > 0) return Uri.parse(it.uri);
        if (it.path != null && it.path.length() > 0) {
            return DownloadFileProvider.uriFor(app, new File(it.path));
        }
        return null;
    }

    public void openFile(Activity act, Item it) {
        Uri uri = fileUri(it);
        if (uri == null || !fileExists(it)) {
            Toast.makeText(act, t(act, S_NO_FILE), Toast.LENGTH_LONG).show();
            return;
        }
        if (it.isApk()) { installApk(act, it); return; }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, it.mime == null || it.mime.length() == 0
                ? "*/*" : it.mime);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            act.startActivity(i);
        } catch (Exception e) {
            try {
                act.startActivity(Intent.createChooser(i, it.name));
            } catch (Exception e2) {
                Toast.makeText(act, t(act, S_NO_APP), Toast.LENGTH_LONG).show();
            }
        }
    }

    public void installApk(final Activity act, final Item it) {
        if (Build.VERSION.SDK_INT >= 26
                && !act.getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(act)
                    .setTitle(t(act, S_INSTALL))
                    .setMessage(t(act, S_ALLOW_INSTALL))
                    .setPositiveButton(t(act, S_GO_SETTINGS),
                            new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    try {
                                        act.startActivity(new Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                Uri.parse("package:" + act.getPackageName())));
                                    } catch (Exception ignored) {}
                                }
                            })
                    .setNegativeButton(t(act, S_LATER), null)
                    .show();
            return;
        }
        Uri uri = fileUri(it);
        if (uri == null) return;
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            act.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(act, t(act, S_NO_APP), Toast.LENGTH_LONG).show();
        }
    }

    /** APK finished: ask before jumping into the system installer. */
    public void promptInstall(final Activity act, final Item it) {
        if (act.isFinishing()) return;
        new AlertDialog.Builder(act)
                .setTitle(t(act, S_DONE_ST))
                .setMessage(String.format(t(act, S_INSTALL_PROMPT), it.name))
                .setPositiveButton(t(act, S_INSTALL_NOW),
                        new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                installApk(act, it);
                            }
                        })
                .setNegativeButton(t(act, S_LATER), null)
                .show();
    }

    public void shareFile(Activity act, Item it) {
        Uri uri = fileUri(it);
        if (uri == null || !fileExists(it)) {
            Toast.makeText(act, t(act, S_NO_FILE), Toast.LENGTH_LONG).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(it.mime == null || it.mime.length() == 0 ? "*/*" : it.mime);
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            act.startActivity(Intent.createChooser(i, it.name));
        } catch (Exception e) {
            Toast.makeText(act, t(act, S_NO_APP), Toast.LENGTH_LONG).show();
        }
    }

    public void copyLink(Context ctx, Item it) {
        ClipboardManager cm = (ClipboardManager)
                ctx.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("link", it.url));
            Toast.makeText(ctx, t(ctx, S_COPIED), Toast.LENGTH_SHORT).show();
        }
    }

    /**
     * Failure fallback: hand the link to the bot. The prompt is
     * copied and also pre-filled into the composer (never auto-sent;
     * the user reviews and taps send).
     */
    public void askBot(Activity act, Item it) {
        String prompt = String.format(t(act, S_ASK_PROMPT),
                it.url, it.error == null || it.error.length() == 0 ? "-" : it.error);
        ClipboardManager cm = (ClipboardManager)
                act.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("ask", prompt));
        Toast.makeText(act, t(act, S_ASK_COPIED), Toast.LENGTH_LONG).show();
        Intent i = new Intent(act, WebActivity.class);
        i.putExtra(WebActivity.EXTRA_MAIN, true);
        // No EXTRA_URL: an existing main WebView must not reload
        // (that would drop the composer we are about to prefill).
        i.putExtra(WebActivity.EXTRA_ASK_TEXT, prompt);
        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        act.startActivity(i);
    }

    public void openList(Context ctx) {
        Intent i = new Intent(ctx, DownloadsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }

    // ---------------- notifications ----------------

    private NotificationManager nm() {
        return (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private void ensureChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager m = nm();
            if (m != null && m.getNotificationChannel(CHANNEL) == null) {
                m.createNotificationChannel(new NotificationChannel(CHANNEL,
                        t(app, S_TITLE), NotificationManager.IMPORTANCE_LOW));
            }
        }
    }

    private PendingIntent serviceIntent(String action, String id, int req) {
        Intent i = new Intent(app, DownloadService.class);
        i.setAction(action);
        i.putExtra("id", id);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getService(app, req, i, flags);
    }

    private PendingIntent listIntent(int req) {
        Intent i = new Intent(app, DownloadsActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(app, req, i, flags);
    }

    static int notifId(Item it) { return 7000 + Math.abs(it.id.hashCode() % 2000); }

    void notifyItem(Item it) {
        try {
            ensureChannel();
            NotificationManager m = nm();
            if (m == null) return;
            if (ST_CANCELLED.equals(it.status)) { m.cancel(notifId(it)); return; }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(app, CHANNEL)
                    : new Notification.Builder(app);
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(it.name)
                    .setContentIntent(listIntent(notifId(it)))
                    .setOnlyAlertOnce(true);
            String lang = langOf(app);
            if (ST_RUNNING.equals(it.status) || ST_QUEUED.equals(it.status)) {
                b.setOngoing(true);
                if (it.total > 0) {
                    b.setProgress(100, (int) (it.done * 100 / it.total), false);
                    b.setContentText(pct(it) + "% · " + fmtSize(it.done)
                            + " / " + fmtSize(it.total)
                            + (it.speed > 0 ? " · " + fmtSize(it.speed) + "/s" : ""));
                } else {
                    b.setProgress(0, 0, true);
                    b.setContentText(fmtSize(it.done));
                }
                b.addAction(0, t(app, S_PAUSE),
                        serviceIntent(DownloadService.ACT_PAUSE, it.id, notifId(it) * 3));
                b.addAction(0, t(app, S_CANCEL),
                        serviceIntent(DownloadService.ACT_CANCEL, it.id, notifId(it) * 3 + 1));
            } else if (ST_PAUSED.equals(it.status)) {
                b.setContentText(t(app, S_PAUSED_ST) + " · " + fmtSize(it.done)
                        + (it.total > 0 ? " / " + fmtSize(it.total) : ""));
                if (it.total > 0) b.setProgress(100, pct(it), false);
                b.addAction(0, t(app, S_RESUME),
                        serviceIntent(DownloadService.ACT_RESUME, it.id, notifId(it) * 3));
                b.addAction(0, t(app, S_CANCEL),
                        serviceIntent(DownloadService.ACT_CANCEL, it.id, notifId(it) * 3 + 1));
            } else if (ST_DONE.equals(it.status)) {
                b.setSmallIcon(android.R.drawable.stat_sys_download_done);
                b.setContentText(t(app, S_DONE_ST) + " · " + fmtSize(it.done)
                        + " · " + storageLabel());
                b.setAutoCancel(true);
            } else if (ST_FAILED.equals(it.status)) {
                b.setContentText(t(app, S_FAILED_ST)
                        + (it.error != null && it.error.length() > 0 ? ": " + it.error : ""));
                b.addAction(0, t(app, S_RETRY),
                        serviceIntent(DownloadService.ACT_RESUME, it.id, notifId(it) * 3));
            }
            m.notify(notifId(it), b.build());
        } catch (Exception ignored) {}
    }

    private void cancelNotification(Item it) {
        try { NotificationManager m = nm(); if (m != null) m.cancel(notifId(it)); }
        catch (Exception ignored) {}
    }

    public static int pct(Item it) {
        if (it.total <= 0) return 0;
        return (int) Math.min(100, it.done * 100 / it.total);
    }

    public static String fmtSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double v = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int u = -1;
        while (v >= 1024 && u < units.length - 1) { v /= 1024; u++; }
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s", v, units[u]);
    }

    // ---------------- naming helpers ----------------

    static String cleanMime(String mime) {
        if (mime == null) return "";
        int semi = mime.indexOf(';');
        if (semi >= 0) mime = mime.substring(0, semi);
        return mime.trim().toLowerCase(Locale.US);
    }

    static String mimeForName(String name) {
        if (name == null) return "";
        String lower = name.toLowerCase(Locale.US);
        if (lower.endsWith(".apk")) return "application/vnd.android.package-archive";
        int dot = lower.lastIndexOf('.');
        if (dot < 0) return "";
        String m = MimeTypeMap.getSingleton()
                .getMimeTypeFromExtension(lower.substring(dot + 1));
        return m == null ? "" : m;
    }

    static String guessName(String url, String disposition, String mime) {
        String fromCd = nameFromDisposition(disposition);
        if (fromCd != null && fromCd.length() > 0) return sanitize(fromCd);
        String name = null;
        try { name = URLUtil.guessFileName(url, disposition, mime); }
        catch (Exception ignored) {}
        if (name == null || name.length() == 0) name = "download";
        return sanitize(name);
    }

    static String nameFromDisposition(String cd) {
        if (cd == null) return null;
        String lower = cd.toLowerCase(Locale.US);
        int star = lower.indexOf("filename*=");
        if (star >= 0) {
            String v = cd.substring(star + 10).trim();
            int semi = v.indexOf(';');
            if (semi >= 0) v = v.substring(0, semi);
            v = v.replace("\"", "").trim();
            int q1 = v.indexOf('\'');
            int q2 = q1 >= 0 ? v.indexOf('\'', q1 + 1) : -1;
            if (q2 >= 0) v = v.substring(q2 + 1);
            try { return URLDecoder.decode(v, "UTF-8"); }
            catch (Exception e) { return v; }
        }
        int idx = lower.indexOf("filename=");
        if (idx >= 0) {
            String v = cd.substring(idx + 9).trim();
            int semi = v.indexOf(';');
            if (semi >= 0) v = v.substring(0, semi);
            return v.replace("\"", "").trim();
        }
        return null;
    }

    static String sanitize(String name) {
        String s = name.replaceAll("[\\\\/:*?\"<>|\\u0000-\\u001f]", "_").trim();
        if (s.length() == 0 || ".".equals(s) || "..".equals(s)) s = "download";
        if (s.length() > 180) {
            int dot = s.lastIndexOf('.');
            String ext = dot > 0 ? s.substring(dot) : "";
            s = s.substring(0, 180 - ext.length()) + ext;
        }
        return s;
    }

    public boolean hasNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return true;
        return app.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------- copy (15 shipped languages) ----------------
    public static final int S_TITLE = 0, S_EMPTY = 1, S_EMPTY_SUB = 2,
            S_LOCATION = 3, S_CLEAR = 4, S_PAUSE = 5, S_RESUME = 6,
            S_CANCEL = 7, S_RETRY = 8, S_OPEN = 9, S_INSTALL = 10,
            S_SHARE = 11, S_COPY_LINK = 12, S_COPIED = 13,
            S_DELETE_RECORD = 14, S_DELETE_FILE = 15, S_ASK_BOT = 16,
            S_STARTED = 17, S_ALREADY = 18, S_ALREADY_DONE = 19,
            S_DOWNLOAD_AGAIN = 20, S_QUEUED = 21, S_DOWNLOADING = 22,
            S_PAUSED_ST = 23, S_FAILED_ST = 24, S_DONE_ST = 25,
            S_CANCELLED_ST = 26, S_VIEW = 27, S_INSTALL_PROMPT = 28,
            S_INSTALL_NOW = 29, S_LATER = 30, S_NO_APP = 31,
            S_ALLOW_INSTALL = 32, S_GO_SETTINGS = 33, S_ASK_PROMPT = 34,
            S_ASK_COPIED = 35, S_TOO_BIG = 36, S_NO_FILE = 37,
            S_ACTIVE_SUMMARY = 38, S_REMOVE = 39;

    public static String langOf(Context ctx) {
        return PermissionSheet.normalizeLang(null);
    }

    public static String t(Context ctx, int idx) {
        String[] arr = textsFor(langOf(ctx));
        if (arr == null) arr = EN;
        return idx < arr.length ? arr[idx] : EN[idx];
    }

    private static String[] textsFor(String lang) {
        if (lang == null) return null;
        if ("zh".equals(lang)) return ZH;
        if ("en".equals(lang)) return EN;
        if ("es".equals(lang)) return ES;
        if ("fr".equals(lang)) return FR;
        if ("de".equals(lang)) return DE;
        if ("pt".equals(lang)) return PT;
        if ("ru".equals(lang)) return RU;
        if ("ja".equals(lang)) return JA;
        if ("ko".equals(lang)) return KO;
        if ("ar".equals(lang)) return AR;
        if ("hi".equals(lang)) return HI;
        if ("id".equals(lang)) return ID;
        if ("vi".equals(lang)) return VI;
        if ("th".equals(lang)) return TH;
        if ("tr".equals(lang)) return TR;
        return null;
    }

    private static final String[] ZH = {
        "下载", "还没有下载", "在内置浏览器里点下载链接，文件会出现在这里。",
        "保存位置", "清除已结束", "暂停", "继续", "取消", "重试", "打开文件",
        "安装", "分享", "复制链接", "链接已复制", "删除记录", "删除文件",
        "让机器人帮我找链接", "开始下载", "这个链接已经在下载了",
        "这个文件已经下载过了", "重新下载", "排队中", "下载中", "已暂停",
        "下载失败", "已完成", "已取消", "查看", "%s 已下载完成，现在安装吗？",
        "现在安装", "稍后", "没有能打开这个文件的应用",
        "安装前需要在系统设置里允许 Life 安装应用。", "去设置",
        "我下载这个链接失败了（%2$s），请帮我找一个能直接下载的链接，或者把文件发给我：%1$s",
        "已复制，粘贴发送给机器人即可", "文件太大，无法在页面内下载",
        "文件不存在，可能已被删除", "正在下载", "移除"};
    private static final String[] EN = {
        "Downloads", "No downloads yet", "Tap a download link in the built-in browser and the file will appear here.",
        "Saved to", "Clear finished", "Pause", "Resume", "Cancel", "Retry", "Open file",
        "Install", "Share", "Copy link", "Link copied", "Delete record", "Delete file",
        "Ask the bot for a link", "Download started", "This link is already downloading",
        "This file was already downloaded", "Download again", "Queued", "Downloading", "Paused",
        "Download failed", "Done", "Cancelled", "View", "%s finished downloading. Install it now?",
        "Install now", "Later", "No app can open this file",
        "Allow Life to install apps in system settings first.", "Open settings",
        "Downloading this link failed (%2$s). Please find a direct download link, or send me the file: %1$s",
        "Copied — paste it to the bot and send", "File too large to download inside the page",
        "File not found; it may have been deleted", "Downloading", "Remove"};
    private static final String[] ES = {
        "Descargas", "Sin descargas", "Toca un enlace de descarga en el navegador integrado y el archivo aparecerá aquí.",
        "Guardado en", "Borrar terminadas", "Pausar", "Continuar", "Cancelar", "Reintentar", "Abrir archivo",
        "Instalar", "Compartir", "Copiar enlace", "Enlace copiado", "Borrar registro", "Borrar archivo",
        "Pedir un enlace al bot", "Descarga iniciada", "Este enlace ya se está descargando",
        "Este archivo ya se descargó", "Descargar otra vez", "En cola", "Descargando", "Pausado",
        "Descarga fallida", "Completado", "Cancelado", "Ver", "%s se descargó. ¿Instalar ahora?",
        "Instalar ahora", "Más tarde", "Ninguna app puede abrir este archivo",
        "Permite que Life instale apps en los ajustes del sistema.", "Abrir ajustes",
        "La descarga de este enlace falló (%2$s). Busca un enlace directo o envíame el archivo: %1$s",
        "Copiado: pégalo al bot y envía", "Archivo demasiado grande para descargar en la página",
        "Archivo no encontrado; puede haberse borrado", "Descargando", "Quitar"};
    private static final String[] FR = {
        "Téléchargements", "Aucun téléchargement", "Touchez un lien de téléchargement dans le navigateur intégré, le fichier apparaîtra ici.",
        "Enregistré dans", "Effacer les terminés", "Pause", "Reprendre", "Annuler", "Réessayer", "Ouvrir le fichier",
        "Installer", "Partager", "Copier le lien", "Lien copié", "Supprimer l'entrée", "Supprimer le fichier",
        "Demander un lien au bot", "Téléchargement commencé", "Ce lien est déjà en cours de téléchargement",
        "Ce fichier a déjà été téléchargé", "Télécharger à nouveau", "En file", "Téléchargement", "En pause",
        "Échec du téléchargement", "Terminé", "Annulé", "Voir", "%s est téléchargé. L'installer maintenant ?",
        "Installer", "Plus tard", "Aucune appli ne peut ouvrir ce fichier",
        "Autorisez Life à installer des applis dans les réglages système.", "Ouvrir les réglages",
        "Le téléchargement de ce lien a échoué (%2$s). Trouve un lien direct ou envoie-moi le fichier : %1$s",
        "Copié — collez-le au bot et envoyez", "Fichier trop grand pour la page",
        "Fichier introuvable, il a peut-être été supprimé", "Téléchargement", "Retirer"};
    private static final String[] DE = {
        "Downloads", "Noch keine Downloads", "Tippe im integrierten Browser auf einen Download-Link, die Datei erscheint hier.",
        "Gespeichert in", "Fertige löschen", "Pause", "Fortsetzen", "Abbrechen", "Erneut versuchen", "Datei öffnen",
        "Installieren", "Teilen", "Link kopieren", "Link kopiert", "Eintrag löschen", "Datei löschen",
        "Bot um Link bitten", "Download gestartet", "Dieser Link wird bereits heruntergeladen",
        "Diese Datei wurde bereits heruntergeladen", "Erneut herunterladen", "In Warteschlange", "Wird heruntergeladen", "Pausiert",
        "Download fehlgeschlagen", "Fertig", "Abgebrochen", "Ansehen", "%s ist fertig. Jetzt installieren?",
        "Jetzt installieren", "Später", "Keine App kann diese Datei öffnen",
        "Erlaube Life in den Systemeinstellungen, Apps zu installieren.", "Einstellungen öffnen",
        "Der Download dieses Links ist fehlgeschlagen (%2$s). Finde einen Direktlink oder sende mir die Datei: %1$s",
        "Kopiert – an den Bot einfügen und senden", "Datei zu groß für Download in der Seite",
        "Datei nicht gefunden; vielleicht gelöscht", "Wird heruntergeladen", "Entfernen"};
    private static final String[] PT = {
        "Downloads", "Sem downloads", "Toque num link de download no navegador integrado e o arquivo aparece aqui.",
        "Salvo em", "Limpar concluídos", "Pausar", "Continuar", "Cancelar", "Tentar de novo", "Abrir arquivo",
        "Instalar", "Partilhar", "Copiar link", "Link copiado", "Apagar registo", "Apagar arquivo",
        "Pedir link ao bot", "Download iniciado", "Este link já está a ser baixado",
        "Este arquivo já foi baixado", "Baixar de novo", "Na fila", "A baixar", "Pausado",
        "Download falhou", "Concluído", "Cancelado", "Ver", "%s terminou. Instalar agora?",
        "Instalar agora", "Depois", "Nenhuma app abre este arquivo",
        "Permita que o Life instale apps nas definições do sistema.", "Abrir definições",
        "O download deste link falhou (%2$s). Encontra um link direto ou envia-me o arquivo: %1$s",
        "Copiado — cola no bot e envia", "Arquivo grande demais para baixar na página",
        "Arquivo não encontrado; pode ter sido apagado", "A baixar", "Remover"};
    private static final String[] RU = {
        "Загрузки", "Загрузок пока нет", "Нажмите ссылку загрузки во встроенном браузере — файл появится здесь.",
        "Сохранено в", "Очистить завершённые", "Пауза", "Продолжить", "Отмена", "Повторить", "Открыть файл",
        "Установить", "Поделиться", "Копировать ссылку", "Ссылка скопирована", "Удалить запись", "Удалить файл",
        "Попросить ссылку у бота", "Загрузка началась", "Эта ссылка уже загружается",
        "Этот файл уже загружен", "Загрузить снова", "В очереди", "Загрузка", "Пауза",
        "Ошибка загрузки", "Готово", "Отменено", "Открыть", "%s загружен. Установить сейчас?",
        "Установить", "Позже", "Нет приложения для этого файла",
        "Разрешите Life устанавливать приложения в системных настройках.", "Открыть настройки",
        "Загрузка этой ссылки не удалась (%2$s). Найди прямую ссылку или пришли файл: %1$s",
        "Скопировано — вставьте боту и отправьте", "Файл слишком большой для загрузки в странице",
        "Файл не найден; возможно, удалён", "Загрузка", "Убрать"};
    private static final String[] JA = {
        "ダウンロード", "まだダウンロードはありません", "内蔵ブラウザでダウンロードリンクをタップすると、ここに表示されます。",
        "保存先", "完了分を消去", "一時停止", "再開", "キャンセル", "再試行", "ファイルを開く",
        "インストール", "共有", "リンクをコピー", "リンクをコピーしました", "記録を削除", "ファイルを削除",
        "ボットにリンクを頼む", "ダウンロード開始", "このリンクはダウンロード中です",
        "このファイルはダウンロード済みです", "もう一度ダウンロード", "待機中", "ダウンロード中", "一時停止中",
        "ダウンロード失敗", "完了", "キャンセル済み", "表示", "%s のダウンロードが完了しました。今インストールしますか？",
        "今すぐインストール", "後で", "このファイルを開けるアプリがありません",
        "システム設定で Life のアプリインストールを許可してください。", "設定を開く",
        "このリンクのダウンロードに失敗しました（%2$s）。直接リンクを探すか、ファイルを送ってください：%1$s",
        "コピーしました。ボットに貼って送信してください", "ファイルが大きすぎてページ内ではダウンロードできません",
        "ファイルが見つかりません。削除された可能性があります", "ダウンロード中", "削除"};
    private static final String[] KO = {
        "다운로드", "아직 다운로드가 없습니다", "내장 브라우저에서 다운로드 링크를 누르면 파일이 여기에 나타납니다.",
        "저장 위치", "완료 항목 지우기", "일시정지", "계속", "취소", "다시 시도", "파일 열기",
        "설치", "공유", "링크 복사", "링크가 복사되었습니다", "기록 삭제", "파일 삭제",
        "봇에게 링크 요청", "다운로드 시작", "이 링크는 이미 다운로드 중입니다",
        "이 파일은 이미 다운로드했습니다", "다시 다운로드", "대기 중", "다운로드 중", "일시정지됨",
        "다운로드 실패", "완료", "취소됨", "보기", "%s 다운로드가 끝났습니다. 지금 설치할까요?",
        "지금 설치", "나중에", "이 파일을 열 앱이 없습니다",
        "시스템 설정에서 Life의 앱 설치를 허용하세요.", "설정 열기",
        "이 링크 다운로드에 실패했습니다(%2$s). 직접 다운로드 링크를 찾거나 파일을 보내 주세요: %1$s",
        "복사했습니다. 봇에 붙여넣어 보내세요", "파일이 너무 커서 페이지 안에서 다운로드할 수 없습니다",
        "파일을 찾을 수 없습니다. 삭제되었을 수 있습니다", "다운로드 중", "제거"};
    private static final String[] AR = {
        "التنزيلات", "لا تنزيلات بعد", "اضغط رابط تنزيل في المتصفح المدمج وسيظهر الملف هنا.",
        "محفوظ في", "مسح المنتهية", "إيقاف مؤقت", "استئناف", "إلغاء", "إعادة المحاولة", "فتح الملف",
        "تثبيت", "مشاركة", "نسخ الرابط", "تم نسخ الرابط", "حذف السجل", "حذف الملف",
        "اطلب رابطًا من البوت", "بدأ التنزيل", "هذا الرابط يُنزَّل بالفعل",
        "تم تنزيل هذا الملف من قبل", "تنزيل مجددًا", "في الانتظار", "جارٍ التنزيل", "متوقف مؤقتًا",
        "فشل التنزيل", "اكتمل", "أُلغي", "عرض", "اكتمل تنزيل %s. التثبيت الآن؟",
        "التثبيت الآن", "لاحقًا", "لا تطبيق يفتح هذا الملف",
        "اسمح لـ Life بتثبيت التطبيقات في إعدادات النظام أولًا.", "فتح الإعدادات",
        "فشل تنزيل هذا الرابط (%2$s). ابحث عن رابط مباشر أو أرسل لي الملف: %1$s",
        "تم النسخ — الصقه للبوت وأرسل", "الملف كبير جدًا للتنزيل داخل الصفحة",
        "الملف غير موجود؛ ربما حُذف", "جارٍ التنزيل", "إزالة"};
    private static final String[] HI = {
        "डाउनलोड", "अभी कोई डाउनलोड नहीं", "इन-बिल्ट ब्राउज़र में डाउनलोड लिंक दबाएँ, फ़ाइल यहाँ दिखेगी।",
        "सहेजा गया", "पूरे हुए साफ़ करें", "रोकें", "जारी रखें", "रद्द करें", "फिर कोशिश करें", "फ़ाइल खोलें",
        "इंस्टॉल करें", "साझा करें", "लिंक कॉपी करें", "लिंक कॉपी हुआ", "रिकॉर्ड हटाएँ", "फ़ाइल हटाएँ",
        "बॉट से लिंक माँगें", "डाउनलोड शुरू", "यह लिंक पहले से डाउनलोड हो रहा है",
        "यह फ़ाइल पहले डाउनलोड हो चुकी है", "फिर डाउनलोड करें", "कतार में", "डाउनलोड हो रहा है", "रुका हुआ",
        "डाउनलोड विफल", "पूरा हुआ", "रद्द", "देखें", "%s डाउनलोड हो गया। अभी इंस्टॉल करें?",
        "अभी इंस्टॉल करें", "बाद में", "कोई ऐप यह फ़ाइल नहीं खोल सकता",
        "पहले सिस्टम सेटिंग में Life को ऐप इंस्टॉल करने दें।", "सेटिंग खोलें",
        "इस लिंक का डाउनलोड विफल हुआ (%2$s)। सीधा लिंक खोजो या फ़ाइल भेजो: %1$s",
        "कॉपी हुआ — बॉट को चिपकाकर भेजें", "फ़ाइल पेज के अंदर डाउनलोड के लिए बहुत बड़ी है",
        "फ़ाइल नहीं मिली; शायद हट गई है", "डाउनलोड हो रहा है", "हटाएँ"};
    private static final String[] ID = {
        "Unduhan", "Belum ada unduhan", "Ketuk tautan unduhan di browser bawaan, berkas akan muncul di sini.",
        "Disimpan di", "Hapus yang selesai", "Jeda", "Lanjutkan", "Batal", "Coba lagi", "Buka berkas",
        "Pasang", "Bagikan", "Salin tautan", "Tautan disalin", "Hapus catatan", "Hapus berkas",
        "Minta tautan ke bot", "Unduhan dimulai", "Tautan ini sudah diunduh",
        "Berkas ini sudah pernah diunduh", "Unduh lagi", "Antre", "Mengunduh", "Dijeda",
        "Unduhan gagal", "Selesai", "Dibatalkan", "Lihat", "%s selesai diunduh. Pasang sekarang?",
        "Pasang sekarang", "Nanti", "Tidak ada aplikasi untuk berkas ini",
        "Izinkan Life memasang aplikasi di pengaturan sistem dulu.", "Buka pengaturan",
        "Unduhan tautan ini gagal (%2$s). Cari tautan langsung atau kirim berkasnya: %1$s",
        "Disalin — tempel ke bot lalu kirim", "Berkas terlalu besar untuk diunduh di halaman",
        "Berkas tidak ditemukan; mungkin terhapus", "Mengunduh", "Hapus"};
    private static final String[] VI = {
        "Tải xuống", "Chưa có tải xuống", "Chạm liên kết tải trong trình duyệt tích hợp, tệp sẽ hiện ở đây.",
        "Đã lưu tại", "Xoá mục đã xong", "Tạm dừng", "Tiếp tục", "Huỷ", "Thử lại", "Mở tệp",
        "Cài đặt", "Chia sẻ", "Sao chép liên kết", "Đã sao chép liên kết", "Xoá bản ghi", "Xoá tệp",
        "Nhờ bot tìm liên kết", "Bắt đầu tải", "Liên kết này đang được tải",
        "Tệp này đã tải rồi", "Tải lại", "Đang chờ", "Đang tải", "Đã tạm dừng",
        "Tải thất bại", "Hoàn tất", "Đã huỷ", "Xem", "%s đã tải xong. Cài ngay?",
        "Cài ngay", "Để sau", "Không ứng dụng nào mở được tệp này",
        "Hãy cho phép Life cài ứng dụng trong cài đặt hệ thống trước.", "Mở cài đặt",
        "Tải liên kết này thất bại (%2$s). Tìm liên kết trực tiếp hoặc gửi tệp cho tôi: %1$s",
        "Đã sao chép — dán cho bot rồi gửi", "Tệp quá lớn để tải trong trang",
        "Không thấy tệp; có thể đã bị xoá", "Đang tải", "Gỡ"};
    private static final String[] TH = {
        "ดาวน์โหลด", "ยังไม่มีดาวน์โหลด", "แตะลิงก์ดาวน์โหลดในเบราว์เซอร์ในแอป ไฟล์จะแสดงที่นี่",
        "บันทึกที่", "ล้างที่เสร็จแล้ว", "หยุดชั่วคราว", "ทำต่อ", "ยกเลิก", "ลองอีกครั้ง", "เปิดไฟล์",
        "ติดตั้ง", "แชร์", "คัดลอกลิงก์", "คัดลอกลิงก์แล้ว", "ลบบันทึก", "ลบไฟล์",
        "ให้บอทหาลิงก์", "เริ่มดาวน์โหลด", "ลิงก์นี้กำลังดาวน์โหลดอยู่",
        "ไฟล์นี้ดาวน์โหลดแล้ว", "ดาวน์โหลดอีกครั้ง", "รอคิว", "กำลังดาวน์โหลด", "หยุดชั่วคราว",
        "ดาวน์โหลดล้มเหลว", "เสร็จแล้ว", "ยกเลิกแล้ว", "ดู", "%s ดาวน์โหลดเสร็จ ติดตั้งตอนนี้ไหม?",
        "ติดตั้งตอนนี้", "ภายหลัง", "ไม่มีแอปเปิดไฟล์นี้ได้",
        "อนุญาตให้ Life ติดตั้งแอปในการตั้งค่าระบบก่อน", "เปิดการตั้งค่า",
        "ดาวน์โหลดลิงก์นี้ล้มเหลว (%2$s) ช่วยหาลิงก์ตรงหรือส่งไฟล์มาให้: %1$s",
        "คัดลอกแล้ว วางให้บอทแล้วส่ง", "ไฟล์ใหญ่เกินกว่าจะดาวน์โหลดในหน้าเว็บ",
        "ไม่พบไฟล์ อาจถูกลบแล้ว", "กำลังดาวน์โหลด", "เอาออก"};
    private static final String[] TR = {
        "İndirilenler", "Henüz indirme yok", "Yerleşik tarayıcıda bir indirme bağlantısına dokunun, dosya burada görünür.",
        "Kaydedilen yer", "Bitenleri temizle", "Duraklat", "Sürdür", "İptal", "Tekrar dene", "Dosyayı aç",
        "Kur", "Paylaş", "Bağlantıyı kopyala", "Bağlantı kopyalandı", "Kaydı sil", "Dosyayı sil",
        "Bottan bağlantı iste", "İndirme başladı", "Bu bağlantı zaten indiriliyor",
        "Bu dosya zaten indirildi", "Tekrar indir", "Sırada", "İndiriliyor", "Duraklatıldı",
        "İndirme başarısız", "Tamamlandı", "İptal edildi", "Görüntüle", "%s indirildi. Şimdi kurulsun mu?",
        "Şimdi kur", "Sonra", "Bu dosyayı açacak uygulama yok",
        "Önce sistem ayarlarında Life'nin uygulama kurmasına izin verin.", "Ayarları aç",
        "Bu bağlantının indirilmesi başarısız oldu (%2$s). Doğrudan bağlantı bul ya da dosyayı gönder: %1$s",
        "Kopyalandı — bota yapıştırıp gönderin", "Dosya sayfa içinde indirmek için çok büyük",
        "Dosya bulunamadı; silinmiş olabilir", "İndiriliyor", "Kaldır"};
}
