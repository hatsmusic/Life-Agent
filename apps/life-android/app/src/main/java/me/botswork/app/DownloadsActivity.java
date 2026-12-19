package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Download list: progress, pause/resume/cancel, retry, open /
 * install, share, copy link, ask-the-bot fallback, storage
 * location. Monochrome Ui tokens, grouped cards, 48dp targets,
 * self-drawn icons — same system as the rest of Life native.
 */
public class DownloadsActivity extends Activity {
    private Ui ui;
    private LinearLayout listBox;
    private TextView storageLine;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private String lastSignature = "";
    private final Set<String> promptedApk = new HashSet<String>();
    private boolean firstRender = true;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            render(false);
            handler.postDelayed(this, 600);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        if ("ar".equals(Downloads.langOf(this))) {
            getWindow().getDecorView().setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(ui.bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(Ui.dp(this, 16), Ui.dp(this, 14),
                Ui.dp(this, 16), Ui.dp(this, 32));
        scroll.addView(root);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Ui.IconView back = new Ui.IconView(this, Ui.ICON_BACK, ui.fg).glyph(19);
        back.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        back.setContentDescription("Back");
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        head.addView(back);
        TextView title = new TextView(this);
        title.setText(Downloads.t(this, Downloads.S_TITLE));
        title.setTextColor(ui.fg);
        title.setTextSize(20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(title);
        TextView clear = chip(Downloads.t(this, Downloads.S_CLEAR), false);
        clear.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Downloads.get(DownloadsActivity.this).clearFinished();
                render(true);
            }
        });
        head.addView(clear);
        root.addView(head);

