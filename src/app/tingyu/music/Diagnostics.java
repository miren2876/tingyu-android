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

    private static final java.util.regex.Pattern EXPORTABLE=java.util.regex.Pattern.compile(
        "[0-9:.]{12} (?:\\[boot\\] 启动自检 版本=[0-9.]{1,20} build=[0-9.\\-]{1,32} 缓存上限=[0-9]{1,10}MB"
        +"|\\[perf\\] [a-z_]{1,65}_ms=[0-9]{1,14}"
        +"|\\[queue\\] 追加 [0-9]{1,3} 首，现在 [0-9]{1,3}"
        +"|\\[play\\] (?:service LOAD|media player error what=-?[0-9]{1,10} extra=-?[0-9]{1,10} kind=(?:file|media|url|demo|cached|script|audius|netease|qq|qishui|kugou|kuwo|migu)))");
    static synchronized String shareableDump(){
        if(LINES.isEmpty())return "还没有诊断记录。";
        StringBuilder out=new StringBuilder("听屿诊断摘要（不含账号、链接或文件路径）\n");
        int omitted=0;
        for(String line:LINES){if(EXPORTABLE.matcher(line).matches())out.append(line).append('\n');else omitted++;}
        if(omitted>0)out.append("另有 ").append(omitted).append(" 条非公开诊断已省略。\n");return out.toString();
    }

    static synchronized String fullDump(){
        if(LINES.isEmpty())return "还没有诊断记录。";
        StringBuilder out=new StringBuilder("听屿完整诊断日志（脚本错误、域名、播放计划；不含账号凭据）\n");
        for(String line:LINES)out.append(line).append('\n');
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
