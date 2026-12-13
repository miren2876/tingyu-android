package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** Owns user collections and UI preferences, not audio, accounts or plugin credentials. */
final class LibraryStateStore {
    private static final int MAX_BYTES=16*1024*1024;
    private static final int MAX_LISTS=150, MAX_TRACKS=2000;
    private static final Pattern ID=Pattern.compile("[a-z0-9-]{1,48}");
    private static final String[] SETTINGS={"wifiOnly","showTranslation","lyricAuto","dailySource","discoverSource","roamSources"};
    private static LibraryStateStore shared;
    private final Path file, staging;
    private String state, snapshot;

    static synchronized LibraryStateStore get(File directory){
        if(shared==null)shared=new LibraryStateStore(directory);
        return shared;
    }

    LibraryStateStore(File directory) {
        file=directory.toPath().resolve("library-state-v1.json");
        staging=file.resolveSibling("library-state-v1.new");
    }

    synchronized String read() throws IOException,JSONException {
        if(state!=null)return state;
        try {
            if(Files.size(file)>MAX_BYTES)throw new IOException("Library state exceeds capacity");
            byte[] bytes=Files.readAllBytes(file);
            String raw=new String(bytes,StandardCharsets.UTF_8);
            snapshot=backupPayload(parse(raw)).toString();
            return state=raw;
        } catch(NoSuchFileException missing) {
            return "";
        }
    }

    synchronized String snapshot() throws IOException,JSONException {
        return read().isEmpty()?"":snapshot;
    }

    synchronized boolean replace(String expected,String next) throws IOException,JSONException {
        if(expected==null||next==null||next.length()>MAX_BYTES||!read().equals(expected))return false;
        if(expected.equals(next))return true;
        JSONObject incoming=parse(next),previous=expected.isEmpty()?null:parse(expected);
        if(!keepsLocalField(previous,incoming,TrackSourceGroups.FIELD)||!keepsLocalField(previous,incoming,DownloadRecords.FIELD))return false;
        write(next,incoming);
        return true;
    }

    synchronized boolean initializeLegacy(LegacyLocalReader.Result found)throws IOException,JSONException{
        if(!read().isEmpty())return false;
        if(found.library==null||found.backup==null)throw new IOException("旧曲库或备份范围未能读取。");
        JSONObject legacy=found.library.missing?new JSONObject():object(found.library.text),next=new JSONObject();
        copyLegacy(legacy,next,JSONArray.class,"liked","playlists","hiddenLocal","recent","roamSources","searchHistory");
        copyLegacy(legacy,next,JSONObject.class,"lyrics","translations","manual","platformLists","platformPlaylistOwners");
        copyLegacy(legacy,next,Boolean.class,"saved","wifiOnly","showTranslation","lyricAuto");
        copyLegacy(legacy,next,String.class,"dailySource","discoverSource","qqPlaylistOwner");
        if(!next.has("liked"))next.put("liked",new JSONArray());
        if(!next.has("playlists"))next.put("playlists",new JSONArray());
        JSONArray lists=next.getJSONArray("playlists");
        for(int i=0;i<lists.length();i++){
            JSONObject row=lists.getJSONObject(i);
            if(!id(row.opt("id"))||!(row.opt("title") instanceof String)||row.getString("title").trim().isEmpty())
                throw new JSONException("旧歌单记录无法识别。");
            if(!row.has("tracks"))row.put("tracks",new JSONArray());else row.getJSONArray("tracks");
        }
        int mask=legacy.optInt("localBackupMask",1);
        if(!found.backup.missing){
            String value=found.backup.text.trim();
            if(!value.matches("(?:[1-9]|1[0-5])"))throw new IOException("旧备份范围无法识别。");
            mask=Integer.parseInt(value);
        }
        next.put("localBackupMask",mask>=1&&mask<=15?mask:1);
        write(next.toString(),next);return true;
    }
    private static void copyLegacy(JSONObject from,JSONObject to,Class<?> type,String... keys)throws JSONException{
        for(String key:keys)if(from.has(key)){
            Object value=from.opt(key);
            if(!type.isInstance(value))throw new JSONException("旧曲库字段无法识别。");
            to.put(key,value);
        }
    }
    private static boolean keepsLocalField(JSONObject previous,JSONObject next,String field){
        Object old=previous==null?null:previous.opt(field),replacement=next.opt(field);
        return old==null?replacement==null:old instanceof JSONArray&&replacement instanceof JSONArray&&old.toString().equals(replacement.toString());
    }
    synchronized Set<String> clearedDownloads()throws IOException,JSONException{
        String raw=read();if(raw.isEmpty())return null;
        JSONObject app=parse(raw);return app.has(DownloadRecords.FIELD)?DownloadRecords.parse(app.getJSONArray(DownloadRecords.FIELD).toString()):null;
    }
    synchronized boolean seedClearedDownloads(String legacy)throws IOException,JSONException{
        if(clearedDownloads()!=null)return false;
        String current=read();if(current.isEmpty())throw new IOException("曲库尚未完成旧数据交接。");
        JSONObject app=parse(current);app.put(DownloadRecords.FIELD,new JSONArray(DownloadRecords.parse(legacy)));write(app.toString(),app);return true;
    }
    synchronized int clearDownloadRecords(java.util.Collection<String> confirmed,java.util.Collection<String> known)throws IOException,JSONException{
        Set<String> hidden=clearedDownloads();if(hidden==null)throw new IOException("旧下载记录尚未迁入，原文件仍保留。");
        int before=hidden.size();hidden.addAll(DownloadRecords.eligible(confirmed,known));
        if(hidden.size()>DownloadRecords.LIMIT)throw new IOException("隐藏的下载记录已达到上限。");
        if(hidden.size()!=before)writeClearedDownloads(hidden);return hidden.size()-before;
    }
    synchronized boolean revealDownload(String id)throws IOException,JSONException{
        Set<String> hidden=clearedDownloads();if(hidden==null||!hidden.remove(id))return false;
        writeClearedDownloads(hidden);return true;
    }
    private void writeClearedDownloads(Set<String> hidden)throws IOException,JSONException{
        JSONObject app=parse(read());app.put(DownloadRecords.FIELD,new JSONArray(hidden));write(app.toString(),app);
    }

