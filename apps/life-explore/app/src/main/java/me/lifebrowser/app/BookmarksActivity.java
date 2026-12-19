package me.lifebrowser.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;

/**
 * 常驻书签页 (2.0.1): dedicated bookmarks page, one tap from the
 * start page and from the menu in both engines. Tap opens (result
 * returned to the calling engine activity), long-press offers
 * pin-to-top / edit / delete / copy link. Export/import via the
 * system file picker (Netscape HTML, Chrome/Firefox compatible;
 * import also accepts our JSON).
 */
public class BookmarksActivity extends Activity {

    public static final String EXTRA_OPEN_URL = "open_url";
    public static final String EXTRA_FROM_ENGINE = "from_engine";
    public static final String EXTRA_FORCE_IN_APP = "force_in_app";
    private static final int REQ_EXPORT = 3101;
    private static final int REQ_IMPORT = 3102;

    private SharedPreferences prefs;
    private boolean dark;
    private LinearLayout listRoot;
    private TextView countView;
    private final Handler main = new Handler(Looper.getMainLooper());

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }
    private int bg() { return dark ? 0xFF101216 : 0xFFF7F8FA; }
    private int surface() { return dark ? 0xFF1B1E25 : 0xFFFFFFFF; }
    private int fg() { return dark ? 0xFFF2F4F7 : 0xFF171A21; }
    private int sub() { return dark ? 0xFF9AA3B2 : 0xFF68707D; }
    private int pill() { return dark ? 0xFF22262F : 0xFFEEF1F5; }

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("life_browser", MODE_PRIVATE);
        dark = effectiveDark();
        getWindow().setStatusBarColor(bg());
        getWindow().setNavigationBarColor(bg());

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg());

        // Top bar: back | 书签 (count) | 导出 | 导入
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(6), 0, dp(10), 0);
        ImageButton back = new ImageButton(this);
        back.setImageResource(R.drawable.ic_forward);
        back.setRotation(180);
        back.setContentDescription("返回");
        back.setBackgroundColor(0x00000000);
        back.setColorFilter(fg());
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        bar.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        ImageView star = new ImageView(this);
        star.setImageResource(R.drawable.ic_star);
        star.setColorFilter(fg());
        bar.addView(star, new LinearLayout.LayoutParams(dp(22), dp(22)));
        countView = new TextView(this);
        countView.setTextSize(20);
        countView.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        countView.setTextColor(fg());
        countView.setPadding(dp(8), 0, 0, 0);
        bar.addView(countView, new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        bar.addView(barBtn("导出", new View.OnClickListener() {
            @Override public void onClick(View v) { exportBookmarks(); }
        }));
        bar.addView(barBtn("导入", new View.OnClickListener() {
            @Override public void onClick(View v) { importBookmarks(); }
        }));
        root.addView(bar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)));

        TextView note = new TextView(this);
        note.setText("书签保存在本机，重启、更新、切换内核都不会丢。点一下在内置浏览器打开（设置里可改外部），长按可置顶 / 编辑 / 删除 / 用外部浏览器打开。");
        note.setTextSize(12);
        note.setTextColor(sub());
        note.setPadding(dp(20), 0, dp(20), dp(10));
        root.addView(note);

        ScrollView scroll = new ScrollView(this);
        listRoot = new LinearLayout(this);
        listRoot.setOrientation(LinearLayout.VERTICAL);
        listRoot.setPadding(dp(8), 0, dp(8), dp(24));
        scroll.addView(listRoot);
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(root);
        refresh();
    }

    private TextView barBtn(String text, View.OnClickListener l) {
        TextView b = new TextView(this);
        b.setText(text);
        b.setTextSize(14);
        b.setTextColor(fg());
        b.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(pill());
        g.setCornerRadius(dp(16));
        b.setBackground(g);
        b.setPadding(dp(14), dp(7), dp(14), dp(7));
        b.setMinWidth(dp(48));
        b.setMinHeight(dp(48));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        return b;
    }

    private boolean effectiveDark() {
        boolean systemDark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        String pref = prefs.getString("dark_mode_pref", "system");
        if ("on".equals(pref)) return true;
        if ("off".equals(pref)) return false;
        return systemDark;
    }

    private void refresh() {
        final List<String[]> list = BookmarkStore.load(this);
        countView.setText("书签（" + list.size() + "）");
        listRoot.removeAllViews();
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有书签。\n打开一个网页，点菜单「添加当前页为书签」或地址栏的星标，就会常驻在这里。");
            empty.setTextSize(15);
            empty.setTextColor(sub());
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(24), dp(48), dp(24), 0);
            listRoot.addView(empty);
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            final int idx = i;
            final String[] e = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            row.setMinimumHeight(dp(48));
            GradientDrawable rowBg = new GradientDrawable();
            rowBg.setColor(surface()); rowBg.setCornerRadius(dp(18));
            row.setBackground(rowBg); row.setElevation(dp(1));
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowLp.setMargins(dp(6), dp(4), dp(6), dp(4)); row.setLayoutParams(rowLp);

            final ImageView icon = new ImageView(this);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(pill());
            icon.setBackground(circle);
            icon.setPadding(dp(9), dp(9), dp(9), dp(9));
            icon.setImageResource(R.drawable.ic_globe);
            icon.setColorFilter(sub());
            row.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
            loadFavicon(icon, e[2]);

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(dp(14), 0, 0, 0);
            TextView title = new TextView(this);
            title.setText(("1".equals(e[3]) ? "置顶 · " : "") + e[1]);
            title.setTextSize(15);
            title.setTextColor(fg());
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            TextView url = new TextView(this);
            url.setText(e[2] + ("默认收藏夹".equals(e[0]) ? "" : "  ·  " + e[0]));
            url.setTextSize(12);
            url.setTextColor(sub());
            url.setSingleLine(true);
            url.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(url);
            row.addView(texts, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.WRAP_CONTENT, 1));

            if ("1".equals(e[3])) {
                ImageView pin = new ImageView(this);
                pin.setImageResource(R.drawable.ic_star);
                pin.setColorFilter(dark ? 0xFFF2F4F7 : 0xFF171A21);
                row.addView(pin, new LinearLayout.LayoutParams(dp(18), dp(18)));
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { openBookmark(e[2], false); }
            });
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override public boolean onLongClick(View v) {
                    showActions(idx);
                    return true;
                }
            });
            listRoot.addView(row);
        }
    }

    /**
     * 2.0.2: bookmark tap follows the same link policy (built-in
     * first; t.me Telegram; .apk download prompt; payment/OAuth
     * prompt; settings external). forceInApp = explicit long-press
     * 在内置浏览器打开, which always wins.
     */
    private void openBookmark(final String url, boolean forceInApp) {
        if (!forceInApp) {
            if (LinkRouter.isApk(url)) {
                new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                        .setTitle("下载安装包？")
                        .setMessage("这个书签是 Android 安装包（.apk），将用系统下载保存到 Download 文件夹：\n" + url)
                        .setPositiveButton("开始下载", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                try {
                                    android.app.DownloadManager.Request req =
                                            new android.app.DownloadManager.Request(
                                                    Uri.parse(url));
                                    String name = Uri.parse(url).getLastPathSegment();
                                    if (name == null || name.length() == 0) name = "download.apk";
                                    req.setDestinationInExternalPublicDir(
                                            android.os.Environment.DIRECTORY_DOWNLOADS, name);
                                    req.setNotificationVisibility(android.app.DownloadManager
                                            .Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                                    ((android.app.DownloadManager) getSystemService(
                                            Context.DOWNLOAD_SERVICE)).enqueue(req);
                                    Toast.makeText(BookmarksActivity.this,
                                            "开始下载：" + name, Toast.LENGTH_SHORT).show();
                                } catch (Exception ex) {
                                    Toast.makeText(BookmarksActivity.this,
                                            "下载失败", Toast.LENGTH_SHORT).show();
                                }
                            }
                        })
                        .setNeutralButton("在内置浏览器打开", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                openBookmark(url, true);
                            }
                        })
                        .setNegativeButton("取消", null).show();
                return;
            }
            if (LinkRouter.isTelegramLink(url)
                    && LinkRouter.openInTelegram(this, url)) return;
            if (LinkRouter.isPaymentOrOauth(url)) {
                LinkRouter.promptPaymentOrOauth(this, url, new Runnable() {
                    @Override public void run() { openBookmark(url, true); }
                });
                return;
            }
            if (LinkRouter.externalByDefault(this)) {
                LinkRouter.openExternalBrowser(this, url);
                return;
            }
        }
        if (getIntent().getBooleanExtra(EXTRA_FROM_ENGINE, false)) {
            Intent r = new Intent();
            r.putExtra(EXTRA_OPEN_URL, url);
            r.putExtra(EXTRA_FORCE_IN_APP, forceInApp);
            setResult(RESULT_OK, r);
            finish();
        } else {
            // Opened from Settings (no engine waiting for a result):
            // hand the URL to the browser activity directly.
            Intent i = new Intent(this, MainActivity.class);
            i.setAction(Intent.ACTION_VIEW);
            i.setData(Uri.parse(url));
            startActivity(i);
            finish();
        }
    }

    private void showActions(final int idx) {
        final List<String[]> list = BookmarkStore.load(this);
        if (idx < 0 || idx >= list.size()) return;
        final String[] e = list.get(idx);
        final boolean pinned = "1".equals(e[3]);
        final java.util.List<String> actionList = new java.util.ArrayList<String>();
        actionList.add("在内置浏览器打开");
        actionList.add("用外部浏览器打开");
        if (LinkRouter.isOwnSite(e[2])) actionList.add("用 " + AppConfig.COMPANION_NAME + " 打开");
        if (LinkRouter.isTelegramLink(e[2])
                && LinkRouter.telegramPackage(this) != null)
            actionList.add("用 Telegram 打开");
        actionList.add(pinned ? "取消置顶" : "置顶到最前");
        actionList.add("编辑");
        actionList.add("复制链接");
        actionList.add("删除书签");
        String[] actions = actionList.toArray(new String[0]);
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle(e[1])
                .setItems(actions, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        List<String[]> cur = BookmarkStore.load(BookmarksActivity.this);
                        if (idx >= cur.size()) return;
                        String act = actionList.get(which);
                        if (act.equals("在内置浏览器打开")) {
                            openBookmark(e[2], true);
                        } else if (act.equals("用外部浏览器打开")) {
                            LinkRouter.openExternalBrowser(
                                    BookmarksActivity.this, e[2]);
                        } else if (act.equals("用 " + AppConfig.COMPANION_NAME + " 打开")) {
                            LinkRouter.openInCompanion(BookmarksActivity.this, e[2]);
                        } else if (act.equals("用 Telegram 打开")) {
                            LinkRouter.openInTelegram(BookmarksActivity.this, e[2]);
                        } else if (act.contains("置顶")) {
                            cur.get(idx)[3] = pinned ? "0" : "1";
                            BookmarkStore.save(BookmarksActivity.this, cur);
                            Toast.makeText(BookmarksActivity.this,
                                    pinned ? "已取消置顶" : "已置顶", Toast.LENGTH_SHORT).show();
                            refresh();
                        } else if (act.equals("编辑")) {
                            editBookmark(idx);
                        } else if (act.equals("复制链接")) {
                            ClipboardManager cm = (ClipboardManager)
                                    getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("url", e[2]));
                            Toast.makeText(BookmarksActivity.this, "链接已复制",
                                    Toast.LENGTH_SHORT).show();
                        } else if (which == 3) {
                            cur.remove(idx);
                            BookmarkStore.save(BookmarksActivity.this, cur);
                            Toast.makeText(BookmarksActivity.this, "书签已删除",
                                    Toast.LENGTH_SHORT).show();
                            refresh();
                        }
                    }
                })
                .show();
    }

    private void editBookmark(final int idx) {
        final List<String[]> list = BookmarkStore.load(this);
        if (idx < 0 || idx >= list.size()) return;
        final String[] e = list.get(idx);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(20), dp(8), dp(20), 0);
        final EditText etTitle = field("标题", e[1]);
        final EditText etUrl = field("网址", e[2]);
        final EditText etFolder = field("文件夹（留空 = 默认收藏夹）",
                "默认收藏夹".equals(e[0]) ? "" : e[0]);
        layout.addView(etTitle);
        layout.addView(etUrl);
        layout.addView(etFolder);
        new AlertDialog.Builder(this, SiteTheme.dialogTheme(this))
                .setTitle("编辑书签")
                .setView(layout)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String url = etUrl.getText().toString().trim();
                        if (!url.startsWith("http://") && !url.startsWith("https://")) {
                            Toast.makeText(BookmarksActivity.this,
                                    "网址要以 http:// 或 https:// 开头",
                                    Toast.LENGTH_LONG).show();
                            return;
                        }
                        List<String[]> cur = BookmarkStore.load(BookmarksActivity.this);
                        if (idx >= cur.size()) return;
                        String folder = etFolder.getText().toString().trim();
                        cur.set(idx, new String[]{
                                folder.length() == 0 ? "默认收藏夹" : folder,
                                etTitle.getText().toString().trim().length() == 0
                                        ? url : etTitle.getText().toString().trim(),
                                url, e[3]});
                        BookmarkStore.save(BookmarksActivity.this, cur);
                        Toast.makeText(BookmarksActivity.this, "书签已保存",
                                Toast.LENGTH_SHORT).show();
                        refresh();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private EditText field(String hint, String value) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setText(value);
        et.setTextColor(fg());
        et.setHintTextColor(sub());
        et.setSingleLine(true);
        return et;
    }

    private void exportBookmarks() {
        if (BookmarkStore.load(this).isEmpty()) {
            Toast.makeText(this, "还没有书签可导出", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/html");
        i.putExtra(Intent.EXTRA_TITLE, "lifer-bookmarks.html");
        try { startActivityForResult(i, REQ_EXPORT); }
        catch (Exception e) {
            Toast.makeText(this, "没有可以保存文件的应用", Toast.LENGTH_LONG).show();
        }
    }

    private void importBookmarks() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try { startActivityForResult(i, REQ_IMPORT); }
        catch (Exception e) {
            Toast.makeText(this, "没有可以选择文件的应用", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            try {
                OutputStream out = getContentResolver().openOutputStream(uri);
                out.write(BookmarkStore.exportHtml(this).getBytes("UTF-8"));
                out.close();
                Toast.makeText(this, "书签已导出（HTML，可导入 Chrome / 火狐）",
                        Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "导出失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        } else if (requestCode == REQ_IMPORT) {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(in, "UTF-8"));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = r.readLine()) != null) {
                    sb.append(line).append("\n");
                    if (sb.length() > 5 * 1024 * 1024) break;
                }
                r.close();
                int added = BookmarkStore.importText(this, sb.toString());
                if (added < 0) {
                    Toast.makeText(this, "这个文件里没找到书签（支持 HTML / JSON）",
                            Toast.LENGTH_LONG).show();
                } else {
                    Toast.makeText(this, "导入完成，新增 " + added + " 个书签",
                            Toast.LENGTH_LONG).show();
                    refresh();
                }
            } catch (Exception e) {
                Toast.makeText(this, "导入失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private void loadFavicon(final ImageView icon, String url) {
        final String host = StartPage.hostKey(url);
        if (host == null || !host.contains(".")) return;
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection)
                            new URL("https://" + host + "/favicon.ico").openConnection();
                    c.setConnectTimeout(4000);
                    c.setReadTimeout(4000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0");
                    InputStream in = c.getInputStream();
                    final Bitmap bmp = BitmapFactory.decodeStream(in);
                    in.close();
                    if (bmp != null) main.post(new Runnable() {
                        @Override public void run() {
                            icon.setColorFilter(null);
                            icon.setImageBitmap(bmp);
                        }
                    });
                } catch (Exception ignored) { }
            }
        }).start();
    }
}
