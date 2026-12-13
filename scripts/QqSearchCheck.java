package app.tingyu.music;

import org.json.JSONObject;

/** Run manually with a real org.json JAR: signed QQ search payload must yield usable rows. */
public final class QqSearchCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        JSONObject body=new JSONObject("{\"song\":{\"totalnum\":2,\"list\":[{\"mid\":\"002KLvnV3CkH1r\",\"name\":\"孤勇者\",\"singer\":[{\"name\":\"陈奕迅\"}],\"interval\":252,\"file\":{\"media_mid\":\"002KLvnV3CkH1r\"}},{\"mid\":\"bad\",\"name\":\"忽略\"}]}}");
        JSONObject parsed=QqSignedSearch.parseSongs(body);
        check(parsed.optInt("total")==2,"total not kept");
        check(parsed.optJSONArray("rows").length()==2,"rows not kept");
        PlatformBrowse.Hit hit=PlatformBrowse.searchHit("tx",parsed.optJSONArray("rows").optJSONObject(0));
        check(hit!=null&&hit.track.kind.equals(PlatformCatalog.QQ)&&hit.track.title.equals("孤勇者"),"signed QQ row not usable");
        check(PlatformBrowse.searchHit("tx",parsed.optJSONArray("rows").optJSONObject(1))==null,"invalid mid should be dropped");
        System.out.println("PASS: signed QQ search rows parse into playable track references");
    }
}
