package app.tingyu.music;

import java.io.IOException;
import java.net.URL;
import org.json.JSONArray;

public final class PlaylistImporterCheck {
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(protocol->!protocol.matches("https?|content")?null:new java.net.URLStreamHandler(){
            protected java.net.URLConnection openConnection(URL url){throw new AssertionError("preview tried to open "+protocol+" content");}
        });
        JSONArray known=new JSONArray("[{\"id\":\"on-phone\",\"kind\":\"file\",\"title\":\"本机歌\",\"artist\":\"歌手\"},"+
            "{\"id\":\"a\",\"kind\":\"file\",\"title\":\"双生\",\"artist\":\"歌手\"},{\"id\":\"b\",\"kind\":\"file\",\"title\":\"双生\",\"artist\":\"歌手\"},"+
            "{\"id\":\"demo-only\",\"kind\":\"demo\",\"title\":\"示例\",\"artist\":\"歌手\"}]");
        String input="\uFEFF#EXTM3U\r\n#PLAYLIST:测试歌单\r\n#EXTINF:19,歌手 - 本机歌\r\nC:\\fixture\\audio.mp3\r\n"+
            "#EXTINF:-1,引用歌手 - 网络歌\r\nHTTPS://FIXTURE.INVALID:443/song.wav\r\nhttps://fixture.invalid/song.wav\r\n"+
            "双生.mp3\r\n示例.mp3\r\nhttp://fixture.invalid/music.wav\r\nhttps://user@fixture.invalid/auth.wav\r\nhttps://fixture.invalid/track.wav#fragment\r\n";
        PlaylistImporter.Draft draft=PlaylistImporter.fromM3u(input,known);
        check("测试歌单".equals(draft.title)&&draft.choices.size()==2&&draft.skipped==5,"parse title, skip ambiguous/unsafe entries and deduplicate");
        check(draft.choices.get(0).reference==null&&"on-phone".equals(draft.choices.get(0).id),"local path only matches app catalog, not file system");
        Library.Track ref=draft.choices.get(1).reference;
        check(ref!=null&&"https://fixture.invalid/song.wav".equals(ref.source)&&"引用歌手".equals(ref.artist)&&"网络歌".equals(ref.title),"canonical HTTPS reference and EXTINF credits");
        try{PlaylistImporter.fromM3u("#EXTM3U\nhttps://fixture.invalid/a.wav\n#EXT-X-TARGETDURATION:9",known);throw new AssertionError("HLS accepted");}catch(IOException expected){check(expected.getMessage().contains("HLS"),"specific error when HLS appears after a row");}
        try{PlaylistImporter.fromM3u("content://fixture/audio/1\n~/not-found.wav",known);throw new AssertionError("unknown files accepted");}catch(IOException expected){}
        System.out.println("PASS playlist file draft: BOM/CRLF, ordered local match, HTTPS dedup, HLS/invalid sources rejected without opening any media.");
    }
}
