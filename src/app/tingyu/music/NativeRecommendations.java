package app.tingyu.music;

import android.app.Activity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Activity-scoped feed cache. No view owns provider credentials or fetch algorithms. */
final class NativeRecommendations {
    static final class Settings {
        final String daily,discover;
        final List<String> roam;
        Settings(JSONObject state){
            daily=RecommendationFeed.source(state.optString("dailySource"),true);
            discover=RecommendationFeed.source(state.optString("discoverSource"),false);
            roam=RecommendationFeed.roamSources(state.optJSONArray("roamSources"));
        }
    }
    private static final class Slot {
        final RecommendationFeed feed=new RecommendationFeed();
        final List<Consumer<RecommendationFeed.State>> waiting=new ArrayList<>();
    }
    private final Activity activity;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files,network;
    private final Runnable settingsChanged;
    private final Map<String,Slot> feeds=new LinkedHashMap<>();
    private String localDate="";

    NativeRecommendations(Activity activity,Library library,LibraryStateStore store,Executor files,Executor network,Runnable settingsChanged){
        this.activity=activity;this.library=library;this.store=store;this.files=files;this.network=network;this.settingsChanged=settingsChanged;
    }
    void settings(Consumer<Settings> done,Consumer<String> failed){
        files.execute(()->{
            try{
                String value=store.read();Settings settings=new Settings(value.isEmpty()?new JSONObject():new JSONObject(value));
                ui(()->done.accept(settings));
            }catch(Exception error){ui(()->failed.accept("无法读取推荐设置，请重试。"));}
        });
    }
    void changeSource(boolean daily,String chosen,Runnable success,Consumer<String> failed){
        save(()->{store.setRecommendationSource(daily,chosen);return null;},success,failed);
    }
    void changeRoam(List<String> chosen,Runnable success,Consumer<String> failed){
        save(()->{store.setRoamSources(chosen);return null;},success,failed);
    }
    private void save(java.util.concurrent.Callable<Void> change,Runnable success,Consumer<String> failed){
        files.execute(()->{
            try{change.call();ui(()->{settingsChanged.run();success.run();});}
            catch(Exception error){ui(()->failed.accept("未能保存推荐设置，请重试。"));}
        });
    }

    void accountChanged(){feeds.remove("daily:netease");}
    void libraryChanged(){feeds.remove("local");}
    RecommendationFeed.State current(String source,boolean daily){return slot(source,daily).feed.state();}
    void load(String source,boolean daily,boolean refresh,Consumer<RecommendationFeed.State> listener){
        Slot slot=slot(source,daily);RecommendationFeed.State previous=slot.feed.state();
        if(!refresh&&!previous.loading&&previous.reply!=null){listener.accept(previous);return;}
        slot.waiting.add(listener);Object ticket=slot.feed.begin();
        listener.accept(slot.feed.state());
        if(ticket==null)return;
        boolean local="local".equals(source);String day=localDate;
        (local?files:network).execute(()->{
            CatalogRequests.Reply result=null;String failure="";
            try{result=local?localReply(day):CatalogRequests.recommendations(activity,source,daily);}
            catch(Exception error){failure=local?"暂时无法读取本机曲库。":PublicHttps.message(error,"平台暂未返回，请检查网络后重试。");}
            CatalogRequests.Reply reply=result;String reason=failure;
            ui(()->{
                if(!feeds.containsValue(slot)||!slot.feed.finish(ticket,reply,reason))return;
                List<Consumer<RecommendationFeed.State>> listeners=new ArrayList<>(slot.waiting);slot.waiting.clear();
                for(Consumer<RecommendationFeed.State> observer:listeners)observer.accept(slot.feed.state());
            });
        });
    }
    private Slot slot(String source,boolean daily){
        if("local".equals(source)){
            String today=new SimpleDateFormat("EEE MMM dd yyyy",Locale.US).format(new Date());
            if(!today.equals(localDate)){localDate=today;feeds.remove("local");}
            return feeds.computeIfAbsent("local",ignored->new Slot());
        }
        return feeds.computeIfAbsent((daily?"daily:":"discover:")+source,ignored->new Slot());
    }
    private CatalogRequests.Reply localReply(String day)throws Exception{
        String value=store.read();JSONObject state=value.isEmpty()?new JSONObject():new JSONObject(value);
        Set<String> familiar=new LinkedHashSet<>();addIds(familiar,state.optJSONArray("liked"),2000);
        JSONArray played=new JSONArray(library.playedJson());int recent=0;
        for(int i=0;i<played.length()&&recent<8;i++){
            JSONObject row=played.optJSONObject(i);if(row==null)continue;
            String id=row.optString("id");if(id.isEmpty())continue;familiar.add(id);recent++;
        }
        if(recent<8)addIds(familiar,state.optJSONArray("recent"),8-recent);
        List<Library.Track> catalog=new ArrayList<>();JSONArray items=new JSONArray(library.listJson());
        for(int i=0;i<items.length();i++){
            JSONObject row=items.optJSONObject(i);Library.Track track=row==null?null:library.find(row.optString("id"));if(track!=null)catalog.add(track);
        }
        List<Library.Track> tracks=RecommendationFeed.localDaily(catalog,familiar,day);
        String hint=tracks.isEmpty()?"导入本机音乐后会生成推荐。":"demo".equals(tracks.get(0).kind)?"尚未导入本机音频，显示听屿的试听样例。":"根据已加入曲库、喜欢和最近播放生成。";
        return new CatalogRequests.Reply(new AudiusCatalog.Result("本机精选",tracks,0),hint,false);
    }
    private static void addIds(Set<String> list,JSONArray raw,int limit){for(int i=0;raw!=null&&i<Math.min(raw.length(),limit);i++){String id=raw.optString(i);if(!id.isEmpty())list.add(id);}}
    private void ui(Runnable work){activity.runOnUiThread(()->{if(!activity.isFinishing()&&!activity.isDestroyed())work.run();});}
}
