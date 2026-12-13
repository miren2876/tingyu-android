package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Reads version declarations as text. A check never runs the downloaded script. */
final class SourceVersions {
    static final int MAX_SCRIPT=4*1024*1024;
    private static final Pattern VERSION=Pattern.compile("^v?(\\d{1,8}(?:\\.\\d{1,8}){0,3})(?:-([0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*))?(?:\\+[0-9A-Za-z.-]+)?$");
    private static final Pattern EXPORT_VERSION=Pattern.compile("(?:[,{;]|^)\\s*['\"]?version['\"]?\\s*:\\s*(['\"])([^'\"\\r\\n]{1,32})\\1");
    private SourceVersions(){}
    static URI url(String value)throws IOException{
        URI u=PublicHttps.parse(value,null);
        if(!"https".equalsIgnoreCase(u.getScheme())||u.getRawQuery()!=null||u.getPort()!=-1&&u.getPort()!=443)
            throw new IOException("更新链接需要是无账号、无参数的公开 HTTPS 文件地址。");
        PublicHttps.hostname(u.getHost());
        return u;
    }
    static String header(String code,String tag){
        if(code==null)return "";
        String prefix=code.substring(0,Math.min(8192,code.length())).replaceFirst("^\uFEFF","").trim();
        if(!prefix.startsWith("/*"))return "";
        int end=prefix.indexOf("*/");if(end<0)return "";
        Matcher m=Pattern.compile("(?im)(?:^|\\*)\\s*@"+tag+"[ \\t]+([^\\r\\n*]+)").matcher(prefix.substring(0,end));
        return m.find()?m.group(1).trim():"";
    }
    static String version(String code,String mode){
        String tag=header(code,"version");
        if(valid(tag))return tag;
        if("musicfree".equals(mode)&&code!=null){
            int start=code.indexOf("module.exports");if(start<0)start=code.indexOf("export default");
            if(start>=0){Matcher m=EXPORT_VERSION.matcher(code.substring(start,Math.min(start+4096,code.length())));if(m.find()&&valid(m.group(2)))return m.group(2);}
        }
        return "";
    }
    static boolean valid(String v){return v!=null&&v.length()<=32&&VERSION.matcher(v.trim()).matches();}
    static int compare(String a,String b){
        if(!valid(a)||!valid(b))throw new IllegalArgumentException("Unknown version");
        Matcher left=VERSION.matcher(a.trim()),right=VERSION.matcher(b.trim());left.matches();right.matches();
        String[] x=left.group(1).split("\\."),y=right.group(1).split("\\.");
        for(int i=0;i<Math.max(x.length,y.length);i++){
            int n=Integer.compare(i<x.length?Integer.parseInt(x[i]):0,i<y.length?Integer.parseInt(y[i]):0);if(n!=0)return n;
        }
        if(left.group(2)==null||right.group(2)==null)return left.group(2)==right.group(2)?0:left.group(2)==null?1:-1;
        x=left.group(2).split("[.-]");y=right.group(2).split("[.-]");
        for(int i=0;i<Math.min(x.length,y.length);i++){
            boolean nx=x[i].matches("[0-9]+"),ny=y[i].matches("[0-9]+");
            int n=nx&&ny?new java.math.BigInteger(x[i]).compareTo(new java.math.BigInteger(y[i])):nx!=ny?nx?-1:1:x[i].compareTo(y[i]);
            if(n!=0)return n;
        }
        return Integer.compare(x.length,y.length);
    }
    static String download(URI address)throws IOException{
        URI verified=PublicHttps.checked(url(address.toASCIIString()).toASCIIString(),null);
        HttpsURLConnection c=(HttpsURLConnection)verified.toURL().openConnection();
        c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setConnectTimeout(3000);c.setReadTimeout(4500);
        c.setRequestProperty("Accept","application/javascript, text/plain, */*");
        try{
            if(c.getResponseCode()!=200)throw new IOException("更新地址未直接返回 HTTPS 文件。");
            if(c.getContentLengthLong()>MAX_SCRIPT)throw new IOException("更新文件超过 4 MB。");
            try(InputStream in=c.getInputStream()){
                String code=new String(LyricsLookup.readBounded(in,MAX_SCRIPT),StandardCharsets.UTF_8).replaceFirst("^\uFEFF","").trim();
                if(code.isEmpty()||code.startsWith("<")||code.startsWith("{")||code.startsWith("["))throw new IOException("更新地址没有返回 JS 脚本。");
                return code;
            }
        }finally{c.disconnect();}
    }
}
