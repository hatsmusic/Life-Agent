package me.lifebrowser.app;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Parses vless:// ss:// trojan:// vmess:// share links into an Xray
 * outbound JSON object. Pure Java (no Android imports) so it can be
 * unit-tested on a desktop JVM. Malformed links throw
 * IllegalArgumentException with a plain-Chinese message; never crashes
 * with an unchecked type the caller does not expect.
 */
public final class NodeLinkParser {

    public static final class Node {
        public String protocol;   // vless / shadowsocks / trojan / vmess
        public String name = "";
        public String host;
        public int port;
        public String outboundJson; // complete Xray outbound object
    }

    private NodeLinkParser() {}

    public static Node parse(String raw) {
        if (raw == null) throw new IllegalArgumentException("节点链接是空的");
        String link = raw.trim();
        if (link.length() == 0) throw new IllegalArgumentException("节点链接是空的");
        String lower = link.toLowerCase();
        try {
            if (lower.startsWith("vless://")) return parseVless(link);
            if (lower.startsWith("ss://")) return parseSs(link);
            if (lower.startsWith("trojan://")) return parseTrojan(link);
            if (lower.startsWith("vmess://")) return parseVmess(link);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("节点链接解析失败，请检查链接是否完整");
        }
        throw new IllegalArgumentException("不支持的链接类型，只支持 vless://、ss://、trojan://、vmess://");
    }

    /**
     * Parse a subscription body into validated node links.
     * Supported: plain-text list (one vless/ss/trojan/vmess link per
     * line) and the common base64-encoded list. Deduped, capped at
     * 200, garbage lines skipped, never crashes. Clash YAML is
     * detected and reported (not parsed yet).
     */
    public static List<String> parseSubscription(String content) {
        List<String> out = new ArrayList<String>();
        if (content == null) return out;
        String body = content.trim();
        if (body.length() == 0) return out;
        collectLinks(body, out);
        if (out.isEmpty()) {
            // Maybe the whole body is one base64 blob.
            String compact = body.replaceAll("\\s+", "");
            try {
                String decoded = new String(b64Decode(compact), "UTF-8");
                collectLinks(decoded, out);
            } catch (Exception ignored) { }
        }
        if (out.isEmpty() && (body.contains("proxies:") || body.contains("proxy-groups:"))) {
            throw new IllegalArgumentException(
                    "这是 Clash 格式的订阅，暂时不支持。请在机场订阅页面选通用/v2ray 订阅链接再粘贴。");
        }
        return out;
    }

    private static void collectLinks(String text, List<String> out) {
        LinkedHashSet<String> seen = new LinkedHashSet<String>(out);
        for (String rawLine : text.split("\\r?\\n")) {
            if (out.size() >= 200) return;
            String line = rawLine.trim();
            String lower = line.toLowerCase();
            if (!(lower.startsWith("vless://") || lower.startsWith("ss://")
                    || lower.startsWith("trojan://") || lower.startsWith("vmess://"))) continue;
            if (seen.contains(line)) continue;
            try { parse(line); } catch (Exception e) { continue; }
            seen.add(line);
            out.add(line);
        }
    }

    // ---------- vless ----------
    private static Node parseVless(String link) {
        Parts p = splitLink(link.substring("vless://".length()));
        if (p.userInfo == null || p.userInfo.length() == 0)
            throw new IllegalArgumentException("vless 链接缺少 UUID");
        Node n = base("vless", p);
        Map<String, String> q = p.query;
        StringBuilder user = new StringBuilder();
        user.append("{\"id\":").append(jstr(urlDecode(p.userInfo)));
        user.append(",\"encryption\":").append(jstr(q.containsKey("encryption") ? q.get("encryption") : "none"));
        String flow = q.get("flow");
        if (flow != null && flow.length() > 0) user.append(",\"flow\":").append(jstr(flow));
        user.append("}");
        String settings = "{\"vnext\":[{\"address\":" + jstr(n.host)
                + ",\"port\":" + n.port + ",\"users\":[" + user + "]}]}";
        n.outboundJson = outbound("vless", settings, streamSettings(q, n.host));
        return n;
    }

    // ---------- trojan ----------
    private static Node parseTrojan(String link) {
        Parts p = splitLink(link.substring("trojan://".length()));
        if (p.userInfo == null || p.userInfo.length() == 0)
            throw new IllegalArgumentException("trojan 链接缺少密码");
        Node n = base("trojan", p);
        Map<String, String> q = p.query;
        if (!q.containsKey("security")) q.put("security", "tls");
        String settings = "{\"servers\":[{\"address\":" + jstr(n.host)
                + ",\"port\":" + n.port
                + ",\"password\":" + jstr(urlDecode(p.userInfo)) + "}]}";
        n.outboundJson = outbound("trojan", settings, streamSettings(q, n.host));
        return n;
    }

