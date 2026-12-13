package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Compatibility with tingyu-playlists-v1. Only local metadata, no URLs or credentials. */
final class LegacyPlaylistBackup {
    private static final String FORMAT="tingyu-playlists-v1";
    private LegacyPlaylistBackup() {}

    static final class Group {
        final String title;
        final boolean likes;
        final List<String> ids;
        Group(String title,boolean likes,List<String> ids){this.title=title;this.likes=likes;this.ids=ids;}
    }
    static final class Preview {
        final List<Group> groups=new ArrayList<>();
        final Map<String,JSONObject> songs=new HashMap<>();
        int missed;
    }

    static JSONObject exportLists(JSONObject app,JSONArray catalog)throws JSONException{
        Map<String,JSONObject> songs=new HashMap<>();
        for(int i=0;i<catalog.length();i++){
            JSONObject song=catalog.optJSONObject(i);
            if(song!=null)songs.put(song.optString("id"),song);
        }
        JSONObject order=app.optJSONObject("manual");
        JSONArray playlists=new JSONArray(),rows=app.getJSONArray("playlists");
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);
            playlists.put(new JSONObject().put("title",row.getString("title"))
                .put("tracks",exportRows(row.getJSONArray("tracks"),order==null?null:order.optJSONArray(row.getString("id")),songs)));
        }
        return new JSONObject().put("format",FORMAT)
            .put("likes",exportRows(app.getJSONArray("liked"),order==null?null:order.optJSONArray("likes"),songs)).put("playlists",playlists);
    }
    private static JSONArray exportRows(JSONArray members,JSONArray order,Map<String,JSONObject> songs)throws JSONException{
        Set<String> ids=new LinkedHashSet<>(),ordered=new LinkedHashSet<>();
        for(int i=0;i<members.length();i++)ids.add(members.getString(i));
        for(int i=0;order!=null&&i<order.length();i++)if(ids.contains(order.optString(i)))ordered.add(order.getString(i));
        ordered.addAll(ids);
        JSONArray out=new JSONArray();
        for(String id:ordered){JSONObject track=songs.get(id);if(track!=null)out.put(new JSONObject().put("title",track.optString("title")).put("artist",track.optString("artist")));}
        return out;
    }

    static Preview parse(String raw,JSONArray catalog)throws JSONException{
        JSONObject file=new JSONObject(raw.startsWith("\uFEFF")?raw.substring(1):raw);
        JSONArray rows=file.optJSONArray("playlists");
        if(!FORMAT.equals(file.optString("format"))||rows==null||rows.length()>150)throw new JSONException("请选择听屿导出的 JSON 歌单备份。");
        Preview result=new Preview();Map<String,String> byName=new HashMap<>();
        for(int i=0;i<catalog.length();i++){
            JSONObject track=catalog.optJSONObject(i);if(track==null)continue;
            String id=track.optString("id");if(!id.matches("[a-z0-9-]{1,48}"))continue;
            String key=identity(track);
            byName.put(key,byName.containsKey(key)?null:id);result.songs.put(id,track);
        }
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);
            if(row==null||!(row.opt("title") instanceof String)||row.optString("title").trim().isEmpty()||row.optJSONArray("tracks")==null)
                throw new JSONException("歌单缺少名称或曲目列表。");
            String title=row.getString("title").trim();
            result.groups.add(new Group(title.substring(0,Math.min(title.length(),32)),false,match(row.getJSONArray("tracks"),byName,result)));
        }
        List<String> likes=match(file.optJSONArray("likes"),byName,result);
        if(!likes.isEmpty())result.groups.add(new Group("合并喜欢的歌曲",true,likes));
        return result;
    }
    private static List<String> match(JSONArray rows,Map<String,String> songs,Preview result){
        Set<String> ids=new LinkedHashSet<>();
        for(int i=0;rows!=null&&i<Math.min(rows.length(),2000);i++){
            JSONObject row=rows.optJSONObject(i);String id=row!=null?songs.get(identity(row)):null;
            if(id==null)result.missed++;else ids.add(id);
        }
        return new ArrayList<>(ids);
    }
    private static String identity(JSONObject track){return new JSONArray().put(fold(track.opt("title"))).put(fold(track.opt("artist"))).toString();}
    private static String fold(Object v){return v instanceof String?Normalizer.normalize((String)v,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim():"";}
}
