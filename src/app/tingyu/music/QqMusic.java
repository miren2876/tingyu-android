package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** QQ Music's first-party web account, read-only playlists and authorized audio. */
final class QqMusic {
    static final String WEB="https://y.qq.com", LOGIN=WEB+"/n/ryqq_v2/profile";
    static final String BROWSER_UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
    private static final String CGI="https://u.y.qq.com/cgi-bin/musicu.fcg";
    private static final String PROFILE="https://c6.y.qq.com/rsc/fcgi-bin/fcg_get_profile_homepage.fcg";
    private static final String DISS="music.srfDissInfo.DissInfo";
    private QqMusic(){}

    static boolean mid(String value){return value!=null&&value.matches("[0-9A-Za-z]{14}");}
    static boolean playlistId(String value){return value!=null&&value.matches("[1-9][0-9]{0,17}");}
    private static String cookie(String session,String key){
        if(session==null)return "";
        for(String pair:session.split(";")){
            String part=pair.trim();
            if(part.startsWith(key+"="))return part.substring(key.length()+1);
        }
        return "";
    }
    static String userId(String session){
        for(String name:new String[]{"qqmusic_uin","uin"}){
            String id=cookie(session,name).replaceFirst("^o?0*","");
            if(id.matches("[1-9][0-9]{0,18}"))return id;
        }
        return "";
    }
    private static String musicKey(String session){
        String key=cookie(session,"qqmusic_key");
        return key.isEmpty()?cookie(session,"qm_keyst"):key;
    }
    static boolean hasSession(String session){return !userId(session).isEmpty()&&!musicKey(session).isEmpty();}
    private static int webChecksum(String value){int hash=5381;for(int i=0;i<value.length();i++)hash=hash*33+value.charAt(i);return hash&0x7fffffff;}

    static JSONObject profile(String session)throws IOException,JSONException{
        if(!hasSession(session))throw new PlatformCatalog.Rejected("QQ 音乐尚未登录。");
        String id=userId(session);
        JSONObject reply=request(PROFILE+"?format=json&inCharset=utf-8&outCharset=utf-8&notice=0&cid=205360838&needNewCode=0&reqfrom=1&hostUin=0&g_tk="+webChecksum(musicKey(session))+"&loginUin="+id+"&userid="+id,session,null);
        return ownProfile(reply,id);
    }
    static JSONObject ownProfile(JSONObject reply,String loginId)throws IOException,JSONException{
        checkCode(reply.optInt("code",-1),"账号核验");
        JSONObject data=reply.optJSONObject("data"), creator=PlatformCatalog.obj(data,"creator");
        if(creator==null)throw new IOException("QQ 音乐未返回本人资料。");
        String returned=creator.optString("uin",creator.optString("musicid","")).replaceFirst("^o?0*","");
        if(!returned.isEmpty()&&!loginId.equals(returned))throw new PlatformCatalog.Rejected("QQ 音乐返回的账号与本次登录不一致。");
        String nick=Library.label(creator.optString("nick",creator.optString("nickname")),"QQ 音乐用户",50);
        String encryptedId=creator.optString("encrypt_uin",data.optString("encrypt_uin",""));
        if(!encryptedId.matches("[A-Za-z0-9=+/_-]{1,128}"))encryptedId="";
        return new JSONObject().put("id",loginId).put("nickname",nick).put("encryptedId",encryptedId);
    }

    static JSONArray playlists(String session,JSONObject profile)throws IOException,JSONException{
        String id=profile.getString("id"), encrypted=profile.optString("encryptedId");
        LinkedHashMap<String,JSONObject> result=new LinkedHashMap<>();
        JSONObject created=cgi("music.musicasset.PlaylistBaseRead","GetPlaylistByUin",new JSONObject().put("uin",id),session);
        appendLists(result,created.optJSONArray("v_playlist"),!encrypted.isEmpty());
        if(!encrypted.isEmpty()){
            int offset=0;
            for(int page=0;page<4&&result.size()<200;page++){
                JSONObject found=cgi("music.musicasset.PlaylistFavRead","CgiGetPlaylistFavInfo",
                    new JSONObject().put("uin",encrypted).put("offset",offset).put("size",50),session);
                JSONArray rows=found.optJSONArray("v_list");
                if(rows==null||rows.length()==0)break;
                appendLists(result,rows,false);offset+=rows.length();
                if(found.has("hasmore")&&!truth(found,"hasmore"))break;
            }
        }
        return new JSONArray(result.values());
    }
    static void appendLists(LinkedHashMap<String,JSONObject> rows,JSONArray source,boolean own)throws JSONException{
        for(int i=0;source!=null&&i<source.length()&&rows.size()<200;i++){
            JSONObject item=source.optJSONObject(i);if(item==null||truth(item,"invalid"))continue;
            String id=item.optString("tid",item.optString("id",item.optString("dissid")));
            boolean liked=own&&item.optInt("dirid",item.optInt("dirId"))==201;
            if(liked)id="0";
            if(!liked&&!playlistId(id))continue;
            String title=Library.label(item.optString("dirName",item.optString("title",item.optString("dissname",item.optString("name")))),liked?"我喜欢":"未命名歌单",100);
            String art=PlatformCatalog.artUrl(item.optString("picurl",item.optString("albumPicUrl",item.optString("bigpicUrl"))));
            int count=Math.max(0,item.optInt("songNum",item.optInt("songnum",item.optInt("song_cnt"))));
            rows.putIfAbsent(id,new JSONObject().put("id",id).put("title",title).put("count",count).put("cover",art));
        }
    }

