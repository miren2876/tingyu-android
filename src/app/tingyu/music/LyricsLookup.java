package app.tingyu.music;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONException;
import org.json.JSONObject;

final class LyricsLookup {
    private static long retryAt;
    private LyricsLookup() {}

    static String normalized(String value) {
        return Normalizer.normalize(value == null ? "" : value, Normalizer.Form.NFKC).trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
    }
    private static String nameKey(String value) {
        return normalized(value).replaceAll("[\\s_\\-–—·]+", "");
    }
    static int localScore(String lyricFile, String audioStem, String title, String artist) {
        String file = normalized(lyricFile);
        if (!file.endsWith(".lrc")) return 0;
        String key = nameKey(file.substring(0, file.length() - 4));
        String song = nameKey(title), singer = nameKey(artist);
        if (key.isEmpty()) return 0;
        if (key.equals(nameKey(audioStem))) return 3;
        if (!singer.isEmpty() && (key.equals(singer + song) || key.equals(song + singer))) return 2;
        return key.equals(song) ? 1 : 0;
    }
    static byte[] readBounded(InputStream in, int max) throws IOException {
        if (in == null) throw new IOException("文件不可读。");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192]; int n;
        while ((n = in.read(buf)) != -1) {
            if (out.size() + n > max) throw new IOException("歌词内容过大。");
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
    static String decode(byte[] bytes) {return decodedText(bytes).trim();}
    private static String decodedText(byte[] bytes) {
        if (bytes.length >= 2 && ((bytes[0] == (byte)0xff && bytes[1] == (byte)0xfe) || (bytes[0] == (byte)0xfe && bytes[1] == (byte)0xff))) {
            return new String(bytes, StandardCharsets.UTF_16);
        }
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString().replaceFirst("^\uFEFF", "");
        } catch (CharacterCodingException ignored) {
            return new String(bytes, Charset.forName("GB18030"));
        }
    }

    static String imported(InputStream in,int max) throws IOException {
        String raw=decodedText(readBounded(in,max)),text=raw.trim();
        if(text.isEmpty()||raw.codePoints().anyMatch(c->Character.isISOControl(c)&&c!='\n'&&c!='\r'&&c!='\t'))
            throw new IOException("所选文件不是可读的文本歌词。");
        return text;
    }

    static final class Hit {
        final String title, artist, album, text;
        final int seconds, score;
        final boolean synced, exact;
        Hit(String title,String artist,String album,String text,int seconds,boolean synced,int score,boolean exact) {
            this.title=title; this.artist=artist; this.album=album; this.text=text;
            this.seconds=seconds; this.synced=synced; this.score=score; this.exact=exact;
        }
        JSONObject view(int index) throws JSONException {
            return new JSONObject().put("key",index).put("title",title).put("artist",artist).put("album",album).put("seconds",seconds).put("synced",synced);
        }
    }
    static final class Match {
        final String text,translation,source;
        final java.util.List<Hit> hits;
        Match(String text,String translation,String source){this.text=text;this.translation=translation;this.source=source;hits=java.util.Collections.emptyList();}
        Match(java.util.List<Hit> hits){text="";translation="";source="";this.hits=hits;}
    }
    static PlatformCatalog.LyricText platform(android.content.Context context,Library.Track track)throws IOException,JSONException{
        String session=PlatformAccounts.availableSession(context,track.kind);
        if(PlatformCatalog.QS.equals(track.kind)&&QishuiPlayback.configured(context))try{return QishuiPlayback.lyrics(context,track,session);}
        catch(Exception unavailable){Diagnostics.log("qishui-play","官方歌词读取失败，尝试原有歌词接口。");}
        return PlatformCatalog.lyrics(track,session);
    }
    static Match match(android.content.Context context,Library library,Library.Track track,boolean online,String title,String artist,int duration)throws IOException,JSONException{
        if(!online){String sidecar=library.documents.matchSidecar(track);return new Match(sidecar.isEmpty()?library.documents.matchLocal(track):sidecar,"","同名 LRC");}
        if(title==null&&PlatformCatalog.isReference(track))try{
            PlatformCatalog.LyricText exact=platform(context,track);
            if(!exact.original.isEmpty())return new Match(exact.original,exact.translation,PlatformCatalog.name(track.kind));
        }catch(IOException|JSONException unavailable){}
        String song=title==null?track.title:Library.label(title,"",160),performer=title==null?track.artist:Library.label(artist,"",160);
        java.util.List<Hit> hits=online(song,performer,duration>0?duration:track.duration);
        int exact=0;for(Hit hit:hits)if(hit.exact)exact++;
        return exact==1&&hits.get(0).exact?new Match(hits.get(0).text,"","LRCLIB"):new Match(hits);
    }

