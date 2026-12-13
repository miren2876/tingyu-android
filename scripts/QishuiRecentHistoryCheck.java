package app.tingyu.music;

import java.io.IOException;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Offline read-back fixtures; no account or network. */
public final class QishuiRecentHistoryCheck {
    private static void check(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    private static void expectsFailure(JSONObject data)throws Exception{
        try{PlatformAccounts.qishuiRecentTracks(data,20);throw new AssertionError("A rejected or unrecognized page is not empty history");}
        catch(IOException expected){}
    }
    public static void main(String[] args)throws Exception{
        JSONObject song=new JSONObject().put("track",new JSONObject().put("id","12345").put("name","Test track"));
        JSONArray entries=new JSONArray().put(song).put(song);
        for(String field:new String[]{"media_list","recently_played_media","items","media","media_entities"}){
            for(boolean nested:new boolean[]{false,true}){
                JSONObject page=new JSONObject().put("status_code",0);
                if(nested)page.put(field,new JSONArray()).put("data",new JSONObject().put(field,entries));
                else page.put(field,entries);
                List<Library.Track> tracks=PlatformAccounts.qishuiRecentTracks(page,20);
                check(tracks.size()==1&&"12345".equals(tracks.get(0).source)&&"qishui".equals(tracks.get(0).kind),field+" keeps the canonical account track identity");
            }
        }
        check(PlatformAccounts.qishuiRecentTracks(new JSONObject().put("items",new JSONArray()),20).isEmpty(),"a recognized empty list is valid without a status field");
        expectsFailure(new JSONObject().put("status_code",0));
        expectsFailure(new JSONObject().put("status_code",1000003).put("media",entries));
        expectsFailure(new JSONObject().put("status_code",0).put("data",new JSONObject().put("status_code",1000016).put("items",entries)));
        expectsFailure(new JSONObject().put("status_code","invalid").put("items",new JSONArray()));
        expectsFailure(new JSONObject().put("media_list",new JSONArray().put(new JSONObject())));
        System.out.println("PASS Qishui recent history: real track identity, known envelopes, and failures distinct from empty history");
    }
}
