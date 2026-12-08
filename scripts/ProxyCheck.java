package app.tingyu.music;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.util.Arrays;

/** 自检：用假音频源验证 LocalAudioProxy 的整段与 Range 转发（不依赖 Android）。 */
public final class ProxyCheck {
    private static final byte[] PAYLOAD = new byte[300_000];
    private static ServerSocket source;

    public static void main(String[] args) throws Exception {
        for (int i = 0; i < PAYLOAD.length; i++) PAYLOAD[i] = (byte) (i * 31 + 7);
        serve();
        int port = source.getLocalPort();

        LocalAudioProxy proxy = LocalAudioProxy.get();
        check(proxy.start(), "proxy starts");
        String url = proxy.register("http://127.0.0.1:" + port + "/audio", null);
        check(url != null && url.startsWith("http://127.0.0.1:"), "register returns loopback url");

        byte[] whole = read(url, null);
        check(whole.length == PAYLOAD.length, "full length " + whole.length);
        check(Arrays.equals(whole, PAYLOAD), "full bytes identical");

        byte[] part = read(url, "bytes=100-199");
        check(part.length == 100, "range length " + part.length);
        check(part[0] == PAYLOAD[100] && part[99] == PAYLOAD[199], "range boundaries");

        byte[] tail = read(url, "bytes=299000-");
        check(tail.length == 1000, "open range length " + tail.length);

        HttpURLConnection missing = (HttpURLConnection) new URL("http://127.0.0.1:" + portOf(url) + "/deadbeef").openConnection();
        check(missing.getResponseCode() == 404, "unknown session 404");

        proxy.unregister(url);
        HttpURLConnection gone = (HttpURLConnection) new URL(url).openConnection();
        check(gone.getResponseCode() == 404, "unregistered session 404");

        String local = proxy.register("file:///test/cache-audio/test.audio", null);
        HttpURLConnection rejected = (HttpURLConnection) new URL(local).openConnection();
        check(rejected.getResponseCode() == 400, "disk cache must not go through the HTTP proxy");
        rejected.disconnect();
        proxy.stop();
        System.out.println("PASS: local audio proxy (full, range, open range, 404, unregister, HTTP-only boundary)");
    }

    private static int portOf(String url) {
        return Integer.parseInt(url.split(":")[2].split("/")[0]);
    }

    private static byte[] read(String url, String range) throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(10000);
        if (range != null) connection.setRequestProperty("Range", range);
        InputStream input = connection.getInputStream();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) out.write(buffer, 0, read);
        input.close();
        return out.toByteArray();
    }

    private static void serve() throws Exception {
        source = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
        Thread thread = new Thread(() -> {
            while (true) {
                try (Socket socket = source.accept()) {
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), "ISO-8859-1"));
                    String line = reader.readLine();
                    String range = null;
                    while ((line = reader.readLine()) != null && !line.isEmpty()) {
                        if (line.toLowerCase(java.util.Locale.ROOT).startsWith("range:")) range = line.substring(6).trim();
                    }
                    OutputStream output = socket.getOutputStream();
                    int start = 0, end = PAYLOAD.length - 1;
                    if (range != null && range.startsWith("bytes=")) {
                        String[] parts = range.substring(6).split("-", -1);
                        start = Integer.parseInt(parts[0]);
                        if (parts.length > 1 && !parts[1].isEmpty()) end = Math.min(end, Integer.parseInt(parts[1]));
                    }
                    int length = end - start + 1;
                    String head = (range != null ? "HTTP/1.1 206 Partial Content\r\n" : "HTTP/1.1 200 OK\r\n")
                        + "Content-Type: audio/mpeg\r\nContent-Length: " + length + "\r\n"
                        + (range != null ? "Content-Range: bytes " + start + "-" + end + "/" + PAYLOAD.length + "\r\n" : "")
                        + "Accept-Ranges: bytes\r\nConnection: close\r\n\r\n";
                    output.write(head.getBytes("ISO-8859-1"));
                    output.write(PAYLOAD, start, length);
                    output.flush();
                } catch (Exception e) {
                    return;
                }
            }
        });
        thread.setDaemon(true);
        thread.start();
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
        System.out.println("ok   " + what);
    }
}
