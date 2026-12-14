package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONObject;

/** Direct OkHttp transport for the in-process LX engine; keeps one connection pool. */
final class LxHttp {
    private static final OkHttpClient CLIENT=new OkHttpClient.Builder()
        .connectTimeout(8,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS).writeTimeout(20,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS)
        .retryOnConnectionFailure(true).followRedirects(false).followSslRedirects(false).build();
    private static final MediaType JSON=MediaType.parse("application/json; charset=utf-8");
    private static final String UA="Mozilla/5.0 (Linux; Android 14) Tingyu/LXDesktop";
    private LxHttp(){}
    static PluginHttp.Reply http(String address,JSONObject options,Set<String> approved)throws Exception{
        String method=options==null?"GET":options.optString("method","GET").toUpperCase(java.util.Locale.ROOT);
        if(!method.matches("GET|POST|HEAD"))throw new IOException("不支持的音源网络请求。");
        Map<String,String> headers=PluginHttp.scriptHeaders(options==null?null:options.optJSONObject("headers"));
        headers.putIfAbsent("user-agent",UA);
        Object raw=options==null?null:options.opt("body");String body=raw instanceof JSONObject||raw instanceof org.json.JSONArray||raw instanceof String?raw.toString():"";
        JSONObject form=options==null?null:options.optJSONObject("form");
        if(form!=null){
            StringBuilder encoded=new StringBuilder();
            for(Iterator<String> keys=form.keys();keys.hasNext();){
                String key=keys.next();if(encoded.length()>0)encoded.append('&');
                encoded.append(URLEncoder.encode(key,"UTF-8")).append('=').append(URLEncoder.encode(form.optString(key),"UTF-8"));
            }
            body=encoded.toString();headers.putIfAbsent("content-type","application/x-www-form-urlencoded");
        }
        if(body.length()>65536)throw new IOException("音源请求体过大。");
        URI uri=PublicHttps.parse(address,approved);
        RequestBody requestBody="POST".equals(method)?RequestBody.create(MediaType.parse(headers.getOrDefault("content-type",JSON.toString())),body):null;
        for(int hop=0;hop<5;hop++){
            Request request=new Request.Builder().url(uri.toASCIIString()).headers(okhttp3.Headers.of(headers)).method(method,requestBody).build();
            long started=System.nanoTime();
            try(Response response=CLIENT.newCall(request).execute()){
                int code=response.code();
                String location=response.header("Location");
                if(location!=null&&(code==301||code==302||code==303||code==307||code==308)){
                    URI next=uri.resolve(location);PublicHttps.parse(next.toASCIIString(),approved);
                    boolean cross=!next.getHost().equalsIgnoreCase(uri.getHost())||!next.getScheme().equalsIgnoreCase(uri.getScheme())||next.getPort()!=uri.getPort();
                    if(cross)headers.keySet().removeIf(name->name.matches("(?i)cookie|authorization|proxy-authorization|referer|origin|x-.*"));
                    if((code==307||code==308)&&"POST".equals(method))requestBody=requestBody;else{method="GET";requestBody=null;}
                    uri=next;continue;
                }
                byte[] bytes=response.body()==null?new byte[0]:readBounded(response.body().byteStream(),LxWire.RESPONSE_MAX);
                Map<String,String> replyHeaders=new LinkedHashMap<>();
                for(String name:response.headers().names())replyHeaders.put(name.toLowerCase(java.util.Locale.ROOT),response.header(name,""));
                Diagnostics.log("lx-http",method+" "+uri.getHost()+" status="+code+" bytes="+bytes.length+" ms="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
                return new PluginHttp.Reply(uri.toASCIIString(),code,bytes,replyHeaders,response.message());
            }catch(IOException failure){
                Diagnostics.log("lx-http",method+" "+uri.getHost()+" fail="+failure.getClass().getSimpleName()+" ms="+TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started));
                throw failure;
            }
        }
        throw new IOException("音源重定向次数过多。");
    }
    static byte[] readBounded(InputStream input,int limit)throws IOException{
        ByteArrayOutputStream output=new ByteArrayOutputStream();byte[] chunk=new byte[8192];int count;
        while((count=input.read(chunk,0,Math.min(chunk.length,limit-output.size()+1)))!=-1){
            if(count>limit-output.size())throw new IOException("音源响应过大。");
            output.write(chunk,0,count);
        }
        return output.toByteArray();
    }
}
