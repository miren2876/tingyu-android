package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import org.json.JSONObject;

public final class NativePlayerActionsCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static PlayerAudioChoices.Frame frame(String id,String run,String status,String source,String tier)throws Exception{
        return new PlayerAudioChoices.Frame(new JSONObject().put("id",id).put("playbackRun",run).put("status",status).put("audioSource",source).put("quality",tier));
    }
    public static void main(String[] args)throws Exception{
        Library.Track ref=Library.networkTrack("netease","1234","测试曲目","测试歌手",9000);
        Library.Track local=new Library.Track("local","本机曲目","测试歌手","file","content://mock/local",9000,"");
        String plugin="js-111111111111111111111111";
        Library.Track script=SourcePlugins.describe(plugin,new JSONObject().put("id","fixture").put("title","临时曲目"));
        PlayerAudioChoices.Frame waiting=frame(ref.id,"instance-a:1","loading","","");
        PlayerAudioChoices.Frame playing=frame(ref.id,"instance-a:1","playing","native:tx","192k");
        check(waiting.same(playing),"resolving and prepared playback belong to the same attempt");
        check(!playing.same(frame(ref.id,"instance-a:2","paused","native:tx","192k")),"reopening the same track rejects an old source or collection sheet");
        check(!playing.same(frame(local.id,"instance-a:1","paused","native:tx","192k")),"response must match the currently displayed track");
        check(!playing.same(frame(ref.id,"instance-b:1","playing","native:tx","192k")),"a replaced service cannot accept a prior attempt's controls");
        check(!PlayerAudioChoices.matches("","","",""),"empty media does not authorize a switch");
        check("QQ 音乐".equals(PlayerAudioChoices.sourceLabel(playing,ref,"")),"label follows actual prepared source, not catalog origin");
        check("正在解析音源".equals(PlayerAudioChoices.sourceLabel(waiting,ref,""))&&"待识别".equals(PlayerAudioChoices.qualityLabel(waiting.tier)),"no fabricated source or quality while resolving");
        check("192k".equals(PlayerAudioChoices.qualityLabel(playing.tier))&&"无损".equals(PlayerAudioChoices.preferenceLabel("flac")),"effective tier can differ from the requested preference");
        check("音源未确认".equals(PlayerAudioChoices.sourceLabel(frame(ref.id,"instance-a:2","error","",""),ref,"")),"failed source is not reported as confirmed");
        check(PlayerAudioChoices.preparedChoice("lx","lx:"+plugin+":wy")&&PlayerAudioChoices.preparedChoice("mf:"+plugin,"mf:"+plugin),"preferred source retained only after matching its stable enabled option");
        check(!PlayerAudioChoices.preparedChoice("native:wy","native:tx")&&!PlayerAudioChoices.preparedChoice("mf:"+plugin,""),"fallback and failure cannot be persisted as successful preferred source");
        check(plugin.equals(PlayerAudioChoices.pluginId("lx:"+plugin+":wy"))&&"".equals(PlayerAudioChoices.pluginId("mf:untrusted-name")),"labels resolve only a known plugin ID format");
        check(PlaylistImporter.playbackSavable(ref)&&PlaylistImporter.playbackSavable(local)&&!PlaylistImporter.playbackSavable(script),"local and valid platform tracks are savable, temporary script tracks are not");
        check(PlaylistImporter.fromTracks("test",Collections.singletonList(script)).choices.isEmpty(),"temporary script cannot be added via importer either");

        Path parent=Paths.get(args[0]).toAbsolutePath().normalize(),directory=Files.createTempDirectory(parent,"player-collections-");
        check(directory.getParent().equals(parent),"fixture folder is inside the project test directory");
        try{
            LibraryStateStore store=new LibraryStateStore(directory.toFile());
            check(store.replace("","{\"liked\":[\"existing\"],\"playlists\":[]}"),"seed an old library fixture");
            check(store.isLiked("existing")&&!store.isLiked(local.id),"read existing likes with original format");
            check(store.changeTracks("likes",Collections.singleton(local.id),true)==1&&store.isLiked(local.id),"favorite persists after commit");
            check(store.changeTracks("likes",Collections.singleton(local.id),true)==0,"repeat favorite is not duplicated");
            String list=store.createPlaylist("我的歌单",Collections.singleton(local.id));
            check(store.changeTracks(list,Collections.singleton(local.id),true)==0,"adding an already included song preserves membership");
            check(store.changeTracks("likes",Collections.singleton(local.id),false)==1&&!store.isLiked(local.id),"unlike only removes liked membership");
            try{store.changeTracks("deleted-list",Collections.singleton(local.id),true);throw new AssertionError("stale playlist accepted");}catch(IOException expected){}
            LibraryStateStore reopened=new LibraryStateStore(directory.toFile());
            check(reopened.isLiked("existing")&&!reopened.isLiked(local.id)&&reopened.changeTracks(list,Collections.singleton(local.id),true)==0,"reopen retains previous likes, playlist, and explicit unlike");
        }finally{Files.deleteIfExists(directory.resolve("library-state-v1.new"));Files.deleteIfExists(directory.resolve("library-state-v1.json"));Files.delete(directory);}
        System.out.println("PASS native player: audio source and quality outcomes, stale attempts, safe preference and local collection persistence.");
    }
}
