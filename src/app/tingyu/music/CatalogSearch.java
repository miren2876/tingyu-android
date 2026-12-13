package app.tingyu.music;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/** One submitted keyword/category/source; late replies cannot enter a different session. */
final class CatalogSearch {
    static final String[] PROVIDERS={"netease","qq","kuwo","kugou","migu","qishui"};
    static final int FIRST=0,MORE=1,RETRY=2;
    final String word,type,scope;
    final SourcePlugins.MusicFreeSource plugin;
    private final Map<String,Hit> local=new LinkedHashMap<>(),online=new LinkedHashMap<>();
    private final Map<String,Request> waiting=new LinkedHashMap<>(),failed=new LinkedHashMap<>();
    private final Map<String,String> errors=new LinkedHashMap<>();
    private final Map<String,Integer> continuation=new LinkedHashMap<>();

    CatalogSearch(String word,String type,String scope){this(word,type,scope,null);}
    CatalogSearch(String word,String type,String scope,SourcePlugins.MusicFreeSource plugin){
        this.word=word;this.type=type;this.scope=scope;
        this.plugin=plugin!=null&&SourcePlugins.scriptId(scope)&&scope.equals(plugin.id)?plugin:null;
    }

    static final class Hit {
        final String id,title,caption,platform,artwork;
        final boolean artist;
        final Library.Track track;
        final List<Library.Track> localTracks;
        final SourcePlugins.BrowseResult pluginResult;
        final SourcePlugins.BrowseEntity pluginEntity;
        Hit(Library.Track track){this(track,null);}
        Hit(Library.Track track,SourcePlugins.BrowseResult result){
            pluginResult=result;pluginEntity=null;
            id=track.id;title=track.title;caption=track.artist+(result!=null?" · MusicFree · 仅播放":PlatformCatalog.valid(track.kind)?" · "+PlatformCatalog.name(track.kind):"");
            platform=track.kind;artwork=track.artwork;artist=false;this.track=track;localTracks=null;
        }
        Hit(String id,String title,String caption,String platform,String artwork,boolean artist,List<Library.Track> localTracks){
            this.id=id;this.title=title;this.caption=caption;this.platform=platform;this.artwork=artwork;this.artist=artist;this.localTracks=localTracks;track=null;pluginResult=null;pluginEntity=null;
        }
        Hit(SourcePlugins.BrowseEntity item,SourcePlugins.BrowseResult result){
            id=item.id;title=item.title;caption=item.subtitle.isEmpty()?"MusicFree · 仅播放":item.subtitle+" · MusicFree";platform="script";artwork=item.artwork;
            artist="artist".equals(item.kind);track=null;localTracks=null;pluginEntity=item;pluginResult=result;
        }
        String key(){return track!=null?"track:"+id:platform+":"+(artist?"artist:":"list:")+id;}
    }
    static final class Request {
        final String provider;
        final int page;
        Request(String provider,int page){this.provider=provider;this.page=page;}
    }
    List<Hit> hits(){
        Map<String,Hit> rows=new LinkedHashMap<>(local);rows.putAll(online);return new ArrayList<>(rows.values());
    }
    boolean busy(){return !waiting.isEmpty();}
    boolean mayContinue(){return !continuation.isEmpty();}
    boolean hasFailures(){return !failed.isEmpty();}
    String error(){return String.join("；",errors.values());}
    List<Request> requests(int action){
        if(busy())return Collections.emptyList();
        if(action==MORE){for(Map.Entry<String,Integer> each:continuation.entrySet())add(each.getKey(),each.getValue());}
        else if(action==RETRY&&hasFailures()){for(Request each:failed.values())add(each.provider,each.page);}
        else if(action==FIRST){
            if(plugin!=null)add(plugin.id,1);
            else for(String provider:PROVIDERS)if("all".equals(scope)||provider.equals(scope))add(provider,1);
        }
        return new ArrayList<>(waiting.values());
    }
    private void add(String provider,int page){waiting.put(provider,new Request(provider,page));}
    void replaceLocal(List<Hit> rows){local.clear();for(Hit row:rows)local.put(row.key(),row);}

