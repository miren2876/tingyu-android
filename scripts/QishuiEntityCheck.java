package app.tingyu.music;

import org.json.JSONObject;

/** Run manually with a real org.json JAR: artist/playlist rows from the open search. */
public final class QishuiEntityCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        JSONObject artist=new JSONObject("{\"entity\":{\"artist\":{\"base_info\":{\"id\":\"6817628640944064514\",\"full_display_name\":\"陈奕迅\",\"count_tracks\":683,\"url_avatar\":{\"urls\":[\"https://p3-luna.douyinpic.com/img/\"],\"uri\":\"tos-cn-x/abc\",\"template_prefix\":\"tplv-b829550vbb\"}}}}}");
        JSONObject a=QishuiCar.searchArtist(artist);
        check(a!=null&&a.optString("kind").equals("artist")&&a.optString("title").equals("陈奕迅"),"artist row not parsed");
        check(a.optString("artwork").contains("douyinpic.com"),"artist avatar not kept");
        JSONObject list=new JSONObject("{\"entity\":{\"playlist\":{\"base_info\":{\"id\":\"7589540040032813071\",\"title\":\"陈奕迅专辑\"}}}}");
        JSONObject p=QishuiCar.searchPlaylist(list);
        check(p!=null&&p.optString("kind").equals("playlist")&&p.optString("title").equals("陈奕迅专辑"),"playlist row not parsed");
        System.out.println("PASS: qishui artist and playlist search rows parse");
    }
}
