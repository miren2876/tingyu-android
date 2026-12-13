package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** QQ Music search that requires the request-body signature QQ's own desktop client sends. */
final class QqSignedSearch {
    private QqSignedSearch(){}
    // Index picks and XOR mask from the shipped desktop client's signing scheme.
    private static final int[] PART1={23,14,6,36,16,40,7,19},PART2={16,1,32,12,19,27,8,5};
    private static final int[] MASK={89,39,179,150,218,82,58,252,177,52,186,123,120,64,242,133,143,161,121,179};
    private static final String ENDPOINT="https://u.y.qq.com/cgi-bin/musics.fcg";
    private static final String UA="QQMusic 14090508(android 12)";
    private static final int SINGERS=1;

    /** "zzc" + two fixed slices of the SHA-1 hex + XOR-masked tail, base64 stripped of url-unsafe chars. */
    static String sign(String text)throws IOException{
        String hash=hex(sha1(text.getBytes(StandardCharsets.UTF_8)));
        StringBuilder part1=new StringBuilder(),part2=new StringBuilder();
        // Index 40 sits one past the 40-char digest; the client's own JS drops it, so this must too.
        for(int i:PART1)if(i<hash.length())part1.append(hash.charAt(i));
        for(int i:PART2)if(i<hash.length())part2.append(hash.charAt(i));
        byte[] tail=new byte[MASK.length];
        for(int i=0;i<MASK.length;i++)tail[i]=(byte)(MASK[i]^Integer.parseInt(hash.substring(i*2,i*2+2),16));
        String encoded=Base64.getEncoder().encodeToString(tail).replaceAll("[\\\\/+=]","");
        return ("zzc"+part1+encoded+part2).toLowerCase(Locale.ROOT);
    }
    private static byte[] sha1(byte[] data)throws IOException{
        try{return MessageDigest.getInstance("SHA-1").digest(data);}
        catch(java.security.NoSuchAlgorithmException e){throw new IOException("签名算法不可用。",e);}
    }
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }

    /** Song search over the same signed desktop endpoint; the legacy c.y.qq.com page is often blocked now. */
    static JSONObject songs(String query,int page,int limit)throws IOException,JSONException{
        return parseSongs(request(0,query,limit,page));
    }
    static JSONObject parseSongs(JSONObject body)throws IOException,JSONException{
        JSONObject song=body==null?null:body.optJSONObject("song");
        if(song==null)throw new IOException("QQ 音乐没有返回歌曲结果。");
        return new JSONObject().put("rows",song.optJSONArray("list")==null?new JSONArray():song.optJSONArray("list"))
            .put("total",song.optInt("totalnum",-1));
    }
    static JSONArray artists(String query,int limit)throws IOException,JSONException{
        JSONObject body=request(SINGERS,query,limit,1);
        JSONObject group=body.optJSONObject("singer");
        JSONArray rows=group==null?null:group.optJSONArray("list");
        JSONArray out=new JSONArray();
        for(int i=0;i<(rows==null?0:rows.length());i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String id=row.optString("singerMID"),name=row.optString("singerName");
            if(!QqMusic.mid(id)||name.isEmpty())continue;
            out.put(new JSONObject().put("id",id).put("title",Library.label(name,"",100)).put("platform",PlatformCatalog.QQ)
                .put("kind","artist").put("artwork",PlatformCatalog.artUrl(row.optString("singerPic")))
                .put("subtitle","QQ 音乐 · "+row.optInt("songNum",0)+" 首"));
        }
        return out;
    }

    private static JSONObject request(int type,String query,int limit,int page)throws IOException,JSONException{
        String q=Library.label(query,"",100);
        if(q.isEmpty()||page<1||page>30)throw new IOException("搜索参数无效。");
        JSONObject comm=new JSONObject().put("_channelid","0").put("_os_version","6.2.9200-2").put("ct","19").put("cv","2151")
            .put("guid","1F70E520B2EAA7D25E11760783C53CA9").put("patch","118").put("psrf_access_token_expiresAt",0)
            .put("psrf_qqaccess_token","").put("psrf_qqopenid","").put("psrf_qqunionid","").put("tmeAppID","qqmusic")
            .put("tmeLoginType",0).put("uin","0").put("wid","7223299733393904640");
        JSONObject param=new JSONObject().put("grp",1).put("num_per_page",Math.min(50,Math.max(1,limit))).put("page_num",page)
            .put("query",q).put("remoteplace","txt.newclient.top").put("search_type",type)
            .put("searchid",String.valueOf(1717000000000000L+page));
        JSONObject payload=new JSONObject().put("comm",comm)
            .put("music.search.SearchCgiService",new JSONObject().put("module","music.search.SearchCgiService")
                .put("method","DoSearchForQQMusicDesktop").put("param",param));
        String text=payload.toString();
        Map<String,String> headers=new LinkedHashMap<>();headers.put("User-Agent",UA);headers.put("Accept","application/json");
        JSONObject root=new JSONObject(PublicHttps.post(ENDPOINT+"?sign="+sign(text),null,headers,text,2*1024*1024,"application/json",false).utf8());
        JSONObject entry=PlatformCatalog.obj(root,"music.search.SearchCgiService");
        if(root.optInt("code",-1)!=0||entry==null||entry.optInt("code",-1)!=0)throw new IOException("QQ 音乐搜索暂不可用。");
        JSONObject data=PlatformCatalog.obj(entry,"data"),body=PlatformCatalog.obj(data,"body");
        if(body==null)throw new IOException("QQ 音乐没有返回搜索结果。");
        return body;
    }
}
