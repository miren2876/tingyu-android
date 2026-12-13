package app.tingyu.music;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;

public final class Polish103Check {
    private static void check(boolean valid,String message){if(!valid)throw new AssertionError(message);}
    private interface Attempt{void run()throws Exception;}
    private static void rejects(Attempt action,String message)throws Exception{try{action.run();}catch(Exception bad){return;}throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        check(PlaybackService.nextAfterFailure(1,5,1,PlaybackMode.SHUFFLE)==2,"failed track must advance in existing order");
        check(PlaybackService.nextAfterFailure(4,5,1,PlaybackMode.ORDER)==-1,"ordered mode stops at end");
        check(PlaybackService.nextAfterFailure(4,5,5,PlaybackMode.ALL)==-1,"all-failed queue stops");
        Library.Track a=Library.networkTrack("netease","3778678","已知平台曲目","测试",93300);
        Library.Track b=Library.networkTrack("qq","001dA1BA3TpFiN","第二首","测试",20000);
        Library.Track temp=Library.networkTrack("script","https://fixture.invalid/private/stream?key=example","脚本","测试",1000);
        Map<String,Library.Track> all=new HashMap<>();for(Library.Track t:Arrays.asList(a,b,temp))all.put(t.id,t);
        JSONObject snapshot=QueueStore.encode(Arrays.asList(a.id,temp.id,b.id),a.id,36600,93300,"公开歌单",all::get);
        QueueStore.Saved restored=QueueStore.decode(snapshot.toString(),id->null);
        check(restored.ids.equals(Arrays.asList(a.id,b.id))&&restored.position==36600&&restored.id.equals(a.id),"cold queue order/current/position");
        check(restored.frame(PlaybackMode.ONE).getString("status").equals("paused")&&!snapshot.toString().contains("fixture.invalid"),"no auto play or signed stream");
        DownloadTasks.Task running=DownloadTasks.queue("test-running","正在下载","");
        DownloadTasks.Task stopped=DownloadTasks.queue("test-history","结束","");stopped.fail("未完成");
        DownloadTasks.clearHistory();
        check(DownloadTasks.snapshot().contains(running.id)&&!DownloadTasks.snapshot().contains(stopped.id),"history cleanup leaves active jobs");
        char[] pass="synthetic-passphrase-only".toCharArray();
        JSONObject body=new JSONObject().put("version",1).put("accounts",new JSONObject().put("fixture","demo-secret-should-not-leak"));
        byte[] encrypted=WebDavBackup.encrypt(body,pass);
        check(!new String(encrypted,StandardCharsets.UTF_8).contains("demo-secret-should-not-leak"),"account data is not visible remotely");
        check(WebDavBackup.decrypt(encrypted,pass).getJSONObject("accounts").getString("fixture").equals("demo-secret-should-not-leak"),"encrypted restore roundtrip");
        rejects(()->WebDavBackup.decrypt(encrypted,"wrong-phrase-fixture".toCharArray()),"wrong key");
        JSONObject wrapper=new JSONObject(new String(encrypted,StandardCharsets.UTF_8));String cipher=wrapper.getString("data");wrapper.put("data",(cipher.charAt(0)=='A'?'B':'A')+cipher.substring(1));
        rejects(()->WebDavBackup.decrypt(wrapper.toString().getBytes(StandardCharsets.UTF_8),pass),"tampered payload");
        check(WebDavBackup.resource("https://fixture.invalid/dav/").getPath().endsWith("tingyu-backup-v1.json"),"known WebDAV resource path");
        rejects(()->WebDavBackup.resource("http://fixture.invalid/"),"disallow cleartext DAV");
        excludesAuthUrl();
        check(WebDavBackup.mask(new JSONObject().put("sources",true).put("settings",true))==10&&!WebDavBackup.strongTag("W/\"v2\""),"independent category mask and strong write tag");
        check(PlatformBrowse.hasDiscovery("netease"),"NetEase discovery routed");
        System.out.println("PASS: ordered failure, persistent paused queue, task-only history cleanup, encrypted WebDAV and version guards, NetEase route");
    }
    private static void excludesAuthUrl()throws Exception{rejects(()->WebDavBackup.resource("https://demo:fake@fixture.invalid/"),"no credentials in URL");}
}