    synchronized JSONArray sourceGroups() throws IOException,JSONException {
        String raw=read();if(raw.isEmpty())return null;
        JSONObject current=parse(raw);if(!current.has(TrackSourceGroups.FIELD))return null;
        return TrackSourceGroups.parse(current.getJSONArray(TrackSourceGroups.FIELD).toString());
    }
    synchronized boolean seedSourceGroups(String legacy)throws IOException,JSONException{
        if(sourceGroups()!=null)return false;
        String old=read();if(old.isEmpty())throw new IOException("曲库尚未完成旧数据交接。");
        JSONObject app=parse(old);app.put(TrackSourceGroups.FIELD,TrackSourceGroups.parse(legacy));write(app.toString(),app);return true;
    }
    synchronized void saveSourceGroups(String expected,JSONArray next)throws IOException,JSONException{
        JSONArray current=sourceGroups();if(current==null||!current.toString().equals(expected))throw new IOException("音源关联已变更，请重新打开。");
        JSONObject app=parse(read());app.put(TrackSourceGroups.FIELD,TrackSourceGroups.parse(next.toString()));write(app.toString(),app);
    }

    synchronized JSONArray accountPlaylists(String platform,String owner)throws IOException,JSONException{
        String raw=read();return raw.isEmpty()?null:AccountPlaylists.cached(parse(raw),platform,owner);
    }
    synchronized boolean saveAccountPlaylists(String platform,String owner,JSONArray rows,java.util.function.BooleanSupplier permitted)throws IOException,JSONException{
        if(!permitted.getAsBoolean())return false;
        JSONObject app=parse(read());AccountPlaylists.put(app,platform,owner,rows);
        if(!permitted.getAsBoolean())return false;
        write(app.toString(),app);return true;
    }
    synchronized boolean wifiOnly()throws IOException,JSONException{
        String raw=read();return raw.isEmpty()||parse(raw).optBoolean("wifiOnly",true);
    }
    synchronized void setWifiOnly(boolean value)throws IOException,JSONException{
        JSONObject app=parse(read());if(app.optBoolean("wifiOnly",true)==value)return;
        app.put("wifiOnly",value);write(app.toString(),app);
    }
    synchronized int lyricCount()throws IOException,JSONException{
        String raw=read();if(raw.isEmpty())return 0;
        JSONObject lyrics=parse(raw).optJSONObject("lyrics");return lyrics==null?0:lyrics.length();
    }
    static final class LyricCleanup {
        private final String expected;
        private final Set<String> remove;
        private LyricCleanup(String expected,Set<String> remove){this.expected=expected;this.remove=remove;}
        int count(){return remove.size();}
    }
    synchronized LyricCleanup previewLyricCleanup(Set<String> playingAndHistory)throws IOException,JSONException{
        String raw=read();JSONObject app=parse(raw);
        Set<String> keep=new LinkedHashSet<>(playingAndHistory),remove=new LinkedHashSet<>();
        addIds(keep,app.optJSONArray("liked"),Integer.MAX_VALUE);addIds(keep,app.optJSONArray("recent"),Integer.MAX_VALUE);
        for(String field:new String[]{"lyrics","translations"}){
            JSONObject rows=app.optJSONObject(field);if(rows!=null)rows.keys().forEachRemaining(id->{if(!keep.contains(id))remove.add(id);});
        }
        return new LyricCleanup(raw,remove);
    }
    synchronized int cleanLyrics(LyricCleanup approved,Set<String> playingAndHistory)throws IOException,JSONException{
        if(approved==null||!approved.expected.equals(read())||!java.util.Collections.disjoint(approved.remove,playingAndHistory))
            throw new IOException("歌词或播放状态已变化，请重新确认清理范围。");
        if(approved.remove.isEmpty())return 0;
        JSONObject app=parse(approved.expected);
        for(String field:new String[]{"lyrics","translations"}){
            JSONObject rows=app.optJSONObject(field);if(rows!=null)for(String id:approved.remove)rows.remove(id);
        }
        write(app.toString(),app);return approved.count();
    }

