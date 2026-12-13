package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

public final class LegacyPlaylistBackupCheck {
    private static void ok(boolean value,String detail){if(!value)throw new AssertionError(detail);}
    public static void main(String[] args)throws Exception{
        JSONArray catalog=new JSONArray("[{\"id\":\"a\",\"title\":\"第一首\",\"artist\":\"Ａ乐队\",\"source\":\"https://fixture.invalid/private-file\"},{\"id\":\"b\",\"title\":\"第二首\",\"artist\":\"乙\"},{\"id\":\"c\",\"title\":\"同名\",\"artist\":\"同歌手\"},{\"id\":\"d\",\"title\":\"同名\",\"artist\":\"同歌手\"}]");
        JSONObject app=new JSONObject("{\"liked\":[\"a\",\"c\"],\"playlists\":[{\"id\":\"work\",\"title\":\"听歌\",\"tracks\":[\"a\",\"b\"]}],\"manual\":{\"work\":[\"b\",\"a\"]}}");
        JSONObject file=LegacyPlaylistBackup.exportLists(app,catalog);
        ok(file.optString("format").equals("tingyu-playlists-v1")&&!file.toString().contains("fixture.invalid"),"old portable shape, labels only");
        LegacyPlaylistBackup.Preview preview=LegacyPlaylistBackup.parse("\uFEFF"+file.toString().replace("Ａ乐队","a乐队"),catalog);
        ok(preview.groups.size()==2&&preview.groups.get(0).ids.toString().equals("[b, a]"),"ordered playlist and likes");
        ok(preview.groups.get(1).likes&&preview.groups.get(1).ids.toString().equals("[a]")&&preview.missed==1,"ambiguous identity is not silently restored");
        try{LegacyPlaylistBackup.parse("{\"format\":\"unknown\",\"playlists\":[]}",catalog);throw new AssertionError("unknown input treated as backup");}catch(JSONException expected){}
        System.out.println("PASS classic playlist backup: UTF-8/BOM, stable collection order, no URLs, duplicate or unknown track handling.");
    }
}
