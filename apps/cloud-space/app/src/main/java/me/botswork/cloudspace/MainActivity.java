package me.botswork.cloudspace;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.admin.DevicePolicyManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherActivityInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.os.StatFs;
import android.os.UserHandle;
import android.os.UserManager;
import android.provider.MediaStore;
import android.provider.Settings;
import android.content.ContentValues;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final int REQ_PICK_APK = 41;
    private static final int REQ_PROVISION = 42;

    private boolean dark;
    private int bg, card, line, text, sub, accent;
    private LinearLayout root;
    private String pendingExpectedPkg;
    private String pendingLabel;

    private static class GmsItem {
        final String name, pkg, version, link;
        GmsItem(String n, String p, String v, String l) { name = n; pkg = p; version = v; link = l; }
    }

    private static final GmsItem[] GMS = {
        new GmsItem("1. Google 账户管理器", "com.google.android.gsf.login", "7.1.2",
            "https://www.apkmirror.com/apk/google-inc/google-account-manager/google-account-manager-/"),
        new GmsItem("2. Google 服务框架", "com.google.android.gsf", "13",
            "https://www.apkmirror.com/apk/google-inc/google-services-framework/google-services-framework-13-release/google-services-framework-13-16-android-apk-download/"),
        new GmsItem("3. Google Play 服务", "com.google.android.gms", "26.46.65（选 190400 APK，不要 BUNDLE）",
            "https://www.apkmirror.com/apk/google-inc/google-play-services/google-play-services-26-46-65-release/"),
        new GmsItem("4. Google Play 商店", "com.android.vending", "54.8.12-29",
            "https://www.apkmirror.com/apk/google-inc/google-play-store/google-play-store-54-8-12-release/google-play-store-54-8-12-29-0-pr-1034673166-2-android-apk-download/"),
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = night == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xFF0E0E0E : 0xFFF3F3F3;
        card = dark ? 0xFF1B1B1B : 0xFFFFFFFF;
        line = dark ? 0xFF2A2A2A : 0xFFE2E2E2;
        text = dark ? 0xFFF2F2F2 : 0xFF161616;
        sub = dark ? 0xFF9A9A9A : 0xFF6B6B6B;
        accent = 0xFF1B6AC9;
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        buildUi();
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    private GradientDrawable rounded(int fill, int stroke, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    private LinearLayout cardBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(card, line, 20));
        box.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(14));
        box.setLayoutParams(lp);
        return box;
    }

    private Button btn(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTextColor(primary ? Color.WHITE : text);
        b.setBackground(rounded(primary ? accent : (dark ? 0xFF262626 : 0xFFECECEC), 0, 14));
        b.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(8), 0, 0);
        b.setLayoutParams(lp);
        return b;
    }

    private boolean isManaged() {
        UserManager um = (UserManager) getSystemService(USER_SERVICE);
        return um != null && um.isManagedProfile();
    }

    private UserHandle managedProfile() {
        LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
        if (la == null) return null;
        for (UserHandle h : la.getProfiles()) {
            if (!h.equals(Process.myUserHandle())) return h;
        }
        return null;
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(32));
        scroll.addView(root);

        root.addView(tv("云空间", 30, text, true));
        TextView subtitle = tv("独立系统空间，应用和数据与主空间分开", 14, sub, false);
        subtitle.setPadding(0, dp(4), 0, dp(20));
        root.addView(subtitle);

        // Status card
        LinearLayout status = cardBox();
        boolean managed = isManaged();
        UserHandle profile = managedProfile();
        status.addView(tv(managed ? "当前在云空间里" : "当前在主空间", 18, text, true));
        String state;
        if (managed) state = "这里安装的应用、账号和数据都只属于云空间，不影响主空间。GMS 四件套也装在这里。";
        else if (profile != null) state = "云空间已创建。点下面进入云空间，在里面装应用和 GMS 四件套。";
        else state = "还没创建云空间。创建后手机会多一个带公文包标记的独立空间，有自己的应用、账号和存储。";
        TextView st = tv(state, 14, sub, false);
        st.setPadding(0, dp(6), 0, 0);
        status.addView(st);
        try {
            StatFs fs = new StatFs(getFilesDir().getAbsolutePath());
            long freeGb = fs.getAvailableBytes() / (1024L * 1024L * 1024L);
            TextView storage = tv("可用存储约 " + freeGb + " GB", 13, sub, false);
            storage.setPadding(0, dp(8), 0, 0);
            status.addView(storage);
        } catch (Exception ignored) {}

        if (!managed && profile == null) {
            Button create = btn("创建云空间", true);
            create.setOnClickListener(v -> createSpace());
            status.addView(create);
            TextView note = tv("创建过程由安卓系统完成，可能需要设置空间密码。云空间可以随时在系统设置里删除，主空间不受影响。", 13, sub, false);
            note.setPadding(0, dp(10), 0, 0);
            status.addView(note);
        }
        if (!managed && profile != null) {
            Button enter = btn("进入云空间", true);
            enter.setOnClickListener(v -> launchInProfile(getPackageName(), profile));
            status.addView(enter);
        }
        root.addView(status);

        // GMS card
        LinearLayout gms = cardBox();
        gms.addView(tv("GMS 谷歌服务", 18, text, true));
        TextView gmsNote = tv(managed
            ? "主空间已经装好的四件套不用重新下载，点一键导入直接装进云空间，按 1 到 4 顺序。主空间没装的，再用下载链接下载后导入文件。谷歌登录在非自由网络下可能打不开，需要先开全局代理。"
            : "GMS 要装进云空间里面。主空间已经装好的不用重新下载：点一键导入会进入云空间，在里面再点一次一键导入，系统直接把主空间的四件套装进空间。",
            14, sub, false);
        gmsNote.setPadding(0, dp(6), 0, dp(6));
        gms.addView(gmsNote);
        Button oneClick = btn("一键导入四件套到云空间", true);
        oneClick.setOnClickListener(v -> oneClickGms());
        gms.addView(oneClick);
        for (GmsItem item : GMS) gms.addView(gmsRow(item));
        Button play = btn("打开 Play 商店", false);
        play.setOnClickListener(v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.android.vending");
            if (i == null) toast("当前空间还没有 Play 商店，先完成四件套导入");
            else startActivity(i);
        });
        gms.addView(play);
        root.addView(gms);

        // Apps card
        LinearLayout apps = cardBox();
        apps.addView(tv(managed ? "云空间里的应用" : "应用", 18, text, true));
        TextView appsNote = tv(managed
            ? "点应用打开，长按卸载。从文件导入的 APK 会装进云空间。"
            : "主空间应用列表。想把应用装进云空间，先进入云空间再导入。",
            14, sub, false);
        appsNote.setPadding(0, dp(6), 0, dp(6));
        apps.addView(appsNote);
        Button importBtn = btn("从文件导入 APK 到当前空间", true);
        importBtn.setOnClickListener(v -> pickApk(null, null));
        apps.addView(importBtn);
        List<LauncherActivityInfo> list = launcherApps(Process.myUserHandle());
        if (list.isEmpty()) {
            TextView empty = tv("还没有可打开的应用", 14, sub, false);
            empty.setPadding(0, dp(12), 0, 0);
            apps.addView(empty);
        }
        for (LauncherActivityInfo info : list) apps.addView(appRow(info));
        root.addView(apps);

        // Import already-installed apps
        LinearLayout impCard = cardBox();
        impCard.addView(tv(managed ? "从主空间导入已装应用" : "把已装应用导入云空间", 18, text, true));
        TextView impNote = tv(managed
            ? "主空间已经装好的应用不用重新下载，点一下直接装进云空间，包括系统里已停用的谷歌组件。"
            : "点应用会把它的安装包提取到下载文件夹的 CloudSpace 文件夹，再进入云空间用选文件导入。GMS 四件套用上面的一键导入更快。",
            14, sub, false);
        impNote.setPadding(0, dp(6), 0, dp(6));
        impCard.addView(impNote);
        List<LauncherActivityInfo> srcApps;
        if (managed) {
            UserHandle parent = parentProfile();
            srcApps = parent == null ? new ArrayList<>() : launcherApps(parent);
            if (srcApps.isEmpty()) {
                TextView e = tv("读不到主空间应用列表，可以用上面的 GMS 一键导入，或选文件导入。", 14, sub, false);
                e.setPadding(0, dp(8), 0, 0);
                impCard.addView(e);
            }
        } else {
            srcApps = list;
        }
        for (LauncherActivityInfo info : srcApps) impCard.addView(importRow(info));
        root.addView(impCard);

        // Link behaviour settings
        LinearLayout settings = cardBox();
        settings.addView(tv("设置", 18, text, true));
        TextView linkLabel = tv("打开链接", 15, text, false);
        linkLabel.setPadding(0, dp(10), 0, 0);
        settings.addView(linkLabel);
        TextView linkNote = tv("下载链接等网页默认先用内置浏览器打开，不跳出云空间。外部浏览器是可选项，在内置浏览器右上角更多里也能随时切换。", 13, sub, false);
        linkNote.setPadding(0, dp(4), 0, 0);
        settings.addView(linkNote);
        LinearLayout linkBtns = new LinearLayout(this);
        linkBtns.setOrientation(LinearLayout.HORIZONTAL);
        boolean external = linkExternal();
        Button internalBtn = smallBtn(external ? "内置浏览器（默认）" : "内置浏览器（默认，已选）");
        internalBtn.setOnClickListener(v -> { setLinkExternal(false); buildUi(); });
        Button externalBtn = smallBtn(external ? "外部浏览器（已选）" : "外部浏览器");
        externalBtn.setOnClickListener(v -> { setLinkExternal(true); buildUi(); });
        linkBtns.addView(internalBtn);
        linkBtns.addView(externalBtn);
        settings.addView(linkBtns);
        root.addView(settings);

        TextView foot = tv("云空间用安卓系统的工作资料做隔离，不是模拟器。个别应用会检测空间环境拒绝运行，银行和支付类应用尤其常见。", 13, sub, false);
        foot.setPadding(dp(4), dp(2), dp(4), 0);
        root.addView(foot);

        setContentView(scroll);
    }

    private View gmsRow(GmsItem item) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        PackageInfo pi = null;
        boolean enabled = false;
        try {
            pi = getPackageManager().getPackageInfo(item.pkg, 0);
            ApplicationInfo ai = getPackageManager().getApplicationInfo(item.pkg, 0);
            enabled = ai.enabled;
        } catch (Exception ignored) {}
        String state = pi == null ? "未安装" : ("已安装 " + pi.versionName + (enabled ? "" : "（已停用）"));
        row.addView(tv(item.name + "  ·  " + state, 15, text, true));
        TextView ver = tv("建议版本 " + item.version + "\n包名 " + item.pkg, 13, sub, false);
        ver.setPadding(0, dp(3), 0, 0);
        row.addView(ver);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button download = smallBtn("下载链接");
        download.setOnClickListener(v -> openUrl(item.link));
        Button copy = smallBtn("复制链接");
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("link", item.link));
            toast("链接已复制");
        });
        Button direct = smallBtn("直接导入");
        direct.setOnClickListener(v -> directImport(item.pkg, item.name));
        buttons.addView(direct);
        Button imp = smallBtn("选文件导入");
        imp.setOnClickListener(v -> {
            if (!isManaged()) {
                new AlertDialog.Builder(this)
                    .setTitle("先进入云空间")
                    .setMessage("GMS 四件套要装进云空间。继续导入会装到主空间，可能和主空间已有的谷歌组件冲突。")
                    .setPositiveButton("仍在主空间导入", (d, w) -> pickApk(item.pkg, item.name))
                    .setNegativeButton("取消", null)
                    .show();
            } else pickApk(item.pkg, item.name);
        });
        buttons.addView(download);
        buttons.addView(copy);
        buttons.addView(imp);
        row.addView(buttons);
        View divider = new View(this);
        divider.setBackgroundColor(line);
        divider.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(1)));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(row);
        wrap.addView(divider);
        return wrap;
    }

    private Button smallBtn(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(13);
        b.setAllCaps(false);
        b.setTextColor(text);
        b.setBackground(rounded(dark ? 0xFF262626 : 0xFFECECEC, 0, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.setMargins(dp(3), dp(8), dp(3), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private List<LauncherActivityInfo> launcherApps(UserHandle user) {
        List<LauncherActivityInfo> out = new ArrayList<>();
        try {
            LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
            if (la != null) out.addAll(la.getActivityList(null, user));
        } catch (Exception ignored) {}
        Collections.sort(out, new Comparator<LauncherActivityInfo>() {
            @Override public int compare(LauncherActivityInfo a, LauncherActivityInfo b) {
                return String.valueOf(a.getLabel()).compareToIgnoreCase(String.valueOf(b.getLabel()));
            }
        });
        return out;
    }

    private View appRow(final LauncherActivityInfo info) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(10), 0, dp(10));
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(info.getIcon(0)); } catch (Exception ignored) {}
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(42), dp(42)));
        row.addView(icon);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        texts.addView(tv(String.valueOf(info.getLabel()), 16, text, false));
        texts.addView(tv(info.getComponentName().getPackageName(), 12, sub, false));
        row.addView(texts);
        row.setOnClickListener(v -> {
            try {
                LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
                if (la != null) la.startMainActivity(info.getComponentName(), Process.myUserHandle(), null, null);
            } catch (Exception e) {
                toast("打不开这个应用");
            }
        });
        row.setOnLongClickListener(v -> {
            String pkg = info.getComponentName().getPackageName();
            new AlertDialog.Builder(this)
                .setTitle(String.valueOf(info.getLabel()))
                .setItems(new String[]{"应用信息", "卸载"}, (d, which) -> {
                    if (which == 0) {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:" + pkg));
                        startActivity(i);
                    } else {
                        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
                        startActivity(i);
                    }
                })
                .show();
            return true;
        });
        return row;
    }

    private UserHandle parentProfile() {
        LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
        if (la == null) return null;
        for (UserHandle h : la.getProfiles()) {
            if (!h.equals(Process.myUserHandle())) return h;
        }
        return null;
    }

    private boolean isProfileOwner() {
        try {
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            return dpm != null && dpm.isProfileOwnerApp(getPackageName());
        } catch (Exception e) { return false; }
    }

    /** Direct-import one already-installed package into the cloud space. */
    private void directImport(String pkg, String label) {
        if (!isManaged()) {
            UserHandle profile = managedProfile();
            if (profile == null) {
                new AlertDialog.Builder(this)
                    .setTitle("先创建云空间")
                    .setMessage("还没创建云空间。先点上面的创建云空间，创建后进入云空间，再点一键导入，主空间装好的应用会直接装进空间，不用重新下载。")
                    .setPositiveButton("知道了", null)
                    .show();
            } else {
                new AlertDialog.Builder(this)
                    .setTitle("进入云空间导入")
                    .setMessage("系统只允许云空间自己把主空间的应用装进来。点确定进入云空间，在里面点一键导入四件套或对应应用的直接导入就行，不用重新下载。")
                    .setPositiveButton("进入云空间", (d, w) -> launchInProfile(getPackageName(), profile))
                    .setNegativeButton("取消", null)
                    .show();
            }
            return;
        }
        importPackages(new String[]{pkg}, new String[]{label});
    }

    private void oneClickGms() {
        if (!isManaged()) { directImport(GMS[0].pkg, GMS[0].name); return; }
        String[] pkgs = new String[GMS.length];
        String[] labels = new String[GMS.length];
        for (int i = 0; i < GMS.length; i++) { pkgs[i] = GMS[i].pkg; labels[i] = GMS[i].name; }
        importPackages(pkgs, labels);
    }

    private void importPackages(final String[] pkgs, final String[] labels) {
        if (!isProfileOwner()) {
            new AlertDialog.Builder(this)
                .setTitle("云空间权限不足")
                .setMessage("当前云空间不是由本应用创建的，系统不允许直接导入。可以改用选文件导入：先在主空间提取或下载 APK，再到这里选文件装。")
                .setPositiveButton("知道了", null)
                .show();
            return;
        }
        final AlertDialog progress = new AlertDialog.Builder(this)
            .setTitle("正在导入到云空间")
            .setMessage("准备中")
            .setCancelable(false)
            .show();
        new Thread(() -> {
            StringBuilder result = new StringBuilder();
            DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
            ComponentName admin = new ComponentName(this, AdminReceiver.class);
            for (int i = 0; i < pkgs.length; i++) {
                final String label = labels[i];
                runOnUiThread(() -> progress.setMessage("正在导入 " + label));
                result.append(label).append("：").append(importOne(dpm, admin, pkgs[i])).append("\n");
            }
            final String text = result.toString().trim();
            runOnUiThread(() -> {
                progress.dismiss();
                new AlertDialog.Builder(this)
                    .setTitle("导入结果")
                    .setMessage(text + "\n\n装完后开全局代理，打开 Play 商店登录试试。")
                    .setPositiveButton("打开 Play 商店", (d, w) -> {
                        Intent i = getPackageManager().getLaunchIntentForPackage("com.android.vending");
                        if (i == null) toast("云空间里还没有 Play 商店，看上面哪一步失败");
                        else startActivity(i);
                    })
                    .setNegativeButton("关闭", null)
                    .show();
                buildUi();
            });
        }).start();
    }

    private String importOne(DevicePolicyManager dpm, ComponentName admin, String pkg) {
        try {
            // Already in space?
            try {
                ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
                if (ai.enabled) return "已在云空间";
                // Installed but disabled in space: try to enable.
                try { dpm.setApplicationHidden(admin, pkg, false); } catch (Exception ignored) {}
                try { dpm.enableSystemApp(admin, pkg); } catch (Exception ignored) {}
                ApplicationInfo ai2 = getPackageManager().getApplicationInfo(pkg, 0);
                return ai2.enabled ? "已在云空间并已启用" : "已在云空间但仍停用，去系统设置的应用里手动启用";
            } catch (PackageManager.NameNotFoundException notInSpace) {
                // fall through to install from primary profile
            }
            boolean ok = false;
            try { ok = dpm.installExistingPackage(admin, pkg); } catch (Exception ignored) {}
            if (!ok) {
                return "直接导入失败。主空间可能没装这个应用，或系统不允许。下一步：回主空间确认已安装，或用下载链接下载后选文件导入";
            }
            try { dpm.setApplicationHidden(admin, pkg, false); } catch (Exception ignored) {}
            try { dpm.enableSystemApp(admin, pkg); } catch (Exception ignored) {}
            try {
                ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
                return ai.enabled ? "导入成功" : "已导入但显示停用，去系统设置的应用里手动启用";
            } catch (Exception e) {
                return "系统报告导入成功，但暂时读不到状态，稍等再刷新";
            }
        } catch (Exception e) {
            return "失败：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    private View importRow(final LauncherActivityInfo info) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(8), 0, dp(8));
        ImageView icon = new ImageView(this);
        try { icon.setImageDrawable(info.getIcon(0)); } catch (Exception ignored) {}
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        row.addView(icon);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(tv(String.valueOf(info.getLabel()), 15, text, false));
        texts.addView(tv(info.getComponentName().getPackageName(), 12, sub, false));
        row.addView(texts);
        row.setOnClickListener(v -> {
            String pkg = info.getComponentName().getPackageName();
            String label = String.valueOf(info.getLabel());
            if (isManaged()) directImport(pkg, label);
            else extractApk(pkg, label);
        });
        return row;
    }

    /** Main-space fallback: extract base + split APKs to Downloads/CloudSpace/. */
    private void extractApk(final String pkg, final String label) {
        toast("正在提取 " + label);
        new Thread(() -> {
            try {
                ApplicationInfo ai = getPackageManager().getApplicationInfo(pkg, 0);
                List<String> paths = new ArrayList<>();
                if (ai.sourceDir != null) paths.add(ai.sourceDir);
                if (ai.splitSourceDirs != null) {
                    for (String sp : ai.splitSourceDirs) if (sp != null) paths.add(sp);
                }
                if (paths.isEmpty()) throw new IllegalStateException("读不到这个应用的安装包");
                int done = 0;
                for (int i = 0; i < paths.size(); i++) {
                    File src = new File(paths.get(i));
                    String name = pkg + (i == 0 ? ".apk" : "-split" + i + ".apk");
                    saveToDownloads(src, name);
                    done++;
                }
                final int n = done;
                runOnUiThread(() -> new AlertDialog.Builder(this)
                    .setTitle("已提取到下载文件夹")
                    .setMessage(label + " 的 " + n + " 个安装包已存到下载文件夹的 CloudSpace 里。进入云空间后点选文件导入，选 " + pkg + ".apk"
                            + (n > 1 ? "（有分包时系统可能需要一起装，装不上就用一键导入）" : "") + "。")
                    .setPositiveButton("进入云空间", (d, w) -> {
                        UserHandle profile = managedProfile();
                        if (profile == null) toast("还没创建云空间，先点创建云空间");
                        else launchInProfile(getPackageName(), profile);
                    })
                    .setNegativeButton("稍后", null)
                    .show());
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "提取失败" : e.getMessage();
                runOnUiThread(() -> toast("提取失败：" + msg));
            }
        }).start();
    }

    private void saveToDownloads(File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, name);
            cv.put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive");
            cv.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CloudSpace");
            Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) throw new IllegalStateException("写不进下载文件夹");
            try (InputStream in = new java.io.FileInputStream(src);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IllegalStateException("写不进下载文件夹");
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        } else {
            File dir = new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "CloudSpace");
            if (!dir.exists()) dir.mkdirs();
            File dst = new File(dir, name);
            try (InputStream in = new java.io.FileInputStream(src);
                 OutputStream out = new FileOutputStream(dst)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            }
        }
    }

    private void createSpace() {
        DevicePolicyManager dpm = (DevicePolicyManager) getSystemService(DEVICE_POLICY_SERVICE);
        if (dpm != null && !dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
            toast("这台手机不允许创建工作资料空间");
            return;
        }
        Intent intent = new Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE);
        intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                new ComponentName(this, AdminReceiver.class));
        intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true);
        if (Build.VERSION.SDK_INT >= 26) {
            intent.putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_USER_CONSENT, false);
        }
        try {
            startActivityForResult(intent, REQ_PROVISION);
        } catch (Exception e) {
            toast("无法开始创建，请在系统设置里搜索工作资料");
        }
    }

    private void launchInProfile(String pkg, UserHandle profile) {
        try {
            LauncherApps la = (LauncherApps) getSystemService(LAUNCHER_APPS_SERVICE);
            List<LauncherActivityInfo> list = la == null ? null : la.getActivityList(pkg, profile);
            if (list != null && !list.isEmpty()) {
                la.startMainActivity(list.get(0).getComponentName(), profile, null, null);
            } else {
                toast("云空间里还没有这个应用，先在系统应用列表里找带公文包标记的云空间");
            }
        } catch (Exception e) {
            toast("进不了云空间，请从系统应用列表打开带公文包标记的云空间");
        }
    }

    private void pickApk(String expectedPkg, String label) {
        pendingExpectedPkg = expectedPkg;
        pendingLabel = label;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            new AlertDialog.Builder(this)
                .setTitle("允许安装应用")
                .setMessage("导入 APK 需要允许云空间安装未知应用。点确定去系统设置打开，回来再导入。")
                .setPositiveButton("去设置", (d, w) -> {
                    Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:" + getPackageName()));
                    startActivity(i);
                })
                .setNegativeButton("取消", null)
                .show();
            return;
        }
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "application/vnd.android.package-archive", "application/octet-stream"});
        startActivityForResult(i, REQ_PICK_APK);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PROVISION) {
            if (resultCode == RESULT_OK) toast("云空间创建完成");
            buildUi();
            return;
        }
        if (requestCode != REQ_PICK_APK || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        toast("正在准备安装");
        new Thread(() -> {
            try {
                File tmp = new File(getCacheDir(), "import.apk");
                try (InputStream in = getContentResolver().openInputStream(uri);
                     OutputStream out = new FileOutputStream(tmp)) {
                    if (in == null) throw new IllegalStateException("读不到文件");
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                PackageInfo archive = getPackageManager().getPackageArchiveInfo(tmp.getAbsolutePath(), 0);
                if (archive == null) throw new IllegalStateException("这不是有效的 APK 文件");
                if (pendingExpectedPkg != null && !pendingExpectedPkg.equals(archive.packageName)) {
                    runOnUiThread(() -> new AlertDialog.Builder(this)
                            .setTitle("文件不对")
                            .setMessage("选的文件包名是 " + archive.packageName + "，这里需要 " + pendingExpectedPkg + "。没有安装。")
                            .setPositiveButton("知道了", null)
                            .show());
                    return;
                }
                installApk(tmp);
            } catch (Exception e) {
                final String msg = e.getMessage() == null ? "导入失败" : e.getMessage();
                runOnUiThread(() -> toast(msg));
            }
        }).start();
    }

    private void installApk(File apk) throws Exception {
        PackageInstaller installer = getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params = new PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        if (Build.VERSION.SDK_INT >= 31) {
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED);
        }
        int sessionId = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(sessionId);
             InputStream in = new java.io.FileInputStream(apk);
             OutputStream out = session.openWrite("apk", 0, apk.length())) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            session.fsync(out);
            Intent result = new Intent(this, InstallReceiver.class);
            result.setAction(InstallReceiver.ACTION);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= android.app.PendingIntent.FLAG_MUTABLE;
            android.app.PendingIntent pi = android.app.PendingIntent.getBroadcast(this, sessionId, result, flags);
            session.commit(pi.getIntentSender());
        }
    }

    private boolean linkExternal() {
        return getSharedPreferences("cloudspace", MODE_PRIVATE).getBoolean("link_external", false);
    }

    private void setLinkExternal(boolean external) {
        getSharedPreferences("cloudspace", MODE_PRIVATE).edit()
                .putBoolean("link_external", external).apply();
        toast(external ? "链接将用外部浏览器打开" : "链接将用内置浏览器打开");
    }

    /** http/https open in the built-in browser by default; external is an explicit option. */
    private void openUrl(String url) {
        String lower = url == null ? "" : url.toLowerCase(Locale.US);
        if (lower.startsWith("http://") || lower.startsWith("https://")) {
            if (linkExternal()) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { toast("没有找到外部浏览器，改用内置浏览器"); openInApp(url); }
            } else openInApp(url);
            return;
        }
        if (lower.startsWith("tel:") || lower.startsWith("mailto:") || lower.startsWith("sms:")
                || lower.startsWith("smsto:") || lower.startsWith("geo:")) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
            catch (Exception e) { toast("这台手机没有能打开这个链接的应用"); }
            return;
        }
        new AlertDialog.Builder(this)
            .setTitle("这个链接需要在其他应用打开")
            .setMessage(url)
            .setPositiveButton("去打开", (d, w) -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { toast("这台手机没有能打开这个链接的应用"); }
            })
            .setNegativeButton("取消", null)
            .show();
    }

    private void openInApp(String url) {
        Intent i = new Intent(this, BrowserActivity.class);
        i.putExtra(BrowserActivity.EXTRA_URL, url);
        startActivity(i);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    @SuppressWarnings("unused")
    private String unusedLocale() { return Locale.getDefault().toString(); }
}
