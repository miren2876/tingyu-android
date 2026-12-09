package app.tingyu.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final String HOST = "tingyu.app.invalid";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final int AUDIO = 11, COLLECTION = 12, LYRICS = 13, EXPORT = 14, SOURCE = 15, DOWNLOAD_FOLDER = 16, LYRIC_FOLDER = 17, SCAN_AUDIO = 20;
    private volatile Library.ScanBatch scanBatch;
    private static final int TEXT_LIMIT = 512 * 1024;
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private static final ExecutorService ONLINE = Executors.newFixedThreadPool(3);
    private final java.util.LinkedHashMap<String, Library.Track> onlineCandidates = new java.util.LinkedHashMap<>();
    private WebView web;
    private Library library;
    private ArtworkCache artwork;
    private SourcePlugins sources;
    private final java.util.function.BiConsumer<String,String> sourceEvents = this::send;
    private PlatformAccounts accounts;
    private String lyricTrack = "", exportText, replaceScriptId="";
    private boolean pickerBusy, scanBusy;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        library = Library.get(this);
        artwork = ArtworkCache.get(this);
        try {
            String ver; try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { ver = "?"; }
            Diagnostics.log("boot", "启动自检 版本=" + ver + " 缓存上限=" + PlaybackCache.get(this).limitMb() + "MB");
        } catch (RuntimeException ignored) {}
        // 播放状态变化时推给页面：省掉前端 400ms 一次的跨桥轮询。
        PlaybackService.onChanged = () -> runOnUiThread(() -> {
            String snap = PlaybackService.stateText();
            if (snap != null && !isFinishing()) send("player", snap);
        });
        sources = SourcePlugins.get(this);
        sources.listen(sourceEvents);
        accounts = new PlatformAccounts(this,this::send);
        web = new WebView(this);
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);
        web.setBackgroundColor(0xfff4f5f7);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                return !request.isForMainFrame() || !local(request.getUrl()) || !"/index.html".equals(request.getUrl().getPath());
            }
            @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String path = uri.getPath();
                if (!local(uri) || !"GET".equals(request.getMethod()) || path == null || path.contains("..")
                    || !path.matches("/[a-zA-Z0-9_./-]+")) return denied();
                if (path.startsWith("/sandbox/")) return denied();
                if (path.matches("/cover/[a-z0-9-]{1,48}/[0-9a-f]{1,8}\\.jpg")) {
                    String id=path.split("/")[2];
                    Library.Track track=library.find(id), candidate;
                    synchronized (onlineCandidates) { candidate=onlineCandidates.get(id); }
                    if (candidate!=null && (track==null || track.artwork.isEmpty())) track=candidate;
                    if (track==null) track=sources.artwork(id);
                    if (track==null) { try { return artwork.responseById(id); } catch (IOException e) { return denied(); } }
                    try { return artwork.response(track); } catch(IOException e) { return denied(); }
                }
                if ("/cover/pl".equals(path)) {
                    try { return artwork.responseUrl(uri.getQueryParameter("u")); } catch(IOException e) { return denied(); }
                }
                String ext = path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
                String mime;
                switch (ext) {
                    case "html": if (!"/index.html".equals(path)) return denied(); mime = "text/html"; break;
                    case "js": mime = "application/javascript"; break;
                    case "css": mime = "text/css"; break;
                    case "svg": mime = "image/svg+xml"; break;
                    case "jpg": mime = "image/jpeg"; break;
                    case "png": mime = "image/png"; break;
                    case "wav": mime = "audio/wav"; break;
                    default: return denied();
                }
                try {
                    return new WebResourceResponse(mime, mime.startsWith("image/") || mime.startsWith("audio/") ? null : "UTF-8",
                        200, "OK", Collections.singletonMap("X-Content-Type-Options", "nosniff"), getAssets().open("web" + path));
                } catch (IOException e) { return denied(); }
            }
        });
        web.addJavascriptInterface(new NativeBridge(), "TingyuNative");
        setContentView(web);
        if (state != null) {
            lyricTrack = state.getString("lyricTrack", ""); exportText = state.getString("exportText");
            pickerBusy = state.getBoolean("pickerBusy"); replaceScriptId=state.getString("replaceScriptId","");
            if (web.restoreState(state) != null) return;
        }
        web.loadUrl(HOME);
    }

    private static boolean local(Uri uri) {
        return "https".equals(uri.getScheme()) && HOST.equals(uri.getHost()) && uri.getPort() == -1 && uri.getUserInfo() == null;
    }
    private static WebResourceResponse denied() {
        return new WebResourceResponse("text/plain", "UTF-8", 403, "Forbidden", Collections.emptyMap(), new ByteArrayInputStream(new byte[0]));
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("lyricTrack", lyricTrack); state.putString("exportText", exportText); state.putBoolean("pickerBusy", pickerBusy); state.putString("replaceScriptId",replaceScriptId);
        web.saveState(state);
    }
    @Override public void onBackPressed() {
        if (web == null) { super.onBackPressed(); return; }
        web.evaluateJavascript("Boolean(window.tingyuBack && window.tingyuBack())", value -> {
            if (!"true".equals(value) && !isFinishing()) super.onBackPressed();
        });
    }
    @Override protected void onDestroy() {
        // The source instance is shared with the playback service; only this window's event sink goes away.
        if (sources != null) sources.unlisten(sourceEvents);
        if (accounts!=null) accounts.close();
        if (web != null) { web.removeJavascriptInterface("TingyuNative"); web.destroy(); web = null; }
        super.onDestroy();
    }

    private void send(String name, String value) {
        runOnUiThread(() -> {
            if (web != null && !isFinishing()) {
                String url = web.getUrl();
                if (url != null && local(Uri.parse(url))) web.evaluateJavascript("window.tingyuEvent && window.tingyuEvent(" +
                    JSONObject.quote(name) + "," + JSONObject.quote(value == null ? "" : value) + ")", null);
            }
        });
    }
    private void toast(String message) {
        runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); });
    }
    private void launchPicker(int request, String name) {
        if (pickerBusy) return;
        boolean folder = request == DOWNLOAD_FOLDER || request == LYRIC_FOLDER;
        Intent i = new Intent(folder ? Intent.ACTION_OPEN_DOCUMENT_TREE : request == EXPORT ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        if (folder) i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            | (request == DOWNLOAD_FOLDER ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0));
        else {
            i.addCategory(Intent.CATEGORY_OPENABLE);
            if (request == AUDIO) i.setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            else if (request == EXPORT) i.setType("application/json").putExtra(Intent.EXTRA_TITLE, name);
            else i.setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        try { pickerBusy = true; startActivityForResult(i, request); }
        catch (RuntimeException e) {
            pickerBusy = false; exportText = null;
            if (request == LYRIC_FOLDER) send("lyrics-error", "设备未能打开歌词文件夹选择器。");
            else toast("设备无法打开系统文件选择器。");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request < AUDIO || request > LYRIC_FOLDER) return;
        pickerBusy = false;
        final String payload = exportText, track = lyricTrack, replace = replaceScriptId;
        if (request == SOURCE) replaceScriptId="";
        if (request == EXPORT) exportText = null;
        if (result != RESULT_OK || data == null) {
            if (request == LYRIC_FOLDER) send("lyrics-error", "已取消选择歌词文件夹。");
            return;
        }
        Uri uri = data.getData();
        if (request == DOWNLOAD_FOLDER || request == LYRIC_FOLDER) {
            if (uri == null) { if (request == LYRIC_FOLDER) send("lyrics-error", "没有选中歌词文件夹。"); return; }
            FILES.execute(() -> {
                try {
                    library.documents.selectFolder(uri, data.getFlags(), request == DOWNLOAD_FOLDER);
                    if (request == DOWNLOAD_FOLDER) send("download-dir", library.documents.downloadLabel());
                    else lookupLyrics(track, false);
                } catch (IOException | RuntimeException e) {
                    if (request == LYRIC_FOLDER) send("lyrics-error", "无法读取所选歌词文件夹，请重新选择。");
                    else toast("无法使用所选下载目录，请选择可写文件夹。");
                }
            });
        } else if (request == AUDIO) {
            ArrayList<Uri> files = new ArrayList<>();
            ClipData clip = data.getClipData();
            if (clip != null) for (int i = 0; i < Math.min(clip.getItemCount(), 64); i++) files.add(clip.getItemAt(i).getUri());
            else if (uri != null) files.add(uri);
            FILES.execute(() -> {
                int added = 0, failed = 0;
                for (Uri file : files) try { if (library.addFile(file)) added++; }
                catch (IOException | RuntimeException e) { failed++; }
                send("library", "");
                toast("导入 " + added + " 首" + (failed > 0 ? "，" + failed + " 个无法读取" : added == 0 ? "，所选歌曲已在音乐库" : ""));
            });
        } else if (uri != null && "content".equals(uri.getScheme())) {
            FILES.execute(() -> {
                try {
                    if (request == EXPORT) {
                        if (payload == null) return;
                        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                            if (out == null) throw new IOException("无法写入文件。");
                            out.write(payload.getBytes(StandardCharsets.UTF_8));
                        }
                        toast("已导出歌单文件。");
                    } else if (request == LYRICS) {
                        try (InputStream in = getContentResolver().openInputStream(uri)) {
                            String text = LyricsLookup.decode(LyricsLookup.readBounded(in, TEXT_LIMIT));
                            send("lyrics", new JSONObject().put("id", track).put("text", text).put("source", "手动导入").toString());
                        }
                    } else if(request==SOURCE){
                        String text=readText(uri,SourceVersions.MAX_SCRIPT).replaceFirst("^\uFEFF", "");
                        if(replace.isEmpty()&&(text.trim().startsWith("{")||text.trim().startsWith("[")))send("sources",text);
                        else sources.previewFile(text,replace);
                    } else send("collection",readText(uri,TEXT_LIMIT));
                } catch (IOException | JSONException | RuntimeException e) { toast(request==SOURCE?"无法读取脚本，或文件超过 4 MB。":"文件无法读取或写入，或超过 512 KB。"); }
            });
        }
    }
    private void scanMusic() {
        if (scanBusy) return;
        scanBusy = true;
        scanBatch = null;
        FILES.execute(() -> {
            try {
                Library.ScanBatch result = library.scanMusic(percent -> send("scan-progress", Integer.toString(percent)));
                scanBatch = result;
                runOnUiThread(()->{scanBusy=false;send("scan-complete",result.entries.size()+":"+result.total);send("library","");});
            } catch (SecurityException e) {
                runOnUiThread(() -> { scanBusy = false; send("scan-error", "未获得音频读取权限，可以手动导入。"); });
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> { scanBusy = false; send("scan-error", "未能读取系统音乐库，听屿原列表未改动。"); });
            }
        });
    }
    private static final class LyricDraft {
        final String id; final java.util.List<LyricsLookup.Hit> hits;
        LyricDraft(String id,java.util.List<LyricsLookup.Hit> hits){this.id=id;this.hits=hits;}
    }
    private volatile LyricDraft lyricDraft;
    private void deliverLyrics(String id,String text,String source)throws JSONException{deliverLyrics(id,text,"",source);}
    private void deliverLyrics(String id,String text,String translation,String source)throws JSONException{
        send("lyrics",new JSONObject().put("id",id).put("text",text).put("translation",translation).put("source",source).toString());
    }
    private PlatformCatalog.LyricText platformLyrics(Library.Track track)throws IOException,JSONException{
        String session=PlatformAccounts.availableSession(this,track.kind);
        if(PlatformCatalog.QS.equals(track.kind)&&QishuiPlayback.configured(this))try{return QishuiPlayback.lyrics(this,track,session);}catch(Exception e){Diagnostics.log("qishui-play","官方歌词读取失败，尝试原有歌词接口。");}
        return PlatformCatalog.lyrics(track,session);
    }
    private void lookupLyrics(String id, boolean online) { lookupLyrics(id,online,null,null); }
    private void lookupLyrics(String id, boolean online,String newTitle,String newArtist) {
        Library.Track track=library.find(id);
        if(track==null)synchronized(onlineCandidates){track=onlineCandidates.get(id);}
        if(track==null){send("lyrics-error","曲目已不可用。");return;}
        try {
            if(!online){deliverLyrics(id,library.documents.matchLocal(track),"同名 LRC");return;}
            if(newTitle==null&&PlatformCatalog.isReference(track))try{
                PlatformCatalog.LyricText exact=platformLyrics(track);
                if(!exact.original.isEmpty()){deliverLyrics(id,exact.original,exact.translation,PlatformCatalog.name(track.kind));return;}
            }catch(IOException|JSONException ignored){}
            String title=newTitle==null?track.title:Library.label(newTitle,"",160),performer=newTitle==null?track.artist:Library.label(newArtist,"",160);
            JSONObject player=new JSONObject(PlaybackService.state(this));
            int duration=id.equals(player.optString("id"))?player.optInt("duration",track.duration):track.duration;
            java.util.List<LyricsLookup.Hit> hits=LyricsLookup.online(title,performer,duration>0?duration:track.duration);
            int exact=0;for(LyricsLookup.Hit hit:hits)if(hit.exact)exact++;
            if(exact==1 && hits.get(0).exact){deliverLyrics(id,hits.get(0).text,"LRCLIB");return;}
            lyricDraft=new LyricDraft(id,hits);
            JSONArray rows=new JSONArray();for(int i=0;i<hits.size();i++)rows.put(hits.get(i).view(i));
            send("lyrics-candidates",new JSONObject().put("id",id).put("rows",rows).toString());
        } catch(Exception e){send("lyrics-error",PublicHttps.message(e,online?"歌词服务连接失败，请检查网络后重试。":"无法读取歌词文件夹，可重新选择或手动导入。"));}
    }
    private void startQueue(ArrayList<String> valid,String id,boolean radio) {
        runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            Intent intent=new Intent(MainActivity.this,PlaybackService.class).setAction(PlaybackService.LOAD)
                .putStringArrayListExtra("queue",valid).putExtra("id",id).putExtra("radio",radio);
            try { startForegroundService(intent); }
            catch(RuntimeException e){toast("无法启动播放，请让听屿保持在前台后重试。");}
        });
    }
    private void startScriptTrack(String id) { startQueue(new ArrayList<>(Collections.singletonList(id)),id,false); }
    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != SCAN_AUDIO) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) scanMusic();
        else send("scan-error", "未获得音频读取权限。可以手动导入，或在系统设置中允许听屿读取音乐和音频。");
    }
    private String readText(Uri uri,int limit) throws IOException {
        try (InputStream in = getContentResolver().openInputStream(uri); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (in == null) throw new IOException("文件不可读。");
            byte[] buffer = new byte[8192]; int n;
            while ((n = in.read(buffer)) != -1) {
                if (out.size() + n > limit) throw new IOException("文件过大。");
                out.write(buffer, 0, n);
            }
            return LyricsLookup.decode(out.toByteArray());
        }
    }

    private String stageArtwork(String title,String remote){
        String uri=PlatformCatalog.artUrl(remote);if(uri.isEmpty())return "";
        Library.Track image=Library.networkTrack("collection",uri,title,"",0).withArtwork(uri);
        onlineCandidates.remove(image.id);onlineCandidates.put(image.id,image);return image.coverPath();
    }
    public final class NativeBridge {
        @JavascriptInterface public String catalog() { return library.listJson(); }
        @JavascriptInterface public String player() { return PlaybackService.state(MainActivity.this); }
        @JavascriptInterface public void scan() {
            runOnUiThread(() -> {
                if (library.hasAudioPermission()) scanMusic();
                else requestPermissions(new String[]{Library.audioPermission()}, SCAN_AUDIO);
            });
        }
        @JavascriptInterface public String scanPage(int offset) {
            Library.ScanBatch batch = scanBatch;
            try { return batch == null ? "[]" : batch.page(offset); }
            catch (JSONException e) { return "[]"; }
        }
        @JavascriptInterface public void addScanned(String json) {
            Library.ScanBatch batch = scanBatch;
            if (batch == null || json == null || json.length() > 80000) {
                send("scan-add-error", "扫描结果已过期，请重新扫描。"); return;
            }
            FILES.execute(() -> {
                try {
                    if (scanBatch != batch) { send("scan-add-error", "扫描结果已更新，请重新选择。"); return; }
                    JSONArray ids = new JSONArray(json);
                    java.util.Set<String> chosen = new java.util.HashSet<>();
                    for (int i = 0; i < Math.min(ids.length(), 2000); i++) {
                        String id = ids.optString(i);
                        if (id.matches("[0-9a-f]{32}")) chosen.add(id);
                    }
                    int added = library.addScanned(batch, chosen);
                    scanBatch = null;
                    send("scan-added", "已加入 " + added + " 首本地音乐。");
                } catch (SecurityException e) { send("scan-add-error", "音频权限已关闭，未加入歌曲。"); }
                catch (IOException e) { send("scan-add-error", e.getMessage()); }
                catch (JSONException | RuntimeException e) { send("scan-add-error", "加入失败，听屿原列表未改动。"); }
            });
        }
        @JavascriptInterface public String downloadDirectory() { return library.documents.downloadLabel(); }
        @JavascriptInterface public void resetDownloadDirectory() {
            FILES.execute(() -> {
                try { library.documents.resetDownloads(); send("download-dir", library.documents.downloadLabel()); }
                catch (IOException e) { toast("无法保存下载目录设置。"); }
            });
        }
        @JavascriptInterface public void matchLyrics(String id, String method) {
            if (library.find(id) == null) { send("lyrics-error", "曲目已不可用。"); return; }
            if ("folder".equals(method) || ("local".equals(method) && !library.documents.hasLyricFolder())) {
                runOnUiThread(() -> {
                    if (pickerBusy) { send("lyrics-error", "请先完成正在进行的文件选择。"); return; }
                    lyricTrack = id;
                    launchPicker(LYRIC_FOLDER, "");
                });
            } else if ("online".equals(method)) ONLINE.execute(() -> lookupLyrics(id,true));
            else if ("local".equals(method)) FILES.execute(() -> lookupLyrics(id,false));
            else send("lyrics-error", "无效歌词来源。");
        }
        @JavascriptInterface public void theme(boolean dark) {
            runOnUiThread(() -> {
                int color = Color.parseColor(dark ? "#132527" : "#F4F5F7");
                getWindow().setStatusBarColor(color); getWindow().setNavigationBarColor(color);
                getWindow().getDecorView().setSystemUiVisibility(dark ? 0 : View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
                if (web != null) web.setBackgroundColor(color);
            });
        }
        @JavascriptInterface public void pick(String kind, String id) {
            if (kind == null) return;
            runOnUiThread(() -> {
                switch (kind) {
                    case "audio": launchPicker(AUDIO, ""); break;
                    case "collection": launchPicker(COLLECTION, ""); break;
                    case "sources": if(!pickerBusy){replaceScriptId=SourcePlugins.scriptId(id)?id:"";launchPicker(SOURCE, "");} break;
                    case "download-folder": launchPicker(DOWNLOAD_FOLDER, ""); break;
                    case "lyrics": if (!pickerBusy && library.find(id) != null) { lyricTrack = id; launchPicker(LYRICS, ""); } break;
                    default: break;
                }
            });
        }
        @JavascriptInterface public void exportCollection(String json) {
            if (json == null || json.getBytes(StandardCharsets.UTF_8).length > TEXT_LIMIT) { toast("歌单文件过大。"); return; }
            runOnUiThread(() -> { if (!pickerBusy) { exportText = json; launchPicker(EXPORT, "听屿歌单.json"); } });
        }
        @JavascriptInterface public String saveSources(String text) {
            try {
                if (text == null || text.length() > TEXT_LIMIT) throw new IOException("音源清单过大。");
                return new JSONObject().put("ids", library.saveUrls(new JSONArray(text))).toString();
            } catch (IOException e) { return "{\"error\":" + JSONObject.quote(e.getMessage()) + "}"; }
            catch (JSONException | RuntimeException e) { return "{\"error\":\"音源清单格式不正确。\"}"; }
        }
        @JavascriptInterface public void publicCatalog(String kind, String value, int request) {
            ONLINE.execute(() -> {
                try {
                    AudiusCatalog.Result result;
                    boolean personal=false;
                    String note="";
                    if ("platform-playlist".equals(kind)) {
                        JSONObject selection=new JSONObject(value);
                        result=PlatformCatalog.importPlaylist(selection.optString("text"),selection.optString("platform","auto"));
                    } else if ("platform-search".equals(kind)) {
                        if(value==null||value.length()>500)throw new IOException("搜索参数无效。");
                        JSONObject selected=new JSONObject(value);
                        result=PlatformBrowse.search(selected.optString("source"),selected.optString("type"),selected.optString("query"),selected.optInt("page",1));
                    } else if ("qishui-feed".equals(kind)) {
            JSONObject selection=new JSONObject(value);
            String source=selection.optString("source");
            java.util.List<Library.Track> rows;
            String title;
            if("personal".equals(source)){
                // 签名页发出的 feed/song-tab：这条才是账号自己的口味。
                AudiusCatalog.Result taste=accounts.personalFeed(PlatformCatalog.QS,PlatformCatalog.MAX_BROWSE_TRACKS);
                rows=taste.tracks;title=taste.title;
            }else if("pc".equals(source)){
                rows=accounts.qishuiFeed(PlatformCatalog.MAX_BROWSE_TRACKS).tracks;
                title="汽水 · 个性化推荐";
            }else{
                boolean signed=accounts.hasSigner();
                if(signed&&"".equals(selection.optString("scene"))){
                    try{
                        AudiusCatalog.Result taste=accounts.personalFeed(PlatformCatalog.QS,PlatformCatalog.MAX_BROWSE_TRACKS);
                        rows=taste.tracks;title="汽水 · 默认模式（按账号）";
                    }catch(Exception e){
                        Diagnostics.log("qishui-feed","personal fallback "+PublicHttps.message(e,""));
                        rows=QishuiCar.songs(selection.optString("scene"),PlatformCatalog.MAX_BROWSE_TRACKS);
                        title="汽水 · 默认模式";
                    }
                }else{
                    rows=QishuiCar.songs(selection.optString("scene"),PlatformCatalog.MAX_BROWSE_TRACKS);
                    title="汽水 · 默认模式";
                }
            }
            result=new AudiusCatalog.Result(title,rows,0);
                    } else if ("platform-account-tracks".equals(kind)) {
                        JSONObject selection=new JSONObject(value);
                        result=accounts.accountTracks(selection.optString("platform"),selection.optString("kind"),PlatformCatalog.MAX_BROWSE_TRACKS);
                    } else if ("platform-artist".equals(kind)) {
                        JSONObject selection=new JSONObject(value);
                        result=PlatformBrowse.artistSongs(PlatformBrowse.code(selection.optString("platform")),selection.optString("id"),selection.optString("name"),PlatformCatalog.MAX_BROWSE_TRACKS);
                    } else if ("platform-detail".equals(kind)) {
                        JSONObject selection=new JSONObject(value);String platform=selection.optString("platform"), id=selection.optString("id");
                        int limit=selection.optBoolean("browse")?PlatformCatalog.MAX_BROWSE_TRACKS:PlatformCatalog.MAX_TRACKS;
                        result=selection.optBoolean("mine")?accounts.detail(platform,id,limit):PlatformCatalog.detail(platform,id,"",limit);
                    }else if("recommend-daily".equals(kind)||"recommend-discover".equals(kind)){
                        boolean daily="recommend-daily".equals(kind);
                        if(daily&&PlatformCatalog.WY.equals(value)){
                            String session=PlatformAccounts.availableSession(MainActivity.this,PlatformCatalog.WY);
                            result=PlatformCatalog.dailySongs(session);
                            personal=!session.isEmpty();
                            note=personal?"按你的网易云账号推荐":"未登录网易云 · 通用推荐";
                        }else{
                            result=PlatformCatalog.recommended(value,daily);
                            if(PlatformBrowse.hasDiscovery(value))note=PlatformCatalog.name(value)+" · 公开精选";
                            else if("audius".equals(value))note="Audius 本周热门";
                            else note="公开精选";
                        }
                    }
                    else if (kind!=null && kind.matches("wy-(songs|artists|lists|artist-tracks)"))result=PlatformCatalog.search(kind,value);
                    else result=AudiusCatalog.fetch(kind,value);
                    if(("platform-playlist".equals(kind)||"platform-detail".equals(kind))&&!result.tracks.isEmpty()&&PlatformCatalog.KG.equals(result.tracks.get(0).kind))
                        note="仅含酷狗官网公开预览的曲目，可能不是完整歌单。";
                    JSONArray tracks=new JSONArray(),entities=new JSONArray();String art;
                    synchronized(onlineCandidates){
                        art=stageArtwork(result.title,result.cover);
                        for(int i=0;i<result.entities.length();i++){
                            JSONObject row=result.entities.optJSONObject(i);if(row==null)continue;
                            JSONObject view=new JSONObject(row.toString());view.remove("artwork");
                            view.put("cover",stageArtwork(row.optString("title"),row.optString("artwork")));entities.put(view);
                        }
                        for (Library.Track track : result.tracks) {
                            onlineCandidates.remove(track.id); onlineCandidates.put(track.id, track);
                            tracks.put(track.json("url".equals(track.kind), false));
                        }
                        while(onlineCandidates.size()>4000)onlineCandidates.remove(onlineCandidates.keySet().iterator().next());
                    }
                    send("public-catalog",new JSONObject().put("request",request).put("title",result.title).put("cover",art).put("tracks",tracks).put("entities",entities).put("skipped",result.skipped).put("personal",personal).put("nextPage",result.nextPage).put("note",note).toString());
                } catch (Exception e) {
                    String error=PublicHttps.message(e,"暂时无法读取该音源，请检查网络或账号关联后重试。");
                    send("public-catalog", "{\"request\":" + request + ",\"error\":" + JSONObject.quote(error) + "}");
                }
            });
        }
        @JavascriptInterface public String keepPublic(String text) {
            try {
                if(text==null||text.length()>24000)throw new IOException("超出单次导入上限。");
                JSONArray ids=new JSONArray(text);
                if(ids.length()<1||ids.length()>PlatformCatalog.MAX_TRACKS)throw new IOException("单次可导入 1 到 "+PlatformCatalog.MAX_TRACKS+" 首曲目。");
                ArrayList<Library.Track> rows = new ArrayList<>();
                synchronized (onlineCandidates) {
                    for (int i = 0; i < ids.length(); i++) {
                        String id = ids.optString(i);
                        Library.Track track = onlineCandidates.get(id);
                        if (track == null) track = library.find(id);
                        if(track==null||(!"audius".equals(track.kind)&&!PlatformCatalog.isReference(track)))throw new IOException("曲目已失效，请重新搜索或导入。");
                        rows.add(track);
                    }
                }
                return new JSONObject().put("ids", library.rememberNetwork(rows)).toString();
            } catch (IOException e) { return "{\"error\":" + JSONObject.quote(e.getMessage()) + "}"; }
            catch (JSONException | RuntimeException e) { return "{\"error\":\"未能保存公开曲目。\"}"; }
        }
        @JavascriptInterface public String logs() { return Diagnostics.dump(); }
        @JavascriptInterface public void clearLogs() { Diagnostics.clear(); }
        @JavascriptInterface public void copyLogs() {
            String text = Diagnostics.dump();
            runOnUiThread(() -> {
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("听屿日志", text));
                toast(text.isEmpty() ? "还没有日志。" : "日志已复制。");
            });
        }
        @JavascriptInterface public String version() {
            try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
            catch (Exception e) { return ""; }
        }
        @JavascriptInterface public String quality() { return PlaybackService.quality(MainActivity.this); }
        @JavascriptInterface public String qishuiScenes() { try { return QishuiCar.scenes().toString(); } catch (Exception e) { return "[]"; } }
        @JavascriptInterface public void restorePlatformAccounts() { accounts.restore(); }
        @JavascriptInterface public void trace(String message) {
            Diagnostics.log("ui", message == null ? "" : message);
        }
@JavascriptInterface public String cacheStats() {
            try {
                PlaybackCache audio = PlaybackCache.get(MainActivity.this);
                return new org.json.JSONObject()
                    .put("audio", audio.bytes())
                    .put("audioCount", audio.count())
                    .put("limitMb", audio.limitMb())
                    .put("covers", ArtworkCache.get(MainActivity.this).diskBytes())
                    .put("offline", library.offlineBytes())
                    .toString();
            } catch (Exception e) { return "{}"; }
        }
        @JavascriptInterface public void setCacheLimit(int mb) {
            try { PlaybackCache.get(MainActivity.this).setLimitMb(mb); } catch (RuntimeException ignored) {}
        }
        @JavascriptInterface public void clearCache(String kind) {
            try {
                if ("audio".equals(kind)) PlaybackCache.get(MainActivity.this).clear();
                else if ("covers".equals(kind)) ArtworkCache.get(MainActivity.this).clearDisk();
                else if ("offline".equals(kind)) library.clearOfflineAll();
            } catch (RuntimeException ignored) {}
            toast("缓存已清理。");
        }
@JavascriptInterface public void queueEdit(String op, int a, int b) {
            try {
                startForegroundService(new Intent(MainActivity.this, PlaybackService.class)
                    .setAction(PlaybackService.QUEUE_EDIT).putExtra("op", op).putExtra("a", a).putExtra("b", b));
            } catch (RuntimeException e) { toast("无法调整播放队列。"); }
        }
        @JavascriptInterface public void setQuality(String value) {
            if(!StreamQuality.validMode(value))return;
            getSharedPreferences("playback",MODE_PRIVATE).edit().putString("quality",value).apply();
            runOnUiThread(PlaybackService::reloadQuality);
        }
        @JavascriptInterface public void offline(String text, boolean save, boolean wifiOnly) {
            if (text == null || text.length() > 24000) return;
            FILES.execute(() -> {
                try {
                    JSONArray ids = new JSONArray(text);
                    int changed = 0, failed = 0;
                    for (int i = 0; i < Math.min(400, ids.length()); i++) {
                        String id = ids.optString(i);
                        try {
                            if (!save) { if (library.removeCache(id)) changed++; continue; }
                            Library.Track track = library.find(id);
                            if (track == null) throw new IOException("曲目已失效。");
                            // Platform/streamed tracks have no direct URL of their own: resolve it first, then save that exact media.
                            if (PlatformCatalog.isReference(track) || "audius".equals(track.kind)) {
                                String url, headers = "";
                                if ("audius".equals(track.kind)) url = AudiusCatalog.stream(track.source);
                                else {
                                    PlatformCatalog.Media media = PlatformCatalog.media(track, PlatformAccounts.availableSession(MainActivity.this, track.kind), PlaybackService.quality(MainActivity.this));
                                    url = media.url; headers = media.headers;
                                }
                                if (url == null || url.isEmpty()) throw new IOException("平台没有给出可保存的地址。");
                                if (library.cacheResolved(id, url, headers, wifiOnly)) changed++;
                            } else if (library.cache(id, wifiOnly)) changed++;
                        }
                        catch (IOException | JSONException | RuntimeException e) {
                            if (ids.length() == 1) { toast(e instanceof IOException ? e.getMessage() : "离线操作失败。"); return; }
                            failed++;
                        }
                    }
                    send("library", "");
                    toast((save ? "离线保存 " : "已移除 ") + changed + " 首" + (failed > 0 ? "，" + failed + " 首失败" : ""));
                } catch (JSONException e) { toast("歌曲列表格式错误。"); }
            });
        }
        @JavascriptInterface public void stageCachedPlaylist(String text) {
            if(text==null||text.length()>TEXT_LIMIT)return;
            try{
                JSONArray rows=new JSONArray(text);
                PlaybackCache cache=PlaybackCache.get(MainActivity.this);
                synchronized(onlineCandidates){
                    for(int i=0;i<Math.min(rows.length(),PlatformCatalog.MAX_BROWSE_TRACKS);i++){
                        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                        String id=row.optString("id");
                        if(!id.matches("[0-9a-f]{32}")||!PlatformCatalog.valid(row.optString("kind"))||onlineCandidates.containsKey(id)||cache.ready(id)==null)continue;
                        // Cold start: the saved list has display metadata but no platform source ID.
                        onlineCandidates.put(id,new Library.Track(id,Library.label(row.optString("title"),"已缓存的曲目",160),
                            Library.label(row.optString("artist"),"未知歌手",160),"cached","",Math.max(0,row.optInt("duration")),"cover/"+id+"/0.jpg"));
                    }
                    while(onlineCandidates.size()>4000)onlineCandidates.remove(onlineCandidates.keySet().iterator().next());
                }
            }catch(JSONException ignored){}
        }
        @JavascriptInterface public boolean play(String text, String id, boolean radio) {
            if (text == null || text.length() > 24000) return false;
            try {
                JSONArray ids=new JSONArray(text); ArrayList<String> valid=new ArrayList<>(); ArrayList<Library.Track> transientRows=new ArrayList<>();
                synchronized (onlineCandidates) {
                    for(int i=0;i<Math.min(400,ids.length());i++) {
                        String key=ids.optString(i); Library.Track track=library.find(key);
                        if(track==null||"cached".equals(track.kind)){
                            Library.Track candidate=onlineCandidates.get(key);
                            if(candidate!=null){track=candidate;transientRows.add(track);}
                        }
                        if(track!=null&&!"collection".equals(track.kind)&&!valid.contains(key))valid.add(key);
                    }
                }
                Diagnostics.log("queue","want="+ids.length()+" matched="+valid.size()+" id="+id);
                if(!valid.contains(id)){
                    toast("还没读取到这首歌，请联网刷新歌单后重试。");return false;
                }
                library.stage(transientRows);
                startQueue(valid,id,radio);
                return true;
            }catch(JSONException e){toast("播放队列格式不正确。");return false;}
        }
        @JavascriptInterface public void askSigner() {
            runOnUiThread(()->{
                android.widget.LinearLayout box=new android.widget.LinearLayout(MainActivity.this);
                box.setOrientation(android.widget.LinearLayout.VERTICAL);
                int pad=(int)(16*MainActivity.this.getResources().getDisplayMetrics().density);
                box.setPadding(pad,pad,pad,0);
                android.widget.EditText url=new android.widget.EditText(MainActivity.this);
                url.setHint("签名器地址，例如 http://192.168.1.10:8080/sign");
                url.setText(accounts.signerUrl());
                android.widget.EditText token=new android.widget.EditText(MainActivity.this);
                token.setHint("Token（可选）");
                token.setText(accounts.signerToken());
                android.widget.TextView help=new android.widget.TextView(MainActivity.this);
                help.setText("汽水的账号口味流（luna 网关）只认客户端签名。这里填一个签名服务的地址，取流时会用它的签名头。留空则关闭。");
                box.addView(help);box.addView(url);box.addView(token);
                new android.app.AlertDialog.Builder(MainActivity.this)
                    .setTitle("汽水签名器")
                    .setView(box)
                    .setPositiveButton("保存",(d,w)->{
                        accounts.saveSigner(url.getText().toString().trim(),token.getText().toString().trim());
                        android.widget.Toast.makeText(MainActivity.this,"签名器已保存",android.widget.Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("取消",null)
                    .show();
            });
        }
        @JavascriptInterface public void appendQueue(String text) {
            if (text == null || text.length() > 24000) return;
            try {
                JSONArray ids = new JSONArray(text);
                ArrayList<String> more = new ArrayList<>();
                ArrayList<Library.Track> rows = new ArrayList<>();
                synchronized (onlineCandidates) {
                    for (int i = 0; i < Math.min(400, ids.length()); i++) {
                        String key = ids.optString(i);
                        Library.Track track = library.find(key);
                        if (track == null) track = onlineCandidates.get(key);
                        if (track == null) continue;
                        if (!more.contains(key)) { more.add(key); rows.add(track); }
                    }
                }
                if (more.isEmpty()) return;
                library.stage(rows);
                Intent intent = new Intent(MainActivity.this, PlaybackService.class).setAction(PlaybackService.APPEND).putStringArrayListExtra("queue", more);
                try { startService(intent); } catch (RuntimeException ignored) {}
            } catch (JSONException ignored) {}
        }
        @JavascriptInterface public String queueTracks() {
            JSONArray result=new JSONArray();
            try {
                JSONArray ids=new JSONObject(PlaybackService.state(MainActivity.this)).optJSONArray("queue");
                if(ids!=null)for(int i=0;i<ids.length();i++){
                    Library.Track track=library.find(ids.optString(i));
                    if(track!=null&&(track.kind.matches("audius|script|cached|url")||PlatformCatalog.isReference(track)))result.put("url".equals(track.kind)?track.json(true,false):track.json(false,false));
                }
            }catch(JSONException ignored){}
            return result.toString();
        }
        @JavascriptInterface public String accountState() { return accounts.state(); }
        @JavascriptInterface public void accountLogin(String platform,boolean website) { accounts.begin(platform,website); }
        @JavascriptInterface public void accountRefresh(String platform) { accounts.refresh(platform); }
        @JavascriptInterface public void accountDisconnect(String platform) { accounts.disconnect(platform); }
        @JavascriptInterface public void accountPlaylists(String platform,int request) { accounts.playlists(platform,request); }
        @JavascriptInterface public void openPlatformTrack(String id) {
            Library.Track track=library.find(id);
            if(track==null)synchronized(onlineCandidates){track=onlineCandidates.get(id);}
            final String url;
            try{url=PlatformCatalog.songPage(track);}catch(IOException e){toast(e.getMessage());return;}
            runOnUiThread(()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){toast("没有可打开平台歌曲的应用。");}});
        }
        @JavascriptInterface public void searchLyric(String id,String title,String performer){
            if(title==null||title.trim().isEmpty()||title.length()>160||performer==null||performer.length()>160){send("lyrics-error","请填写正确的歌名及歌手。");return;}
            ONLINE.execute(()->lookupLyrics(id,true,title,performer));
        }
        @JavascriptInterface public void platformLyric(String id) {
            Library.Track cached=library.find(id);
            if(cached==null)synchronized(onlineCandidates){cached=onlineCandidates.get(id);}
            final Library.Track track=cached;
            ONLINE.execute(()->{
                try{
                    if(track==null)throw new IOException("曲目已失效，请重新搜索。");
                    PlatformCatalog.LyricText lyric=platformLyrics(track);
                    if(lyric.original.isEmpty())throw new IOException("原平台未返回可用歌词，可以按歌名和歌手另行匹配。");
                    deliverLyrics(id,lyric.original,lyric.translation,PlatformCatalog.name(track.kind));
                }catch(Exception e){send("lyrics-error",PublicHttps.message(e,"暂时无法读取原平台歌词。"));}
            });
        }
        @JavascriptInterface public String playbackGroups(){return sources.playbackGroups();}
        @JavascriptInterface public void enablePlaybackGroup(String id,boolean on){sources.enableGroup(id,on);}
        @JavascriptInterface public void movePlaybackGroup(String id,int delta){sources.moveGroup(id,delta);}
        @JavascriptInterface public String scripts() { return sources.catalog(); }
        @JavascriptInterface public String subscriptions() { return sources.subscriptions.catalog(); }
        @JavascriptInterface public void importSubscription(String text,String url,String domains) { sources.subscriptions.start(text,url,domains); }
        @JavascriptInterface public void updateSubscription(String id) { sources.subscriptions.refresh(id); }
        @JavascriptInterface public void cancelSubscription() { sources.subscriptions.cancel(); }
        @JavascriptInterface public void removeSubscription(String id) { sources.subscriptions.remove(id); }
        @JavascriptInterface public void fetchScript(String url,String mode,String hosts) { sources.fetch(url,mode,hosts); }
        @JavascriptInterface public void installScript(String token) { sources.install(token); }
        @JavascriptInterface public void checkScriptUpdates(boolean manual) { sources.checkUpdates(manual); }
        @JavascriptInterface public void previewScriptUpdate(String id) { sources.previewUpdate(id); }
        @JavascriptInterface public void setScriptUpdateUrl(String id,String url) { sources.setUpdateUrl(id,url); }
        @JavascriptInterface public void removeScript(String id) { sources.remove(id); }
        @JavascriptInterface public void searchScript(String id,String query,int request) { sources.search(id,query,request,false); }
        @JavascriptInterface public void searchTestScript(String id,String query,int request) { sources.search(id,query,request,true); }
        @JavascriptInterface public void enableScript(String id,boolean on){sources.enableScript(id,on);}
        @JavascriptInterface public void moveScript(String id,int delta){sources.moveScript(id,delta);}
        @JavascriptInterface public void openScriptHomepage(String id){
            String url=sources.homepage(id);if(url.isEmpty()){toast("脚本未声明可用的主页。");return;}
            runOnUiThread(()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){toast("没有可打开该链接的浏览器。");}});
        }
        @JavascriptInterface public void sourceDomains(String id,String raw){if(raw!=null&&raw.length()<=1800)sources.setDomains(id,raw);}
        @JavascriptInterface public boolean crossSource() { return sources.crossSource(); }
        @JavascriptInterface public void setCrossSource(boolean on) { sources.setCrossSource(on); }
        @JavascriptInterface public void testSource(String id,String trackId,int request){
            Library.Track track=library.find(trackId);
            if(track==null)synchronized(onlineCandidates){track=onlineCandidates.get(trackId);}
            sources.test(id,trackId,track,request);
        }
        @JavascriptInterface public void playScript(String id) { sources.playResult(id,MainActivity.this::startScriptTrack); }
        @JavascriptInterface public void chooseLyric(String id,int index) {
            LyricDraft choice=lyricDraft;
            try {
                if(choice==null||!choice.id.equals(id)||index<0||index>=choice.hits.size()) { send("lyrics-error","候选已过期，请重新匹配。");return; }
                lyricDraft=null;deliverLyrics(id,choice.hits.get(index).text,"LRCLIB · 手动选择");
            }catch(JSONException e){send("lyrics-error","未能载入所选歌词。");}
        }
        @JavascriptInterface public void control(String op, int value) {
            if (op == null || !op.matches("toggle|next|prev|seek|mode|sleep|stop")) return;
            runOnUiThread(() -> {
                if (op.equals("mode")) { PlaybackService.cycleMode(MainActivity.this); return; }
                if (op.equals("sleep")) { PlaybackService.setSleep(value); return; }
                try { startService(new Intent(MainActivity.this, PlaybackService.class).setAction(PlaybackService.CONTROL).putExtra("op", op).putExtra("value", value)); }
                catch (RuntimeException e) { toast("无法操作当前播放器。"); }
            });
        }
    }
}
