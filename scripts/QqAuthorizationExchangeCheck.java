package app.tingyu.music;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Checks the browser handoff and native code exchange without accounts or network. */
public final class QqAuthorizationExchangeCheck {
    private static final String STATE="fixture-current-attempt";
    private static final String SHOW="https://graph.qq.com/oauth2.0/show";
    private static final String CALLBACK="https://y.qq.com/portal/wx_redirect.html?login_type=1&code=fixture-code&state="+STATE;
    private static String music="key-only";
    private static final List<Stub> calls=new ArrayList<>();
    private static void require(boolean value,String error){if(!value)throw new AssertionError(error);}
    private interface Action { void run()throws Exception; }
    private static void refuses(Action action,String error)throws Exception{
        try{action.run();}catch(IOException expected){return;}
        throw new AssertionError(error);
    }
    public static void main(String[] args)throws Exception{
        URI start=URI.create(QqLogin.qqAuthorizationUrl(STATE));
        Map<String,String> params=new HashMap<>();
        for(String pair:start.getRawQuery().split("&")){
            String[] pieces=pair.split("=",2);params.put(pieces[0],URLDecoder.decode(pieces[1],StandardCharsets.UTF_8));
        }
        require(start.getHost().equals("graph.qq.com")&&start.getPath().equals("/oauth2.0/show")&&QqLogin.qqAuthorizationPage(start.toString())&&"Login".equals(params.get("which")),"start directly on the official page that owns the single QR");
        require(STATE.equals(params.get("state"))&&"get_user_info".equals(params.get("scope"))&&"100497308".equals(params.get("client_id")),"state and basic profile only");
        require(params.get("redirect_uri").startsWith("https://y.qq.com/portal/wx_redirect.html?login_type=1&"),"registered QQ Music callback");
        require(QqLogin.qqAuthorizationPage(SHOW+"?state="+STATE)&&!QqLogin.browserNavigation(SHOW),"official consent page is permitted in authorization, not in the QR stage");
        for(String bad:List.of("http://graph.qq.com/oauth2.0/show","https://graph.qq.com:444/oauth2.0/show","https://graph.qq.com@outside.invalid/oauth2.0/show","https://graph.qq.com/unrelated","https://graph.qq.com.evil.invalid/oauth2.0/show",CALLBACK))
            require(!QqLogin.qqAuthorizationPage(bad),"unknown page is not treated as official authorization");
        require(QqLogin.confirmedQqCode(CALLBACK,STATE,"91","91").equals("fixture-code"),"current OAuth result for the same scanned account");
        refuses(()->QqLogin.confirmedQqCode(SHOW,STATE,"91","91"),"the confirmation page itself is not a grant");
        refuses(()->QqLogin.confirmedQqCode(CALLBACK,STATE,"91","92"),"account changed during flow");
        refuses(()->QqLogin.confirmedQqCode(CALLBACK,STATE,"91",""),"old or missing browser account");
        refuses(()->QqLogin.confirmedQqCode(CALLBACK,"cancelled-attempt","91","91"),"a cancelled/replaced attempt cannot attach");
        refuses(()->QqLogin.confirmedQqCode(CALLBACK+"&state="+STATE,STATE,"91","91"),"ambiguous callback state");
        require(Arrays.stream(QqLogin.class.getDeclaredMethods()).noneMatch(m->m.getName().equals("authorizeQq")||m.getName().equals("authorizationPageCode")),"native Graph request and HTML parsing retired");
        javax.net.ssl.SSLContext.getDefault();
        URL.setURLStreamHandlerFactory(protocol->{
            if(Set.of("file","jar","jrt").contains(protocol))return null;
            require(protocol.equals("https"),"fixed TLS endpoints");
            return new URLStreamHandler(){@Override protected URLConnection openConnection(URL url){
                require(url.getHost().equals("u.y.qq.com")&&url.getPath().equals("/cgi-bin/musicu.fcg"),"native exchange stays on QQ Music, not Graph");
                Stub stub=new Stub(url);calls.add(stub);return stub;
            }};
        });
        require(QqMusic.ownerId(QqMusic.exchangeWebQr(false,"fixture-code","p_uin=91")).equals("91"),"valid provider-issued QQ Music key can use this verified actor");
        require(calls.get(0).getRequestProperty("Cookie")==null,"never forwards the QQ Connect session");
        JSONObject request=new JSONObject(calls.get(0).body.toString(StandardCharsets.UTF_8)).getJSONObject("req");
        require(request.getJSONObject("param").getString("code").equals("fixture-code"),"only the issued OAuth code is exchanged");
        music="provider-id";require(QqMusic.ownerId(QqMusic.exchangeWebQr(false,"fixture-code","p_uin=91")).equals("98"),"provider-provided identity takes precedence");
        music="no-key";refuses(()->QqMusic.exchangeWebQr(false,"fixture-code","p_uin=91"),"QQ Music key still required");
        music="rejected";refuses(()->QqMusic.exchangeWebQr(false,"fixture-code","p_uin=91"),"nonzero provider result still fails");
        music="key-only";refuses(()->QqMusic.exchangeWebQr(true,"fixture-code","p_uin=91"),"WeChat never borrows QQ actor");
        for(Stub stub:calls)require(!stub.getInstanceFollowRedirects(),"native endpoint cannot forward a credential");
        System.out.println("PASS: official Graph confirmation is not an error or a grant; exact TLS page, same account and attempt, no native Graph replay");
    }
    private static final class Stub extends HttpsURLConnection {
        final ByteArrayOutputStream body=new ByteArrayOutputStream();
        Stub(URL url){super(url);}
        @Override public void connect(){throw new AssertionError("Network unavailable to the fixture");}
        @Override public void disconnect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public int getResponseCode(){return 200;}
        @Override public OutputStream getOutputStream(){return body;}
        @Override public Map<String,List<String>> getHeaderFields(){return Map.of();}
        @Override public InputStream getInputStream(){
            int code=music.equals("rejected")?403:0;
            String data=music.equals("no-key")?"{}":music.equals("provider-id")?"{\"musicid\":98,\"musickey\":\"fake-issued-music-key\"}":"{\"musickey\":\"fake-issued-music-key\"}";
            return new ByteArrayInputStream(("{\"code\":0,\"req\":{\"code\":"+code+",\"data\":"+data+"}}").getBytes(StandardCharsets.UTF_8));
        }
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
}
