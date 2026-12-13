package app.tingyu.music;

import java.io.IOException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Qishui's car-side open API: the default feed (默认模式 and its scenes) with full-length audio.
 * Reads need only the public client token, no account and no request signature.
 */
final class QishuiCar {
    private QishuiCar(){}
    private static final String OPEN="https://open.douyin.com";
    private static final String API="https://open.qishui.com";
    private static final String PATH="/api/luna/v1/platform";
    private static final String UA="LunaOpenSDK/1.0.10";
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final String DEVICE=deviceId();
    private static String token="";
    private static long tokenAt=0;

    static JSONArray scenes()throws IOException,JSONException{
        JSONObject body=call("/feed/mode/","{}");
        JSONArray blocks=body.optJSONArray("feed_mode_block");
        JSONArray out=new JSONArray();
        for(int i=0;i<(blocks==null?0:blocks.length());i++){
            JSONObject block=blocks.optJSONObject(i);if(block==null)continue;
            String group=Library.label(block.optString("title"),"",40);
            JSONArray modes=block.optJSONArray("feed_mode");
            for(int m=0;m<(modes==null?0:modes.length());m++){
                JSONObject item=modes.optJSONObject(m);if(item==null)continue;
                JSONObject entity=item.optJSONObject("entity");if(entity==null)continue;
                JSONObject mode=entity.optJSONObject("feed_mode");if(mode==null)continue;
                JSONObject scene=mode.optJSONObject("scene_mode");
                String id=scene==null?"":scene.optString("scene_mode_id");
                String name=Library.label(mode.optString("text"),"",40);
                if(id.isEmpty()||name.isEmpty())continue;
                out.put(new JSONObject().put("id",id).put("title",name).put("group",group));
            }
        }
        return out;
    }

