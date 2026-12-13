package app.tingyu.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Queue edits may change order and membership, never the identity of the current song. */
final class PlaybackQueue {
    static final int LIMIT=400;
    static final class Frame {
        final String revision,current,origin,status;
        final List<String> ids;
        Frame(String revision,String current,String origin,String status,List<String> ids){
            this.revision=revision;this.current=current;this.origin=origin;this.status=status;
            this.ids=Collections.unmodifiableList(new ArrayList<>(ids));
        }
        static Frame from(JSONObject row){
            JSONArray array=row.optJSONArray("queue");List<String> ids=new ArrayList<>();
            for(int i=0;array!=null&&i<Math.min(LIMIT,array.length());i++){
                String id=array.optString(i);if(id.matches("[a-z0-9-]{1,48}")&&!ids.contains(id))ids.add(id);
            }
            String origin=row.optString("queueOrigin");
            if(origin.isEmpty())origin=row.optBoolean("radio")?"连播队列":"当前队列";
            return new Frame(row.optString("queueRevision"),row.optString("id"),origin,row.optString("status"),ids);
        }
        boolean matches(String latestRevision,String latestOrigin,List<String> latest){
            return revision.equals(latestRevision)&&ids.equals(latest)&&(!revision.isEmpty()||origin.equals(latestOrigin));
        }
        boolean matches(Frame latest){return matches(latest.revision,latest.origin,latest.ids);}
    }
    static int edit(List<String> rows,int current,String op,List<String> picked,String target,String confirmed){
        if(current<0||current>=rows.size()||rows.size()>LIMIT||picked.size()>LIMIT)return -1;
        String keep=rows.get(current);
        switch(op){
            case "move":
                if(picked.size()!=1)return -1;
                int from=rows.indexOf(picked.get(0)),to=rows.indexOf(target);
                if(from<0||to<0||from==to)return -1;
                rows.add(to,rows.remove(from));break;
            case "remove":
                Set<String> ids=new HashSet<>(picked);
                if(ids.isEmpty()||ids.contains(keep)||!rows.containsAll(ids))return -1;
                rows.removeAll(ids);break;
            case "clear":
                if(rows.size()<2||!keep.equals(confirmed))return -1;
                rows.clear();rows.add(keep);break;
            case "restore-order":
                if(picked.size()!=rows.size()||rows.equals(picked)||new HashSet<>(picked).size()!=rows.size()||!rows.containsAll(picked))return -1;
                List<String> order=new ArrayList<>(picked);rows.clear();rows.addAll(order);break;
            default:return -1;
        }
        return rows.indexOf(keep);
    }
    static boolean removable(Frame expected,Frame latest,List<String> ids){
        return expected.matches(latest)&&!ids.isEmpty()&&!ids.contains(latest.current)&&latest.ids.containsAll(ids);
    }
}
