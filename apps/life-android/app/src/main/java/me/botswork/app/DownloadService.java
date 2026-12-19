package me.botswork.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * Foreground keeper for active downloads: holds the process while
 * the user leaves Life, and receives pause/resume/cancel taps
 * from download notifications. Started only while something is
 * queued/running; stops itself when idle.
 */
public class DownloadService extends Service {
    public static final String ACT_PAUSE = "me.botswork.app.DL_PAUSE";
    public static final String ACT_RESUME = "me.botswork.app.DL_RESUME";
    public static final String ACT_CANCEL = "me.botswork.app.DL_CANCEL";
    private static final int FG_ID = 6999;
    private static volatile boolean running = false;

    public static void ensureRunning(Context ctx) {
        if (running) return;
        try {
            Intent i = new Intent(ctx, DownloadService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {
            // Background FGS start refused: downloads still run in
            // this process; only background survival is weaker.
        }
    }

    public static void maybeStop(Context ctx) {
        if (Downloads.get(ctx).activeCount() == 0) stop(ctx);
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, DownloadService.class)); }
        catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        running = true;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationManager m = (NotificationManager)
                        getSystemService(Context.NOTIFICATION_SERVICE);
                if (m != null && m.getNotificationChannel("mlf_downloads") == null) {
                    m.createNotificationChannel(new NotificationChannel(
                            "mlf_downloads", Downloads.t(this, Downloads.S_TITLE),
                            NotificationManager.IMPORTANCE_LOW));
                }
            }
            Intent open = new Intent(this, DownloadsActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, "mlf_downloads")
                    : new Notification.Builder(this);
            Notification n = b
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(Downloads.t(this, Downloads.S_TITLE))
                    .setContentText(Downloads.t(this, Downloads.S_ACTIVE_SUMMARY))
                    .setContentIntent(PendingIntent.getActivity(this, FG_ID, open, flags))
                    .setOngoing(true)
                    .build();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(FG_ID, n,
                        android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(FG_ID, n);
            }
        } catch (Exception ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.getAction() != null) {
            String id = intent.getStringExtra("id");
            Downloads d = Downloads.get(this);
            if (ACT_PAUSE.equals(intent.getAction())) d.pause(id);
            else if (ACT_RESUME.equals(intent.getAction())) d.resume(id);
            else if (ACT_CANCEL.equals(intent.getAction())) d.cancel(id);
        }
        if (Downloads.get(this).activeCount() == 0) {
            stopForeground(true);
            stopSelf();
            running = false;
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        running = false;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
