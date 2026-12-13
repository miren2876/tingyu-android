package app.tingyu.music;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONTokener;

/** Local associations contain catalog track IDs only. They do not confer playback access. */
final class TrackSourceGroups {
    static final String FIELD="sourceGroups", LEGACY_KEY="tingyu:source-groups:v1";
    static final int MAX_JSON=32768;
    private static final int MAX_GROUPS=64,MAX_MEMBERS=8;
    private TrackSourceGroups(){}

    static JSONArray parse(String raw)throws IOException,JSONException{
        if(raw==null||raw.length()>MAX_JSON)throw new IOException("音源关联数据不可读或过大。");
        JSONTokener reader=new JSONTokener(raw);Object value=reader.nextValue();
        if(!(value instanceof JSONArray)||reader.nextClean()!='\0')throw new IOException("音源关联格式无效，原记录未改动。");
        JSONArray rows=(JSONArray)value;if(rows.length()>MAX_GROUPS)throw new IOException("音源关联组数超过上限。");
        Set<String> seen=new HashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONArray members=rows.optJSONArray(i);
            if(members==null||members.length()<2||members.length()>MAX_MEMBERS)throw new IOException("存在无效的音源关联，原记录未改动。");
            for(int j=0;j<members.length();j++){
                Object id=members.opt(j);
                if(!(id instanceof String)||!validId((String)id)||!seen.add((String)id))throw new IOException("存在无效或重复的音源关联，原记录未改动。");
            }
        }
        return rows;
    }
    static boolean validId(String id){return id!=null&&id.matches("[a-z0-9-]{1,48}");}
    static List<String> members(JSONArray rows,String id){
        for(int i=0;i<rows.length();i++){
            JSONArray row=rows.optJSONArray(i);if(row==null)continue;
            List<String> ids=new ArrayList<>();for(int j=0;j<row.length();j++)ids.add(row.optString(j));
            if(ids.contains(id))return ids;
        }
        return Collections.emptyList();
    }
    static boolean sameRecording(Library.Track a,Library.Track b){
        return TrackMatcher.sameRecording(a,b)&&PlatformCatalog.trackId(a.kind,a.source)&&PlatformCatalog.trackId(b.kind,b.source)
            &&a.duration>0&&b.duration>0&&Math.abs((long)a.duration-b.duration)<=6000;
    }
    static JSONArray change(JSONArray rows,String op,String first,String second,Function<String,Library.Track> tracks)throws IOException{
        if(!validId(first)||!validId(second)||first.equals(second))throw new IOException("请选择两首有效的同曲版本。");
        List<String> a=members(rows,first),b=members(rows,second);
        boolean split="split".equals(op);
        if(!split&&!"merge".equals(op))throw new IOException("无效的音源关联操作。");
        List<String> next=new ArrayList<>();Set<String> excluded=new HashSet<>();
        if(split){
            if(!a.contains(second))throw new IOException("所选关联已变更，请重新打开音源。");
            excluded.addAll(a);next.addAll(a);next.remove(second);
        }else{
            if(a.contains(second))throw new IOException("这两首歌曲已关联。");
            List<String> left=a.isEmpty()?Collections.singletonList(first):a,right=b.isEmpty()?Collections.singletonList(second):b;
            for(String one:left)for(String two:right){
                Library.Track x=tracks.apply(one),y=tracks.apply(two);
                if(!sameRecording(x,y)||!one.equals(x.id)||!two.equals(y.id))
                    throw new IOException("无法确认所有关联曲目是不同平台的同一录音。请核对歌手、版本和时长。");
            }
            Set<String> all=new LinkedHashSet<>(left);all.addAll(right);
            if(all.size()>MAX_MEMBERS||a.isEmpty()&&b.isEmpty()&&rows.length()>=MAX_GROUPS)throw new IOException("本机关联已达到上限。");
            excluded.addAll(all);next.addAll(all);
        }
        JSONArray updated=new JSONArray();
        for(int i=0;i<rows.length();i++){
            JSONArray group=rows.optJSONArray(i);
            if(group!=null&&!excluded.contains(group.optString(0)))updated.put(group);
        }
        if(next.size()>1)updated.put(new JSONArray(next));return updated;
    }
    static void edit(Library library,LibraryStateStore store,String expected,String action,String first,String second,Function<String,Library.Track> lookup)throws IOException,JSONException{
        synchronized(store){
            JSONArray previous=store.sourceGroups();
            if(previous==null||expected==null||!previous.toString().equals(expected))throw new IOException("音源关联尚未迁入或已更新，请重新打开。");
            Library.Track a="merge".equals(action)?lookup.apply(first):null,b="merge".equals(action)?lookup.apply(second):null;
            JSONArray next=change(previous,action,first,second,id->id.equals(first)?a:id.equals(second)?b:lookup.apply(id));
            if(a!=null&&b!=null){
                JSONArray saved=library.rememberNetwork(Arrays.asList(a,b));
                if(!a.id.equals(saved.optString(0))||!b.id.equals(saved.optString(1)))throw new IOException("曲目引用已变更，关联未保存。");
            }
            try{store.saveSourceGroups(expected,next);}
            catch(IOException|JSONException failure){if(a!=null&&b!=null)throw new IOException("曲目引用已保存，音源关联未更新，请重试。",failure);throw failure;}
        }
    }
}
