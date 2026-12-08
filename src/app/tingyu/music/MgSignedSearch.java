package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** MiGu playlist search. The jadeite endpoint rejects requests without its time-based signature. */
final class MgSignedSearch {
    private MgSignedSearch(){}
    // Fixed per-client salt pair the shipped app uses; not a user secret.
    private static final String DEVICE_ID="963B7AA0D21511ED807EE5846EC87D20";
    private static final String SALT="6cdc72a439cef99a3418d2a78aa28c73yyapp2d16148780a1dcc7408e06336b98cfd50";

    static String sign(String keyword,String time)throws IOException{
        try{
            MessageDigest md5=MessageDigest.getInstance("MD5");
            byte[] digest=md5.digest((keyword+SALT+DEVICE_ID+time).getBytes(StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder(32);
            for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&255));
            return out.toString();
        }catch(java.security.NoSuchAlgorithmException e){throw new IOException("签名算法不可用。",e);}
    }

    static JSONArray playlists(String query,int page,int limit)throws IOException,JSONException{
        String q=Library.label(query,"",100);
        if(q.isEmpty()||page<1||page>30)throw new IOException("搜索参数无效。");
        String time=String.valueOf(System.currentTimeMillis());
        JSONObject switchOn=new JSONObject().put("song",0).put("album",0).put("singer",0).put("tagSong",0)
            .put("mvSong",0).put("bestShow",0).put("songlist",1).put("lyricSong",0);
        String url="https://jadeite.migu.cn/music_search/v3/search/searchAll?isCorrect=1&isCopyright=1&searchSwitch="
            +PlatformCatalog.enc(switchOn.toString())+"&pageSize="+limit+"&text="+PlatformCatalog.enc(q)
            +"&pageNo="+page+"&sort=0&sid=USS";
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("uiVersion","A_music_3.6.1");headers.put("deviceId",DEVICE_ID);headers.put("timestamp",time);
        headers.put("sign",sign(q,time));headers.put("channel","0146921");headers.put("Accept","application/json");
        JSONObject body=new JSONObject(PublicHttps.get(url,Collections.singleton("jadeite.migu.cn"),headers,2*1024*1024,"application/json").utf8());
        if(!"000000".equals(body.optString("code")))throw new IOException("咪咕歌单搜索暂不可用。");
        JSONObject group=body.optJSONObject("songListResultData");
        JSONArray rows=group==null?null:group.optJSONArray("result");
        JSONArray out=new JSONArray();
        for(int i=0;i<(rows==null?0:rows.length());i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String id=row.optString("id"),name=row.optString("name");
            if(!PlatformCatalog.trackId(PlatformCatalog.MG,id)||name.trim().isEmpty())continue;
            String owner=Library.label(row.optString("userName"),"",40);
            out.put(new JSONObject().put("id",id).put("title",Library.label(name,"未命名歌单",100))
                .put("platform",PlatformCatalog.MG).put("kind","playlist")
                .put("artwork",PlatformCatalog.artUrl(row.optString("musicListPicUrl")))
                .put("subtitle","咪咕音乐 · "+row.optInt("musicNum",0)+" 首"+(owner.isEmpty()?"":" · "+owner)));
        }
        return out;
    }
}
