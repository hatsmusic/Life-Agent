package me.lifebrowser.app;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Proxy settings: type selector HTTP / SOCKS5 / 节点链接, saved
 * profiles, on/off switch, real test-connection. Neutral colours,
 * Chinese labels. Credentials only stored locally via ProxyManager.
 */
public class ProxySettingsActivity extends Activity {

    private static final String TYPE_SUBSCRIPTION = "subscription";
    private static final String[] TYPE_LABELS = {"HTTP", "SOCKS5",
            "节点链接（vless/ss/trojan/vmess）", "订阅链接（机场订阅地址）"};
    private static final String[] TYPE_VALUES = {
            ProxyManager.TYPE_HTTP, ProxyManager.TYPE_SOCKS5,
            ProxyManager.TYPE_NODE, TYPE_SUBSCRIPTION};

    private Switch enabledSwitch;
    private Spinner typeSpinner;
    private EditText nameField, hostField, portField, userField, passField, linkField, subField;
    private CheckBox bypassCheck;
    private LinearLayout hostRow, linkRow, subRow, profileList, nodeList;
    private String selectedNodeLink = "";
    private String storedSubscription = "";
    private boolean subMasked = false;
    private TextView statusView, typeHintView;

    private List<ProxyManager.Profile> profiles = new ArrayList<ProxyManager.Profile>();
    private String editingId = "";

    // Theme palette: follows system dark/light (companion app matches
    // Companion-app dark #1C1C1C / light; Life Explore matches its Chrome-like
    // neutral #202124 / white, honouring its 夜间模式 preference).
    // No hardcoded light-only colours .
    private boolean dark;
    private int cBg, cCard, cFg, cSub, cHint, cBorder, cBtnBg, cBtnFg;

    private boolean effectiveDark() {
        boolean systemDark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if ("me.lifebrowser.app".equals(getPackageName())) {
            String pref = getSharedPreferences("life_browser", MODE_PRIVATE)
                    .getString("dark_mode_pref", "system");
            if ("on".equals(pref)) return true;
            if ("off".equals(pref)) return false;
        }
        return systemDark;
    }

    private void initPalette() {
        dark = effectiveDark();
        boolean companion = AppConfig.COMPANION_PACKAGE.equals(getPackageName());
        if (dark) {
            cBg = companion ? 0xFF1C1C1C : 0xFF171A21;
            cCard = companion ? 0xFF2A2A2A : 0xFF22262F;
            cFg = 0xFFF2F4F7; cSub = 0xFF9AA3B2; cHint = 0xFF80868B;
            cBorder = 0xFF444444; cBtnBg = 0xFF2A2F3A; cBtnFg = 0xFFFFFFFF;
        } else {
            cBg = 0xFFF5F5F5; cCard = 0xFFFFFFFF;
            cFg = 0xFF171A21; cSub = 0xFF68707D; cHint = 0xFF9AA3B2;
            cBorder = 0xFFCCCCCC; cBtnBg = 0xFF333333; cBtnFg = 0xFFFFFFFF;
        }
        getWindow().setStatusBarColor(cBg);
        getWindow().setNavigationBarColor(cBg);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        initPalette();
        setTitle("代理设置");
        try { profiles = ProxyManager.loadProfiles(this); }
        catch (Exception e) { profiles = new ArrayList<ProxyManager.Profile>(); }
        if (profiles == null) profiles = new ArrayList<ProxyManager.Profile>();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, pad, pad, pad);
        scroll.addView(root);

        root.addView(title("代理设置"));
        root.addView(note("开启后，只有这个 App 的网页走代理，不用一直开全局代理。"
                + "代理信息只存在这台手机里，不上传。"));
        TextView steps = new TextView(this);
        steps.setText("怎么用：\n"
                + "① 先在下面选代理类型（HTTP / SOCKS5 / 节点链接 / 订阅链接）\n"
                + "② 填地址端口、粘单条节点链接，或粘订阅链接导入后选一个节点\n"
                + "③ 点「测试连接」，通了再点「保存并开启」");
        steps.setTextSize(14);
        steps.setTextColor(cFg);
        steps.setLineSpacing(0, 1.35f);
        steps.setPadding(dp(12), dp(10), dp(12), dp(10));
        steps.setBackground(box(cCard, cBorder));
        LinearLayout.LayoutParams stepsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stepsLp.bottomMargin = dp(10);
        steps.setLayoutParams(stepsLp);
        root.addView(steps);

