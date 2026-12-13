package app.tingyu.music;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import java.util.*;
import javax.net.ssl.HttpsURLConnection;
import org.json.*;

/** Exercise the actual share-ID reader across the old 500 and 1200 limits, with no platform/phone access. */
public final class LargePlaylistImportCheck {
    private static final int TOTAL=1273;
    private static final List<Integer> pages=new ArrayList<>();
    private static void require(boolean expected,String name){if(!expected)throw new AssertionError(name);}
    public static void main(String[] args)throws Exception{
        javax.net.ssl.SSLContext.getDefault();
        URL.setURLStreamHandlerFactory(protocol->{
            if(Set.of("file","jar","jrt").contains(protocol))return null;
            require(protocol.equals("https"),"HTTPS only");
            return new URLStreamHandler(){@Override protected URLConnection openConnection(URL url){
                require(url.getHost().equals("u.y.qq.com")&&url.getPath().equals("/cgi-bin/musicu.fcg"),"only QQ Music endpoint");
                return new Stub(url);
            }};
        });
        AudiusCatalog.Result result=PlatformCatalog.importPlaylist("2031","qq");
        if(args.length==1&&args[0].equals("baseline")){
            require(result.tracks.size()==500&&result.skipped==773,"baseline stops at 500");
            System.out.println("REPRODUCED: 100 returned only the first 500 of 1273 tracks");return;
        }
        require(result.tracks.size()==TOTAL&&result.skipped==0,"all available pages are returned");
        require(result.tracks.get(500).source.equals(mid(500))&&result.tracks.get(TOTAL-1).source.equals(mid(TOTAL-1)),"stable order past former limit");
        require(pages.size()==26&&pages.get(pages.size()-1)==1250,"requests finish without another page");
        require(result.cover.equals("https://p.qpic.cn/music_cover/offline/600"),"platform metadata keeps cover");
        var limit=Library.class.getDeclaredField("TRACK_LIMIT");limit.setAccessible(true);
        require(PlatformCatalog.MAX_TRACKS==limit.getInt(null),"original total-library safety bound stays authoritative");
        System.out.println("PASS: public QQ playlist imports 1273 tracks in order, bounded page size and same total-library limit");
    }
    private static String mid(int index){return String.format(Locale.ROOT,"%014d",index+1);}
    private static final class Stub extends HttpsURLConnection {
        final ByteArrayOutputStream sent=new ByteArrayOutputStream();
        Stub(URL url){super(url);}
        @Override public void connect(){throw new AssertionError("No network allowed");}
        @Override public void disconnect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public int getResponseCode(){return 200;}
        @Override public OutputStream getOutputStream(){return sent;}
        @Override public Map<String,List<String>> getHeaderFields(){return Map.of();}
        @Override public InputStream getInputStream(){
            JSONObject param=new JSONObject(sent.toString(StandardCharsets.UTF_8)).getJSONObject("req").getJSONObject("param");
            int start=param.getInt("song_begin"),size=param.getInt("song_num");
            require(size>=1&&size<=50&&getRequestProperty("Cookie")==null&&!getInstanceFollowRedirects(),"page size and public read boundaries");pages.add(start);
            JSONArray batch=new JSONArray();
            for(int i=start;i<Math.min(TOTAL,start+size);i++)batch.put(new JSONObject().put("mid",mid(i)).put("title","曲目"+(i+1)).put("interval",180));
            JSONObject info=new JSONObject().put("title","完整测试歌单").put("picurl","https://p.qpic.cn/music_cover/offline/600");
            JSONObject data=new JSONObject().put("dirinfo",info).put("total_song_num",TOTAL).put("songlist",batch).put("hasmore",start+size<TOTAL);
            JSONObject result=new JSONObject().put("code",0).put("req",new JSONObject().put("code",0).put("data",data));
            return new ByteArrayInputStream(result.toString().getBytes(StandardCharsets.UTF_8));
        }
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
}
