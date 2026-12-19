package me.botswork.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Floating-assistant settings / permission guide.
 *
 * Layout follows the approved sketch (screen 4): title, one
 * explanation card with a bubble preview, grouped toggle rows
 * （显示悬浮气泡 / 待批准时提醒 / 锁屏时隐藏）, a primary button to
 * the system overlay-permission page, and the degrade note.
 * Themed with Ui tokens in both light and dark.
 *
 * Enabling never dead-ends: without the overlay permission the
 * assistant runs in notification mode (the persistent
 * notification opens the current session); granting the
 * permission and returning here refreshes the service so the
 * bubble appears without re-toggling. Default OFF.
 */
public class FloatingSettingsActivity extends Activity {
    private static final int REQ_NOTIF = 7101;

    private Ui ui;
    private Switch bubbleSwitch;
    private Switch remindSwitch;
    private Switch lockSwitch;
    private TextView overlayState;
    private TextView notifState;
    private LinearLayout notifRow;
    private boolean refreshing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Returning from system settings: permission may have
        // changed. If enabled, refresh the service so the bubble
        // appears (or the notification text updates) right away.
        if (FloatingAssistant.isEnabled(this)) {
            FloatingBubbleService.start(this);
            Intent refresh = new Intent(this, FloatingBubbleService.class);
            refresh.setAction(FloatingBubbleService.ACT_REFRESH);
            try { startService(refresh); } catch (Exception ignored) {}
        }
        refreshStates();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 20),
                Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(root);

        // Header: back + title (same geometry as SettingsActivity).
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Ui.IconView back = new Ui.IconView(this, Ui.ICON_BACK, ui.fg).glyph(19);
        back.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        back.setContentDescription(FloatingAssistant.t(
                this, FloatingAssistant.S_CLOSE));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        head.addView(back);
        TextView title = new TextView(this);
        title.setText(FloatingAssistant.t(this, FloatingAssistant.S_TITLE));
        title.setTextColor(ui.fg);
        title.setTextSize(24);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(title);
        root.addView(head);

        TextView sub = new TextView(this);
        sub.setText(FloatingAssistant.t(this, FloatingAssistant.S_SHOW_BUBBLE)
                + " · " + FloatingAssistant.statusText(this));
        sub.setTextColor(ui.sub);
        sub.setTextSize(14);
        sub.setPadding(Ui.dp(this, 48), Ui.dp(this, 2), 0, 0);
        root.addView(sub);
        overlayState = sub;

        // Explanation card with bubble preview.
        LinearLayout card = card();
        LinearLayout explain = new LinearLayout(this);
        explain.setOrientation(LinearLayout.HORIZONTAL);
        explain.setGravity(Gravity.CENTER_VERTICAL);
        explain.setPadding(Ui.dp(this, 16), Ui.dp(this, 16),
                Ui.dp(this, 16), Ui.dp(this, 16));
        explain.addView(bubblePreview());
        TextView desc = new TextView(this);
        desc.setText(FloatingAssistant.t(this, FloatingAssistant.S_DESC));
        desc.setTextColor(ui.fg);
        desc.setTextSize(15);
        desc.setLineSpacing(0, 1.4f);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        descLp.leftMargin = Ui.dp(this, 14);
        desc.setLayoutParams(descLp);
        explain.addView(desc);
        card.addView(explain);
        TextView drag = new TextView(this);
        drag.setText(FloatingAssistant.t(this, FloatingAssistant.S_DRAG_NOTE));
        drag.setTextColor(ui.sub);
        drag.setTextSize(13);
        drag.setLineSpacing(0, 1.4f);
        drag.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 16));
        card.addView(drag);
        root.addView(card);

        // Toggle group.
        LinearLayout toggles = card();
        bubbleSwitch = toggleRow(toggles,
                FloatingAssistant.t(this, FloatingAssistant.S_SHOW_BUBBLE),
                FloatingAssistant.t(this, FloatingAssistant.S_OVERLAY_NEED),
                new Switch.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            android.widget.CompoundButton b, boolean on) {
                        if (refreshing) return;
                        setAssistantEnabled(on);
                    }
                });
        toggles.addView(divider());
        remindSwitch = toggleRow(toggles,
                FloatingAssistant.t(this, FloatingAssistant.S_REMIND),
                FloatingAssistant.t(this, FloatingAssistant.S_REMIND_SUB),
                new Switch.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            android.widget.CompoundButton b, boolean on) {
                        if (refreshing) return;
                        // Remind on = not muted (badge + dot shown).
                        FloatingAssistant.setMuted(
                                FloatingSettingsActivity.this, !on);
                    }
                });
        toggles.addView(divider());
        lockSwitch = toggleRow(toggles,
                FloatingAssistant.t(this, FloatingAssistant.S_LOCK_HIDE),
                FloatingAssistant.t(this, FloatingAssistant.S_LOCK_HIDE_SUB),
                new Switch.OnCheckedChangeListener() {
                    @Override public void onCheckedChanged(
                            android.widget.CompoundButton b, boolean on) {
                        if (refreshing) return;
                        FloatingAssistant.setHideOnLock(
                                FloatingSettingsActivity.this, on);
                    }
                });
        root.addView(toggles);

        // Notification permission row (Android 13+ only).
        if (Build.VERSION.SDK_INT >= 33) {
            LinearLayout notifCard = card();
            notifRow = new LinearLayout(this);
            notifRow.setOrientation(LinearLayout.HORIZONTAL);
            notifRow.setGravity(Gravity.CENTER_VERTICAL);
            notifRow.setPadding(Ui.dp(this, 16), Ui.dp(this, 13),
                    Ui.dp(this, 12), Ui.dp(this, 13));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setLayoutParams(new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            TextView l = new TextView(this);
            l.setText(FloatingAssistant.t(
                    this, FloatingAssistant.S_NOTIF_PERM));
            l.setTextColor(ui.fg);
            l.setTextSize(16);
            texts.addView(l);
            notifState = new TextView(this);
            notifState.setTextColor(ui.sub);
            notifState.setTextSize(13);
            notifState.setPadding(0, Ui.dp(this, 2), 0, 0);
            texts.addView(notifState);
            notifRow.addView(texts);
            Ui.IconView chevron = new Ui.IconView(
                    this, Ui.ICON_CHEVRON, ui.hint).glyph(16);
            chevron.setLayoutParams(new LinearLayout.LayoutParams(
                    Ui.dp(this, 20), Ui.dp(this, 20)));
            notifRow.addView(chevron);
            notifRow.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!FloatingAssistant.hasNotificationPermission(
                            FloatingSettingsActivity.this)) {
                        requestPermissions(new String[]{
                                "android.permission.POST_NOTIFICATIONS"},
                                REQ_NOTIF);
                    }
                }
            });
            notifCard.addView(notifRow);
            root.addView(notifCard);
        }

        // Primary action: system overlay-permission page.
        TextView go = new TextView(this);
        go.setText(FloatingAssistant.t(this, FloatingAssistant.S_GO_SYSTEM));
        go.setTextColor(ui.onAccent);
        go.setTextSize(16);
        go.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        go.setGravity(Gravity.CENTER);
        go.setBackground(ui.box(ui.accent, 0, 999, this));
        LinearLayout.LayoutParams goLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        goLp.topMargin = Ui.dp(this, 20);
        go.setLayoutParams(goLp);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Turning the bubble on first means returning from
                // system settings lands on a live bubble.
                if (!FloatingAssistant.isEnabled(
                        FloatingSettingsActivity.this)) {
                    setAssistantEnabled(true);
                }
                FloatingAssistant.openOverlaySettings(
                        FloatingSettingsActivity.this);
            }
        });
        root.addView(go);

        TextView note = new TextView(this);
        note.setText(FloatingAssistant.t(
                this, FloatingAssistant.S_DEGRADE_NOTE));
        note.setTextColor(ui.sub);
        note.setTextSize(13);
        note.setGravity(Gravity.CENTER);
        note.setPadding(Ui.dp(this, 8), Ui.dp(this, 14),
                Ui.dp(this, 8), 0);
        root.addView(note);

        setContentView(scroll);
        refreshStates();
    }

    private void setAssistantEnabled(boolean on) {
        FloatingAssistant.setEnabled(this, on);
        if (on) {
            if (Build.VERSION.SDK_INT >= 33
                    && !FloatingAssistant.hasNotificationPermission(this)) {
                requestPermissions(new String[]{
                        "android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF);
            }
            FloatingBubbleService.start(this);
            Toast.makeText(this, FloatingAssistant.t(
                    this, FloatingAssistant.S_ENABLED_TOAST),
                    Toast.LENGTH_SHORT).show();
        } else {
            FloatingBubbleService.stop(this);
            Toast.makeText(this, FloatingAssistant.t(
                    this, FloatingAssistant.S_DISABLED_TOAST),
                    Toast.LENGTH_SHORT).show();
        }
        refreshStates();
    }

    private void refreshStates() {
        refreshing = true;
        try {
            if (bubbleSwitch != null) {
                bubbleSwitch.setChecked(FloatingAssistant.isEnabled(this));
            }
            if (remindSwitch != null) {
                remindSwitch.setChecked(!FloatingAssistant.isMuted(this));
            }
            if (lockSwitch != null) {
                lockSwitch.setChecked(FloatingAssistant.hideOnLock(this));
            }
            if (overlayState != null) {
                overlayState.setText(FloatingAssistant.canOverlay(this)
                        ? FloatingAssistant.t(this,
                                FloatingAssistant.S_OVERLAY_GRANTED)
                        : FloatingAssistant.statusText(this));
            }
            if (notifState != null) {
                boolean granted =
                        FloatingAssistant.hasNotificationPermission(this);
                notifState.setText(FloatingAssistant.t(this, granted
                        ? FloatingAssistant.S_GRANTED
                        : FloatingAssistant.S_NOT_GRANTED)
                        + " · " + FloatingAssistant.t(this,
                                FloatingAssistant.S_NOTIF_PERM_SUB));
            }
        } finally {
            refreshing = false;
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF) {
            // Service already running; refresh its notification so
            // it becomes visible once permission lands.
            if (FloatingAssistant.isEnabled(this)) {
                FloatingBubbleService.refreshState();
            }
            refreshStates();
        }
    }

    // ---------------- pieces ----------------

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.box(ui.card, ui.border, 20, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 16);
        card.setLayoutParams(lp);
        return card;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(ui.border);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                Math.max(1, Ui.dp(this, 1)));
        lp.leftMargin = Ui.dp(this, 16);
        d.setLayoutParams(lp);
        return d;
    }

    private Switch toggleRow(LinearLayout parent, String label, String sub,
            Switch.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, 12), Ui.dp(this, 10));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(ui.fg);
        l.setTextSize(16);
        texts.addView(l);
        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextColor(ui.sub);
        s.setTextSize(13);
        s.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(s);
        row.addView(texts);
        Switch sw = new Switch(this);
        sw.setShowText(false);
        sw.setMinHeight(Ui.dp(this, 48));
        // Neutral ink switch, same tint family as proxy settings.
        sw.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ui.dark ? 0xFF101010 : 0xFFFFFFFF,
                        ui.dark ? 0xFF9AA0A6 : 0xFFFFFFFF}));
        sw.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{ui.accent, ui.chip}));
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // Whole row is the 48dp+ target, not just the switch.
                Switch s2 = (Switch) ((LinearLayout) v).getChildAt(1);
                s2.setChecked(!s2.isChecked());
            }
        });
        parent.addView(row);
        return sw;
    }

    /** Static preview of the bubble, same drawing as the service. */
    private View bubblePreview() {
        FrameLayout wrap = new FrameLayout(this);
        int size = Ui.dp(this, 56);
        wrap.setLayoutParams(new LinearLayout.LayoutParams(size, size));
        View disc = new View(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(0xFFFFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(this, 1)), ui.border);
        disc.setBackground(bg);
        FrameLayout.LayoutParams discLp = new FrameLayout.LayoutParams(
                size - Ui.dp(this, 6), size - Ui.dp(this, 6));
        discLp.gravity = Gravity.CENTER;
        wrap.addView(disc, discLp);
        Ui.IconView glyph = new Ui.IconView(this, Ui.ICON_CHAT, 0xFF181818)
                .glyph(25);
        FrameLayout.LayoutParams glyphLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 32), Ui.dp(this, 32));
        glyphLp.gravity = Gravity.CENTER;
        wrap.addView(glyph, glyphLp);
        View dot = new View(this);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setShape(GradientDrawable.OVAL);
        dotBg.setColor(0xFF2FBF5A);
        dotBg.setStroke(Math.max(1, Ui.dp(this, 2)), 0xFFFFFFFF);
        dot.setBackground(dotBg);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(
                Ui.dp(this, 12), Ui.dp(this, 12));
        dotLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        dotLp.rightMargin = Ui.dp(this, 5);
        dotLp.bottomMargin = Ui.dp(this, 5);
        wrap.addView(dot, dotLp);
        return wrap;
    }
}
