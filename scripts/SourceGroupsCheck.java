package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

public final class SourceGroupsCheck {
    interface Work {void run() throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void reject(Work work,String why)throws Exception{
        try{work.run();throw new AssertionError(why);}catch(IOException|org.json.JSONException expected){}
    }
    private static LegacyLocalReader.Value groups(JSONObject slot)throws Exception{
        return LegacyLocalReader.decode(new JSONObject().put("library",JSONObject.NULL).put("backup",JSONObject.NULL)
            .put("groups",slot).put("downloads",JSONObject.NULL).toString(),LegacyLocalReader.GROUPS).groups;
    }
    public static void main(String[] args)throws Exception{
        Library.Track a=Library.networkTrack("netease","14567","测试录音","测试歌手",209000);
        Library.Track b=Library.networkTrack("qq","00398gmY3N9qxW","测试录音","测试歌手",210000);
        Library.Track c=Library.networkTrack("qishui","5728471224321341","测试录音 (现场)","测试歌手",210000);
        Library.Track differentArtist=Library.networkTrack("kuwo","5679","测试录音","另一歌手",209000);
        Library.Track unknownTime=Library.networkTrack("kuwo","5678","测试录音","测试歌手",0);
        Map<String,Library.Track> tracks=new HashMap<>();for(Library.Track row:Arrays.asList(a,b,c,differentArtist,unknownTime))tracks.put(row.id,row);
        check(TrackSourceGroups.sameRecording(a,b),"matching public identities with the same singer/version and measured duration are accepted");
        check(!TrackSourceGroups.sameRecording(a,c)&&!TrackSourceGroups.sameRecording(a,differentArtist)&&!TrackSourceGroups.sameRecording(a,unknownTime),"reject live versions, different singers and unknown duration");
        JSONArray legal=TrackSourceGroups.change(new JSONArray(),"merge",a.id,b.id,tracks::get);
        check(TrackSourceGroups.members(legal,a.id).equals(Arrays.asList(a.id,b.id)),"explicit pair is saved as IDs, not a stream or account");
        JSONArray mixed=new JSONArray().put(new JSONArray(Arrays.asList(b.id,c.id)));
        reject(()->TrackSourceGroups.change(mixed,"merge",a.id,b.id,tracks::get),"transitive merge must reject mismatched new links");
        check(mixed.length()==1&&TrackSourceGroups.members(mixed,b.id).contains(c.id),"rejected edit leaves old groups untouched");
        reject(()->TrackSourceGroups.change(new JSONArray(),"merge",a.id,"another-id",key->key.equals(a.id)?a:b),"do not associate a different ID than the metadata that was checked");
        check(groups(new JSONObject().put("missing",true).put("value","[]"))==null,"ambiguous callback does not mark migration complete");
        check(TrackSourceGroups.change(legal,"split",a.id,b.id,tracks::get).length()==0,"split only removes a relationship");
        reject(()->TrackSourceGroups.parse("[[\"a\",\"b\"],[\"b\",\"c\"]]"),"reject duplicate membership instead of changing it silently");
        reject(()->TrackSourceGroups.parse("[[\"a\",\"https://invalid.example/\"]]"),"migration cannot store URLs or credentials");
        check(LegacyLocalReader.decode("null",LegacyLocalReader.GROUPS).groups==null&&LegacyLocalReader.decode("{}",LegacyLocalReader.GROUPS).groups==null,"unknown WebView result is not evidence of empty data");
        check("[]".equals(groups(new JSONObject().put("missing",true)).array()),"a confirmed absence can advance the migration");
        check(legal.toString().equals(groups(new JSONObject().put("value",legal.toString())).array()),"exact stored text feeds the validating owner");

        Path root=Paths.get(args[0]).toAbsolutePath().normalize(),directory=Files.createTempDirectory(root,"source-group-check-");
        check(directory.getParent().equals(root),"only write to disposable test scope");
        Path staging=directory.resolve("library-state-v1.new"),state=directory.resolve("library-state-v1.json");
        try{
            String classic="{\"liked\":[\"old\"],\"playlists\":[{\"id\":\"playlist\",\"title\":\"家中收藏\",\"tracks\":[\"old\"]}]}";
            LibraryStateStore store=new LibraryStateStore(directory.toFile());
            reject(()->store.seedSourceGroups(legal.toString()),"relationship seed cannot create an empty library before upgrade");
            check(store.replace("",classic)&&store.sourceGroups()==null,"older canonical library has not read the separate key");
            reject(()->store.seedSourceGroups("not-json"),"malformed legacy must not be marked complete");
            Files.createDirectory(staging);
            reject(()->store.seedSourceGroups(legal.toString()),"write failure leaves migration pending");
            check(store.sourceGroups()==null&&store.read().equals(classic),"failed atomic write preserves library bytes and readiness");
            Files.delete(staging);
            check(store.seedSourceGroups(legal.toString())&&!store.seedSourceGroups("[]"),"first successful seed wins");
            check(store.isLiked("old")&&store.sourceGroups().toString().equals(legal.toString()),"migrating associations preserves all existing collections");
            String raw=store.read();JSONObject stale=new JSONObject(raw);stale.remove("sourceGroups");
            check(!store.replace(raw,stale.toString()),"even a fresh generic classic write cannot erase a new canonical field");
            JSONObject same=new JSONObject(raw).put("wifiOnly",true);
            check(store.replace(raw,same.toString()),"ordinary classic writes can carry the same canonical association snapshot");
            store.applyRestore(new JSONObject().put("settings",new JSONObject().put("wifiOnly",false)));
            check(store.sourceGroups().toString().equals(legal.toString())&&!store.snapshot().contains("sourceGroups"),"restore preserves the association; cloud projection excludes it");
            store.saveSourceGroups(legal.toString(),TrackSourceGroups.change(legal,"split",a.id,b.id,tracks::get));
            reject(()->store.saveSourceGroups(legal.toString(),legal),"stale split/merge confirmation cannot overwrite a newer relation");
            LibraryStateStore reopened=new LibraryStateStore(directory.toFile());
            check(reopened.sourceGroups().length()==0&&!reopened.seedSourceGroups(legal.toString()),"explicit split survives reopening and cannot resurrect the old origin value");
        }finally{Files.deleteIfExists(staging);Files.deleteIfExists(state);Files.delete(directory);}
        System.out.println("PASS source groups: same-recording scope, bounded read, failed migration retry, original library, atomic edit and reopen.");
    }
}
