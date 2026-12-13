package app.tingyu.music;

import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.security.cert.Certificate;
import java.util.Arrays;

/** No socket is opened: exercise the real HTTP methods against a fake HTTPS endpoint. */
public final class WebDavHttpCheck {
    private static byte[] latest;
    private static String tag;
    private static boolean redirect;
    private static int writes,connections;
    private static void check(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
    static final class LocalDav extends HttpsURLConnection {
        final ByteArrayOutputStream request=new ByteArrayOutputStream();
        LocalDav(URL u){super(u);}
        @Override public int getResponseCode(){
            check(!getInstanceFollowRedirects(),"never forward Authorization on redirect");
            check("Basic Zml4dHVyZTpleGFtcGxl".equals(getRequestProperty("Authorization")),"configured endpoint authorization");
            if(redirect)return 302;
            if("GET".equals(getRequestMethod()))return latest==null?404:200;
            check("PUT".equals(getRequestMethod()),"unexpected method");
            if(latest==null?!"*".equals(getRequestProperty("If-None-Match")):!tag.equals(getRequestProperty("If-Match")))return 412;
            latest=request.toByteArray();tag="\"fixture-"+(++writes)+"\"";return writes==1?201:204;
        }
        @Override public String getHeaderField(String key){return "ETag".equalsIgnoreCase(key)?tag:null;}
        @Override public InputStream getInputStream(){return new ByteArrayInputStream(latest==null?new byte[0]:latest);}
        @Override public OutputStream getOutputStream(){return request;}
        @Override public void connect(){}
        @Override public void disconnect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(protocol->!"https".equals(protocol)?null:new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL u){check("dav.fixture.invalid".equals(u.getHost()),"no network transport");connections++;return new LocalDav(u);}
        });
        URI uri=WebDavBackup.resource("https://dav.fixture.invalid/backup/");
        byte[] first={1,2,3},second={4,5,6};
        check(WebDavBackup.read(uri,"fixture","example").bytes==null,"missing backup");
        String rev=WebDavBackup.put(uri,"fixture","example",first,"missing");
        check(WebDavBackup.strongTag(rev)&&Arrays.equals(WebDavBackup.read(uri,"fixture","example").bytes,first),"conditional create/GET");
        try{WebDavBackup.put(uri,"fixture","example",second,"\"stale\"");throw new AssertionError("stale update accepted");}
        catch(IOException expected){check(writes==1&&Arrays.equals(latest,first),"stale writer left backup intact");}
        WebDavBackup.put(uri,"fixture","example",second,rev);
        check(writes==2&&Arrays.equals(latest,second),"matching conditional update");
        int before=connections;redirect=true;
        try{WebDavBackup.read(uri,"fixture","example");throw new AssertionError("redirect accepted");}
        catch(IOException expected){check(connections==before+1,"redirect destination not reached");}
        org.json.JSONObject payload=new org.json.JSONObject().put("version",1)
            .put("playlists",new org.json.JSONObject().put("liked",new org.json.JSONArray().put("fixture-track")));
        char[] pass="offline-fixture-key".toCharArray();
        byte[] encrypted=WebDavBackup.encrypt(payload,pass);
        check(!new String(encrypted,java.nio.charset.StandardCharsets.UTF_8).contains("fixture-track"),"encrypted local export has no plain song IDs");
        check(Arrays.equals(pass,"offline-fixture-key".toCharArray())&&"fixture-track".equals(WebDavBackup.decrypt(encrypted,pass)
            .getJSONObject("playlists").getJSONArray("liked").getString(0)),"local export decrypts without a server");
        try{WebDavBackup.decrypt(encrypted,"wrong-fixture-key".toCharArray());throw new AssertionError("wrong key decrypted backup");}
        catch(javax.crypto.AEADBadTagException expected){}
        System.out.println("PASS: encrypted local round-trip, wrong password rejection, WebDAV conditional create/update and redirect refusal (no network)");
    }
}
