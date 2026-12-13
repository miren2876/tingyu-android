package app.tingyu.music;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.media.MediaMetadataRetriever;
import android.media.MediaPlayer;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import javax.net.ssl.HttpsURLConnection;

final class Library {
    private static final long FILE_LIMIT = 96L * 1024 * 1024;
    static final int TRACK_LIMIT = 2000;
    private static Library instance;

    static String audioPermission() {
        return Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_AUDIO : Manifest.permission.READ_EXTERNAL_STORAGE;
    }
    boolean hasAudioPermission() { return context.checkSelfPermission(audioPermission()) == PackageManager.PERMISSION_GRANTED; }
    private final Context context;
    private final SharedPreferences prefs;
    final MediaDocuments documents;
    private final LinkedHashMap<String, Track> tracks = new LinkedHashMap<>();
    private final LinkedHashMap<String,Track> recent=new LinkedHashMap<>();

    static synchronized Library get(Context context) {
        if (instance == null) instance = new Library(context.getApplicationContext());
        return instance;
    }

    static final class Track {
        final String id, title, artist, kind, source, cover, artwork;
        final int duration;
        Track(String id, String title, String artist, String kind, String source, int duration, String cover) {
            this(id,title,artist,kind,source,duration,cover,"");
        }
        Track(String id, String title, String artist, String kind, String source, int duration, String cover, String artwork) {
            this.id = id; this.title = title; this.artist = artist; this.kind = kind;
            this.source = source; this.duration = duration; this.cover = cover; this.artwork = artwork;
        }
        Track withArtwork(String value) { return new Track(id,title,artist,kind,source,duration,cover,value); }
        String coverPath() {
            if(!artwork.isEmpty()||kind.matches("file|media|audius|netease"))return "cover/"+id+"/"+Integer.toHexString(artwork.hashCode())+".jpg";
            return !"demo".equals(kind)&&cover.startsWith("assets/ai-photo-scenery-")?"":cover;
        }
        JSONObject json(boolean privateData, boolean offline) throws JSONException {
            JSONObject item = new JSONObject().put("id", id).put("title", title).put("artist", artist)
                .put("cover", coverPath()).put("kind", !privateData && kind.equals("media") ? "file" : kind).put("duration", duration).put("offline", offline);
            // Platform references need their real ID to resolve after a cold start; URLs and local paths stay private.
            if (privateData || PlatformCatalog.valid(kind)) item.put("source", source);
            if (privateData) item.put("artwork",artwork);
            return item;
        }
    }

    private Library(Context context) {
        this.context = context;
        prefs = context.getSharedPreferences("catalog", Context.MODE_PRIVATE);
        documents = new MediaDocuments(context);
        example("demo-wave", "潮声之后", 16, 3);
        example("demo-night", "城市微光", 20, 2);
        example("demo-fog", "晨雾来信", 16, 1);
        try {
            JSONArray saved = new JSONArray(prefs.getString("tracks", "[]"));
            for (int i = 0; i < saved.length(); i++) {
                JSONObject row = saved.getJSONObject(i);
                String id = row.getString("id"), kind = row.getString("kind"), source = row.getString("source");
                if (!id.matches("[0-9a-f]{32}") || !(kind.equals("file") || kind.equals("url") || kind.equals("media") || (kind.equals("audius") && AudiusCatalog.validId(source)) || (PlatformCatalog.valid(kind)&&PlatformCatalog.trackId(kind,source)))) continue;
                tracks.put(id, new Track(id, row.getString("title"), row.getString("artist"), kind, source,
                    Math.max(0, row.optInt("duration")), cover(id), row.optString("artwork","")));
            }
        } catch (JSONException ignored) { /* The bundled examples are still available if private metadata is damaged. */ }
        readRecent();
    }

