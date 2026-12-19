package me.botswork.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import androidx.webkit.ProxyConfig;
import androidx.webkit.ProxyController;
import androidx.webkit.WebViewFeature;

import java.io.File;
import java.net.ServerSocket;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Built-in per-app proxy: HTTP / SOCKS5 upstream via a local forwarding
 * proxy, node links (vless/ss/trojan/vmess) via embedded Xray core with
 * a local HTTP inbound. WebView traffic is pointed at the local proxy
 * with AndroidX ProxyController (process-wide, all WebViews in app).
 * Credentials stay on device; password / node link are encrypted with
 * an AndroidKeyStore AES-GCM key when available.
 */
public final class ProxyManager {

    private static final String TAG = "ProxyManager";
    private static final String PREFS = "proxy_profiles";
    private static final String KEY_ALIAS = "proxy_profile_key";

    public static final String TYPE_HTTP = "http";
    public static final String TYPE_SOCKS5 = "socks5";
    public static final String TYPE_NODE = "node";

    public static final class Profile {
        public String id = "";
        public String name = "";
        public String type = TYPE_HTTP;
        public String host = "";
        public int port = 0;
        public String username = "";
        public String password = "";
        public String link = "";
        public String subscription = ""; // subscription URL (credential, encrypted at rest)
        public boolean bypassOwn = true;

        public String displayName() {
            if (name != null && name.length() > 0) return name;
            if (TYPE_NODE.equals(type)) {
                try {
                    NodeLinkParser.Node n = NodeLinkParser.parse(link);
                    if (n.name.length() > 0) return n.name;
                    return n.protocol + " " + n.host + ":" + n.port;
                } catch (Exception e) { return "节点链接"; }
            }
            return typeLabel(type) + " " + host + ":" + port;
        }
    }

    public static String typeLabel(String type) {
        if (TYPE_SOCKS5.equals(type)) return "SOCKS5";
        if (TYPE_NODE.equals(type)) return "节点链接";
        return "HTTP";
    }

    private static LocalProxyServer localProxy;
    private static libv2ray.CoreController core;
    private static int activeLocalPort = -1;
    private static String lastError = "";

    private ProxyManager() {}

    // ---------- storage ----------
    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isEnabled(Context ctx) {
        return prefs(ctx).getBoolean("enabled", false);
    }

    public static void setEnabled(Context ctx, boolean on) {
        prefs(ctx).edit().putBoolean("enabled", on).apply();
    }

    public static String activeId(Context ctx) {
        return prefs(ctx).getString("active_id", "");
    }

    public static void setActiveId(Context ctx, String id) {
        prefs(ctx).edit().putString("active_id", id == null ? "" : id).apply();
    }

    public static List<Profile> loadProfiles(Context ctx) {
        List<Profile> list = new ArrayList<Profile>();
        String raw = prefs(ctx).getString("profiles", "");
        if (raw == null || raw.length() == 0) return list;
        for (String line : raw.split("\n")) {
            if (line.length() == 0) continue;
            String[] f = line.split("\t", -1);
            if (f.length < 9) continue;
            Profile p = new Profile();
            p.id = unb64(f[0]); p.name = unb64(f[1]); p.type = unb64(f[2]);
            p.host = unb64(f[3]);
            try { p.port = Integer.parseInt(unb64(f[4])); } catch (Exception e) { p.port = 0; }
            p.username = unb64(f[5]);
            p.password = decrypt(unb64(f[6]));
            p.link = decrypt(unb64(f[7]));
            p.bypassOwn = "1".equals(unb64(f[8]));
            if (f.length >= 10) p.subscription = decrypt(unb64(f[9]));
            list.add(p);
        }
        return list;
    }

