package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONObject;

public final class NativeDownloadsCheck {
    interface Operation {void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void reject(Operation op,String why)throws Exception{try{op.run();throw new AssertionError(why);}catch(IOException|org.json.JSONException expected){}}
    public static void main(String[] args)throws Exception{
        String scope=LegacyLocalReader.script(LegacyLocalReader.DOWNLOADS);
        check(scope.contains(DownloadRecords.LEGACY_KEY)&&!scope.contains(TrackSourceGroups.LEGACY_KEY)&&scope.contains("location.origin!=="),"read only the pending known key at the old origin");
        String frame="{\"library\":null,\"backup\":null,\"groups\":null,\"downloads\":";
        LegacyLocalReader.Result onlyDownloads=LegacyLocalReader.decode(frame+"{\"value\":\"[\\\"old\\\"]\"}}",LegacyLocalReader.DOWNLOADS);
        check(onlyDownloads.groups==null&&onlyDownloads.library==null&&"[\"old\"]".equals(onlyDownloads.downloads.array()),"one pending result cannot imply that another key was empty");
        check("[]".equals(LegacyLocalReader.decode(frame+"{\"missing\":true}}",LegacyLocalReader.DOWNLOADS).downloads.array())
            &&LegacyLocalReader.decode(frame+"null}",LegacyLocalReader.DOWNLOADS).downloads==null,"confirmed absence differs from an unavailable origin");
        reject(()->DownloadRecords.parse("[\"content://a/b\"]"),"legacy key accepts IDs only, not an instruction or document path");
        check(DownloadRecords.eligible(Arrays.asList("old","other","old"),Collections.singleton("old")).equals(Collections.singleton("old")),"selection is limited to actually saved IDs");
        Library.Track fixture=new Library.Track("song","Fixture","Artist","file","content://fixture/original",9000,"");
        Library.DownloadCopy first=new Library.DownloadCopy(fixture,"私有目录","private:key1:100:4",4,true);
        Library.DownloadCopy later=new Library.DownloadCopy(fixture,"私有目录","private:key2:100:4",4,true);
        Library.DownloadCopy moved=new Library.DownloadCopy(fixture,"共享目录","document:fixture:4:19",4,false);
        check(first.same(first)&&!first.same(later)&&!first.same(moved)&&!first.same(null),"confirmation cannot delete a replacement or different copy of the same song");
        DownloadTasks.Task running=DownloadTasks.queue("running","正在下载",""),past=DownloadTasks.queue("past","已结束","");
        past.fail("临时失败");DownloadTasks.clearHistory();
        check(DownloadTasks.pending(running.id)&&DownloadTasks.snapshot().contains(running.id)&&!DownloadTasks.snapshot().contains(past.id),"task cleanup cannot cancel a transfer");

        Path root=Paths.get(args[0]).toAbsolutePath().normalize(),dir=Files.createTempDirectory(root,"downloads-check-");
        check(dir.getParent().equals(root),"use only the disposable test directory");
        Path original=dir.resolve("original.wav"),copy=dir.resolve("managed-copy.audio"),staging=dir.resolve("library-state-v1.new"),state=dir.resolve("library-state-v1.json");
        try{
            byte[] bytes={11,22,33};Files.write(original,bytes);Files.write(copy,bytes);
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            reject(()->store.seedClearedDownloads("[]"),"record migration cannot preempt primary library seed");
            check(store.replace("","{\"liked\":[\"stay\"],\"playlists\":[]}")&&store.clearedDownloads()==null,"legacy library starts pending");
            check(store.seedSourceGroups("[[\"a\",\"b\"]]"),"both keys are managed by the same store");
            reject(()->store.clearDownloadRecords(Collections.singleton("song"),Collections.singleton("song")),"cannot write hidden state during pending migration");
            Files.createDirectory(staging);reject(()->store.seedClearedDownloads("[\"old\"]"),"failed handoff cannot mark migrated");
            check(store.clearedDownloads()==null&&store.isLiked("stay"),"failed migration leaves file and existing preferences untouched");Files.delete(staging);
            check(store.seedClearedDownloads("[\"old\"]")&&!store.seedClearedDownloads("[]"),"old marker is carried over once");
            check(store.clearDownloadRecords(Arrays.asList("song","missing"),Collections.singleton("song"))==1,"hide only the still-present managed copy");
            check(Arrays.equals(bytes,Files.readAllBytes(original))&&Arrays.equals(bytes,Files.readAllBytes(copy)),"clearing the record leaves both original and copied bytes untouched");
            String previous=store.read();JSONObject attempt=new JSONObject(previous).put("clearedDownloads",new org.json.JSONArray());
            check(!store.replace(previous,attempt.toString()),"generic classic writes cannot clear a hidden-record field");
            check(!store.snapshot().contains("clearedDownloads"),"device-local visibility stays out of remote backup payload");
            LibraryStateStore reopened=new LibraryStateStore(dir.toFile());
            check(reopened.clearedDownloads().containsAll(Arrays.asList("old","song"))&&reopened.sourceGroups().length()==1,"reopen keeps both local fields");
            check(reopened.revealDownload("song")&&!reopened.revealDownload("song")&&!reopened.clearedDownloads().contains("song")&&reopened.clearedDownloads().contains("old"),"only the freshly saved copy's record is revived");
        }finally{Files.deleteIfExists(staging);Files.deleteIfExists(state);Files.deleteIfExists(original);Files.deleteIfExists(copy);Files.delete(dir);}
        System.out.println("PASS downloads: fixed-origin migration, preserved originals and copies, stale copy identity, completed task cleanup and readback.");
    }
}
