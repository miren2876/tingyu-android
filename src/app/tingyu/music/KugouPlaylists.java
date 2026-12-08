package app.tingyu.music;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Published playlist metadata, using the official mobile directory and desktop preview. */
final class KugouPlaylists {
    private static final String MOBILE="https://m.kugou.com", WEB="https://www.kugou.com";
    private static final Set<String> HOSTS=Collections.singleton("kugou.com");
    private static final Pattern LINK=Pattern.compile("^/(?:yy/special/single/([1-9][0-9]{0,21})\\.html|plist/list/([1-9][0-9]{0,21})/?)$");
    private static final Pattern TRACKS=Pattern.compile("\\bvar\\s+data\\s*=\\s*(?=\\[)");
    private static final Pattern META=Pattern.compile("\\bspecialData\\s*=\\s*(?=\\{)");
    private KugouPlaylists(){}

    static boolean shareHost(String h){return "kugou.com".equals(h)||"www.kugou.com".equals(h)||"m.kugou.com".equals(h);}
    static String idInLink(URI uri){
        if(!shareHost(String.valueOf(uri.getHost()).toLowerCase(Locale.ROOT)))return "";
        Matcher m=LINK.matcher(uri.getRawPath()==null?"":uri.getRawPath());
        return m.matches()?(m.group(1)==null?m.group(2):m.group(1)):"";
    }
    static JSONArray directory()throws IOException,JSONException{
        JSONObject root=new JSONObject(get(MOBILE+"/plist/index?json=true",1024*1024));
        JSONObject list=PlatformCatalog.obj(PlatformCatalog.obj(root,"plist"),"list");
        JSONArray rows=list==null?null:list.optJSONArray("info");
        if(rows==null)throw new IOException("酷狗没有返回公开歌单目录。");
        return rows;
    }
    static AudiusCatalog.Result detail(String id,int limit)throws IOException,JSONException{
        if(!PlatformCatalog.songId(id))throw new IOException("酷狗歌单 ID 无效。");
        return parse(get(WEB+"/yy/special/single/"+id+".html",2*1024*1024),id,limit);
    }
    static AudiusCatalog.Result parse(String text,String id,int limit)throws IOException,JSONException{
        Matcher tracks=TRACKS.matcher(text),meta=META.matcher(text);
        if(!tracks.find()||!meta.find(tracks.end()))throw new IOException("酷狗未返回该歌单的公开预览。");
        int from=tracks.end(),end=meta.start();
        String properties=text.substring(meta.end(),Math.min(text.length(),meta.end()+2048));
        if(!id.equals(value(properties,"specialId")))throw new IOException("酷狗返回的歌单标识不一致。");
        Object data=new JSONTokener(text.substring(from,end)).nextValue();
        if(!(data instanceof JSONArray))throw new IOException("酷狗歌单预览格式无效。");
        JSONArray rows=(JSONArray)data;
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<rows.length()&&out.size()<limit;i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String hash=row.optString("hash").toLowerCase(Locale.ROOT);
            if(!PlatformCatalog.trackId(PlatformCatalog.KG,hash))continue;
            String title=Library.label(row.optString("songname",row.optString("audio_name")),"",160);
            if(title.isEmpty())continue;
            String artist=TrackCredits.names(row,"singername","author_name");
            int ms=Math.max(0,Math.min(24*60*60*1000,row.optInt("duration",row.optInt("timelength"))));
            Library.Track track=Library.networkTrack(PlatformCatalog.KG,hash,title,artist.isEmpty()?"未知歌手":artist,ms);
            String art=PlatformCatalog.templateArt(PlatformCatalog.unionArt(row),240);
            out.putIfAbsent(hash,art.isEmpty()?track:track.withArtwork(art));
        }
        if(out.isEmpty())throw new IOException("酷狗歌单没有可预览的曲目。");
        // shortcut: the public page may expose only the first tracks; extend only when public pagination is verified.
        return new AudiusCatalog.Result(Library.label(value(properties,"specialName"),"酷狗公开歌单",100),new ArrayList<>(out.values()),rows.length()-out.size())
            .withCover(value(properties,"specialImg"));
    }
    private static String value(String properties,String key)throws JSONException{
        Matcher m=Pattern.compile("(?m)^\\s*"+key+"\\s*:\\s*(\"(?:[^\"\\\\\\r\\n]|\\\\.)*\")").matcher(properties);
        return m.find()?String.valueOf(new JSONTokener(m.group(1)).nextValue()):"";
    }
    private static String get(String url,int size)throws IOException{
        return PublicHttps.get(url,HOSTS,null,size,"application/json, text/html, */*").utf8();
    }
}
