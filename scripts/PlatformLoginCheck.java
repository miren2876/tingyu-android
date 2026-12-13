package app.tingyu.music;

import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Run with org.json before the Android stubs. Optional argument: a public QQ playlist ID. */
public final class PlatformLoginCheck {
    public static void main(String[] args)throws Exception {
        JSONObject account=new JSONObject().put("code",0).put("data",new JSONObject().put("creator",new JSONObject()
            .put("nick","Fixture").put("uin","123").put("encrypt_uin","fixtureSecureId")));
        JSONObject profile=QqMusic.ownProfile(account,"123");
        check("Fixture".equals(profile.getString("nickname")),"own profile parsing");
        String qqKey=PlatformAccounts.accountKey(PlatformCatalog.QQ,profile);
        check(qqKey.equals(java.util.UUID.nameUUIDFromBytes((PlatformCatalog.QQ+":"+profile.getString("id")).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString()),"preserve the legacy QQ playlist owner");
        check(!qqKey.equals(PlatformAccounts.accountKey(PlatformCatalog.WY,profile))&&!qqKey.equals(PlatformAccounts.accountKey(PlatformCatalog.QQ,new JSONObject().put("id","456"))),"bind cache identity to account and platform");
        check(PlatformAccounts.accountKey(PlatformCatalog.QS,null).isEmpty(),"no synthetic owner without verified profile");
        refused(()->QqMusic.ownProfile(account,"456"));
        refused(()->QqMusic.ownProfile(new JSONObject().put("code",1000),"123"));
        check(!PlatformAccounts.sessionGone(new java.net.SocketTimeoutException("test timeout")),"transport timeout is not an expired session");
        check(PlatformAccounts.sessionGone(new PlatformCatalog.Rejected("test denial")),"platform rejection requires account recovery");
        LinkedHashMap<String,JSONObject> lists=new LinkedHashMap<>();
        JSONArray own=new JSONArray().put(new JSONObject().put("tid",11).put("dirId",201).put("dirName","Likes")).put(new JSONObject().put("tid",12).put("dirName","Created"));
        QqMusic.appendLists(lists,own,true);
        QqMusic.appendLists(lists,new JSONArray().put(new JSONObject().put("tid",13).put("title","Saved")).put(new JSONObject().put("tid",12)),false);
        check(lists.size()==3&&"Likes".equals(lists.get("0").optString("title")),"likes, created, saved, deduplication");
        refused(()->QqMusic.detail("0","","",20));
        String mid="002aUAVO1yYq5g";
        JSONObject signed=new JSONObject().put("result",0).put("songmid",mid).put("purl","M500"+mid+".mp3?vkey=fixture");
        JSONObject media=new JSONObject().put("midurlinfo",new JSONArray().put(signed));
        check("ws.stream.qqmusic.qq.com".equals(URI.create(QqMusic.mediaUrl(media,mid)).getHost()),"empty sip uses verified CDN");
        media.put("sip",new JSONArray().put("https://ws.stream.qqmusic.qq.com.evil.example/"));
        check(QqMusic.mediaUrl(media,mid).isEmpty(),"no media prefix injection");
        media.remove("sip");signed.put("result",104003);
        check(QqMusic.mediaUrl(media,mid).isEmpty(),"refused media stays refused");
        for(Object[] pair:new Object[][]{{0,"new","waiting"},{0,"scanned","scanned"},{0,"confirmed","confirmed"},{7,"confirmed","limited"},{2046,"scanned","verify"},{2,"new","expired"}}){
            check(pair[2].equals(QishuiLogin.stage(new JSONObject().put("error_code",pair[0]).put("status",pair[1]))),"Qishui stage "+pair[2]);
        }
        System.out.println("PASS: account ownership, playlist kinds, authorized audio host, QR wait/confirm/expiry/rate/MFA");
        if(args.length==1){
            AudiusCatalog.Result list=PlatformCatalog.detail(PlatformCatalog.QQ,args[0],"",30);
            check(!list.tracks.isEmpty(),"real QQ playlist returned tracks");
            for(Library.Track t:list.tracks)check(QqMusic.mid(t.source)&&!t.title.isEmpty(),"real playlist row identity");
            System.out.println("PASS: public QQ playlist, "+list.tracks.size()+" rows; "+list.skipped+" omitted");
            refused(()->QqMusic.profile("uin=o00123; qm_keyst=fixture-not-a-session"));
            System.out.println("PASS: first-party service rejected an unauthenticated account");
        }
    }
    private interface TestCall{void run() throws Exception;}
    private static void refused(TestCall call)throws Exception{
        try{call.run();}catch(IOException expected){return;}
        throw new AssertionError("Expected refusal");
    }
    private static void check(boolean value,String what){if(!value)throw new AssertionError(what);}
}