    static AudiusCatalog.Result detail(String id,String session,String likedOwner,int limit)throws IOException,JSONException{
        boolean liked="0".equals(id)&&likedOwner!=null&&!likedOwner.isEmpty()&&hasSession(session);
        if(!liked&&!playlistId(id))throw new IOException("QQ 音乐歌单 ID 无效。");
        LinkedHashMap<String,Library.Track> rows=new LinkedHashMap<>();
        String title=liked?"我喜欢":"QQ 音乐歌单",cover="";int offset=0,total=0;
        for(int page=0;page<24&&rows.size()<limit;page++){
            JSONObject params=new JSONObject().put("disstid",Long.parseLong(id)).put("dirid",liked?201:0)
                .put("song_begin",offset).put("song_num",Math.min(50,limit-rows.size())).put("tag",true).put("userinfo",true).put("orderlist",true);
            if(liked)params.put("enc_host_uin",likedOwner);
            JSONObject body=cgi(DISS,"CgiGetDiss",params,session);
            checkCode(body.optInt("code",0),"歌单详情");
            JSONObject info=body.optJSONObject("dirinfo");
            if(page==0&&info==null)throw new IOException("QQ 音乐没有返回该歌单，可能是私密或已删除。");
            if(info!=null){title=Library.label(info.optString("title"),title,100);cover=info.optString("picurl",cover);}
            total=Math.max(total,body.optInt("total_song_num",info==null?0:info.optInt("songnum")));
            JSONArray batch=body.optJSONArray("songlist");
            if(batch==null||batch.length()==0)break;
            int previous=rows.size();
            for(int i=0;i<batch.length()&&rows.size()<limit;i++){
                Library.Track track=track(batch.optJSONObject(i));if(track!=null)rows.putIfAbsent(track.source,track);
            }
            offset+=batch.length();
            if(rows.size()==previous||(!truth(body,"hasmore")&&offset>=total))break;
        }
        if(total>0&&rows.isEmpty())throw new IOException("QQ 音乐未返回可显示的曲目。");
        return new AudiusCatalog.Result(title,new ArrayList<>(rows.values()),Math.max(0,total-rows.size())).withCover(cover);
    }
    static Library.Track track(JSONObject row){
        if(row==null||!mid(row.optString("mid")))return null;
        String title=Library.label(row.optString("title",row.optString("name")),"",160);
        if(title.isEmpty())return null;
        String artist=TrackCredits.names(row,"singer");
        String album=PlatformCatalog.obj(row,"album")==null?"":row.optJSONObject("album").optString("mid");
        String art=mid(album)?"https://y.gtimg.cn/music/photo_new/T002R300x300M000"+album+".jpg":"";
        return Library.networkTrack(PlatformCatalog.QQ,row.optString("mid"),title,artist.isEmpty()?"未知歌手":artist,
            Math.max(0,Math.min(86400,row.optInt("interval")))*1000).withArtwork(art);
    }

