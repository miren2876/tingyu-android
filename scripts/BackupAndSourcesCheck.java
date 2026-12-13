package app.tingyu.music;

import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;

public final class BackupAndSourcesCheck {
    private static void ok(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Library.Track a=Library.networkTrack("netease","123","同一首歌","样例歌手",222000);
        Library.Track b=Library.networkTrack("qq","001AbCdEf","同一首歌","样例歌手",223000);
        Library.Track live=Library.networkTrack("qq","002AbCdEf","同一首歌（现场）","样例歌手",222000);
        Library.Track unrelated=Library.networkTrack("qq","003AbCdEf","同一首歌","另一位歌手",222000);
        ok(TrackMatcher.sameRecording(a,b),"same recording on another platform");
        ok(!TrackMatcher.sameRecording(a,live)&&!TrackMatcher.sameRecording(a,unrelated)&&!TrackMatcher.sameRecording(a,a),"reject live, unrelated and identical items");
        PlaybackOrder.Step nativeSong=new PlaybackOrder.Step("wy","","wy",StreamQuality.STANDARD,"");
        PlaybackOrder.Step plugin=new PlaybackOrder.Step(PlaybackOrder.MF,"enabled","tx",StreamQuality.STANDARD,"128k");
        List<PlaybackOrder.Step> base=Arrays.asList(nativeSong,plugin);
        ok(PlaybackOrder.prefer(base,"mf:enabled").equals(Arrays.asList(plugin,nativeSong)),"explicitly prefer without deleting fallback");
        ok(PlaybackOrder.prefer(base,"mf:disabled")==base,"cannot enable an unavailable source");
        JSONObject bundle=new JSONObject().put("version",1).put("settings",new JSONObject().put("quality","auto")).put("accounts",new JSONObject().put("fixture","synthetic-sensitive-payload"));
        char[] key="sample local secret".toCharArray();
        byte[] cipher=WebDavBackup.encrypt(bundle,key);
        ok(!new String(cipher,java.nio.charset.StandardCharsets.UTF_8).contains("synthetic-sensitive-payload"),"local account data encrypted on export");
        ok(WebDavBackup.decrypt(cipher,key).getJSONObject("settings").getString("quality").equals("auto"),"local envelope round trip");
        System.out.println("PASS: recording-safe alternate sources, available source preferences and encrypted backup round trip");
    }
}
