package app.tingyu.music;

/** 自检：真实音源脚本里声明的 API 域名必须全部被 declaredHosts 提取到。 */
public final class HostCheck {
    public static void main(String[] args) throws Exception {
        String code = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(args[0])), java.nio.charset.StandardCharsets.UTF_8);
        java.util.Set<String> hosts = SourcePlugins.declaredHosts(code);
        System.out.println("extracted(" + hosts.size() + "): " + hosts);
        String[] required = {"yy1.zddyr.top", "zrcdy.dpdns.org", "yy.zddyr.top", "music-api.gdstudio.xyz", "api.chksz.com"};
        java.util.List<String> missing = new java.util.ArrayList<>();
        for (String host : required) if (!hosts.contains(host)) missing.add(host);
        if (!missing.isEmpty()) throw new AssertionError("missing declared hosts: " + missing);
        if (hosts.size() > SourcePlugins.MAX_HOSTS) throw new AssertionError("host cap exceeded: " + hosts.size());
        System.out.println("PASS: declared hosts cover the script API domains");
    }
}
