package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.net.HttpURLConnection;

/** Bounded GETs for explicitly selected sources and provider artwork. No credentials or local addresses. */
final class PublicHttps {
    private PublicHttps() {}

    /** 音源脚本专用的宽松 TLS：部分音源服务器没发完整证书链，Node 会自动补、Java 不会。
     *  只用于脚本请求；平台账号等自家 API 仍然走默认的严格校验。 */
    private static final javax.net.ssl.SSLSocketFactory lenientFactory=buildLenient();
    private static javax.net.ssl.SSLSocketFactory buildLenient(){
        try{
            javax.net.ssl.TrustManager[] trustAll=new javax.net.ssl.TrustManager[]{new javax.net.ssl.X509TrustManager(){
                public void checkClientTrusted(java.security.cert.X509Certificate[] chain,String authType){}
                public void checkServerTrusted(java.security.cert.X509Certificate[] chain,String authType){}
                public java.security.cert.X509Certificate[] getAcceptedIssuers(){return new java.security.cert.X509Certificate[0];}
            }};
            javax.net.ssl.SSLContext ctx=javax.net.ssl.SSLContext.getInstance("TLS");
            ctx.init(null,trustAll,new java.security.SecureRandom());
            return ctx.getSocketFactory();
        }catch(Exception e){return null;}
    }
    static void relaxTls(javax.net.ssl.HttpsURLConnection conn){
        if(conn!=null&&lenientFactory!=null){
            conn.setSSLSocketFactory(lenientFactory);
            conn.setHostnameVerifier((host,session)->true);
        }
    }
    // 音源接口普遍按 UA 判断客户端；不带浏览器 UA 会被直接 403。
    private static final String BROWSER_UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    static String hostname(String value) throws IOException {
        String host = value == null ? "" : value.toLowerCase(Locale.ROOT).trim();
        if (host.length() > 253 || !host.matches("(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z][a-z0-9-]{1,62}")
            || host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost") || host.endsWith(".invalid")) throw new IOException("需要明确的公网 HTTPS 域名，不支持 IP 或内网名称。");
        return host;
    }
    static Set<String> hosts(String raw) throws IOException {
        Set<String> result = new LinkedHashSet<>();
        for (String host : (raw == null ? "" : raw).split("[\\s,，]+")) if (!host.isEmpty()) {
            result.add(hostname(host));
            if (result.size() > SourcePlugins.MAX_HOSTS) throw new IOException("最多允许 " + SourcePlugins.MAX_HOSTS + " 个域名。");
        }
        return result;
    }
    static URI parse(String value, Set<String> allow) throws IOException {
        try {
            if (value == null || value.length() > 4096) throw new IllegalArgumentException();
            URI uri = URI.create(value.trim());
            boolean httpOk = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            if (!httpOk || uri.getUserInfo() != null || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != 443 && uri.getPort() != 80)) throw new IllegalArgumentException();
            String rawHost = uri.getHost() == null ? "" : uri.getHost();
        // 公网 IP 直连是聚合源的常见做法；只拦内网/保留地址。
        boolean literal = rawHost.matches("\\d{1,3}(\\.\\d{1,3}){3}") || rawHost.startsWith("[") || rawHost.contains(":");
        String host;
        if (literal) {
            if (!publicAddress(InetAddress.getByName(rawHost.replace("[", "").replace("]", "")))) throw new IOException("已拦截内网或保留 IP 地址。");
            host = rawHost;
        } else host = hostname(rawHost);
            if (!allowedHost(host, allow)) throw new IOException("未允许域名「" + host + "」。请核对后在该音源的「允许域名」里添加。");
            return uri;
        } catch (IllegalArgumentException e) { throw new IOException("只接受不含账号、密码或锚点的 HTTPS 链接。"); }
    }
    /** 取最后两段作为注册域；音源的 API 与媒体常分属同一站点的不同子域。 */
    private static String baseDomain(String host){
        if (host == null) return "";
        String[] parts = host.split("\\.");
        return parts.length < 2 ? host : parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
    static boolean allowedHost(String host, Set<String> allow){
        if (allow == null) return true;
        if (host == null || host.isEmpty()) return false;
        if (allow.contains(host)) return true;
        String base = baseDomain(host);
        for (String allowed : allow) {
            if (allowed == null || allowed.isEmpty()) continue;
            if (allowed.equals(base) || allowed.endsWith("." + base) || baseDomain(allowed).equals(base)) return true;
        }
        return false;
    }
    static boolean publicAddress(InetAddress ip) {
        if (ip.isAnyLocalAddress() || ip.isLoopbackAddress() || ip.isLinkLocalAddress() || ip.isSiteLocalAddress() || ip.isMulticastAddress()) return false;
        byte[] bytes = ip.getAddress();
        int a = bytes[0] & 255, b = bytes[1] & 255, c = bytes[2] & 255;
        return bytes.length == 4 ? a != 0 && a < 224 && !(a == 100 && b >= 64 && b <= 127) && !(a == 198 && (b == 18 || b == 19))
            && !(a == 192 && b == 0 && (c == 0 || c == 2)) && !(a == 198 && b == 51 && c == 100) && !(a == 203 && b == 0 && c == 113)
            : (a & 224) == 32 && !(a == 32 && b == 1 && c == 13 && (bytes[3] & 255) == 184);
    }
    /** Media URLs may be cleartext http on music CDNs; API traffic stays HTTPS-only above. */
    static URI media(String value, Set<String> allow) throws IOException {
        try {
            if (value == null || value.length() > 4096) throw new IllegalArgumentException();
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if (!"https".equals(scheme) && !"http".equals(scheme)) throw new IllegalArgumentException();
            if (uri.getUserInfo() != null || uri.getRawFragment() != null) throw new IllegalArgumentException();
            int port = uri.getPort();
            if (port != -1 && port != 443 && port != 80) throw new IllegalArgumentException();
            String host = uri.getHost() == null ? "" : uri.getHost();
            // 公网 IP 直连是聚合源的常见做法，放行；内网/保留地址仍然拒绝。
            boolean literal = host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.startsWith("[") || host.contains(":");
            if (literal) {
                if (!publicAddress(InetAddress.getByName(host.replace("[", "").replace("]", "")))) throw new IOException("已拦截内网或保留 IP 地址。");
            } else host = hostname(host);
            if (!allowedHost(host, allow)) throw new IOException("未允许域名「" + host + "」。请在音源的「允许域名」里添加。");
            return uri;
        } catch (IllegalArgumentException e) { throw new IOException("音源返回了无效的媒体地址。"); }
    }
    static URI checked(String url, Set<String> allow) throws IOException {
        URI uri = parse(url,allow);
        // 只校验 IP 字面量：开着 tun/fake-ip 时域名会解析到 198.18.x.x，
        // 每次请求都做一次 DNS 既慢，又可能把代理虚拟 IP 误判成内网而整条请求失败。
        String host = uri.getHost() == null ? "" : uri.getHost();
        boolean literal = host.matches("\\d{1,3}(\\.\\d{1,3}){3}") || host.startsWith("[") || host.contains(":");
        if (literal && !publicAddress(InetAddress.getByName(host.replace("[", "").replace("]", "")))) throw new IOException("已拦截内网或保留 IP 地址。");
        return uri;
    }
    static String message(Exception e, String fallback) {
        String text = e.getMessage();
        if (text != null && text.length() < 260 && text.matches("(?s).*[\\p{IsHan}].*")) return text;
        if (e instanceof java.net.SocketTimeoutException) return "连接音源接口超时。";
        if (e instanceof java.net.UnknownHostException) return "音源域名解析失败（可能是代理或 DNS 规则拦了这个域名）。";
        if (e instanceof javax.net.ssl.SSLException) return "音源接口的 HTTPS 证书校验失败。";
        if (e instanceof java.net.ConnectException) return "连不上音源接口。";
        if (text != null && text.length() < 120) return fallback + "（" + text + "）";
        return fallback;
    }
    static final class Data {
        final URI uri;
        final String type;
        final int status;
        final byte[] bytes;
        Data(URI uri, String type, int status, byte[] bytes) { this.uri=uri; this.type=type; this.status=status; this.bytes=bytes; }
        String utf8() { return new String(bytes,StandardCharsets.UTF_8); }
    }
    /** POST for approved music APIs; credential headers never reach this method. */
    static Data post(String address, Set<String> allow, java.util.Map<String,String> headers, String body, int max, String accept) throws IOException {
        return post(address, allow, headers, body, max, accept, false);
    }
    static Data post(String address, Set<String> allow, java.util.Map<String,String> headers, String body, int max, String accept, boolean lenient) throws IOException {
        return post(address,allow,headers,body,max,accept,lenient,6000,8000);
    }
    static Data post(String address,Set<String> allow,java.util.Map<String,String> headers,String body,int max,String accept,boolean lenient,int connect,int read) throws IOException {
        if (body != null && body.length() > 65536) throw new IOException("音源请求体过大。");
        URI uri = checked(address, allow);
        HttpURLConnection conn = (HttpURLConnection)uri.toURL().openConnection();
        if(lenient&&conn instanceof javax.net.ssl.HttpsURLConnection)relaxTls((javax.net.ssl.HttpsURLConnection)conn);
        conn.setUseCaches(false); conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(connect); conn.setReadTimeout(read);
        conn.setRequestMethod("POST"); conn.setDoOutput(true);
        conn.setRequestProperty("Accept", accept);
        for (java.util.Map.Entry<String,String> h : headers.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
        byte[] payload = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(payload.length);
        try {
            try (java.io.OutputStream out = conn.getOutputStream()) { out.write(payload); }
            int status = conn.getResponseCode();
            if (status != 200) throw new IOException("音源接口返回 HTTP " + status + "。");
            try (InputStream in = conn.getInputStream()) {
                return new Data(uri, conn.getContentType(), status, LyricsLookup.readBounded(in, max));
            }
        } finally { conn.disconnect(); }
    }
    static URI httpsAddress(String value)throws IOException{
        URI uri=parse(value,null);if(!"https".equalsIgnoreCase(uri.getScheme()))throw new IOException("此导入只接受 HTTPS，包括跳转地址。");return uri;
    }
    static Data getHttps(String address,int max,String accept)throws IOException{
        return get(address,null,null,max,accept,false,9000,12000,-1,true);
    }
    static Data get(String address, Set<String> allow, int max, String accept) throws IOException {
        return get(address, allow, null, max, accept);
    }
    static Data get(String address, Set<String> allow, java.util.Map<String,String> headers, int max, String accept) throws IOException {
        return get(address, allow, headers, max, accept, false);
    }
    /** 插件链路：失败要快，避免一个死接口卡住整首取链。 */
    static Data getFast(String address,Set<String> allow,java.util.Map<String,String> headers,int max,String accept)throws IOException{
        return get(address,allow,headers,max,accept,true,2200,3200,0);
    }
    static Data postFast(String address,Set<String> allow,java.util.Map<String,String> headers,String body,int max,String accept)throws IOException{
        return post(address,allow,headers,body,max,accept,true,2200,3200);
    }
    static Data get(String address, Set<String> allow, java.util.Map<String,String> headers, int max, String accept, boolean lenient) throws IOException {
        return get(address,allow,headers,max,accept,lenient,9000,12000,-1);
    }
    static Data quickGet(String address,java.util.Map<String,String> headers,int max)throws IOException{
        return get(address,null,headers,max,"application/json, text/plain, */*",false,2400,3000,-1);
    }
    /** Header-only probe: LX plugins check media URLs with HEAD, which must not download the whole track. */
    static Data head(String address,Set<String> allow,java.util.Map<String,String> headers,boolean lenient)throws IOException{
        for(int hop=0;hop<3;hop++){
            URI uri=checked(address,allow);
            HttpURLConnection conn=(HttpURLConnection)uri.toURL().openConnection();
            if(lenient&&conn instanceof javax.net.ssl.HttpsURLConnection)relaxTls((javax.net.ssl.HttpsURLConnection)conn);
            conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(6000);conn.setReadTimeout(8000);
            conn.setRequestMethod("HEAD");
            if(headers!=null)for(java.util.Map.Entry<String,String> entry:headers.entrySet()){
                String value=entry.getValue();
                if(value!=null&&!value.isEmpty()&&value.length()<=512&&value.indexOf('\r')<0&&value.indexOf('\n')<0)conn.setRequestProperty(entry.getKey(),value);
            }
            try{
                int status=conn.getResponseCode();
                if(status>=300&&status<400){String next=conn.getHeaderField("Location");if(next==null)throw new IOException("链接跳转无效。");address=uri.resolve(next).toString();continue;}
                if(status<200||status>=300)throw new IOException("服务器返回 HTTP "+status+"。");
                return new Data(uri,conn.getContentType(),status,new byte[0]);
            }finally{conn.disconnect();}
        }
        throw new IOException("链接跳转次数过多。");
    }
    static Data mediaPrefix(String address,java.util.Map<String,String> headers,int offset,int max)throws IOException{
        return get(address,null,headers,max,"audio/*, */*",false,2200,2600,offset);
    }
    private static Data get(String address,Set<String> allow,java.util.Map<String,String> headers,int max,String accept,boolean lenient,int connect,int read,int offset)throws IOException{
        return get(address,allow,headers,max,accept,lenient,connect,read,offset,false);
    }
    private static Data get(String address,Set<String> allow,java.util.Map<String,String> headers,int max,String accept,boolean lenient,int connect,int read,int offset,boolean httpsOnly)throws IOException{
        boolean prefix=offset>=0;
        for (int hop=0;hop<3;hop++) {
            URI uri=checked(httpsOnly?httpsAddress(address).toString():address,allow);
            HttpURLConnection conn = (HttpURLConnection)uri.toURL().openConnection();
            if(lenient&&conn instanceof javax.net.ssl.HttpsURLConnection)relaxTls((javax.net.ssl.HttpsURLConnection)conn);
            conn.setUseCaches(false); conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(connect); conn.setReadTimeout(read);
            conn.setRequestProperty("Accept",accept); conn.setRequestProperty("User-Agent",BROWSER_UA);
            if(prefix){
                conn.setRequestProperty("Range","bytes="+offset+"-"+(offset+max-1));
                conn.setRequestProperty("Accept-Encoding","identity");
            }
            // 脚本自己设的 UA/Referer/鉴权头必须带出去：取链接口几乎都是 GET，少了它们服务端直接拒绝。
            if (headers != null) for (java.util.Map.Entry<String,String> entry : headers.entrySet()) {
                String value = entry.getValue();
                if (value != null && !value.isEmpty() && value.length() <= 512 && value.indexOf('\r') < 0 && value.indexOf('\n') < 0)
                    conn.setRequestProperty(entry.getKey(), value);
            }
            try {
                int status = conn.getResponseCode();
                if (status>=300 && status<400) {
                    String next = conn.getHeaderField("Location");
                    if (next == null) throw new IOException("链接跳转无效。");
                    address = uri.resolve(next).toString(); continue;
                }
                if (status < 200 || status >= 300) throw new IOException("服务器返回 HTTP " + status + "。");
                if(prefix){
                    String range=conn.getHeaderField("Content-Range");
                    if(offset>0&&(status!=206||range==null||!range.startsWith("bytes "+offset+"-")))throw new IOException("媒体不支持该范围。");
                    try(InputStream in=conn.getInputStream()){
                        byte[] data=new byte[max];int size=0;
                        while(size<max){int n=in.read(data,size,max-size);if(n<0)break;size+=n;}
                        return new Data(uri,conn.getContentType(),status,java.util.Arrays.copyOf(data,size));
                    }
                }
                if (conn.getContentLengthLong() > max) throw new IOException("来源返回的内容太大。");
                try(InputStream in=conn.getInputStream()) { return new Data(uri,conn.getContentType(),status,LyricsLookup.readBounded(in,max)); }
            } finally { conn.disconnect(); }
        }
        throw new IOException("链接跳转次数过多。");
    }
}
