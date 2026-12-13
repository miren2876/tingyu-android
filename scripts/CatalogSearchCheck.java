package app.tingyu.music;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONObject;

public final class CatalogSearchCheck {
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static AudiusCatalog.Result songs(Library.Track track,int next){return new AudiusCatalog.Result("歌曲",Collections.singletonList(track),0).withNext(next);}
    private static CatalogSearch.Request request(List<CatalogSearch.Request> requests,String provider){
        for(CatalogSearch.Request task:requests)if(provider.equals(task.provider))return task;
        throw new AssertionError("missing request for "+provider);
    }
    public static void main(String[] args)throws Exception{
        Library.Track local=Library.networkTrack("file","content://fixture/doc/42","海岸","Ａ 演唱 / 合唱",240001);
        Library.Track remote=Library.networkTrack("netease","100","新作品","演唱",110005);
        Library.Track second=Library.networkTrack("netease","101","续页","演唱",110005);
        CatalogSearch all=new CatalogSearch("海岸","songs","all");
        all.replaceLocal(all.localMatches(Collections.singletonList(local),new JSONObject()));
        List<CatalogSearch.Request> first=all.requests(CatalogSearch.FIRST);
        check(first.size()==6&&all.busy()&&all.hits().get(0).track==local,"local available during the six anonymous requests");
        for(CatalogSearch.Request job:first)check(job.page==1&&!PlatformBrowse.code(job.provider).isEmpty(),"provider is routed");
        check(all.requests(CatalogSearch.MORE).isEmpty(),"no overlapping pagination");
        CatalogSearch.Request old=request(first,"netease");
        check(all.answer(old,songs(remote,2),null),"first accepted");
        check(!all.answer(old,songs(second,0),null),"repeated callback ignored");
        check(all.answer(request(first,"qq"),null,"测试超时")&&all.error().contains("QQ 音乐：测试超时"),"partial provider failure surfaces while retaining results");
        for(CatalogSearch.Request job:first)if(!job.provider.equals("netease")&&!job.provider.equals("qq"))all.answer(job,new AudiusCatalog.Result("",Collections.emptyList(),0),null);
        check(!all.busy()&&all.hits().size()==2&&all.mayContinue(),"partial results still visible");
        List<CatalogSearch.Request> retry=all.requests(CatalogSearch.RETRY);
        check(retry.size()==1&&"qq".equals(retry.get(0).provider)&&retry.get(0).page==1,"retry only the failed source");
        all.answer(retry.get(0),new AudiusCatalog.Result("",Collections.emptyList(),0),null);
        CatalogSearch.Request more=all.requests(CatalogSearch.MORE).get(0);
        check(more.page==2&&"netease".equals(more.provider),"continue only an available provider");
        all.answer(more,songs(second,3),null);
        CatalogSearch.Request duplicate=all.requests(CatalogSearch.MORE).get(0);
        all.answer(duplicate,songs(second,4),null);
        check(!all.mayContinue()&&all.hits().size()==3&&!all.hasFailures(),"duplicate continuation stops; prior rows preserved");
        CatalogSearch other=new CatalogSearch("新词","artists","netease");
        CatalogSearch.Request next=other.requests(CatalogSearch.FIRST).get(0);
        check(!other.answer(old,songs(remote,2),null)&&other.busy(),"late old keyword/category reply never enters newer session");
        JSONArray entities=new JSONArray()
            .put(new JSONObject().put("id","42").put("title","歌手").put("kind","artist").put("platform","netease"))
            .put(new JSONObject().put("id","42").put("title","错误种类").put("kind","playlist").put("platform","netease"))
            .put(new JSONObject().put("id","42").put("title","错误来源").put("kind","artist").put("platform","qq"));
        other.answer(next,new AudiusCatalog.Result("",Collections.emptyList(),0,entities),null);
        check(other.hits().size()==1&&other.hits().get(0).artist&&"42".equals(other.hits().get(0).id),"artist identity is scoped to provider and category");
        CatalogSearch artists=new CatalogSearch("a 演唱","artists","all");
        check(artists.localMatches(Collections.singletonList(local),new JSONObject()).size()==1,"local artist grouping uses NFKC");
        JSONObject collections=new JSONObject().put("playlists",new JSONArray().put(new JSONObject().put("id","saved").put("title","海岸歌单").put("tracks",new JSONArray().put(local.id))));
        CatalogSearch lists=new CatalogSearch("海岸","lists","all");
        check("saved".equals(lists.localMatches(Arrays.asList(local,remote),collections).get(0).id),"existing local list has real id");
        Path dir=Files.createTempDirectory(Paths.get(args[0]),"search-check-");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            check(store.replace("","{\"liked\":[],\"playlists\":[],\"searchHistory\":[\"甲\",\"乙\"]}"),"seed shared history");
            check(store.updateSearchHistory("乙",false).equals(Arrays.asList("乙","甲")),"reuse recent word without duplicate");
            check(store.updateSearchHistory("乙",true).equals(Collections.singletonList("甲")),"remove only one word");
            for(int i=0;i<15;i++)store.updateSearchHistory("检索"+i,false);
            JSONObject actual=new JSONObject(new LibraryStateStore(dir.toFile()).read());
            check(actual.getJSONArray("searchHistory").length()==12&&"检索14".equals(actual.getJSONArray("searchHistory").getString(0)),"history limit and persistence");
            check(store.updateSearchHistory("",true).isEmpty(),"explicit clear");
        }finally{Files.deleteIfExists(dir.resolve("library-state-v1.new"));Files.deleteIfExists(dir.resolve("library-state-v1.json"));Files.delete(dir);}
        System.out.println("PASS shared directory: local and public result merge, requests, retries, pagination, stale response isolation, entity identity, history.");
    }
}
