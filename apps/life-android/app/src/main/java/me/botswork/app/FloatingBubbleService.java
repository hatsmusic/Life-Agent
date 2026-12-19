package me.botswork.app;

import android.animation.ValueAnimator;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Foreground service that owns ONLY the floating bubble.
 *
 * - Bubble: WindowManager overlay, draggable, snaps to the nearest
 *   edge and half-tucks after a short idle; tap opens the current
 *   session as a translucent card (FloatingActivity reusing the
 *   WebView frontend); long-press menu: 收起 / 静音 / 关闭.
 * - Green dot = assistant running (presence). The native layer has
 *   no live task-running signal in P0, so the dot does not claim a
 *   task is executing. Red badge = approval count plumbing
 *   (FloatingAssistant.setBadgeCount), hidden while 0.
 * - No overlay permission: no bubble, but the foreground
 *   notification still opens the current session (degrade path,
 *   never a dead entry). Granting the permission later and
 *   returning to settings refreshes the service and the bubble
 *   appears without re-toggling.
 * - Bubble hides while the Life main screen or the floating card
 *   is in front, and (optionally, default on) while the screen is
 *   off / locked; it returns on unlock.
 *
 * Same-process static instance: activities nudge visibility
 * directly instead of startService() from the background.
 */
public class FloatingBubbleService extends Service {
    public static final String ACT_OPEN = "me.botswork.app.FLOAT_OPEN";
    public static final String ACT_CLOSE = "me.botswork.app.FLOAT_CLOSE";
    public static final String ACT_REFRESH = "me.botswork.app.FLOAT_REFRESH";
    private static final int FG_ID = 7011;
    private static final String CHANNEL = "life_floating";
    private static final int BUBBLE_DP = 60;
    private static final int TUCK_DP = 22;
    private static final int COLLAPSE_TUCK_DP = 32;
    private static final long TUCK_DELAY_MS = 2200;
    private static final long LONG_PRESS_MS = 450;

    private static volatile FloatingBubbleService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    private FrameLayout bubble;
    private TextView badgeView;
    private View dotView;
    private WindowManager.LayoutParams params;
    private View menuView;
    private WindowManager.LayoutParams menuParams;
    private BroadcastReceiver screenReceiver;

    // Visibility inputs; bubble shows only when all allow it.
    private boolean cardOpen = false;
    private boolean mainForeground = false;
    private boolean screenOff = false;
    private boolean bubbleAdded = false;
    private boolean tucked = false;
    private boolean collapsed = false;
    private ValueAnimator animator;
    private Runnable tuckRunnable;

    public static boolean isRunning() { return instance != null; }