    static final class LyricState {
        final String text,translation;
        final boolean showTranslation,automatic;
        LyricState(String text,String translation,boolean showTranslation,boolean automatic){
            this.text=text;this.translation=translation;this.showTranslation=showTranslation;this.automatic=automatic;
        }
    }
    synchronized LyricState lyrics(String track) throws IOException,JSONException {
        return lyricState(parse(read()),track);
    }
    private static LyricState lyricState(JSONObject app,String track){
        JSONObject raw=app.optJSONObject("lyrics"),translated=app.optJSONObject("translations");
        return new LyricState(lyricText(raw,track),lyricText(translated,track),app.optBoolean("showTranslation",true),app.optBoolean("lyricAuto",false));
    }
    synchronized LyricState saveLyrics(String track,String text,String translation,boolean onlyIfAbsent) throws IOException,JSONException {
        if(!id(track)||text==null||text.trim().isEmpty())throw new IOException("没有可保存的歌词。");
        JSONObject app=parse(read());
        if(onlyIfAbsent&&!lyricText(app.optJSONObject("lyrics"),track).isEmpty())return lyricState(app,track);
        app.put("lyrics",updateLyricMap(app.optJSONObject("lyrics"),track,text));
        app.put("translations",updateLyricMap(app.optJSONObject("translations"),track,translation));
        write(app.toString(),app);return lyricState(app,track);
    }
    synchronized LyricState lyricPreference(String track,boolean automatic,boolean enabled) throws IOException,JSONException {
        JSONObject app=parse(read());app.put(automatic?"lyricAuto":"showTranslation",enabled);
        write(app.toString(),app);return lyricState(app,track);
    }
    private static String lyricText(JSONObject items,String id){
        Object raw=items==null?null:items.opt(id);
        return raw instanceof String?(String)raw:"";
    }
    private static String boundedLyric(String value){
        if(value==null)return "";int end=Math.min(90000,value.length());
        if(end<value.length()&&Character.isHighSurrogate(value.charAt(end-1)))end--;
        return value.substring(0,end);
    }
    private static JSONObject updateLyricMap(JSONObject previous,String id,String incoming) throws JSONException {
        String text=boundedLyric(incoming);java.util.List<String> keys=new java.util.ArrayList<>();
        if(previous!=null)previous.keys().forEachRemaining(key->{if(!id.equals(key))keys.add(key);});
        int chars=text.length(),count=text.isEmpty()?0:1;
        java.util.LinkedList<String> keep=new java.util.LinkedList<>();
        for(int i=keys.size()-1;i>=0&&count<120;i--){
            String key=keys.get(i),value=lyricText(previous,key);
            if(!id(key)||value.isEmpty()||value.length()>2000000-chars)continue;
            keep.addFirst(key);count++;chars+=value.length();
        }
        JSONObject result=new JSONObject();for(String key:keep)result.put(key,previous.opt(key));
        if(!text.isEmpty())result.put(id,text);return result;
    }

