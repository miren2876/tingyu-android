package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class NativeQueueCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static PlaybackQueue.Frame frame(String revision,String id,String origin,List<String> rows)throws Exception{
        return PlaybackQueue.Frame.from(new JSONObject().put("queueRevision",revision).put("id",id).put("queueOrigin",origin)
            .put("queue",new JSONArray(rows)).put("status","playing"));
    }
    public static void main(String[] args)throws Exception{
        List<String> original=Arrays.asList("a","b","c","d"),rows=new ArrayList<>(original);
        PlaybackQueue.Frame first=frame("live-1","b","歌单 A",original);
        check(first.matches(frame("live-1","c","歌单 A",original)),"advance does not count as reordering the queue");
        check(!first.matches(frame("live-2","b","歌单 A",original)),"reject a new load even when it has exactly the same tracks");
        check(!first.matches(frame("live-3","b","歌单 A",Arrays.asList("a","b","c","d","e"))),"a recommendation append invalidates a pending order change");
        check(!PlaybackQueue.removable(first,frame("live-1","c","歌单 A",original),Arrays.asList("c","d")),"a row that becomes active cannot be removed on timer expiry");
        check(PlaybackQueue.removable(first,frame("live-1","a","歌单 A",original),Arrays.asList("c","d")),"changing the active row to an unselected track leaves the selection in scope");
        check(PlaybackQueue.edit(rows,2,"clear",Collections.emptyList(),"",first.current)==-1&&rows.equals(original),"confirmation must still refer to the present song");
        check(PlaybackQueue.edit(rows,1,"remove",Arrays.asList("a","missing"),"","")==-1&&rows.equals(original),"invalid batch is rejected atomically");
        check(PlaybackQueue.edit(rows,1,"remove",Arrays.asList("a","b"),"","")==-1&&rows.equals(original),"batch remove never removes playback or partially mutates the remaining membership");
        check(PlaybackQueue.edit(rows,1,"move",Collections.singletonList("b"),"d","")==3&&rows.equals(Arrays.asList("a","c","d","b")),"move playing track while keeping it active");
        PlaybackQueue.Frame moved=frame("live-4","b","歌单 A",rows);
        check(!moved.matches(first)&&!moved.matches(frame("live-5","b","歌单 A",rows)),"undo is scoped to the acknowledged revision");
        check(PlaybackQueue.edit(rows,2,"restore-order",Arrays.asList("a","b","x","d"),"","")==-1&&rows.equals(moved.ids),"undo cannot change membership");
        check(PlaybackQueue.edit(rows,2,"restore-order",first.ids,"","")==3&&rows.equals(original),"undo preserves the newly active song");
        check(PlaybackQueue.edit(rows,1,"remove",Arrays.asList("a","d"),"","")==0&&rows.equals(Arrays.asList("b","c")),"remove a selected batch with one mutation");
        check(PlaybackQueue.edit(rows,0,"clear",Collections.emptyList(),"","b")==0&&rows.equals(Collections.singletonList("b")),"clear leaves only the actual playing song");

        Library.Track a=new Library.Track("local-a","Song A","Artist","file","content://mock/a",9000,"");
        Library.Track b=new Library.Track("local-b","Song B","Artist","file","content://mock/b",9000,"");
        Library.Track temporary=SourcePlugins.describe("js-111111111111111111111111",new JSONObject().put("id","mock").put("title","仅播放"));
        Map<String,Library.Track> pool=new LinkedHashMap<>();for(Library.Track t:Arrays.asList(a,b,temporary))pool.put(t.id,t);
        JSONObject saved=QueueStore.encode(Arrays.asList(a.id,temporary.id,b.id),b.id,3456,9000,"歌单 A",pool::get);
        QueueStore.Saved restored=QueueStore.decode(saved.toString(),pool::get);
        check(restored.ids.equals(Arrays.asList(a.id,b.id))&&restored.id.equals(b.id)&&restored.position==3456,"queue persistence keeps the current position and does not persist temporary streams");
        PlaybackQueue.Frame disk=PlaybackQueue.Frame.from(restored.frame(PlaybackMode.ALL));
        check(disk.revision.isEmpty()&&disk.matches("","歌单 A",restored.ids)&&!disk.matches("","歌单 B",restored.ids),"when playback is inactive validate the saved order and origin");
        check(!NativeQueuePage.savable(temporary)&&!NativeQueuePage.downloadable(temporary)&&NativeQueuePage.savable(a)&&NativeQueuePage.downloadable(a),"temporary tracks cannot be exported to a collection or downloaded through batch commands");
        System.out.println("PASS native queue: stale confirmation and timer, queue revision, atomic batch, current identity, exact undo, and saved position.");
    }
}
