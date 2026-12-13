package app.tingyu.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A bounded, process-local history of authorized, measured listening for one Qishui account. */
final class QishuiPlayedMedia {
    private static final int LIMIT=30;
    private final LinkedHashMap<String,Entry> entries=new LinkedHashMap<>();
    private String owner="";
    private long generation;

    private static final class Entry {
        final String id;
        final int seconds;
        final long listenedMs;
        Entry(String id,int seconds,long listenedMs){this.id=id;this.seconds=seconds;this.listenedMs=listenedMs;}
    }
    static final class Snapshot {
        private final long generation;
        private final List<Entry> rows;
        private Snapshot(long generation,List<Entry> rows){this.generation=generation;this.rows=rows;}
        int size(){return rows.size();}
        JSONArray json()throws JSONException{
            JSONArray array=new JSONArray();
            for(Entry row:rows)array.put(new JSONObject().put("media_id",row.id).put("type","track")
                .put("duration",row.seconds).put("played_mills",row.listenedMs));
            return array;
        }
    }
    synchronized void observe(String binding,String id,int durationMs,long listenedMs){
        if(binding.isEmpty()||!PlatformCatalog.songId(id)||durationMs<=0||listenedMs<=0)return;
        if(!binding.equals(owner)){clear();owner=binding;}
        entries.remove(id);
        entries.put(id,new Entry(id,durationMs/1000,listenedMs));
        if(entries.size()>LIMIT)entries.remove(entries.keySet().iterator().next());
    }
    synchronized Snapshot snapshot(String binding){
        if(binding.isEmpty()||!binding.equals(owner))return new Snapshot(generation,Collections.emptyList());
        List<Entry> latest=new ArrayList<>(entries.values());
        Collections.reverse(latest);
        return new Snapshot(generation,latest);
    }
    synchronized boolean current(String binding,Snapshot snapshot){
        return snapshot.generation==generation&&!binding.isEmpty()&&binding.equals(owner)&&snapshot.size()>0;
    }
    synchronized void clear(){generation++;entries.clear();owner="";}
}
