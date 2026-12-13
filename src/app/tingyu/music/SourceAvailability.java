package app.tingyu.music;

import android.content.Context;
import java.util.List;

/** Best-effort per-source availability, matching mymusic's complete/preview/VIP/unavailable states. */
final class SourceAvailability {
    enum State {
        PLAYABLE("完整"), PREVIEW("试听"), VIP("VIP"), UNAVAILABLE("没有版权"), UNKNOWN("待检测");
        final String label;
        State(String label){this.label=label;}
    }
    private SourceAvailability(){}
    static State probe(Context context,Library.Track target,String key,Library.Track alternate){
        if(target==null)return State.UNKNOWN;
        String provider=key!=null&&key.startsWith("native:")?PlatformBrowse.code(key.substring(7)):key;
        if("lx".equals(provider)||"mf".equals(provider)||provider!=null&&provider.startsWith("mf:"))return State.PLAYABLE;
        Library.Track track=alternate!=null?alternate:target;
        try{
            String kind=PlatformBrowse.kind(provider);
            if(kind.isEmpty())return State.UNAVAILABLE;
            if(!kind.equals(track.kind)){
                TrackMatcher.Match match=TrackMatcher.knownOnly(kind)?TrackMatcher.known(kind,target,SourcePlugins.get(context).knownTracks(kind)):TrackMatcher.find(kind,target);
                if(match==null)return State.UNAVAILABLE;
                track=Library.networkTrack(kind,match.id,match.title,match.artist,match.seconds*1000);
            }
            String session=PlatformAccounts.availableSession(context,kind);
            if("wy".equals(kind))return wy(track,session);
            if("tx".equals(kind)){
                QqMusic.media(track.source,session);
                return State.PLAYABLE;
            }
            if("qs".equals(kind))return qishui(context,track,session);
        }catch(Exception failure){
            String message=failure.getMessage()==null?"":failure.getMessage();
            if(message.contains("试听"))return State.PREVIEW;
            if(message.contains("VIP")||message.contains("会员")||message.contains("授权"))return State.VIP;
            return State.UNKNOWN;
        }
        return State.UNKNOWN;
    }
    private static State wy(Library.Track track,String session){
        try{
            org.json.JSONObject row=PlatformCatalog.wyPlayerRow(track,session,128000);
            if(row==null||row.optInt("code")!=200)return State.UNKNOWN;
            boolean trial=!row.isNull("freeTrialInfo");
            if(!row.optString("url","").isEmpty())return trial?State.PREVIEW:State.PLAYABLE;
            int fee=row.optInt("fee",0);
            return fee==1||fee==4?State.VIP:State.UNKNOWN;
        }catch(Exception ignored){return State.UNKNOWN;}
    }
    private static State qishui(Context context,Library.Track track,String session){
        try{
            List<PlatformCatalog.Media> choices=QishuiPlayback.choices(context,track,session);
            boolean preview=false;
            for(PlatformCatalog.Media media:choices){
                if(media.note==null||media.note.isEmpty())return State.PLAYABLE;
                if(media.note.contains("试听"))preview=true;
            }
            return preview?State.PREVIEW:State.UNKNOWN;
        }catch(Exception failure){
            String message=failure.getMessage()==null?"":failure.getMessage();
            if(message.contains("试听"))return State.PREVIEW;
            if(message.contains("VIP")||message.contains("会员"))return State.VIP;
            return State.UNKNOWN;
        }
    }
}
