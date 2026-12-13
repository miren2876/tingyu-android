package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Public catalog only; gated tracks, user sessions and download URLs are not used. */
final class AudiusCatalog {
    private static final String HOST = "api.audius.co", BASE = "https://" + HOST + "/v1/";
    private static final String APP = "app_name=Tingyu";
    private AudiusCatalog() {}

    static boolean validId(String id) { return id != null && id.matches("[A-Za-z0-9]{1,24}"); }
    static String stream(String id) throws IOException {
        if (!validId(id)) throw new IOException("公开曲目编号无效。");
        return BASE + "tracks/" + id + "/stream?" + APP;
    }
    static String shareLink(String value) throws IOException {
        try {
            if (value == null || value.length() > 500) throw new IllegalArgumentException();
            URI uri = URI.create(value.trim());
            if (!"https".equalsIgnoreCase(uri.getScheme()) || !"audius.co".equalsIgnoreCase(uri.getHost()) || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || uri.getRawPath() == null
                || !uri.getRawPath().matches("/[A-Za-z0-9_.-]+/(?:playlist|album)/[A-Za-z0-9_.-]+/?")) throw new IllegalArgumentException();
            return "https://audius.co" + uri.getRawPath().replaceFirst("/$", "");
        } catch (IllegalArgumentException e) { throw new IOException("请输入 audius.co 的公开歌单或专辑分享链接。"); }
    }
    static final class Result {
        final String title;
        final List<Library.Track> tracks;
        final int skipped;
        final JSONArray entities;
        final String cover;
        final int nextPage;
        Result(String title,List<Library.Track> tracks,int skipped){this(title,tracks,skipped,new JSONArray(),"",0);}
        Result(String title,List<Library.Track> tracks,int skipped,JSONArray entities){this(title,tracks,skipped,entities,"",0);}
        private Result(String title,List<Library.Track> tracks,int skipped,JSONArray entities,String cover,int nextPage){this.title=title;this.tracks=tracks;this.skipped=skipped;this.entities=entities;this.cover=cover;this.nextPage=nextPage;}
        Result withCover(String value){return new Result(title,tracks,skipped,entities,PlatformCatalog.artUrl(value),nextPage);}
        Result withNext(int value){return new Result(title,tracks,skipped,entities,cover,value);}
    }
    static Result fetch(String kind, String value) throws IOException, JSONException {
        if ("trending".equals(kind)) return tracks("Audius 热门", get("tracks/trending?time=week&limit=20&" + APP).getJSONArray("data"), 20);
        if ("search".equals(kind)) {
            if (value == null || value.trim().isEmpty() || value.length() > 100) throw new IOException("请输入歌曲或歌手名称。");
            return tracks("Audius 搜索", get("tracks/search?limit=30&query=" + URLEncoder.encode(value.trim(), "UTF-8") + "&" + APP).getJSONArray("data"), 30);
        }
        if ("artist-search".equals(kind)||"list-search".equals(kind)) {
            if (value==null||value.trim().isEmpty()||value.length()>100)throw new IOException("请输入搜索关键词。");
            boolean artist="artist-search".equals(kind);
            JSONArray raw=get((artist?"users":"playlists")+"/search?limit=18&query="+URLEncoder.encode(value.trim(),"UTF-8")+"&"+APP).optJSONArray("data");
            JSONArray rows=new JSONArray();
            for(int i=0;raw!=null&&i<Math.min(18,raw.length());i++){
                JSONObject r=raw.optJSONObject(i);
                if(r==null||!validId(r.optString("id"))||r.optBoolean("is_private")||r.optBoolean("is_stream_gated")||r.optBoolean("is_delete")||r.optBoolean("is_deactivated"))continue;
                rows.put(new JSONObject().put("id",r.optString("id")).put("title",Library.label(r.optString(artist?"name":"playlist_name"),"未命名",100)).put("platform","audius")
                    .put("kind",artist?"artist":"playlist").put("artwork",image(r.optJSONObject(artist?"profile_picture":"artwork"))).put("subtitle",artist?"@"+Library.label(r.optString("handle"),"",60):r.optInt("track_count",0)+" 首 · Audius"));
            }
            return new Result(value,new ArrayList<>(),0,rows);
        }
        if ("artist-tracks".equals(kind)||"playlist-id".equals(kind)) {
            if(!validId(value))throw new IOException("曲库标识无效。");
            boolean artist="artist-tracks".equals(kind);
            return artist?tracks("歌手作品",get("users/"+value+"/tracks?limit=40&"+APP).getJSONArray("data"),40):playlistTracks("Audius 歌单",value,0);
        }
        if (!"playlist".equals(kind)) throw new IOException("不支持的公开曲库操作。");
        JSONObject resolved = get("resolve?url=" + URLEncoder.encode(shareLink(value), "UTF-8") + "&" + APP);
        JSONObject list = resolved.optJSONObject("data");
        if (list == null && resolved.optJSONArray("data") != null) list = resolved.optJSONArray("data").optJSONObject(0);
        if (list == null || !list.has("playlist_name") || list.optBoolean("is_private") || list.optBoolean("is_stream_gated")
            || list.optBoolean("is_delete") || !validId(list.optString("id"))) throw new IOException("未找到可公开导入的 Audius 歌单。");
        String title = Library.label(list.optString("playlist_name"), "Audius 公开歌单", 32);
        return playlistTracks(title,list.optString("id"),list.optInt("track_count",0)).withCover(artwork(list));
    }
    private static Result playlistTracks(String title,String id,int total)throws IOException,JSONException{
        java.util.LinkedHashMap<String,Library.Track> found=new java.util.LinkedHashMap<>();
        int offset=0,omitted=0;
        for(int page=0;page<PlatformCatalog.playlistPages(PlatformCatalog.MAX_TRACKS,100)&&found.size()<PlatformCatalog.MAX_TRACKS;page++){
            JSONArray rows;
            try{rows=get("playlists/"+id+"/tracks?limit=100&offset="+offset+"&"+APP).getJSONArray("data");}
            catch(IOException|JSONException e){if(found.isEmpty())throw e;omitted++;break;}
            if(rows.length()==0)break;
            Result result=tracks(title,rows,100);int before=found.size();
            for(Library.Track row:result.tracks){if(found.size()>=PlatformCatalog.MAX_TRACKS)break;found.putIfAbsent(row.source,row);}
            omitted+=result.skipped;offset+=rows.length();
            if((total>0&&offset>=total)||rows.length()<100||found.size()==before)break;
        }
        return new Result(title,new ArrayList<>(found.values()),Math.max(omitted,total-found.size()));
    }
    static boolean publicTrack(JSONObject row) {
        if (row == null || !validId(row.optString("id")) || row.optBoolean("is_stream_gated") || row.optBoolean("is_unlisted")
            || row.optBoolean("is_delete") || row.optBoolean("is_scheduled_release") || (row.has("is_available") && !row.optBoolean("is_available"))) return false;
        JSONObject access = row.optJSONObject("access");
        return (access == null || access.optBoolean("stream")) && row.optBoolean("is_streamable", access != null && access.optBoolean("stream"));
    }
    private static Result tracks(String title, JSONArray rows, int limit) {
        List<Library.Track> result = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < rows.length() && result.size() < limit; i++) {
            JSONObject row = rows.optJSONObject(i);
            if (!publicTrack(row) || !seen.add(row.optString("id"))) continue;
            String name = Library.label(row.optString("title"), "未知歌曲", 160);
            JSONObject user = row.optJSONObject("user");
            String artist=TrackCredits.names(row,"artists","performers","artist");
            if(artist.isEmpty()){
                String publisher=Library.label(user==null?"":user.optString("name"),"",140);
                artist=publisher.isEmpty()?"未知歌手":"发布者："+publisher;
            }
            int duration = Math.max(0, Math.min(86400,row.optInt("duration"))) * 1000;
            result.add(Library.networkTrack("audius", row.optString("id"), name, artist, duration).withArtwork(artwork(row)));
        }
        return new Result(title, result, Math.max(0, rows.length() - result.size()));
    }
    private static String artwork(JSONObject row){return row==null?"":image(row.optJSONObject("artwork"));}
    private static String image(JSONObject data){
        if(data==null)return "";
        for(String key:new String[]{"480x480","150x150","1000x1000"}){
            String found=PlatformCatalog.artUrl(data.optString(key));if(!found.isEmpty())return found;
        }
        return "";
    }
    static String findArtwork(String id) throws IOException,JSONException {
        if (!validId(id)) return "";
        JSONObject raw = get("tracks/" + id + "?" + APP);
        JSONObject row = raw.optJSONObject("data");
        if (row == null && raw.optJSONArray("data") != null) row=raw.optJSONArray("data").optJSONObject(0);
        return publicTrack(row) ? artwork(row) : "";
    }
    private static JSONObject get(String path) throws IOException, JSONException {
        URI uri = URI.create(BASE + path);
        for (int i = 0; i < 3; i++) {
            if (!"https".equals(uri.getScheme()) || !HOST.equalsIgnoreCase(uri.getHost()) || uri.getUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443) || !uri.getPath().startsWith("/v1/")) throw new IOException("公开曲库返回了不受支持的跳转。");
            HttpsURLConnection request = (HttpsURLConnection) uri.toURL().openConnection();
            request.setConnectTimeout(7000); request.setReadTimeout(9000); request.setInstanceFollowRedirects(false);
            request.setRequestProperty("Accept", "application/json"); request.setRequestProperty("User-Agent", "Tingyu/0.1.3 Android");
            try {
                int status = request.getResponseCode();
                if (status >= 300 && status < 400) {
                    String next = request.getHeaderField("Location");
                    if (next == null) throw new IOException("公开曲库跳转无效。");
                    uri = uri.resolve(next);
                    continue;
                }
                if (status == 404) throw new IOException("未找到这个公开歌单或曲目。");
                if (status == 429) throw new IOException("公开曲库请求过多，请稍后重试。");
                if (status != 200) throw new IOException("公开曲库暂时不可用（HTTP " + status + "）。");
                try (InputStream stream = request.getInputStream()) {
                    return new JSONObject(new String(LyricsLookup.readBounded(stream, 2 * 1024 * 1024), StandardCharsets.UTF_8));
                }
            } finally { request.disconnect(); }
        }
        throw new IOException("公开曲库跳转次数过多。");
    }
}
