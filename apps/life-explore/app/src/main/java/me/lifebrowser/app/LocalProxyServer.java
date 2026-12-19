package me.lifebrowser.app;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tiny local HTTP proxy (127.0.0.1 only) that forwards through an
 * upstream HTTP or SOCKS5 proxy, handling upstream authentication
 * locally. WebView is pointed at this local proxy via AndroidX
 * ProxyController, so upstream credentials never go into a proxy URL.
 * Pure Java (no Android imports): desktop-testable.
 */
public final class LocalProxyServer {

    public static final int UPSTREAM_HTTP = 1;
    public static final int UPSTREAM_SOCKS5 = 2;

    private final int upstreamType;
    private final String upstreamHost;
    private final int upstreamPort;
    private final String username;
    private final String password;

    private ServerSocket server;
    private ExecutorService pool;
    private volatile boolean running = false;
    private int localPort = -1;

    public LocalProxyServer(int upstreamType, String host, int port, String user, String pass) {
        this.upstreamType = upstreamType;
        this.upstreamHost = host;
        this.upstreamPort = port;
        this.username = user == null ? "" : user;
        this.password = pass == null ? "" : pass;
    }

    public synchronized int start() throws IOException {
        if (running) return localPort;
        server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        localPort = server.getLocalPort();
        pool = Executors.newCachedThreadPool();
        running = true;
        Thread accept = new Thread(new Runnable() {
            @Override public void run() {
                while (running) {
                    try {
                        final Socket client = server.accept();
                        pool.execute(new Runnable() {
                            @Override public void run() { handle(client); }
                        });
                    } catch (IOException e) {
                        if (running) { /* transient accept error: keep serving */ }
                    }
                }
            }
        }, "local-proxy-accept");
        accept.setDaemon(true);
        accept.start();
        return localPort;
    }