    static PlatformCatalog.Media media(String mid,String session)throws IOException,JSONException{
        JSONObject info=PlatformCatalog.obj(cgi("music.pf_song_detail_svr","get_song_detail_yqq",new JSONObject().put("song_mid",mid),session),"track_info");
        if(info==null||!mid.equals(info.optString("mid")))throw new IOException("QQ 音乐没有返回相符的曲目信息。");
        JSONObject file=info.optJSONObject("file");String media=file==null?"":file.optString("media_mid");
        if(!mid(media))media=mid+mid;
        String user=userId(session);if(user.isEmpty())user="0";
        JSONObject body=cgi("music.vkey.GetVkey","UrlGetVkey",new JSONObject().put("uin",user)
            .put("filename",new JSONArray().put("M500"+media+".mp3")).put("guid",String.valueOf(java.util.concurrent.ThreadLocalRandom.current().nextLong(1000000000L,10000000000L)))
            .put("songmid",new JSONArray().put(mid)).put("songtype",new JSONArray().put(info.optInt("type"))).put("ctx",0),session);
        String url=mediaUrl(body,mid);
        if(url.isEmpty())throw new IOException("QQ 音乐未授权该曲的可播放版本。可检查平台账号，或从歌曲菜单打开原平台。");
        return new PlatformCatalog.Media(url,"{\"referer\":\"https://y.qq.com/\"}","",StreamQuality.STANDARD);
    }
    static String mediaUrl(JSONObject response,String song){
        JSONArray rows=response.optJSONArray("midurlinfo"), servers=response.optJSONArray("sip");
        JSONObject item=rows==null?null:rows.optJSONObject(0);
        if(item==null||item.optInt("result",-1)!=0||!song.equals(item.optString("songmid")))return "";
        String path=item.optString("purl");
        if(!path.matches("M500[0-9A-Za-z]{14,28}\\.mp3\\?[^\\p{Cntrl}]{1,3000}"))return "";
        if(servers==null||servers.length()==0)servers=new JSONArray().put("https://ws.stream.qqmusic.qq.com/");
        for(int i=0;i<servers.length();i++)try{
            URI base=URI.create(servers.optString(i).replaceFirst("^http://","https://"));String host=base.getHost();
            if(!"https".equals(base.getScheme())||base.getRawUserInfo()!=null||base.getPort()!=-1&&base.getPort()!=443||host==null)continue;
            if(host.equals("aqqmusic.tc.qq.com")||host.endsWith(".stream.qqmusic.qq.com")||host.endsWith(".music.tc.qq.com"))return base.resolve("/"+path).toASCIIString();
        }catch(IllegalArgumentException ignored){}
        return "";
    }