    synchronized int localBackupMask() throws IOException,JSONException {
        String raw=read();
        if(raw.isEmpty())return 1;
        int mask=parse(raw).optInt("localBackupMask",1);
        return mask>=1&&mask<=15?mask:1;
    }

    synchronized void saveLocalBackupMask(int mask) throws IOException,JSONException {
        if(mask<1||mask>15)throw new IOException("至少选择一类备份内容。");
        JSONObject app=parse(read());
        app.put("localBackupMask",mask);
        write(app.toString(),app);
    }

    synchronized void importPlaylists(JSONObject chosen) throws IOException,JSONException {
        JSONObject app=parse(read());
        if(app.getJSONArray("playlists").length()+chosen.getJSONArray("playlists").length()>MAX_LISTS)
            throw new IOException("歌单将超过 150 个上限，请少选几个。");
        JSONObject next=mergeRestore(app,new JSONObject().put("library",chosen));
        write(next.toString(),next);
    }

    synchronized void applyRestore(JSONObject restored) throws IOException,JSONException {
        String raw=read();
        if(raw.isEmpty())throw new IOException("Local library has not migrated");
        if(!restored.has("library")&&!restored.has("settings"))return;
        JSONObject next=mergeRestore(parse(raw),restored);
        write(next.toString(),next);
    }

    synchronized void setRecommendationSource(boolean daily,String selected) throws IOException,JSONException {
        if(!"local".equals(selected)&&!RecommendationFeed.PROVIDERS.contains(selected))throw new IOException("不支持这个推荐来源。");
        JSONObject app=parse(read());app.put(daily?"dailySource":"discoverSource",selected);write(app.toString(),app);
    }

    synchronized void setRoamSources(java.util.List<String> selected) throws IOException,JSONException {
        Set<String> unique=new LinkedHashSet<>(selected);
        if(unique.size()<2||!RecommendationFeed.PROVIDERS.containsAll(unique))throw new IOException("请至少选择两个有效的漫游来源。");
        JSONObject app=parse(read());app.put("roamSources",new JSONArray(unique));write(app.toString(),app);
    }

    synchronized java.util.List<String> updateSearchHistory(String word,boolean remove) throws IOException,JSONException {
        if(word==null||word.length()>100)throw new IOException("搜索记录无效。");
        word=word.trim();
        JSONObject app=parse(read());JSONArray raw=app.optJSONArray("searchHistory");
        Set<String> ordered=new LinkedHashSet<>();
        if(!remove&&!word.isEmpty())ordered.add(word);
        for(int i=0;raw!=null&&i<raw.length()&&ordered.size()<12;i++){
            String value=raw.optString(i).trim();
            if(!value.isEmpty()&&value.length()<=100&&(!remove||!word.isEmpty()&&!word.equals(value)))ordered.add(value);
        }
        app.put("searchHistory",new JSONArray(ordered));write(app.toString(),app);
        return new java.util.ArrayList<>(ordered);
    }

    static JSONObject findPlaylist(JSONObject app,String key){
        JSONArray lists=app.optJSONArray("playlists");
        for(int i=0;lists!=null&&i<lists.length();i++){
            JSONObject row=lists.optJSONObject(i);
            if(row!=null&&key.equals(row.optString("id")))return row;
        }
        return null;
    }

    synchronized boolean isLiked(String track) throws IOException,JSONException {
        if(!id(track))return false;
        JSONArray liked=parse(read()).getJSONArray("liked");
        for(int i=0;i<liked.length();i++)if(track.equals(liked.opt(i)))return true;
        return false;
    }
    synchronized int changeTracks(String key,java.util.Collection<String> ids,boolean add) throws IOException,JSONException {
        JSONObject app=parse(read());
        JSONObject owner=app;
        String field;
        if("likes".equals(key))field="liked";
        else if("local".equals(key)&&!add){field="hiddenLocal";add=true;}
        else {
            owner=findPlaylist(app,key);
            if(owner==null)throw new IOException("所选歌单已不存在，请重新选择。");
            field="tracks";
        }
        Set<String> next=new LinkedHashSet<>();
        addIds(next,owner.optJSONArray(field),Integer.MAX_VALUE);
        int before=next.size();
        for(String track:ids)if(id(track)){if(add)next.add(track);else next.remove(track);}
        if(next.size()>MAX_TRACKS&&next.size()>before)throw new IOException("歌单已达到 2000 首上限。");
        if(next.size()!=before){owner.put(field,new JSONArray(next));write(app.toString(),app);}
        return Math.abs(next.size()-before);
    }

