package me.lifebrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import org.json.JSONObject;

/** Auto-update: throttled startup check of version.json under
 *  AppConfig.UPDATE_BASE_URL (empty disables update checks), manual
 *  check from Settings, in-app download with progress, install
 *  intent. Correct edition APK (lite vs gecko). Respects in-app proxy:
 *  when proxy is on and local port is up, check/download go through it.
 *  Only APK URLs under UPDATE_BASE_URL are accepted. */
public final class UpdateManager {
    private static final String VERSION_URL =
            AppConfig.UPDATE_BASE_URL + "version.json";
    private static final long THROTTLE_MS = 12L * 60 * 60 * 1000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UpdateManager() { }

    public static String currentVersion(Activity a) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return pi.versionName + "（" + (EngineFlavor.HAS_GECKO ? "双引擎版" : "轻量版") + "）";
        } catch (Exception e) { return EngineFlavor.HAS_GECKO ? "双引擎版" : "轻量版"; }
    }

    private static int currentCode(Activity a) {
        try {
            return a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionCode;
        } catch (Exception e) { return 0; }
    }

    /** Startup check: silent unless an update exists, max once / 12h. */
    public static void checkOnStartup(final Activity a) {
        SharedPreferences prefs = a.getSharedPreferences("life_browser", Activity.MODE_PRIVATE);
        long last = prefs.getLong("last_update_check", 0);
        if (System.currentTimeMillis() - last < THROTTLE_MS) return;
        prefs.edit().putLong("last_update_check", System.currentTimeMillis()).apply();
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override public void run() { check(a, false); }
        }, 2500);
    }

    public static void checkManual(Activity a) { check(a, true); }

    private static HttpURLConnection open(Activity a, String url) throws Exception {
        Proxy proxy = Proxy.NO_PROXY;
        if (ProxyManager.isEnabled(a) && ProxyManager.activeLocalPort() > 0) {
            proxy = new Proxy(Proxy.Type.HTTP,
                    new InetSocketAddress("127.0.0.1", ProxyManager.activeLocalPort()));
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(proxy);
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("User-Agent", "LifeBrowser-Update");
        return c;
    }

    private static void check(final Activity a, final boolean manual) {
        if (AppConfig.UPDATE_BASE_URL.length() == 0) {
            if (manual) {
                new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                        .setTitle("检查更新")
                        .setMessage("此构建未配置更新服务器。")
                        .setPositiveButton("好", null).show();
            }
            return;
        }
        final ProgressDialog wait;
        if (manual) {
            wait = new ProgressDialog(a, SiteTheme.dialogTheme(a));
            wait.setTitle("检查更新");
            wait.setMessage("正在检查新版本…");
            wait.setIndeterminate(true);
            wait.setCancelable(true);
            wait.show();
        } else {
            wait = null;
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = open(a, VERSION_URL);
                    BufferedReader r = new BufferedReader(
                            new InputStreamReader(c.getInputStream(), "UTF-8"));
                    StringBuilder sb = new StringBuilder();
                    String line;
                    while ((line = r.readLine()) != null) sb.append(line);
                    r.close();
                    JSONObject j = new JSONObject(sb.toString());
                    final int code = j.optInt("versionCode", 0);
                    final String name = j.optString("versionName", "");
                    final String changelog = j.optString("changelog", "");
                    String url = EngineFlavor.HAS_GECKO
                            ? j.optString("geckoApkUrl", "") : j.optString("apkUrl", "");
                    if (url.length() == 0) url = j.optString("apkUrl", "");
                    final String apkUrl = url;
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            if (wait != null) wait.dismiss();
                            if (a.isFinishing()) return;
                            if (code > currentCode(a)
                                    && apkUrl.startsWith(AppConfig.UPDATE_BASE_URL)) {
                                prompt(a, name, changelog, apkUrl);
                            } else if (manual) {
                                new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                                        .setTitle("已是最新版")
                                        .setMessage("当前版本 " + currentVersion(a)
                                                + "，没有更新的版本。")
                                        .setPositiveButton("好", null).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            if (wait != null) wait.dismiss();
                            if (manual && !a.isFinishing()) {
                                new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                                        .setTitle("检查更新失败")
                                        .setMessage("连不上更新服务器，请检查网络或代理设置后重试。")
                                        .setPositiveButton("好", null).show();
                            }
                        }
                    });
                }
            }
        }).start();
    }

    private static void prompt(final Activity a, String name, String changelog,
                               final String apkUrl) {
        new AlertDialog.Builder(a, SiteTheme.dialogTheme(a))
                .setTitle("有新版本 " + name)
                .setMessage("当前 " + currentVersion(a) + "\n\n" + changelog
                        + "\n\n下载后会打开安装，覆盖安装数据和登录不丢。")
                .setPositiveButton("立即更新", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        download(a, apkUrl);
                    }
                })
                .setNegativeButton("以后再说", null)
                .show();
    }

    private static void download(final Activity a, final String apkUrl) {
        final ProgressDialog pd = new ProgressDialog(a, SiteTheme.dialogTheme(a));
        pd.setTitle("正在下载更新");
        pd.setMessage(EngineFlavor.HAS_GECKO ? "双引擎版约 106 MB，请稍等…"
                : "轻量版约 12 MB，请稍等…");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(true);
        pd.show();
        final boolean[] cancelled = {false};
        pd.setOnCancelListener(new DialogInterface.OnCancelListener() {
            @Override public void onCancel(DialogInterface d) { cancelled[0] = true; }
        });
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    File dir = new File(a.getCacheDir(), "updates");
                    if (!dir.exists()) dir.mkdirs();
                    final File out = new File(dir, "LifeBrowser-update.apk");
                    HttpURLConnection c = open(a, apkUrl);
                    c.setReadTimeout(60000);
                    int total = c.getContentLength();
                    InputStream in = c.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[65536];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        if (cancelled[0]) { fos.close(); in.close(); return; }
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            MAIN.post(new Runnable() {
                                @Override public void run() { pd.setProgress(pct); }
                            });
                        }
                    }
                    fos.close(); in.close();
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            install(a, out);
                        }
                    });
                } catch (Exception e) {
                    MAIN.post(new Runnable() {
                        @Override public void run() {
                            pd.dismiss();
                            if (!a.isFinishing())
                                Toast.makeText(a, "下载更新失败，请检查网络或代理后重试",
                                        Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }).start();
    }

    private static void install(Activity a, File apk) {
        try {
            Uri uri = Uri.parse("content://me.lifebrowser.app.updateprovider/update.apk");
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "无法打开安装界面，请到下载页手动下载",
                    Toast.LENGTH_LONG).show();
        }
    }
}
