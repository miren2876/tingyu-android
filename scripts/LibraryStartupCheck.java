package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class LibraryStartupCheck {
    private interface Call {void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void reject(Call call,String why)throws Exception{
        try{call.run();throw new AssertionError(why);}catch(IOException|JSONException expected){}
    }
    private static JSONObject slot(String text)throws JSONException{return new JSONObject().put("value",text);}
    private static JSONObject absent()throws JSONException{return new JSONObject().put("missing",true);}
    private static LegacyLocalReader.Result data(Object library,Object backup,Object groups,Object downloads)throws JSONException{
        return LegacyLocalReader.decode(new JSONObject().put("library",library).put("backup",backup).put("groups",groups).put("downloads",downloads).toString(),LegacyLocalReader.STARTUP);
    }
    public static void main(String[] args)throws Exception{
        final Object unavailable=JSONObject.NULL;
        Path root=Paths.get(args[0]).toAbsolutePath().normalize(),dir=Files.createTempDirectory(root,"library-startup-");
        check(dir.getParent().equals(root),"fixtures only");
        Path state=dir.resolve("library-state-v1.json"),staging=dir.resolve("library-state-v1.new");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            reject(()->store.initializeLegacy(data(unavailable,absent(),unavailable,unavailable)),"unavailable origin is not absence");
            reject(()->store.initializeLegacy(data(absent(),unavailable,unavailable,unavailable)),"backup read failure must not lose the old range");
            reject(()->store.initializeLegacy(data(slot("[]"),absent(),unavailable,unavailable)),"non-object is not an empty library");
            reject(()->store.initializeLegacy(data(slot("{\"liked\":false}"),absent(),unavailable,unavailable)),"malformed known field is not absent");
            reject(()->store.initializeLegacy(data(absent(),slot("wrong"),unavailable,unavailable)),"invalid explicit backup scope doesn't become the default");
            check(!Files.exists(state),"failed migrations never commit a new default");
            Files.createDirectory(staging);
            try{
                reject(()->store.initializeLegacy(data(absent(),absent(),unavailable,unavailable)),"real staging write failure");
                check(!Files.exists(state),"failed write cannot mark migration complete");
            }finally{Files.deleteIfExists(staging);}

            JSONObject previous=new JSONObject().put("liked",new JSONArray().put("old-track")).put("playlists",new JSONArray()
                .put(new JSONObject().put("id","old-list").put("title","旧歌单").put("tracks",new JSONArray().put("old-track"))))
                .put("lyrics",new JSONObject().put("old-track","[00:00]旧歌词")).put("translations",new JSONObject().put("old-track","译文"))
                .put("manual",new JSONObject().put("old-list",new JSONArray().put("old-track"))).put("wifiOnly",false)
                .put("recent",new JSONArray().put("old-track")).put("hiddenLocal",new JSONArray().put("hidden-track"))
                .put("unrelatedField","fixture-not-part-of-the-library");
            LegacyLocalReader.Result incoming=data(slot(previous.toString()),slot("9"),unavailable,slot("[\"old-download\"]"));
            check(store.initializeLegacy(incoming),"valid 106-shaped data initializes once");
            JSONObject saved=new JSONObject(store.read());
            check(saved.getJSONArray("playlists").toString().equals(previous.getJSONArray("playlists").toString()),"playlist and order retained");
            for(String field:new String[]{"liked","lyrics","translations","manual","recent","hiddenLocal"})
                check(saved.get(field).toString().equals(previous.get(field).toString()),"retained "+field);
            check(!saved.getBoolean("wifiOnly")&&store.localBackupMask()==9&&!saved.has("unrelatedField"),"settings and explicit mask only from known fields");
            check(store.sourceGroups()==null&&incoming.groups==null&&store.clearedDownloads()==null,"unavailable side fields are not filled by the library commit");
            check(store.seedClearedDownloads(incoming.downloads.array()),"validated downloads persist independently");
            check(store.seedSourceGroups("[[\"wy-one\",\"qq-one\"]]"),"other scope can retry later");
            byte[] committed=Files.readAllBytes(state);
            LibraryStateStore reopened=new LibraryStateStore(dir.toFile());
            check(!reopened.initializeLegacy(data(absent(),absent(),absent(),absent())),"existing canonical data wins even over proven old absence");
            check(java.util.Arrays.equals(committed,Files.readAllBytes(state))&&reopened.localBackupMask()==9&&reopened.clearedDownloads().contains("old-download"),"reopened canonical bytes untouched");

            Files.delete(state);
            LibraryStateStore fresh=new LibraryStateStore(dir.toFile());
            check(fresh.initializeLegacy(data(absent(),absent(),absent(),absent())),"fresh install can initialize only on explicit absence");
            check(new JSONObject(fresh.read()).getJSONArray("liked").length()==0&&fresh.localBackupMask()==1,"fresh defaults");
            Files.write(state,"{oops".getBytes(StandardCharsets.UTF_8));
            LibraryStateStore damaged=new LibraryStateStore(dir.toFile());
            reject(()->damaged.initializeLegacy(data(slot(previous.toString()),absent(),absent(),absent())),"unreadable canonical state cannot be replaced");
            check("{oops".equals(new String(Files.readAllBytes(state),StandardCharsets.UTF_8)),"recoverable bytes retained");
        }finally{Files.deleteIfExists(staging);Files.deleteIfExists(state);Files.delete(dir);}
        String script=LegacyLocalReader.script(LegacyLocalReader.STARTUP);
        check(script.contains(LegacyLocalReader.ORIGIN)&&script.contains("tingyu:library:v1")&&script.contains("tingyu:local-backup-mask:v1")
            &&!script.contains("setItem")&&!script.contains("Cookie")&&!script.contains("TingyuNative"),"isolated reader has fixed origin and a read-only key list");
        check(!LegacyLocalReader.script(LegacyLocalReader.GROUPS).contains("tingyu:library:v1"),"extras-only retry doesn't read the library again");
        System.out.println("PASS startup handoff: exact legacy scope, unavailable vs absent, atomic failure, preservation and reopen.");
    }
}