    synchronized void checkImportTarget(String key) throws IOException,JSONException {
        JSONObject app=parse(read());
        if(key.isEmpty()&&app.getJSONArray("playlists").length()>=MAX_LISTS)throw new IOException("歌单已达上限，可追加到已有歌单。");
        if(!key.isEmpty()&&!"likes".equals(key)&&findPlaylist(app,key)==null)throw new IOException("所选歌单已不存在，请重新选择。");
    }

    synchronized String createPlaylist(String title,java.util.Collection<String> ids) throws IOException,JSONException {
        String name=title==null?"":title.trim();
        if(name.isEmpty()||name.length()>32)throw new IOException("请输入不超过 32 字的歌单名称。");
        JSONObject app=parse(read());JSONArray lists=app.getJSONArray("playlists");
        if(lists.length()>=MAX_LISTS)throw new IOException("歌单已达上限，可追加到已有歌单。");
        Set<String> tracks=new LinkedHashSet<>();
        for(String song:ids)if(id(song))tracks.add(song);
        if(tracks.size()>MAX_TRACKS)throw new IOException("歌单超出 2000 首上限。");
        String key=java.util.UUID.randomUUID().toString().replace("-","");
        lists.put(new JSONObject().put("id",key).put("title",name).put("tracks",new JSONArray(tracks)));
        write(app.toString(),app);return key;
    }

    synchronized boolean renamePlaylist(String key,String title) throws IOException,JSONException {
        String name=title==null?"":title.trim();
        if(!id(key)||name.isEmpty()||name.length()>32)throw new IOException("请输入不超过 32 字的歌单名称。");
        JSONObject app=parse(read()),row=findPlaylist(app,key);
        if(row==null)throw new IOException("歌单已不存在，请刷新后重试。");
        row.put("title",name);write(app.toString(),app);return true;
    }
    synchronized boolean deletePlaylist(String key) throws IOException,JSONException {
        if(!id(key))throw new IOException("歌单无效。");
        JSONObject app=parse(read());JSONArray lists=app.getJSONArray("playlists");JSONArray next=new JSONArray();
        boolean removed=false;
        for(int i=0;i<lists.length();i++){JSONObject row=lists.optJSONObject(i);if(row==null)continue;if(key.equals(row.optString("id"))){removed=true;continue;}next.put(row);}
        if(!removed)throw new IOException("歌单已不存在，请刷新后重试。");
        app.put("playlists",next);write(app.toString(),app);return true;
    }
    synchronized void restoreHiddenTracks() throws IOException,JSONException {
        JSONObject app=parse(read());app.put("hiddenLocal",new JSONArray());write(app.toString(),app);
    }

    synchronized void saveTrackOrder(String key,java.util.List<String> tracks,String expected) throws IOException,JSONException {
        String raw=read();
        if(!raw.equals(expected))throw new IOException("歌单已更新，请重新排序。");
        if(!id(key)||tracks.size()>MAX_TRACKS||new LinkedHashSet<>(tracks).size()!=tracks.size())throw new IOException("歌曲顺序无效。");
        for(String track:tracks)if(!id(track))throw new IOException("曲目已不存在。");
        JSONObject app=parse(raw),manual=app.optJSONObject("manual");
        if(manual==null){manual=new JSONObject();app.put("manual",manual);}
        manual.put(key,new JSONArray(tracks));write(app.toString(),app);
    }

    private void write(String raw,JSONObject parsed) throws IOException,JSONException {
        byte[] bytes=raw.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>MAX_BYTES)throw new IOException("Library state exceeds capacity");
        String payload=backupPayload(parsed).toString();
        try(FileOutputStream out=new FileOutputStream(staging.toFile())){
            out.write(bytes);
            out.getFD().sync();
        }
        // Same private directory: do not fall back to a non-atomic overwrite.
        Files.move(staging,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        state=raw;
        snapshot=payload;
    }

    private static JSONObject object(String raw) throws JSONException {
        JSONTokener tokener=new JSONTokener(raw);
        Object value=tokener.nextValue();
        if(!(value instanceof JSONObject)||tokener.nextClean()!='\0')throw new JSONException("Bad library state");
        return (JSONObject)value;
    }
    private static JSONObject parse(String raw) throws JSONException {
        JSONObject app=object(raw);
        app.getJSONArray("liked");
        app.getJSONArray("playlists");
        return app;
    }

