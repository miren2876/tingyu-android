package app.tingyu.music;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** Signed track_v2 metadata is shared by the resolver and lyrics; never passed to source plugins. */
final class QishuiPlayback {
    private static final Map<String,JSONObject> CACHE=new LinkedHashMap<>();
    private static final Map<String,byte[]> KEYS=new LinkedHashMap<>();
    private QishuiPlayback(){}
    static synchronized byte[] keyFor(String url){byte[] key=KEYS.get(url);return key==null?null:key.clone();}
    static boolean configured(Context context){return !context.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).getString("url","").trim().isEmpty();}
    static JSONObject metadata(Context context,Library.Track track,String session)throws Exception{
        String cacheKey=track.source+":"+Integer.toHexString(session.hashCode());
        synchronized(CACHE){JSONObject old=CACHE.get(cacheKey);if(old!=null&&System.currentTimeMillis()-old.optLong("_cached")<60000)return old;}
        String device=context.getSharedPreferences("qishui_login_device",Context.MODE_PRIVATE).getString("device","");
        if(!device.matches("[0-9]{10,20}"))throw new IOException("请先扫码关联汽水账号以建立设备身份。");
        String route="/luna/pc/track_v2?aid=386088&app_name=luna_pc&version_name=3.5.2&version_code=30050200&device_platform=windows&channel=official&region=cn&device_id="+device+"&iid="+device+"&fp="+device+"&track_id="+PlatformCatalog.enc(track.source)+"&media_type=track";
        String body=new JSONObject().put("track_id",track.source).put("media_type","track").toString();
        Map<String,String> headers=PlatformAccounts.signLuna(context,"https://api.qishui.com"+route,body,session);
        JSONObject reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,route,session,body,2*1024*1024,"LunaPC/3.5.2(432650163)",headers);
        if(reply.optInt("status_code",0)!=0)throw new IOException("汽水官方播放接口拒绝请求（"+reply.optInt("status_code")+"）。");
        if(reply.optJSONObject("track_player")==null)throw new IOException("汽水没有返回该曲目的授权播放信息。");
        reply.put("_cached",System.currentTimeMillis());synchronized(CACHE){CACHE.put(cacheKey,reply);while(CACHE.size()>8)CACHE.remove(CACHE.keySet().iterator().next());}return reply;
    }
    static List<PlatformCatalog.Media> choices(Context context,Library.Track track,String session)throws Exception{
        JSONObject reply=metadata(context,track,session),player=reply.getJSONObject("track_player");
        JSONObject model=player.optJSONObject("video_model");if(model==null)model=new JSONObject(player.optString("video_model","{}"));
        JSONArray rows=model.optJSONArray("video_list");List<PlatformCatalog.Media> out=new ArrayList<>();
        double duration=model.optDouble("video_duration",0);boolean partial=duration>0&&track.duration>0&&duration*1000<track.duration-2000;
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String url=row.optString("main_url");if(!PlatformCatalog.publicMedia(url)||url.contains("mime_type=video"))continue;
            JSONObject meta=row.optJSONObject("video_meta"),enc=row.optJSONObject("encrypt_info");
            if(enc!=null&&enc.optBoolean("encrypt")){
                if(partial)continue;
                if(!"cenc-aes-ctr".equals(enc.optString("encryption_method")))continue;
                byte[] key=QishuiAudio.key(enc.optString("spade_a"));synchronized(QishuiPlayback.class){KEYS.put(url,key);while(KEYS.size()>64)KEYS.remove(KEYS.keySet().iterator().next());}
            }
            String codec=meta==null?"":meta.optString("codec_type",meta.optString("format"));
            StreamQuality tier="flac".equalsIgnoreCase(codec)?StreamQuality.FLAC:StreamQuality.fromBitrate(meta==null?0:meta.optInt("bitrate"));
            String note=partial?"汽水当前账号只提供约 "+Math.round(duration)+" 秒试听。":"";
            out.add(new PlatformCatalog.Media(url,PlatformCatalog.MEDIA_HEADERS_QS,note,tier));
        }
        if(out.isEmpty())throw new IOException("汽水未提供可用的授权音频档位。");return out;
    }
    static PlatformCatalog.LyricText lyrics(Context context,Library.Track track,String session)throws Exception{
        JSONObject lyric=metadata(context,track,session).optJSONObject("lyric");if(lyric==null)return new PlatformCatalog.LyricText("","");
        JSONObject trans=lyric.optJSONObject("translations");String extra="";
        if(trans!=null)for(String name:new String[]{"cn","zh","zh-CN"})if(!trans.optString(name).isEmpty()){extra=PlatformCatalog.timeLyrics(trans.optString(name));break;}
        return new PlatformCatalog.LyricText(PlatformCatalog.timeLyrics(lyric.optString("content")),extra);
    }
}
