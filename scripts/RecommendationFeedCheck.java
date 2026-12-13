package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class RecommendationFeedCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static Library.Track track(String id,String title,String artist,String kind){return new Library.Track(id,title,artist,kind,"fixture",10000,"");}
    public static void main(String[] args)throws Exception{
        Library.Track sample=track("demo-wave","样例","听屿","demo"), publicSong=track("remote","榜单","歌手","netease");
        Library.Track favorite=track("one","本机一","歌手Ａ","media"), familiar=track("two","本机二","歌手a","file"), other=track("three","本机三","陌生","url");
        List<Library.Track> catalog=Arrays.asList(sample,publicSong,other,favorite,familiar);
        List<Library.Track> daily=RecommendationFeed.localDaily(catalog,Collections.singleton("one"),"Sat Dec 12 2026");
        check(daily.size()==3&&daily.get(2)==other&&!daily.contains(publicSong)&&!daily.contains(sample),"daily only uses real local material when available and prioritizes familiar artist");
        check(daily.equals(RecommendationFeed.localDaily(catalog,Collections.singleton("one"),"Sat Dec 12 2026")),"same-day order is stable");
        check(RecommendationFeed.localDaily(Arrays.asList(publicSong,sample),Collections.emptySet(),"day").equals(Collections.singletonList(sample)),"demo fallback stays explicitly local");
        Library.Track duplicate=track("dup","本机一","歌手a","qishui");
        check(RecommendationFeed.roam(Arrays.asList(Arrays.asList(favorite,other),Arrays.asList(duplicate,publicSong))).equals(Arrays.asList(favorite,other,publicSong)),"round-robin source order with duplicate recording suppressed");
        List<Library.Track> longList=new ArrayList<>();for(int n=0;n<500;n++)longList.add(track("track"+n,"song"+n,"artist","qq"));
        check(RecommendationFeed.roam(Collections.singletonList(longList)).size()==400,"radio queue obeys player limit");
        JSONArray entities=new JSONArray()
            .put(new JSONObject().put("id","41").put("title","网易云榜单").put("platform","netease").put("kind","playlist"))
            .put(new JSONObject().put("id","41").put("title","重复项").put("platform","netease").put("kind","playlist"))
            .put(new JSONObject().put("id","42").put("title","不属于本平台").put("platform","qq").put("kind","playlist"))
            .put(new JSONObject().put("id","43").put("title","并非榜单").put("platform","netease").put("kind","artist"));
        AudiusCatalog.Result result=new AudiusCatalog.Result("热歌榜",Collections.singletonList(publicSong),0,entities);
        check(RecommendationFeed.lists(result,"netease").size()==1&&"41".equals(RecommendationFeed.lists(result,"netease").get(0).id),"only matching provider playlist identities enter the grid");
        RecommendationFeed feed=new RecommendationFeed(), otherProvider=new RecommendationFeed();
        Object first=feed.begin();check(feed.begin()==null&&feed.state().loading,"concurrent consumers share one inflight request");
        check(!otherProvider.finish(first,new CatalogRequests.Reply(result,"",false),""),"cannot paint another provider");
        feed.finish(first,new CatalogRequests.Reply(result,"公开推荐",false),"");Object refresh=feed.begin();
        check(!feed.finish(first,null,"迟到")&&feed.state().tracks().size()==1,"stale completion cannot replace selected batch");
        feed.finish(refresh,null,"网络测试失败");check(!feed.state().loading&&feed.state().tracks().get(0)==publicSong&&!feed.state().error.isEmpty(),"failed explicit refresh preserves previous batch");
        Path dir=Files.createTempDirectory(Paths.get(args[0]),"recommend-check-");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            check(store.replace("","{\"liked\":[],\"playlists\":[],\"dailySource\":\"local\",\"discoverSource\":\"netease\"}"),"initial prefs");
            store.setRecommendationSource(true,"qq");store.setRecommendationSource(false,"local");store.setRoamSources(Arrays.asList("qishui","qq","qishui"));
            JSONObject state=new JSONObject(new LibraryStateStore(dir.toFile()).read());
            check("qq".equals(state.getString("dailySource"))&&"local".equals(state.getString("discoverSource"))&&RecommendationFeed.roamSources(state.getJSONArray("roamSources")).equals(Arrays.asList("qishui","qq")),"scope choices persist independently and preserve order");
            String saved=store.read();
            try{store.setRoamSources(Collections.singletonList("qq"));throw new AssertionError("accepted single source");}catch(IOException expected){}
            try{store.setRecommendationSource(true,"example.invalid");throw new AssertionError("accepted unknown source");}catch(IOException expected){}
            check(saved.equals(store.read()),"invalid scope does not mutate settings");
        }finally{Files.deleteIfExists(dir.resolve("library-state-v1.new"));Files.deleteIfExists(dir.resolve("library-state-v1.json"));Files.delete(dir);}
        System.out.println("PASS recommendations: daily local ordering, independent source settings, scoped refresh, chart identities, and deduplicated radio queue.");
    }
}