    boolean answer(Request request,AudiusCatalog.Result result,String failure){
        if(plugin!=null||waiting.get(request.provider)!=request)return false;
        waiting.remove(request.provider);continuation.remove(request.provider);
        if(failure!=null||result==null){
            failed.put(request.provider,request);errors.put(request.provider,PlatformCatalog.name(request.provider)+"："+(failure!=null?failure:"没有收到结果"));return true;
        }
        failed.remove(request.provider);errors.remove(request.provider);
        int before=online.size();
        if("songs".equals(type))for(Library.Track track:result.tracks){Hit row=new Hit(track);online.put(row.key(),row);}
        else for(int i=0;i<result.entities.length();i++){
            JSONObject item=result.entities.optJSONObject(i);if(item==null)continue;
            String id=item.optString("id"),name=item.optString("title"),platform=item.optString("platform");
            boolean artist="artists".equals(type);
            if(id.isEmpty()||name.isEmpty()||!request.provider.equals(platform)||!(artist?"artist":"playlist").equals(item.optString("kind")))continue;
            Hit row=new Hit(id,name,item.optString("subtitle",PlatformCatalog.name(platform)),platform,PlatformCatalog.artUrl(item.optString("artwork")),artist,null);
            online.put(row.key(),row);
        }
        if(result.nextPage>request.page&&result.nextPage<=30&&(request.page==1||online.size()>before))continuation.put(request.provider,result.nextPage);
        return true;
    }

    boolean answerPlugin(Request request,SourcePlugins.BrowseResult result,String failure){
        if(plugin==null||!plugin.id.equals(request.provider)||waiting.get(request.provider)!=request)return false;
        waiting.remove(request.provider);online.clear();
        if(result==null||failure!=null){
            failed.put(request.provider,request);errors.put(request.provider,failure==null?"插件没有返回结果。":failure);return true;
        }
        failed.remove(request.provider);errors.remove(request.provider);
        if("songs".equals(type))for(Library.Track track:result.tracks){Hit row=new Hit(track,result);online.put(row.key(),row);}
        else for(SourcePlugins.BrowseEntity item:result.entities){
            if(!plugin.id.equals(item.plugin)||!("artists".equals(type)?"artist":"playlist").equals(item.kind))continue;
            Hit row=new Hit(item,result);online.put(row.key(),row);
        }
        return true;
    }
    void pluginChanged(){
        if(plugin==null)return;
        waiting.clear();online.clear();failed.put(plugin.id,new Request(plugin.id,1));errors.put(plugin.id,"插件设置已变更，请重新读取。");
    }

    List<Hit> localMatches(List<Library.Track> all,JSONObject app){
        if(plugin!=null)return Collections.emptyList();
        String term=PlaylistOrder.fold(word);
        List<Library.Track> pool=new ArrayList<>();
        Map<String,Library.Track> byId=new LinkedHashMap<>();
        for(Library.Track track:all){
            byId.put(track.id,track);
            if("all".equals(scope)||scope.equals(track.kind))pool.add(track);
        }
        List<Hit> hits=new ArrayList<>();
        if("songs".equals(type)){
            for(Library.Track track:pool)if(PlaylistOrder.matches(track.title,track.artist,term))hits.add(new Hit(track));
        }else if("artists".equals(type)){
            Map<String,Hit> artists=new LinkedHashMap<>();
            for(Library.Track track:pool)for(String name:track.artist.split(" / ")){
                String normalized=PlaylistOrder.fold(name);
                if(normalized.isEmpty()||!normalized.contains(term)||"未知歌手".equals(name)||name.startsWith("发布者："))continue;
                Hit hit=artists.get(normalized);
                if(hit==null){hit=new Hit(normalized,name,"已加入曲目","local","",true,new ArrayList<>());artists.put(normalized,hit);}
                if(!hit.localTracks.contains(track))hit.localTracks.add(track);
            }
            hits.addAll(artists.values());
        }else{
            if("all".equals(scope))addCollection(hits,term,"likes","我喜欢的音乐",app.optJSONArray("liked"),byId);
            JSONArray lists=app.optJSONArray("playlists");
            for(int i=0;lists!=null&&i<lists.length();i++){
                JSONObject row=lists.optJSONObject(i);if(row==null)continue;
                addCollection(hits,term,row.optString("id"),row.optString("title"),row.optJSONArray("tracks"),byId);
            }
        }
        return hits;
    }
    private void addCollection(List<Hit> hits,String term,String id,String name,JSONArray ids,Map<String,Library.Track> pool){
        if(id.isEmpty()||name.isEmpty()||!PlaylistOrder.fold(name).contains(term))return;
        boolean scoped="all".equals(scope);int count=0;String cover="";
        for(int i=0;ids!=null&&i<ids.length();i++){
            Library.Track track=pool.get(ids.optString(i));if(track==null)continue;
            if(scope.equals(track.kind))scoped=true;
            if(cover.isEmpty())cover=track.artwork;count++;
        }
        if(scoped)hits.add(new Hit(id,name,count+" 首 · 已加入","local",cover,false,null));
    }
}
