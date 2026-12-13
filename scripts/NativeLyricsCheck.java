package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

public final class NativeLyricsCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        List<LyricTimeline.Line> lines=LyricTimeline.lines("\uFEFF[ar:歌手]\r\n[offset:-50]\r\n[01:02.34][00:03:4]短句\n[00:01.005]第一句\n[00:59]晚一些\n[00:64]错误秒数",
            "[00:01.30]译一\n[00:03.8]译二\n[00:59.50]不应关联\n[01:02.350]译三");
        check(lines.size()==4&&lines.get(0).time==955&&lines.get(1).time==3350&&lines.get(3).time==62290,"BOM, CRLF, multi-tags, milliseconds, seek offset and invalid seconds");
        check("译一".equals(lines.get(0).translation)&&"译二".equals(lines.get(1).translation)&&lines.get(2).translation.isEmpty()&&"译三".equals(lines.get(3).translation),"classic 450ms translation association");
        check(LyricTimeline.active(lines,0)==-1&&LyricTimeline.active(lines,955)==0&&LyricTimeline.active(lines,60000)==2&&LyricTimeline.active(lines,100000)==3,"current line follows actual milliseconds");
        check(LyricTimeline.lines("无时间戳的纯文本","").isEmpty(),"plain text is not a seekable timeline");
        check(LyricTimeline.lines("[offset:-1800]\n[00:00.1]clamp","").get(0).time==0,"negative offset cannot produce negative playback positions");
        byte[] encodedLrc="[00:02.2]歌词".getBytes(java.nio.charset.StandardCharsets.UTF_16);
        check(LyricsLookup.imported(new java.io.ByteArrayInputStream(encodedLrc),1024).contains("歌词"),"accept UTF-16 LRC using the original decoder");
        try{LyricsLookup.imported(new java.io.ByteArrayInputStream(new byte[]{'I','D','3',0,3,1,0}),64);throw new AssertionError("binary import was accepted");}catch(IOException expected){}
        int same=LyricTimeline.active(LyricTimeline.lines("[00:02]甲\n[00:02]乙", ""),2000);
        check(same==1,"duplicate times retain display order and choose the last line");
        LyricTimeline.Requests requests=new LyricTimeline.Requests();
        check(requests.begin()==null,"cannot request lyrics without a track");
        requests.bind("alpha");LyricTimeline.Ticket old=requests.begin();requests.bind("beta");
        check(!requests.active(old)&&!requests.finish(old),"switching tracks invalidates the previous lyric work");
        LyricTimeline.Ticket candidate=requests.begin(),manual=requests.begin();
        check(!requests.active(candidate)&&requests.active(manual)&&requests.finish(manual)&&!requests.busy(),"a replacement scoped request does not consume an old candidate");
        LyricTimeline.Ticket cancelled=requests.begin();requests.clear();check(!requests.finish(cancelled),"cancelled picker or dialog cannot deliver later");
        check(PlaybackService.acceptsSeekTrack("alpha",Arrays.asList("alpha","beta"),0)
            &&!PlaybackService.acceptsSeekTrack("alpha",Arrays.asList("alpha","beta"),1)
            &&!PlaybackService.acceptsSeekTrack("",Collections.singletonList("alpha"),0)
            &&PlaybackService.acceptsSeekTrack(null,Collections.singletonList("alpha"),0),"delayed seek cannot affect a new song; keep classic command");

        Path root=Files.createTempDirectory(Paths.get(args[0]),"native-lyric-");
        try{
            LibraryStateStore store=new LibraryStateStore(root.toFile());
            check(store.replace("","{\"liked\":[],\"playlists\":[],\"lyrics\":{\"alpha\":\"旧歌词\"},\"translations\":{\"alpha\":\"旧译文\"}}"),"initial classic data");
            LibraryStateStore.LyricState existing=store.lyrics("alpha");
            check("旧歌词".equals(existing.text)&&"旧译文".equals(existing.translation)&&existing.showTranslation&&!existing.automatic,"read classic lyrics and default preferences");
            check("旧歌词".equals(store.saveLyrics("alpha","自动匹配不能覆盖手动歌词","",true).text),"auto and plugin results only fill missing lyrics");
            LibraryStateStore.LyricState imported=store.saveLyrics("alpha","[00:01]新歌词","",false);
            check("[00:01]新歌词".equals(imported.text)&&imported.translation.isEmpty(),"explicit replacement does not retain an unrelated translation");
            store.saveLyrics("beta","[00:01]另一首","[00:01]译文",true);
            store.lyricPreference("beta",false,false);store.lyricPreference("beta",true,true);
            check(!store.lyrics("beta").showTranslation&&store.lyrics("beta").automatic&&store.lyrics("alpha").text.contains("新歌词"),"compatible preference keys and per-track isolation");
            try{store.saveLyrics("beta"," \n\t ","",false);throw new AssertionError("blank input was saved");}catch(IOException expected){}
            check(store.lyrics("beta").translation.contains("译文"),"blank import cannot overwrite existing lyrics");
            StringBuilder longText=new StringBuilder();for(int i=0;i<89999;i++)longText.append('字');longText.append("🎵끝");
            check(store.saveLyrics("limit",longText.toString(),"",false).text.length()==89999,"truncate without leaving a broken Unicode surrogate");
            for(int i=0;i<125;i++)store.saveLyrics("entry-"+i,"line", "译",false);
            JSONObject persisted=new JSONObject(store.read());
            check(persisted.getJSONObject("lyrics").length()<=120&&persisted.getJSONObject("translations").length()<=120,"old per-map entry caps are retained");
            check("line".equals(new LibraryStateStore(root.toFile()).lyrics("entry-124").text),"newest content survives reopen");
        }finally{Files.deleteIfExists(root.resolve("library-state-v1.new"));Files.deleteIfExists(root.resolve("library-state-v1.json"));Files.delete(root);}
        System.out.println("PASS native lyrics: classic time alignment, seek identity, stale and cancelled work, bounded atomic track and preference storage.");
    }
}
