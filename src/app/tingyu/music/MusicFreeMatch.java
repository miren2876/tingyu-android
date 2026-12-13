package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONObject;

/** Match plugin-owned IDs, never synthesize one from a different catalog. */
final class MusicFreeMatch {
    private MusicFreeMatch(){}
    static String platform(String value){
        if(value==null)return "";
        switch(value.trim().toLowerCase(java.util.Locale.ROOT)){
            case "qq":case "qq音乐":case "qq music":return "tx";
            case "netease":case "网易云":case "网易云音乐":return "wy";
            case "kuwo":case "酷我":case "酷我音乐":return "kw";
            case "kugou":case "酷狗":case "酷狗音乐":return "kg";
            case "migu":case "咪咕":case "咪咕音乐":return "mg";
            case "qishui":case "汽水":case "汽水音乐":return "qs";
            default:return "";
        }
    }
    static String quality(StreamQuality tier){
        switch(tier){case FLAC:return "super";case HIGH:case AAC256:case MEDIUM:return "high";case STANDARD:return "standard";case LOW:return "low";default:return "standard";}
    }
    static JSONObject best(String title,String artist,int seconds,JSONArray rows,boolean fuzzy){
        JSONObject best=null;int top=-1;boolean ambiguous=false;
        for(int i=0;rows!=null&&i<Math.min(25,rows.length());i++){
            JSONObject row=rows.optJSONObject(i);if(row==null||row.optString("id").trim().isEmpty())continue;
            String credited=TrackCredits.names(row,"artists","ar","artist","singers","singer");
            int duration=(int)Math.min(86400,Math.max(0,row.optDouble("duration",0)));
            int score=TrackMatcher.score(title,artist,seconds,row.optString("title",row.optString("name")),credited,duration);
            if(score>top){best=row;top=score;ambiguous=false;}
            else if(score>=0&&score==top&&best!=null&&!best.optString("id").equals(row.optString("id")))ambiguous=true;
        }
        if(fuzzy&&best==null){
            for(int i=0;rows!=null&&i<Math.min(25,rows.length());i++){
                JSONObject row=rows.optJSONObject(i);
                if(row!=null&&!row.optString("id").trim().isEmpty())return row;
            }
        }
        return ambiguous&&!fuzzy?null:best;
    }
}