    public static void start(Context ctx) {
        try {
            Intent i = new Intent(ctx, FloatingBubbleService.class);
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i);
            else ctx.startService(i);
        } catch (Exception ignored) {
            // Background FGS start refused (should not happen: all
            // callers are foreground surfaces). Next app open retries.
        }
    }

    public static void stop(Context ctx) {
        try { ctx.stopService(new Intent(ctx, FloatingBubbleService.class)); }
        catch (Exception ignored) {}
    }

    /** Re-read prefs (mute / lock-hide / badge) and repaint. */
    public static void refreshState() {
        final FloatingBubbleService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override public void run() {
                s.refreshBadgeDot();
                s.updateBubbleVisibility();
                s.updateNotification();
            }
        });
    }

    /** Floating card in front: hide bubble; card gone: show again. */
    public static void setCardOpen(final boolean open) {
        final FloatingBubbleService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override public void run() {
                s.cardOpen = open;
                if (open) s.dismissMenu();
                s.updateBubbleVisibility();
            }
        });
    }

    /** Life main screen in front: bubble would duplicate the app. */
    public static void setMainForeground(final boolean fg) {
        final FloatingBubbleService s = instance;
        if (s == null) return;
        s.handler.post(new Runnable() {
            @Override public void run() {
                s.mainForeground = fg;
                if (fg) s.dismissMenu();
                s.updateBubbleVisibility();
            }
        });
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        startForegroundWithNotification();
        registerScreenReceiver();
        ensureBubble();
        updateBubbleVisibility();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACT_CLOSE.equals(action)) {
            FloatingAssistant.setEnabled(this, false);
            Toast.makeText(this,
                    FloatingAssistant.t(this, FloatingAssistant.S_DISABLED_TOAST),
                    Toast.LENGTH_SHORT).show();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (ACT_OPEN.equals(action)) {
            dismissMenu();
            FloatingAssistant.openSession(this);
            return START_STICKY;
        }
        // Start / refresh: permission may have been granted since.
        if (!FloatingAssistant.isEnabled(this)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForegroundWithNotification();
        ensureBubble();
        refreshBadgeDot();
        updateBubbleVisibility();
        updateNotification();
        return START_STICKY;
    }

    @Override public void onDestroy() {
        dismissMenu();
        cancelTuck();
        if (animator != null) animator.cancel();
        removeBubble();
        if (screenReceiver != null) {
            try { unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
            screenReceiver = null;
        }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation / theme change: re-clamp to the (new) edge and
        // repaint bubble + menu in the current theme.
        if (bubble != null) {
            buildBubbleViews();
            snapToEdge(false);
            refreshBadgeDot();
            updateBubbleVisibility();
        }
        dismissMenu();
    }

    // ---------------- foreground notification ----------------

    private void startForegroundWithNotification() {
        try {
            Notification n = buildNotification();
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(FG_ID, n,
                        android.content.pm.ServiceInfo
                                .FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(FG_ID, n);
            }
        } catch (Exception ignored) {}
    }

    private void updateNotification() {
        try {
            NotificationManager m = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (m != null) m.notify(FG_ID, buildNotification());
        } catch (Exception ignored) {}
    }

    private Notification buildNotification() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager m = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (m != null && m.getNotificationChannel(CHANNEL) == null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL,
                        FloatingAssistant.t(this, FloatingAssistant.S_TITLE),
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                m.createNotificationChannel(ch);
            }
        }
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent open = PendingIntent.getService(this, 1,
                new Intent(this, FloatingBubbleService.class)
                        .setAction(ACT_OPEN), flags);
        PendingIntent close = PendingIntent.getService(this, 2,
                new Intent(this, FloatingBubbleService.class)
                        .setAction(ACT_CLOSE), flags);
        boolean overlay = FloatingAssistant.canOverlay(this);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle(FloatingAssistant.t(
                        this, FloatingAssistant.S_NOTIF_TITLE))
                .setContentText(FloatingAssistant.t(this, overlay
                        ? FloatingAssistant.S_NOTIF_BUBBLE
                        : FloatingAssistant.S_NOTIF_DEGRADE))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .addAction(0, FloatingAssistant.t(
                        this, FloatingAssistant.S_OPEN_SESSION), open)
                .addAction(0, FloatingAssistant.t(
                        this, FloatingAssistant.S_CLOSE), close)
                .build();
    }

    // ---------------- screen / lock ----------------

    private void registerScreenReceiver() {
        screenReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i == null ? null : i.getAction();
                if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    screenOff = true;
                } else if (Intent.ACTION_USER_PRESENT.equals(a)
                        || Intent.ACTION_SCREEN_ON.equals(a)) {
                    // SCREEN_ON alone may still be locked; overlays
                    // sit under the keyguard, and USER_PRESENT is
                    // the unlock signal that reliably restores us.
                    if (Intent.ACTION_USER_PRESENT.equals(a)) screenOff = false;
                }
                updateBubbleVisibility();
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_USER_PRESENT);
        registerReceiver(screenReceiver, f);
    }

    // ---------------- bubble view ----------------

    private int bubblePx() { return Ui.dp(this, BUBBLE_DP); }

    private void ensureBubble() {
        if (bubble != null || !FloatingAssistant.canOverlay(this)) return;
        bubble = new FrameLayout(this);
        bubble.setContentDescription(
                FloatingAssistant.t(this, FloatingAssistant.S_BUBBLE_A11Y));
        buildBubbleViews();
        params = new WindowManager.LayoutParams(
                bubblePx(), bubblePx(),
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        int[] wh = screenSize();
        int side = FloatingAssistant.side(this);
        params.x = side == 0 ? 0 : wh[0] - bubblePx();
        params.y = clampY(Math.round(wh[1] * FloatingAssistant.yFrac(this)));
        bubble.setOnTouchListener(new BubbleTouch());
        refreshBadgeDot();
    }

    /** (Re)build bubble children in the current theme. Sketch:
     *  white disc + dark chat glyph in both themes, green running
     *  dot bottom-right, red approval badge top-right. */
    private void buildBubbleViews() {
        if (bubble == null) return;
        bubble.removeAllViews();
        int size = bubblePx();
        View disc = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFFFFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(this, 1)), 0x22000000);
        disc.setBackground(bg);
        disc.setElevation(Ui.dp(this, 6));
        int inset = Ui.dp(this, 3);
        FrameLayout.LayoutParams discLp = new FrameLayout.LayoutParams(
                size - inset * 2, size - inset * 2);
        discLp.gravity = Gravity.CENTER;
        bubble.addView(disc, discLp);

        Ui.IconView glyph = new Ui.IconView(this, Ui.ICON_CHAT, 0xFF181818)
                .glyph(27);
        FrameLayout.LayoutParams glyphLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 34), Ui.dp(this, 34));
        glyphLp.gravity = Gravity.CENTER;
        bubble.addView(glyph, glyphLp);

        dotView = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFF2FBF5A);
        dotBg.setStroke(Math.max(1, Ui.dp(this, 2)), 0xFFFFFFFF);
        dotView.setBackground(dotBg);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 13), Ui.dp(this, 13));
        dotLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        dotLp.rightMargin = Ui.dp(this, 6);
        dotLp.bottomMargin = Ui.dp(this, 6);
        bubble.addView(dotView, dotLp);

        badgeView = new TextView(this);
        badgeView.setTextColor(0xFFFFFFFF);
        badgeView.setTextSize(11);
        badgeView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        badgeView.setGravity(Gravity.CENTER);
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(0xFFE5484D);
        badgeBg.setCornerRadius(Ui.dp(this, 9));
        badgeBg.setStroke(Math.max(1, Ui.dp(this, 2)), 0xFFFFFFFF);
        badgeView.setBackground(badgeBg);
        badgeView.setMinWidth(Ui.dp(this, 19));
        badgeView.setMinHeight(Ui.dp(this, 19));
        badgeView.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT);
        badgeLp.gravity = Gravity.TOP | Gravity.RIGHT;
        badgeLp.rightMargin = Ui.dp(this, 1);
        badgeLp.topMargin = Ui.dp(this, 1);
        bubble.addView(badgeView, badgeLp);
    }

    private void refreshBadgeDot() {
        if (badgeView == null || dotView == null) return;
        boolean muted = FloatingAssistant.isMuted(this);
        int count = FloatingAssistant.badgeCount(this);
        badgeView.setVisibility(!muted && count > 0 ? View.VISIBLE : View.GONE);
        badgeView.setText(count > 99 ? "99+" : String.valueOf(count));
        // 2.0.23 true signal: dot only while a run is actually
        // executing (web bridge), not as a presence decoration.
        dotView.setVisibility(!muted
                && FloatingAssistant.isRunning(this)
                ? View.VISIBLE : View.GONE);
    }

    private boolean bubbleWanted() {
        return FloatingAssistant.isEnabled(this)
                && FloatingAssistant.canOverlay(this)
                && !cardOpen && !mainForeground
                && !(screenOff && FloatingAssistant.hideOnLock(this));
    }

    private void updateBubbleVisibility() {
        if (bubbleWanted()) {
            ensureBubble();
            if (bubble != null && !bubbleAdded) {
                try {
                    wm.addView(bubble, params);
                    bubbleAdded = true;
                    scheduleTuck();
                } catch (Exception e) {
                    // Permission revoked between check and add, or
                    // OEM overlay refusal: degrade to notification.
                    bubbleAdded = false;
                    updateNotification();
                }
            }
        } else {
            dismissMenu();
            removeBubble();
        }
    }

    private void removeBubble() {
        cancelTuck();
        if (bubble != null && bubbleAdded) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
        }
        bubbleAdded = false;
    }

    // ---------------- position / snap / tuck ----------------

    private int[] screenSize() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                android.graphics.Rect r = wm.getCurrentWindowMetrics()
                        .getBounds();
                return new int[]{r.width(), r.height()};
            } catch (Exception ignored) {}
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    private int clampY(int y) {
        int[] wh = screenSize();
        int min = Ui.dp(this, 24);
        int max = wh[1] - bubblePx() - Ui.dp(this, 24);
        return Math.max(min, Math.min(max, y));
    }

    private void applyParams() {
        if (bubble != null && bubbleAdded) {
            try { wm.updateViewLayout(bubble, params); }
            catch (Exception ignored) {}
        }
    }

    private void animateX(int targetX, float targetAlpha) {
        if (params == null) return;
        if (animator != null) animator.cancel();
        final int fromX = params.x;
        final float fromA = bubble == null ? 1f : bubble.getAlpha();
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(220);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                float f = (Float) a.getAnimatedValue();
                params.x = Math.round(fromX + (targetX - fromX) * f);
                if (bubble != null) {
                    bubble.setAlpha(fromA + (targetAlpha - fromA) * f);
                }
                applyParams();
            }
        });
        animator.start();
    }

    private int edgeX(boolean left) {
        return left ? 0 : screenSize()[0] - bubblePx();
    }

    private int tuckedX(boolean left, boolean deep) {
        int tuck = Ui.dp(this, deep ? COLLAPSE_TUCK_DP : TUCK_DP);
        return left ? -tuck : screenSize()[0] - bubblePx() + tuck;
    }

    private boolean onLeft() {
        return params != null
                && params.x + bubblePx() / 2 < screenSize()[0] / 2;
    }

    private void snapToEdge(boolean animate) {
        if (params == null) return;
        boolean left = onLeft();
        params.y = clampY(params.y);
        tucked = false;
        if (animate) animateX(edgeX(left), 1f);
        else {
            params.x = edgeX(left);
            if (bubble != null) bubble.setAlpha(collapsed ? 0.72f : 1f);
            applyParams();
        }
        FloatingAssistant.savePosition(this, left ? 0 : 1,
                (float) params.y / Math.max(1, screenSize()[1]));
        scheduleTuck();
    }

    private void scheduleTuck() {
        cancelTuck();
        tuckRunnable = new Runnable() {
            @Override public void run() { tuck(); }
        };
        handler.postDelayed(tuckRunnable, TUCK_DELAY_MS);
    }

    private void cancelTuck() {
        if (tuckRunnable != null) handler.removeCallbacks(tuckRunnable);
        tuckRunnable = null;
    }

    private void tuck() {
        if (params == null || !bubbleAdded || menuView != null) return;
        tucked = true;
        animateX(tuckedX(onLeft(), collapsed), collapsed ? 0.72f : 0.92f);
    }

    private void untuck() {
        cancelTuck();
        if (params == null) return;
        tucked = false;
        animateX(edgeX(onLeft()), collapsed ? 0.72f : 1f);
    }

    // ---------------- touch: tap / drag / long-press ----------------

    private class BubbleTouch implements View.OnTouchListener {
        private float downRawX, downRawY;
        private int startX, startY;
        private boolean moved;
        private boolean longPressed;
        private boolean menuWasOpen;
        private Runnable longPressRunnable;

        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: {
                    cancelTuck();
                    // Tapping the bubble while its menu is open
                    // only closes the menu, it must not also open
                    // the session on release.
                    menuWasOpen = menuView != null;
                    dismissMenu();
                    downRawX = e.getRawX();
                    downRawY = e.getRawY();
                    startX = params.x;
                    startY = params.y;
                    moved = false;
                    longPressed = false;
                    if (animator != null) animator.cancel();
                    longPressRunnable = new Runnable() {
                        @Override public void run() {
                            if (moved) return;
                            longPressed = true;
                            bubble.performHapticFeedback(
                                    HapticFeedbackConstants.LONG_PRESS);
                            showMenu();
                        }
                    };
                    handler.postDelayed(longPressRunnable, LONG_PRESS_MS);
                    return true;
                }
                case MotionEvent.ACTION_MOVE: {
                    float dx = e.getRawX() - downRawX;
                    float dy = e.getRawY() - downRawY;
                    if (!moved && Math.hypot(dx, dy) > Ui.dp(
                            FloatingBubbleService.this, 10)) {
                        moved = true;
                        handler.removeCallbacks(longPressRunnable);
                        // Dragging a tucked/collapsed bubble first
                        // brings it fully on screen.
                        if (tucked || collapsed) {
                            collapsed = false;
                            tucked = false;
                            startX = edgeX(onLeft());
                            downRawX = e.getRawX();
                            downRawY = e.getRawY();
                            startY = params.y;
                            dx = 0;
                            dy = 0;
                        }
                        bubble.setAlpha(1f);
                    }
                    if (moved) {
                        int[] wh = screenSize();
                        params.x = Math.max(-bubblePx() / 2, Math.min(
                                wh[0] - bubblePx() / 2,
                                startX + Math.round(dx)));
                        params.y = clampY(startY + Math.round(dy));
                        applyParams();
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    handler.removeCallbacks(longPressRunnable);
                    if (longPressed) return true;
                    if (menuWasOpen && !moved) {
                        menuWasOpen = false;
                        scheduleTuck();
                        return true;
                    }
                    if (moved) {
                        snapToEdge(true);
                    } else if (e.getActionMasked()
                            == MotionEvent.ACTION_UP) {
                        if (collapsed) {
                            // First tap on a collapsed bubble only
                            // expands it; second tap opens.
                            collapsed = false;
                            untuck();
                            scheduleTuck();
                        } else {
                            bubble.performHapticFeedback(
                                    HapticFeedbackConstants.KEYBOARD_TAP);
                            cardOpen = true;
                            updateBubbleVisibility();
                            FloatingAssistant.openSession(
                                    FloatingBubbleService.this);
                        }
                    }
                    return true;
                }
                default:
                    return false;
            }
        }
    }

    // ---------------- long-press menu ----------------

    private void showMenu() {
        if (menuView != null || params == null) return;
        cancelTuck();
        untuck();
        Ui ui = Ui.of(this);
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(ui.box(ui.card, ui.border, 16, this));
        menu.setElevation(Ui.dp(this, 8));
        menu.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        boolean muted = FloatingAssistant.isMuted(this);
        menu.addView(menuRow(ui, FloatingAssistant.t(
                this, FloatingAssistant.S_COLLAPSE), new Runnable() {
            @Override public void run() {
                dismissMenu();
                collapsed = true;
                tucked = true;
                animateX(tuckedX(onLeft(), true), 0.72f);
            }
        }));
        menu.addView(menuRow(ui, FloatingAssistant.t(this, muted
                ? FloatingAssistant.S_UNMUTE
                : FloatingAssistant.S_MUTE), new Runnable() {
            @Override public void run() {
                dismissMenu();
                boolean now = !FloatingAssistant.isMuted(
                        FloatingBubbleService.this);
                FloatingAssistant.setMuted(FloatingBubbleService.this, now);
                Toast.makeText(FloatingBubbleService.this,
                        FloatingAssistant.t(FloatingBubbleService.this, now
                                ? FloatingAssistant.S_MUTED_TOAST
                                : FloatingAssistant.S_UNMUTED_TOAST),
                        Toast.LENGTH_SHORT).show();
                scheduleTuck();
            }
        }));
        menu.addView(menuRow(ui, FloatingAssistant.t(
                this, FloatingAssistant.S_CLOSE), new Runnable() {
            @Override public void run() {
                dismissMenu();
                FloatingAssistant.setEnabled(FloatingBubbleService.this, false);
                Toast.makeText(FloatingBubbleService.this,
                        FloatingAssistant.t(FloatingBubbleService.this,
                                FloatingAssistant.S_DISABLED_TOAST),
                        Toast.LENGTH_SHORT).show();
                stopSelf();
            }
        }));

        int menuW = Ui.dp(this, 172);
        int menuH = Ui.dp(this, 48 * 3 + 8);
        int[] wh = screenSize();
        boolean left = onLeft();
        int x = left ? Ui.dp(this, 8) : wh[0] - menuW - Ui.dp(this, 8);
        int y = params.y - menuH - Ui.dp(this, 8);
        if (y < Ui.dp(this, 24)) y = params.y + bubblePx() + Ui.dp(this, 8);
        y = Math.max(Ui.dp(this, 16),
                Math.min(wh[1] - menuH - Ui.dp(this, 16), y));
        menuParams = new WindowManager.LayoutParams(menuW, menuH,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
                PixelFormat.TRANSLUCENT);
        menuParams.gravity = Gravity.TOP | Gravity.LEFT;
        menuParams.x = x;
        menuParams.y = y;
        menu.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                    dismissMenu();
                    scheduleTuck();
                    return true;
                }
                return false;
            }
        });
        try {
            wm.addView(menu, menuParams);
            menuView = menu;
        } catch (Exception ignored) {
            menuView = null;
        }
    }

    private View menuRow(Ui ui, String label, final Runnable action) {
        TextView row = new TextView(this);
        row.setText(label);
        row.setTextColor(ui.fg);
        row.setTextSize(16);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 18), 0, Ui.dp(this, 18), 0);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        return row;
    }

    private void dismissMenu() {
        if (menuView != null) {
            try { wm.removeView(menuView); } catch (Exception ignored) {}
            menuView = null;
        }
    }
}