    /** sceneId empty/null asks for the plain default feed. */
    static List<Library.Track> songs(String sceneId,int count)throws IOException,JSONException{
        // The car endpoint caps usefully at 30 per call; 50 comes back with a handful.
        int want=Math.max(1,Math.min(30,count));
        JSONObject preference=new JSONObject().put("scene_mode_id",sceneId==null||sceneId.isEmpty()?JSONObject.NULL:Integer.valueOf(sceneId))
            .put("scene_mode_select_time",sceneId==null||sceneId.isEmpty()?JSONObject.NULL:Long.valueOf(System.currentTimeMillis()))
            .put("preference_mode",JSONObject.NULL).put("total_request_count",1)
            .put("preference_mode_request_count",1).put("current_mode_request_count",1);
        JSONObject body=new JSONObject().put("played_media",new JSONArray()).put("is_first_request",true)
            .put("with_client_cache",false).put("is_did_first_request",false).put("count",want)
            .put("feed_preference",preference);
        JSONObject data=call("/feed/song-tab/",body.toString());
        JSONArray items=data.optJSONArray("items");
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<(items==null?0:items.length())&&out.size()<want;i++){
            Library.Track track=track(items.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.id,track);
        }
        return new ArrayList<>(out.values());
    }

    /** The PC feed is account-personalised once a session cookie is sent, but it carries no playable url. */
    static List<Library.Track> pcSongs(String session,int count)throws IOException,JSONException{
        int want=Math.max(1,Math.min(30,count));
        JSONObject preference=new JSONObject().put("scene_mode_id",JSONObject.NULL).put("scene_mode_select_time",JSONObject.NULL)
            .put("preference_mode",JSONObject.NULL).put("total_request_count",1)
            .put("preference_mode_request_count",1).put("current_mode_request_count",1);
        JSONObject body=new JSONObject().put("played_media",new JSONArray()).put("is_first_request",true)
            .put("with_client_cache",false).put("is_did_first_request",false).put("count",want)
            .put("feed_preference",preference);
        JSONObject root=PlatformCatalog.post(PlatformCatalog.QS,"/luna/pc/feed/song-tab?"+pcParams(),session,body.toString(),4*1024*1024);
        JSONArray items=root.optJSONArray("items");
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<(items==null?0:items.length())&&out.size()<want;i++){
            JSONObject item=items.optJSONObject(i);if(item==null)continue;
            JSONObject entity=item.optJSONObject("entity");if(entity==null)continue;
            JSONObject wrapper=entity.optJSONObject("track_wrapper");
            JSONObject row=wrapper==null?null:wrapper.optJSONObject("track");
            if(row==null)continue;
            Library.Track track=PlatformCatalog.track(PlatformCatalog.QS,row);
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        return new ArrayList<>(out.values());
    }
    private static String pcParams()throws IOException{
        String device=DEVICE;
        Map<String,String> values=new LinkedHashMap<>();
        values.put("aid","386088");values.put("app_name","luna_pc");values.put("region","cn");
        values.put("geo_region","cn");values.put("os_region","cn");values.put("device_platform","windows");
        values.put("version_code","30000000");values.put("version_name","3.0.0");values.put("channel","official");
        values.put("build_mode","master");values.put("ac","wifi");values.put("tz_name","Asia/Shanghai");
        values.put("device_id",device);values.put("fp",device);values.put("iid",device);
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> entry:values.entrySet()){
            if(out.length()>0)out.append('&');
            out.append(PlatformCatalog.enc(entry.getKey())).append('=').append(PlatformCatalog.enc(entry.getValue()));
        }
        return out.toString();
    }
    static Library.Track track(JSONObject item){
        if(item==null)return null;
        JSONObject entity=item.optJSONObject("entity");
        JSONObject media=entity==null?null:entity.optJSONObject("media");
        JSONObject node=media==null?null:media.optJSONObject("track_entity");
        if(node==null)node=item.optJSONObject("track_entity");
        if(node==null)return null;
        JSONObject base=node.optJSONObject("base_info");
        if(base==null)base=node;
        String id=base.optString("id",node.optString("id"));
        String title=base.optString("name",base.optString("title"));
        if(id.isEmpty()||title.isEmpty())return null;
        String artist=sodaArtists(node.optJSONObject("related_info"));
        int duration=base.optInt("duration_ms",base.optInt("duration",0));
        if(duration>0&&duration<3600)duration*=1000;
        // The car feed's own audio url is CENC-encrypted (sample entry "enca"), so playing it is silence.
        // Keep the row as a normal Qishui reference: playback then goes through the usual chain —
        // enabled LX/source scripts first, otherwise the public preview — instead of a dead direct url.
        String cover=PlatformCatalog.qsImage(node.optJSONObject("display_info")==null?null:node.optJSONObject("display_info").optJSONObject("cover_url"));
        return Library.networkTrack(PlatformCatalog.QS,id,Library.label(title,"",160),
            artist.isEmpty()?"未知歌手":artist,duration).withArtwork(cover);
    }

    /** Car tracks carry performers in related_info.artist_links, not in base_info. */
    private static String searchCover(JSONObject track){
        if(track==null)return "";
        String cover=coverNode(track.optJSONObject("display_info"));
        if(cover.isEmpty())cover=coverNode(track.optJSONObject("album"));
        if(cover.isEmpty())cover=coverNode(track.optJSONObject("base_info"));
        if(cover.isEmpty())cover=coverNode(track.optJSONObject("cover"));
        return cover;
    }
    private static String coverNode(JSONObject node){
        if(node==null)return "";
        JSONObject image=node.optJSONObject("cover_url");if(image==null)image=node.optJSONObject("url_cover");if(image==null)image=node.optJSONObject("cover");
        String cover=PlatformCatalog.qsImage(image);if(!cover.isEmpty())return cover;
        cover=PlatformCatalog.qsImage(node);return cover;
    }
    private static String sodaArtists(JSONObject related){
        if(related==null)return "";
        JSONArray links=related.optJSONArray("artist_links");
        StringBuilder out=new StringBuilder();
        for(int i=0;i<(links==null?0:links.length())&&out.length()<80;i++){
            JSONObject row=links.optJSONObject(i);if(row==null)continue;
            String name=Library.label(row.optString("name",row.optString("simple_display_name")),"",40);
            if(name.isEmpty())continue;
            if(out.length()>0)out.append('、');
            out.append(name);
        }
        return out.toString();
    }
    /** player_info.full.video_model_info.video_model is a JSON string holding the playable list. */
    private static String audio(JSONObject node){
        JSONObject player=node.optJSONObject("player_info");
        for(String variant:new String[]{"full","preview"}){
            JSONObject info=player==null?null:player.optJSONObject(variant);
            JSONObject model=info==null?null:info.optJSONObject("video_model_info");
            if(model==null)continue;
            String raw=model.optString("video_model");
            if(raw.isEmpty())continue;
            try{
                JSONObject parsed=new JSONObject(raw);
                JSONArray list=parsed.optJSONArray("video_list");
                // The list mixes renditions: the video one has no audio track, so playing it looks like
                // "progress moves, no sound". Prefer an audio_mp4 rendition and only then fall back.
                String audioPick="",anyPick="";int audioRate=-1;
                for(int i=0;i<(list==null?0:list.length());i++){
                    JSONObject row=list.optJSONObject(i);if(row==null)continue;
                    String main=row.optString("main_url",row.optString("backup_url",""));
                    if(main.isEmpty())continue;
                    if(anyPick.isEmpty())anyPick=main;
                    boolean audio=main.contains("mime_type=audio")||main.contains("audio_mp4");
                    if(!audio)continue;
                    int rate=row.optInt("br",row.optInt("bitrate",0));
                    if(rate>audioRate){audioRate=rate;audioPick=main;}
                }
                String best=audioPick.isEmpty()?anyPick:audioPick;
                if(!best.isEmpty()){
                    Diagnostics.log("qishui-feed","audio="+(!audioPick.isEmpty())+" "+best.substring(0,Math.min(60,best.length())));
                    return PlatformCatalog.artUrl(best);
                }
            }catch(JSONException ignored){}
        }
        return "";
    }

    static IOException recommendationFailure(String stage,Exception failure){
        String reason=failure instanceof java.net.SocketTimeoutException?"超时。":
            failure instanceof java.net.UnknownHostException?"失败：无法解析服务域名。":
            failure instanceof javax.net.ssl.SSLException?"失败：未能建立安全连接。":
            failure instanceof java.net.ConnectException?"失败：无法连接服务。":
            failure instanceof JSONException?"失败：平台返回格式异常。":"失败：平台暂未返回可用结果。";
        return new IOException(stage+reason,failure);
    }

    private static JSONObject call(String path,String body)throws IOException,JSONException{
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("Content-Type","application/json");
        headers.put("Accept","application/json");
        try{headers.put("access-token",token());}
        catch(IOException|JSONException e){throw recommendationFailure("准备汽水推荐连接",e);}
        String stage=path.equals("/feed/mode/")?"读取汽水场景":"读取汽水推荐曲目";
        String url=OPEN+PATH+path+"?"+params("");
        try{
            JSONObject root=new JSONObject(PublicHttps.post(url,java.util.Collections.singleton("open.douyin.com"),headers,body,4*1024*1024,"application/json").utf8());
            JSONObject data=root.optJSONObject("data");
            if(data==null)throw new IOException("平台未提供推荐数据。");
            return data;
        }catch(IOException|JSONException e){throw recommendationFailure(stage,e);}
    }

    private static synchronized String token()throws IOException,JSONException{
        if(!token.isEmpty()&&System.currentTimeMillis()-tokenAt<30*60*1000L)return token;
        String url=API+PATH+"/client/token/get/?"+params("&trigger_type=cold_start");
        String response=PublicHttps.get(url,java.util.Collections.singleton("open.qishui.com"),2*1024*1024,"application/json").utf8();
        JSONObject root=new JSONObject(response);
        JSONObject data=root.optJSONObject("data");
        String value=data==null?root.optString("client_token"):data.optString("client_token");
        if(value.isEmpty())throw new IOException("汽水默认模式拿不到匿名令牌。");
        token=value;tokenAt=System.currentTimeMillis();
        return token;
    }

    private static String params(String extra)throws IOException{
        Map<String,String> values=new LinkedHashMap<>();
        values.put("aid","765213");values.put("app_id","765213");values.put("app_name","byte_autoservice_lite");
        values.put("version_code","100010");values.put("version_name","1.0.10");values.put("channel","bydSong");
        values.put("sdk_aid","753999");values.put("caller_name","luna_open_sdk");values.put("sdk_version_code","100000100");
        values.put("sdk_version_name","0.0.1");values.put("sdk_channel","Test");values.put("vehicle_type","BYD");
        values.put("device_brand","BYD");values.put("device_type","BYD");values.put("device_platform","android");
        values.put("resolution","1920x1080");values.put("os_version","13");values.put("ac","wifi");
        values.put("device_id",DEVICE);values.put("did",DEVICE);values.put("iid",DEVICE);
        values.put("vehicle_id","qishui-"+DEVICE);
        values.put("_timestamp",String.valueOf(System.currentTimeMillis()/1000));
        values.put("_nonce",String.valueOf(RANDOM.nextInt(65536)));
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> entry:values.entrySet()){
            if(out.length()>0)out.append('&');
            out.append(PlatformCatalog.enc(entry.getKey())).append('=').append(PlatformCatalog.enc(entry.getValue()));
        }
        return out+(extra==null?"":extra);
    }

    /** Anonymous open-platform track search; the same client token the car feed already uses. */
    static JSONObject search(String query,String type,String cursor,int limit)throws IOException,JSONException{
        String q=Library.label(query,"",100);
        if(q.isEmpty())throw new IOException("搜索关键词为空。");
        String token=token();
        JSONObject body=new JSONObject().put("q",q).put("search_type",type)
            .put("cursor",cursor==null||cursor.isEmpty()?"0":cursor).put("search_method","input").put("search_scene","main");
        String url=OPEN+PATH+"/search/?"+params("&access_token="+PlatformCatalog.enc(token));
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("Content-Type","application/json");
        headers.put("Accept","application/json");
        headers.put("access-token",token);
        JSONObject root=new JSONObject(PublicHttps.post(url,java.util.Collections.singleton("open.douyin.com"),headers,body.toString(),4*1024*1024,"application/json").utf8());
        JSONObject data=root.optJSONObject("data");
        if(data==null)throw new IOException("汽水搜索没有返回结果。");
        JSONArray groups=data.optJSONArray("result_groups");
        JSONArray rows=new JSONArray();boolean more=false;
        for(int g=0;groups!=null&&g<groups.length();g++){
            JSONObject group=groups.optJSONObject(g);if(group==null)continue;
            JSONArray items=group.optJSONArray("data");
            for(int i=0;items!=null&&i<items.length()&&rows.length()<limit;i++){
                JSONObject item=items.optJSONObject(i);if(item!=null)rows.put(item);
            }
            more=more||group.optBoolean("has_more");
        }
        return new JSONObject().put("rows",rows).put("more",more);
    }
    static JSONObject searchArtist(JSONObject item){
        try{
            JSONObject entity=item==null?null:item.optJSONObject("entity");
            JSONObject artist=entity==null?null:entity.optJSONObject("artist");
            JSONObject base=artist==null?null:artist.optJSONObject("base_info");
            if(base==null)return null;
            String id=base.optString("id"),title=Library.label(base.optString("full_display_name",base.optString("name")),"",100);
            if(!PlatformCatalog.songId(id)||title.isEmpty())return null;
            return new JSONObject().put("id",id).put("title",title).put("platform",PlatformCatalog.QS).put("kind","artist")
                .put("artwork",PlatformCatalog.qsImage(base.optJSONObject("url_avatar")))
                .put("subtitle","汽水 · "+base.optInt("count_tracks",0)+" 首");
        }catch(Exception e){return null;}
    }
    static JSONObject searchPlaylist(JSONObject item){
        try{
            JSONObject entity=item==null?null:item.optJSONObject("entity");
            JSONObject list=entity==null?null:entity.optJSONObject("playlist");
            JSONObject base=list==null?null:list.optJSONObject("base_info");
            if(base==null)return null;
            String id=base.optString("id"),title=Library.label(base.optString("title"),"",100);
            if(!PlatformCatalog.songId(id)||title.isEmpty())return null;
            return new JSONObject().put("id",id).put("title",title).put("platform",PlatformCatalog.QS).put("kind","playlist")
                .put("artwork","").put("subtitle","汽水歌单");
        }catch(Exception e){return null;}
    }
    static Library.Track searchTrack(JSONObject item){
        try{
            JSONObject entity=item==null?null:item.optJSONObject("entity");
            JSONObject track=entity==null?null:entity.optJSONObject("track");
            if(track==null)return null;
            JSONObject base=track.optJSONObject("base_info");
            String id=base==null?"":base.optString("id",entity.optString("id"));
            String title=Library.label(base==null?"":base.optString("name"),"",160);
            if(!PlatformCatalog.songId(id)||title.isEmpty())return null;
            String artist="";
            JSONObject related=track.optJSONObject("related_info");
            JSONArray links=related==null?null:related.optJSONArray("artist_links");
            StringBuilder names=new StringBuilder();
            for(int i=0;links!=null&&i<links.length();i++){
                String name=Library.label(links.optJSONObject(i)==null?"":links.optJSONObject(i).optString("name"),"",40);
                if(name.isEmpty())continue;
                if(names.length()>0)names.append(" / ");
                names.append(name);
            }
            artist=names.length()==0?"未知歌手":names.toString();
            String cover=searchCover(track);
            return Library.networkTrack(PlatformCatalog.QS,id,title,artist,base==null?0:base.optInt("duration_ms",0)).withArtwork(cover);
        }catch(Exception e){return null;}
    }
    private static String deviceId(){
        StringBuilder id=new StringBuilder().append(9);
        while(id.length()<19)id.append(RANDOM.nextInt(10));
        return id.toString();
    }
}