        storageLine = new TextView(this);
        storageLine.setTextColor(ui.sub);
        storageLine.setTextSize(13);
        storageLine.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), 0);
        root.addView(storageLine);

        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);
        setContentView(scroll);
        render(true);
    }

    @Override protected void onResume() {
        super.onResume();
        handler.post(ticker);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(ticker);
        super.onPause();
    }

    private String signature(List<Downloads.Item> items) {
        StringBuilder sb = new StringBuilder();
        for (Downloads.Item it : items) {
            sb.append(it.id).append('|').append(it.status).append('|')
                    .append(it.total > 0 ? Downloads.pct(it) : it.done / 65536)
                    .append('|').append(it.error).append(';');
        }
        return sb.toString();
    }

    private void render(boolean force) {
        Downloads d = Downloads.get(this);
        List<Downloads.Item> items = d.list();
        String sig = signature(items);
        if (!force && sig.equals(lastSignature)) return;
        boolean wasFirst = firstRender;
        firstRender = false;
        lastSignature = sig;
        storageLine.setText(Downloads.t(this, Downloads.S_LOCATION)
                + ": " + d.storageLabel());
        listBox.removeAllViews();
        if (items.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(Downloads.t(this, Downloads.S_EMPTY));
            empty.setTextColor(ui.fg);
            empty.setTextSize(16);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, Ui.dp(this, 64), 0, Ui.dp(this, 8));
            listBox.addView(empty);
            TextView sub = new TextView(this);
            sub.setText(Downloads.t(this, Downloads.S_EMPTY_SUB));
            sub.setTextColor(ui.sub);
            sub.setTextSize(14);
            sub.setGravity(Gravity.CENTER);
            sub.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
            listBox.addView(sub);
            return;
        }
        for (Downloads.Item it : items) {
            listBox.addView(card(it));
            if (!wasFirst && Downloads.ST_DONE.equals(it.status) && it.isApk()
                    && !promptedApk.contains(it.id)) {
                promptedApk.add(it.id);
                d.promptInstall(this, it);
            } else if (Downloads.ST_DONE.equals(it.status)) {
                promptedApk.add(it.id);
            }
        }
    }

    private View card(final Downloads.Item it) {
        final Downloads d = Downloads.get(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(ui.box(ui.card, ui.border, 18, this));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12),
                Ui.dp(this, 14), Ui.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        card.setLayoutParams(lp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout tile = new LinearLayout(this);
        tile.setGravity(Gravity.CENTER);
        tile.setBackground(ui.box(ui.chip, 0, 12, this));
        tile.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44)));
        Ui.IconView icon = new Ui.IconView(this, Ui.ICON_DOWNLOAD, ui.fg).glyph(21);
        icon.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 44), Ui.dp(this, 44)));
        tile.addView(icon);
        row.addView(tile);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = Ui.dp(this, 12);
        tlp.rightMargin = Ui.dp(this, 8);
        texts.setLayoutParams(tlp);
        TextView name = new TextView(this);
        name.setText(it.name);
        name.setTextColor(ui.fg);
        name.setTextSize(15);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView status = new TextView(this);
        status.setText(statusText(it));
        status.setTextColor(Downloads.ST_FAILED.equals(it.status) ? ui.danger : ui.sub);
        status.setTextSize(13);
        status.setPadding(0, Ui.dp(this, 3), 0, 0);
        texts.addView(status);
        row.addView(texts);

        Ui.IconView more = new Ui.IconView(this, Ui.ICON_MORE, ui.sub).glyph(19);
        more.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48)));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMore(it); }
        });
        row.addView(more);
        card.addView(row);

        if (it.active() || Downloads.ST_PAUSED.equals(it.status)
                || Downloads.ST_FAILED.equals(it.status)) {
            ProgressBar bar = new ProgressBar(this, null,
                    android.R.attr.progressBarStyleHorizontal);
            bar.setMax(100);
            if (it.total > 0) {
                bar.setIndeterminate(false);
                bar.setProgress(Downloads.pct(it));
            } else {
                bar.setIndeterminate(Downloads.ST_RUNNING.equals(it.status));
                bar.setProgress(0);
            }
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                bar.setProgressTintList(
                        android.content.res.ColorStateList.valueOf(ui.fg));
                bar.setProgressBackgroundTintList(
                        android.content.res.ColorStateList.valueOf(ui.border));
                bar.setIndeterminateTintList(
                        android.content.res.ColorStateList.valueOf(ui.fg));
            }
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
            blp.topMargin = Ui.dp(this, 12);
            bar.setLayoutParams(blp);
            card.addView(bar);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, Ui.dp(this, 10), 0, 0);
        if (Downloads.ST_RUNNING.equals(it.status)
                || Downloads.ST_QUEUED.equals(it.status)) {
            actions.addView(actionChip(Downloads.t(this, Downloads.S_PAUSE),
                    new Runnable() { @Override public void run() { d.pause(it.id); render(true); } }));
            actions.addView(actionChip(Downloads.t(this, Downloads.S_CANCEL),
                    new Runnable() { @Override public void run() { d.cancel(it.id); render(true); } }));
        } else if (Downloads.ST_PAUSED.equals(it.status)) {
            actions.addView(actionChip(Downloads.t(this, Downloads.S_RESUME),
                    new Runnable() { @Override public void run() { d.resume(it.id); render(true); } }));
            actions.addView(actionChip(Downloads.t(this, Downloads.S_CANCEL),
                    new Runnable() { @Override public void run() { d.cancel(it.id); render(true); } }));
        } else if (Downloads.ST_FAILED.equals(it.status)
                || Downloads.ST_CANCELLED.equals(it.status)) {
            actions.addView(actionChip(Downloads.t(this, Downloads.S_RETRY),
                    new Runnable() { @Override public void run() { d.resume(it.id); render(true); } }));
            actions.addView(actionChip(Downloads.t(this, Downloads.S_ASK_BOT),
                    new Runnable() { @Override public void run() { d.askBot(DownloadsActivity.this, it); } }));
        } else if (Downloads.ST_DONE.equals(it.status)) {
            actions.addView(actionChip(
                    Downloads.t(this, it.isApk() ? Downloads.S_INSTALL : Downloads.S_OPEN),
                    new Runnable() { @Override public void run() { d.openFile(DownloadsActivity.this, it); } }));
            actions.addView(actionChip(Downloads.t(this, Downloads.S_SHARE),
                    new Runnable() { @Override public void run() { d.shareFile(DownloadsActivity.this, it); } }));
        }
        if (actions.getChildCount() > 0) card.addView(actions);
        return card;
    }

    private String statusText(Downloads.Item it) {
        String size = Downloads.fmtSize(it.done)
                + (it.total > 0 ? " / " + Downloads.fmtSize(it.total) : "");
        if (Downloads.ST_RUNNING.equals(it.status)) {
            return Downloads.t(this, Downloads.S_DOWNLOADING) + " · "
                    + (it.total > 0 ? Downloads.pct(it) + "% · " : "") + size
                    + (it.speed > 0 ? " · " + Downloads.fmtSize(it.speed) + "/s" : "");
        }
        if (Downloads.ST_QUEUED.equals(it.status)) {
            return Downloads.t(this, Downloads.S_QUEUED) + " · " + size;
        }
        if (Downloads.ST_PAUSED.equals(it.status)) {
            return Downloads.t(this, Downloads.S_PAUSED_ST) + " · "
                    + (it.total > 0 ? Downloads.pct(it) + "% · " : "") + size;
        }
        if (Downloads.ST_FAILED.equals(it.status)) {
            return Downloads.t(this, Downloads.S_FAILED_ST)
                    + (it.error != null && it.error.length() > 0 ? ": " + it.error : "")
                    + " · " + size;
        }
        if (Downloads.ST_CANCELLED.equals(it.status)) {
            return Downloads.t(this, Downloads.S_CANCELLED_ST);
        }
        return Downloads.t(this, Downloads.S_DONE_ST) + " · "
                + Downloads.fmtSize(it.done) + " · "
                + Downloads.get(this).storageLabel();
    }

    private TextView chip(String label, boolean primary) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextColor(primary ? ui.onAccent : ui.fg);
        b.setTextSize(14);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(Ui.dp(this, 48));
        b.setPadding(Ui.dp(this, 16), Ui.dp(this, 10),
                Ui.dp(this, 16), Ui.dp(this, 10));
        b.setBackground(ui.box(primary ? ui.accent : ui.chip,
                primary ? 0 : ui.border, 999, this));
        return b;
    }

    private TextView actionChip(String label, final Runnable run) {
        TextView b = chip(label, false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(this, 8);
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { run.run(); }
        });
        return b;
    }

    private void showMore(final Downloads.Item it) {
        final Downloads d = Downloads.get(this);
        final String[] labels = new String[]{
                Downloads.t(this, Downloads.S_SHARE),
                Downloads.t(this, Downloads.S_COPY_LINK),
                Downloads.t(this, Downloads.S_ASK_BOT),
                Downloads.t(this, Downloads.S_DELETE_RECORD),
                Downloads.t(this, Downloads.S_DELETE_FILE)};
        new AlertDialog.Builder(this)
                .setTitle(it.name)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dlg, int which) {
                        if (which == 0) d.shareFile(DownloadsActivity.this, it);
                        else if (which == 1) d.copyLink(DownloadsActivity.this, it);
                        else if (which == 2) d.askBot(DownloadsActivity.this, it);
                        else if (which == 3) { d.remove(it.id, false); render(true); }
                        else { d.remove(it.id, true); render(true); }
                    }
                })
                .setNegativeButton(Downloads.t(this, Downloads.S_CANCEL), null)
                .show();
    }
}
