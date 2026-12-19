package me.botswork.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.speech.RecognizerIntent;
import android.text.method.LinkMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Native chat screen.
 * History: GET /agent/hosted/sessions/{id}/state
 *          -> state.messages[] {role, content, reasoningContent, toolCalls}
 * Send:    (create session if needed) POST /agent/hosted/sessions
 *          {localBotId} -> {sessionId}; attachments first via
 *          POST /agent/hosted/uploads?bot=mlfai-main (raw bytes,
 *          x-file-name header) -> {uploadId,name}, referenced in the
 *          task text as "upload:<id> (<name>)" exactly like the web
 *          client; then POST .../sessions/{id}/runs {task, clientMsgId}
 *          -> 202 {runId}; reply streams over
 *          GET .../sessions/{id}/events (SSE).
 * Stop:    POST .../runs/{runId}/cancel.
 */
public class ChatActivity extends Activity {
    public static final String EXTRA_SESSION_ID = "session_id";
    public static final String EXTRA_TITLE = "title";
    private static final int PICK_FILE_REQUEST = 2001;
    private static final int SPEECH_REQUEST = 2002;
    private static final int MAX_ATTACH_BYTES = 10 * 1024 * 1024;

    private Ui ui;
    private String sessionId;
    private String title;
    private ScrollView scroll;
    private LinearLayout messageList;
    private LinearLayout attachBar;
    private LinearLayout suggestBar;
    private EditText input;
    private Ui.IconView sendIcon;
    private FrameLayout sendButton;
    private TextView statusView;
    private ProgressBar topProgress;
    private TextView titleView;
    private TextView modelButton;
    private View drawerScrim;
    private LinearLayout drawerPanel;
    private LinearLayout drawerList;
    private TextView drawerStatus;
    private String drawerQuery = "";
    private final List<DrawerRow> drawerRows = new ArrayList<DrawerRow>();
    private boolean drawerLoading = false;
    private JSONObject bandView;
    private UpdateChecker updateChecker;
    private String lastProxySignature = "";

    private static final class DrawerRow {
        String id; String title; String preview = ""; long updatedAt;
        String status = ""; boolean pinned; boolean generic;
    }

    private final List<Attachment> pendingAttachments = new ArrayList<Attachment>();
    private volatile boolean running = false;
    private volatile boolean stopRequested = false;
    private volatile String currentRunId = "";
    private volatile long lastSeq = 0;
    private boolean historyLoaded = false;
    private boolean botEnsured = false;

    private static final class Attachment {
        String name;
        String mime;
        byte[] bytes;
    }

    /** Live assistant turn being streamed. */
    private static final class Turn {
        LinearLayout container;
        TextView reasoningView;
        TextView toolView;
        TextView bodyView;
        TextView noticeView;
        StringBuilder reasoning = new StringBuilder();
        List<String> toolLines = new ArrayList<String>();
        // Text segments by messageId; a segment followed by a tool
        // call is working narration, not the final reply (same rule
        // as the web client).
        LinkedHashMap<String, StringBuilder> segments = new LinkedHashMap<String, StringBuilder>();
        java.util.Set<String> narrationIds = new java.util.HashSet<String>();
        String lastSegmentId = null;
        boolean finished = false;
        boolean failed = false;
        String failText = "";
        List<String> suggestions = new ArrayList<String>();

        String bodyText() {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, StringBuilder> e : segments.entrySet()) {
                if (narrationIds.contains(e.getKey())) continue;
                sb.append(e.getValue());
            }
            if (sb.length() == 0) {
                for (StringBuilder s : segments.values()) sb.append(s);
            }
            return sb.toString();
        }

