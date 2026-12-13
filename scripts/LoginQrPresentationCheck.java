package app.tingyu.music;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Actual QR request/parser, with no accounts or live authorization codes. */
public final class LoginQrPresentationCheck {
    private static void require(boolean ok,String error){if(!ok)throw new AssertionError(error);}
    private static final String FIXTURE="fixture_qr_2026_95";
    private static int http=200;
    private static String json;
    public static void main(String[] args)throws Exception {
        require(NeteaseLogin.qrStatus(new JSONObject("{\"code\":801}"))==801,"waiting");
        require(NeteaseLogin.qrStatus(new JSONObject("{\"code\":200,\"data\":{\"code\":802}}"))==802,"confirmed envelope exposes scanned status");
        require(NeteaseLogin.qrStatus(new JSONObject("{\"code\":403,\"data\":{\"code\":803}}"))==-1,"error envelope is not login success");
        require(NeteaseLogin.qrStatus(new JSONObject().put("code",800))==800,"expired status stays terminal");
        var done=new NeteaseLogin.Reply(new JSONObject("{\"code\":803,\"cookie\":\"MUSIC_U=synthetic-old; unrelated=secret\"}"),"MUSIC_U=synthetic-rotated; NMTID=same-fixture");
        require(NeteaseLogin.confirmedSession(done,"").equals("MUSIC_U=synthetic-rotated; NMTID=same-fixture"),"only verified cookies, newest response takes priority");
        try{NeteaseLogin.confirmedSession(new NeteaseLogin.Reply(new JSONObject().put("code",802),"MUSIC_U=synthetic"),"");throw new AssertionError("802 is not confirmation");}catch(IOException expected){}
        require(QqLogin.qqQrResource("https://xui.ptlogin2.qq.com/ssl/ptqrshow?appid=716027609")&&QqLogin.qqQrResource("https://ssl.ptlogin2.qq.com/ptqrshow"),"only the official browser QR resources");
        require(!QqLogin.qqQrResource("https://ssl.ptlogin2.qq.com.evil.invalid/ptqrshow")&&!QqLogin.qqQrResource("http://ssl.ptlogin2.qq.com/ptqrshow")&&!QqLogin.qqQrResource("https://ssl.ptlogin2.qq.com/ptqrlogin"),"a polling endpoint, plaintext or an unrelated origin is never intercepted");
        Set<String> prior=Set.of("previous-attempt");
        require(QqLogin.freshQqPassport("p_skey=previous-attempt; p_uin=o00012345",prior).isEmpty(),"pre-existing session cannot complete a new scan");
        require(QqLogin.freshQqPassport("skey=not-confirmed; uin=12345",prior).isEmpty(),"not an application-specific QQ authorization");
        require(QqLogin.freshQqPassport("p_skey=new-scan-fixture; uin=0",prior).isEmpty(),"no confirmed account in this official header");
        require(QqLogin.freshQqPassport("p_skey=new-scan-fixture; p_uin=o00012345; uin=999; junk=ignore",prior).equals("p_skey=new-scan-fixture; p_uin=o00012345"),"new cookie completes independently of page completion; no conflicting account fields copied");
        require(QqLogin.freshQqPassport("p_skey=new-scan-fixture; uin=12345",prior).equals("p_skey=new-scan-fixture; uin=12345"),"same first-party header can identify new account by uin");
        javax.net.ssl.SSLContext.getDefault();List<Stub> calls=new ArrayList<>();
        URL.setURLStreamHandlerFactory(p->{if(Set.of("file","jar","jrt").contains(p))return null;require(p.equals("https"),"TLS only");return new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL u){require(u.getHost().equals("interface.music.163.com"),"fixed first-party host");Stub s=new Stub(u);calls.add(s);return s;}
        };});
        json="{\"code\":200,\"unikey\":\""+FIXTURE+"\"}";
        require(NeteaseLogin.request(true,"","").data.getString("unikey").equals(FIXTURE),"first-party challenge format");
        json="{\"code\":801}";require(NeteaseLogin.qrStatus(NeteaseLogin.request(false,FIXTURE,"").data)==801,"same attempt poll");
        require(calls.get(0).getURL().getPath().endsWith("/unikey")&&calls.get(0).body.toString().equals("type=3"),"creation uses type 3");
        require(calls.get(1).getURL().getPath().endsWith("/client/login")&&calls.get(1).body.toString().equals("type=3&key="+FIXTURE),"poll uses matching contract");
        for(Stub s:calls)require(!s.getInstanceFollowRedirects()&&s.getRequestProperty("User-Agent").contains("NeteaseMusicDesktop/"),"correct UA and no credential redirects");
        http=403;
        try{NeteaseLogin.request(false,FIXTURE,"");throw new AssertionError("403 must stop");}catch(NeteaseLogin.QrResponseError e){require(!e.retryable&&e.getMessage().contains("403"),"specific terminal refusal");}
        http=502;
        try{NeteaseLogin.request(false,FIXTURE,"");throw new AssertionError("502 must be surfaced");}catch(NeteaseLogin.QrResponseError e){require(e.retryable&&e.getMessage().contains("502"),"bounded temporary error");}
        http=200;json="<html>bad reply</html>";
        try{NeteaseLogin.request(false,FIXTURE,"");throw new AssertionError("invalid JSON must be surfaced");}catch(NeteaseLogin.QrResponseError e){require(e.retryable,"invalid result differs from successful scan");}
        System.out.println("PASS: NetEase QR contract, limited error category, token verification and same-image QQ display parser (offline)");
    }
    private static final class Stub extends HttpsURLConnection {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        Stub(URL u){super(u);}
        @Override public void connect(){throw new AssertionError("No external I/O");}
        @Override public void disconnect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public int getResponseCode(){return http;}
        @Override public OutputStream getOutputStream(){return body;}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));}
        @Override public Map<String,List<String>> getHeaderFields(){return Map.of();}
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
}