    // ---------- shadowsocks ----------
    private static Node parseSs(String link) {
        String body = link.substring("ss://".length());
        String name = "";
        int hash = body.indexOf('#');
        if (hash >= 0) { name = urlDecode(body.substring(hash + 1)); body = body.substring(0, hash); }
        String query = "";
        int qm = body.indexOf('?');
        if (qm >= 0) { query = body.substring(qm + 1); body = body.substring(0, qm); }
        if (query.contains("plugin="))
            throw new IllegalArgumentException("这个 ss 节点带插件（plugin），App 内核暂不支持，请换无插件的节点");
        String method, password, host;
        int port;
        int at = body.lastIndexOf('@');
        if (at >= 0) {
            // SIP002: base64(method:password)@host:port
            String decoded = b64DecodeString(body.substring(0, at));
            int colon = decoded.indexOf(':');
            if (colon < 0) throw new IllegalArgumentException("ss 链接格式不对（缺少加密方式）");
            method = decoded.substring(0, colon);
            password = decoded.substring(colon + 1);
            HostPort hp = parseHostPort(body.substring(at + 1));
            host = hp.host; port = hp.port;
        } else {
            // Legacy: base64(method:password@host:port)
            String decoded = b64DecodeString(body);
            int at2 = decoded.lastIndexOf('@');
            int colon = decoded.indexOf(':');
            if (at2 < 0 || colon < 0 || colon > at2)
                throw new IllegalArgumentException("ss 链接格式不对");
            method = decoded.substring(0, colon);
            password = decoded.substring(colon + 1, at2);
            HostPort hp = parseHostPort(decoded.substring(at2 + 1));
            host = hp.host; port = hp.port;
        }
        Node n = new Node();
        n.protocol = "shadowsocks"; n.name = name; n.host = host; n.port = port;
        String settings = "{\"servers\":[{\"address\":" + jstr(host)
                + ",\"port\":" + port
                + ",\"method\":" + jstr(method)
                + ",\"password\":" + jstr(password) + "}]}";
        n.outboundJson = outbound("shadowsocks", settings, null);
        return n;
    }

    // ---------- vmess ----------
    private static Node parseVmess(String link) {
        String json = b64DecodeString(link.substring("vmess://".length()).trim());
        Map<String, String> m = parseFlatJson(json);
        String add = m.get("add"), id = m.get("id");
        if (add == null || id == null)
            throw new IllegalArgumentException("vmess 链接缺少服务器地址或 UUID");
        Node n = new Node();
        n.protocol = "vmess";
        n.name = m.containsKey("ps") ? m.get("ps") : "";
        n.host = add;
        n.port = parsePort(m.get("port"));
        int aid = 0;
        try { aid = Integer.parseInt(m.containsKey("aid") ? m.get("aid") : "0"); } catch (Exception ignored) {}
        String scy = m.containsKey("scy") && m.get("scy").length() > 0 ? m.get("scy") : "auto";
        String settings = "{\"vnext\":[{\"address\":" + jstr(add)
                + ",\"port\":" + n.port
                + ",\"users\":[{\"id\":" + jstr(id)
                + ",\"alterId\":" + aid
                + ",\"security\":" + jstr(scy) + "}]}]}";
        Map<String, String> q = new HashMap<String, String>();
        q.put("type", m.containsKey("net") ? m.get("net") : "tcp");
        if ("tls".equals(m.get("tls"))) q.put("security", "tls");
        if (m.containsKey("sni")) q.put("sni", m.get("sni"));
        if (m.containsKey("host")) q.put("host", m.get("host"));
        if (m.containsKey("path")) q.put("path", m.get("path"));
        if (m.containsKey("fp")) q.put("fp", m.get("fp"));
        if (m.containsKey("alpn")) q.put("alpn", m.get("alpn"));
        n.outboundJson = outbound("vmess", settings, streamSettings(q, add));
        return n;
    }

    // ---------- shared helpers ----------
    private static Node base(String proto, Parts p) {
        Node n = new Node();
        n.protocol = proto; n.name = p.name; n.host = p.host; n.port = p.port;
        return n;
    }

