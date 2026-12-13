package app.tingyu.music;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.util.Arrays;
import java.util.Collections;
import javax.xml.parsers.DocumentBuilderFactory;
import org.json.JSONObject;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Off-device checks of the production handshake framing, result filter and network broker. */
public final class LxIsolateContractCheck {
    private interface Case {void run()throws Exception;}
    private static void check(boolean valid,String why){if(!valid)throw new AssertionError(why);}
    private static void reject(Case call,String why)throws Exception{
        try{call.run();throw new AssertionError(why);}catch(IOException expected){}
    }
    private static int connections;
    public static void main(String[] args)throws Exception{
        DocumentBuilderFactory xml=DocumentBuilderFactory.newInstance();xml.setNamespaceAware(true);
        xml.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
        NodeList services=xml.newDocumentBuilder().parse(new java.io.File(args[0])).getElementsByTagName("service");
        String android="http://schemas.android.com/apk/res/android";Element isolate=null;
        for(int i=0;i<services.getLength();i++){
            Element row=(Element)services.item(i);
            if(".LxIsolateService".equals(row.getAttributeNS(android,"name")))isolate=row;
        }
        check(isolate!=null&&"true".equals(isolate.getAttributeNS(android,"isolatedProcess"))
            &&"false".equals(isolate.getAttributeNS(android,"exported"))
            &&isolate.getElementsByTagName("intent-filter").getLength()==0,"isolated service is private");
        check(LxWire.DEADLINE_MS>0&&LxWire.DEADLINE_MS<=30000&&LxWire.MAX_REQUESTS==120,"fixed job budget");
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        LxWire writer=new LxWire(new ByteArrayInputStream(new byte[0]),buffer);
        reject(()->writer.writeText("听屿",3),"limit counts UTF-8 bytes");
        check(buffer.size()==0,"invalid input emitted no partial frame");
        writer.writeText("听屿",32);writer.out.writeByte(LxWire.RESULT);writer.writeBytes(new byte[]{0,-1,10},16);
        LxWire reader=new LxWire(new ByteArrayInputStream(buffer.toByteArray()),new ByteArrayOutputStream());
        check("听屿".equals(reader.readText(32))&&reader.in.readUnsignedByte()==LxWire.RESULT
            &&Arrays.equals(new byte[]{0,-1,10},reader.readBytes(16)),"text and bytes retain their framing");
        for(int invalid:new int[]{-1,Integer.MAX_VALUE,5}){
            ByteArrayOutputStream bad=new ByteArrayOutputStream();new DataOutputStream(bad).writeInt(invalid);
            LxWire malformed=new LxWire(new ByteArrayInputStream(bad.toByteArray()),new ByteArrayOutputStream());
            reject(()->malformed.readBytes(4),"invalid or truncated frame cannot allocate outside its limit");
        }
        JSONObject value=new JSONObject().put("url","https://publisher.example/audio.wav").put("type","flac").put("extra","fixture");
        JSONObject cleaned=LxPlaybackClient.cleanResult("play",value).getJSONObject("value");
        check(cleaned.length()==2&&"flac".equals(cleaned.optString("type")),"isolated result has no opaque extras");
        reject(()->LxPlaybackClient.cleanResult("play",new JSONObject().put("url","file:///fixture.wav")),"invalid media scheme fails closed");
        JSONObject inspectValue=new JSONObject().put("name","Fixture LX").put("version","1.0")
            .put("providers",new org.json.JSONArray().put(new JSONObject().put("key","wy").put("name","网易云").put("quality","flac")
                .put("qualitys",new org.json.JSONArray().put("flac")).put("lyric",true).put("untrusted","drop")));
        JSONObject inspect=LxPlaybackClient.cleanResult("inspect",inspectValue).getJSONObject("value");
        check(inspect.getJSONArray("providers").length()==1&&!inspect.toString().contains("untrusted"),"inspect projects only known provider fields");
        reject(()->LxPlaybackClient.cleanResult("inspect",new JSONObject().put("providers",new org.json.JSONArray())),"empty inspect cannot pass");
        JSONObject lyric=LxPlaybackClient.cleanResult("lyric",new JSONObject().put("text","[00:01]fixture").put("translation","translation"))
            .getJSONObject("value");
        check("[00:01]fixture".equals(lyric.optString("text"))&&"translation".equals(lyric.optString("translation")),"lyric projection");
        reject(()->LxPlaybackClient.cleanResult("lyric",new JSONObject().put("text","")),"empty lyric fails closed");
        URL.setURLStreamHandlerFactory(protocol->"http".equals(protocol)?new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL url){
                connections++;
                return new HttpURLConnection(url){
                    public void connect(){} public void disconnect(){} public boolean usingProxy(){return false;}
                    public int getResponseCode(){return 200;}
                    public ByteArrayInputStream getInputStream(){return new ByteArrayInputStream(new byte[]{1,2,3});}
                };
            }
        }:null);
        JSONObject supported=new JSONObject().put("method","get");
        check(LxPlaybackClient.http("http://publisher.example/api",supported,Collections.singleton("publisher.example")).bytes.length==3,"broker forwards approved requests");
        reject(()->LxPlaybackClient.http("http://other.example/api",supported,Collections.singleton("publisher.example")),"worker cannot widen the frozen scope");
        reject(()->LxPlaybackClient.http("http://publisher.example/api",supported,Collections.emptySet()),"empty scope is offline");
        check(connections==1,"denials occur before opening a connection");
        System.out.println("PASS LX isolation contract: private service, bounded framed I/O, filtered terminal data and approved broker only.");
    }
}