    public static void saveProfiles(Context ctx, List<Profile> list) {
        StringBuilder sb = new StringBuilder();
        for (Profile p : list) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(b64(p.id)).append('\t')
              .append(b64(p.name)).append('\t')
              .append(b64(p.type)).append('\t')
              .append(b64(p.host)).append('\t')
              .append(b64(String.valueOf(p.port))).append('\t')
              .append(b64(p.username)).append('\t')
              .append(b64(encrypt(p.password))).append('\t')
              .append(b64(encrypt(p.link))).append('\t')
              .append(b64(p.bypassOwn ? "1" : "0")).append('\t')
              .append(b64(encrypt(p.subscription)));
        }
        prefs(ctx).edit().putString("profiles", sb.toString()).apply();
    }

    public static Profile activeProfile(Context ctx) {
        String id = activeId(ctx);
        List<Profile> list = loadProfiles(ctx);
        for (Profile p : list) if (p.id.equals(id)) return p;
        return list.isEmpty() ? null : list.get(0);
    }

    private static String b64(String s) {
        if (s == null) s = "";
        return Base64.encodeToString(s.getBytes(java.nio.charset.Charset.forName("UTF-8")),
                Base64.NO_WRAP | Base64.URL_SAFE);
    }

    private static String unb64(String s) {
        try {
            return new String(Base64.decode(s, Base64.URL_SAFE),
                    java.nio.charset.Charset.forName("UTF-8"));
        } catch (Exception e) { return ""; }
    }

    // ---------- credential encryption (AndroidKeyStore AES-GCM) ----------
    private static SecretKey secretKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        }
        KeyGenerator gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build());
        return gen.generateKey();
    }

    /**
     * Encrypt or return "" on failure. 2.0.24 removed the old
     * "plain:" plaintext fallback: a KeyStore failure must never
     * silently store a token/cookie/proxy credential in clear.
     * Callers treat "" for non-empty input as failure (session:
     * re-login; proxy profile: credential not saved). decrypt()
     * still reads legacy "plain:" values so they can be migrated.
     */
    static String encrypt(String plain) {
        if (plain == null || plain.length() == 0) return "";
        if (Build.VERSION.SDK_INT < 23) return "";
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey());
            byte[] iv = cipher.getIV();
            byte[] ct = cipher.doFinal(plain.getBytes("UTF-8"));
            return "enc:" + Base64.encodeToString(iv, Base64.NO_WRAP)
                    + ":" + Base64.encodeToString(ct, Base64.NO_WRAP);
        } catch (Exception e) {
            Log.w(TAG, "encrypt failed; refusing plaintext fallback");
            return "";
        }
    }

    static String decrypt(String stored) {
        if (stored == null || stored.length() == 0) return "";
        if (stored.startsWith("plain:")) return stored.substring(6);
        if (!stored.startsWith("enc:")) return stored; // legacy/plain
        try {
            String[] parts = stored.split(":", 3);
            byte[] iv = Base64.decode(parts[1], Base64.NO_WRAP);
            byte[] ct = Base64.decode(parts[2], Base64.NO_WRAP);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ct), "UTF-8");
        } catch (Exception e) {
            Log.w(TAG, "decrypt failed");
            return "";
        }
    }

    // ---------- apply ----------
    public interface Callback { void onDone(boolean ok, String message); }

    public static String lastError() { return lastError; }

    /** Changes whenever proxy config changes; MainActivity compares on resume. */
    public static String configSignature(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        String raw = sp.getBoolean("enabled", false) + "|" + sp.getString("active_id", "")
                + "|" + sp.getString("profiles", "");
        return String.valueOf(raw.hashCode());
    }
    public static int activeLocalPort() { return activeLocalPort; }

    /**
     * Native HTTP (HttpURLConnection) must ride the same in-app proxy
     * as the WebView. Both engines expose a local HTTP proxy on
     * 127.0.0.1:activeLocalPort (LocalProxyServer for HTTP/SOCKS5
     * upstreams, Xray HTTP inbound for node links), so one HTTP
     * java.net.Proxy covers every profile type. Returns NO_PROXY
     * when the proxy is off or not started yet.
     */
    public static java.net.Proxy httpProxy(Context ctx) {
        if (!isEnabled(ctx)) return java.net.Proxy.NO_PROXY;
        int port = activeLocalPort;
        if (port <= 0) return java.net.Proxy.NO_PROXY;
        return new java.net.Proxy(java.net.Proxy.Type.HTTP,
                new java.net.InetSocketAddress("127.0.0.1", port));
    }

    /**
     * If the proxy is enabled but its engine has not finished
     * starting (app just launched), wait briefly for the local port
     * instead of leaking a direct connection that will hang on a
     * non-free network. Must be called off the UI thread.
     */
    public static void awaitReady(Context ctx, long timeoutMs) {
        if (!isEnabled(ctx)) return;
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (activeLocalPort <= 0 && System.currentTimeMillis() < deadline) {
            try { Thread.sleep(150); } catch (InterruptedException e) { return; }
        }
    }

    /** Status for UI / JS bridge: never includes credentials. */
    public static String statusText(Context ctx) {
        if (!isEnabled(ctx)) return "已关";
        Profile p = activeProfile(ctx);
        if (p == null) return "已开（未选择代理）";
        return "已开 · " + typeLabel(p.type);
    }

    public static synchronized void apply(final Context ctx, final Callback cb) {
        final Context app = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                boolean ok;
                try {
                    msg = applyBlocking(app);
                    ok = true;
                    lastError = "";
                } catch (Exception e) {
                    ok = false;
                    msg = e.getMessage() == null ? "代理启动失败" : e.getMessage();
                    lastError = msg;
                    Log.w(TAG, "apply failed: " + msg);
                }
                final boolean fok = ok;
                final String fmsg = msg;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override public void run() { if (cb != null) cb.onDone(fok, fmsg); }
                });
            }
        }, "proxy-apply").start();
    }

    private static synchronized String applyBlocking(Context app) throws Exception {
        // Clear any previous ProxyController override BEFORE stopping the
        // engines it points at. Otherwise, if starting the new engine
        // fails, WebView traffic keeps going to the old local port whose
        // engine is already dead and every page hangs on the loading
        // screen (2026-12-12).
        // Brief direct traffic during reconfigure beats a dead proxy.
        clearWebViewProxy();
        stopEngines();
        if (!isEnabled(app)) {
            return "代理已关闭，直连";
        }
        try {
            Profile p = activeProfile(app);
            if (p == null) throw new IllegalStateException("还没有保存代理，请先添加一个");
            int localPort;
            if (TYPE_NODE.equals(p.type)) {
                localPort = startXray(app, p);
            } else {
                if (p.host == null || p.host.trim().length() == 0 || p.port < 1 || p.port > 65535)
                    throw new IllegalStateException("代理地址或端口没填对");
                int upstream = TYPE_SOCKS5.equals(p.type)
                        ? LocalProxyServer.UPSTREAM_SOCKS5 : LocalProxyServer.UPSTREAM_HTTP;
                localProxy = new LocalProxyServer(upstream, p.host.trim(), p.port, p.username, p.password);
                localPort = localProxy.start();
            }
            activeLocalPort = localPort;
            // Life (me.botswork.app): botswork.me must go VIA the proxy
            // when the proxy is on, ignoring bypassOwn. Mainland direct
            // access to botswork.me is known broken; with system VPN off
            // (the whole point of in-app proxy) bypassing own site meant
            // the app hung on "正在加载" and the user could not even
            // reach proxy settings (entry is inside the chat drawer) to
            // uncheck it -- a catch-22 (2026-12-12).
            // Existing MLF profiles saved with default bypassOwn=true
            // are rescued by this: effective bypass is forced off.
            // Life Browser keeps the user's toggle as-is.
            boolean effectiveBypassOwn = p.bypassOwn
                    && !"me.botswork.app".equals(app.getPackageName());
            setWebViewProxy(localPort, effectiveBypassOwn);
            return "代理已开启（" + typeLabel(p.type) + "）";
        } catch (Exception e) {
            // Never leave a half-applied state: no engine, no override,
            // WebView falls back to direct so the app still loads.
            stopEngines();
            clearWebViewProxy();
            throw e;
        }
    }

    private static void stopEngines() {
        if (localProxy != null) { localProxy.stop(); localProxy = null; }
        if (core != null) {
            try { core.stopLoop(); } catch (Exception ignored) {}
            core = null;
        }
        activeLocalPort = -1;
    }

    private static int freePort() throws Exception {
        ServerSocket s = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
        int port = s.getLocalPort();
        s.close();
        return port;
    }

    private static int startXray(Context app, Profile p) throws Exception {
        NodeLinkParser.Node node = NodeLinkParser.parse(p.link);
        int port = freePort();
        String config = "{"
                + "\"log\":{\"loglevel\":\"warning\"},"
                + "\"inbounds\":[{\"tag\":\"http-in\",\"listen\":\"127.0.0.1\",\"port\":" + port
                + ",\"protocol\":\"http\",\"settings\":{}}],"
                + "\"outbounds\":[" + node.outboundJson
                + ",{\"tag\":\"direct\",\"protocol\":\"freedom\",\"settings\":{}}],"
                + "\"routing\":{\"domainStrategy\":\"AsIs\",\"rules\":[]}"
                + "}";
        File dir = new File(app.getFilesDir(), "xray");
        if (!dir.exists()) dir.mkdirs();
        libv2ray.Libv2ray.initCoreEnv(dir.getAbsolutePath(), "");
        core = libv2ray.Libv2ray.newCoreController(new libv2ray.CoreCallbackHandler() {
            @Override public long startup() { return 0; }
            @Override public long shutdown() { return 0; }
            @Override public long onEmitStatus(long code, String message) { return 0; }
        });
        core.startLoop(config, 0);
        // Wait briefly for the local inbound to accept connections.
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            try {
                java.net.Socket probe = new java.net.Socket("127.0.0.1", port);
                probe.close();
                return port;
            } catch (Exception e) {
                Thread.sleep(150);
            }
        }
        throw new IllegalStateException("节点内核启动超时，请检查节点链接");
    }

    private static void setWebViewProxy(final int localPort, boolean bypassOwn) throws Exception {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE))
            throw new IllegalStateException("这台手机的 WebView 不支持 App 内代理，请更新 Android System WebView");
        ProxyConfig.Builder builder = new ProxyConfig.Builder()
                .addProxyRule("http://127.0.0.1:" + localPort)
                .bypassSimpleHostnames();
        // Localhost always direct (local proxy itself / dev servers).
        builder.addBypassRule("localhost");
        builder.addBypassRule("127.0.0.1");
        if (bypassOwn) {
            // Own sites direct (Life Browser toggle; Life forces this
            // off, see applyBlocking). Host patterns per Chromium
            // bypass list syntax (exact host + wildcard subdomain).
            builder.addBypassRule(AppConfig.SERVICE_HOST);
            builder.addBypassRule("*" + AppConfig.SERVICE_DOMAIN_SUFFIX);
        }
        final Object lock = new Object();
        final boolean[] done = {false};
        ProxyController.getInstance().setProxyOverride(builder.build(),
                Executors.newSingleThreadExecutor(), new Runnable() {
                    @Override public void run() {
                        synchronized (lock) { done[0] = true; lock.notifyAll(); }
                    }
                });
        synchronized (lock) {
            long deadline = System.currentTimeMillis() + 5000;
            while (!done[0] && System.currentTimeMillis() < deadline) lock.wait(200);
        }
    }

    private static void clearWebViewProxy() {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) return;
            final Object lock = new Object();
            final boolean[] done = {false};
            ProxyController.getInstance().clearProxyOverride(
                    Executors.newSingleThreadExecutor(), new Runnable() {
                        @Override public void run() {
                            synchronized (lock) { done[0] = true; lock.notifyAll(); }
                        }
                    });
            synchronized (lock) {
                long deadline = System.currentTimeMillis() + 3000;
                while (!done[0] && System.currentTimeMillis() < deadline) lock.wait(200);
            }
        } catch (Exception ignored) {}
    }

    /**
     * Real test through the profile: tunnel to example.com:443.
     * For node profiles, (re)starts the core via apply first, then
     * tunnels through the local inbound. Returns elapsed ms.
     * Must be called off the UI thread. Caller should apply() after
     * saving if the tested profile should stay active.
     */
    public static long testProfile(Context app, Profile p) throws Exception {
        if (TYPE_NODE.equals(p.type)) {
            // Validate parse first with a clear error, then start core.
            NodeLinkParser.parse(p.link);
            synchronized (ProxyManager.class) {
                // Testing replaces the running engine; the WebView
                // override may point at the old engine's port. Clear it
                // first, and ALWAYS restore the saved proxy state after
                // the test (success or failure) so a failed test cannot
                // leave the app pointing at a dead local port.
                clearWebViewProxy();
                stopEngines();
                try {
                    int port = startXray(app, p);
                    activeLocalPort = port;
                    LocalProxyServer probe = new LocalProxyServer(
                            LocalProxyServer.UPSTREAM_HTTP, "127.0.0.1", port, "", "");
                    return probe.testConnect("example.com", 443);
                } finally {
                    try {
                        applyBlocking(app);
                    } catch (Exception restoreFailed) {
                        stopEngines();
                        clearWebViewProxy();
                        Log.w(TAG, "restore after test failed: " + restoreFailed.getMessage());
                    }
                }
            }
        }
        if (p.host == null || p.host.trim().length() == 0 || p.port < 1 || p.port > 65535)
            throw new IllegalStateException("代理地址或端口没填对");
        int upstream = TYPE_SOCKS5.equals(p.type)
                ? LocalProxyServer.UPSTREAM_SOCKS5 : LocalProxyServer.UPSTREAM_HTTP;
        LocalProxyServer probe = new LocalProxyServer(upstream, p.host.trim(), p.port, p.username, p.password);
        return probe.testConnect("example.com", 443);
    }
}
