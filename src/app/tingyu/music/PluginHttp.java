package app.tingyu.music;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONObject;

/** Both script engines use the same scope and redirects; the caller interprets response bytes. */
final class PluginHttp {
    static final class Reply {
        final String url,statusMessage; final int status; final byte[] bytes;
        final Map<String,String> headers;
        Reply(String url,int status,byte[] bytes,Map<String,String> headers){this(url,status,bytes,headers,"");}
        Reply(String url,int status,byte[] bytes,Map<String,String> headers,String message){
            this.url=url;this.status=status;this.bytes=bytes;this.headers=headers;this.statusMessage=message==null?"":message;
        }
        boolean complete(){return bytes.length>0&&(status==200||status==206&&("bytes 0-"+(bytes.length-1)+"/"+bytes.length).equals(headers.get("content-range")));}
    }
    static Map<String,String> responseHeaders(JSONObject source){
        Map<String,String> headers=new LinkedHashMap<>();
        for(java.util.Iterator<String> keys=source.keys();keys.hasNext();){
            String key=keys.next();headers.put(key,source.optString(key));
        }
        return headers;
    }
    static Set<String> scope(Set<String> allowed){
        return allowed==null?null:Collections.unmodifiableSet(new LinkedHashSet<>(allowed));
    }
    static Map<String,String> scriptHeaders(JSONObject sent){
        Map<String,String> headers=new LinkedHashMap<>();
        if(sent!=null)for(java.util.Iterator<String> keys=sent.keys();keys.hasNext();){
            String key=keys.next(),name=key.toLowerCase(Locale.ROOT),value=sent.optString(key,"");
            boolean permitted=name.matches("user-agent|referer|origin|accept|accept-language|content-type|cookie|range|accept-encoding")
                ||name.matches("x-[a-z0-9-]{1,60}")&&!name.matches("x-(cookie|authorization|session|password|secret)");
            if(permitted&&!value.isEmpty()&&value.length()<=8192&&value.indexOf('\r')<0&&value.indexOf('\n')<0)headers.put(name,value);
        }
        return headers;
    }
    static Reply request(String address,String method,Map<String,String> headers,String body,Set<String> allowed,int timeout,int max)throws IOException{
        return request(address,method,headers,body,allowed,timeout,max,false);
    }
    static Reply prefix(String address,Map<String,String> headers,Set<String> allowed,int timeout,int max)throws IOException{
        Map<String,String> limited=new LinkedHashMap<>(headers);
        limited.keySet().removeIf(name->"range".equalsIgnoreCase(name));
        limited.put("range","bytes=0-"+(max-1));
        return request(address,"GET",limited,"",allowed,timeout,max,true);
    }
    private static Reply request(String address,String method,Map<String,String> headers,String body,Set<String> allowed,int timeout,int max,boolean prefix)throws IOException{
        if(!method.matches("GET|POST|HEAD")||body.length()>65536||max<1)throw new IOException("不支持的音源网络请求。");
        final Set<String> approved=scope(allowed);
        URI uri=PublicHttps.parse(address,approved);
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.MILLISECONDS.toNanos(Math.max(100,Math.min(timeout,30000)));
        for(int hop=0;hop<5;hop++){
            int remaining=remaining(deadline);
            HttpURLConnection conn=(HttpURLConnection)uri.toURL().openConnection();
            conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(remaining);conn.setReadTimeout(remaining);
            conn.setRequestMethod(method);conn.setRequestProperty("Accept-Encoding","identity");
            for(Map.Entry<String,String> h:headers.entrySet())conn.setRequestProperty(h.getKey(),h.getValue());
            try{
                if("POST".equals(method)){
                    byte[] payload=body.getBytes(StandardCharsets.UTF_8);
                    if(payload.length>65536)throw new IOException("音源请求体过大。");
                    conn.setDoOutput(true);conn.setFixedLengthStreamingMode(payload.length);
                    try(java.io.OutputStream out=conn.getOutputStream()){out.write(payload);}
                }
                int status=conn.getResponseCode();
                if(status==301||status==302||status==303||status==307||status==308){
                    String location=conn.getHeaderField("Location");if(location==null)throw new IOException("链接跳转无效。");
                    URI next=PublicHttps.parse(uri.resolve(location).toString(),approved);
                    if(!uri.getHost().equalsIgnoreCase(next.getHost())||!uri.getScheme().equalsIgnoreCase(next.getScheme())||uri.getPort()!=next.getPort()){
                        if("POST".equals(method)&&(status==307||status==308))throw new IOException("请求体不能跨站转发。");
                        headers=new LinkedHashMap<>(headers);
                        headers.keySet().removeIf(name->name.matches("(?i)cookie|authorization|proxy-authorization|referer|origin|x-.*"));
                    }
                    uri=next;
                    if("POST".equals(method)&&(status==301||status==302||status==303)){method="GET";body="";}
                    continue;
                }
                Map<String,String> responseHeaders=new LinkedHashMap<>();
                for(Map.Entry<String,List<String>> h:conn.getHeaderFields().entrySet())if(h.getKey()!=null&&h.getValue()!=null)
                    responseHeaders.put(h.getKey().toLowerCase(Locale.ROOT),String.join(", ",h.getValue()));
                String statusMessage=conn.getResponseMessage();
                if("HEAD".equals(method)||status==204||status==304)return new Reply(uri.toString(),status,new byte[0],responseHeaders,statusMessage);
                try(InputStream in=status>=400?conn.getErrorStream():conn.getInputStream()){
                    return new Reply(uri.toString(),status,prefix?readPrefix(in,max,deadline):read(in,conn.getContentLengthLong(),max,deadline),responseHeaders,statusMessage);
                }
            }finally{conn.disconnect();}
        }
        throw new IOException("链接跳转次数过多。");
    }
    private static int remaining(long deadline)throws IOException{
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("音源请求已取消。");
        long nanos=deadline-System.nanoTime();if(nanos<=0)throw new java.net.SocketTimeoutException();
        return (int)Math.max(1,java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(nanos));
    }
    private static byte[] readPrefix(InputStream in,int max,long deadline)throws IOException{
        if(in==null)return new byte[0];
        try(ByteArrayOutputStream out=new ByteArrayOutputStream()){
            byte[] bytes=new byte[Math.min(max,16384)];
            while(out.size()<max){
                remaining(deadline);
                int count=in.read(bytes,0,Math.min(bytes.length,max-out.size()));
                if(count<0)break;
                out.write(bytes,0,count);
            }
            return out.toByteArray();
        }
    }
    private static byte[] read(InputStream in,long length,int max,long deadline)throws IOException{
        if(in==null)return new byte[0];
        if(length>max)throw new IOException("音源响应超过 "+max+" 字节上限。");
        if(length>=0){
            byte[] bytes=new byte[(int)length];
            for(int at=0;at<bytes.length;){
                remaining(deadline);
                int n=in.read(bytes,at,Math.min(16384,bytes.length-at));
                if(n<0)throw new java.io.EOFException("音源响应未读完整。");
                at+=n;
            }
            return bytes;
        }
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buf=new byte[16384];
        for(int n;(n=in.read(buf))!=-1;){
            remaining(deadline);if(n>max-out.size())throw new IOException("音源响应超过 "+max+" 字节上限。");out.write(buf,0,n);
        }
        return out.toByteArray();
    }
    private PluginHttp(){}
}
