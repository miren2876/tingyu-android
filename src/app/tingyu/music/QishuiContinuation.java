package app.tingyu.music;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** The pending read belongs to a single mode instance and, when playing, one queue ID. */
final class QishuiContinuation {
    static final int LIMIT=400;
    static final class Read {
        final String queue;
        private Read(String queue){this.queue=queue;}
    }
    private String queue="",attemptedFor="";
    private boolean blocked;
    private Read pending;

    void bind(String token){queue=token;attemptedFor="";blocked=false;pending=null;}
    void close(){bind("");}
    void cancelRead(){pending=null;}
    boolean busy(){return pending!=null;}
    boolean bound(){return !queue.isEmpty();}
    Read begin(JSONObject frame,boolean automatic){
        if(busy())return null;
        boolean bound=PlaybackService.acceptsQueueFeed(queue,frame.optString("queueFeed"));
        String id=frame.optString("id");
        JSONArray ids=frame.optJSONArray("queue");
        if(automatic&&(blocked||!bound||!"playing".equals(frame.optString("status"))||id.isEmpty()||id.equals(attemptedFor)||!atTail(ids,id)))return null;
        if(bound)attemptedFor=id;
        return pending=new Read(bound?queue:"");
    }
    boolean finish(Read read,boolean failed){
        if(read==null||read!=pending)return false;
        pending=null;
        if(PlaybackService.acceptsQueueFeed(queue,read.queue))blocked=failed;
        return true;
    }
    boolean belongsToQueue(Read read,JSONObject latest){
        if(read==null||!PlaybackService.acceptsQueueFeed(queue,read.queue)||!PlaybackService.acceptsQueueFeed(read.queue,latest.optString("queueFeed")))return false;
        JSONArray ids=latest.optJSONArray("queue");return ids!=null&&ids.length()<LIMIT;
    }
    private static boolean atTail(JSONArray ids,String id){
        if(ids==null||ids.length()==0||ids.length()>=LIMIT)return false;
        for(int i=Math.max(0,ids.length()-2);i<ids.length();i++)if(id.equals(ids.optString(i)))return true;
        return false;
    }
    static List<Library.Track> fresh(List<Library.Track> previous,List<Library.Track> received){
        Set<String> seen=new HashSet<>(PlaylistOrder.ids(previous));List<Library.Track> answer=new ArrayList<>();
        for(Library.Track track:received){
            if(previous.size()+answer.size()>=LIMIT)break;
            if(track!=null&&PlatformCatalog.QS.equals(track.kind)&&PlatformCatalog.trackId(track.kind,track.source)&&track.id.matches("[a-z0-9-]{1,48}")&&seen.add(track.id))answer.add(track);
        }
        return answer;
    }
}
