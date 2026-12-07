package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 照 YinDong-Music-Android 的 LocalAudioProxy：把远程音频注册成本地地址，播放器只连 127.0.0.1。
 * 远程拉流由本类负责，因此 UA/Referer、Range、跨协议跳转都由我们控制，播放器的网络栈不再参与。
 */
final class LocalAudioProxy {
    private static volatile LocalAudioProxy shared;
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private ServerSocket server;
    private int port;
    private volatile boolean running;
    private SSLSocketFactory lenient;

    static LocalAudioProxy get() {
        LocalAudioProxy local = shared;
        if (local == null) {
            synchronized (LocalAudioProxy.class) {
                local = shared;
                if (local == null) { local = new LocalAudioProxy(); shared = local; }
            }
        }
        return local;
    }

    private static final class Session {
        final String url;
        final Map<String, String> headers;
        Session(String url, Map<String, String> headers) { this.url = url; this.headers = headers; }
    }

    synchronized boolean start() {
        if (running) return true;
        try {
            server = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            port = server.getLocalPort();
            running = true;
            Thread thread = new Thread(this::acceptLoop, "tingyu-audio-proxy");
            thread.setDaemon(true);
            thread.start();
            return true;
        } catch (IOException | RuntimeException e) {
            running = false;
            return false;
        }
    }

    synchronized void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        sessions.clear();
        server = null;
        port = 0;
    }

    /** 注册一个远程地址，返回可交给 MediaPlayer 的本地 URL；失败返回 null。 */
    String register(String url, String headersJson) {
        if (url == null || url.isEmpty()) return null;
        if (!start()) return null;
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        sessions.put(id, new Session(url, filterHeaders(headersJson)));
        return "http://127.0.0.1:" + port + "/" + id;
    }

    void unregister(String proxyUrl) {
        if (proxyUrl == null) return;
        try {
            String path = URI.create(proxyUrl).getPath();
            if (path != null) sessions.remove(path.startsWith("/") ? path.substring(1) : path);
        } catch (RuntimeException ignored) {}
    }

    /** 只放行 CDN 真正需要的三个头；脚本给的其余头一律丢弃。 */
    private static Map<String, String> filterHeaders(String headersJson) {
        Map<String, String> out = new HashMap<>();
        if (headersJson == null || headersJson.isEmpty()) return out;
        try {
            org.json.JSONObject sent = new org.json.JSONObject(headersJson);
            for (java.util.Iterator<String> keys = sent.keys(); keys.hasNext(); ) {
                String name = keys.next();
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (!lower.matches("user-agent|referer|origin")) continue;
                String value = sent.optString(name, "");
                if (value.isEmpty() || value.length() > 512) continue;
                if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) continue;
                out.put(name, value);
            }
        } catch (org.json.JSONException ignored) {}
        return out;
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket socket = server == null ? null : server.accept();
                if (socket == null) break;
                socket.setSoTimeout(30000);
                Thread thread = new Thread(() -> handle(socket), "tingyu-audio-conn");
                thread.setDaemon(true);
                thread.start();
            } catch (IOException e) {
                if (running) continue;
                break;
            }
        }
    }

    private void handle(Socket socket) {
        HttpURLConnection connection = null;
        try {
            InputStream input = socket.getInputStream();
            OutputStream output = socket.getOutputStream();
            String requestLine = readLine(input);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String path = parts[1].startsWith("/") ? parts[1].substring(1) : parts[1];

            String range = null;
            while (true) {
                String line = readLine(input);
                if (line == null || line.isEmpty()) break;
                int colon = line.indexOf(':');
                if (colon <= 0) continue;
                String key = line.substring(0, colon).trim();
                if (key.equalsIgnoreCase("Range")) range = line.substring(colon + 1).trim();
            }

            String id = path.split("\\?", 2)[0].split("/", 2)[0];
            Session session = sessions.get(id);
            if (session == null) { sendError(output, 404, "Session not found"); return; }

            URI uri = URI.create(session.url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if (!"https".equals(scheme) && !"http".equals(scheme)) { sendError(output, 400, "Unsupported scheme"); return; }

            connection = (HttpURLConnection) uri.toURL().openConnection();
            if (connection instanceof HttpsURLConnection) ((HttpsURLConnection) connection).setSSLSocketFactory(lenientFactory());
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestMethod("GET".equals(method) || "HEAD".equals(method) ? method : "GET");
            for (Map.Entry<String, String> header : session.headers.entrySet()) connection.setRequestProperty(header.getKey(), header.getValue());
            if (range != null) connection.setRequestProperty("Range", range);

            int status = connection.getResponseCode();
            StringBuilder head = new StringBuilder();
            head.append(status == 206 ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 " + status + " OK\r\n");
            appendHeader(head, "Content-Type", connection.getContentType());
            appendHeader(head, "Content-Length", connection.getHeaderField("Content-Length"));
            appendHeader(head, "Content-Range", connection.getHeaderField("Content-Range"));
            appendHeader(head, "Accept-Ranges", connection.getHeaderField("Accept-Ranges"));
            head.append("Connection: close\r\n\r\n");
            output.write(head.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            output.flush();

            if (!"HEAD".equals(method)) {
                InputStream body = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
                if (body != null) {
                    try {
                        byte[] buffer = new byte[16384];
                        int read;
                        while ((read = body.read(buffer)) != -1) {
                            output.write(buffer, 0, read);
                            output.flush();
                        }
                    } finally { body.close(); }
                }
            }
        } catch (IOException | RuntimeException e) {
            // 播放器会因为 EOF 自行报错，这里只记录不抛出，避免线程泄漏。
        } finally {
            if (connection != null) connection.disconnect();
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private static void appendHeader(StringBuilder head, String name, String value) {
        if (value == null || value.isEmpty()) return;
        if (value.indexOf('\r') >= 0 || value.indexOf('\n') >= 0) return;
        head.append(name).append(": ").append(value).append("\r\n");
    }

    private static void sendError(OutputStream output, int code, String message) {
        try {
            byte[] body = ("{\"error\":\"" + message + "\"}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + code + " Error\r\nContent-Type: application/json\r\nContent-Length: " + body.length + "\r\nConnection: close\r\n\r\n";
            output.write(head.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            output.write(body);
            output.flush();
        } catch (IOException ignored) {}
    }

    private static String readLine(InputStream input) throws IOException {
        StringBuilder line = new StringBuilder();
        while (true) {
            int value = input.read();
            if (value == -1) return line.length() == 0 ? null : line.toString();
            if (value == '\n') return line.toString();
            if (value == '\r') continue;
            if (line.length() > 8192) return line.toString();
            line.append((char) value);
        }
    }

    /**
     * 与参考实现一致：只对音频流放宽证书校验。部分 CDN 的证书链在 Android 上不被信任，
     * 严格校验会让整首歌静默失败；此工厂只用于本代理，不影响任何 API 请求。
     */
    private synchronized SSLSocketFactory lenientFactory() {
        if (lenient != null) return lenient;
        try {
            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                @Override public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, trustAll, new SecureRandom());
            lenient = context.getSocketFactory();
        } catch (Exception e) {
            lenient = (SSLSocketFactory) SSLSocketFactory.getDefault();
        }
        return lenient;
    }
}
