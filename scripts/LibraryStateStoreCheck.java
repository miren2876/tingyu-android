package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Host regression for the production store; needs a real org.json implementation, not android.jar stubs. */
public final class LibraryStateStoreCheck {
    private static void ok(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory(java.nio.file.Paths.get(args[0]),"library-check-");
        Path state=dir.resolve("library-state-v1.json"), stage=dir.resolve("library-state-v1.new");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            ok(store.read().isEmpty(),"first launch has no store");
            try{store.applyRestore(new JSONObject());throw new AssertionError("unmigrated restore");}catch(IOException expected){}
            String legacy="{\"liked\":[\"a\"],\"playlists\":[{\"id\":\"shared\",\"title\":\"本机名称\",\"tracks\":[\"b\",\"a\"]}],\"manual\":{\"shared\":[\"a\",\"b\"]},\"recent\":[\"b\"],\"lyrics\":{\"b\":\"[00:02]旧歌词\"},\"translations\":{\"b\":\"[00:02]旧译文\"},\"wifiOnly\":true,\"searchHistory\":[\"旧单曲\"],\"dailySource\":\"qq\",\"roamSources\":[\"netease\",\"qq\"],\"reporting\":false}";
            ok(store.replace("",legacy),"legacy seed commits");
            ok(legacy.equals(new LibraryStateStore(dir.toFile()).read()),"first seed survives reopen without reserializing");
            ok(!store.replace("",legacy),"cannot seed migrated state a second time");
            JSONObject payload=new JSONObject(store.snapshot());
            ok(payload.getJSONArray("ids").toString().equals("[\"a\",\"b\"]"),"deduplicate backup references in order");
            ok(!payload.toString().contains("旧歌词")&&!payload.toString().contains("reporting"),"lyrics and consent not in backup scope");
            JSONObject backup=new JSONObject("{\"library\":{\"liked\":[\"a\",\"c\",14,\"WRONG\"],\"playlists\":[{\"id\":\"shared\",\"title\":\"不能覆盖本地名称\",\"tracks\":[\"a\",\"c\"]},{\"id\":\"new-list\",\"title\":\"新歌单\",\"tracks\":[\"c\"]}]},\"settings\":{\"wifiOnly\":false,\"dailySource\":\"not-a-provider\",\"roamSources\":[\"migu\"],\"reporting\":true}}");
            Files.createDirectory(stage);
            try{store.applyRestore(backup);throw new AssertionError("failed disk write acknowledged");}catch(IOException expected){}
            ok(legacy.equals(store.read())&&legacy.equals(new LibraryStateStore(dir.toFile()).read()),"failed restore left the existing file intact");
            Files.delete(stage);
            store.applyRestore(backup);
            String committed=new LibraryStateStore(dir.toFile()).read();
            JSONObject merged=new JSONObject(committed);
            JSONArray lists=merged.getJSONArray("playlists");
            ok(lists.length()==2&&lists.getJSONObject(0).getString("title").equals("本机名称"),"existing and new collection names");
            ok(lists.getJSONObject(0).getJSONArray("tracks").toString().equals("[\"b\",\"a\",\"c\"]"),"existing order plus new tracks");
            ok(merged.getJSONArray("liked").toString().equals("[\"a\",\"c\"]"),"invalid/incoming duplicate likes omitted");
            ok("[00:02]旧歌词".equals(merged.getJSONObject("lyrics").getString("b"))&&"[00:02]旧译文".equals(merged.getJSONObject("translations").getString("b")),"lyrics/translation persisted");
            ok("[\"b\"]".equals(merged.getJSONArray("recent").toString())&&"[\"旧单曲\"]".equals(merged.getJSONArray("searchHistory").toString())&&merged.getJSONObject("manual").has("shared"),"unrelated user state preserved");
            ok(!merged.getBoolean("wifiOnly")&&"qq".equals(merged.getString("dailySource"))&&!merged.getBoolean("reporting"),"only valid, allowlisted settings restored");
            ok(!store.replace(legacy,legacy),"stale renderer rejected after restore");
            store.saveLocalBackupMask(9);
            ok(new LibraryStateStore(dir.toFile()).localBackupMask()==9,"backup scope survives reopen");
            store.importPlaylists(new JSONObject("{\"liked\":[\"new-like\"],\"playlists\":[]}"));
            ok(new JSONObject(store.read()).getJSONArray("liked").toString().contains("new-like"),"plain restore commits chosen songs");
            ok(store.localBackupMask()==9,"restore cannot overwrite the local backup scope");
            store.applyRestore(backup);
            ok(new JSONObject(store.read()).getJSONArray("playlists").length()==2,"repeated restore is idempotent");
            try{store.replace(store.read(),"{}");throw new AssertionError("invalid payload accepted");}catch(JSONException expected){}
            Files.write(state,"broken-state".getBytes(StandardCharsets.UTF_8));
            try{new LibraryStateStore(dir.toFile()).replace("",legacy);throw new AssertionError("corrupt store overwritten");}catch(JSONException expected){}
            ok("broken-state".equals(new String(Files.readAllBytes(state),StandardCharsets.UTF_8)),"corrupt file not treated as fresh install");
            System.out.println("PASS library owner: legacy seed, restore disk readback, failed-write isolation, stale writers, category scope and corruption.");
        }finally{Files.deleteIfExists(stage);Files.deleteIfExists(state);Files.delete(dir);}
    }
}