    public synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        if (pool != null) pool.shutdownNow();
        server = null; pool = null; localPort = -1;
    }

    public int getLocalPort() { return localPort; }
    public boolean isRunning() { return running; }

    private void handle(Socket client) {
        Socket upstream = null;
        try {
            client.setSoTimeout(30000);
            BufferedInputStream in = new BufferedInputStream(client.getInputStream());
            String head = readHead(in);
            if (head == null) { client.close(); return; }
            String firstLine = head.split("\r\n")[0];
            String[] parts = firstLine.split(" ");
            if (parts.length < 2) { client.close(); return; }
            String method = parts[0];
            String target = parts[1];

            if ("CONNECT".equalsIgnoreCase(method)) {
                HostPort hp = parseHostPort(target, 443);
                upstream = connectUpstream(hp.host, hp.port);
                OutputStream cout = client.getOutputStream();
                cout.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes("UTF-8"));
                cout.flush();
                pipeBoth(client, in, upstream);
            } else {
                // Plain HTTP: target is absolute URI (proxy form) or path.
                String host; int port; String path;
                if (target.startsWith("http://") || target.startsWith("https://")) {
                    String rest = target.substring(target.indexOf("://") + 3);
                    int slash = rest.indexOf('/');
                    String authority = slash >= 0 ? rest.substring(0, slash) : rest;
                    path = slash >= 0 ? rest.substring(slash) : "/";
                    HostPort hp = parseHostPort(authority, target.startsWith("https://") ? 443 : 80);
                    host = hp.host; port = hp.port;
                } else {
                    String hostHeader = headerValue(head, "Host");
                    if (hostHeader == null) { client.close(); return; }
                    HostPort hp = parseHostPort(hostHeader.trim(), 80);
                    host = hp.host; port = hp.port; path = target;
                }
                if (upstreamType == UPSTREAM_HTTP) {
                    upstream = new Socket(upstreamHost, upstreamPort);
                    upstream.setSoTimeout(30000);
                    OutputStream uout = upstream.getOutputStream();
                    // Forward request in absolute form + proxy auth.
                    StringBuilder req = new StringBuilder();
                    String abs = "http://" + host + (port == 80 ? "" : ":" + port) + path;
                    req.append(method).append(' ').append(abs).append(" HTTP/1.1\r\n");
                    appendForwardHeaders(req, head);
                    if (username.length() > 0)
                        req.append("Proxy-Authorization: Basic ")
                           .append(base64(username + ":" + password)).append("\r\n");
                    req.append("\r\n");
                    uout.write(req.toString().getBytes("UTF-8"));
                    uout.flush();
                } else {
                    upstream = connectUpstream(host, port);
                    OutputStream uout = upstream.getOutputStream();
                    StringBuilder req = new StringBuilder();
                    req.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
                    appendForwardHeaders(req, head);
                    req.append("\r\n");
                    uout.write(req.toString().getBytes("UTF-8"));
                    uout.flush();
                }
                pipeBoth(client, in, upstream);
            }
        } catch (Exception e) {
            try {
                OutputStream cout = client.getOutputStream();
                cout.write(("HTTP/1.1 502 Bad Gateway\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n"
                        + "代理连接失败：" + safeMsg(e)).getBytes("UTF-8"));
                cout.flush();
            } catch (Exception ignored) {}
        } finally {
            try { client.close(); } catch (Exception ignored) {}
            try { if (upstream != null) upstream.close(); } catch (Exception ignored) {}
        }
    }

    private void appendForwardHeaders(StringBuilder req, String head) {
        String[] lines = head.split("\r\n");
        for (int i = 1; i < lines.length; i++) {
            String l = lines[i];
            String low = l.toLowerCase();
            if (low.startsWith("proxy-connection:") || low.startsWith("proxy-authorization:")
                    || low.startsWith("connection:")) continue;
            if (l.length() > 0) req.append(l).append("\r\n");
        }
        req.append("Connection: close\r\n");
    }

    /** Open a tunnel to host:port through the upstream proxy. */
    Socket connectUpstream(String host, int port) throws IOException {
        if (upstreamType == UPSTREAM_HTTP) {
            Socket s = new Socket(upstreamHost, upstreamPort);
            s.setSoTimeout(15000);
            OutputStream out = s.getOutputStream();
            StringBuilder req = new StringBuilder();
            req.append("CONNECT ").append(host).append(':').append(port).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append(':').append(port).append("\r\n");
            if (username.length() > 0)
                req.append("Proxy-Authorization: Basic ")
                   .append(base64(username + ":" + password)).append("\r\n");
            req.append("\r\n");
            out.write(req.toString().getBytes("UTF-8"));
            out.flush();
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            String respHead = readHead(in);
            if (respHead == null || !respHead.startsWith("HTTP/1.1 200")
                    && !respHead.startsWith("HTTP/1.0 200")) {
                try { s.close(); } catch (Exception ignored) {}
                throw new IOException("HTTP 代理拒绝连接（"
                        + (respHead == null ? "无响应" : respHead.split("\r\n")[0]) + "）");
            }
            // Any bytes buffered past the head belong to the tunnel; wrap.
            return new PrefixedSocket(s, drainBuffered(in));
        } else {
            return socks5Connect(upstreamHost, upstreamPort, username, password, host, port);
        }
    }

    /** SOCKS5 CONNECT with optional username/password auth (RFC 1928/1929). */
    public static Socket socks5Connect(String proxyHost, int proxyPort,
                                       String user, String pass,
                                       String host, int port) throws IOException {
        Socket s = new Socket(proxyHost, proxyPort);
        s.setSoTimeout(15000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        boolean hasAuth = user != null && user.length() > 0;
        if (hasAuth) out.write(new byte[]{0x05, 0x02, 0x00, 0x02});
        else out.write(new byte[]{0x05, 0x01, 0x00});
        out.flush();
        int ver = in.read(); int method = in.read();
        if (ver != 0x05 || method == 0xFF) {
            try { s.close(); } catch (Exception ignored) {}
            throw new IOException("SOCKS5 代理握手失败");
        }
        if (method == 0x02) {
            byte[] u = user.getBytes("UTF-8");
            byte[] p = (pass == null ? "" : pass).getBytes("UTF-8");
            ByteArrayOutputStream auth = new ByteArrayOutputStream();
            auth.write(0x01); auth.write(u.length); auth.write(u);
            auth.write(p.length); auth.write(p);
            out.write(auth.toByteArray()); out.flush();
            int aver = in.read(); int status = in.read();
            if (aver != 0x01 || status != 0x00) {
                try { s.close(); } catch (Exception ignored) {}
                throw new IOException("SOCKS5 代理账号密码不对");
            }
        }
        ByteArrayOutputStream req = new ByteArrayOutputStream();
        req.write(0x05); req.write(0x01); req.write(0x00);
        byte[] ip = ipv4Bytes(host);
        if (ip != null) {
            req.write(0x01); req.write(ip);
        } else {
            byte[] h = host.getBytes("UTF-8");
            if (h.length > 255) throw new IOException("域名太长");
            req.write(0x03); req.write(h.length); req.write(h);
        }
        req.write((port >> 8) & 0xFF); req.write(port & 0xFF);
        out.write(req.toByteArray()); out.flush();
        int rver = in.read(); int rep = in.read();
        in.read(); // RSV
        int atyp = in.read();
        if (rver != 0x05 || rep != 0x00) {
            try { s.close(); } catch (Exception ignored) {}
            throw new IOException("SOCKS5 代理连接目标失败（代码 " + rep + "）");
        }
        // Skip bound address + port.
        if (atyp == 0x01) skipFully(in, 4);
        else if (atyp == 0x03) { int len = in.read(); skipFully(in, len); }
        else if (atyp == 0x04) skipFully(in, 16);
        skipFully(in, 2);
        return s;
    }

    /** Test: tunnel to host:port through upstream, return elapsed ms. */
    public long testConnect(String host, int port) throws IOException {
        long t0 = System.currentTimeMillis();
        Socket s = connectUpstream(host, port);
        try { s.close(); } catch (Exception ignored) {}
        return System.currentTimeMillis() - t0;
    }

    // ---------- plumbing ----------
    private void pipeBoth(final Socket client, final InputStream clientIn, final Socket upstream) {
        final InputStream upIn;
        try { upIn = upstream.getInputStream(); }
        catch (IOException e) { return; }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { copy(upIn, client.getOutputStream()); } catch (Exception ignored) {}
                // Downstream ended: close both ends so the upstream
                // copy cannot block forever waiting for more request
                // bytes (plain-HTTP deadlock).
                try { client.shutdownOutput(); } catch (Exception ignored) {}
                try { client.close(); } catch (Exception ignored) {}
                try { upstream.close(); } catch (Exception ignored) {}
            }
        }, "local-proxy-down");
        t.setDaemon(true);
        t.start();
        try { copy(clientIn, upstream.getOutputStream()); } catch (Exception ignored) {}
        try { upstream.shutdownOutput(); } catch (Exception ignored) {}
        try { t.join(5000); } catch (Exception ignored) {}
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
            out.flush();
        }
    }

    static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0; // count of \r\n\r\n matched
        int b;
        while ((b = in.read()) >= 0) {
            out.write(b);
            if (out.size() > 65536) throw new IOException("请求头太大");
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') {
                state++;
                if (state == 4) break;
            } else state = (b == '\r') ? 1 : 0;
        }
        if (out.size() == 0) return null;
        return new String(out.toByteArray(), "UTF-8");
    }

    private static byte[] drainBuffered(BufferedInputStream in) throws IOException {
        int avail = in.available();
        if (avail <= 0) return new byte[0];
        byte[] buf = new byte[avail];
        int read = 0;
        while (read < avail) {
            int n = in.read(buf, read, avail - read);
            if (n < 0) break;
            read += n;
        }
        if (read == avail) return buf;
        byte[] trimmed = new byte[read];
        System.arraycopy(buf, 0, trimmed, 0, read);
        return trimmed;
    }

    /** Socket wrapper replaying bytes already buffered past the CONNECT head. */
    private static final class PrefixedSocket extends Socket {
        private final Socket delegate;
        private final InputStream in;
        PrefixedSocket(Socket delegate, final byte[] prefix) throws IOException {
            this.delegate = delegate;
            final InputStream raw = delegate.getInputStream();
            this.in = new InputStream() {
                private int pos = 0;
                @Override public int read() throws IOException {
                    if (pos < prefix.length) return prefix[pos++] & 0xFF;
                    return raw.read();
                }
                @Override public int read(byte[] b, int off, int len) throws IOException {
                    if (pos < prefix.length) {
                        int n = Math.min(len, prefix.length - pos);
                        System.arraycopy(prefix, pos, b, off, n);
                        pos += n;
                        return n;
                    }
                    return raw.read(b, off, len);
                }
            };
        }
        @Override public InputStream getInputStream() { return in; }
        @Override public OutputStream getOutputStream() throws IOException { return delegate.getOutputStream(); }
        @Override public void close() throws IOException { delegate.close(); }
        @Override public void shutdownOutput() throws IOException { delegate.shutdownOutput(); }
        @Override public void setSoTimeout(int t) throws java.net.SocketException { delegate.setSoTimeout(t); }
    }

    static final class HostPort { String host; int port; }

    static HostPort parseHostPort(String s, int defaultPort) {
        HostPort hp = new HostPort();
        s = s.trim();
        if (s.startsWith("[")) {
            int end = s.indexOf(']');
            hp.host = s.substring(1, end);
            String rest = s.substring(end + 1);
            hp.port = rest.startsWith(":") ? Integer.parseInt(rest.substring(1)) : defaultPort;
        } else {
            int colon = s.lastIndexOf(':');
            if (colon >= 0) {
                hp.host = s.substring(0, colon);
                hp.port = Integer.parseInt(s.substring(colon + 1));
            } else {
                hp.host = s; hp.port = defaultPort;
            }
        }
        return hp;
    }

    private static String headerValue(String head, String name) {
        for (String line : head.split("\r\n")) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase(name))
                return line.substring(colon + 1);
        }
        return null;
    }

    private static byte[] ipv4Bytes(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) return null;
        byte[] ip = new byte[4];
        for (int i = 0; i < 4; i++) {
            try {
                int v = Integer.parseInt(parts[i]);
                if (v < 0 || v > 255) return null;
                ip[i] = (byte) v;
            } catch (NumberFormatException e) { return null; }
        }
        return ip;
    }

    private static void skipFully(InputStream in, int n) throws IOException {
        int skipped = 0;
        while (skipped < n) {
            long s = in.skip(n - skipped);
            if (s <= 0) {
                if (in.read() < 0) throw new IOException("SOCKS5 响应不完整");
                skipped++;
            } else skipped += (int) s;
        }
    }

    static String base64(String s) {
        try {
            byte[] data = s.getBytes("UTF-8");
            String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < data.length; i += 3) {
                int b0 = data[i] & 0xFF;
                int b1 = i + 1 < data.length ? data[i + 1] & 0xFF : 0;
                int b2 = i + 2 < data.length ? data[i + 2] & 0xFF : 0;
                sb.append(alpha.charAt(b0 >> 2));
                sb.append(alpha.charAt(((b0 & 3) << 4) | (b1 >> 4)));
                sb.append(i + 1 < data.length ? alpha.charAt(((b1 & 15) << 2) | (b2 >> 6)) : '=');
                sb.append(i + 2 < data.length ? alpha.charAt(b2 & 63) : '=');
            }
            return sb.toString();
        } catch (Exception e) { return ""; }
    }

    private static String safeMsg(Exception e) {
        String m = e.getMessage();
        return m == null ? e.getClass().getSimpleName() : m;
    }
}