    private static boolean truth(JSONObject data,String key){return data.optBoolean(key)||data.optInt(key,0)==1;}
    private static void checkCode(int code,String operation)throws IOException{
        if(code==0)return;
        if(code==1000||code==104400||code==104401||code==401||code==403)throw new PlatformCatalog.Rejected("QQ 音乐未确认登录或未授权读取。");
        throw new IOException("QQ 音乐"+operation+"失败（"+code+"）。");
    }
    private static JSONObject cgi(String module,String method,JSONObject params,String session)throws IOException,JSONException{
        JSONObject comm=new JSONObject().put("ct",24).put("cv",0);
        if(hasSession(session))comm.put("uin",userId(session));
        JSONObject payload=new JSONObject().put("comm",comm).put("req",new JSONObject().put("module",module).put("method",method).put("param",params));
        JSONObject root=request(CGI,session,payload.toString());checkCode(root.optInt("code",-1),"请求");
        JSONObject part=root.optJSONObject("req");
        if(part==null)throw new IOException("QQ 音乐没有返回请求结果。");
        checkCode(part.optInt("code",-1),"请求");
        JSONObject data=part.optJSONObject("data");
        if(data==null)throw new IOException("QQ 音乐未返回数据。");
        return data;
    }
    private static JSONObject mobile(String action,JSONObject param,int loginType)throws IOException,JSONException{
        JSONObject comm=new JSONObject().put("ct",11).put("cv",14090008).put("tmeAppID","qqmusic");
        if(loginType>0)comm.put("tmeLoginType",loginType);
        JSONObject input=new JSONObject().put("comm",comm).put("req",new JSONObject().put("module","music.login.LoginServer").put("method",action).put("param",param));
        JSONObject response=request(CGI,"",input.toString());checkCode(response.optInt("code",-1),"手机客户端扫码");
        JSONObject entry=response.optJSONObject("req");if(entry==null)throw new IOException("QQ 音乐没有返回手机版授权结果。");
        checkCode(entry.optInt("code",-1),"手机客户端扫码");
        JSONObject data=entry.optJSONObject("data");if(data==null)throw new IOException("QQ 音乐没有返回手机版授权数据。");
        return data;
    }
    static JSONObject mobileQr()throws IOException,JSONException{
        JSONObject qr=mobile("CreateQRCode",new JSONObject().put("tmeAppID","qqmusic").put("ct",11).put("cv",14090008),0);
        if(!validQrId(qr.optString("qrcodeID")))throw new IOException("QQ 音乐没有生成有效的手机扫码会话。");
        return qr;
    }
    static boolean validQrId(String id){return id!=null&&id.matches("[A-Za-z0-9_.-]{8,256}");}
    static String finishMobileQr(String qrId,JSONObject payload)throws IOException,JSONException{
        if(!validQrId(qrId))throw new IOException("手机版扫码二维码无效。");
        LinkedHashMap<String,String> found=new LinkedHashMap<>();collectMobile(payload,found,0);
        String owner=firstId(found.get("wxuin"),found.get("qqmusic_uin"),found.get("uin"),found.get("str_musicid"));
        String proof=firstKey(found.get("qqmusic_key"),found.get("qm_keyst"),found.get("musickey"));
        if(owner.isEmpty()||proof.isEmpty())throw new IOException("扫码结果缺少账号或授权凭据。");
        int type=6;
        String provided=found.get("tmeLoginType");if(provided!=null&&provided.matches("[1-9]"))type=Integer.parseInt(provided);
        JSONObject accepted=mobile("Login",new JSONObject().put("musicid",owner).put("qrCodeID",qrId).put("token",proof).put("tmeLoginType",type),type);
        String id=firstId(accepted.optString("musicid"),accepted.optString("str_musicid"));String key=firstKey(accepted.optString("musickey"),accepted.optString("qqmusic_key"));
        if(!owner.equals(id)||key.isEmpty())throw new IOException("QQ 音乐没有为本次扫码账号返回正式会话。");
        return "qqmusic_uin="+id+"; qqmusic_key="+key+"; tmeLoginType="+type;
    }
    private static void collectMobile(Object node,LinkedHashMap<String,String> out,int depth){
        if(depth>5||node==null)return;
        if(node instanceof JSONArray){JSONArray a=(JSONArray)node;for(int i=0;i<Math.min(a.length(),64);i++)collectMobile(a.opt(i),out,depth+1);return;}
        if(!(node instanceof JSONObject))return;
        JSONObject o=(JSONObject)node;
        String name=o.optString("name"), v=o.optString("value");
        if(!v.isEmpty()&&mobileField(name))out.putIfAbsent(name,v);
        if(v.startsWith("{")&&v.length()<=16000)try{collectMobile(new JSONObject(v),out,depth+1);}catch(JSONException ignored){}
        java.util.Iterator<String> keys=o.keys();int n=0;
        while(keys.hasNext()&&n++<64){String k=keys.next();Object item=o.opt(k);
            if(mobileField(k)&&item instanceof String)out.putIfAbsent(k,(String)item);
            else if(item instanceof JSONObject&&mobileField(k)){
                String val=((JSONObject)item).optString("value");if(!val.isEmpty())out.putIfAbsent(k,val);
            }
            if(item instanceof JSONObject||item instanceof JSONArray)collectMobile(item,out,depth+1);
        }
    }
    private static boolean mobileField(String key){return key.matches("qqmusic_uin|wxuin|uin|str_musicid|qqmusic_key|qm_keyst|musickey|tmeLoginType");}
    private static String firstId(String... values){
        for(String value:values){String id=value==null?"":value.replaceFirst("^o?0*","");if(id.matches("[1-9][0-9]{0,18}"))return id;}return "";
    }
    private static String firstKey(String... values){for(String value:values)if(value!=null&&value.matches("[A-Za-z0-9+/=_.~-]{8,4096}"))return value;return "";}
    private static JSONObject request(String url,String session,String json)throws IOException,JSONException{
        // Both callers use fixed QQ Music endpoints; do not follow redirects with account cookies.
        HttpsURLConnection conn=(HttpsURLConnection)URI.create(url).toURL().openConnection();
        conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setConnectTimeout(6500);conn.setReadTimeout(8500);
        conn.setRequestProperty("Referer",WEB+"/");conn.setRequestProperty("Origin",WEB);
        conn.setRequestProperty("User-Agent",BROWSER_UA);conn.setRequestProperty("Accept","application/json");
        if(hasSession(session))conn.setRequestProperty("Cookie",session);
        try{
            if(json!=null){
                byte[] body=json.getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/json");conn.setFixedLengthStreamingMode(body.length);
                try(OutputStream out=conn.getOutputStream()){out.write(body);}
            }
            int status=conn.getResponseCode();checkCode(status==200?0:status,"请求");
            try(InputStream response=conn.getInputStream()){return new JSONObject(new String(LyricsLookup.readBounded(response,4*1024*1024),StandardCharsets.UTF_8));}
        }finally{conn.disconnect();}
    }
}
