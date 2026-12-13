package app.tingyu.music;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AccountPlaylistsCheck {
    private static final String A="1a2b3c4d-0000-4000-8000-123456789abc",B="2b3c4d5e-1111-4000-8000-123456789abc";
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static JSONArray playlist(String id,String title)throws Exception{
        return new JSONArray().put(new JSONObject().put("id",id).put("title",title).put("count",3));
    }
    public static void main(String[] args)throws Exception{
        AccountPlaylists.Scope original=new AccountPlaylists.Scope("qq",A,"qq","fixture-a");
        AccountPlaylists.Scope same=new AccountPlaylists.Scope("qq",A,"qq","fixture-a");
        AccountPlaylists.Scope replaced=new AccountPlaylists.Scope("qq",A,"qq","fixture-c");
        AccountPlaylists.Scope mobile=new AccountPlaylists.Scope("qq",A,"qq-mobile","fixture-a");
        AccountPlaylists.Scope other=new AccountPlaylists.Scope("qq",B,"qq","fixture-b");
        AccountPlaylists.Scope saved=new AccountPlaylists.Scope("qq","","qq","fixture-a");
        AccountPlaylists.Request request=new AccountPlaylists.Request(original);
        check(request.accepts(same)&&!request.accepts(replaced)&&!request.accepts(mobile)&&!request.accepts(other)&&!request.accepts(null),"only exact verified owner, current authorization and audience apply");
        check(!new AccountPlaylists.Request(saved).accepts(saved),"saved-only authorization does not grant account browsing");
        request.cancel();check(!request.accepts(original),"closing the sheet invalidates late replies");
        JSONObject old=new JSONObject().put("qqPlaylistOwner",A).put("platformLists",new JSONObject().put("qq",playlist("11","原歌单")));
        check(AccountPlaylists.cached(old,"qq",A).getJSONObject(0).getString("title").equals("原歌单"),"legacy QQ owner metadata is preserved");
        check(AccountPlaylists.cached(old,"qq",B)==null&&AccountPlaylists.cached(old,"qq","")==null,"old owner's content is not shown after switching or logout");
        JSONArray maliciousRows=new JSONArray().put(new JSONObject().put("id","11").put("title","有效").put("count",-7)
            .put("cover","file:///fixture.jpg").put("unusedSecret","fixture-only")).put(new JSONObject().put("id","11").put("title","重复"))
            .put(new JSONObject().put("id","bad-id").put("title","无效"));
        JSONArray normalized=AccountPlaylists.normalize(maliciousRows);
        check(normalized.length()==1&&normalized.getJSONObject(0).getInt("count")==0
            &&normalized.getJSONObject(0).getString("cover").isEmpty()&&!normalized.toString().contains("fixture-only"),"cache holds only the bounded playlist metadata");

        Path root=Paths.get(args[0]).toAbsolutePath().normalize(),dir=Files.createTempDirectory(root,"account-playlist-fixture-");
        check(dir.getParent().equals(root),"only use the dedicated test directory");
        Path stage=dir.resolve("library-state-v1.new"),db=dir.resolve("library-state-v1.json");
        try{
            LibraryStateStore store=new LibraryStateStore(dir.toFile());
            JSONObject seeded=new JSONObject().put("liked",new JSONArray().put("local-song")).put("playlists",new JSONArray())
                .put("qqPlaylistOwner",A).put("platformLists",old.getJSONObject("platformLists"));
            check(store.replace("",seeded.toString()),"legacy data initialized");
            check(!store.saveAccountPlaylists("qq",A,playlist("12","不应写入"),()->request.accepts(original)),"closed request cannot persist its result");
            AtomicInteger checks=new AtomicInteger();
            check(!store.saveAccountPlaylists("qq",A,playlist("12","不应写入"),()->checks.getAndIncrement()==0),"scope lost before write cannot overwrite previous cache");
            check(store.accountPlaylists("qq",A).getJSONObject(0).getString("title").equals("原歌单"),"previous authorized cache remains visible to its owner");
            AccountPlaylists.Request active=new AccountPlaylists.Request(other);
            check(store.saveAccountPlaylists("qq",B,playlist("13","当前歌单"),()->active.accepts(other)),"authorized reply writes metadata for current owner");
            check(store.saveAccountPlaylists("netease",A,new JSONArray(),()->true),"verified empty differs from never loaded");
            LibraryStateStore reopen=new LibraryStateStore(dir.toFile());
            check(reopen.accountPlaylists("qq",A)==null&&reopen.accountPlaylists("qq",B).getJSONObject(0).getString("title").equals("当前歌单"),"reopen never exposes another account's cached data");
            check(reopen.accountPlaylists("netease",A).length()==0&&reopen.accountPlaylists("qishui",A)==null,"empty success not conflated with unrequested state");
            check(reopen.isLiked("local-song")&&!reopen.snapshot().contains("platformPlaylistOwners"),"personal snapshots do not alter local collections or enter ordinary backups");
        }finally{Files.deleteIfExists(stage);Files.deleteIfExists(db);Files.delete(dir);}
        System.out.println("PASS account playlists: exact authorization, stale and dismissed requests, legacy owner, bounded cache, independent accounts and reopen.");
    }
}