    static String baseTitle(String text) {
        String value=normalized(text).replaceFirst("\\.(mp3|m4a|flac|wav|ogg)$", "");
        return value.replaceFirst("\\s*[\\[(【][^\\])】]{1,60}[\\])】]$", "").trim();
    }
    static boolean automatic(String title,String artist,int duration,String foundTitle,String foundArtist,int seconds) {
        return duration>0 && seconds>0 && Math.abs(duration/1000.0-seconds)<=4.0 && !normalized(artist).isEmpty()
            && !"未知歌手".equals(artist) && normalized(title).equals(normalized(foundTitle)) && normalized(artist).equals(normalized(foundArtist));
    }
    private static java.util.List<Hit> rank(org.json.JSONArray data,String title,String artist,int duration,boolean[] instrumental) {
        java.util.List<Hit> hits=new java.util.ArrayList<>();
        String song=normalized(title), core=baseTitle(title), who=normalized(artist);
        for (int i=0;i<Math.min(data.length(),40);i++) {
            JSONObject row=data.optJSONObject(i);
            if(row==null) continue;
            String name=Library.label(row.optString("trackName"),"",160), singer=Library.label(row.optString("artistName"),"",160);
            boolean sameTitle=song.equals(normalized(name)), sameArtist=!who.isEmpty() && who.equals(normalized(singer));
            if (name.isEmpty() || (!sameTitle && (core.isEmpty() || !core.equals(baseTitle(name))))) continue;
            if (row.optBoolean("instrumental")) { if (sameTitle&&sameArtist) instrumental[0]=true; continue; }
            String text=row.isNull("syncedLyrics")?"":row.optString("syncedLyrics").trim();
            boolean synced=!text.isEmpty();
            if (!synced && !row.isNull("plainLyrics")) text=row.optString("plainLyrics").trim();
            if (text.isEmpty() || text.length()>90000) continue;
            int seconds=Math.max(0,row.optInt("duration"));
            boolean exact=automatic(title,artist,duration,name,singer,seconds);
            int score=(exact?1000:0)+(sameTitle?80:0)+(sameArtist?60:0)+(synced?10:0);
            if (duration>0 && seconds>0) score+=Math.max(0,25-(int)Math.abs(duration/1000.0-seconds));
            hits.add(new Hit(name,singer,Library.label(row.optString("albumName"),"",160),text,seconds,synced,score,exact));
        }
        hits.sort((a,b)->Integer.compare(b.score,a.score));
        java.util.HashSet<String> seen=new java.util.HashSet<>();
        hits.removeIf(hit->!seen.add(hit.text));
        return new java.util.ArrayList<>(hits.subList(0,Math.min(6,hits.size())));
    }
    static synchronized java.util.List<Hit> online(String title, String artist, int durationMs) throws IOException, JSONException {
        String core=baseTitle(title);
        if (core.isEmpty()) throw new IOException("曲目没有可查找的歌名。");
        String who=(artist==null||"未知歌手".equals(artist)||artist.startsWith("发布者："))?"":artist.trim();
        boolean[] instrumental={false};
        java.util.List<Hit> hits=rank(search(core,who),title,who,durationMs,instrumental);
        if (hits.isEmpty() && !who.isEmpty() && !instrumental[0]) hits=rank(search(core,""),title,who,durationMs,instrumental);
        if (hits.isEmpty()) throw new IOException(instrumental[0]?"该版本在歌词库中标为纯音乐。":"LRCLIB 没找到这首歌的歌词。你仍可匹配同名 LRC 或手动导入。");
        return hits;
    }
    private static org.json.JSONArray search(String title,String artist) throws IOException,JSONException {
        if (System.currentTimeMillis()<retryAt) throw new IOException("歌词服务暂时限流，请稍后再试。");
        URL url=new URL("https://lrclib.net/api/search?track_name="+URLEncoder.encode(title,"UTF-8")+(artist.isEmpty()?"":"&artist_name="+URLEncoder.encode(artist,"UTF-8")));
        HttpsURLConnection connection=(HttpsURLConnection)url.openConnection();
        connection.setInstanceFollowRedirects(false); connection.setConnectTimeout(5500); connection.setReadTimeout(6500);
        connection.setRequestProperty("Accept","application/json"); connection.setRequestProperty("User-Agent","Tingyu/0.1.4 Android");
        try {
            int status=connection.getResponseCode();
            if (status==429||status==503) { retryAt=System.currentTimeMillis()+Math.min(600,Math.max(1,connection.getHeaderFieldInt("Retry-After",30)))*1000L; throw new IOException("歌词服务暂时不可用，请稍后重试。"); }
            if (status!=200) throw new IOException("歌词服务返回 HTTP "+status+"。");
            try(InputStream in=connection.getInputStream()) { return new org.json.JSONArray(new String(readBounded(in,1024*1024),StandardCharsets.UTF_8)); }
        } finally { connection.disconnect(); }
    }
}
