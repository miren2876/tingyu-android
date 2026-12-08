package app.tingyu.music;
import org.json.*;
public final class MusicFreeMatchCheck {
 public static void main(String[] args)throws Exception{
  JSONObject raw=new JSONObject().put("id","mf-1").put("title","目标歌").put("artist","歌手").put("duration",200).put("extra",new JSONObject().put("mid","own-mid"));
  if(MusicFreeMatch.best("目标歌","歌手",200,new JSONArray().put(raw))!=raw)throw new AssertionError("must retain original fields");
  if(MusicFreeMatch.best("目标歌 (Live)","歌手",200,new JSONArray().put(raw))!=null)throw new AssertionError("wrong version matched");
  if(MusicFreeMatch.best("目标歌","另一个人",200,new JSONArray().put(raw))!=null)throw new AssertionError("wrong performer matched");
  if(MusicFreeMatch.best("目标歌","歌手",200,new JSONArray().put(raw).put(new JSONObject(raw.toString()).put("id","other")))!=null)throw new AssertionError("ambiguous IDs accepted");
  if(MusicFreeMatch.best("目标歌","歌手",200,new JSONArray())!=null)throw new AssertionError("empty result");
  if(!MusicFreeMatch.platform("QQ音乐").equals("tx")||!MusicFreeMatch.platform("qishui").equals("qs"))throw new AssertionError("platform mapping");
  if(!MusicFreeMatch.quality(StreamQuality.FLAC).equals("super"))throw new AssertionError("quality");
  System.out.println("PASS MF raw identity, version/performer/ambiguity rejection, empty results, quality and platform mapping");
 }
}
