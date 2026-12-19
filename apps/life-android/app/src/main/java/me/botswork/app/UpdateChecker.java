package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * In-app auto-update (since 1.0.3), preserved in 2.0.0: fetch
 * app-version.json in the background (through the in-app proxy
 * when enabled), offer the update when its versionCode is newer
 * than the installed one (read from PackageManager at runtime),
 * download via DownloadManager and hand off to the system
 * installer. Silent install is impossible for a non-system app.
 */
public final class UpdateChecker {
    private static final String VERSION_URL = AppConfig.UPDATE_URL;
    public static final int UNKNOWN_SOURCES_REQUEST = 1003;

    private final Activity activity;
    private String pendingApkUrl;
    private String pendingVersionName;
    private long pendingDownloadId = -1;
    private BroadcastReceiver receiver;

    public UpdateChecker(Activity activity) {
        this.activity = activity;
    }

    public int installedVersionCode() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return (int) activity.getPackageManager().getPackageInfo(
                        activity.getPackageName(),
                        PackageManager.PackageInfoFlags.of(0)).getLongVersionCode();
            }
            return activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionCode;
        } catch (Exception e) {
            return 0; // unknown: never invent a version
        }
    }

    public String installedVersionName() {
        try {
            String n = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0).versionName;
            return n == null ? "" : n;
        } catch (Exception e) {
            return "";
        }
    }

    public void check(final boolean manual) {
        if (VERSION_URL.length() == 0) return; // updates disabled in AppConfig
        // Startup auto-check throttled to once per 6h; manual
        // checks from settings always run.
        if (!manual) {
            android.content.SharedPreferences p = activity
                    .getSharedPreferences("mlf_update_prefs", Context.MODE_PRIVATE);
            long last = p.getLong("last_auto_check", 0);
            long now = System.currentTimeMillis();
            if (now - last < 6L * 3600 * 1000) return;
            p.edit().putLong("last_auto_check", now).apply();
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ProxyManager.awaitReady(activity, 8000);
                    HttpURLConnection c = (HttpURLConnection) new URL(VERSION_URL)
                            .openConnection(ProxyManager.httpProxy(activity));
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestMethod("GET");
                    if (c.getResponseCode() != 200) {
                        if (manual) toast("检查更新失败，请稍后再试");
                        return;
                    }
                    InputStream in = c.getInputStream();
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                    in.close();
                    JSONObject j = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
                    int remoteCode = j.optInt("versionCode", -1);
                    if (remoteCode <= installedVersionCode()) {
                        if (manual) toast("已经是最新版本 " + installedVersionName());
                        return;
                    }
                    final String vName = j.optString("versionName", "");
                    final String apkUrl = j.optString("apkUrl", "");
                    final String changelog = j.optString("changelog", "");
                    if (apkUrl.length() == 0) return;
                    activity.runOnUiThread(new Runnable() {
                        @Override public void run() { showDialog(vName, changelog, apkUrl); }
                    });
                } catch (Exception e) {
                    if (manual) toast("检查更新失败，请检查网络");
                }
            }
        }, "update-check").start();
    }

    private void toast(final String msg) {
        activity.runOnUiThread(new Runnable() {
            @Override public void run() {
                Toast.makeText(activity, msg, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showDialog(final String versionName, String changelog, final String apkUrl) {
        if (activity.isFinishing()) return;
        String msg = "Life " + versionName + " 已发布。";
        if (changelog != null && changelog.length() > 0) msg += "\n\n" + changelog;
        msg += "\n\n点击“立即更新”后会在后台下载，下载完成后系统会让你点一次“安装”确认。";
        new AlertDialog.Builder(activity)
                .setTitle("发现新版本")
                .setMessage(msg)
                .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        startDownload(apkUrl, versionName);
                    }
                })
                .setNegativeButton("稍后", null)
                .setCancelable(true)
                .show();
    }

    /** Returns true when the result was consumed. */
    public boolean onActivityResult(int requestCode) {
        if (requestCode != UNKNOWN_SOURCES_REQUEST) return false;
        if (pendingApkUrl != null) startDownload(pendingApkUrl, pendingVersionName);
        return true;
    }

    public void startDownload(String apkUrl, String versionName) {
        pendingApkUrl = apkUrl;
        pendingVersionName = versionName;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, "请在设置里允许 Life 安装应用，然后返回继续下载",
                    Toast.LENGTH_LONG).show();
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                intent.setData(Uri.parse("package:" + activity.getPackageName()));
                activity.startActivityForResult(intent, UNKNOWN_SOURCES_REQUEST);
            } catch (Exception e) {
                Toast.makeText(activity, "无法打开安装权限设置", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        try {
            String fileName = "BotWork-"
                    + (versionName != null && versionName.length() > 0 ? versionName : "latest")
                    + ".apk";
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
            req.setTitle("Life " + fileName);
            req.setDescription("正在下载新版本");
            req.setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setMimeType("application/vnd.android.package-archive");
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
            DownloadManager dm = (DownloadManager) activity.getSystemService(Context.DOWNLOAD_SERVICE);
            pendingDownloadId = dm.enqueue(req);
            Toast.makeText(activity, "开始下载新版本，下载完成后会提示安装",
                    Toast.LENGTH_SHORT).show();
            if (receiver == null) {
                receiver = new BroadcastReceiver() {
                    @Override public void onReceive(Context context, Intent intent) {
                        long doneId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                        if (doneId != pendingDownloadId) return;
                        try {
                            DownloadManager dm2 = (DownloadManager) activity
                                    .getSystemService(Context.DOWNLOAD_SERVICE);
                            Uri uri = dm2.getUriForDownloadedFile(doneId);
                            if (uri == null) return;
                            Intent install = new Intent(Intent.ACTION_VIEW);
                            install.setDataAndType(uri, "application/vnd.android.package-archive");
                            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    | Intent.FLAG_ACTIVITY_NEW_TASK);
                            activity.startActivity(install);
                        } catch (Exception ignored) {
                        } finally {
                            destroy();
                        }
                    }
                };
                activity.registerReceiver(receiver,
                        new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
            }
        } catch (Exception e) {
            Toast.makeText(activity, "下载失败，请稍后再试", Toast.LENGTH_SHORT).show();
        }
    }

    public void destroy() {
        if (receiver != null) {
            try { activity.unregisterReceiver(receiver); } catch (Exception ignored) {}
            receiver = null;
        }
        pendingDownloadId = -1;
    }
}
