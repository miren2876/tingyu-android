package app.tingyu.music;

import android.content.Context;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Recoverable queue entries only; signed stream URLs are never saved here. */
final class QueueStore {
    private static final String PREFS="saved_queue";
    private static final int LIMIT=400;
    static final class Saved {
        final ArrayList<String> ids=new ArrayList<>();
        final ArrayList<Library.Track> references=new ArrayList<>();
        String id="",origin="";
        int position,duration;
        JSONObject frame(PlaybackMode mode)throws JSONException{
            return new JSONObject().put("status",ids.isEmpty()?"idle":"paused").put("queue",new JSONArray(ids)).put("id",id)
                .put("position",position).put("duration",duration).put("queueOrigin",origin).put("queueFeed","").put("mode",mode.key).put("radio",false);
        }
    }
    static boolean catalogReference(Library.Track track){return track!=null&&(PlatformCatalog.isReference(track)&&PlatformCatalog.trackId(track.kind,track.source)||"audius".equals(track.kind)&&AudiusCatalog.validId(track.source));}
    static JSONObject encode(List<String> ids,String current,int position,int duration,String origin,Function<String,Library.Track> lookup)throws JSONException{
        JSONArray rows=new JSONArray();
        for(String id:ids){
            if(rows.length()>=LIMIT)break;
            Library.Track row=lookup.apply(id);if(row==null||!row.id.matches("[a-z0-9-]{1,48}"))continue;
            if(catalogReference(row))rows.put(new JSONObject().put("id",id).put("kind",row.kind).put("source",row.source)
                .put("title",row.title).put("artist",row.artist).put("duration",row.duration));
            else if(row.kind.matches("file|media|url|demo"))rows.put(new JSONObject().put("id",id));
        }
        return new JSONObject().put("rows",rows).put("current",current).put("position",position).put("duration",duration).put("origin",origin);
    }
    static Saved decode(String raw,Function<String,Library.Track> lookup)throws JSONException{
        Saved result=new Saved();JSONObject data=new JSONObject(raw);JSONArray rows=data.optJSONArray("rows");Set<String> added=new HashSet<>();
        for(int i=0;rows!=null&&i<Math.min(LIMIT,rows.length());i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String id=row.optString("id");if(!id.matches("[a-z0-9-]{1,48}")||!added.add(id))continue;
            Library.Track known=lookup.apply(id);
            if(known!=null&&(catalogReference(known)||known.kind.matches("file|media|url|demo"))){result.ids.add(id);continue;}
            String kind=row.optString("kind"),source=row.optString("source");
            if(!(PlatformCatalog.valid(kind)&&PlatformCatalog.trackId(kind,source)||"audius".equals(kind)&&AudiusCatalog.validId(source)))continue;
            Library.Track track=Library.networkTrack(kind,source,Library.label(row.optString("title"),"未命名歌曲",160),
                Library.label(row.optString("artist"),"未知歌手",160),Math.max(0,row.optInt("duration")));
            if(id.equals(track.id)){result.references.add(track);result.ids.add(id);}
        }
        String current=data.optString("current");boolean matched=result.ids.contains(current);
        result.id=matched?current:result.ids.isEmpty()?"":result.ids.get(0);
        result.duration=matched?Math.max(0,data.optInt("duration")):0;
        result.position=matched?Math.min(Math.max(0,data.optInt("position")),result.duration):0;
        result.origin=Library.label(data.optString("origin"),"上次播放队列",80);return result;
    }
    static Saved load(Context context,Library library){
        try{
            Saved saved=decode(context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString("state","{}"),library::find);
            library.stage(saved.references);return saved;
        }catch(JSONException|RuntimeException invalid){return new Saved();}
    }
    static void save(Context context,Library library,List<String> ids,String id,int position,int duration,String origin){
        try{context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString("state",encode(ids,id,position,duration,origin,library::find).toString()).apply();}
        catch(JSONException ignored){}
    }
}