    private void example(String id, String name, int seconds, int art) {
        tracks.put(id, new Track(id, name, "听屿 · 原创试听", "demo", "demo/" + id + ".wav", seconds * 1000, scenery(art)));
    }
    private static String scenery(int art) { return "assets/ai-photo-scenery-0" + art + ".jpg"; }
    private static String cover(String id) { return scenery(Math.floorMod(id.hashCode(), 3) + 1); }
    private final LinkedHashMap<String,Track> staged = new LinkedHashMap<>();
    synchronized void stage(java.util.List<Track> rows) {
        for (Track track : rows) { staged.remove(track.id); staged.put(track.id,track); }
        while (staged.size()>600) staged.remove(staged.keySet().iterator().next());
    }
    /** listJson 的记忆化：库没变化时直接返回上次那串，省掉逐条文件系统检查。 */
    private int revision = 0;
    private String listCache;
    private int listCacheRevision = -1;
    private int listCacheSize = -1;
    private boolean listCacheAuth;
    synchronized int size() { return tracks.size(); }
    synchronized String sampleIds(int n){StringBuilder b=new StringBuilder();int i=0;for(String key:tracks.keySet()){if(i++>=n)break;if(b.length()>0)b.append(',');b.append(key);}return b.toString();}
    synchronized Track find(String id) {
        Track t=tracks.get(id);if(t==null)t=staged.get(id);
        if(t==null){Track played=recent.get(id);if(replayReference(played))t=played;}
        return t;
    }
    private static boolean replayReference(Track track){
        return track!=null&&(PlatformCatalog.isReference(track)&&PlatformCatalog.trackId(track.kind,track.source)||"audius".equals(track.kind)&&AudiusCatalog.validId(track.source));
    }
    private void readRecent(){
        try{
            JSONArray rows=new JSONArray(prefs.getString("recentPlayed","[]"));
            for(int i=0;i<Math.min(60,rows.length());i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                String id=row.optString("id"),kind=row.optString("kind"),source=row.optString("source");
                if(!id.matches("[a-z0-9-]{1,48}"))continue;
                Track saved=tracks.get(id);
                if(saved==null){
                    saved=new Track(id,label(row.optString("title"),"未知曲目",160),label(row.optString("artist"),"未知歌手",160),kind,source,
                        Math.max(0,row.optInt("duration")),"",PlatformCatalog.artUrl(row.optString("artwork")));
                    if(!replayReference(saved)&&!"script".equals(kind))continue;
                }
                recent.putIfAbsent(id,saved);
            }
        }catch(JSONException ignored){}
    }
    synchronized void notePlayed(Track track){
        if(track==null||!tracks.containsKey(track.id)&&!replayReference(track)&&!"script".equals(track.kind))return;
        if(!recent.isEmpty()&&recent.keySet().iterator().next().equals(track.id))return;
        recent.remove(track.id);LinkedHashMap<String,Track> ordered=new LinkedHashMap<>();ordered.put(track.id,track);ordered.putAll(recent);
        recent.clear();JSONArray rows=new JSONArray();
        try{for(Track t:ordered.values()){
            if(recent.size()>=60)break;recent.put(t.id,t);
            JSONObject record=playedRecord(t,tracks.containsKey(t.id));if(record!=null)rows.put(record);
        }prefs.edit().putString("recentPlayed",rows.toString()).apply();}catch(JSONException ignored){}
    }
    static JSONObject playedRecord(Track track,boolean inLibrary)throws JSONException{
        if(inLibrary)return new JSONObject().put("id",track.id);
        if(replayReference(track))return track.json(true,false);
        // A script result may carry a temporary signed audio address. Keep display metadata only.
        return "script".equals(track.kind)?new JSONObject().put("id",track.id).put("kind",track.kind).put("title",track.title)
            .put("artist",track.artist).put("duration",track.duration):null;
    }
    synchronized String playedJson(){
        JSONArray out=new JSONArray();
        try{for(Track row:recent.values()){
            Track t=find(row.id);
            if(t!=null&&(!"media".equals(t.kind)||hasAudioPermission()||hasOffline(t)))out.put(t.json(false,hasOffline(t)));
            else if("script".equals(row.kind))out.put(row.json(false,false));
        }}catch(JSONException ignored){}
        return out.toString();
    }
    synchronized java.util.List<Track> knownTracks(String kind) {
        LinkedHashMap<String,Track> known=new LinkedHashMap<>();
        for(Track t:tracks.values())if(kind.equals(t.kind))known.put(t.source,t);
        for(Track t:staged.values())if(kind.equals(t.kind))known.putIfAbsent(t.source,t);
        return new java.util.ArrayList<>(known.values());
    }
    synchronized String listJson() {
        boolean authorized = hasAudioPermission();
        JSONArray result = new JSONArray();
        try {
            LinkedHashMap<String,Track> visible=new LinkedHashMap<>(tracks);
            for(Track t:recent.values())if(replayReference(t)&&hasOffline(t))visible.putIfAbsent(t.id,t);
            for(Track t:visible.values()){
                String location=downloadLocation(t);boolean cached=t.kind.equals("demo")||!location.isEmpty();
                if(t.kind.equals("media")&&!authorized&&!cached)continue;
                JSONObject row=t.json(false,cached);if(!location.isEmpty())row.put("downloadLocation",location);
                result.put(row);
            }
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        return result.toString();
    }
    private void persist(Iterable<Track> entries) throws IOException {
        revision++;
        try {
            JSONArray data = new JSONArray();
            for (Track t : entries) if (!t.kind.equals("demo")) data.put(t.json(true, false));
            if (!prefs.edit().putString("tracks", data.toString()).commit()) throw new IOException("保存音乐库失败。");
        } catch (JSONException impossible) { throw new IOException("无法保存音乐库。", impossible); }
    }
    private synchronized boolean add(String kind, String source, String title, String artist, int duration) throws IOException {
        Track promoted = null;
        long mediaId = kind.equals("file") ? audioId(Uri.parse(source)) : -1;
        for (Track t : tracks.values()) {
            if (t.kind.equals(kind) && t.source.equals(source)) return false;
            if (mediaId >= 0 && t.kind.equals("media") && audioId(Uri.parse(t.source)) == mediaId) promoted = t;
        }
        if (promoted == null && tracks.size() >= TRACK_LIMIT) throw new IOException("音乐库已达到 2000 首上限。");
        String id = promoted == null ? UUID.randomUUID().toString().replace("-", "") : promoted.id;
        tracks.put(id, new Track(id, title, artist, kind, source, duration, cover(id)));
        try { persist(tracks.values()); }
        catch (IOException e) { if (promoted == null) tracks.remove(id); else tracks.put(id, promoted); throw e; }
        return promoted == null;
    }

    private static long audioId(Uri uri) {
        try {
            if ("media".equals(uri.getAuthority()) && uri.getPath() != null && uri.getPath().contains("/audio/media/")) return ContentUris.parseId(uri);
            if ("com.android.providers.media.documents".equals(uri.getAuthority())) {
                String doc = DocumentsContract.getDocumentId(uri);
                if (doc.startsWith("audio:")) return Long.parseLong(doc.substring(6));
            }
        } catch (IllegalArgumentException ignored) {}
        return -1;
    }

    static final class ScanBatch {
        final java.util.List<Track> entries;
        final Set<Long> existing;
        final int total;
        ScanBatch(java.util.List<Track> entries, Set<Long> existing, int total) {
            this.entries = entries; this.existing = existing; this.total = total;
        }
        boolean contains(Track track) { return existing.contains(audioId(Uri.parse(track.source))); }
        String page(int offset) throws JSONException {
            JSONArray result = new JSONArray();
            for (int i = Math.max(0, offset); i < entries.size() && i - (long)Math.max(0, offset) < 100; i++) {
                Track track = entries.get(i);
                result.put(track.json(false, false).put("existing", contains(track)));
            }
            return result.toString();
        }
    }

    ScanBatch scanMusic(java.util.function.IntConsumer progress) throws IOException {
        if (!hasAudioPermission()) throw new SecurityException();
        Uri audio = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        String[] fields = { MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DISPLAY_NAME };
        java.util.List<Track> found = new java.util.ArrayList<>();
        int total;
        try (Cursor cursor = context.getContentResolver().query(audio, fields, MediaStore.Audio.Media.IS_MUSIC + " != 0", null,
            MediaStore.Audio.Media.DATE_ADDED + " DESC, " + MediaStore.Audio.Media._ID + " DESC")) {
            if (cursor == null) throw new IOException("系统音乐库不可用。");
            total = cursor.getCount();
            int limit = Math.min(total, TRACK_LIMIT), lastPercent = -5;
            while (found.size() < limit && cursor.moveToNext()) {
                long mediaId = cursor.getLong(0);
                String source = ContentUris.withAppendedId(audio, mediaId).toString();
                String id = UUID.nameUUIDFromBytes(source.getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
                String[] metadata=TrackCredits.local(cursor.getString(4),cursor.getString(1),cursor.getString(2),null);
                int duration=(int)Math.min(Integer.MAX_VALUE,Math.max(0L,cursor.getLong(3)));
                found.add(new Track(id,metadata[0],metadata[1],"media",source,duration,cover(id)));
                int percent = found.size() * 100 / limit;
                if (percent - lastPercent >= 5) { progress.accept(percent); lastPercent = percent; }
            }
        }
        refreshScannedMetadata(found);
        return new ScanBatch(found,indexedIds(),total);
    }
    private synchronized void refreshScannedMetadata(java.util.List<Track> rows)throws IOException{
        java.util.Map<Long,Track> scan=new java.util.HashMap<>();for(Track t:rows)scan.put(audioId(Uri.parse(t.source)),t);
        LinkedHashMap<String,Track> next=new LinkedHashMap<>(tracks);boolean updated=false;
        for(Track t:tracks.values())if(t.kind.equals("file")||t.kind.equals("media")){
            Track fresh=scan.get(audioId(Uri.parse(t.source)));if(fresh==null)continue;
            String name=TrackCredits.clean(t.title).isEmpty()||t.title.equals(fresh.artist+" - "+fresh.title)?fresh.title:t.title;
            String who=TrackCredits.clean(t.artist).isEmpty()?fresh.artist:t.artist;
            if(!name.equals(t.title)||!who.equals(t.artist)){next.put(t.id,new Track(t.id,name,who,t.kind,t.source,t.duration,t.cover,t.artwork));updated=true;}
        }
        if(updated){persist(next.values());tracks.putAll(next);}
    }

    private synchronized Set<Long> indexedIds() {
        Set<Long> known = new HashSet<>();
        for (Track t : tracks.values()) if (t.kind.equals("file") || t.kind.equals("media")) known.add(audioId(Uri.parse(t.source)));
        return known;
    }
    synchronized int addScanned(ScanBatch batch, Set<String> selected) throws IOException {
        if (!hasAudioPermission()) throw new SecurityException();
        LinkedHashMap<String, Track> next = new LinkedHashMap<>(tracks);
        Set<Long> known = indexedIds();
        for (Track track : batch.entries) {
            long key = audioId(Uri.parse(track.source));
            if (!selected.contains(track.id) || known.contains(key) || next.containsKey(track.id)) continue;
            if (next.size() >= TRACK_LIMIT) throw new IOException("加入后会超过 2000 首上限，请少选几首重试。");
            next.put(track.id, track);
            known.add(key);
        }
        int added = next.size() - tracks.size();
        if (added > 0) { persist(next.values()); tracks.putAll(next); }
        return added;
    }

    boolean addFile(Uri uri)throws IOException{return addFile(uri,false);}
    boolean addFile(Uri uri,boolean treeGrant)throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("请选择设备中的音频文件。");
        String name = "音频文件";
        try (Cursor cursor = context.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = label(cursor.getString(0), name, 200);
        } catch (RuntimeException ignored) {}
        String type = context.getContentResolver().getType(uri);
        if ((type == null || !type.startsWith("audio/")) && !name.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|aac|flac|wav|ogg|opus|amr|mp4|wma|aiff)$")) {
            throw new IOException("不是受支持的音频文件。");
        }
        String title="",artist="",albumArtist="";
        int duration=0;
        MediaMetadataRetriever metadata = new MediaMetadataRetriever();
        try {
            metadata.setDataSource(context, uri);
            title=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE);
            artist=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST);
            albumArtist=metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST);
            String ms = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
            if (ms != null) duration = Math.max(0, Integer.parseInt(ms));
        } catch (RuntimeException ignored) { /* Keep the filename if tags are unavailable. */ }
        finally { try { metadata.release(); } catch (IOException | RuntimeException ignored) {} }
        try { if(!treeGrant)context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
        catch (SecurityException e) { throw new IOException("无法保留文件授权，请从系统文件选择器选择本地音频。"); }
        String[] normalized=TrackCredits.local(name,title,artist,albumArtist);
        return add("file",uri.toString(),normalized[0],normalized[1],duration);
    }

    static Track networkTrack(String kind, String source, String title, String artist, int duration) {
        String id = UUID.nameUUIDFromBytes((kind + ":" + source).getBytes(StandardCharsets.UTF_8)).toString().replace("-", "");
        return new Track(id, title, artist, kind, source, duration, cover(id));
    }
    synchronized JSONArray rememberNetwork(java.util.List<Track> rows) throws IOException {
        LinkedHashMap<String, Track> next = new LinkedHashMap<>(tracks);
        java.util.Map<String, Track> existing = new java.util.HashMap<>();
        for (Track track : next.values()) if ("url".equals(track.kind) || "audius".equals(track.kind) || PlatformCatalog.valid(track.kind)) existing.put(track.kind + ":" + track.source, track);
        JSONArray result = new JSONArray(); boolean updated=false;
        for (Track track : rows) {
            String key = track.kind + ":" + track.source;
            Track known = existing.get(key);
            if (known == null) {
                if (next.size() >= TRACK_LIMIT) throw new IOException("音乐库已达到 2000 首上限。");
                next.put(track.id, track); existing.put(key, track); known = track;
            } else if ((!track.artwork.isEmpty()&&!track.artwork.equals(known.artwork))||(!track.kind.equals("url")&&!track.artist.equals(known.artist))) {
                known=new Track(known.id,known.title,track.kind.equals("url")?known.artist:track.artist,known.kind,known.source,known.duration,known.cover,track.artwork.isEmpty()?known.artwork:track.artwork);
                next.put(known.id,known);existing.put(key,known);updated=true;
            }
            result.put(known.id);
        }
        if (updated || next.size() != tracks.size()) { persist(next.values()); tracks.putAll(next); }
        return result;
    }
    JSONArray saveUrls(JSONArray rows)throws IOException,JSONException{return saveUrls(rows,100);}
    JSONArray saveUrls(JSONArray rows,int limit) throws IOException, JSONException {
        if (rows.length() < 1 || rows.length() > limit) throw new IOException("单次可以保存 1 到 "+limit+" 条音源。");
        java.util.List<Track> candidates = new java.util.ArrayList<>();
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.getJSONObject(i);
            String url = https(row.optString("url")).normalize().toASCIIString();
            candidates.add(networkTrack("url", url, label(row.optString("title"), "网络音频", 160), label(row.optString("artist"), "自定义音源", 160), 0));
        }
        return rememberNetwork(candidates);
    }

    private static URI https(String value) throws IOException {
        try {
            if (value == null || value.length() > 4096) throw new IllegalArgumentException();
            URI uri = URI.create(value.trim());
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            // Music CDNs still hand out plain http; cleartext is allowed for media, never for API calls.
            if (!"https".equals(scheme) && !"http".equals(scheme)) throw new IllegalArgumentException();
            if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) throw new IllegalArgumentException();
            return uri;
        } catch (IllegalArgumentException e) { throw new IOException("需要有效的音频地址，不能包含账号密码。"); }
    }
    static String label(String value, String fallback, int max) {
        String trimmed = value == null ? "" : value.replaceAll("[\\p{Cc}]", " ").trim();
        return trimmed.isEmpty() ? fallback : trimmed.substring(0, Math.min(max, trimmed.length()));
    }
    private File offline(Track track) { return new File(new File(context.getFilesDir(), "offline"), track.id + ".audio"); }
    File offlineFile(Track track) { return offline(track); }

    long offlineBytes() {
        long total = 0;
        File[] files = new File(context.getFilesDir(), "offline").listFiles();
        if (files != null) for (File file : files) total += file.length();
        return total;
    }
    boolean hasOffline(Track track){return offline(track).isFile()&&offline(track).length()>0||documents.readableDownload(track.id)!=null;}
    private final Object offlineWrites=new Object();
    static final class DownloadCopy {
        final Track track;
        final String location,stamp;
        final long bytes;
        final boolean privateFile;
        DownloadCopy(Track track,String location,String stamp,long bytes,boolean privateFile){
            this.track=track;this.location=location;this.stamp=stamp;this.bytes=bytes;this.privateFile=privateFile;
        }
        boolean same(DownloadCopy next){return next!=null&&track.id.equals(next.track.id)&&DownloadRecords.sameCopy(stamp,next.stamp);}
    }
    private DownloadCopy savedCopy(Track track){
        if(track==null||!DownloadRecords.valid(track.id)||"demo".equals(track.kind)||"script".equals(track.kind))return null;
        File file=offline(track);
        try{
            java.nio.file.attribute.BasicFileAttributes attrs=java.nio.file.Files.readAttributes(file.toPath(),java.nio.file.attribute.BasicFileAttributes.class,java.nio.file.LinkOption.NOFOLLOW_LINKS);
            if(attrs.isRegularFile()&&attrs.size()>0)return new DownloadCopy(track,"听屿应用专用目录",
                "private:"+attrs.fileKey()+":"+attrs.lastModifiedTime()+":"+attrs.size(),attrs.size(),true);
        }catch(IOException|RuntimeException ignored){}
        Uri doc=documents.readableDownload(track.id);
        if(doc==null||documents.isOriginalDownloadTarget(track,doc))return null;
        long[] details=documents.details(doc);
        return new DownloadCopy(track,documents.savedLabel(track.id,doc),"document:"+doc+":"+details[0]+":"+details[1],details[0],false);
    }
    DownloadCopy savedCopy(String id){return DownloadRecords.valid(id)?savedCopy(find(id)):null;}
    java.util.List<DownloadCopy> savedCopies(){
        java.util.Map<String,Track> pool;
        synchronized(this){pool=new LinkedHashMap<>(tracks);for(Track track:recent.values())if(replayReference(track))pool.putIfAbsent(track.id,track);}
        java.util.List<DownloadCopy> result=new java.util.ArrayList<>();
        for(Track track:pool.values()){DownloadCopy file=savedCopy(track);if(file!=null)result.add(file);}return result;
    }
    boolean removeConfirmedCopy(DownloadCopy expected)throws IOException{
        synchronized(offlineWrites){
            if(DownloadTasks.pending(expected.track.id))return false;
            DownloadCopy current=savedCopy(expected.track.id);if(!expected.same(current))return false;
            if(!current.privateFile)return documents.deleteDownload(current.track.id);
            if(!offline(current.track).delete())throw new IOException("无法删除听屿应用专用目录中的副本。");
            return true;
        }
    }
    private boolean commitOffline(Track track,File part,File target,String mime)throws IOException{
        synchronized(offlineWrites){
            if(hasOffline(track))return false;
            if(documents.hasDownloadFolder())documents.saveDownload(track,part,mime);
            else if(!part.renameTo(target))throw new IOException("保存离线副本失败。");
            return true;
        }
    }
    String downloadLocation(Track track){
        File local=offline(track);if(local.isFile()&&local.length()>0)return "听屿应用专用目录";
        Uri doc=documents.readableDownload(track.id);
        return doc==null?"":documents.savedLabel(track.id,doc);
    }

    void bind(MediaPlayer player, Track track) throws IOException {
        File saved=offline(track);
        if(saved.isFile()&&saved.length()>0){player.setDataSource(saved.getAbsolutePath());return;}
        Uri document = documents.saved(track.id);
        if (document != null) {
            AssetFileDescriptor opened;
            try { opened = context.getContentResolver().openAssetFileDescriptor(document, "r"); }
            catch (java.io.FileNotFoundException | SecurityException ignored) { opened = null; }
            if (opened != null) try (AssetFileDescriptor fd = opened) {
                if (fd.getLength() >= 0) player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
                else player.setDataSource(fd.getFileDescriptor());
                return;
            }
        }
        if(PlatformCatalog.isReference(track))throw new IOException("已下载文件不可读，或需要在原平台播放。");
        if (track.kind.equals("file") || track.kind.equals("media")) player.setDataSource(context, Uri.parse(track.source));
        else if (track.kind.equals("url")) {
            // Some CDNs (汽水/抖音 VOD) reject a request with no user agent, which shows up as
            // "player cannot open this source" while the previous track keeps playing.
            java.util.Map<String,String> headers=new java.util.HashMap<>();
            headers.put("User-Agent","LunaOpenSDK/1.0.10");
            headers.put("Accept","*/*");
            try{player.setDataSource(context,android.net.Uri.parse(track.source),headers);}
            catch(RuntimeException e){player.setDataSource(track.source);}
        }
        else if (track.kind.equals("audius")) player.setDataSource(AudiusCatalog.stream(track.source));
        else if (track.kind.equals("script")) player.setDataSource(context,Uri.parse(track.source),java.util.Collections.singletonMap("android-allow-cross-domain-redirect","0"));
        else try (AssetFileDescriptor fd = context.getAssets().openFd("web/" + track.source)) {
            player.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
        }
    }

    void requireDownloadNetwork(boolean wifiOnly)throws IOException{
        if(!wifiOnly)return;
        ConnectivityManager manager=context.getSystemService(ConnectivityManager.class);
        NetworkCapabilities cap=manager==null?null:manager.getNetworkCapabilities(manager.getActiveNetwork());
        if(cap==null||!cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))throw new IOException("已开启仅 Wi-Fi 下载，请连接 Wi-Fi 后重试。");
    }
    boolean cache(String id,boolean wifiOnly)throws IOException{return cache(id,wifiOnly,null);}
    boolean cache(String id,boolean wifiOnly,DownloadTasks.Task task)throws IOException{
        Track track = find(id);
        if (track == null) throw new IOException("找不到这首歌曲。");
        File target = offline(track);
        if (track.kind.equals("audius") || track.kind.equals("script") || PlatformCatalog.isReference(track)) throw new IOException("该音源不支持离线下载。");
        if (track.kind.equals("demo") || hasOffline(track)) return false;
        if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException("无法创建离线目录。");
        if(track.kind.equals("url"))requireDownloadNetwork(wifiOnly);
        File part = File.createTempFile(track.id, ".part", target.getParentFile());
        HttpsURLConnection connection = null;
        try {
            InputStream input;
            String mime = track.kind.equals("url") ? null : context.getContentResolver().getType(Uri.parse(track.source));
            if (track.kind.equals("url")) {
                URI url = https(track.source);
                for (int attempt = 0; ; attempt++) {
                    connection = (HttpsURLConnection) url.toURL().openConnection();
                    connection.setConnectTimeout(10000); connection.setReadTimeout(15000);
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestProperty("Accept-Encoding","identity");
                    int status = connection.getResponseCode();
                    if (status >= 300 && status < 400 && attempt < 3) {
                        String location = connection.getHeaderField("Location");
                        connection.disconnect(); connection = null;
                        if (location == null) throw new IOException("音源重定向无效。");
                        url = https(url.resolve(location).toString());
                        continue;
                    }
                    if (status != 200) throw new IOException("音源返回 HTTP " + status + "。");
                    mime = connection.getContentType();
                    if (mime != null && !mime.startsWith("audio/") && !mime.startsWith("application/octet-stream")) throw new IOException("链接没有返回可下载的音频文件。");
                    if (connection.getContentLengthLong() > FILE_LIMIT) throw new IOException("音频文件超过 96 MB。");
                    input = connection.getInputStream();
                    break;
                }
            } else input = context.getContentResolver().openInputStream(Uri.parse(track.source));
            try (InputStream in = input; FileOutputStream out = new FileOutputStream(part)) {
                DownloadTasks.copy(in,out,connection==null?-1:connection.getContentLengthLong(),FILE_LIMIT,task);
                out.getFD().sync();
            }
            return commitOffline(track,part,target,mime);
        } finally {
            if (connection != null) connection.disconnect();
            if (part.isFile()) part.delete();
        }
    }

    /**
     * Saves an already-resolved media URL (平台/GD/LX). Kept beside cache() rather than folded into it:
     * cache() also handles content:// files and must keep its own error text.
     */
    boolean cacheResolved(String id,String url,String headersJson,boolean wifiOnly,DownloadTasks.Task task)throws IOException{
        Track track=find(id);
        if(track==null)throw new IOException("找不到这首歌曲。");
        if(hasOffline(track))return false;
        File target=offline(track);
        if(!target.getParentFile().isDirectory()&&!target.getParentFile().mkdirs())throw new IOException("无法创建离线目录。");
        requireDownloadNetwork(wifiOnly);
        File part=File.createTempFile(track.id,".part",target.getParentFile());
        java.net.HttpURLConnection connection=null;
        try{
            connection=(java.net.HttpURLConnection)https(url).toURL().openConnection();
            connection.setConnectTimeout(10000);connection.setReadTimeout(20000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept-Encoding","identity");
            if(headersJson!=null&&!headersJson.isEmpty())try{
                org.json.JSONObject sent=new org.json.JSONObject(headersJson);
                for(java.util.Iterator<String> keys=sent.keys();keys.hasNext();){
                    String name=keys.next();
                    if(!name.toLowerCase(Locale.ROOT).matches("user-agent|referer|origin"))continue;
                    String value=sent.optString(name,"");
                    if(!value.isEmpty()&&value.length()<=512)connection.setRequestProperty(name,value);
                }
            }catch(JSONException ignored){}
            int status=connection.getResponseCode();
            long expected=DownloadTasks.expectedLength(status,connection.getContentLengthLong(),connection.getHeaderField("Content-Range"));
            String mime=connection.getContentType();
            if(mime!=null&&!mime.startsWith("audio/")&&!mime.startsWith("video/")&&!mime.startsWith("application/octet-stream"))throw new IOException("链接没有返回可保存的音频。");
            try(InputStream in=connection.getInputStream();FileOutputStream out=new FileOutputStream(part)){
                DownloadTasks.copy(in,out,expected,FILE_LIMIT,task);
                out.getFD().sync();
            }
            if((Qmc2.looksEncryptedUrl(url)||QishuiPlayback.keyFor(url)!=null)&&!PlaybackCache.decryptIfNeeded(part,url))throw new IOException("音源未提供可离线播放的文件。");
            return commitOffline(track,part,target,mime);
        }finally{
            if(connection!=null)connection.disconnect();
            if(part.isFile())part.delete();
        }
    }

    boolean removeCache(String id) throws IOException {
        synchronized(offlineWrites){
            if(DownloadTasks.pending(id))return false;
            DownloadCopy copy=savedCopy(id);return copy!=null&&removeConfirmedCopy(copy);
        }
    }
}
