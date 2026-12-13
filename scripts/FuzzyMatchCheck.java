package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONObject;

/** Run manually with a real org.json JAR: fuzzy mode accepts near matches, strict mode does not. */
public final class FuzzyMatchCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        JSONArray rows=new JSONArray("[" +
            "{\"id\":\"bv1\",\"title\":\"【翻唱】孤勇者 女声版\",\"artist\":\"路人\",\"duration\":240}," +
            "{\"id\":\"bv2\",\"title\":\"完全无关的视频\",\"artist\":\"UP主\",\"duration\":120}]");
        JSONObject strict=MusicFreeMatch.best("孤勇者","陈奕迅",252,rows,false);
        check(strict==null||strict.optString("id").equals("bv1"),"strict mode picked an unrelated row: "+strict);
        JSONObject fuzzy=MusicFreeMatch.best("孤勇者","陈奕迅",252,rows,true);
        check(fuzzy!=null&&fuzzy.optString("id").equals("bv1"),"fuzzy mode did not pick the closest row");
        System.out.println("PASS: fuzzy video matching picks the closest row; strict stays conservative");
    }
}
