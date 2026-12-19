package me.botswork.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.Locale;

/**
 * Minimal read-only file provider for downloads on Android < 10
 * (where MediaStore Downloads is unavailable without a storage
 * permission). No AndroidX in this manual build, so no
 * androidx FileProvider; this serves only files under the app's
 * external/internal Download dirs and rejects path escapes.
 * Not exported; access is via per-intent URI grants only.
 */
public class DownloadFileProvider extends ContentProvider {

    public static Uri uriFor(Context ctx, File f) {
        return new Uri.Builder()
                .scheme("content")
                .authority(ctx.getPackageName() + ".downloads")
                .appendPath(f.getName())
                .build();
    }

    private File resolve(Uri uri) throws FileNotFoundException {
        Context ctx = getContext();
        if (ctx == null) throw new FileNotFoundException("no context");
        String name = uri.getLastPathSegment();
        if (name == null || name.contains("/") || name.contains("..")) {
            throw new FileNotFoundException("bad name");
        }
        File[] dirs = new File[]{
                ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                new File(ctx.getFilesDir(), "Download")};
        for (File dir : dirs) {
            if (dir == null) continue;
            File f = new File(dir, name);
            try {
                String canon = f.getCanonicalPath();
                if (!canon.startsWith(dir.getCanonicalPath() + File.separator)) {
                    continue;
                }
            } catch (Exception e) { continue; }
            if (f.exists()) return f;
        }
        throw new FileNotFoundException(name);
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        if (mode != null && mode.contains("w")) {
            throw new FileNotFoundException("read only");
        }
        return ParcelFileDescriptor.open(resolve(uri),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public Cursor query(Uri uri, String[] projection, String sel,
                                  String[] args, String sort) {
        MatrixCursor c = new MatrixCursor(new String[]{
                OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = resolve(uri);
            c.addRow(new Object[]{f.getName(), f.length()});
        } catch (Exception ignored) {}
        return c;
    }

    @Override public String getType(Uri uri) {
        String name = uri.getLastPathSegment();
        if (name != null) {
            String lower = name.toLowerCase(Locale.US);
            if (lower.endsWith(".apk")) {
                return "application/vnd.android.package-archive";
            }
            int dot = lower.lastIndexOf('.');
            if (dot >= 0) {
                String m = MimeTypeMap.getSingleton()
                        .getMimeTypeFromExtension(lower.substring(dot + 1));
                if (m != null) return m;
            }
        }
        return "application/octet-stream";
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
