package app.tingyu.music;

import java.io.IOException;
import java.net.URI;
import org.json.JSONObject;

public final class NativeAccountAuthorizationCheck {
    private static void check(boolean valid,String clue){if(!valid)throw new AssertionError(clue);}
    public static void main(String[] args)throws Exception{
        check(AccountAuthorizationPolicy.nativeQr("netease"),"the native QR entry only describes the existing in-app provider flow");
        for(String code:new String[]{"qq","qishui","微信","netEase","https://music.163.com/",""})
            check(!AccountAuthorizationPolicy.nativeQr(code),"unsupported entries cannot enter the native QR path");
        String[][] sites={{"netease","music.163.com"},{"qq","y.qq.com"},{"qishui","www.qishui.com"}};
        for(String[] site:sites){
            URI url=URI.create(AccountAuthorizationPolicy.website(site[0]));
            check("https".equals(url.getScheme())&&site[1].equals(url.getHost())&&url.getUserInfo()==null&&url.getQuery()==null&&url.getFragment()==null,
                "external website is fixed, HTTPS and carries no credentials or callback data");
        }
        check(AccountAuthorizationPolicy.website(null).isEmpty()&&AccountAuthorizationPolicy.website("user-supplied-host").isEmpty(),"unknown destination is not opened");
        for(int state:new int[]{-1,200,800,801,802}){
            JSONObject status=new JSONObject().put("code",state);
            try{NeteaseLogin.confirmedSession(new NeteaseLogin.Reply(status,""),"");throw new AssertionError("accepted without explicit provider confirmation");}
            catch(IOException expected){}
        }
        check(NeteaseLogin.qrStatus(new JSONObject().put("code",200).put("data",new JSONObject().put("code",802)))==802,"a scan is distinct from confirmation");
        check(AccountAuthorizationPolicy.personalTracks("qishui","liked")&&AccountAuthorizationPolicy.personalTracks("qishui","recent"),"exactly two supported personal read surfaces");
        check(!AccountAuthorizationPolicy.personalTracks("qq","recent")&&!AccountAuthorizationPolicy.personalTracks("qishui","playlist")
            &&!AccountAuthorizationPolicy.personalTracks("qishui",null),"unknown provider or kind does not reuse a personal request");
        String owner="67a4f398-7051-3559-9de5-e847669f67d1";
        AccountPlaylists.Scope initial=new AccountPlaylists.Scope("qishui",owner,"fixture","revision-one");
        AccountPlaylists.Scope replaced=new AccountPlaylists.Scope("qishui",owner,"fixture","revision-two");
        AccountPlaylists.Request read=new AccountPlaylists.Request(initial);
        check(read.accepts(initial)&&!read.accepts(replaced),"reauthorizing the same owner invalidates the previous request binding");
        read.cancel();check(!read.accepts(initial),"cancellation blocks a late personal result");
        org.json.JSONArray unrelated=new org.json.JSONArray().put(new JSONObject().put("id","123").put("title","其他歌单"))
            .put(new JSONObject().put("id","234").put("title","喜欢的公路音乐"));
        check(PlatformAccounts.qishuiLikedPlaylist(unrelated).isEmpty(),"never substitutes the first or a similarly named playlist");
        unrelated.put(new JSONObject().put("id","345").put("title","我喜欢的"));
        check("345".equals(PlatformAccounts.qishuiLikedPlaylist(unrelated)),"selects only the identified liked playlist");
        unrelated.put(new JSONObject().put("id","456").put("title","我喜欢的音乐"));
        check(PlatformAccounts.qishuiLikedPlaylist(unrelated).isEmpty(),"ambiguous liked playlist identities fail closed");
        check(PlatformAccounts.qishuiLikedRows(new JSONObject())==null,"unknown favorite envelope is not empty");
        check(PlatformAccounts.qishuiLikedRows(new JSONObject().put("media",new org.json.JSONArray())).length()==0,"explicitly returned empty favorites remain empty");
        try{PlatformAccounts.qishuiLikedRows(new JSONObject().put("status_code",1).put("media",new org.json.JSONArray()));throw new AssertionError("rejected favorites shown as empty");}
        catch(IOException expected){}
        System.out.println("PASS account authorization: confirmation, fixed external destinations, revocation scope and no false favorite lists.");
    }
}
