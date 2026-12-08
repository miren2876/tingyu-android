package app.tingyu.music;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** 诊断日志：只在内存里保留最近 400 行，用于把音源问题发回来定位。不记录凭据。 */
final class Diagnostics {
    private static final int MAX = 1200;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat TS = new SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT);

    private Diagnostics() {}

    static synchronized void log(String area, String message) {
        String body = message == null ? "" : message;
        if (body.length() > 400) body = body.substring(0, 400) + "…";
        String line = TS.format(new Date()) + " [" + area + "] " + body;
        LINES.addLast(line);
        while (LINES.size() > MAX) LINES.removeFirst();
    }

    static synchronized String dump() {
        StringBuilder out = new StringBuilder();
        for (String line : LINES) out.append(line).append('\n');
        return out.toString();
    }

    static synchronized void clear() { LINES.clear(); }

    /** 打日志用的 URL：去掉查询串和 userinfo，避免把 token 带进日志。 */
    static String safeUrl(String url) {
        if (url == null) return "";
        try {
            java.net.URI uri = java.net.URI.create(url);
            String host = uri.getHost() == null ? "" : uri.getHost();
            String path = uri.getPath() == null ? "" : uri.getPath();
            return (uri.getScheme() == null ? "https" : uri.getScheme()) + "://" + host + path;
        } catch (IllegalArgumentException e) {
            int cut = url.indexOf('?');
            return cut > 0 ? url.substring(0, cut) : url;
        }
    }
}
