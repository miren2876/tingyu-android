package app.tingyu.music;

import java.io.*;
import java.net.*;
import java.util.*;

/** 用受控 URLConnection 执行真正的 PluginHttp：不是测试另一份网络实现。 */
public final class PluginHttpCheck {
    static final List<Fake> calls=new ArrayList<>();
    static final byte[] BYTES={(byte)255,0,10,(byte)128};
    static class Fake extends HttpURLConnection {
        final Map<String,String> sent=new LinkedHashMap<>();
        final ByteArrayOutputStream posted=new ByteArrayOutputStream();
        Fake(URL url){super(url);calls.add(this);}
        public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
        public void setRequestProperty(String k,String v){sent.put(k.toLowerCase(Locale.ROOT),v);}
        public OutputStream getOutputStream(){return posted;}
        public int getResponseCode(){return url.getPath().equals("/redirect-keep")?307:url.getPath().equals("/redirect")?302:url.getPath().equals("/error")?403:url.getPath().equals("/created")?201:206;}
        public String getHeaderField(String key){return key.equalsIgnoreCase("Location")?"http://8.8.4.4/bytes":null;}
        public Map<String,List<String>> getHeaderFields(){Map<String,List<String>> out=new HashMap<>();out.put("Content-Range",Arrays.asList("bytes 0-3/100"));out.put("Content-Type",Arrays.asList("application/octet-stream"));return out;}
        public InputStream getInputStream(){return new ByteArrayInputStream(BYTES);}
        public InputStream getErrorStream(){return new ByteArrayInputStream("{\"error\":true}".getBytes());}
    }
    static void check(boolean ok,String m){if(!ok)throw new AssertionError(m);}
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(protocol->"http".equals(protocol)?new URLStreamHandler(){protected URLConnection openConnection(URL url){return new Fake(url);}}:null);
        Map<String,String> headers=new LinkedHashMap<>();headers.put("range","bytes=0-3");headers.put("cookie","fixture=1");
        PluginHttp.Reply bytes=PluginHttp.request("http://8.8.8.8/bytes","GET",headers,"",null,2000,100);
        check(Arrays.equals(bytes.bytes,BYTES),"raw bytes changed");check(bytes.status==206,"206 lost");
        check(!bytes.complete(),"partial response accepted as a complete audio file");
        check(new PluginHttp.Reply("",206,BYTES,Collections.singletonMap("content-range","bytes 0-3/4")).complete(),"full-range 206 refused");
        check("bytes 0-3/100".equals(bytes.headers.get("content-range")),"headers lost");
        check("bytes=0-3".equals(calls.get(0).sent.get("range")),"Range rewritten");
        PluginHttp.Reply err=PluginHttp.request("http://8.8.8.8/error","GET",headers,"",null,2000,100);
        check(err.status==403&&err.bytes.length>0,"error body hidden");
        PluginHttp.Reply made=PluginHttp.request("http://8.8.8.8/created","POST",headers,"a=1",null,2000,100);
        check(made.status==201&&"a=1".equals(calls.get(calls.size()-1).posted.toString("UTF-8")),"POST 201/body broken");
        PluginHttp.request("http://8.8.8.8/redirect","GET",headers,"",null,2000,100);
        check(!calls.get(calls.size()-1).sent.containsKey("cookie"),"cross-host credential leak");
        boolean refused=false;try{PluginHttp.request("http://8.8.8.8/bytes","GET",headers,"",null,2000,3);}catch(IOException e){refused=true;}
        check(refused,"response size bound missing");
        int before=calls.size();
        try{PluginHttp.request("http://8.8.8.8/bytes","GET",headers,"",Collections.emptySet(),2000,100);throw new AssertionError("offline job opened a connection");}catch(IOException expected){}
        check(calls.size()==before,"offline scope is rejected before connection");
        PluginHttp.Reply prefix=PluginHttp.prefix("http://8.8.8.8/bytes",headers,Collections.singleton("8.8.8.8"),2000,2);
        check(prefix.bytes.length==2&&"bytes=0-1".equals(calls.get(calls.size()-1).sent.get("range")),"media probe is bounded even when the reply is longer");
        before=calls.size();
        try{PluginHttp.prefix("http://8.8.8.8/redirect",headers,Collections.singleton("8.8.8.8"),2000,2);throw new AssertionError("probe followed a redirect outside scope");}catch(IOException expected){}
        check(calls.size()==before+1,"redirect target must pass the same scope before connection");
        before=calls.size();
        try{PluginHttp.request("http://8.8.8.8/redirect-keep","POST",headers,"a=1",null,2000,100);throw new AssertionError("cross-origin POST body forwarded");}catch(IOException expected){}
        check(calls.size()==before+1,"retained request body never reaches a second origin");
        System.out.println("PASS native PluginHttp: bounded bytes and Range, POST status, fixed host scope, redirect isolation and response limits.");
    }
}
