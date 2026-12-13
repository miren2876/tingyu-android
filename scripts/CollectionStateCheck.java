package app.tingyu.music;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Collections;
import org.json.JSONObject;

/** All changes run in a disposable host directory. */
public final class CollectionStateCheck {
    private static void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory(Paths.get(args[0]),"collection-check-");
        Path state=dir.resolve("library-state-v1.json"), staging=dir.resolve("library-state-v1.new");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            check(store.replace("","{\"liked\":[\"a\"],\"playlists\":[{\"id\":\"keep\",\"title\":\"原歌单\",\"tracks\":[\"a\",\"b\"]}]}"),"seed old state");
            String key=store.createPlaylist("  新歌单  ",Arrays.asList("b","c","b"));
            JSONObject app=new JSONObject(store.read());
            check("新歌单".equals(LibraryStateStore.findPlaylist(app,key).getString("title")),"new list saved");
            check("[\"b\",\"c\"]".equals(LibraryStateStore.findPlaylist(app,key).getJSONArray("tracks").toString()),"new list deduplicates selection");
            check(store.changeTracks(key,Arrays.asList("a","b"),true)==1,"only append absent picks");
            String stale=store.read();
            check(store.changeTracks("local",Collections.singletonList("a"),false)==1,"hide locally");
            check("[\"a\"]".equals(new JSONObject(store.read()).getJSONArray("hiddenLocal").toString()),"hidden id persisted");
            check("[\"a\"]".equals(new JSONObject(store.read()).getJSONArray("liked").toString()),"hiding does not unlike");
            check("[\"a\",\"b\"]".equals(LibraryStateStore.findPlaylist(new JSONObject(store.read()),"keep").getJSONArray("tracks").toString()),"hiding does not remove other playlist entries");
            try{store.saveTrackOrder(key,Arrays.asList("c","a","b"),stale);throw new AssertionError("overwrote newer state");}catch(IOException expected){}
            store.saveTrackOrder(key,Arrays.asList("c","a","b"),store.read());
            store.restoreHiddenTracks();
            check(store.changeTracks(key,Collections.singletonList("b"),false)==1,"remove is scoped to chosen list");
            String committed=store.read();
            check(new LibraryStateStore(dir.toFile()).read().equals(committed),"all operations survive reopen");
            JSONObject saved=new JSONObject(committed);
            check(saved.getJSONArray("hiddenLocal").length()==0&&"[\"c\",\"a\",\"b\"]".equals(saved.getJSONObject("manual").getJSONArray(key).toString()),"restore visibility and keep persisted order");
            try{store.changeTracks("missing",Collections.singletonList("a"),true);throw new AssertionError("stale target saved");}catch(IOException expected){}
            try{store.checkImportTarget("missing");throw new AssertionError("missing import target accepted");}catch(IOException expected){}
            store.checkImportTarget(key);store.checkImportTarget("likes");store.checkImportTarget("");
            Files.createDirectory(staging);
            try{store.changeTracks("likes",Collections.singletonList("b"),true);throw new AssertionError("write failure accepted");}catch(IOException expected){}
            check(store.read().equals(committed)&&new LibraryStateStore(dir.toFile()).read().equals(committed),"write failure does not change old state");
            System.out.println("PASS collection writes: new/append/delete membership, hide/restore, stale order and write failure.");
        }finally{Files.deleteIfExists(staging);Files.deleteIfExists(state);Files.delete(dir);}
    }
}
