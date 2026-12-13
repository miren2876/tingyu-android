package app.tingyu.music;

import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

public final class MusicFreeNativeCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        String id="js-111111111111111111111111",other="js-222222222222222222222222";
        SourcePlugins.MusicFreeSource explicit=new SourcePlugins.MusicFreeSource(id,"本地测试插件");
        CatalogSearch all=new CatalogSearch("fixture","songs","all",explicit);
        check(all.plugin==null&&all.requests(CatalogSearch.FIRST).size()==6,"selecting all never includes a plugin");
        check(all.requests(CatalogSearch.FIRST).isEmpty(),"do not schedule a second batch while in flight");
        CatalogSearch unselected=new CatalogSearch("fixture","songs",id);
        check(unselected.requests(CatalogSearch.FIRST).isEmpty(),"a string resembling a plugin id is not permission to search");
        CatalogSearch wrongChoice=new CatalogSearch("fixture","lists",other,explicit);
        check(wrongChoice.requests(CatalogSearch.FIRST).isEmpty(),"an explicitly chosen source cannot authorize another scope");
        CatalogSearch selected=new CatalogSearch("fixture","songs",id,explicit);
        List<CatalogSearch.Request> one=selected.requests(CatalogSearch.FIRST);
        check(one.size()==1&&id.equals(one.get(0).provider),"only the selected plugin receives the request");
        CatalogSearch.Request ticket=one.get(0);
        check(!selected.answer(ticket,new AudiusCatalog.Result("test",Collections.emptyList(),0),null),"public result cannot answer a plugin request");
        Library.Track transientTrack=SourcePlugins.describe(id,new JSONObject().put("id","fixture-song").put("title","测试曲目").put("artist","测试歌手"));
        check(selected.localMatches(Collections.singletonList(transientTrack),new JSONObject()).isEmpty(),"do not blend local data into another source workflow");
        selected.pluginChanged();
        check(!selected.answerPlugin(ticket,null,"迟到请求")&&selected.hits().isEmpty()&&selected.hasFailures(),"changed plugin settings invalidate the old request");
        CatalogSearch.Request retry=selected.requests(CatalogSearch.RETRY).get(0);
        check(retry!=ticket&&id.equals(retry.provider)&&selected.answerPlugin(retry,null,"插件已停用"),"retry remains scoped and makes the failure visible");
        CatalogSearch next=new CatalogSearch("another","artists",other,new SourcePlugins.MusicFreeSource(other,"另一个本地插件"));
        next.requests(CatalogSearch.FIRST);
        check(!next.answerPlugin(retry,null,"过期"),"another plugin cannot consume an old response");
        check("script".equals(transientTrack.kind)&&!QueueStore.catalogReference(transientTrack),"plugin playback is not a persisted catalogue reference");
        JSONObject encoded=QueueStore.encode(Collections.singletonList(transientTrack.id),transientTrack.id,2000,9000,"fixture",key->transientTrack);
        check(encoded.getJSONArray("rows").length()==0&&QueueStore.decode(encoded.toString(),key->transientTrack).ids.isEmpty(),"temporary playback cannot be restored as a persisted queue entry");
        check(PlaylistImporter.fromTracks("fixture",Collections.singletonList(transientTrack)).choices.isEmpty(),"temporary results cannot be imported into collections");
        System.out.println("PASS MusicFree native explicit source, stale and cross-scope isolation, retry, and temporary playback boundaries.");
    }
}