        String narrationText() {
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, StringBuilder> e : segments.entrySet()) {
                if (!narrationIds.contains(e.getKey())) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(e.getValue());
            }
            return sb.toString();
        }
    }

    private Turn liveTurn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = Ui.of(this);
        sessionId = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SESSION_ID);
        title = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_TITLE);
        if (title == null || title.length() == 0) {
            title = sessionId == null ? "新对话" : "对话";
        }
        if (!SessionStore.isLoggedIn(this)) {
            Intent login = new Intent(this, LoginActivity.class);
            login.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(login);
            finish();
            return;
        }
        updateChecker = new UpdateChecker(this);
        buildUi();
        if (sessionId != null && sessionId.length() > 0) {
            SessionStore.saveLastSession(this, sessionId, title);
            loadHistory();
        } else {
            historyLoaded = true;
            addSystemNote("有什么可以帮你？在下面输入消息开始对话。");
        }
        lastProxySignature = ProxyManager.configSignature(this);
        ProxyManager.apply(this, new ProxyManager.Callback() {
            @Override public void onDone(boolean ok, String message) {
                if (!ok) Toast.makeText(ChatActivity.this, message, Toast.LENGTH_LONG).show();
                loadModelStatus();
                updateChecker.check(false);
            }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        String sig = ProxyManager.configSignature(this);
        if (!sig.equals(lastProxySignature)) {
            lastProxySignature = sig;
            ProxyManager.apply(this, null);
        }
    }

    @Override public void onBackPressed() {
        if (drawerPanel != null && drawerPanel.getVisibility() == View.VISIBLE) {
            closeDrawer();
        } else {
            moveTaskToBack(true);
        }
    }

    // ---------------- UI construction ----------------

    private void buildUi() {
        FrameLayout frame = new FrameLayout(this);
        frame.setBackgroundColor(ui.bg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(ui.bg);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // Web .ag-head: hamburger (history drawer) left, bot/title
        // centre, settings right. New chat beside settings.
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        Ui.IconView menu = new Ui.IconView(this, Ui.ICON_MENU, ui.fg);
        menu.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        menu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDrawer(); }
        });
        bar.addView(menu);
        titleView = new TextView(this);
        titleView.setText(title);
        titleView.setTextColor(ui.fg);
        titleView.setTextSize(16);
        titleView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setGravity(Gravity.CENTER);
        bar.addView(titleView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Ui.IconView newChat = new Ui.IconView(this, Ui.ICON_EDIT, ui.fg);
        newChat.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        newChat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startNewChat(); }
        });
        bar.addView(newChat);
        Ui.IconView settings = new Ui.IconView(this, Ui.ICON_SETTINGS, ui.fg);
        settings.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        settings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsMenu(); }
        });
        bar.addView(settings);
        topProgress = new ProgressBar(this);
        topProgress.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        topProgress.setVisibility(View.GONE);
        bar.addView(topProgress);
        root.addView(bar);
        root.addView(divider());

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        messageList.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        scroll.addView(messageList);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        statusView = new TextView(this);
        statusView.setTextColor(ui.sub);
        statusView.setTextSize(13);
        statusView.setPadding(Ui.dp(this, 18), Ui.dp(this, 2), Ui.dp(this, 18), Ui.dp(this, 6));
        statusView.setVisibility(View.GONE);
        root.addView(statusView);

        suggestBar = new LinearLayout(this);
        suggestBar.setOrientation(LinearLayout.HORIZONTAL);
        suggestBar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 6));
        suggestBar.setVisibility(View.GONE);
        root.addView(suggestBar);

        attachBar = new LinearLayout(this);
        attachBar.setOrientation(LinearLayout.HORIZONTAL);
        attachBar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 6));
        attachBar.setVisibility(View.GONE);
        root.addView(attachBar);

        LinearLayout composerOuter = new LinearLayout(this);
        composerOuter.setOrientation(LinearLayout.HORIZONTAL);
        composerOuter.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.HORIZONTAL);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        composer.setBackground(ui.box(ui.card, ui.border, 26, this));
        composerOuter.addView(composer, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Ui.IconView attach = new Ui.IconView(this, Ui.ICON_PLUS, ui.sub);
        attach.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        attach.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPlusPanel(); }
        });
        composer.addView(attach);

        input = new EditText(this);
        input.setHint("输入消息…");
        input.setHintTextColor(ui.hint);
        input.setTextColor(ui.fg);
        input.setTextSize(16);
        input.setMaxLines(5);
        input.setPadding(Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10));
        input.setBackground(null);
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        inputLp.leftMargin = Ui.dp(this, 6);
        inputLp.rightMargin = Ui.dp(this, 8);
        input.setLayoutParams(inputLp);
        composer.addView(input);

        Ui.IconView mic = new Ui.IconView(this, Ui.ICON_MIC, ui.sub);
        mic.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 42)));
        mic.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startSpeech(); }
        });
        composer.addView(mic);
        modelButton = new TextView(this);
        modelButton.setText("模型");
        modelButton.setTextColor(ui.sub);
        modelButton.setTextSize(13);
        modelButton.setSingleLine(true);
        modelButton.setEllipsize(android.text.TextUtils.TruncateAt.END);
        modelButton.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        modelButton.setBackground(ui.box(ui.chip, 0, 999, this));
        LinearLayout.LayoutParams modelLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        modelLp.rightMargin = Ui.dp(this, 6);
        modelLp.gravity = Gravity.CENTER_VERTICAL;
        modelButton.setLayoutParams(modelLp);
        modelButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showBandPicker(); }
        });
        composer.addView(modelButton);

        sendButton = new FrameLayout(this);
        sendButton.setBackground(ui.box(ui.accent, 0, 21, this));
        sendButton.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        sendIcon = new Ui.IconView(this, Ui.ICON_SEND, ui.onAccent);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24));
        iconLp.gravity = Gravity.CENTER;
        sendButton.addView(sendIcon, iconLp);
        sendButton.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (running) stopRun();
                else sendMessage();
            }
        });
        composer.addView(sendButton);
        root.addView(composerOuter);

        buildDrawer(frame);
        setContentView(frame);
    }

    // ---------------- history drawer (web .ag-side) ----------------

    private void buildDrawer(FrameLayout frame) {
        drawerScrim = new View(this);
        drawerScrim.setBackgroundColor(0x88000000);
        drawerScrim.setVisibility(View.GONE);
        drawerScrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); }
        });
        frame.addView(drawerScrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setBackgroundColor(ui.bg);
        drawerPanel.setVisibility(View.GONE);
        int width = Math.min(Ui.dp(this, 340),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.86f));
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(
                width, FrameLayout.LayoutParams.MATCH_PARENT);
        dlp.gravity = Gravity.START;
        frame.addView(drawerPanel, dlp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 8));
        TextView ht = new TextView(this);
        ht.setText("历史对话");
        ht.setTextColor(ui.fg); ht.setTextSize(18);
        ht.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(ht, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView newBtn = new TextView(this);
        newBtn.setText("+ 新对话");
        newBtn.setTextColor(ui.onAccent); newBtn.setTextSize(14);
        newBtn.setPadding(Ui.dp(this, 12), Ui.dp(this, 7), Ui.dp(this, 12), Ui.dp(this, 7));
        newBtn.setBackground(ui.box(ui.accent, 0, 999, this));
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); startNewChat(); }
        });
        head.addView(newBtn);
        Ui.IconView close = new Ui.IconView(this, Ui.ICON_CLOSE, ui.sub);
        close.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeDrawer(); }
        });
        head.addView(close);
        drawerPanel.addView(head);

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        searchRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 5), Ui.dp(this, 12), Ui.dp(this, 5));
        searchRow.setBackground(ui.box(ui.card, ui.border, 999, this));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.leftMargin = Ui.dp(this, 16); slp.rightMargin = Ui.dp(this, 16);
        slp.bottomMargin = Ui.dp(this, 8);
        searchRow.setLayoutParams(slp);
        Ui.IconView si = new Ui.IconView(this, Ui.ICON_SEARCH, ui.hint);
        si.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        searchRow.addView(si);
        final EditText search = new EditText(this);
        search.setHint("搜索对话"); search.setHintTextColor(ui.hint);
        search.setTextColor(ui.fg); search.setTextSize(15);
        search.setSingleLine(true); search.setBackground(null);
        search.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence c, int a, int b, int d) {}
            @Override public void onTextChanged(CharSequence c, int a, int b, int d) {
                drawerQuery = c == null ? "" : c.toString().trim();
                renderDrawer();
            }
            @Override public void afterTextChanged(android.text.Editable e) {}
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        drawerPanel.addView(searchRow);

        drawerStatus = new TextView(this);
        drawerStatus.setTextColor(ui.sub); drawerStatus.setTextSize(14);
        drawerStatus.setGravity(Gravity.CENTER);
        drawerStatus.setPadding(Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 8));
        drawerStatus.setVisibility(View.GONE);
        drawerPanel.addView(drawerStatus);

        ScrollView dscroll = new ScrollView(this);
        dscroll.setFillViewport(true);
        drawerList = new LinearLayout(this);
        drawerList.setOrientation(LinearLayout.VERTICAL);
        drawerList.setPadding(Ui.dp(this, 12), Ui.dp(this, 2), Ui.dp(this, 12), Ui.dp(this, 12));
        dscroll.addView(drawerList);
        drawerPanel.addView(dscroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        drawerPanel.addView(divider());
        drawerPanel.addView(drawerFooterRow(Ui.ICON_SHOP, "商店",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeDrawer();
                        startActivity(WebActivity.intent(ChatActivity.this,
                                AppConfig.storeUrl(), "商店"));
                    }
                }));
        drawerPanel.addView(drawerFooterRow(Ui.ICON_USER, "我的",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { closeDrawer(); showSettingsMenu(); }
                }));
        drawerPanel.addView(drawerFooterRow(Ui.ICON_PROXY, "代理设置",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        closeDrawer();
                        startActivity(new Intent(ChatActivity.this, ProxySettingsActivity.class));
                    }
                }));
        String acct = SessionStore.displayName(this);
        if (acct.length() == 0) acct = SessionStore.email(this);
        if (acct.length() > 0) {
            TextView acctView = new TextView(this);
            acctView.setText(acct);
            acctView.setTextColor(ui.sub); acctView.setTextSize(13);
            acctView.setSingleLine(true);
            acctView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            acctView.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), Ui.dp(this, 14));
            drawerPanel.addView(acctView);
        }
    }

    private View drawerFooterRow(int icon, String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        Ui.IconView iv = new Ui.IconView(this, icon, ui.fg);
        iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        row.addView(iv);
        TextView t = new TextView(this);
        t.setText(label); t.setTextColor(ui.fg); t.setTextSize(16);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        row.addView(t);
        row.setOnClickListener(click);
        return row;
    }

    private void openDrawer() {
        drawerScrim.setVisibility(View.VISIBLE);
        drawerPanel.setVisibility(View.VISIBLE);
        drawerPanel.setTranslationX(-drawerPanel.getWidth());
        drawerPanel.animate().translationX(0).setDuration(180).start();
        loadDrawerSessions();
    }

    private void closeDrawer() {
        if (drawerPanel == null) return;
        drawerPanel.animate().translationX(-drawerPanel.getWidth()).setDuration(150)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        drawerPanel.setVisibility(View.GONE);
                        drawerPanel.setTranslationX(0);
                    }
                }).start();
        drawerScrim.setVisibility(View.GONE);
    }

    private void loadDrawerSessions() {
        if (drawerLoading) return;
        drawerLoading = true;
        if (drawerRows.isEmpty()) {
            drawerStatus.setText("正在加载…");
            drawerStatus.setVisibility(View.VISIBLE);
        }
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Api.Result r = Api.hosted(ChatActivity.this, "GET",
                            "/agent/hosted/sessions", null);
                    if (r.status == 401) { onAuthLost(); return; }
                    if (!r.ok() || r.json == null) throw new Exception(r.message());
                    JSONArray arr = r.json.optJSONArray("sessions");
                    final List<DrawerRow> rows = new ArrayList<DrawerRow>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            DrawerRow row = new DrawerRow();
                            row.id = firstNonEmpty(o, "id", "sessionId", "fwSessionId");
                            if (row.id.length() == 0 || SessionStore.hidden(ChatActivity.this, row.id)) continue;
                            String summary = firstNonEmpty(o, "summary", "title", "name");
                            String local = SessionStore.title(ChatActivity.this, row.id);
                            row.generic = isGenericTitle(summary);
                            row.title = local.length() > 0 ? local
                                    : (!row.generic && summary.length() > 0 ? summary : "对话");
                            row.preview = SessionStore.preview(ChatActivity.this, row.id);
                            row.pinned = SessionStore.pinned(ChatActivity.this, row.id);
                            row.status = firstNonEmpty(o, "runStatus", "status");
                            row.updatedAt = firstTime(o, "updatedAt", "lastActivityAt", "createdAt", "startedAt");
                            rows.add(row);
                        }
                    }
                    sortDrawer(rows);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            drawerLoading = false;
                            drawerRows.clear(); drawerRows.addAll(rows);
                            renderDrawer();
                            enrichDrawer(rows);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            drawerLoading = false;
                            if (drawerRows.isEmpty()) {
                                drawerStatus.setText("历史加载失败：" + e.getMessage());
                                drawerStatus.setVisibility(View.VISIBLE);
                            }
                        }
                    });
                }
            }
        }, "drawer-sessions").start();
    }

    private void enrichDrawer(final List<DrawerRow> rows) {
        new Thread(new Runnable() {
            @Override public void run() {
                int done = 0; boolean changed = false;
                for (DrawerRow row : rows) {
                    if (done >= 20) break;
                    if (!row.generic && row.preview.length() > 0) continue;
                    done++;
                    try {
                        Api.Result r = Api.hosted(ChatActivity.this, "GET",
                                "/agent/hosted/sessions/" + Uri.encode(row.id) + "/state", null);
                        if (!r.ok() || r.json == null) continue;
                        JSONObject state = r.json.optJSONObject("state");
                        JSONArray msgs = state == null ? null : state.optJSONArray("messages");
                        if (msgs == null) continue;
                        String firstUser = "", last = "";
                        for (int i = 0; i < msgs.length(); i++) {
                            JSONObject m = msgs.optJSONObject(i);
                            if (m == null) continue;
                            String role = m.optString("role", "");
                            String c = cleanText(m.optString("content", ""));
                            if (c.length() == 0) continue;
                            if ("user".equals(role) && firstUser.length() == 0) firstUser = c;
                            if ("user".equals(role) || "assistant".equals(role)) last = c;
                        }
                        if (row.generic && firstUser.length() > 0
                                && SessionStore.title(ChatActivity.this, row.id).length() == 0) {
                            row.title = firstUser.length() > 60 ? firstUser.substring(0, 60) : firstUser;
                            row.generic = false;
                            SessionStore.saveTitle(ChatActivity.this, row.id, row.title);
                            changed = true;
                        }
                        if (last.length() > 0 && !last.equals(row.title)) {
                            row.preview = last;
                            SessionStore.savePreview(ChatActivity.this, row.id, last);
                            changed = true;
                        }
                    } catch (Exception ignored) {}
                }
                if (changed) runOnUiThread(new Runnable() {
                    @Override public void run() { renderDrawer(); }
                });
            }
        }, "drawer-enrich").start();
    }

    private void renderDrawer() {
        if (drawerList == null) return;
        drawerList.removeAllViews();
        String q = drawerQuery.toLowerCase(java.util.Locale.CHINA);
        List<DrawerRow> shown = new ArrayList<DrawerRow>();
        for (DrawerRow r : drawerRows) {
            if (q.length() == 0 || r.title.toLowerCase(java.util.Locale.CHINA).contains(q)
                    || r.preview.toLowerCase(java.util.Locale.CHINA).contains(q)) shown.add(r);
        }
        if (shown.isEmpty()) {
            drawerStatus.setText(q.length() > 0 ? "没有找到相关对话。" : "还没有对话，点“新对话”开始。");
            drawerStatus.setVisibility(View.VISIBLE);
            return;
        }
        drawerStatus.setVisibility(View.GONE);
        String lastGroup = "";
        for (final DrawerRow row : shown) {
            String group = row.pinned ? "置顶" : groupLabel(row.updatedAt);
            if (!group.equals(lastGroup)) {
                lastGroup = group;
                TextView g = new TextView(this);
                g.setText(group); g.setTextColor(ui.sub); g.setTextSize(12);
                g.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                g.setPadding(Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 4));
                drawerList.addView(g);
            }
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.HORIZONTAL);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
            if (row.id.equals(sessionId)) item.setBackground(ui.box(ui.card, 0, 14, this));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            TextView t = new TextView(this);
            t.setText(row.title); t.setTextColor(ui.fg); t.setTextSize(15);
            t.setSingleLine(true); t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            texts.addView(t);
            String preview = row.preview;
            if (row.status.length() > 0 && !"completed".equals(row.status)
                    && !"finished".equals(row.status) && !"idle".equals(row.status)) {
                preview = preview.length() > 0 ? "进行中 · " + preview : "进行中";
            }
            if (preview.length() > 0) {
                TextView pv = new TextView(this);
                pv.setText(preview); pv.setTextColor(ui.sub); pv.setTextSize(13);
                pv.setSingleLine(true); pv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                pv.setPadding(0, Ui.dp(this, 2), 0, 0);
                texts.addView(pv);
            }
            item.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (row.pinned) {
                Ui.IconView pin = new Ui.IconView(this, Ui.ICON_PIN, ui.sub);
                pin.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16)));
                item.addView(pin);
            }
            TextView time = new TextView(this);
            time.setText(relativeTime(row.updatedAt));
            time.setTextColor(ui.hint); time.setTextSize(12);
            time.setPadding(Ui.dp(this, 8), 0, 0, 0);
            item.addView(time);
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    closeDrawer();
                    switchSession(row.id, row.title);
                }
            });
            item.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    showDrawerMenu(row);
                    return true;
                }
            });
            drawerList.addView(item);
            drawerList.addView(divider());
        }
    }

    private void showDrawerMenu(final DrawerRow row) {
        String[] items = {row.pinned ? "取消置顶" : "置顶", "重命名", "从列表移除"};
        new AlertDialog.Builder(this).setTitle(row.title).setItems(items,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            row.pinned = !row.pinned;
                            SessionStore.setPinned(ChatActivity.this, row.id, row.pinned);
                            sortDrawer(drawerRows); renderDrawer();
                        } else if (which == 1) {
                            final EditText input = new EditText(ChatActivity.this);
                            input.setText(row.title); input.setSingleLine(true);
                            input.setSelection(input.getText().length());
                            new AlertDialog.Builder(ChatActivity.this)
                                    .setTitle("重命名对话").setView(input)
                                    .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                                        @Override public void onClick(DialogInterface dd, int w) {
                                            String v = input.getText().toString().trim();
                                            if (v.length() == 0) return;
                                            row.title = v; row.generic = false;
                                            SessionStore.saveTitle(ChatActivity.this, row.id, v);
                                            if (row.id.equals(sessionId)) {
                                                title = v; titleView.setText(v);
                                                SessionStore.saveLastSession(ChatActivity.this, row.id, v);
                                            }
                                            renderDrawer();
                                        }
                                    }).setNegativeButton("取消", null).show();
                        } else {
                            SessionStore.setHidden(ChatActivity.this, row.id, true);
                            drawerRows.remove(row); renderDrawer();
                            Toast.makeText(ChatActivity.this,
                                    "已从本机列表移除，网页版仍可查看", Toast.LENGTH_SHORT).show();
                        }
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void sortDrawer(List<DrawerRow> rows) {
        java.util.Collections.sort(rows, new java.util.Comparator<DrawerRow>() {
            @Override public int compare(DrawerRow a, DrawerRow b) {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                return Long.compare(b.updatedAt, a.updatedAt);
            }
        });
    }

    private String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (v != null && v.trim().length() > 0 && !"null".equals(v)) return v.trim();
        }
        return "";
    }

    private long firstTime(JSONObject o, String... keys) {
        for (String k : keys) {
            Object v = o.opt(k);
            if (v instanceof Number) {
                long n = ((Number) v).longValue();
                if (n > 0) return n < 100000000000L ? n * 1000 : n;
            } else if (v instanceof String && ((String) v).length() >= 19) {
                try {
                    return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",
                            java.util.Locale.US).parse(((String) v).substring(0, 19)).getTime();
                } catch (Exception ignored) {}
            }
        }
        return 0;
    }

    private boolean isGenericTitle(String t) {
        if (t == null) return true;
        String v = t.trim();
        return v.length() == 0 || "对话".equals(v) || "任务已完成".equals(v)
                || "任务完成".equals(v) || "已完成".equals(v) || "新对话".equals(v);
    }

    private String cleanText(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.startsWith("upload:") && t.contains("(") && t.endsWith(")")) {
                t = "[附件] " + t.substring(t.indexOf('(') + 1, t.length() - 1);
            }
            t = t.replaceAll("[#>*`_\\[\\]]", "").trim();
            if (t.length() == 0) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
            if (sb.length() > 140) break;
        }
        String v = sb.toString().trim();
        return v.length() > 140 ? v.substring(0, 140) : v;
    }

    private String groupLabel(long at) {
        if (at <= 0) return "更早";
        java.util.Calendar now = java.util.Calendar.getInstance();
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(at);
        if (now.get(java.util.Calendar.YEAR) == c.get(java.util.Calendar.YEAR)
                && now.get(java.util.Calendar.DAY_OF_YEAR) == c.get(java.util.Calendar.DAY_OF_YEAR)) return "今天";
        now.add(java.util.Calendar.DAY_OF_YEAR, -1);
        if (now.get(java.util.Calendar.YEAR) == c.get(java.util.Calendar.YEAR)
                && now.get(java.util.Calendar.DAY_OF_YEAR) == c.get(java.util.Calendar.DAY_OF_YEAR)) return "昨天";
        return "更早";
    }

    private String relativeTime(long at) {
        if (at <= 0) return "";
        long diff = System.currentTimeMillis() - at;
        if (diff < 60000) return "刚刚";
        if (diff < 3600000) return (diff / 60000) + "分钟前";
        String g = groupLabel(at);
        if ("今天".equals(g)) return new java.text.SimpleDateFormat("HH:mm",
                java.util.Locale.CHINA).format(new java.util.Date(at));
        if ("昨天".equals(g)) return "昨天";
        return new java.text.SimpleDateFormat("MM-dd",
                java.util.Locale.CHINA).format(new java.util.Date(at));
    }

    private void switchSession(String id, String newTitle) {
        if (running) {
            Toast.makeText(this, "正在回复中，先停止再切换对话", Toast.LENGTH_SHORT).show();
            return;
        }
        if (id != null && id.equals(sessionId)) return;
        sessionId = id;
        title = newTitle == null || newTitle.length() == 0 ? "对话" : newTitle;
        titleView.setText(title);
        messageList.removeAllViews();
        showSuggestions(null);
        pendingAttachments.clear(); refreshAttachBar();
        lastSeq = 0; currentRunId = ""; liveTurn = null;
        if (id != null && id.length() > 0) {
            SessionStore.saveLastSession(this, id, title);
            historyLoaded = false;
            loadHistory();
        } else {
            historyLoaded = true;
            addSystemNote("有什么可以帮你？在下面输入消息开始对话。");
        }
    }

    private void startNewChat() {
        if (running) {
            Toast.makeText(this, "正在回复中，先停止再开新对话", Toast.LENGTH_SHORT).show();
            return;
        }
        switchSession(null, "新对话");
        input.requestFocus();
    }

    // ---------------- + panel / settings / model / mic ----------------

    private void showPlusPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        final AlertDialog dialog = new AlertDialog.Builder(this).setView(panel).create();
        panel.addView(plusRow(Ui.ICON_ATTACH, "添加文件", new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); pickFile(); }
        }));
        panel.addView(plusRow(Ui.ICON_GLOBE, "浏览器", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                startActivity(WebActivity.intent(ChatActivity.this,
                        "https://www.baidu.com/", "浏览器"));
            }
        }));
        panel.addView(plusRow(Ui.ICON_PROXY, "代理设置  ·  " + ProxyManager.statusText(this),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        dialog.dismiss();
                        startActivity(new Intent(ChatActivity.this, ProxySettingsActivity.class));
                    }
                }));
        panel.addView(plusRow(Ui.ICON_SHOP, "商店", new View.OnClickListener() {
            @Override public void onClick(View v) {
                dialog.dismiss();
                startActivity(WebActivity.intent(ChatActivity.this,
                        AppConfig.storeUrl(), "商店"));
            }
        }));
        panel.addView(plusRow(Ui.ICON_SETTINGS, "设置", new View.OnClickListener() {
            @Override public void onClick(View v) { dialog.dismiss(); showSettingsMenu(); }
        }));
        dialog.show();
    }

    private View plusRow(int icon, String label, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 13), Ui.dp(this, 14), Ui.dp(this, 13));
        Ui.IconView iv = new Ui.IconView(this, icon, ui.fg);
        iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        row.addView(iv);
        TextView t = new TextView(this);
        t.setText(label); t.setTextColor(ui.fg); t.setTextSize(16);
        t.setPadding(Ui.dp(this, 14), 0, 0, 0);
        row.addView(t);
        row.setOnClickListener(click);
        return row;
    }

    private void showSettingsMenu() {
        String[] items = {"账户与订阅", "商店", "打开网页版完整界面", "代理设置", "检查更新", "退出登录"};
        new AlertDialog.Builder(this).setTitle("我的").setItems(items,
                new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            startActivity(WebActivity.intent(ChatActivity.this,
                                    AppConfig.ACCOUNT_URL, "账户与订阅"));
                        } else if (which == 1) {
                            startActivity(WebActivity.intent(ChatActivity.this,
                                    AppConfig.storeUrl(), "商店"));
                        } else if (which == 2) {
                            startActivity(WebActivity.intent(ChatActivity.this,
                                    AppConfig.HOME_URL, "网页版"));
                        } else if (which == 3) {
                            startActivity(new Intent(ChatActivity.this, ProxySettingsActivity.class));
                        } else if (which == 4) {
                            Toast.makeText(ChatActivity.this, "正在检查更新…", Toast.LENGTH_SHORT).show();
                            updateChecker.check(true);
                        } else {
                            confirmLogout();
                        }
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void confirmLogout() {
        new AlertDialog.Builder(this).setTitle("退出登录")
                .setMessage("退出后需要重新输入邮箱和密码登录。代理设置会保留。")
                .setPositiveButton("退出", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    Api.request(ChatActivity.this, "POST",
                                            "/api/app/logout", new JSONObject());
                                } catch (Exception ignored) {}
                                runOnUiThread(new Runnable() {
                                    @Override public void run() {
                                        SessionStore.clear(ChatActivity.this);
                                        Api.resetCsrf();
                                        WebActivity.clearWebCookies();
                                        Intent i = new Intent(ChatActivity.this, LoginActivity.class);
                                        i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP
                                                | Intent.FLAG_ACTIVITY_NEW_TASK);
                                        startActivity(i); finish();
                                    }
                                });
                            }
                        }, "logout").start();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void loadModelStatus() {
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Api.ensureBot(ChatActivity.this);
                    Api.Result r = Api.hosted(ChatActivity.this, "GET",
                            "/agent/hosted/status?bot=" + Api.LOCAL_BOT_ID, null);
                    if (!r.ok() || r.json == null) return;
                    bandView = r.json.optJSONObject("bandView");
                    String eff = bandView == null ? "" : bandView.optString("effectiveDisplay", "");
                    String model = r.json.optString("modelDisplay", "");
                    final String label = eff.length() > 0 && !"null".equals(eff) ? eff
                            : (model.length() > 0 && !"null".equals(model) ? model : "模型");
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (modelButton != null) modelButton.setText(label);
                        }
                    });
                } catch (Exception ignored) {}
            }
        }, "model-status").start();
    }

    private void showBandPicker() {
        if (bandView == null) {
            Toast.makeText(this, "模型档位还没加载出来，请稍后再试", Toast.LENGTH_SHORT).show();
            loadModelStatus();
            return;
        }
        JSONArray bands = bandView.optJSONArray("bands");
        if (bands == null || bands.length() == 0) {
            Toast.makeText(this, "没有可切换的模型档位", Toast.LENGTH_SHORT).show();
            return;
        }
        final List<JSONObject> items = new ArrayList<JSONObject>();
        List<String> labels = new ArrayList<String>();
        String effective = bandView.optString("effectiveBand", "");
        for (int i = 0; i < bands.length(); i++) {
            JSONObject b = bands.optJSONObject(i);
            if (b == null) continue;
            items.add(b);
            String label = b.optString("display", b.optString("band", ""));
            double multiple = b.optDouble("costMultiple", 0);
            if (multiple > 0) label += " · 约 " + multiple + "×";
            if (b.optBoolean("locked", false)) label += "（需升级套餐）";
            if (b.optString("band", "").equals(effective)) label += " · 当前";
            labels.add(label);
        }
        new AlertDialog.Builder(this).setTitle("选择模型档位")
                .setItems(labels.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        JSONObject b = items.get(which);
                        if (b.optBoolean("locked", false)) {
                            Toast.makeText(ChatActivity.this,
                                    "这个档位需要升级套餐，可以在设置 → 账户与订阅里查看",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        final String band = b.optString("band", "");
                        if (band.length() == 0) return;
                        new Thread(new Runnable() {
                            @Override public void run() {
                                try {
                                    JSONObject body = new JSONObject();
                                    body.put("bot", Api.LOCAL_BOT_ID);
                                    body.put("band", band);
                                    Api.Result r = Api.hosted(ChatActivity.this, "POST",
                                            "/agent/hosted/bots/band-pref", body);
                                    if (!r.ok()) throw new Exception(r.message());
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            Toast.makeText(ChatActivity.this,
                                                    "模型档位已切换", Toast.LENGTH_SHORT).show();
                                            loadModelStatus();
                                        }
                                    });
                                } catch (final Exception e) {
                                    runOnUiThread(new Runnable() {
                                        @Override public void run() {
                                            Toast.makeText(ChatActivity.this,
                                                    "切换失败：" + e.getMessage(),
                                                    Toast.LENGTH_LONG).show();
                                        }
                                    });
                                }
                            }
                        }, "band-pref").start();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private void startSpeech() {
        Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        intent.putExtra(RecognizerIntent.EXTRA_PROMPT, "请说话");
        try {
            startActivityForResult(intent, SPEECH_REQUEST);
        } catch (Exception e) {
            Toast.makeText(this, "这台手机没有可用的语音输入服务", Toast.LENGTH_LONG).show();
        }
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(ui.border);
        d.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(this, 1))));
        return d;
    }

    private void scrollToBottom() {
        scroll.post(new Runnable() {
            @Override public void run() { scroll.fullScroll(View.FOCUS_DOWN); }
        });
    }

    private void setStatus(String text) {
        if (text == null || text.length() == 0) {
            statusView.setVisibility(View.GONE);
        } else {
            statusView.setText(text);
            statusView.setVisibility(View.VISIBLE);
        }
    }

    private void setRunningUi(boolean r) {
        running = r;
        topProgress.setVisibility(r ? View.VISIBLE : View.GONE);
        // Swap send arrow for a stop square while a run is live.
        sendButton.removeAllViews();
        sendIcon = new Ui.IconView(this, r ? Ui.ICON_STOP : Ui.ICON_SEND, ui.onAccent);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24));
        iconLp.gravity = Gravity.CENTER;
        sendButton.addView(sendIcon, iconLp);
        if (!r) setStatus("");
    }

    // ---------------- message rendering ----------------

    private final Markdown.LinkHandler linkHandler = new Markdown.LinkHandler() {
        @Override public void onLink(String url) { openLink(url); }
    };

    private void openLink(String url) {
        String lower = url.toLowerCase(java.util.Locale.US);
        if (lower.contains("t.me/")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
                return;
            } catch (Exception ignored) {}
        }
        if (lower.endsWith(".apk") || lower.contains(".apk?")) {
            WebActivity.downloadUrl(this, url);
            return;
        }
        startActivity(WebActivity.intent(this, url, ""));
    }

    private void addSystemNote(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextColor(ui.sub);
        t.setTextSize(14);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(this, 12), Ui.dp(this, 18), Ui.dp(this, 12), Ui.dp(this, 18));
        messageList.addView(t);
    }

    private void addUserMessage(String text) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.END);
        TextView bubble = new TextView(this);
        bubble.setText(displayUserText(text));
        bubble.setTextColor(ui.bubbleFg);
        bubble.setTextSize(16);
        bubble.setPadding(Ui.dp(this, 15), Ui.dp(this, 10), Ui.dp(this, 15), Ui.dp(this, 10));
        bubble.setBackground(ui.corners(ui.bubble, 0, this, 24, 24, 14, 24));
        bubble.setTextIsSelectable(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 48);
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 6);
        bubble.setLayoutParams(lp);
        row.addView(bubble);
        messageList.addView(row);
        scrollToBottom();
    }

    /** Hide raw upload refs; show them as attachment lines. */
    private String displayUserText(String text) {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.startsWith("upload:") && t.contains("(") && t.endsWith(")")) {
                String name = t.substring(t.indexOf('(') + 1, t.length() - 1);
                if (sb.length() > 0) sb.append('\n');
                sb.append("[附件] ").append(name);
            } else {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
        }
        return sb.toString().trim();
    }

    private Turn addAssistantTurn() {
        Turn turn = new Turn();
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        lp.bottomMargin = Ui.dp(this, 6);
        lp.rightMargin = Ui.dp(this, 36);
        container.setLayoutParams(lp);
        container.setPadding(Ui.dp(this, 15), Ui.dp(this, 12), Ui.dp(this, 15), Ui.dp(this, 12));
        container.setBackground(ui.corners(ui.card, 0, this, 24, 24, 24, 14));

        turn.reasoningView = new TextView(this);
        turn.reasoningView.setTextColor(ui.sub);
        turn.reasoningView.setTextSize(13);
        turn.reasoningView.setVisibility(View.GONE);
        turn.reasoningView.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        turn.reasoningView.setBackground(ui.box(ui.chip, 0, 10, this));
        container.addView(turn.reasoningView);

        turn.toolView = new TextView(this);
        turn.toolView.setTextColor(ui.sub);
        turn.toolView.setTextSize(13);
        turn.toolView.setVisibility(View.GONE);
        turn.toolView.setPadding(0, Ui.dp(this, 6), 0, 0);
        container.addView(turn.toolView);

        turn.bodyView = new TextView(this);
        turn.bodyView.setTextColor(ui.fg);
        turn.bodyView.setTextSize(16);
        turn.bodyView.setLineSpacing(0, 1.15f);
        turn.bodyView.setTextIsSelectable(true);
        turn.bodyView.setMovementMethod(LinkMovementMethod.getInstance());
        turn.bodyView.setPadding(0, Ui.dp(this, 4), 0, 0);
        final Turn copyTurn = turn;
        turn.bodyView.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                String body = copyTurn.bodyText();
                if (body.trim().length() == 0) return false;
                android.content.ClipboardManager cm = (android.content.ClipboardManager)
                        getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("Life", body));
                Toast.makeText(ChatActivity.this, "已复制", Toast.LENGTH_SHORT).show();
                return true;
            }
        });
        container.addView(turn.bodyView);

        turn.noticeView = new TextView(this);
        turn.noticeView.setTextColor(ui.danger);
        turn.noticeView.setTextSize(14);
        turn.noticeView.setVisibility(View.GONE);
        turn.noticeView.setPadding(0, Ui.dp(this, 6), 0, 0);
        container.addView(turn.noticeView);

        turn.container = container;
        messageList.addView(container);
        scrollToBottom();
        return turn;
    }

    private void paintTurn(final Turn turn) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String reasoning = turn.reasoning.toString();
                String narration = turn.narrationText();
                String fold = reasoning;
                if (narration.length() > 0) {
                    fold = fold.length() > 0 ? fold + "\n" + narration : narration;
                }
                if (fold.trim().length() > 0) {
                    turn.reasoningView.setVisibility(View.VISIBLE);
                    final String foldText = fold;
                    boolean expanded = Boolean.TRUE.equals(turn.reasoningView.getTag());
                    turn.reasoningView.setText(expanded ? foldText : "思考过程（点开查看）");
                    turn.reasoningView.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            boolean now = !Boolean.TRUE.equals(v.getTag());
                            v.setTag(now);
                            ((TextView) v).setText(now ? foldText : "思考过程（点开查看）");
                        }
                    });
                }
                if (!turn.toolLines.isEmpty()) {
                    turn.toolView.setVisibility(View.VISIBLE);
                    StringBuilder sb = new StringBuilder();
                    for (String l : turn.toolLines) {
                        if (sb.length() > 0) sb.append('\n');
                        sb.append("· ").append(l);
                    }
                    turn.toolView.setText(sb.toString());
                }
                String body = turn.bodyText();
                if (body.length() > 0) {
                    turn.bodyView.setText(Markdown.render(body, ui, linkHandler));
                } else if (!turn.finished && !turn.failed) {
                    turn.bodyView.setText("正在思考…");
                    turn.bodyView.setTextColor(ui.sub);
                }
                if (body.length() > 0) turn.bodyView.setTextColor(ui.fg);
                if (turn.failed) {
                    turn.noticeView.setVisibility(View.VISIBLE);
                    turn.noticeView.setText(turn.failText.length() > 0
                            ? turn.failText : "这次回复失败了，请重试。");
                }
                scrollToBottom();
            }
        });
    }

    private void showSuggestions(final List<String> suggestions) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                suggestBar.removeAllViews();
                if (suggestions == null || suggestions.isEmpty()) {
                    suggestBar.setVisibility(View.GONE);
                    return;
                }
                // Chips in a simple row; each is short (server caps length).
                for (final String s : suggestions) {
                    TextView chip = new TextView(ChatActivity.this);
                    chip.setText(s);
                    chip.setTextColor(ui.fg);
                    chip.setTextSize(14);
                    chip.setSingleLine(true);
                    chip.setPadding(Ui.dp(ChatActivity.this, 12), Ui.dp(ChatActivity.this, 7),
                            Ui.dp(ChatActivity.this, 12), Ui.dp(ChatActivity.this, 7));
                    chip.setBackground(ui.box(ui.card, ui.border, 16, ChatActivity.this));
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.rightMargin = Ui.dp(ChatActivity.this, 8);
                    chip.setLayoutParams(lp);
                    chip.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            input.setText(s);
                            sendMessage();
                        }
                    });
                    suggestBar.addView(chip);
                }
                suggestBar.setVisibility(View.VISIBLE);
            }
        });
    }

    // ---------------- history ----------------

    private void loadHistory() {
        topProgress.setVisibility(View.VISIBLE);
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    Api.Result r = Api.hosted(ChatActivity.this, "GET",
                            "/agent/hosted/sessions/" + Uri.encode(sessionId) + "/state", null);
                    if (r.status == 401) { onAuthLost(); return; }
                    if (!r.ok() || r.json == null) {
                        throw new Api.ApiException(r.status, r.errorCode(), r.message());
                    }
                    JSONObject state = r.json.optJSONObject("state");
                    final JSONArray messages = state == null ? null : state.optJSONArray("messages");
                    JSONObject sess = state == null ? null : state.optJSONObject("session");
                    final String status = sess == null ? "" : sess.optString("status", "");
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            topProgress.setVisibility(View.GONE);
                            historyLoaded = true;
                            renderHistory(messages);
                            // A run may still be live server-side
                            // (sent from web / app was closed): follow
                            // its event stream.
                            if (!"finished".equals(status) && !"idle".equals(status)
                                    && status.length() > 0) {
                                followLiveRun();
                            }
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            topProgress.setVisibility(View.GONE);
                            historyLoaded = true;
                            addSystemNote("历史记录加载失败：" + e.getMessage()
                                    + "\n可以下拉重试，或直接发新消息。");
                            addRetryHistoryButton();
                        }
                    });
                }
            }
        }, "chat-history").start();
    }

    private void addRetryHistoryButton() {
        TextView b = new TextView(this);
        b.setText("重新加载历史");
        b.setTextColor(ui.fg);
        b.setTextSize(15);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(this, 18), Ui.dp(this, 10), Ui.dp(this, 18), Ui.dp(this, 10));
        b.setBackground(ui.box(ui.card, ui.border, 10, this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 8);
        b.setLayoutParams(lp);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                messageList.removeAllViews();
                loadHistory();
            }
        });
        messageList.addView(b);
    }

    private void renderHistory(JSONArray messages) {
        if (messages == null || messages.length() == 0) {
            addSystemNote("这个对话还没有消息。");
            return;
        }
        for (int i = 0; i < messages.length(); i++) {
            JSONObject m = messages.optJSONObject(i);
            if (m == null) continue;
            String role = m.optString("role", "");
            String content = m.optString("content", "");
            if ("user".equals(role)) {
                if (content.trim().length() > 0) addUserMessage(content);
            } else if ("assistant".equals(role)) {
                JSONArray toolCalls = m.optJSONArray("toolCalls");
                boolean narration = toolCalls != null && toolCalls.length() > 0;
                String reasoning = m.optString("reasoningContent", "");
                if (content.trim().length() == 0 && reasoning.trim().length() == 0) continue;
                Turn turn = addAssistantTurn();
                turn.finished = true;
                if (reasoning.length() > 0) turn.reasoning.append(reasoning);
                if (narration) {
                    if (content.length() > 0) {
                        if (turn.reasoning.length() > 0) turn.reasoning.append('\n');
                        turn.reasoning.append(content);
                    }
                } else if (content.length() > 0) {
                    turn.segments.put("hist" + i, new StringBuilder(content));
                }
                paintTurn(turn);
            }
            // system / tool rows are internal; not rendered.
        }
        scrollToBottom();
    }

    // ---------------- attachments ----------------

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        try {
            startActivityForResult(Intent.createChooser(intent, "选择附件"), PICK_FILE_REQUEST);
        } catch (Exception e) {
            Toast.makeText(this, "没有可用的文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (updateChecker != null) updateChecker.onActivityResult(requestCode);
        if (requestCode == SPEECH_REQUEST && resultCode == RESULT_OK && data != null) {
            ArrayList<String> results = data.getStringArrayListExtra(
                    RecognizerIntent.EXTRA_RESULTS);
            if (results != null && !results.isEmpty()) {
                String cur = input.getText().toString();
                input.setText(cur.length() > 0 ? cur + results.get(0) : results.get(0));
                input.setSelection(input.getText().length());
            }
            return;
        }
        if (requestCode != PICK_FILE_REQUEST || resultCode != RESULT_OK
                || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String name = queryFileName(uri);
                    String mime = getContentResolver().getType(uri);
                    InputStream in = getContentResolver().openInputStream(uri);
                    if (in == null) throw new Exception("打不开这个文件");
                    ByteArrayOutputStream bos = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        bos.write(buf, 0, n);
                        if (bos.size() > MAX_ATTACH_BYTES) {
                            in.close();
                            throw new Exception("文件太大（上限 10MB）");
                        }
                    }
                    in.close();
                    final Attachment att = new Attachment();
                    att.name = name;
                    att.mime = mime == null ? "application/octet-stream" : mime;
                    att.bytes = bos.toByteArray();
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            pendingAttachments.add(att);
                            refreshAttachBar();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            Toast.makeText(ChatActivity.this,
                                    "附件添加失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "attach-read").start();
    }

    private String queryFileName(Uri uri) {
        String name = null;
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(uri, null, null, null, null);
            if (cursor != null && cursor.moveToFirst()) {
                int idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) name = cursor.getString(idx);
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) cursor.close();
        }
        if (name == null || name.length() == 0) name = "file";
        return name;
    }

    private void refreshAttachBar() {
        attachBar.removeAllViews();
        if (pendingAttachments.isEmpty()) {
            attachBar.setVisibility(View.GONE);
            return;
        }
        for (int i = 0; i < pendingAttachments.size(); i++) {
            final int idx = i;
            Attachment att = pendingAttachments.get(i);
            TextView chip = new TextView(this);
            chip.setText(att.name + "  ×");
            chip.setTextColor(ui.fg);
            chip.setTextSize(13);
            chip.setSingleLine(true);
            chip.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
            chip.setBackground(ui.box(ui.chip, 0, 14, this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx < pendingAttachments.size()) pendingAttachments.remove(idx);
                    refreshAttachBar();
                }
            });
            attachBar.addView(chip);
        }
        attachBar.setVisibility(View.VISIBLE);
    }

    // ---------------- send / stream ----------------

    private void sendMessage() {
        if (running) return;
        final String text = input.getText().toString().trim();
        if (text.length() == 0 && pendingAttachments.isEmpty()) return;
        input.setText("");
        showSuggestions(null);
        addUserMessage(text.length() > 0 ? text : "[附件]");
        final List<Attachment> atts = new ArrayList<Attachment>(pendingAttachments);
        pendingAttachments.clear();
        refreshAttachBar();
        setRunningUi(true);
        stopRequested = false;
        currentRunId = "";
        liveTurn = addAssistantTurn();
        paintTurn(liveTurn);
        setStatus("正在发送…");

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ensureBotAndSession();
                    String task = text;
                    if (!atts.isEmpty()) {
                        setStatusUi("正在上传附件…");
                        List<String> refs = new ArrayList<String>();
                        for (Attachment att : atts) {
                            Api.Result up = Api.upload(ChatActivity.this,
                                    att.name, att.mime, att.bytes);
                            if (!up.ok() || up.json == null
                                    || up.json.optString("uploadId", "").length() == 0) {
                                throw new Api.ApiException(up.status, up.errorCode(),
                                        "附件上传失败：" + up.message());
                            }
                            refs.add("upload:" + up.json.optString("uploadId")
                                    + " (" + up.json.optString("name", att.name) + ")");
                        }
                        if (task.length() > 0) task = task + "\n\n" + join(refs, "\n");
                        else task = join(refs, "\n")
                                + "\n\nPlease look at the attached files and tell me what you find in them.";
                    }
                    if (sessionId != null && text.length() > 0) {
                        SessionStore.saveTitle(ChatActivity.this, sessionId, text);
                    }
                    JSONObject body = new JSONObject();
                    body.put("task", task);
                    body.put("clientMsgId", "cm" + UUID.randomUUID().toString().replace("-", ""));
                    setStatusUi("正在思考…");
                    Api.Result r = Api.hosted(ChatActivity.this, "POST",
                            "/agent/hosted/sessions/" + Uri.encode(sessionId) + "/runs", body);
                    if (r.status == 401) { onAuthLost(); return; }
                    if (r.status == 404) {
                        // Stale framework session: mint a fresh one, retry once.
                        sessionId = null;
                        ensureBotAndSession();
                        r = Api.hosted(ChatActivity.this, "POST",
                                "/agent/hosted/sessions/" + Uri.encode(sessionId) + "/runs", body);
                    }
                    if (!r.ok()) {
                        throw new Api.ApiException(r.status, r.errorCode(), friendlyRunError(r));
                    }
                    if (r.json != null) currentRunId = r.json.optString("runId", "");
                    streamUntilTerminal(liveTurn);
                } catch (final Exception e) {
                    failTurn(liveTurn, e.getMessage());
                } finally {
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            setRunningUi(false);
                            if (liveTurn != null && !liveTurn.suggestions.isEmpty()) {
                                showSuggestions(liveTurn.suggestions);
                            }
                        }
                    });
                }
            }
        }, "chat-send").start();
    }

    private void followLiveRun() {
        if (running || sessionId == null) return;
        setRunningUi(true);
        stopRequested = false;
        liveTurn = addAssistantTurn();
        paintTurn(liveTurn);
        setStatus("正在接收回复…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    streamUntilTerminal(liveTurn);
                } catch (Exception e) {
                    failTurn(liveTurn, e.getMessage());
                } finally {
                    runOnUiThread(new Runnable() {
                        @Override public void run() { setRunningUi(false); }
                    });
                }
            }
        }, "chat-follow").start();
    }

    private void ensureBotAndSession() throws Exception {
        if (!botEnsured) {
            Api.ensureBot(this);
            botEnsured = true;
        }
        if (sessionId == null || sessionId.length() == 0) {
            JSONObject body = new JSONObject();
            body.put("localBotId", Api.LOCAL_BOT_ID);
            Api.Result r = Api.hosted(this, "POST", "/agent/hosted/sessions", body);
            if (r.status == 401) { onAuthLost(); throw new Exception("登录已过期"); }
            if (!r.ok() || r.json == null
                    || r.json.optString("sessionId", "").length() == 0) {
                throw new Api.ApiException(r.status, r.errorCode(),
                        "新建对话失败：" + r.message());
            }
            sessionId = r.json.optString("sessionId");
            SessionStore.saveLastSession(this, sessionId, title);
        }
    }

    /**
     * Consume the SSE stream; on a dropped connection reconcile via
     * /state and reconnect from the last seq (bounded retries,
     * exponential backoff — same shape as the web client).
     */
    private void streamUntilTerminal(final Turn turn) throws Exception {
        int attempts = 0;
        while (attempts < 8 && !stopRequested) {
            attempts++;
            try {
                lastSeq = Api.streamEvents(this, sessionId, lastSeq, new Api.EventSink() {
                    @Override public boolean onEvent(JSONObject ev) {
                        handleEvent(turn, ev);
                        return !stopRequested;
                    }
                });
            } catch (Api.ApiException e) {
                if (e.status == 401) { onAuthLost(); throw e; }
                if (e.status < 500) throw e;
                // 5xx: transient, fall through to reconcile/reconnect.
            } catch (Exception e) {
                if (stopRequested) return;
                // Transport failure: reconcile/reconnect below.
            }
            if (turn.finished || turn.failed || stopRequested) return;
            if (reconcileFromState(turn)) return;
            Thread.sleep(Math.min(5000, 600L << Math.min(attempts, 3)));
        }
        if (!turn.finished && !turn.failed && !stopRequested) {
            failTurn(turn, "连接中断，这次回复可能还在服务器上进行。重新打开这个对话可以继续查看。");
        }
    }

    /** True when the session is finished/idle server-side. */
    private boolean reconcileFromState(Turn turn) {
        try {
            Api.Result r = Api.hosted(this, "GET",
                    "/agent/hosted/sessions/" + Uri.encode(sessionId) + "/state", null);
            if (!r.ok() || r.json == null) return false;
            JSONObject state = r.json.optJSONObject("state");
            if (state == null) return false;
            JSONObject sess = state.optJSONObject("session");
            String status = sess == null ? "" : sess.optString("status", "");
            String runStatus = sess == null ? "" : sess.optString("runStatus", "");
            if (!"finished".equals(status) && !"idle".equals(status)) return false;
            JSONArray messages = state.optJSONArray("messages");
            String finalText = "";
            if (messages != null) {
                int lastUser = -1;
                for (int i = messages.length() - 1; i >= 0; i--) {
                    JSONObject m = messages.optJSONObject(i);
                    if (m != null && "user".equals(m.optString("role", ""))) { lastUser = i; break; }
                }
                StringBuilder sb = new StringBuilder();
                for (int i = lastUser + 1; i < messages.length(); i++) {
                    JSONObject m = messages.optJSONObject(i);
                    if (m == null || !"assistant".equals(m.optString("role", ""))) continue;
                    JSONArray tc = m.optJSONArray("toolCalls");
                    if (tc != null && tc.length() > 0) continue;
                    sb.append(m.optString("content", ""));
                }
                finalText = sb.toString();
            }
            if (runStatus.length() > 0 && !"completed".equals(runStatus)) {
                failTurn(turn, "这次回复失败了，请重试。");
                return true;
            }
            if (finalText.length() > turn.bodyText().length()) {
                turn.segments.clear();
                turn.narrationIds.clear();
                turn.segments.put("final", new StringBuilder(finalText));
            }
            turn.finished = true;
            paintTurn(turn);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void handleEvent(Turn turn, JSONObject ev) {
        String type = ev.optString("type", "");
        if ("TEXT_MESSAGE_CONTENT".equals(type)) {
            String id = ev.optString("messageId", "");
            StringBuilder seg = turn.segments.get(id);
            if (seg == null) {
                seg = new StringBuilder();
                turn.segments.put(id, seg);
            }
            seg.append(ev.optString("delta", ""));
            turn.lastSegmentId = id;
            paintTurn(turn);
        } else if ("REASONING_MESSAGE_CONTENT".equals(type)) {
            turn.reasoning.append(ev.optString("delta", ""));
            paintTurn(turn);
        } else if ("TOOL_CALL_START".equals(type)) {
            if (turn.lastSegmentId != null) turn.narrationIds.add(turn.lastSegmentId);
            String label = ev.optString("label", "");
            if (label.length() == 0) label = ev.optString("toolCallName", "工具");
            turn.toolLines.add(label);
            setStatusUi("正在执行：" + label);
            paintTurn(turn);
        } else if ("TOOL_CALL_RESULT".equals(type)) {
            String summary = ev.optString("summary", "");
            if (summary.length() > 0 && !turn.toolLines.isEmpty()) {
                int last = turn.toolLines.size() - 1;
                turn.toolLines.set(last, turn.toolLines.get(last) + " — " + summary);
            }
            setStatusUi("正在思考…");
            paintTurn(turn);
        } else if ("INTERRUPT_OPENED".equals(type)) {
            // Approval / choice cards are not native yet: the run is
            // parked on the user. Point at the web UI (escape hatch)
            // instead of pretending; the stream stays open and
            // continues once decided there.
            runOnUiThread(new Runnable() {
                @Override public void run() {
                    setStatus("需要你确认一项操作，原生界面还不支持审批卡片。");
                    new AlertDialog.Builder(ChatActivity.this)
                            .setTitle("需要确认")
                            .setMessage("助手正在等你确认一项操作。原生界面暂时还不能处理审批卡片，请在网页版里确认，确认后这里会继续。")
                            .setPositiveButton("打开网页版确认", new DialogInterface.OnClickListener() {
                                @Override public void onClick(DialogInterface d, int w) {
                                    startActivity(WebActivity.intent(ChatActivity.this,
                                            AppConfig.HOME_URL, "网页版"));
                                }
                            })
                            .setNegativeButton("先等等", null)
                            .show();
                }
            });
        } else if ("INTERRUPT_RESOLVED".equals(type)) {
            setStatusUi("正在思考…");
        } else if ("RUN_FINISHED".equals(type)) {
            turn.finished = true;
            JSONArray sug = ev.optJSONArray("suggestions");
            if (sug != null) {
                for (int i = 0; i < sug.length() && i < 3; i++) {
                    String s = sug.optString(i, "").trim();
                    if (s.length() > 0) turn.suggestions.add(s);
                }
            }
            paintTurn(turn);
        } else if ("RUN_ERROR".equals(type)) {
            failTurn(turn, failClassText(ev.optString("failClass", "")));
        }
        // CUSTOM / ACTIVITY_* (browser cards, notices) are not
        // rendered natively yet; the final text still arrives.
    }

    private String failClassText(String failClass) {
        if ("locked".equals(failClass)) return "当前套餐不能用这个模型档位，可以在对话列表上方切换档位，或升级套餐。";
        if ("quota".equals(failClass) || "rate".equals(failClass)) return "额度或次数已用完，请稍后再试。";
        if ("auth".equals(failClass)) return "服务凭据有问题，请稍后再试。";
        if ("timeout".equals(failClass)) return "这次回复超时了，请重试。";
        if ("network".equals(failClass)) return "网络连接中断，请重试。";
        return "这次回复失败了，请重试。";
    }

    private String friendlyRunError(Api.Result r) {
        String code = r.errorCode();
        if ("hosted_busy".equals(code)) return "助手正忙，请稍后再发。";
        if ("hosted_daily_limit".equals(code)) return "今天的对话次数已用完。";
        if ("model_locked".equals(code)) return "当前套餐不能用这个模型档位。";
        if ("login_required".equals(code)) return "登录已过期，请重新登录。";
        String m = r.message();
        return m.length() > 0 ? m : "发送失败（" + r.status + "）";
    }

    private void failTurn(Turn turn, String message) {
        if (turn == null) return;
        turn.failed = true;
        turn.failText = message == null || message.length() == 0
                ? "这次回复失败了，请重试。" : message;
        paintTurn(turn);
    }

    private void stopRun() {
        stopRequested = true;
        setStatus("正在停止…");
        final String runId = currentRunId;
        final String sid = sessionId;
        new Thread(new Runnable() {
            @Override public void run() {
                if (runId != null && runId.length() > 0 && sid != null) {
                    try {
                        Api.hosted(ChatActivity.this, "POST",
                                "/agent/hosted/sessions/" + Uri.encode(sid)
                                        + "/runs/" + Uri.encode(runId) + "/cancel",
                                new JSONObject());
                    } catch (Exception ignored) {}
                }
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        if (liveTurn != null && !liveTurn.finished) {
                            liveTurn.finished = true;
                            if (liveTurn.bodyText().length() == 0) {
                                liveTurn.segments.put("stopped",
                                        new StringBuilder("已停止。"));
                            }
                            paintTurn(liveTurn);
                        }
                        setRunningUi(false);
                    }
                });
            }
        }, "chat-stop").start();
    }

    private void setStatusUi(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() { setStatus(text); }
        });
    }

    private void onAuthLost() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                Toast.makeText(ChatActivity.this, "登录已过期，请重新登录",
                        Toast.LENGTH_LONG).show();
                SessionStore.clear(ChatActivity.this);
                Api.resetCsrf();
                Intent i = new Intent(ChatActivity.this, LoginActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                finish();
            }
        });
    }

    private static String join(List<String> parts, String sep) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (sb.length() > 0) sb.append(sep);
            sb.append(p);
        }
        return sb.toString();
    }
}
