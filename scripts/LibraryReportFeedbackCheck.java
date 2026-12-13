package app.tingyu.music;

import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

public final class LibraryReportFeedbackCheck {
    private static void require(boolean predicate,String text){if(!predicate)throw new AssertionError(text);}
    public static void main(String[] args)throws Exception{
        JSONObject list=new JSONObject().put("id","2031").put("picurl","").put("imgurl","//p.qpic.cn/music_cover/example/600");
        LinkedHashMap<String,JSONObject> rows=new LinkedHashMap<>();
        QqMusic.appendLists(rows,new JSONArray().put(list),false);
        require(rows.get("2031").getString("cover").equals("https://p.qpic.cn/music_cover/example/600"),"QQ cover aliases and HTTPS");
        require(QqMusic.playlistArtwork(new JSONObject().put("picurl","content://local/secret")).isEmpty(),"cover still has normal URL policy");
        Library.Track qs=Library.networkTrack("qishui","12345678902","目标歌","歌手",200000);
        require(qs.coverPath().isEmpty(),"missing real artwork does not masquerade as scenery");
        require(Library.playedRecord(qs,false).getString("source").equals(qs.source),"unimported platform ID persists for replay");
        require(Library.playedRecord(qs,true).length()==1,"a preexisting catalog entry only needs its ID");
        Library.Track script=new Library.Track("script-fixture","插件曲目","歌手","script","https://example.invalid/private-playback?token=fixture",200000,"");
        require(!Library.playedRecord(script,false).has("source")&&Library.playedRecord(script,false).has("title"),"script history never persists the playable address");
        JSONObject exact=new JSONObject().put("id",qs.source).put("title",qs.title).put("artist",qs.artist).put("duration",200);
        JSONObject another=new JSONObject(exact.toString()).put("id","12345678903");
        JSONArray mix=new JSONArray().put(another).put(exact);
        require(MusicFreeMatch.best(qs.title,qs.artist,200,mix,false)==null,"ambiguous baseline misses the exact ID");
        require(PlaybackResolver.preferredScriptMatch(qs,"qs",mix,false)==exact,"when available prefer same canonical Qishui item");
        require(PlaybackResolver.preferredScriptMatch(qs,"tx",mix,false)==null,"do not infer a Qishui match on another platform");
        PlayReporting.Track proof=PlayReporting.Track.resolved(qs,"qishui",qs.source,200000,true);
        require(proof.qishuiConsent(200000,true,true)==PlayReporting.QISHUI&&proof.qishuiConsent(30000,true,true)==0&&proof.qishuiConsent(200000,true,false)==0,"proof never broadens consent or preview eligibility");
        PlayReportResult.put("qishui","sealed-fixture","skipped","来源未核实");
        require(PlayReportResult.view("qishui","wrong-binding")==null,"other accounts cannot read the receipt");
        require(!PlayReportResult.view("qishui","sealed-fixture").toString().contains("sealed-fixture"),"private binding never leaves native UI bridge");
        PlayReportResult.put("qishui","sealed-fixture","receipt","未核实平台记录");
        require(PlayReportResult.view("qishui","sealed-fixture").getString("state").equals("receipt"),"receipt not upgraded to credit by the application");
        PlayReportResult.clear();require(PlayReportResult.view("qishui","sealed-fixture")==null,"revocation clears the view");
        System.out.println("PASS QQ cover, exact script identity, genuine-play prerequisites and consent-scoped receipts");
    }
}
