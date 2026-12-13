package app.tingyu.music;

import android.content.Context;
import java.io.IOException;
import org.json.JSONException;
import org.json.JSONObject;

/** Directory requests shared by native pages and the remaining classic transport. */
final class CatalogRequests {
    private CatalogRequests() {}

    static AudiusCatalog.Result search(String code,String type,String query,int page)throws IOException,JSONException{
        return PlatformBrowse.search(code,type,query,page);
    }
    static AudiusCatalog.Result publicDetail(String platform,String id,String title,boolean artist)throws IOException,JSONException{
        if(!artist)return PlatformCatalog.detail(platform,id,"",PlatformCatalog.MAX_TRACKS);
        if(PlatformCatalog.WY.equals(platform))return PlatformCatalog.search("wy-artist-tracks",id);
        return PlatformBrowse.artistSongs(PlatformBrowse.code(platform),id,title,PlatformCatalog.MAX_BROWSE_TRACKS);
    }
    static final class Reply {
        final AudiusCatalog.Result result;
        final String note;
        final boolean personal;
        Reply(AudiusCatalog.Result value,String message,boolean account){result=value;note=message;personal=account;}
    }
    static Reply recommendations(Context context,String source,boolean daily)throws IOException,JSONException{
        String session=daily&&PlatformCatalog.WY.equals(source)?PlatformAccounts.availableSession(context,PlatformCatalog.WY):"";
        return recommendations(source,daily,session);
    }
    static Reply recommendations(String source,boolean daily,String session)throws IOException,JSONException{
        if(daily&&PlatformCatalog.WY.equals(source)){
            if(!session.isEmpty())return new Reply(PlatformCatalog.dailySongs(session),"按你的网易云账号推荐",true);
            return new Reply(PlatformCatalog.recommended(source,true),"未登录网易云 · 公开精选",false);
        }
        AudiusCatalog.Result result=PlatformCatalog.recommended(source,daily);
        String note=PlatformBrowse.hasDiscovery(source)?PlatformCatalog.name(source)+" · 公开精选":"公开精选";
        return new Reply(result,note,false);
    }
    static Reply qishuiPublic(String scene)throws IOException,JSONException{
        if(!QishuiMode.validScene(scene))throw new IOException("汽水场景无效，请重新选择。");
        return new Reply(new AudiusCatalog.Result(scene.isEmpty()?"汽水 · 默认模式":"汽水 · 场景推荐",
            QishuiCar.songs(scene,PlatformCatalog.MAX_BROWSE_TRACKS),0),"汽水公开推荐 · 无需登录",false);
    }
    static Reply qishuiPrivate(PlatformAccounts accounts,PlatformAccounts.QishuiScope scope)throws Exception{
        return qishuiAccountReply(accounts.personalFeed(scope,PlatformCatalog.MAX_BROWSE_TRACKS));
    }
    static Reply qishuiPersonal(PlatformAccounts accounts,PlatformAccounts.QishuiScope scope,String scene)throws Exception{
        return qishuiAccountReply(accounts.personalFeed(scope,PlatformCatalog.MAX_BROWSE_TRACKS,scene));
    }
    static Reply qishuiAccountReply(PlatformAccounts.PersonalFeed feed){
        return new Reply(feed.result,feed.personalized?"来自已验证账号的汽水推荐":"来自此账号的曲库汇总，不是平台个性化推荐",feed.personalized);
    }
    static Reply readBridge(Context context,PlatformAccounts accounts,String kind,String value)throws Exception{
        AudiusCatalog.Result result;
        String note="";
        if ("platform-playlist".equals(kind)) {
            JSONObject selection=new JSONObject(value);
            result=PlatformCatalog.importPlaylist(selection.optString("text"),selection.optString("platform","auto"));
        } else if ("platform-search".equals(kind)) {
            if(value==null||value.length()>500)throw new IOException("搜索参数无效。");
            JSONObject selected=new JSONObject(value);
            result=search(selected.optString("source"),selected.optString("type"),selected.optString("query"),selected.optInt("page",1));
        } else if ("qishui-feed".equals(kind)) {
            JSONObject selection=new JSONObject(value);
            String source=selection.optString("source"),scene=selection.optString("scene"),owner=selection.optString("accountKey");
            boolean privateMode="personal".equals(source);
            if(!QishuiMode.validScene(scene)||privateMode&&!scene.isEmpty()||!privateMode&&!"car".equals(source))
                throw new IOException("汽水推荐模式无效，请重新选择。");
            if(privateMode&&owner.isEmpty())throw new IOException("需先验证汽水账号。");
            boolean accountFeed=privateMode||(!owner.isEmpty()&&accounts.connected(PlatformCatalog.QS)
                &&(accounts.hasSigner()||PlaybackService.reportOption(context,"qishuiReport")));
            if(accountFeed){
                try{return qishuiAccountReply(accounts.personalFeed(PlatformCatalog.QS,PlatformCatalog.MAX_BROWSE_TRACKS,owner,scene));}
                catch(Exception error){
                    if(privateMode)throw QishuiCar.recommendationFailure("读取汽水账号推荐",error);
                    Diagnostics.log("qishui-feed","account fallback "+PublicHttps.message(error,""));
                }
            }
            return qishuiPublic(scene);
        } else if ("platform-account-tracks".equals(kind)) {
            JSONObject selection=new JSONObject(value);
            result=accounts.accountTracks(selection.optString("platform"),selection.optString("kind"),PlatformCatalog.MAX_BROWSE_TRACKS,selection.optString("accountKey"));
        } else if ("platform-artist".equals(kind)) {
            JSONObject selection=new JSONObject(value);
            result=PlatformBrowse.artistSongs(PlatformBrowse.code(selection.optString("platform")),selection.optString("id"),selection.optString("name"),PlatformCatalog.MAX_BROWSE_TRACKS);
        } else if ("platform-detail".equals(kind)) {
            JSONObject selection=new JSONObject(value);String platform=selection.optString("platform"), id=selection.optString("id");
            int limit=PlatformCatalog.MAX_TRACKS;
            result=selection.optBoolean("mine")?accounts.detail(platform,id,limit,selection.optString("accountKey")):publicDetail(platform,id,"",false);
        }else if("recommend-daily".equals(kind)||"recommend-discover".equals(kind)){
            return recommendations(context,value,"recommend-daily".equals(kind));
        }
        else if (kind!=null && kind.matches("wy-(songs|artists|lists|artist-tracks)"))result=PlatformCatalog.search(kind,value);
        else result=AudiusCatalog.fetch(kind,value);
        if(("platform-playlist".equals(kind)||"platform-detail".equals(kind))&&!result.tracks.isEmpty()&&PlatformCatalog.KG.equals(result.tracks.get(0).kind))
            note="仅含酷狗官网公开预览的曲目，可能不是完整歌单。";
        return new Reply(result,note,false);
    }
}
