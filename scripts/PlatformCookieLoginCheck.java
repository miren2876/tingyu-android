package app.tingyu.music;

import android.content.SharedPreferences;
import java.io.*;
import java.lang.reflect.Proxy;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** A login protocol and actor-scope check. Every credential and response is synthetic. */
public final class PlatformCookieLoginCheck {
    interface Checked { void run()throws Exception; }
    static void require(boolean value,String what){if(!value)throw new AssertionError(what);}
    static void rejects(Checked action,String why)throws Exception{
        try{action.run();}catch(IOException expected){return;}
        throw new AssertionError(why);
    }
    private static SharedPreferences prefs(Map<String,String> values){
        return (SharedPreferences)Proxy.newProxyInstance(SharedPreferences.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(x,m,a)->{
            if(m.getName().equals("getString"))return values.getOrDefault((String)a[0],(String)a[1]);
            if(m.getName().equals("contains"))return values.containsKey(a[0]);
            throw new AssertionError("Unexpected preference operation");
        });
    }
    public static void main(String[] args)throws Exception{
        require(PlatformAccounts.filterSession("netease","Cookie: ignored=3; MUSIC_U=fixture-value").equals("MUSIC_U=fixture-value"),"NetEase uses the same native Cookie owner");
        require(PlatformAccounts.filterSession("qishui","Cookie: sessionid=fixture-value; MUSIC_U=not-qishui").equals("sessionid=fixture-value"),"Qishui keeps only its own cookies");
        rejects(()->PlatformAccounts.filterSession("qq","Cookie: uin=91; p_skey=not-music-credentials"),"QQ portal credential used as a QQ Music credential");
        rejects(()->PlatformAccounts.filterSession("qishui","sessionid=valid\r\nX-Other: value"),"CR/LF must never become an HTTP header");
        require(PlatformAccounts.storageKey(prefs(Map.of("qq","web","qq:mobile","mobile")),"qq").equals("qq:mobile"),"92 selection compatibility");
        require(PlatformAccounts.storageKey(prefs(Map.of("qq","web","qq:mobile","mobile","qq:active-session","qq")),"qq").equals("qq"),"new verified web/Cookie selection overrides old mobile without deleting it");
        require(PlatformAccounts.storageKey(prefs(Map.of("qq:mobile","mobile","qq:active-session","qishui")),"qq").equals("qq:mobile"),"whitelisted storage scopes");

        String callback="https://y.qq.com/portal/wx_redirect.html?login_type=1&";
        require(QqLogin.callbackCode(callback+"state=fixture-state&code=fixture-code","fixture-state").equals("fixture-code"),"authorized callback");
        rejects(()->QqLogin.callbackCode(callback+"state=older&code=fixture-code","fixture-state"),"stale authorization must not be redeemed");
        rejects(()->QqLogin.callbackCode(callback+"state=fixture-state&code=fixture-code&code=other-code","fixture-state"),"ambiguous authorization code");
        rejects(()->QqLogin.callbackCode("https://y.qq.com.invalid/portal/wx_redirect.html?state=fixture-state&code=fixture-code","fixture-state"),"foreign callback must not be redeemed");
        require(QqLogin.browserNavigation("https://xui.ptlogin2.qq.com/cgi-bin/xlogin")&&QqLogin.browserNavigation("https://graph.qq.com/oauth2.0/login_jump")&&!QqLogin.browserNavigation("https://graph.qq.com.evil.invalid/oauth2.0/login_jump"),"first-party QQ WebView navigation");
        require(QqLogin.wxUuid("img /connect/qrcode/case_9001").equals("case_9001")&&QqLogin.wxUuid("no uuid").isEmpty(),"WeChat QR topic");
        for(int code:new int[]{402,403,404,408})require(QqLogin.wxStatus("window.wx_errcode="+code)==code&&QqLogin.wxCode("wx_errcode="+code+";wx_code='unused-code'").isEmpty(),"unconfirmed WeChat cannot produce a credential");
        require(QqLogin.wxCode("window.wx_errcode=405;window.wx_code='fixture-code';").equals("fixture-code"),"WeChat authorization after user confirmation");
        rejects(()->QqMusic.loginProfile(new JSONObject("{\"code\":0,\"request\":{\"code\":0,\"data\":{\"info\":{\"uin\":\"89\",\"nick\":\"Fixture\"}}}}"),"91"),"mismatched profile must not be stored");
        nativeTransport();
        System.out.println("PASS: Cookie allow-lists, QR states, OAuth binding, verified account and legacy compatibility (no network)");
    }
    private static void nativeTransport()throws Exception{
        javax.net.ssl.SSLContext.getDefault();
        List<Stub> requests=new ArrayList<>();
        URL.setURLStreamHandlerFactory(protocol->{
            if(Set.of("file","jar","jrt").contains(protocol))return null;
            require("https".equals(protocol),"Unexpected protocol");
            return new URLStreamHandler(){@Override protected URLConnection openConnection(URL target){
                require(target.getHost().equals("u.y.qq.com")&&target.getPath().equals("/cgi-bin/musicu.fcg"),"unexpected login transport");
                Stub stub=new Stub(target);requests.add(stub);return stub;
            }};
        });
        String qq=QqMusic.exchangeWebQr(false,"qq-confirmed-code");
        require(QqMusic.userId(qq).equals("91")&&QqMusic.hasSession(qq),"QQ Music exchange supplies its own credential");
        require(requests.get(0).payload().getJSONObject("req").getString("method").equals("QQLogin")&&requests.get(0).getRequestProperty("Cookie")==null,"no browser cookies in QQ code exchange");
        String wx=QqMusic.exchangeWebQr(true,"wx-confirmed-code");
        require(QqMusic.hasSession(wx)&&QqMusic.userId(wx).isEmpty()&&QqMusic.ownerId(wx).equals("enc-Wx01"),"opaque WeChat actor is valid for login, never invented as numeric QQ");
        JSONObject wxRequest=requests.get(1).payload();
        require(wxRequest.getJSONObject("req").getString("module").equals("music.login.LoginServer")&&wxRequest.getJSONObject("comm").getString("tmeLoginType").equals("1")&&"login_type=2".equals(requests.get(1).getRequestProperty("Cookie")),"separate WeChat exchange");
        JSONObject profile=QqMusic.profile(wx);
        require(profile.getString("id").equals("enc-Wx01")&&requests.get(2).payload().getJSONObject("request").getString("method").equals("GetLoginUserInfo"),"first-party authenticated profile, not public account search");
        require(requests.stream().noneMatch(Stub::getInstanceFollowRedirects),"login endpoints may not redirect credentials");
    }
    private static final class Stub extends HttpsURLConnection {
        final ByteArrayOutputStream data=new ByteArrayOutputStream();
        Stub(URL url){super(url);}
        JSONObject payload(){return new JSONObject(data.toString(StandardCharsets.UTF_8));}
        @Override public void connect(){throw new AssertionError("No external I/O permitted");}
        @Override public boolean usingProxy(){return false;}
        @Override public void disconnect(){}
        @Override public int getResponseCode(){return 200;}
        @Override public OutputStream getOutputStream(){return data;}
        @Override public Map<String,List<String>> getHeaderFields(){
            return "login_type=2".equals(getRequestProperty("Cookie"))?Map.of("Set-Cookie",List.of("euin=enc-Wx01; Secure", "qm_keyst=W_X_fixture08; HttpOnly")):Map.of();
        }
        @Override public InputStream getInputStream(){
            String response;
            if(payload().has("request"))response="{\"code\":0,\"request\":{\"code\":0,\"data\":{\"info\":{\"euin\":\"enc-Wx01\",\"nickname\":\"Test\"}}}}";
            else if("login_type=2".equals(getRequestProperty("Cookie")))response="{\"code\":0,\"req\":{\"code\":0,\"data\":{}}}";
            else response="{\"code\":0,\"req\":{\"code\":0,\"data\":{\"musicid\":91,\"musickey\":\"mock-qq-key\"}}}";
            return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));
        }
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
}