    private static String outbound(String proto, String settings, String stream) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"tag\":\"proxy\",\"protocol\":").append(jstr(proto));
        sb.append(",\"settings\":").append(settings);
        if (stream != null) sb.append(",\"streamSettings\":").append(stream);
        sb.append("}");
        return sb.toString();
    }

    /** Build Xray streamSettings from share-link query params. */
    static String streamSettings(Map<String, String> q, String host) {
        String net = q.containsKey("type") ? q.get("type") : "tcp";
        if ("raw".equals(net)) net = "tcp";
        String security = q.containsKey("security") ? q.get("security") : "none";
        StringBuilder sb = new StringBuilder();
        sb.append("{\"network\":").append(jstr(net));
        sb.append(",\"security\":").append(jstr(security));
        String sni = q.containsKey("sni") && q.get("sni").length() > 0 ? q.get("sni") : host;
        String fp = q.containsKey("fp") && q.get("fp").length() > 0 ? q.get("fp") : "chrome";
        if ("tls".equals(security)) {
            sb.append(",\"tlsSettings\":{\"serverName\":").append(jstr(sni));
            sb.append(",\"fingerprint\":").append(jstr(fp));
            if ("1".equals(q.get("allowInsecure")) || "true".equals(q.get("allowInsecure")))
                sb.append(",\"allowInsecure\":true");
            if (q.containsKey("alpn") && q.get("alpn").length() > 0) {
                sb.append(",\"alpn\":[");
                String[] parts = q.get("alpn").split(",");
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) sb.append(",");
                    sb.append(jstr(parts[i].trim()));
                }
                sb.append("]");
            }
            sb.append("}");
        } else if ("reality".equals(security)) {
            String pbk = q.get("pbk");
            if (pbk == null || pbk.length() == 0)
                throw new IllegalArgumentException("Reality 节点缺少公钥（pbk），链接不完整");
            sb.append(",\"realitySettings\":{\"serverName\":").append(jstr(sni));
            sb.append(",\"fingerprint\":").append(jstr(fp));
            sb.append(",\"publicKey\":").append(jstr(pbk));
            sb.append(",\"shortId\":").append(jstr(q.containsKey("sid") ? q.get("sid") : ""));
            sb.append(",\"spiderX\":").append(jstr(q.containsKey("spx") ? q.get("spx") : "/"));
            sb.append("}");
        }
        if ("ws".equals(net)) {
            sb.append(",\"wsSettings\":{\"path\":")
              .append(jstr(q.containsKey("path") ? q.get("path") : "/"));
            if (q.containsKey("host") && q.get("host").length() > 0)
                sb.append(",\"headers\":{\"Host\":").append(jstr(q.get("host"))).append("}");
            sb.append("}");
        } else if ("grpc".equals(net)) {
            String svc = q.containsKey("serviceName") ? q.get("serviceName")
                    : (q.containsKey("path") ? q.get("path") : "");
            sb.append(",\"grpcSettings\":{\"serviceName\":").append(jstr(svc)).append("}");
        } else if ("tcp".equals(net) && "http".equals(q.get("headerType"))) {
            sb.append(",\"tcpSettings\":{\"header\":{\"type\":\"http\",\"request\":{\"path\":[")
              .append(jstr(q.containsKey("path") ? q.get("path") : "/"))
              .append("],\"headers\":{\"Host\":[")
              .append(jstr(q.containsKey("host") ? q.get("host") : host))
              .append("]}}}}");
        } else if ("xhttp".equals(net) || "splithttp".equals(net)) {
            sb.append(",\"xhttpSettings\":{\"path\":")
              .append(jstr(q.containsKey("path") ? q.get("path") : "/"));
            if (q.containsKey("host") && q.get("host").length() > 0)
                sb.append(",\"host\":").append(jstr(q.get("host")));
            sb.append("}");
        }
        sb.append("}");
        return sb.toString();
    }

    private static final class Parts {
        String userInfo, host, name = "";
        int port;
        Map<String, String> query = new HashMap<String, String>();
    }

    private static final class HostPort { String host; int port; }

    private static Parts splitLink(String body) {
        Parts p = new Parts();
        int hash = body.indexOf('#');
        if (hash >= 0) { p.name = urlDecode(body.substring(hash + 1)); body = body.substring(0, hash); }
        int qm = body.indexOf('?');
        if (qm >= 0) {
            p.query = parseQuery(body.substring(qm + 1));
            body = body.substring(0, qm);
        }
        int at = body.lastIndexOf('@');
        if (at < 0) throw new IllegalArgumentException("节点链接格式不对（缺少 @）");
        p.userInfo = body.substring(0, at);
        HostPort hp = parseHostPort(body.substring(at + 1));
        p.host = hp.host; p.port = hp.port;
        return p;
    }

    private static HostPort parseHostPort(String s) {
        s = s.trim();
        HostPort hp = new HostPort();
        if (s.startsWith("[")) { // IPv6
            int end = s.indexOf(']');
            if (end < 0) throw new IllegalArgumentException("节点地址格式不对");
            hp.host = s.substring(1, end);
            String rest = s.substring(end + 1);
            if (!rest.startsWith(":")) throw new IllegalArgumentException("节点链接缺少端口");
            hp.port = parsePort(rest.substring(1));
        } else {
            int colon = s.lastIndexOf(':');
            if (colon < 0) throw new IllegalArgumentException("节点链接缺少端口");
            hp.host = urlDecode(s.substring(0, colon));
            hp.port = parsePort(s.substring(colon + 1));
        }
        if (hp.host.length() == 0) throw new IllegalArgumentException("节点链接缺少服务器地址");
        return hp;
    }

    private static int parsePort(String s) {
        if (s == null) throw new IllegalArgumentException("节点链接缺少端口");
        try {
            int p = Integer.parseInt(s.trim());
            if (p < 1 || p > 65535) throw new IllegalArgumentException("端口不对：" + s);
            return p;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("端口不对：" + s);
        }
    }

    static Map<String, String> parseQuery(String qs) {
        Map<String, String> m = new HashMap<String, String>();
        if (qs == null || qs.length() == 0) return m;
        for (String pair : qs.split("&")) {
            int eq = pair.indexOf('=');
            if (eq >= 0) m.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
            else if (pair.length() > 0) m.put(urlDecode(pair), "");
        }
        return m;
    }

    static String urlDecode(String s) {
        if (s == null) return "";
        try { return URLDecoder.decode(s, "UTF-8"); }
        catch (Exception e) { return s; }
    }

    /** JSON string literal with escaping. */
    static String jstr(String s) {
        if (s == null) s = "";
        StringBuilder sb = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    /** Base64 decode supporting standard + URL-safe alphabets, missing padding. */
    static byte[] b64Decode(String s) {
        String t = s.trim().replace('-', '+').replace('_', '/');
        int pad = t.length() % 4;
        if (pad == 2) t += "=="; else if (pad == 3) t += "=";
        else if (pad == 1) throw new IllegalArgumentException("链接里的编码损坏了");
        String alpha = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int buf = 0, bits = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '=') break;
            int v = alpha.indexOf(c);
            if (v < 0) throw new IllegalArgumentException("链接里的编码损坏了");
            buf = (buf << 6) | v; bits += 6;
            if (bits >= 8) { bits -= 8; out.write((buf >> bits) & 0xFF); }
        }
        return out.toByteArray();
    }

    static String b64DecodeString(String s) {
        try { return new String(b64Decode(s), "UTF-8"); }
        catch (UnsupportedEncodingException e) { throw new IllegalArgumentException("链接编码损坏了"); }
    }

    /** Minimal flat JSON object parser (string/number values) for vmess links. */
    static Map<String, String> parseFlatJson(String json) {
        Map<String, String> m = new HashMap<String, String>();
        int i = 0, n = json.length();
        while (i < n) {
            int ks = json.indexOf('"', i);
            if (ks < 0) break;
            int ke = ks + 1;
            StringBuilder key = new StringBuilder();
            while (ke < n && json.charAt(ke) != '"') {
                if (json.charAt(ke) == '\\' && ke + 1 < n) { key.append(json.charAt(ke + 1)); ke += 2; }
                else { key.append(json.charAt(ke)); ke++; }
            }
            int colon = json.indexOf(':', ke);
            if (colon < 0) break;
            int v = colon + 1;
            while (v < n && (json.charAt(v) == ' ' || json.charAt(v) == '\t')) v++;
            String value;
            if (v < n && json.charAt(v) == '"') {
                StringBuilder val = new StringBuilder();
                v++;
                while (v < n && json.charAt(v) != '"') {
                    if (json.charAt(v) == '\\' && v + 1 < n) {
                        char esc = json.charAt(v + 1);
                        if (esc == 'n') val.append('\n');
                        else if (esc == 't') val.append('\t');
                        else if (esc == 'u' && v + 5 < n) {
                            try { val.append((char) Integer.parseInt(json.substring(v + 2, v + 6), 16)); }
                            catch (Exception ignored) {}
                            v += 4;
                        } else val.append(esc);
                        v += 2;
                    } else { val.append(json.charAt(v)); v++; }
                }
                value = val.toString();
                i = v + 1;
            } else {
                int e = v;
                while (e < n && ",}] \t\n\r".indexOf(json.charAt(e)) < 0) e++;
                value = json.substring(v, e);
                i = e;
            }
            m.put(key.toString(), value);
        }
        return m;
    }
}
