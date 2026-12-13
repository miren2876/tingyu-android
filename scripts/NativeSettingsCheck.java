package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.util.Collections;
import org.json.JSONObject;

public final class NativeSettingsCheck {
    interface Run {void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void reject(Run run,String why)throws Exception{try{run.run();throw new AssertionError(why);}catch(IOException|org.json.JSONException expected){}}
    public static void main(String[] args)throws Exception{
        SleepSchedule timer=new SleepSchedule();
        timer.select(15,false,1000);check(timer.pending()==15&&timer.remaining(999999)==0&&!timer.expire(999999),"selection before play is pending, not a running timer");
        timer.started(3000);check(timer.pending()==0&&timer.remaining(3000)==15*60000L&&"剩 15 分钟".equals(SleepSchedule.label(timer.remaining(3000),0)),"first actual playback starts exactly 15 minutes");
        check(!timer.expire(902999)&&timer.expire(903000)&&!timer.expire(903001),"deadline expires once on the monotonic clock");
        timer.select(30,true,10);check(timer.remaining(10)==1800000L,"minutes passed during playback, not milliseconds");
        timer.select(0,true,11);check(timer.remaining(11)==0&&timer.pending()==0,"cancel clears both states");
        timer.select(Integer.MAX_VALUE,false,12);check(timer.pending()==120,"reject an unbounded timer");
        timer.started(12);timer.playerStopped();check(timer.remaining(12)==0,"stopping a player clears the running timer");
        check("flac".equals(StreamQuality.preferenceMode("lossless"))&&"auto".equals(StreamQuality.preferenceMode("wrong")),"legacy alias preserves the intended quality");
        check(StorageUsage.parseLimit(" 0 ",4096)==0&&StorageUsage.parseLimit("4096",4096)==4096&&StorageUsage.parseLimit("4500",5000)==4500,"unlimited and existing higher limit practices");
        check(StorageUsage.parseLimit("4097",4096)<0&&StorageUsage.parseLimit("1.5",4096)<0&&StorageUsage.parseLimit("-1",4096)<0&&StorageUsage.parseLimit("9999999999",4096)<0,"reject out-of-range and malformed edits");
        StorageUsage measured=new StorageUsage(1024,1,2048,4096,1,72,800);
        check(measured.total()==7168&&"7.0 KB".equals(StorageUsage.size(measured.total()))&&measured.unknownOffline==1,"known sizes only, lyrics count separately");
        Diagnostics.clear();Diagnostics.log("perf","activity_to_native_content_ms=142");
        Diagnostics.log("qishui-login","synthetic-account=not-for-export");Diagnostics.log("play","media player error what=1 extra=2 kind=qq");
        Diagnostics.log("play","error with synthetic link https://example.invalid/?secret=fixture");
        String summary=Diagnostics.shareableDump();
        check(summary.contains("142")&&summary.contains("what=1")&&!summary.contains("not-for-export")&&!summary.contains("https://"),"export only allowlisted safe diagnostics");

        Path root=Paths.get(args[0]).toAbsolutePath().normalize(),dir=Files.createTempDirectory(root,"settings-fixture-");
        check(dir.getParent().equals(root),"cache fixtures are within the dedicated test folder");
        Path audioOld=dir.resolve("old.audio"),audioNew=dir.resolve("new.audio"),staging=dir.resolve("pending.part");
        Path cover=dir.resolve("resolved-cover.img"),unmanaged=dir.resolve("my-audio.wav"),lined=dir.resolve("library-state-v1.json"),libStage=dir.resolve("library-state-v1.new");
        try{
            Files.write(audioOld,new byte[10]);Files.write(audioNew,new byte[20]);Files.write(staging,new byte[25]);Files.write(cover,new byte[12]);Files.write(unmanaged,new byte[40]);
            Files.setLastModifiedTime(audioOld,FileTime.fromMillis(10000));Files.setLastModifiedTime(audioNew,FileTime.fromMillis(20000));
            check(CacheFiles.bytes(CacheFiles.entries(dir.toFile(),CacheFiles::audio))==30,"bytes exclude staging, artwork and unrelated files");
            CacheFiles.Removal trimmed=CacheFiles.remove(dir.toFile(),CacheFiles::audio,20);
            check(trimmed.names.equals(Collections.singletonList("old.audio"))&&trimmed.bytes==10,"trim oldest committed file only");
            check(Files.exists(audioNew)&&Files.exists(staging)&&Files.exists(cover)&&Files.exists(unmanaged),"scope preserves the current staging and unrelated content");
            check(CacheFiles.remove(dir.toFile(),CacheFiles::cover,-1).names.equals(Collections.singletonList("resolved-cover.img"))&&Files.exists(audioNew),"artwork clearing is independent");

            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            String old="{\"liked\":[\"favorite\"],\"recent\":[\"old-recent\"],\"playlists\":[],\"lyrics\":{\"old\":\"旧歌词\",\"favorite\":\"喜欢\",\"old-recent\":\"最近\",\"active\":\"播放中\"},\"translations\":{\"old\":\"旧译文\"}}";
            check(store.replace("",old)&&store.wifiOnly(),"legacy default Wi-Fi preference is part of the canonical store");
            check(store.seedClearedDownloads("[\"keep\"]")&&store.seedSourceGroups("[[\"track-a\",\"track-b\"]]"),"seed both protected device-local fields");
            store.setWifiOnly(false);check(!new LibraryStateStore(dir.toFile()).wifiOnly(),"real preference survives reopen");
            check(store.lyricCount()==4,"lyrics count comes from actual data");
            LibraryStateStore.LyricCleanup preview=store.previewLyricCleanup(Collections.singleton("active"));
            check(preview.count()==1,"do not include current, favorite or recent lyrics in cleanup");
            reject(()->store.cleanLyrics(preview,Collections.singleton("old")),"a newly active song invalidates the original approval");
            store.setWifiOnly(true);reject(()->store.cleanLyrics(preview,Collections.singleton("active")),"stale confirmation cannot replace a newer state");
            check(store.lyrics("old").text.equals("旧歌词")&&store.lyrics("old").translation.equals("旧译文"),"refused edits preserve both values");
            LibraryStateStore.LyricCleanup current=store.previewLyricCleanup(Collections.singleton("active"));
            check(store.cleanLyrics(current,Collections.singleton("active"))==1&&store.lyricCount()==3&&store.lyrics("old").translation.isEmpty(),"confirmed cleanup removes lyrics and translation, not unrelated data");
            check(store.wifiOnly()&&store.isLiked("favorite")&&store.clearedDownloads().contains("keep")&&store.sourceGroups().length()==1,"keep preferences and independent device-local records");
        }finally{for(Path p:new Path[]{audioOld,audioNew,staging,cover,unmanaged,lined,libStage})Files.deleteIfExists(p);Files.delete(dir);}
        System.out.println("PASS settings: actual minute timer, alias and ranges, safe diagnostic scope, committed-cache trim, Wi-Fi readback and scoped lyric cleanup.");
    }
}