        enabledSwitch = new Switch(this);
        enabledSwitch.setText("开启代理");
        enabledSwitch.setTextSize(17);
        enabledSwitch.setTextColor(cFg);
        enabledSwitch.setThumbTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{dark ? 0xFFF2F4F7 : 0xFF333333, dark ? 0xFF9AA3B2 : 0xFFFFFFFF}));
        enabledSwitch.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{dark ? 0xFF68707D : 0xFF9AA3B2, dark ? 0xFF444444 : 0xFFCCCCCC}));
        enabledSwitch.setChecked(ProxyManager.isEnabled(this));
        root.addView(enabledSwitch);

        statusView = note("");
        root.addView(statusView);

        root.addView(section("已保存的代理"));
        profileList = new LinearLayout(this);
        profileList.setOrientation(LinearLayout.VERTICAL);
        root.addView(profileList);

        root.addView(section("添加 / 编辑代理"));
        root.addView(label("名称（可不填，自己认得就行）"));
        nameField = field("比如：我的代理", false);
        root.addView(nameField);

        typeSpinner = new Spinner(this);
        typeSpinner.setMinimumHeight(dp(48));
        ArrayAdapter<String> typeAdapter = new ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_dropdown_item, TYPE_LABELS) {
            @Override public View getView(int pos, View convert, ViewGroup parent) {
                View v = super.getView(pos, convert, parent);
                ((TextView) v).setTextColor(cFg);
                return v;
            }
            @Override public View getDropDownView(int pos, View convert, ViewGroup parent) {
                View v = super.getDropDownView(pos, convert, parent);
                ((TextView) v).setTextColor(cFg);
                v.setBackgroundColor(cCard);
                return v;
            }
        };
        typeSpinner.setAdapter(typeAdapter);
        typeSpinner.setBackground(box(cCard, cBorder));
        typeSpinner.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams spinnerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        spinnerLp.bottomMargin = dp(4);
        typeSpinner.setLayoutParams(spinnerLp);
        root.addView(label("代理类型"));
        root.addView(typeSpinner);
        typeHintView = note("");
        root.addView(typeHintView);

        hostRow = new LinearLayout(this);
        hostRow.setOrientation(LinearLayout.VERTICAL);
        hostField = field("比如 1.2.3.4 或 proxy.example.com", false);
        portField = field("比如 8080 或 1080", false);
        portField.setInputType(InputType.TYPE_CLASS_NUMBER);
        userField = field("没有账号就留空", false);
        passField = field("没有密码就留空", true);
        hostRow.addView(label("主机地址（代理服务器的地址）"));
        hostRow.addView(hostField);
        hostRow.addView(label("端口"));
        hostRow.addView(portField);
        hostRow.addView(label("用户名（可选）"));
        hostRow.addView(userField);
        hostRow.addView(label("密码（可选）"));
        hostRow.addView(passField);
        root.addView(hostRow);

        linkRow = new LinearLayout(this);
        linkRow.setOrientation(LinearLayout.VERTICAL);
        linkField = field("把整条节点链接粘贴到这里", false);
        linkField.setMinLines(3);
        linkField.setGravity(android.view.Gravity.TOP);
        linkRow.addView(label("节点链接（vless://、ss://、trojan://、vmess:// 开头）"));
        linkRow.addView(linkField);
        linkRow.addView(note("节点链接里带密码，只存在手机本地并加密保存，不要发给别人。"));
        root.addView(linkRow);

        subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.VERTICAL);
        subRow.addView(label("订阅链接（机场给的订阅地址，https:// 开头）"));
        subField = field("把订阅链接粘贴到这里", true);
        subRow.addView(subField);
        Button importBtn = button("导入订阅 / 刷新节点列表");
        subRow.addView(importBtn);
        subRow.addView(note("订阅链接里带密钥，只加密存在手机本地，不要发给别人。"
                + "导入后在下面点选一个节点，再点测试连接、保存并开启。"));
        nodeList = new LinearLayout(this);
        nodeList.setOrientation(LinearLayout.VERTICAL);
        subRow.addView(nodeList);
        root.addView(subRow);
        importBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { importSubscription(); }
        });

        bypassCheck = new CheckBox(this);
        bypassCheck.setText(AppConfig.OWN_DOMAIN + " 等自己的网站直连（推荐）");
        bypassCheck.setTextColor(cFg);
        bypassCheck.setTextSize(15);
        bypassCheck.setButtonTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{dark ? 0xFFF2F4F7 : 0xFF333333, 0xFF888888}));
        bypassCheck.setChecked(true);
        root.addView(bypassCheck);
        final TextView bypassWarn = note("注意：取消勾选后，" + AppConfig.OWN_DOMAIN + " 也会走代理节点，"
                + "节点连不上时 App 本身会打不开。建议保持勾选。");
        bypassWarn.setTextColor(dark ? 0xFFF28B82 : 0xFFB00020);
        bypassWarn.setVisibility(View.GONE);
        root.addView(bypassWarn);
        bypassCheck.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean checked) {
                bypassWarn.setVisibility(checked ? View.GONE : View.VISIBLE);
                if (!checked) Toast.makeText(ProxySettingsActivity.this,
                        "已取消直连：节点连不上时 App 会打不开", Toast.LENGTH_LONG).show();
            }
        });
        if (AppConfig.COMPANION_PACKAGE.equals(getPackageName())) {
            // Companion app: own site always via proxy (direct access may be
            // broken; bypass trapped users on the loading screen with
            // system VPN off). No toggle to get wrong.
            bypassCheck.setVisibility(View.GONE);
            bypassWarn.setVisibility(View.GONE);
            root.addView(note(AppConfig.COMPANION_NAME + " 的页面（" + AppConfig.OWN_DOMAIN + "）也会走代理：直连可能打不开，"
                    + "在非自由网络下就靠这个代理进 App。节点连不上时，加载失败页可以一键关闭代理。"));
        }

        LinearLayout buttons = new LinearLayout(this);
        buttons.setOrientation(LinearLayout.HORIZONTAL);
        Button saveBtn = button("保存并开启");
        Button testBtn = button("测试连接");
        Button deleteBtn = button("删除");
        buttons.addView(saveBtn, weightParams());
        buttons.addView(testBtn, weightParams());
        buttons.addView(deleteBtn, weightParams());
        root.addView(buttons);

        Button newBtn = button("新建一个代理");
        root.addView(newBtn);

        root.addView(note("说明：HTTP / SOCKS5 走本地转发；节点链接用 App 内置的 Xray 内核，"
                + "只代理这个 App，不影响其他 App。关掉开关就恢复直连。"));

        typeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                boolean node = ProxyManager.TYPE_NODE.equals(TYPE_VALUES[pos]);
                boolean sub = TYPE_SUBSCRIPTION.equals(TYPE_VALUES[pos]);
                hostRow.setVisibility(!node && !sub ? View.VISIBLE : View.GONE);
                linkRow.setVisibility(node ? View.VISIBLE : View.GONE);
                subRow.setVisibility(sub ? View.VISIBLE : View.GONE);
                if (typeHintView != null) typeHintView.setText(sub
                        ? "订阅链接：粘贴机场的订阅地址，点「导入订阅」，再从列表里选一个节点。"
                        : node
                        ? "节点链接：在机场/节点软件里复制 vless://、ss://、trojan:// 或 vmess:// 开头的整条链接，粘贴到下面。"
                        : "HTTP / SOCKS5：填代理服务商给你的地址和端口，有账号密码再填用户名和密码。");
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        enabledSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                ProxyManager.setEnabled(ProxySettingsActivity.this, on);
                applyAndReport();
            }
        });

        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ProxyManager.Profile p = collectProfile();
                if (p == null) return;
                upsert(p);
                ProxyManager.saveProfiles(ProxySettingsActivity.this, profiles);
                ProxyManager.setActiveId(ProxySettingsActivity.this, p.id);
                ProxyManager.setEnabled(ProxySettingsActivity.this, true);
                enabledSwitch.setChecked(true);
                refreshProfileList();
                applyAndReport();
            }
        });

        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final ProxyManager.Profile p = collectProfile();
                if (p == null) return;
                statusView.setText("正在测试连接…");
                new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            long ms = ProxyManager.testProfile(
                                    getApplicationContext(), p);
                            showStatus("测试成功：通过代理连通，耗时 " + ms + " 毫秒");
                        } catch (final Exception e) {
                            showStatus("测试失败：" + friendly(e));
                        }
                        // Node test starts the core; re-apply saved state.
                        ProxyManager.apply(ProxySettingsActivity.this, null);
                    }
                }).start();
            }
        });

        deleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (editingId.length() == 0) {
                    Toast.makeText(ProxySettingsActivity.this, "先点上面一个已保存的代理", Toast.LENGTH_SHORT).show();
                    return;
                }
                List<ProxyManager.Profile> kept = new ArrayList<ProxyManager.Profile>();
                for (ProxyManager.Profile p : profiles)
                    if (!p.id.equals(editingId)) kept.add(p);
                profiles = kept;
                ProxyManager.saveProfiles(ProxySettingsActivity.this, profiles);
                if (editingId.equals(ProxyManager.activeId(ProxySettingsActivity.this)))
                    ProxyManager.setActiveId(ProxySettingsActivity.this,
                            profiles.isEmpty() ? "" : profiles.get(0).id);
                clearForm();
                refreshProfileList();
                applyAndReport();
            }
        });

        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearForm(); }
        });

        setContentView(scroll);

        try {
            ProxyManager.Profile active = ProxyManager.activeProfile(this);
            if (active != null) fillForm(active);
        } catch (Exception ignored) {}
        refreshProfileList();
        updateStatus();
    }

    private void applyAndReport() {
        statusView.setText("正在应用代理设置…");
        ProxyManager.apply(this, new ProxyManager.Callback() {
            @Override public void onDone(boolean ok, String message) {
                statusView.setText(message + (ok ? "。返回上一页会自动刷新。" : ""));
                updateStatusSuffix();
            }
        });
    }

    private void updateStatus() {
        try { statusView.setText("当前状态：" + ProxyManager.statusText(this)); }
        catch (Exception e) { statusView.setText("当前状态：已关"); }
    }

    private void updateStatusSuffix() {
        // statusView already shows apply result; keep it.
    }

    private void showStatus(final String text) {
        runOnUiThread(new Runnable() {
            @Override public void run() { statusView.setText(text); }
        });
    }

    private String friendly(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return "连不上，请检查地址、端口和账号密码";
        return m;
    }

    private ProxyManager.Profile collectProfile() {
        ProxyManager.Profile p = new ProxyManager.Profile();
        p.id = editingId.length() > 0 ? editingId : UUID.randomUUID().toString();
        p.name = nameField.getText().toString().trim();
        p.subscription = "";
        int typePos = typeSpinner.getSelectedItemPosition();
        if (typePos < 0 || typePos >= TYPE_VALUES.length) typePos = 0;
        p.type = TYPE_VALUES[typePos];
        p.bypassOwn = !AppConfig.COMPANION_PACKAGE.equals(getPackageName())
                && bypassCheck.isChecked();
        if (TYPE_SUBSCRIPTION.equals(p.type)) {
            String subUrl = currentSubscriptionUrl();
            if (subUrl.length() == 0
                    || !(subUrl.startsWith("https://") || subUrl.startsWith("http://"))) {
                Toast.makeText(this, "订阅链接不对，要是 https:// 开头的订阅地址", Toast.LENGTH_LONG).show();
                return null;
            }
            if (selectedNodeLink.length() == 0) {
                Toast.makeText(this, "先点「导入订阅」，再从列表里选一个节点", Toast.LENGTH_LONG).show();
                return null;
            }
            p.type = ProxyManager.TYPE_NODE;
            p.link = selectedNodeLink;
            p.subscription = subUrl;
            if (p.name.length() == 0) {
                try { p.name = NodeLinkParser.parse(p.link).name; } catch (Exception ignored) {}
            }
        } else if (ProxyManager.TYPE_NODE.equals(p.type)) {
            p.link = linkField.getText().toString().trim();
            if (p.link.startsWith("https://") || p.link.startsWith("http://")) {
                Toast.makeText(this, "这是订阅链接：请把代理类型改成「订阅链接」，粘贴后点导入再选节点",
                        Toast.LENGTH_LONG).show();
                return null;
            }
            try {
                NodeLinkParser.parse(p.link);
            } catch (IllegalArgumentException e) {
                Toast.makeText(this, e.getMessage(), Toast.LENGTH_LONG).show();
                return null;
            }
        } else {
            p.host = hostField.getText().toString().trim();
            String portText = portField.getText().toString().trim();
            try { p.port = Integer.parseInt(portText); }
            catch (Exception e) { p.port = 0; }
            if (p.host.length() == 0 || p.port < 1 || p.port > 65535) {
                Toast.makeText(this, "代理地址或端口没填对", Toast.LENGTH_LONG).show();
                return null;
            }
            p.username = userField.getText().toString().trim();
            p.password = passField.getText().toString();
        }
        editingId = p.id == null ? "" : p.id;
        return p;
    }

    private void upsert(ProxyManager.Profile p) {
        for (int i = 0; i < profiles.size(); i++) {
            if (profiles.get(i).id.equals(p.id)) { profiles.set(i, p); return; }
        }
        profiles.add(p);
    }

    private void fillForm(ProxyManager.Profile p) {
        editingId = p.id;
        nameField.setText(p.name == null ? "" : p.name);
        for (int i = 0; i < TYPE_VALUES.length; i++)
            if (TYPE_VALUES[i].equals(p.type)) typeSpinner.setSelection(i);
        hostField.setText(p.host == null ? "" : p.host);
        portField.setText(p.port > 0 ? String.valueOf(p.port) : "");
        userField.setText(p.username == null ? "" : p.username);
        passField.setText(p.password == null ? "" : p.password);
        linkField.setText(p.link == null ? "" : p.link);
        bypassCheck.setChecked(p.bypassOwn);
        storedSubscription = p.subscription == null ? "" : p.subscription;
        selectedNodeLink = p.link == null ? "" : p.link;
        boolean hasSub = storedSubscription.length() > 0;
        if (hasSub) {
            typeSpinner.setSelection(3);
            subField.setText("••••••••（已保存，点导入可刷新）");
            subMasked = true;
            showNodeButtons(java.util.Collections.singletonList(selectedNodeLink));
        } else {
            subField.setText("");
            subMasked = false;
            nodeList.removeAllViews();
        }
        boolean node = ProxyManager.TYPE_NODE.equals(p.type) && !hasSub;
        hostRow.setVisibility(!node && !hasSub ? View.VISIBLE : View.GONE);
        linkRow.setVisibility(node ? View.VISIBLE : View.GONE);
        subRow.setVisibility(hasSub ? View.VISIBLE : View.GONE);
    }

    private void clearForm() {
        editingId = "";
        nameField.setText(""); hostField.setText(""); portField.setText("");
        userField.setText(""); passField.setText(""); linkField.setText("");
        subField.setText(""); subMasked = false; storedSubscription = "";
        selectedNodeLink = ""; nodeList.removeAllViews();
        bypassCheck.setChecked(true);
    }

    private String currentSubscriptionUrl() {
        String t = subField.getText().toString().trim();
        if (subMasked && t.startsWith("•")) return storedSubscription;
        return t;
    }

    private void importSubscription() {
        final String url = currentSubscriptionUrl();
        if (!(url.startsWith("https://") || url.startsWith("http://"))) {
            Toast.makeText(this, "订阅链接不对，要是 https:// 开头的订阅地址", Toast.LENGTH_LONG).show();
            return;
        }
        statusView.setText("正在导入订阅…");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    String body = fetchSubscription(url);
                    final java.util.List<String> links = NodeLinkParser.parseSubscription(body);
                    runOnUiThread(new Runnable() {
                        @Override public void run() {
                            if (links.isEmpty()) {
                                statusView.setText("导入失败：订阅里没找到节点，可能是链接失效或格式不对");
                                return;
                            }
                            storedSubscription = url;
                            if (!links.contains(selectedNodeLink)) selectedNodeLink = "";
                            showNodeButtons(links);
                            statusView.setText("导入成功，共 " + links.size()
                                    + " 个节点，点一个节点选中，再测试连接");
                        }
                    });
                } catch (final Exception e) {
                    // Never surface exception text that might echo the URL/token.
                    showStatus("导入失败：" + (e instanceof IllegalArgumentException
                            ? friendly(e) : "网络不通，请检查网络后重试"));
                }
            }
        }).start();
    }

    /** Direct fetch (not via proxy), 10s timeout, 2MB cap, <=3 redirects.
     *  URL is a credential: never logged. */
    private String fetchSubscription(String url) throws Exception {
        String current = url;
        for (int hop = 0; hop <= 3; hop++) {
            java.net.HttpURLConnection c =
                    (java.net.HttpURLConnection) new java.net.URL(current).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("User-Agent", "v2rayNG/1.8.5");
            c.setRequestProperty("Accept", "text/plain, */*");
            int code = c.getResponseCode();
            if (code >= 300 && code < 400) {
                String loc = c.getHeaderField("Location");
                c.disconnect();
                if (loc == null || hop == 3)
                    throw new IllegalArgumentException("订阅链接跳转太多次，可能已失效");
                current = new java.net.URL(new java.net.URL(current), loc).toString();
                continue;
            }
            if (code != 200) {
                c.disconnect();
                throw new IllegalArgumentException("订阅链接失效了（服务器返回 " + code + "），请去机场重新复制");
            }
            java.io.InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                if (out.size() > 2 * 1024 * 1024) {
                    in.close(); c.disconnect();
                    throw new IllegalArgumentException("订阅内容太大了，不像正常订阅");
                }
            }
            in.close(); c.disconnect();
            return new String(out.toByteArray(), "UTF-8");
        }
        throw new IllegalArgumentException("订阅链接失效了");
    }

    private void showNodeButtons(final java.util.List<String> links) {
        nodeList.removeAllViews();
        for (final String link : links) {
            String label;
            try {
                NodeLinkParser.Node node = NodeLinkParser.parse(link);
                label = (link.equals(selectedNodeLink) ? "● " : "○ ")
                        + (node.name.length() > 0 ? node.name : node.protocol)
                        + "（" + node.protocol + "）";
            } catch (Exception e) { continue; }
            Button b = button(label);
            b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            if (link.equals(selectedNodeLink))
                b.setBackground(box(0xFF0E7A3E, 0xFF0E7A3E));
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    selectedNodeLink = link;
                    try {
                        String nm = NodeLinkParser.parse(link).name;
                        if (nm.length() > 0) nameField.setText(nm);
                    } catch (Exception ignored) {}
                    showNodeButtons(links);
                    statusView.setText("已选节点，点「测试连接」确认通了再保存并开启");
                }
            });
            nodeList.addView(b);
        }
    }

    private void refreshProfileList() {
        profileList.removeAllViews();
        if (profiles.isEmpty()) {
            profileList.addView(note("还没有保存的代理，在下面添加一个。"));
            return;
        }
        String activeId = ProxyManager.activeId(this);
        for (final ProxyManager.Profile p : profiles) {
            Button b = button(((p.id != null && p.id.equals(activeId)) ? "● " : "○ ") + p.displayName());
            b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    fillForm(p);
                    ProxyManager.setActiveId(ProxySettingsActivity.this, p.id);
                    refreshProfileList();
                    if (ProxyManager.isEnabled(ProxySettingsActivity.this)) applyAndReport();
                    else updateStatus();
                }
            });
            profileList.addView(b);
        }
    }

    // ---------- small UI helpers (neutral colours) ----------
    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private TextView title(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(22); t.setTextColor(cFg);
        t.setPadding(0, 0, 0, dp(8));
        return t;
    }

    private TextView section(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(16); t.setTextColor(cFg);
        t.setPadding(0, dp(18), 0, dp(6));
        return t;
    }

    private TextView label(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(14); t.setTextColor(cSub);
        t.setPadding(0, dp(8), 0, dp(2));
        return t;
    }

    private TextView note(String text) {
        TextView t = new TextView(this);
        t.setText(text); t.setTextSize(13); t.setTextColor(cSub);
        t.setPadding(0, dp(6), 0, dp(6));
        return t;
    }

    private EditText field(String hint, boolean password) {
        EditText e = new EditText(this);
        e.setMinHeight(dp(48));
        e.setHint(hint);
        e.setTextSize(15);
        e.setTextColor(cFg);
        e.setHintTextColor(cHint);
        e.setBackground(box(cCard, cBorder));
        e.setPadding(dp(10), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(8);
        e.setLayoutParams(lp);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        return e;
    }

    private GradientDrawable box(int fill, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setStroke(dp(1), stroke);
        d.setCornerRadius(dp(8));
        return d;
    }

    private Button button(String text) {
        Button b = new Button(this);
        b.setMinHeight(dp(48));
        b.setText(text);
        b.setTextSize(15);
        b.setAllCaps(false);
        b.setTextColor(cBtnFg);
        b.setBackground(box(cBtnBg, cBtnBg));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private LinearLayout.LayoutParams weightParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.rightMargin = dp(6);
        lp.bottomMargin = dp(6);
        return lp;
    }
}
