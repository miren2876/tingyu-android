package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

final class RecommendationFeed {
    static final List<String> PROVIDERS=Collections.unmodifiableList(Arrays.asList("netease","qq","kuwo","kugou","qishui"));
    static final List<String> DEFAULT_ROAM=Collections.unmodifiableList(Arrays.asList("netease","qishui","qq"));
    static String source(String stored,boolean daily){return "local".equals(stored)||PROVIDERS.contains(stored)?stored:daily?"local":"netease";}
    static String name(String source){return "local".equals(source)?"本机":PlatformCatalog.name(source);}
    static List<String> roamSources(JSONArray configured){
        Set<String> valid=new LinkedHashSet<>();
        for(int i=0;configured!=null&&i<configured.length();i++)if(PROVIDERS.contains(configured.optString(i)))valid.add(configured.optString(i));
        return valid.size()<2?DEFAULT_ROAM:new ArrayList<>(valid);
    }
    static List<Library.Track> localDaily(List<Library.Track> catalog,Set<String> familiarIds,String day){
        List<Library.Track> local=new ArrayList<>(),demos=new ArrayList<>();
        for(Library.Track track:catalog){if("demo".equals(track.kind))demos.add(track);else if(!PlatformCatalog.isReference(track))local.add(track);}
        List<Library.Track> pool=local.isEmpty()?demos:local;
        Set<String> artists=new HashSet<>();
        for(Library.Track track:pool)if(familiarIds.contains(track.id)){
            String artist=PlaylistOrder.fold(track.artist);
            if(!artist.isEmpty()&&!"未知歌手".equals(artist))artists.add(artist);
        }
        pool.sort((a,b)->{
            int familiar=Boolean.compare(artists.contains(PlaylistOrder.fold(b.artist)),artists.contains(PlaylistOrder.fold(a.artist)));
            return familiar!=0?familiar:Long.compare(score(day,a.id),score(day,b.id));
        });
        return new ArrayList<>(pool.subList(0,Math.min(20,pool.size())));
    }
    private static long score(String day,String id){int hash=0x811c9dc5;String input=day+":"+id;for(int i=0;i<input.length();i++)hash=(hash^input.charAt(i))*16777619;return Integer.toUnsignedLong(hash);}
    static List<Library.Track> roam(List<List<Library.Track>> groups){
        List<Library.Track> queue=new ArrayList<>();Set<String> ids=new HashSet<>(),identity=new HashSet<>();
        int length=0;for(List<Library.Track> group:groups)length=Math.max(length,group.size());
        for(int i=0;i<length&&queue.size()<400;i++)for(List<Library.Track> group:groups){
            if(i>=group.size()||queue.size()==400)continue;
            Library.Track track=group.get(i);if(ids.contains(track.id))continue;
            if(!track.artist.isEmpty()&&!track.title.isEmpty()&&!identity.add(PlaylistOrder.fold(track.title)+"\n"+PlaylistOrder.fold(track.artist)))continue;
            ids.add(track.id);queue.add(track);
        }
        return queue;
    }
    static List<CatalogSearch.Hit> lists(AudiusCatalog.Result feed,String source){
        List<CatalogSearch.Hit> rows=new ArrayList<>();Set<String> keys=new HashSet<>();
        for(int i=0;i<feed.entities.length();i++){
            JSONObject item=feed.entities.optJSONObject(i);if(item==null||!"playlist".equals(item.optString("kind")))continue;
            String id=item.optString("id"),title=item.optString("title"),platform=item.optString("platform",source);
            if(!PlatformCatalog.songId(id)||title.trim().isEmpty()||!source.equals(platform)||!keys.add(id))continue;
            rows.add(new CatalogSearch.Hit(id,title,item.optString("subtitle",name(source)),source,PlatformCatalog.artUrl(item.optString("artwork")),false,null));
        }
        return rows;
    }
    static final class State {
        final CatalogRequests.Reply reply;
        final String error;
        final boolean loading;
        State(CatalogRequests.Reply reply,String error,boolean loading){this.reply=reply;this.error=error;this.loading=loading;}
        List<Library.Track> tracks(){return reply==null?Collections.emptyList():reply.result.tracks;}
    }
    private Object request;
    private State state=new State(null,"",false);
    State state(){return state;}
    Object begin(){
        if(request!=null)return null;
        state=new State(state.reply,"",true);return request=new Object();
    }
    boolean finish(Object ticket,CatalogRequests.Reply reply,String failure){
        if(ticket==null||ticket!=request)return false;
        request=null;state=reply==null?new State(state.reply,failure,false):new State(reply,"",false);return true;
    }
}