    static JSONObject backupPayload(JSONObject app) throws JSONException {
        JSONArray liked=app.getJSONArray("liked"), lists=app.getJSONArray("playlists");
        Set<String> ids=new LinkedHashSet<>();
        addIds(ids,liked,MAX_TRACKS);
        for(int i=0;i<lists.length()&&ids.size()<MAX_TRACKS;i++) {
            JSONObject list=lists.optJSONObject(i);
            if(list!=null)addIds(ids,list.optJSONArray("tracks"),MAX_TRACKS);
        }
        JSONObject settings=new JSONObject();
        copySettings(app,settings);
        JSONObject library=new JSONObject().put("liked",liked).put("playlists",lists);
        return new JSONObject().put("library",library).put("ids",new JSONArray(ids)).put("settings",settings)
            .put("saved",app.optBoolean("saved",false))
            .put("recent",app.optJSONArray("recent")!=null?app.getJSONArray("recent"):new JSONArray());
    }

    static JSONObject mergeRestore(JSONObject app,JSONObject restored) throws JSONException {
        if(restored.has("library")) {
            JSONObject incoming=restored.getJSONObject("library");
            Set<String> likes=new LinkedHashSet<>();
            addIds(likes,app.getJSONArray("liked"),Integer.MAX_VALUE);
            addIds(likes,incoming.optJSONArray("liked"),Integer.MAX_VALUE);
            JSONArray lists=app.getJSONArray("playlists"), additions=incoming.optJSONArray("playlists");
            java.util.Map<String,JSONObject> byId=new java.util.LinkedHashMap<>();
            for(int i=0;i<lists.length();i++) {
                JSONObject list=lists.getJSONObject(i);
                byId.put(list.getString("id"),list);
            }
            for(int i=0;additions!=null&&i<Math.min(additions.length(),MAX_LISTS);i++) {
                JSONObject list=additions.optJSONObject(i);
                if(list==null||!id(list.opt("id")))continue;
                String key=list.getString("id");
                Object label=list.opt("title");
                String title=label instanceof String?((String)label).trim():"";
                JSONArray tracks=list.optJSONArray("tracks");
                if(title.isEmpty()||tracks==null)continue;
                JSONObject old=byId.get(key);
                if(old==null&&byId.size()>=MAX_LISTS)continue;
                Set<String> merged=new LinkedHashSet<>();
                if(old!=null)addIds(merged,old.optJSONArray("tracks"),Integer.MAX_VALUE);
                addIds(merged,tracks,MAX_TRACKS);
                if(old==null)byId.put(key,new JSONObject().put("id",key).put("title",title.substring(0,Math.min(32,title.length()))).put("tracks",new JSONArray(merged)));
                else old.put("tracks",new JSONArray(merged));
            }
            app.put("liked",new JSONArray(likes)).put("playlists",new JSONArray(byId.values()));
        }
        if(restored.has("settings"))copySettings(restored.getJSONObject("settings"),app);
        return app;
    }

    private static void copySettings(JSONObject from,JSONObject to) throws JSONException {
        for(String key:SETTINGS) {
            Object value=from.opt(key);
            if(value instanceof Boolean&&("wifiOnly".equals(key)||"showTranslation".equals(key)||"lyricAuto".equals(key)))to.put(key,value);
            else if(("dailySource".equals(key)||"discoverSource".equals(key))&&source(value,true))to.put(key,value);
            else if("roamSources".equals(key)&&value instanceof JSONArray) {
                JSONArray rows=(JSONArray)value;
                Set<String> valid=new LinkedHashSet<>();
                for(int i=0;i<rows.length();i++)if(source(rows.opt(i),false))valid.add(rows.getString(i));
                if(valid.size()>=2)to.put(key,new JSONArray(valid));
            }
        }
    }

    private static boolean source(Object v,boolean local) {
        return v instanceof String&&((local&&"local".equals(v))||"netease".equals(v)||"qq".equals(v)||"kuwo".equals(v)||"kugou".equals(v)||"qishui".equals(v));
    }
    private static void addIds(Set<String> target,JSONArray rows,int limit) {
        for(int i=0;rows!=null&&i<rows.length()&&target.size()<limit;i++)if(id(rows.opt(i)))target.add(rows.optString(i));
    }
    private static boolean id(Object value) { return value instanceof String&&ID.matcher((String)value).matches(); }
}
