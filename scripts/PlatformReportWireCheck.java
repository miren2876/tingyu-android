package app.tingyu.music;

import java.net.URI;
import org.json.JSONArray;
import org.json.JSONObject;

/** Verify serialization against the known playback protocol, with synthetic data only. */
public final class PlatformReportWireCheck {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Library.Track original=Library.networkTrack("qishui","777","song","author",200000);
        PlayReporting.Track wy=PlayReporting.Track.resolved(original,"netease","888",200000,true);
        PlayReporting.Event end=new PlayReporting.Event(wy,PlayReporting.STATISTICS,PlayReporting.END,200000,180000,161234,12345,true);
        JSONObject payload=PlatformReportWire.neteasePayload(end,new JSONObject().put("deviceId","fixture"));
        JSONObject log=new JSONArray(payload.getString("logs")).getJSONObject(0);
        check(log.getString("action").equals("play")&&log.getJSONObject("json").getString("id").equals("888")&&log.getJSONObject("json").getInt("time")==161,"NetEase must use real accumulated time and resolved song ID");
        check(PlatformReportWire.eapi(payload.toString()).matches("[0-9a-f]{32,}")&&end.substantial(),"NetEase EAPI envelope and effective threshold");
        JSONObject qq=PlatformReportWire.qqStarted("17","93",end);
        check(qq.getJSONObject("common").getString("_uid").equals("17")&&qq.getJSONArray("items").getJSONObject(0).getLong("int2")==93,"QQ counter must use numeric song ID and verified profile");
        URI qqSeconds=URI.create(PlatformReportWire.qqSecondsUrl("17","93","test-device",end));
        check(qqSeconds.getHost().equals("stat6.y.qq.com")&&qqSeconds.getQuery().contains("Fplay_time=161")&&qqSeconds.getQuery().contains("Fstart_time=12345"),"QQ timing uses seconds listened, not sample position");
        PlayReporting.Track qs=PlayReporting.Track.resolved(original,"qishui","777",200000,false);
        JSONObject soda=PlatformReportWire.sodaStatistics(new PlayReporting.Event(qs,PlayReporting.STATISTICS,PlayReporting.END,200000,180000,4231,12345,false),"17","1234567890123456","17");
        JSONObject over=new JSONObject(soda.getJSONArray("events").getJSONObject(0).getString("params"));
        check(over.getLong("duration")==4231&&over.getString("group_id").equals("777"),"Qishui actual milliseconds and canonical track");
        check(!soda.toString().contains("Cookie")&&PlatformReportWire.recent("777").equals("{\"media\":[{\"id\":\"777\",\"type\":\"track\"}]}"),"no credential in statistics body or duration in the legacy history payload");
        checkTransport(end,qs);
        System.out.println("PASS: three platform payloads and first-party transport with synthetic data only; no network");
    }
    private static void checkTransport(PlayReporting.Event wy,PlayReporting.Track qs)throws Exception {
        javax.net.ssl.SSLContext.getDefault();
        java.util.List<Stub> calls=new java.util.ArrayList<>();
        java.net.URL.setURLStreamHandlerFactory(protocol->{
            if(java.util.Set.of("file","jar","jrt").contains(protocol))return null;
            check("https".equals(protocol),"Unexpected transport");
            return new java.net.URLStreamHandler(){
                @Override protected java.net.URLConnection openConnection(java.net.URL url){
                    check(java.util.Set.of("clientlog.music.163.com","stat6.y.qq.com","mcs.zijieapi.com").contains(url.getHost()),"Unexpected provider host");
                    Stub connection=new Stub(url);calls.add(connection);return connection;
                }
            };
        });
        check(!PlatformReportWire.netease(wy,"MUSIC_U=synthetic-fixture","0123456789abcdef0123456789abcdef",()->false)&&calls.isEmpty(),"opt-out before opening transport");
        check(PlatformReportWire.netease(wy,"MUSIC_U=synthetic-fixture; __csrf=test+csrf; NMTID=not-a-report-field","0123456789abcdef0123456789abcdef",()->true),"recognizes NetEase service response");
        Stub n=calls.get(0);
        check(n.getURL().getPath().equals("/eapi/feedback/weblog")&&"POST".equals(n.getRequestMethod())&&n.data.toString().matches("params=[0-9a-f]+"),"NetEase sends its encrypted form to the first-party playback endpoint");
        checkNetEaseEnvelope(n);
        PlatformReportWire.qq(wy,"17","93","fixture",()->true);
        Stub q=calls.get(1);
        check(q.getURL().getHost().equals("stat6.y.qq.com")&&q.getURL().getQuery().contains("Fplay_time=161")&&q.getRequestProperty("Cookie")==null,"QQ time transport never forwards authentication cookie");
        PlatformReportWire.sodaStatistics(new PlayReporting.Event(qs,PlayReporting.STATISTICS,PlayReporting.PROGRESS,200000,12000,5100,12345,false),"17","1234567890123456","17",()->true);
        Stub s=calls.get(2);
        check(s.getURL().getHost().equals("mcs.zijieapi.com")&&s.getRequestProperty("Cookie")==null&&s.getRequestProperty("X-SS-STUB").matches("[0-9A-F]{32}"),"Qishui statistics is separate from account-cookie transport");
    }
    private static void checkNetEaseEnvelope(Stub request)throws Exception{
        var cipher=javax.crypto.Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(javax.crypto.Cipher.DECRYPT_MODE,new javax.crypto.spec.SecretKeySpec("e82ckenh8dichen8".getBytes(java.nio.charset.StandardCharsets.US_ASCII),"AES"));
        byte[] encrypted=java.util.HexFormat.of().parseHex(request.data.toString().substring("params=".length()));
        String frame=new String(cipher.doFinal(encrypted),java.nio.charset.StandardCharsets.UTF_8),marker="-36cd479b6b5-";
        JSONObject header=new JSONObject(frame.substring(frame.indexOf(marker)+marker.length(),frame.lastIndexOf(marker))).getJSONObject("header");
        var cookies=new java.util.HashMap<String,String>();
        for(String cookie:request.getRequestProperty("Cookie").split("; ")){
            String[] pair=cookie.split("=",2);
            cookies.put(java.net.URLDecoder.decode(pair[0],java.nio.charset.StandardCharsets.UTF_8),java.net.URLDecoder.decode(pair[1],java.nio.charset.StandardCharsets.UTF_8));
        }
        check(cookies.keySet().equals(header.keySet()),"Cookie echoes the encrypted reporting header, not the raw login session");
        for(String field:header.keySet())check(JSONObject.quote(header.getString(field)).equals(cookies.get(field)),"Matching field encoding: "+field);
        check(header.getString("MUSIC_U").equals("synthetic-fixture")&&header.getString("__csrf").equals("test+csrf")&&!cookies.containsKey("NMTID"),"only the intended account fields are used");
    }
    private static final class Stub extends javax.net.ssl.HttpsURLConnection {
        final java.io.ByteArrayOutputStream data=new java.io.ByteArrayOutputStream();
        Stub(java.net.URL url){super(url);}
        @Override public void connect(){throw new AssertionError("No external I/O permitted");}
        @Override public boolean usingProxy(){return false;}
        @Override public void disconnect(){}
        @Override public int getResponseCode(){return 200;}
        @Override public java.io.OutputStream getOutputStream(){return data;}
        @Override public java.io.InputStream getInputStream(){return new java.io.ByteArrayInputStream(new byte[]{123,34,99,111,100,101,34,58,50,48,48,125});}
        @Override public String getCipherSuite(){return "fixture";}
        @Override public java.security.cert.Certificate[] getLocalCertificates(){return null;}
        @Override public java.security.cert.Certificate[] getServerCertificates(){return null;}
    }
}
