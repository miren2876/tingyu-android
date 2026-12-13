package app.tingyu.music;

import org.json.JSONObject;

/** Run manually with a real org.json JAR: plugin payload wrappers must still yield the media URL. */
public final class MediaUnwrapCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        JSONObject wrapped=new JSONObject("{\"code\":200,\"msg\":\"解析成功\",\"data\":{\"url\":\"https://aqqmusic.tc.qq.com/a.m4a\",\"headers\":{\"Referer\":\"https://y.qq.com/\"}}}");
        JSONObject inner=PlaybackResolver.unwrapMedia(wrapped);
        check("https://aqqmusic.tc.qq.com/a.m4a".equals(inner.optString("url")),"nested data.url not read");
        check(inner.optJSONObject("headers")!=null,"nested headers not read");
        JSONObject direct=new JSONObject("{\"url\":\"https://m801.music.126.net/x.flac\"}");
        check(direct==PlaybackResolver.unwrapMedia(direct),"direct payload rebuilt");
        JSONObject stringData=new JSONObject("{\"data\":\"{\\\"url\\\":\\\"https://example.com/a.mp3\\\"}\"}");
        check("https://example.com/a.mp3".equals(PlaybackResolver.unwrapMedia(stringData).optString("url")),"JSON-string data not read");
        check(PlaybackResolver.unwrapMedia(new JSONObject("{\"code\":200}")).optString("url").isEmpty(),"no URL stays empty");
        System.out.println("PASS: plugin media wrappers unwrap to a URL");
    }
}
