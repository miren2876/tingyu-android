package app.tingyu.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.View;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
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
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity implements NativePageHost {
    private static final String HOST=LegacyLocalReader.HOST, HOME=LegacyLocalReader.HOME;
    private static final int AUDIO = 11, COLLECTION = 12, LYRICS = 13, EXPORT = 14, SOURCE = 15, DOWNLOAD_FOLDER = 16, LYRIC_FOLDER = 17, AUDIO_FOLDER = 18, LOCAL_IMPORT = 19, SCAN_AUDIO = 20, LOCAL_EXPORT = 21, PLAYER_LYRICS = 22, PLAYER_LYRIC_FOLDER = 23, NATIVE_SOURCE = 24;
    private volatile Library.ScanBatch scanBatch;
    private static final int TEXT_LIMIT = 512 * 1024;
    private static final ExecutorService FILES = Executors.newSingleThreadExecutor();
    private static final ExecutorService DOWNLOAD_IO = Executors.newSingleThreadExecutor();
    private static final ExecutorService ONLINE = Executors.newFixedThreadPool(3);
    private final java.util.LinkedHashMap<String, Library.Track> onlineCandidates = new java.util.LinkedHashMap<>();
    private WebView web;
    private NativeHomeView nativeHome;
    private NativeLibraryView nativeLibrary;
    private NativeDiscoverView nativeDiscover,discoverReturn;
    private NativeChartsPage chartsPage;
    private NativeRecommendations recommendations;
    private final List<String> recommendedSearchTerms=new java.util.ArrayList<>();
    private NativeDailyFeed nativeDaily;
    private NativeQishuiFeed nativeQishui;
    private NativeShell nativeShell;
    private NativePlayerPage nativePlayer;
    private NativePlayerLyrics nativeLyrics;
    private NativePlayerActions nativePlayerActions;
    private final LegacyLocalReader legacyLocalReader=new LegacyLocalReader();
    private boolean readingLegacyLocal;
    private volatile int libraryLaunch;
    private LyricTimeline.Ticket playerLyricPick;
    private NativeSearchPage nativeSearch,searchReturn;
    private NativeHomePolicy.Route searchParent=NativeHomePolicy.Route.HOME;
    private CatalogSearch.Hit detailHit;
    private SourcePlugins.BrowseResult scriptDetail;
    private NativeQueuePage nativeQueue;
    private NativeDownloadsPage nativeDownloads;
    private NativeSettingsPage nativeSettings;
    private NativeAccountsPage nativeAccounts;
    private NativeSourcesPage nativeSources,nativeSourcePicker;
    private int nativeSourcePickerTicket;
    private boolean sourcesFromPlayer;
    private NativeAccountPlaylists nativeAccountPlaylists;
    private AccountPlaylists.Scope accountDetailScope;
    private JSONObject accountDetailRow;
    private volatile int accountDetailRead;
    private String accountDetailKind="";
    private NativeHomePolicy.Route settingsParent=NativeHomePolicy.Route.LIBRARY;
    private NativeHomePolicy.Route downloadsParent=NativeHomePolicy.Route.LIBRARY;
    private boolean playerFromDownloads;
    private NativeWebDavPage nativeWebDav;
    private NativeLocalBackupPage nativeLocalBackup;
    private boolean preparingLocalBackup;
    private NativeBackupScopePage nativeWebDavScope;
    private NativeScanPage nativeScan;
    private NativeHomePolicy.Route importParent=NativeHomePolicy.Route.LIBRARY;
    private NativePlaylistPage nativePlaylist;
    private NativeHomePolicy.Route playlistParent=NativeHomePolicy.Route.LIBRARY, playerPlaylistFrom, scanParent=NativeHomePolicy.Route.IMPORT;
    private boolean nativeTrackReady;
    private static final String CLASSIC_VISIBLE="classic-visible";
    private Library library;
    private LibraryStateStore libraryState;
    private ArtworkCache artwork;
    private SourcePlugins sources;
    private final java.util.function.BiConsumer<String,String> sourceEvents = this::send;
    private PlatformAccounts accounts;
    private WebDavController webdav;
    private String lyricTrack = "", exportText, replaceScriptId="";
    private boolean pickerBusy, scanBusy;
    private volatile long activityStartedMs;
    private final java.util.concurrent.atomic.AtomicBoolean firstContentLogged=new java.util.concurrent.atomic.AtomicBoolean();
    /** Shows up in the boot log so a reported log can be matched to the installed build. */
    static final String BUILD_TAG = "2026-12-11.46";

    @Override public void onCreate(Bundle state) {
        activityStartedMs=android.os.SystemClock.elapsedRealtime();
        super.onCreate(state);
        library = Library.get(this);
        libraryState=LibraryStateStore.get(getFilesDir());
        nativeLyrics=new NativePlayerLyrics(this,library,libraryState,FILES,ONLINE,
            page->page==nativePlayer&&nativeRoute()==NativeHomePolicy.Route.PLAYER,this::openPlayerLyricPicker,()->send("library-state",""),id->{if(sources!=null)sources.lyric(id);});
        artwork = ArtworkCache.get(this);
        try {
            String ver; try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { ver = "?"; }
            Diagnostics.log("boot", "启动自检 版本=" + ver + " build=" + BUILD_TAG + " 缓存上限=" + PlaybackCache.get(this).limitMb() + "MB");
        } catch (RuntimeException ignored) {}
        // 播放状态变化时推给页面：省掉前端 400ms 一次的跨桥轮询。
        PlaybackService.onChanged = () -> runOnUiThread(() -> {
            String snap = PlaybackService.stateText();
            if(snap!=null&&!isFinishing()){if(nativeQishui!=null)nativeQishui.playback(snap);bindNativePlayback(snap);send("player",snap);}
        });
        sources = SourcePlugins.get(this);
        nativePlayerActions=new NativePlayerActions(this,library,libraryState,sources,FILES,
            page->page==nativePlayer&&nativeRoute()==NativeHomePolicy.Route.PLAYER,()->send("library-state",""),this::toast,
             this::sourceGroupCandidates,this::migrateLegacyLocal);
        sources.listen(sourceEvents);
        accounts = new PlatformAccounts(this,this::send);
        nativeAccountPlaylists=new NativeAccountPlaylists(this,accounts,libraryState,FILES,()->send("library-state",""),this::openAccountPlaylist);
        recommendations=new NativeRecommendations(this,library,libraryState,FILES,ONLINE,()->send("library-state",""));
        nativeDaily=new NativeDailyFeed(this,recommendations,this::toast);
        nativeQishui=new NativeQishuiFeed(this,accounts,ONLINE,this::playlistVisible,
            (tracks,id,title,token,open)->playRecommendations(tracks,id,title,false,open,token),this::toast);
        webdav=new WebDavController(this,library,libraryState,sources,accounts,this::send);
        if(state!=null){
            lyricTrack=state.getString("lyricTrack", "");exportText=state.getString("exportText");
            pickerBusy=state.getBoolean("pickerBusy");replaceScriptId=state.getString("replaceScriptId", "");
        }
        if(state!=null&&state.getBoolean("importFromSettings"))importParent=NativeHomePolicy.Route.SETTINGS;
        launchLibrary(state);
    }

    private void launchLibrary(Bundle saved){
        final int serial=++libraryLaunch;
        NativeLibraryStartup screen=new NativeLibraryStartup(this,()->launchLibrary(saved),()->{
            if(!launchCurrent(serial))return;libraryLaunch++;showLegacy(NativeHomePolicy.Route.HOME,saved!=null&&saved.getBoolean(CLASSIC_VISIBLE)?saved:null);
        });
        applyUiTheme(false);setContentView(screen);
        FILES.execute(()->{
            boolean readable=true,exists=false;
            try{exists=!libraryState.read().isEmpty();}catch(IOException|JSONException|RuntimeException failure){readable=false;}
            NativeHomePolicy.Launch launch=NativeHomePolicy.launch(saved!=null&&saved.getBoolean(CLASSIC_VISIBLE),readable,exists);
            runOnUiThread(()->{
                if(!launchCurrent(serial))return;
                switch(launch){
                    case CLASSIC:case NATIVE:openLoadedLibrary(saved,launch==NativeHomePolicy.Launch.CLASSIC,true);break;
                    case READ_LEGACY:screen.reading();readInitialLibrary(serial,screen,saved);break;
                    case RECOVER:screen.unavailable();break;
                }
            });
        });
    }
    private boolean launchCurrent(int serial){return serial==libraryLaunch&&!isFinishing()&&!isDestroyed();}
    private void readInitialLibrary(int serial,NativeLibraryStartup screen,Bundle saved){
        legacyLocalReader.read(this,LegacyLocalReader.STARTUP,result->FILES.execute(()->{
            if(serial!=libraryLaunch)return;
            boolean ready=false;
            try{libraryState.initializeLegacy(result);ready=!libraryState.read().isEmpty();}
            catch(IOException|JSONException|RuntimeException failure){Diagnostics.log("library-state","legacy_bootstrap_pending="+failure.getClass().getSimpleName());android.util.Log.w("TingyuBootstrap",failure.getClass().getSimpleName()+":"+failure.getMessage());}
            if(ready)applyLegacyLocal(result);
            boolean loaded=ready;
            runOnUiThread(()->{
                if(!launchCurrent(serial))return;
                if(loaded)openLoadedLibrary(saved,false,false);else screen.unavailable();
            });
        }));
    }
    private void openLoadedLibrary(Bundle saved,boolean classic,boolean checkExtras){
        webdav.libraryReady();
        if(classic)showLegacy(NativeHomePolicy.Route.HOME,saved);
        else if(saved!=null&&saved.getBoolean("nativeLocalBackupOpen"))showNativeLocalBackup();
        else if(saved!=null&&saved.getBoolean("nativeImportOpen"))showNativeImport();
        else showNativeHome(true);
        if(checkExtras)migrateLegacyLocal(null);
    }
    private boolean applyLegacyLocal(LegacyLocalReader.Result result){
        boolean saved=false;
        try{if(result.groups!=null)saved=libraryState.seedSourceGroups(result.groups.array());}
        catch(Exception failure){Diagnostics.log("library-state","source_groups_pending="+failure.getClass().getSimpleName());}
        try{if(result.downloads!=null)saved=libraryState.seedClearedDownloads(result.downloads.array())||saved;}
        catch(Exception failure){Diagnostics.log("library-state","download_records_pending="+failure.getClass().getSimpleName());}
        return saved;
    }
    private java.util.List<Library.Track> sourceGroupCandidates(){
        return searchReturn==null?Collections.emptyList():searchReturn.publicTracks();
    }
    private void migrateLegacyLocal(Runnable done){
        if(isFinishing()||isDestroyed())return;
        if(readingLegacyLocal){if(done!=null)toast("正在读取旧记录，请稍候。");return;}
        readingLegacyLocal=true;
        FILES.execute(()->{
            int requested=0;
            try{if(!libraryState.read().isEmpty()){
                try{if(libraryState.sourceGroups()==null)requested|=LegacyLocalReader.GROUPS;}catch(Exception ignored){}
                try{if(libraryState.clearedDownloads()==null)requested|=LegacyLocalReader.DOWNLOADS;}catch(Exception ignored){}
            }}catch(Exception ignored){}
            final int mask=requested;
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed())return;
                if(mask==0){readingLegacyLocal=false;if(done!=null)done.run();return;}
                legacyLocalReader.read(this,mask,result->FILES.execute(()->{
                    if(applyLegacyLocal(result))send("library-state", "");
                    runOnUiThread(()->{readingLegacyLocal=false;if(done!=null&&!isFinishing()&&!isDestroyed())done.run();});
                }));
            });
        });
    }
    @Override public void nativeBack(){runOnUiThread(this::onBackPressed);}
    @Override public void nativeOpen(NativeHomePolicy.Route route){runOnUiThread(()->nativeNavigate(route));}
    @Override public void nativeControl(String op,int value){controlPlayback(op,value);}
    @Override public void nativeSeek(String track,int value){
        if(track!=null&&track.matches("[a-z0-9-]{1,48}"))controlPlayback("seek",value,track);
    }
    @Override public void nativeClassic(String fragment){runOnUiThread(()->showLegacyFragment(fragment));}
    @Override public void nativeToast(String text){toast(text);}
    @Override public String nativeWebDavStatus(){return webdav==null?"{}":webdav.statusJson();}
    @Override public void nativeWebDavSave(String json){if(webdav!=null)webdav.saveInline(json);}
    @Override public void nativeWebDavPush(){webdav.backup(false,true);}
    @Override public void nativeWebDavPull(){if(webdav!=null)webdav.preview();}
    @Override public boolean nativeWebDavScopes(int mask,int autoMask){
        if(webdav.autoBackupEnabled()&&autoMask==0){toast("自动同步已开启，至少选择一项自动同步内容。");return false;}
        return webdav.options(mask,autoMask,webdav.autoBackupEnabled());
    }
    @Override public void nativeWebDavAuto(boolean enabled){webdav.options(webdav.manualMask(),webdav.automaticMask(),enabled);}
    @Override public void nativeWebDavPrivacy(boolean protect){secureWebDavInput(protect);}
    @Override public String nativeReportStatus(){return new NativeBridge().reportStatus();}
    @Override public void nativeWebDavInterval(int minutes){if(webdav!=null)webdav.interval(minutes);}
    @Override public boolean nativeCrossSource(){return sources.crossSource();}
    @Override public void nativeSetCrossSource(boolean enabled){sources.setCrossSource(enabled);}
    @Override public void nativePlayTrack(Library.Track track){if(track==null)return;runOnUiThread(()->{try{library.stage(java.util.Collections.singletonList(track));ArrayList<String> ids=new ArrayList<>();ids.add(track.id);startQueue(ids,track.id,false,"搜索","");}catch(Exception e){toast("无法播放这首歌。");}});}
    @Override public void nativePlay(String id){
        runOnUiThread(()->{Library.Track t=library.find(id);if(t==null){toast("曲目已不可用。");return;}ArrayList<String> ids=new ArrayList<>();ids.add(id);startQueue(ids,id,false,"搜索","");});
    }
    private void showLegacyFragment(String fragment){
        nativeHome=null;nativeLibrary=null;nativeDiscover=null;
        if(web==null)createLegacyWebView();
        applyUiTheme(false);setContentView(web);
        String target=HOME+(fragment==null||fragment.isEmpty()?"":"#"+fragment);
        if(!target.equals(web.getUrl()))web.loadUrl(target);
    }
    private NativeShell ensureShell(){if(nativeShell==null)nativeShell=new NativeShell(this,this::nativeNavigate,op->controlPlayback(op,0));return nativeShell;}
    private String nativeLibrarySnapshot(){try{return libraryState.snapshot();}catch(IOException|JSONException failure){return "";}}
    private JSONArray platformPlaylistSnapshot(){
        JSONArray out=new JSONArray();
        try{JSONObject state=new JSONObject(accounts.state());for(String platform:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS}){JSONObject account=state.optJSONObject(platform);if(account==null||!account.optBoolean("connected")||!AccountPlaylists.validOwner(account.optString("accountKey")))continue;JSONArray rows=libraryState.accountPlaylists(platform,account.optString("accountKey"));for(int i=0;rows!=null&&i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null)out.put(new JSONObject(row.toString()).put("platform",platform));}}
        }catch(Exception ignored){}
        return out;
    }
    private void showNativeHome(boolean onLaunch){
        if(isFinishing())return;
        nativeTrackReady=false;
        NativeHomeView screen=new NativeHomeView(this,this::nativeNavigate);
        applyUiTheme(false);showNativePage(screen,NativeHomePolicy.Route.HOME,true);nativeHome=screen;
        Diagnostics.log("ui-runtime","entry=native-home main_webview_created="+(web!=null));
        if(onLaunch){
            android.view.ViewTreeObserver observer=screen.getViewTreeObserver();
            observer.addOnDrawListener(new android.view.ViewTreeObserver.OnDrawListener(){
                private boolean drawn;
                @Override public void onDraw(){
                    if(drawn)return;drawn=true;
                    long elapsed=android.os.SystemClock.elapsedRealtime()-activityStartedMs;boolean created=web!=null;
                    screen.post(()->{
                        android.view.ViewTreeObserver attached=screen.getViewTreeObserver();
                        if(attached.isAlive())attached.removeOnDrawListener(this);
                        Diagnostics.log("perf","activity_to_native_home_draw_ms="+elapsed+" main_webview_created="+created);
                        if(nativeHome==screen&&!isFinishing())accounts.restore();
                    });
                }
            });
        }
        FILES.execute(()->{
            String initial=PlaybackService.state(MainActivity.this),mirror=nativeLibrarySnapshot();int liked=0;
            try{if(!mirror.isEmpty()){JSONObject app=new JSONObject(mirror).optJSONObject("library");JSONArray values=app==null?null:app.optJSONArray("liked");liked=values==null?0:values.length();}}catch(JSONException ignored){}
            int count=liked;
            runOnUiThread(()->{
                if(nativeHome!=screen||isFinishing())return;
                String latest=PlaybackService.stateText();bindNativePlayback(latest==null?initial:latest);screen.bindLibrary(count,mirror);
            });
        });
        homeDaily(screen);
        recommendations.load("netease",false,false,state->{
            if(nativeHome==screen){rememberRecommendedTerms(state.tracks());screen.bindCharts(state,(queue,id)->playRecommendations(queue,id,state.reply==null?"网易云公开榜单":state.reply.result.title,false,true));}
        });
    }
    private void homeDaily(NativeHomeView screen){
        recommendations.settings(prefs->{
            if(nativeHome==screen)recommendations.load(prefs.daily,true,false,feed->{if(nativeHome==screen)screen.bindDaily(prefs.daily,feed);});
        },error->{if(nativeHome==screen)screen.bindDaily("local",new RecommendationFeed.State(null,error,false));});
    }
    private NativeHomePolicy.Route nativeRoute(){return nativeShell==null?null:nativeShell.currentRoute();}
    private void nativeNavigate(NativeHomePolicy.Route route){
        if(route==NativeHomePolicy.Route.QUEUE){showNativeQueue();return;}
        if(nativePlayer!=null&&nativeRoute()==NativeHomePolicy.Route.PLAYER&&route!=NativeHomePolicy.Route.PLAYER){nativeLyrics.close();nativePlayerActions.close();}
        if(nativeSearch!=null&&nativeRoute()==NativeHomePolicy.Route.SEARCH&&route!=NativeHomePolicy.Route.SEARCH){nativeSearch.close();nativeSearch=null;}
        if(searchReturn!=null&&(route==NativeHomePolicy.Route.HOME||route==NativeHomePolicy.Route.DISCOVER||route==NativeHomePolicy.Route.LIBRARY)){searchReturn.close();searchReturn=null;}
        if(route==NativeHomePolicy.Route.HOME){showNativeHome(false);return;}
        if(route==NativeHomePolicy.Route.LIBRARY){showNativeLibrary();return;}
        if(route==NativeHomePolicy.Route.DISCOVER){showNativeDiscover();return;}
        if(route==NativeHomePolicy.Route.ROAM){showNativeDiscover();nativeDiscover.showRoam();return;}
        if(route==NativeHomePolicy.Route.CHARTS){showNativeCharts();return;}
        if(route==NativeHomePolicy.Route.PLAYER){showNativePlayer();return;}
        if(route==NativeHomePolicy.Route.WEBDAV){showNativeWebDav();return;}
        if(route==NativeHomePolicy.Route.WEBDAV_SCOPE){showNativeWebDavScope();return;}
        if(route==NativeHomePolicy.Route.LOCAL_BACKUP){showNativeLocalBackup();return;}
        if(route==NativeHomePolicy.Route.LOCAL_BACKUP_SCOPE){showNativeLocalBackupScope();return;}
        if(route==NativeHomePolicy.Route.SETTINGS){showNativeSettings();return;}
        if(route==NativeHomePolicy.Route.ACCOUNTS){showNativeAccounts();return;}
        if(route==NativeHomePolicy.Route.SOURCES){showNativeSources();return;}
        if(route==NativeHomePolicy.Route.PLAY_REPORTING){showNativePlayReporting();return;}
        if(route==NativeHomePolicy.Route.IMPORT){
            importParent=nativeShell!=null&&nativeShell.currentRoute()==NativeHomePolicy.Route.SETTINGS?NativeHomePolicy.Route.SETTINGS:NativeHomePolicy.Route.LIBRARY;
            showNativeImport();return;
        }
        if(route==NativeHomePolicy.Route.SCAN){showNativeScan();return;}
        if(route==NativeHomePolicy.Route.STORAGE){showNativeStorage();return;}
        if(route==NativeHomePolicy.Route.SEARCH){showNativeSearch();return;}
        if(route==NativeHomePolicy.Route.DAILY){showNativeDaily();return;}
        if(route==NativeHomePolicy.Route.DOWNLOADS){showNativeDownloads(false);return;}
        if(route==NativeHomePolicy.Route.LOCAL){showNativePlaylist(route,"local",NativeHomePolicy.Route.LIBRARY);return;}
        if(route==NativeHomePolicy.Route.LIKES){showNativePlaylist(route,"likes",NativeHomePolicy.Route.LIBRARY);return;}
        if(route==NativeHomePolicy.Route.RECENT){showNativePlaylist(route,"recent",NativeHomePolicy.Route.LIBRARY);return;}
        showLegacy(route,null);
    }
    private void showNativePage(View page,NativeHomePolicy.Route route,boolean chrome){if(route!=NativeHomePolicy.Route.ACCOUNTS&&nativeRoute()==NativeHomePolicy.Route.ACCOUNTS&&accounts!=null)accounts.dismissLogin();if(nativeAccountPlaylists!=null)nativeAccountPlaylists.close();if(route!=NativeHomePolicy.Route.PUBLIC_DETAIL)accountDetailRead++;if(nativePlayer!=null){nativeLyrics.close();nativePlayerActions.close();}nativeHome=null;nativeLibrary=null;nativeDiscover=null;nativePlayer=null;nativeSearch=null;NativeShell shell=ensureShell();shell.setChromeVisible(chrome);shell.setPage(page,route);if(shell.getParent()==null)setContentView(shell);}
    private void showNativeMenu(NativeMenuPage page,NativeHomePolicy.Route route){
        nativeHome=null;nativeLibrary=null;nativeDiscover=null;nativePlayer=null;
        NativeShell shell=ensureShell();shell.setChromeVisible(false);shell.setPage(page,route);setContentView(shell);
    }
    private void showNativeSearch(){
        NativeHomePolicy.Route from=nativeRoute();
        if(from==NativeHomePolicy.Route.DISCOVER)discoverReturn=nativeDiscover;
        searchParent=from==NativeHomePolicy.Route.DISCOVER||from==NativeHomePolicy.Route.LIBRARY||from==NativeHomePolicy.Route.DOWNLOADS?from:NativeHomePolicy.Route.HOME;
        if(nativeSearch!=null)nativeSearch.close();
        if(searchReturn!=null){searchReturn.close();searchReturn=null;}
        mountSearch(new NativeSearchPage(this,this,library,libraryState,sources,FILES,ONLINE,this::openSearchHit,this::recommendedSearchTerms));
    }
    private List<String> recommendedSearchTerms(){synchronized(recommendedSearchTerms){return new java.util.ArrayList<>(recommendedSearchTerms);}}
    private void rememberRecommendedTerms(List<Library.Track> tracks){
        synchronized(recommendedSearchTerms){recommendedSearchTerms.clear();for(Library.Track track:tracks){if(track==null)continue;if(track.title!=null&&!track.title.trim().isEmpty()&&!recommendedSearchTerms.contains(track.title.trim()))recommendedSearchTerms.add(track.title.trim());if(track.artist!=null&&!track.artist.trim().isEmpty()&&!recommendedSearchTerms.contains(track.artist.trim()))recommendedSearchTerms.add(track.artist.trim());if(recommendedSearchTerms.size()>=4)break;}}
    }
    private void mountSearch(NativeSearchPage page){
        applyUiTheme(false);showNativePage(page,NativeHomePolicy.Route.SEARCH,true);nativeSearch=page;page.shown();
        bindNativePlayback(PlaybackService.state(this));
    }
    private void openSearchHit(CatalogSearch.Hit hit,boolean menu){
        if(hit==null||nativeRoute()!=NativeHomePolicy.Route.SEARCH||nativeSearch==null)return;
        if(hit.track!=null){
            if("script".equals(hit.track.kind)){
                if(!menu&&playNativeMusicFree(hit.pluginResult,Collections.singletonList(hit.id),hit.id,hit.title)){searchReturn=nativeSearch;showNativePlayer();}
                return;
            }
            if(menu){catalogSongOptions(hit.track);return;}
            searchReturn=nativeSearch;nativePlayTrack(hit.track);showNativePlayer();return;
        }
        searchReturn=nativeSearch;
        if("local".equals(hit.platform)&&!hit.artist){
            showNativePlaylist("likes".equals(hit.id)?NativeHomePolicy.Route.LIKES:NativeHomePolicy.Route.OWNED_PLAYLIST,hit.id,NativeHomePolicy.Route.SEARCH);
            return;
        }
        openPublicDetail(hit,NativeHomePolicy.Route.SEARCH);
    }
    private void openPublicDetail(CatalogSearch.Hit hit,NativeHomePolicy.Route parent){
        detailHit=hit;scriptDetail=null;boolean script=hit.pluginEntity!=null;
        NativePlaylistPage page=new NativePlaylistPage(this,this,script?"script-browse":"browse",hit.artist?"歌手":"歌单详情",hit.title,
            script?"MusicFree · 仅播放":"local".equals(hit.platform)?"已加入曲目":PlatformCatalog.name(hit.platform),this::playlistAction);
        nativePlaylist=page;playlistParent=parent;applyUiTheme(false);showNativePage(page,NativeHomePolicy.Route.PUBLIC_DETAIL,true);
        loadPublicDetail(page);bindNativePlayback(PlaybackService.state(this));
    }
    private void loadPublicDetail(NativePlaylistPage page){
        CatalogSearch.Hit hit=detailHit;if(hit==null||page.refreshing())return;
        if(hit.pluginEntity!=null){loadMusicFreeDetail(page,hit);return;}
        if(hit.localTracks!=null){page.bindBrowse(hit.title,hit.localTracks,hit.artwork,"显示「已加入曲目」中的作品。");return;}
        page.loading();ONLINE.execute(()->{
            try{
                AudiusCatalog.Result result=CatalogRequests.publicDetail(hit.platform,hit.id,hit.title,hit.artist);
                String note=(result.skipped>0?"另有 "+result.skipped+" 首未能读取。":"")
                    +(PlatformCatalog.KG.equals(hit.platform)&&!hit.artist?"仅含酷狗官网公开预览，可能不是完整歌单。":"");
                runOnUiThread(()->{if(nativePlaylist==page&&detailHit==hit&&!isDestroyed())page.bindBrowse(result.title.isEmpty()?hit.title:result.title,result.tracks,result.cover.isEmpty()?hit.artwork:result.cover,note);});
            }catch(Exception failure){
                String reason=PublicHttps.message(failure,"暂时无法读取作品，请重试。");
                runOnUiThread(()->{if(nativePlaylist==page&&detailHit==hit&&!isDestroyed())page.failed(reason);});
            }
        });
    }
    private void loadMusicFreeDetail(NativePlaylistPage page,CatalogSearch.Hit hit){
        page.loading();sources.detailBrowse(hit.pluginEntity,result->runOnUiThread(()->{
            if(isFinishing()||isDestroyed()||nativePlaylist!=page||detailHit!=hit)return;
            if(!result.error.isEmpty()||!sources.browseCurrent(result)){
                if(scriptDetail!=null&&!sources.browseCurrent(scriptDetail)){
                    scriptDetail=null;page.clearRecommendation(hit.title,"MusicFree · 仅播放");
                }
                page.failed(result.error.isEmpty()?"插件已变更，请返回搜索重试。":result.error);return;
            }
            scriptDetail=result;page.bindBrowse(result.title.isEmpty()?hit.title:result.title,result.tracks,
                result.artwork.isEmpty()?hit.artwork:result.artwork,"插件曲目仅用于临时播放，不保存或下载。");
        }));
    }
    private boolean playNativeMusicFree(SourcePlugins.BrowseResult result,java.util.List<String> selected,String id,String origin){
        java.util.List<Library.Track> rows=sources.browseTracks(result,selected);ArrayList<String> ids=new ArrayList<>(PlaylistOrder.ids(rows));
        if(!ids.contains(id)){toast("插件曲目已失效或停用，请返回重新读取。");return false;}
        library.stage(rows);startQueue(ids,id,false,"MusicFree · "+origin,"");return true;
    }
    private void catalogSongOptions(Library.Track track){catalogSongOptions(track,()->true);}
    private void catalogSongOptions(Library.Track track,java.util.function.BooleanSupplier permitted){
        android.widget.LinearLayout rows=new android.widget.LinearLayout(this);rows.setOrientation(android.widget.LinearLayout.VERTICAL);
        android.widget.TextView details=new android.widget.TextView(this);
        details.setText(track.artist+" · "+NativePlayerPage.clock(track.duration));rows.addView(details);
        MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle(track.title).setView(rows).setNegativeButton("关闭",null).create();
        if(!"script".equals(track.kind))addSongOption(rows,"加入歌单或喜欢",()->{sheet.dismiss();if(permitted.getAsBoolean())previewTrackImport(PlaylistImporter.fromTracks(track.title,Collections.singletonList(track)),"",permitted);});
        if(PlatformCatalog.isReference(track)||track.kind.matches("audius|url|file|media"))addSongOption(rows,"下载",()->{
            sheet.dismiss();if(permitted.getAsBoolean()){library.stage(Collections.singletonList(track));downloadNativeSelection(Collections.singletonList(track.id));}else toast("账号已变化，未下载。");
        });
        sheet.show();
    }
    private void showNativeSettings(){
        NativeHomePolicy.Route from=nativeRoute();
        if(from==NativeHomePolicy.Route.PLAYER||from==NativeHomePolicy.Route.HOME||from==NativeHomePolicy.Route.LIBRARY)settingsParent=from;
        nativeSettings=new NativeSettingsPage(this,this,library,libraryState,FILES,this::chooseDownloadFolder,()->send("library-state",""));
        applyUiTheme(false);showNativePage(nativeSettings,NativeHomePolicy.Route.SETTINGS,false);
    }
    private void chooseDownloadFolder(){
        if(!pickerBusy)launchPicker(DOWNLOAD_FOLDER,"");else toast("请先完成当前文件选择。");
    }
    private JSONObject platformSnapshot(){try{return new JSONObject(accounts.state());}catch(JSONException unavailable){return new JSONObject();}}
    private void showNativeAccounts(){
        nativeAccounts=new NativeAccountsPage(this,this,this::nativeAccountAction,()->{
            importParent=NativeHomePolicy.Route.ACCOUNTS;showNativeImport();showPlaylistLinkImport();
        });
        nativeAccounts.bind(platformSnapshot());applyUiTheme(false);showNativePage(nativeAccounts,NativeHomePolicy.Route.ACCOUNTS,false);
    }
    private void nativeAccountAction(String platform,String action){
        if(nativeRoute()!=NativeHomePolicy.Route.ACCOUNTS||!PlatformCatalog.accountPlatform(platform))return;
        if("lists".equals(action)){openNativeAccountLists(platform);return;}
        if("authorize".equals(action)){
            JSONObject state=platformSnapshot().optJSONObject(platform);nativeAccounts.authorization(platform,state!=null&&state.optBoolean("stored"));return;
        }
        if("native-qr".equals(action)){
            if(!accounts.beginNativeQr(platform))nativeAccounts.message("未能开始扫码，请关闭其他授权窗口后重试。");return;
        }
        if("qq-qr".equals(action)||"qq-wechat-qr".equals(action)){
            if(!accounts.beginQqQr("qq-wechat-qr".equals(action)))nativeAccounts.message("未能开始扫码，请关闭其他授权窗口后重试。");return;
        }
        if("qishui-qr".equals(action)){
            if(!accounts.beginQishuiQr())nativeAccounts.message("未能开始扫码，请关闭其他授权窗口后重试。");return;
        }
        if("cookie".equals(action)){accounts.cookie(platform);return;}
        if("visit-site".equals(action)){
            String site=AccountAuthorizationPolicy.website(platform);if(site.isEmpty())return;
            try{
                startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(site)).addCategory(Intent.CATEGORY_BROWSABLE));
                nativeAccounts.message("打开平台官网不改变听屿的本机关联。");
            }catch(RuntimeException unavailable){nativeAccounts.message("没有可打开平台官网的应用。");}return;
        }
        if(AccountAuthorizationPolicy.personalTracks(platform,action)){
            AccountPlaylists.Scope scope=accounts.playlistScope(platform);
            if(scope==null||!scope.verified()){nativeAccounts.message("需要先重新验证此平台账号。");return;}
            openAccountDetail(scope,new JSONObject(),action);return;
        }
        if("verify".equals(action)){nativeAccounts.message("正在重新验证平台账号…");accounts.refresh(platform);return;}
        if("disconnect".equals(action)){
            AccountPlaylists.Scope selected=accounts.playlistScope(platform);
            if(selected==null){nativeAccounts.message("这个账号的状态已变化，请重新选择。");return;}
            android.widget.TextView details=new android.widget.TextView(this);details.setText("只解除听屿与该账号的本机关联。已导入的歌单与音频不删除，也不会退出平台 App。");
            new MiuixSheet.Builder(this).setTitle("断开 "+PlatformCatalog.name(platform)+"？").setView(details)
                .setNegativeButton("取消",null).setPositiveButton("确认断开",(d,w)->{
                    if(nativeRoute()!=NativeHomePolicy.Route.ACCOUNTS)return;
                    nativeAccounts.message("正在断开本机关联…");accounts.disconnect(selected);
                }).create().show();
        }
    }
    private void openNativeAccountLists(String platform){
        if(!nativeAccountPlaylists.open(platform))toast("此账号尚未验证，请到平台账号重新验证。");
    }
    private void openPlatformPlaylist(String platform,JSONObject row){
        AccountPlaylists.Scope scope=accounts.playlistScope(platform);if(scope==null){toast("请先验证平台账号。");return;}openAccountDetail(scope,row,"");
    }
    private void openAccountPlaylist(AccountPlaylists.Scope scope,JSONObject row){
        if(PlatformCatalog.songId(row.optString("id")))openAccountDetail(scope,row,"");
    }
    private void openAccountDetail(AccountPlaylists.Scope scope,JSONObject row,String kind){
        NativeHomePolicy.Route from=nativeRoute();boolean personal=!kind.isEmpty();
        if((from!=NativeHomePolicy.Route.ACCOUNTS&&from!=NativeHomePolicy.Route.LIBRARY)||!accounts.current(scope)||!scope.verified()
            ||personal&&!AccountAuthorizationPolicy.personalTracks(scope.platform,kind))return;
        String name=personal?AccountAuthorizationPolicy.personalTitle(kind):row.optString("title");
        NativePlaylistPage page=new NativePlaylistPage(this,this,"account-browse",personal?"平台内容":"个人歌单",name,PlatformCatalog.name(scope.platform),this::playlistAction);
        accountDetailScope=scope;accountDetailRow=row;accountDetailKind=kind;nativePlaylist=page;playlistParent=from;applyUiTheme(false);
        showNativePage(page,NativeHomePolicy.Route.PUBLIC_DETAIL,true);loadAccountDetail(page);bindNativePlayback(PlaybackService.state(this));
    }
    private boolean accountDetailCurrent(NativePlaylistPage page,AccountPlaylists.Scope scope){
        return page==nativePlaylist&&"account-browse".equals(page.key)&&scope==accountDetailScope&&accounts.current(scope);
    }
    private void clearAccountDetail(NativePlaylistPage page){
        accountDetailRead++;page.finishSelection();page.clearRecommendation("平台内容","账号授权已变更");
        page.failed("请返回平台账号，重新验证或同步。");
    }
    private void loadAccountDetail(NativePlaylistPage page){
        AccountPlaylists.Scope expected=accountDetailScope;JSONObject row=accountDetailRow;String kind=accountDetailKind;
        if(!playlistVisible(page)||row==null)return;
        if(!accountDetailCurrent(page,expected)){clearAccountDetail(page);return;}
        int request=++accountDetailRead;page.loading();
        ONLINE.execute(()->{
            try{
                if(request!=accountDetailRead||!accounts.current(expected))return;
                AudiusCatalog.Result result=kind.isEmpty()?accounts.detail(expected,row.optString("id"),PlatformCatalog.MAX_TRACKS):
                    accounts.accountTracks(expected,kind,PlatformCatalog.MAX_BROWSE_TRACKS);
                runOnUiThread(()->{
                    if(request!=accountDetailRead||!playlistVisible(page)||!accountDetailCurrent(page,expected))return;
                    String title=kind.isEmpty()?(result.title.isEmpty()?row.optString("title"):result.title):AccountAuthorizationPolicy.personalTitle(kind);
                    page.bindBrowse(title,result.tracks,result.cover.isEmpty()?row.optString("cover"):result.cover,
                        "从当前已验证账号读取；不会修改平台上的内容。");
                });
            }catch(Exception unavailable){runOnUiThread(()->{
                if(request!=accountDetailRead||!playlistVisible(page))return;
                if(!accountDetailCurrent(page,expected))clearAccountDetail(page);else page.failed("未能读取账号内容，请检查网络或重新验证后重试。");
            });}
        });
    }
    private void showNativeSources(){
        sourcesFromPlayer=nativeRoute()==NativeHomePolicy.Route.PLAYER;
        nativeSources=new NativeSourcesPage(this,this,sources,FILES,this::chooseNativeSourceFile,chrome->{
            if(nativeRoute()==NativeHomePolicy.Route.SOURCES){nativeShell.setChromeVisible(chrome);if(chrome)bindNativePlayback(PlaybackService.state(this));}
        });
        applyUiTheme(false);showNativePage(nativeSources,NativeHomePolicy.Route.SOURCES,false);
    }
    private boolean sourcesVisible(NativeSourcesPage page){
        return page!=null&&page==nativeSources&&nativeRoute()==NativeHomePolicy.Route.SOURCES&&page.isAttachedToWindow()&&!isFinishing()&&!isDestroyed();
    }
    private void chooseNativeSourceFile(NativeSourcesPage page,SourcePlugins.EditTarget target){
        if(!sourcesVisible(page))return;
        if(pickerBusy){toast("请先完成当前文件选择。");return;}
        int ticket=page.beginFilePick(target);if(ticket==0)return;
        nativeSourcePicker=page;nativeSourcePickerTicket=ticket;launchPicker(NATIVE_SOURCE,"");
        if(!pickerBusy){nativeSourcePicker=null;page.message("设备无法打开系统文件选择器。");}
    }
    private void showNativePlayReporting(){showNativePage(new NativePlayReportingPage(this,this),NativeHomePolicy.Route.PLAY_REPORTING,false);}
    private void showNativeImport(){
        NativeMenuPage page=new NativeMenuPage(this,this,"导入与备份","本机音乐、公开歌单与本地备份");
        page.section("导入本机音乐").row("扫描本机音乐","系统已识别的音乐",R.drawable.ic_search,()->openScan(NativeHomePolicy.Route.IMPORT))
            .row("选择音频文件","从系统文件选择器导入",R.drawable.ic_plus,()->launchPicker(AUDIO,""))
            .row("选择音乐文件夹","导入该目录及子目录",R.drawable.ic_plus,()->launchPicker(AUDIO_FOLDER,""));
        page.section("导入歌单").row("从公开链接导入","网易云、QQ 音乐、汽水等",R.drawable.ic_music,this::showPlaylistLinkImport)
            .row("选择歌单文件","听屿 JSON 备份或 M3U",R.drawable.ic_upload,()->launchPicker(COLLECTION,""));
        page.section("备份与还原").row("本地备份","导出或导入歌单备份",R.drawable.ic_download,this::showNativeLocalBackup)
            .row("WebDAV","配置连接、拉取或推送加密备份",R.drawable.ic_settings,()->nativeOpen(NativeHomePolicy.Route.WEBDAV));
        showNativeMenu(page,NativeHomePolicy.Route.IMPORT);
    }
    private void showPlaylistLinkImport(){
        NativeSongImport.showLink(this,(text,platform,done)->ONLINE.execute(()->{
            try{
                PlaylistImporter.Draft draft=PlaylistImporter.fromPublic(PlatformCatalog.importPlaylist(text,platform));
                runOnUiThread(()->done.accept(draft,null));
            }catch(Exception failure){
                String message=PublicHttps.message(failure,"暂时无法读取该歌单，请检查网络或换个链接。");
                runOnUiThread(()->done.accept(null,message));
            }
        }),this::previewTrackImport);
    }
    private void previewTrackImport(PlaylistImporter.Draft draft){previewTrackImport(draft,"");}
    private void previewTrackImport(PlaylistImporter.Draft draft,String targetHint){previewTrackImport(draft,targetHint,()->true);}
    private void previewTrackImport(PlaylistImporter.Draft draft,String targetHint,java.util.function.BooleanSupplier permitted){
        NativeHomePolicy.Route origin=nativeRoute();
        if(origin!=NativeHomePolicy.Route.IMPORT&&origin!=NativeHomePolicy.Route.SEARCH&&origin!=NativeHomePolicy.Route.PUBLIC_DETAIL&&origin!=NativeHomePolicy.Route.DAILY||draft.choices.isEmpty())return;
        FILES.execute(()->{
            try{
                JSONObject app=new JSONObject(libraryState.read());
                runOnUiThread(()->{
                    if(nativeRoute()!=origin||isFinishing()||isDestroyed()||!permitted.getAsBoolean())return;
                    new NativeSongImport(this,draft,app,targetHint,(target,picks,done)->FILES.execute(()->{
                        try{
                            if(!permitted.getAsBoolean())throw new IOException("平台账号已变化，未导入任何曲目。");
                            PlaylistImporter.Result result=PlaylistImporter.commit(library,libraryState,draft,target,picks);
                            send("library-state","");
                            runOnUiThread(()->{
                                done.accept(null);
                                if(nativeRoute()==origin&&!isFinishing()&&!isDestroyed()){
                                    if(nativeSearch!=null){nativeSearch.close();nativeSearch=null;}
                                    if(searchReturn!=null){searchReturn.close();searchReturn=null;}
                                    if("likes".equals(result.key))nativeNavigate(NativeHomePolicy.Route.LIKES);else openOwnedPlaylist(result.key);
                                }
                                toast(result.added>0?"导入完成 · 新增 "+result.added+" 首":"所选歌曲已存在，没有重复添加。");
                            });
                        }catch(IOException failure){
                            String reason=failure.getMessage();runOnUiThread(()->done.accept(reason==null||reason.isEmpty()?"无法保存所选曲目，请重试。":reason));
                        }
                        catch(JSONException|RuntimeException failure){runOnUiThread(()->done.accept("无法保存所选曲目，请重试。"));}
                    })).show();
                });
            }catch(IOException|JSONException failure){toast("无法读取本机歌单，请重试。");}
        });
    }
    private void openScan(NativeHomePolicy.Route parent){scanParent=parent;showNativeScan();}
    private void showNativeScan(){
        applyUiTheme(false);
        nativeScan=new NativeScanPage(this,this::onBackPressed,this::beginScan,()->launchPicker(AUDIO,""),()->showNativePlaylist(NativeHomePolicy.Route.LOCAL,"local",scanParent==NativeHomePolicy.Route.LOCAL?NativeHomePolicy.Route.LIBRARY:NativeHomePolicy.Route.SCAN),this::addScannedSelection);
        showNativePage(nativeScan,NativeHomePolicy.Route.SCAN,false);
        if(scanBusy)nativeScan.busy();else if(scanBatch!=null)nativeScan.results(scanBatch);
    }
    private boolean nativeScanVisible(){return nativeScan!=null&&nativeScan.isAttachedToWindow()&&nativeScan.isShown();}
    private void showNativeStorage(){
        applyUiTheme(false);showNativePage(new NativeStoragePage(this,this,library,libraryState,FILES,()->send("library-state","")),NativeHomePolicy.Route.STORAGE,false);
    }
    private boolean downloadsVisible(){return nativeDownloads!=null&&nativeRoute()==NativeHomePolicy.Route.DOWNLOADS&&!isFinishing()&&!isDestroyed();}
    private void showNativeDownloads(boolean restore){
        NativeHomePolicy.Route from=nativeRoute();
        if(!restore&&from!=NativeHomePolicy.Route.SEARCH&&from!=NativeHomePolicy.Route.DOWNLOADS)
            downloadsParent=from==NativeHomePolicy.Route.STORAGE?NativeHomePolicy.Route.STORAGE:NativeHomePolicy.Route.LIBRARY;
        if(nativeDownloads==null)nativeDownloads=new NativeDownloadsPage(this,this,library,libraryState,FILES,this::chooseDownloadFolder,
             this::migrateLegacyLocal,id->downloadNativeSelection(Collections.singletonList(id)),
            (rows,id)->playRecommendations(rows,id,"下载",false,false),()->send("library-state",""));
        applyUiTheme(false);showNativePage(nativeDownloads,NativeHomePolicy.Route.DOWNLOADS,true);bindNativePlayback(PlaybackService.state(this));
    }
    private void showNativeDaily(){showNativePlaylist(NativeHomePolicy.Route.DAILY,"daily",NativeHomePolicy.Route.HOME);}
    private void openOwnedPlaylist(String key){showNativePlaylist(NativeHomePolicy.Route.OWNED_PLAYLIST,key,NativeHomePolicy.Route.LIBRARY);}
    private void showNativePlaylist(NativeHomePolicy.Route route,String key,NativeHomePolicy.Route parent){
        String label="我的音乐",title="本地音乐",sub="设备音频、已导入链接与已下载歌曲";
        switch(route){
            case DAILY: label="每日推荐";title="每日推荐";sub="读取推荐来源…";break;
            case DOWNLOADS:title="下载";sub="本应用保存的文件";break;
            case LIKES:title="我喜欢的音乐";sub="本地音乐库";break;
            case RECENT:title="最近播放";sub="本机播放记录";break;
            case OWNED_PLAYLIST:label="我的歌单";title="歌单";sub="本地歌单";break;
            default:break;
        }
        NativePlaylistPage page=new NativePlaylistPage(this,this,key,label,title,sub,this::playlistAction);
        nativePlaylist=page;playlistParent=parent;applyUiTheme(false);showNativePage(page,route,true);loadPlaylist(page);
        bindNativePlayback(PlaybackService.state(this));
    }
    private static boolean playlistRoute(NativeHomePolicy.Route route){
        return route==NativeHomePolicy.Route.LOCAL||route==NativeHomePolicy.Route.OWNED_PLAYLIST||route==NativeHomePolicy.Route.LIKES
            ||route==NativeHomePolicy.Route.RECENT||route==NativeHomePolicy.Route.DAILY||route==NativeHomePolicy.Route.PUBLIC_DETAIL;
    }
    private boolean playlistVisible(NativePlaylistPage page){return page==nativePlaylist&&playlistRoute(nativeRoute())&&!isFinishing()&&!isDestroyed();}
    private void loadPlaylist(NativePlaylistPage page){
        if(page.key.matches("browse|qishui-feed|script-browse|account-browse"))return;
        if("daily".equals(page.key)){nativeDaily.show(page);return;}
        String startingTitle=page.title();
        FILES.execute(()->{
            try{
                String stamp=libraryState.read();JSONObject app=stamp.isEmpty()?new JSONObject():new JSONObject(stamp);
                String key=page.key,name=startingTitle;java.util.List<Library.Track> tracks=new ArrayList<>();
                java.util.Set<String> hidden=new java.util.HashSet<>(stringRows(app.optJSONArray("hiddenLocal")));
                java.util.LinkedHashMap<String,Library.Track> catalog=new java.util.LinkedHashMap<>();
                JSONArray rows=new JSONArray(library.listJson());
                for(int i=0;i<rows.length();i++){
                    JSONObject row=rows.getJSONObject(i);Library.Track track=library.find(row.optString("id"));if(track==null)continue;
                    catalog.put(track.id,track);
                    if("local".equals(key)&&!hidden.contains(track.id)&&PlaylistOrder.local(track.kind,row.optBoolean("offline")))tracks.add(track);
                }
                JSONArray ids=null;
                if("likes".equals(key))ids=app.optJSONArray("liked");
                else if("recent".equals(key)){
                    ids=new JSONArray();JSONArray played=new JSONArray(library.playedJson());
                    for(int i=0;i<played.length();i++){
                        JSONObject item=played.optJSONObject(i);if(item==null)continue;
                        String id=item.optString("id");Library.Track song=library.find(id);if(song!=null){catalog.putIfAbsent(id,song);ids.put(id);}
                    }
                    JSONArray saved=app.optJSONArray("recent");for(String id:stringRows(saved))ids.put(id);
                }else if(!key.matches("local|daily")){
                    JSONObject owned=LibraryStateStore.findPlaylist(app,key);if(owned==null)throw new IOException("歌单已不存在");
                    name=owned.optString("title",name);ids=owned.optJSONArray("tracks");
                }
                java.util.Set<String> distinct=new java.util.LinkedHashSet<>(stringRows(ids));
                for(String id:distinct){Library.Track track=catalog.get(id);if(track!=null)tracks.add(track);}
                JSONObject manual=app.optJSONObject("manual");java.util.List<String> order=stringRows(manual==null?null:manual.optJSONArray(key));
                String label=name;runOnUiThread(()->{if(playlistVisible(page))page.bind(label,tracks,order,!hidden.isEmpty(),stamp);});
            }catch(IOException|JSONException|RuntimeException failure){
                runOnUiThread(()->{if(playlistVisible(page))page.failed("暂时无法读取这份歌单");});
            }
        });
    }
    private static java.util.List<String> stringRows(JSONArray rows){
        java.util.List<String> ids=new ArrayList<>();
        for(int i=0;rows!=null&&i<rows.length();i++){String id=rows.optString(i);if(id.matches("[a-z0-9-]{1,48}"))ids.add(id);}
        return ids;
    }
    private void playlistAction(NativePlaylistPage page,String action,java.util.List<String> ids){
        if(!playlistVisible(page))return;
        if("script-browse".equals(page.key)){
            if("reload".equals(action)){loadPublicDetail(page);return;}
            if(("play".equals(action)||"play-open".equals(action))&&ids.size()>1
                &&playNativeMusicFree(scriptDetail,ids.subList(1,ids.size()),ids.get(0),page.title())&&"play-open".equals(action))showNativePlayer();
            return;
        }
        boolean qishui="qishui-feed".equals(page.key);
        if(qishui){
            if("reload".equals(action)){nativeQishui.reload(page);return;}
            if("feed-more".equals(action)){nativeQishui.nextBatch(page);return;}
            if(!action.startsWith("selection-")&&!nativeQishui.permitted(page)){toast("请返回发现并重新选择汽水模式。");return;}
            if("play".equals(action)||"play-open".equals(action)){nativeQishui.play(page,ids,"play-open".equals(action));return;}
        }
        boolean account="account-browse".equals(page.key);AccountPlaylists.Scope expected=accountDetailScope;
        if(account&&!action.startsWith("selection-")&&!accountDetailCurrent(page,expected)){clearAccountDetail(page);return;}
        boolean recommendations=qishui||account||page.key.matches("browse|daily");
        if(recommendations){
            if("recommendation-source".equals(action)&&"daily".equals(page.key)){nativeDaily.choose(page);return;}
            if("reload".equals(action)){if("daily".equals(page.key))nativeDaily.reload(page);else if(account)loadAccountDetail(page);else loadPublicDetail(page);return;}
            if("add".equals(action)||"like".equals(action)||"browse-import".equals(action)){
                previewTrackImport(PlaylistImporter.fromTracks(page.title(),page.tracksFor(ids)),"like".equals(action)?"likes":"",
                    ()->!account||accountDetailCurrent(page,expected));return;
            }
            if("more".equals(action)){
                java.util.List<Library.Track> picked=page.tracksFor(ids);
                if(!picked.isEmpty())catalogSongOptions(picked.get(0),()->!account||accountDetailCurrent(page,expected));return;
            }
            if("download".equals(action)&&ids.size()<=400)library.stage(page.tracksFor(ids));
        }
        switch(action){
            case "selection-on":nativeShell.setChromeVisible(false);return;
            case "selection-off":nativeShell.setChromeVisible(true);return;
            case "reload":loadPlaylist(page);return;
            case "scan":openScan(NativeHomePolicy.Route.LOCAL);return;
            case "pick":launchPicker(AUDIO,"");return;
            case "restore-hidden":editPlaylist(page,()->{libraryState.restoreHiddenTracks();return "已恢复隐藏的歌曲。";},false);return;
            default:if(ids.isEmpty())return;
        }
        switch(action){
            case "play":case "play-open":
                if(ids.size()<2)return;
                if(recommendations)library.stage(page.tracksFor(ids.subList(1,ids.size())));
                ArrayList<String> queue=new ArrayList<>();for(String id:ids.subList(1,ids.size()))if(library.find(id)!=null)queue.add(id);
                if(!queue.contains(ids.get(0))){toast("曲目已不可用。");return;}
                startQueue(queue,ids.get(0),false,page.title(),"");if("play-open".equals(action))showNativePlayer();return;
            case "add":chooseCollection(page,ids);return;
            case "like":editPlaylist(page,()->"已加入喜欢 "+libraryState.changeTracks("likes",ids,true)+" 首。",false);return;
            case "more":showNativeSongOptions(page,ids.get(0));return;
            case "remove":confirmCollectionRemoval(page,ids,false);return;
            case "download":downloadNativeSelection(ids);return;
            case "order":String orderStamp=page.stamp();editPlaylist(page,()->{libraryState.saveTrackOrder(page.key,ids,orderStamp);return "已保存歌曲顺序。";},false);return;
            default:break;
        }
    }
    private void editPlaylist(NativePlaylistPage page,java.util.concurrent.Callable<String> work,boolean finishSelection){
        FILES.execute(()->{
            try{
                String message=work.call();send("library-state","");
                runOnUiThread(()->{if(playlistVisible(page)){if(finishSelection)page.finishSelection();loadPlaylist(page);}toast(message);});
            }catch(IOException failure){toast(failure.getMessage());runOnUiThread(()->{if(playlistVisible(page))loadPlaylist(page);});}
            catch(Exception failure){toast("曲库未能保存，请重试。");}
        });
    }
    private void chooseCollection(NativePlaylistPage page,java.util.List<String> ids){
        try{
            String raw=libraryState.read();JSONArray lists=new JSONObject(raw).getJSONArray("playlists");
            android.widget.LinearLayout rows=new android.widget.LinearLayout(this);rows.setOrientation(android.widget.LinearLayout.VERTICAL);
            MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle("加入歌单 · 已选 "+ids.size()+" 首").setView(rows).setNegativeButton("取消",null).create();
            for(int i=0;i<lists.length();i++){
                JSONObject row=lists.getJSONObject(i);String id=row.getString("id");if(id.equals(page.key))continue;
                addSongOption(rows,row.optString("title"),()->{sheet.dismiss();editPlaylist(page,()->"已添加 "+libraryState.changeTracks(id,ids,true)+" 首。",false);});
            }
            addSongOption(rows,"新建歌单",()->{sheet.dismiss();askNewPlaylist(ids);});sheet.show();
        }catch(IOException|JSONException invalid){toast("无法读取歌单，请重试。");}
    }
    private void askNewPlaylist(java.util.List<String> ids){
        android.widget.EditText name=new android.widget.EditText(this);name.setSingleLine(true);name.setHint("歌单名称");
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(32)});
        MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle("新建歌单").setView(name).setNegativeButton("取消",null).setPositiveButton("创建歌单",null).create();
        sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String title=name.getText().toString().trim();if(title.isEmpty()){name.setError("请输入歌单名称。");return;}
            v.setEnabled(false);
            FILES.execute(()->{
                try{String key=libraryState.createPlaylist(title,ids);send("library-state","");
                    runOnUiThread(()->{if(sheet.isShowing()){sheet.dismiss();openOwnedPlaylist(key);}toast("已创建歌单。");});
                }catch(IOException|JSONException failure){runOnUiThread(()->{v.setEnabled(true);toast(failure instanceof IOException?failure.getMessage():"未能保存歌单。");});}
            });
        });sheet.show();
    }
    private void confirmCollectionRemoval(NativePlaylistPage page,java.util.List<String> ids,boolean downloaded){
        boolean copy=downloaded||"downloads".equals(page.key),local="local".equals(page.key)&&!copy;
        if(copy&&ids.size()>400){toast("请每次选不超过 400 首歌曲。");return;}
        android.widget.TextView detail=new android.widget.TextView(this);
        detail.setText("已选 "+ids.size()+" 首。"+(copy?"仅删除听屿保存的离线副本，不删除原始文件。":local?"只在本地列表中隐藏，可用「恢复隐藏歌曲」撤回；不删除文件。":"只从当前歌单移除，不影响其他歌单或原文件。"));
        new MiuixSheet.Builder(this).setTitle(copy?"移除下载副本？":"移除歌曲？").setView(detail).setNegativeButton("取消",null).setPositiveButton("确认移除",(d,w)->{
            if(copy){removeOfflineCopies(ids);page.finishSelection();}
            else editPlaylist(page,()->{int count=libraryState.changeTracks(page.key,ids,false);return local?"已隐藏 "+count+" 首。":"已移除 "+count+" 首。";},true);
        }).create().show();
    }
    private void showNativeSongOptions(NativePlaylistPage page,String id){
        java.util.List<String> chosen=Collections.singletonList(id);
        FILES.execute(()->{
            try{
                Library.Track track=library.find(id);if(track==null)throw new IOException();
                JSONObject app=new JSONObject(libraryState.read());boolean liked=stringRows(app.optJSONArray("liked")).contains(id);
                String location=library.downloadLocation(track);boolean owned=LibraryStateStore.findPlaylist(app,page.key)!=null;
                runOnUiThread(()->{
                    if(!playlistVisible(page))return;
                    android.widget.LinearLayout rows=new android.widget.LinearLayout(this);rows.setOrientation(android.widget.LinearLayout.VERTICAL);
                    android.widget.TextView detail=new android.widget.TextView(this);detail.setText(track.artist+" · "+NativePlayerPage.clock(track.duration)+(location.isEmpty()?"":"\n已下载 · "+location));rows.addView(detail);
                    MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle(track.title).setView(rows).setNegativeButton("关闭",null).create();
                    addSongOption(rows,liked?"取消喜欢":"加入喜欢",()->{sheet.dismiss();editPlaylist(page,()->{libraryState.changeTracks("likes",chosen,!liked);return liked?"已取消喜欢。":"已加入喜欢。";},false);});
                    addSongOption(rows,"加入歌单",()->{sheet.dismiss();chooseCollection(page,chosen);});
                    if(!location.isEmpty())addSongOption(rows,"删除下载副本",()->{sheet.dismiss();confirmCollectionRemoval(page,chosen,true);},true);
                    else if(PlatformCatalog.isReference(track)||track.kind.matches("audius|url|file|media"))addSongOption(rows,"下载",()->{sheet.dismiss();downloadNativeSelection(chosen);});
                    if(owned)addSongOption(rows,"移出当前歌单",()->{sheet.dismiss();confirmCollectionRemoval(page,chosen,false);},true);
                    if("local".equals(page.key))addSongOption(rows,"移除",()->{sheet.dismiss();confirmCollectionRemoval(page,chosen,false);},true);
                    sheet.show();
                });
            }catch(IOException|JSONException failure){toast("曲目已不可用。");}
        });
    }
    private void addSongOption(android.widget.LinearLayout rows,String label,Runnable action){addSongOption(rows,label,action,false);}
    private void addSongOption(android.widget.LinearLayout rows,String label,Runnable action,boolean destructive){
        int drawable=destructive?R.drawable.ic_trash:label.contains("喜欢")?R.drawable.ic_heart:label.contains("歌单")?R.drawable.ic_plus:label.contains("下载")?R.drawable.ic_download:label.contains("移出")||label.contains("移除")||label.contains("删除")?R.drawable.ic_trash:R.drawable.ic_chevron;
        android.widget.LinearLayout row=new android.widget.LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setMinimumHeight(MiuixSheet.dp(this,52));row.setPadding(MiuixSheet.dp(this,10),MiuixSheet.dp(this,4),MiuixSheet.dp(this,10),MiuixSheet.dp(this,4));
        android.widget.ImageView icon=new android.widget.ImageView(this);icon.setImageResource(drawable);icon.setColorFilter(destructive?0xffa92338:0xff2e5bc7);row.addView(icon,new android.widget.LinearLayout.LayoutParams(MiuixSheet.dp(this,20),MiuixSheet.dp(this,20)));
        android.widget.TextView text=new android.widget.TextView(this);text.setText(label);text.setTextSize(14);text.setTextColor(destructive?0xffa92338:0xff19202b);android.widget.LinearLayout.LayoutParams tp=new android.widget.LinearLayout.LayoutParams(0,-2,1);tp.setMarginStart(MiuixSheet.dp(this,12));row.addView(text,tp);
        row.setOnClickListener(v->action.run());rows.addView(row,new android.widget.LinearLayout.LayoutParams(-1,-2));
    }
    private void removeOfflineCopies(java.util.List<String> ids){
        FILES.execute(()->{
            int removed=0,failed=0;
            for(int i=0;i<Math.min(400,ids.size());i++)try{
                String id=ids.get(i);if(library.removeCache(id)){DownloadTasks.forget(id);removed++;}
            }catch(IOException|RuntimeException error){failed++;}
            send("library","");toast("已移除 "+removed+" 首下载"+(failed>0?"，"+failed+" 首失败":""));
        });
    }
    private int queueOfflineCopies(java.util.List<String> ids){
        int queued=0;
        for(int i=0;i<Math.min(400,ids.size());i++){
            String id=ids.get(i);Library.Track t=library.find(id);
            if(t==null)synchronized(onlineCandidates){t=onlineCandidates.get(id);}
            if(t==null||!(PlatformCatalog.isReference(t)||t.kind.matches("audius|file|media|url")))continue;
            Library.Track track=t;DownloadTasks.Task job=DownloadTasks.queue(track.id,track.title,track.artist);if(job==null)continue;
            queued++;DOWNLOAD_IO.execute(()->downloadTrack(track,job));
        }
        if(queued>0)send("download-tasks","");
        toast(queued>0?"已加入下载："+queued+" 首。可在「我的 → 下载」查看。":"没有可加入的新下载，或歌曲已在队列中。");return queued;
    }
    private void downloadTrack(Library.Track track,DownloadTasks.Task job){
        job.start();
        try{
            boolean wifiOnly=libraryState.wifiOnly();
            boolean online=PlatformCatalog.isReference(track)||"audius".equals(track.kind);
            if(online)library.rememberNetwork(java.util.Collections.singletonList(track));
            boolean wrote=false;
            if(!library.hasOffline(track)){
                if(online||"url".equals(track.kind))library.requireDownloadNetwork(wifiOnly);
                if(online){
                    String url,headers="";
                    if("audius".equals(track.kind))url=AudiusCatalog.stream(track.source);
                    else{
                        PlatformCatalog.Media media=PlatformCatalog.media(track,PlatformAccounts.availableSession(MainActivity.this,track.kind),PlaybackService.quality(MainActivity.this));
                        if(media==null)throw new IOException("平台没有给出可保存的音频。");
                        url=media.url;headers=media.headers;
                    }
                    if(url==null||url.isEmpty())throw new IOException("平台没有给出可保存的音频。");
                    wrote=library.cacheResolved(track.id,url,headers,wifiOnly,job);
                }else wrote=library.cache(track.id,wifiOnly,job);
            }
            String destination=library.downloadLocation(track);
            if(destination.isEmpty())throw new IOException("保存后未能打开下载文件，请检查保存目录。");
            job.finish(destination);
            if(wrote)try{if(libraryState.revealDownload(track.id))send("library-state","");}
            catch(IOException|JSONException failure){toast("音频已保存，但未能恢复下载列表记录，可在本地音乐中播放。");}
            send("library","");
        }catch(Exception error){job.fail(DownloadTasks.failure(error));send("download-tasks","");}
    }
    private void downloadNativeSelection(java.util.List<String> ids){
        if(ids.size()>400){toast("请每次选不超过 400 首歌曲。");return;}
        FILES.execute(()->queueOfflineCopies(ids));
    }
    private void showNativeWebDav(){
        applyUiTheme(false);
        nativeWebDav=new NativeWebDavPage(this,this);
        showNativePage(nativeWebDav,NativeHomePolicy.Route.WEBDAV,false);
    }
    private void showNativeWebDavScope(){
        try{
            nativeWebDavScope=new NativeBackupScopePage(this,this,new JSONObject(webdav.statusJson()));
            showNativePage(nativeWebDavScope,NativeHomePolicy.Route.WEBDAV_SCOPE,false);
        }catch(JSONException invalid){toast("无法读取同步范围。");}
    }
    private boolean nativeLocalBackupVisible(){return nativeShell!=null&&nativeShell.currentRoute()==NativeHomePolicy.Route.LOCAL_BACKUP;}
    private int localBackupMask(){
        try{return libraryState.localBackupMask();}catch(IOException|JSONException failure){return 1;}
    }
    private void showNativeLocalBackup(){
        applyUiTheme(false);
        nativeLocalBackup=new NativeLocalBackupPage(this,this::onBackPressed,localBackupMask(),this::showNativeLocalBackupScope,
            ()->{if(!preparingLocalBackup)launchPicker(LOCAL_IMPORT,"");},this::exportNativeLocalBackup);
        nativeLocalBackup.setStatus(webdav.statusJson());
        showNativePage(nativeLocalBackup,NativeHomePolicy.Route.LOCAL_BACKUP,false);
    }
    private void showNativeLocalBackupScope(){
        NativeBackupScopePage page=new NativeBackupScopePage(this,this,localBackupMask(),mask->{
            try{libraryState.saveLocalBackupMask(mask);send("library-state","");return true;}
            catch(IOException|JSONException failure){toast("未能保存备份范围。");return false;}
        });
        showNativePage(page,NativeHomePolicy.Route.LOCAL_BACKUP_SCOPE,false);
    }
    private void exportNativeLocalBackup(){
        if(pickerBusy||preparingLocalBackup)return;
        int mask=localBackupMask();
        if(mask!=1){webdav.exportLocal(mask,this::saveLocalBackup);return;}
        preparingLocalBackup=true;
        FILES.execute(()->{
            try{
                String payload=LegacyPlaylistBackup.exportLists(new JSONObject(libraryState.read()),new JSONArray(library.listJson())).toString(2);
                if(payload.getBytes(StandardCharsets.UTF_8).length>TEXT_LIMIT){toast("歌单文件超过 512 KB，请减少备份内容。");return;}
                runOnUiThread(()->{
                    if(!nativeLocalBackupVisible()||isFinishing()||pickerBusy)return;
                    exportText=payload;launchPicker(EXPORT,"听屿歌单.json");
                });
            }catch(JSONException|RuntimeException failure){toast("无法生成歌单备份，请稍后重试。");}
            catch(IOException failure){toast("无法读取本机曲库，请稍后重试。");}
            finally{runOnUiThread(()->preparingLocalBackup=false);}
        });
    }
    private void previewPlainBackup(String text,NativeHomePolicy.Route owner)throws JSONException{
        LegacyPlaylistBackup.Preview preview=LegacyPlaylistBackup.parse(text,new JSONArray(library.listJson()));
        runOnUiThread(()->{
            if(nativeRoute()!=owner||isFinishing()||isDestroyed())return;
            new NativeLegacyBackupPreview(this,preview,chosen->FILES.execute(()->{
                try{
                    libraryState.importPlaylists(chosen);send("library-state","");
                    runOnUiThread(()->{if(nativeRoute()==owner&&!isFinishing()&&!isDestroyed())showNativeLibrary();toast("已导入所选内容。");});
                }catch(IOException failure){toast(failure.getMessage());}
                catch(JSONException failure){toast("无法保存备份中的歌单。");}
            })).show();
        });
    }
    private void showBackupRestore(JSONObject preview){
        int available=preview.optInt("mask",0)&15;
        String token=preview.optString("token");
        if(available==0||token.isEmpty())return;
        new NativeBackupSelection(this,available,available&1).showRestore(this,preview.optBoolean("local"),mask->webdav.restore(token,mask));
    }
    private void showNativeQueue(){
        if(isFinishing()||isDestroyed()||nativeRoute()==null)return;
        if(nativeQueue==null)nativeQueue=new NativeQueuePage(this,library::find,this::editNativeQueue,this::queueBatch,
            ()->nativeNavigate(NativeHomePolicy.Route.LIBRARY));
        nativeQueue.open(queueFrame());
    }
    private JSONObject queueFrame(){
        try{return new JSONObject(PlaybackService.state(this));}catch(JSONException invalid){return new JSONObject();}
    }
    private boolean editNativeQueue(PlaybackQueue.Frame expected,String op,java.util.List<String> ids,String target){
        if(isFinishing()||isDestroyed())return false;
        try{
            boolean updated=PlaybackService.editNativeQueue(this,expected,op,ids,target);
            bindNativePlayback(PlaybackService.state(this));return updated;
        }catch(RuntimeException failure){return false;}
    }
    private void queueBatch(String op,java.util.List<Library.Track> rows,java.util.function.Consumer<String> done){
        NativeQueuePage sheet=nativeQueue;
        if(sheet==null||!sheet.isShowing()){done.accept(null);return;}
        FILES.execute(()->{
            try{
                if("download".equals(op)){
                    int count=queueOfflineCopies(PlaylistOrder.ids(rows));
                    runOnUiThread(()->done.accept(count>0?"已加入下载 "+count+" 首，可在下载列表查看进度。":null));return;
                }
                PlaylistImporter.Draft draft=PlaylistImporter.fromTracks("播放队列",rows);
                if("like".equals(op)){
                    PlaylistImporter.Result saved=PlaylistImporter.commit(library,libraryState,draft,"likes",draft.choices);
                    send("library-state","");runOnUiThread(()->done.accept(saved.added>0?"已加入喜欢 "+saved.added+" 首。":"所选曲目已在喜欢中。"));return;
                }
                JSONObject app=new JSONObject(libraryState.read());
                runOnUiThread(()->{
                    if(nativeQueue!=sheet||!sheet.isShowing()||isFinishing()||isDestroyed()){done.accept(null);return;}
                    new NativeSongImport(this,draft,app,"",(target,picked,result)->FILES.execute(()->{
                        try{
                            PlaylistImporter.Result saved=PlaylistImporter.commit(library,libraryState,draft,target,picked);send("library-state","");
                            runOnUiThread(()->{done.accept(saved.added>0?"已加入歌单 "+saved.added+" 首。":"所选曲目已在歌单中。");result.accept(null);});
                        }catch(Exception failure){runOnUiThread(()->result.accept(PublicHttps.message(failure,"未能保存选中的歌曲。")));}
                    })).show(()->done.accept(null));
                });
            }catch(Exception failure){toast(PublicHttps.message(failure,"未能处理选中的曲目。"));runOnUiThread(()->done.accept(null));}
        });
    }
    private void showNativePlayer(){showNativePlayer(false);}
    private void showNativePlayer(boolean returnFromSettings){
        if(isFinishing())return;
        if(!returnFromSettings){playerFromDownloads=nativeRoute()==NativeHomePolicy.Route.DOWNLOADS;
            playerPlaylistFrom=playlistRoute(nativeRoute())?nativeRoute():null;}
        NativePlayerPage screen=new NativePlayerPage(this,this,nativeLyrics,nativePlayerActions);
        applyUiTheme(true);showNativePage(screen,NativeHomePolicy.Route.PLAYER,false);nativePlayer=screen;nativeLyrics.attach(screen);nativePlayerActions.attach(screen);
        String snapshot=PlaybackService.state(this);
        try{JSONObject row=new JSONObject(snapshot==null?"{}":snapshot);String id=row.optString("id");Library.Track track=id.isEmpty()?null:library.find(id);bindFullPlayer(screen,track,row);}catch(JSONException ignored){screen.bind(null,"idle",0,0);}
    }
    private void showNativeDiscover(){
        if(isFinishing())return;
        boolean reuse=discoverReturn!=null;
        NativeDiscoverView page=reuse?discoverReturn:new NativeDiscoverView(this,this,recommendations,
            (tracks,id,origin)->playRecommendations(tracks,id,origin,true,false),this::openDiscoveryList,this::openRoamPlaylist,ONLINE,this::openQishuiMode,this::openQishuiSigner,accounts.connected(PlatformCatalog.QS)&&accounts.hasSigner());
        discoverReturn=null;applyUiTheme(false);showNativePage(page,NativeHomePolicy.Route.DISCOVER,true);nativeDiscover=page;
        page.resumeFeeds();bindNativePlayback(PlaybackService.state(this));
    }
    private void openRoamPlaylist(java.util.List<Library.Track> tracks){
        if(nativeRoute()!=NativeHomePolicy.Route.DISCOVER||tracks==null||tracks.isEmpty())return;
        discoverReturn=nativeDiscover;NativePlaylistPage page=new NativePlaylistPage(this,this,"roam","聚合漫游","聚合漫游","多平台推荐，交替接着听",this::playlistAction);
        page.bindBrowse("聚合漫游",tracks,"","多平台推荐，交替接着听");nativePlaylist=page;playlistParent=NativeHomePolicy.Route.DISCOVER;applyUiTheme(false);showNativePage(page,NativeHomePolicy.Route.PUBLIC_DETAIL,true);bindNativePlayback(PlaybackService.state(this));
    }
    private void openQishuiSigner(){new NativeBridge().askSigner();}
    private void openQishuiMode(QishuiMode mode,boolean playNow){
        if(nativeRoute()!=NativeHomePolicy.Route.DISCOVER)return;
        PlatformAccounts.QishuiScope scope=accounts.connected(PlatformCatalog.QS)&&accounts.hasSigner()?accounts.qishuiScope():null;
        if(mode.personal&&scope==null){toast("请先验证汽水账号，再选择按口味推荐。");nativeNavigate(NativeHomePolicy.Route.ACCOUNTS);return;}
        discoverReturn=nativeDiscover;
        NativePlaylistPage page=new NativePlaylistPage(this,this,"qishui-feed","汽水推荐","汽水 · "+mode.title,mode.description,this::playlistAction);
        nativePlaylist=page;playlistParent=NativeHomePolicy.Route.DISCOVER;applyUiTheme(false);showNativePage(page,NativeHomePolicy.Route.PUBLIC_DETAIL,true);
        nativeQishui.open(mode,scope,page,playNow);bindNativePlayback(PlaybackService.state(this));
    }
    private void openDiscoveryList(CatalogSearch.Hit hit){
        if(nativeRoute()!=NativeHomePolicy.Route.DISCOVER)return;
        discoverReturn=nativeDiscover;openPublicDetail(hit,NativeHomePolicy.Route.DISCOVER);
    }
    private void showNativeCharts(){
        if(chartsPage==null)chartsPage=new NativeChartsPage(this,this::onBackPressed,()->loadCharts(true),hit->{
            if(nativeRoute()==NativeHomePolicy.Route.CHARTS)openPublicDetail(hit,NativeHomePolicy.Route.CHARTS);
        });
        applyUiTheme(false);showNativePage(chartsPage,NativeHomePolicy.Route.CHARTS,true);loadCharts(false);bindNativePlayback(PlaybackService.state(this));
    }
    private void loadCharts(boolean refresh){
        NativeChartsPage view=chartsPage;
        recommendations.load("netease",false,refresh,feed->{if(chartsPage==view&&!isDestroyed())view.bind(feed);});
    }
    private void playRecommendations(java.util.List<Library.Track> tracks,String id,String origin,boolean radio,boolean open){
        playRecommendations(tracks,id,origin,radio,open,"");
    }
    private void playRecommendations(java.util.List<Library.Track> tracks,String id,String origin,boolean radio,boolean open,String feedToken){
        java.util.List<String> request=PlaylistOrder.queueRequest(PlaylistOrder.ids(tracks),id);
        if(request.isEmpty()){toast("这批推荐曲目已不可用。");return;}
        ArrayList<String> queue=new ArrayList<>(request.subList(1,request.size()));
        java.util.Set<String> ids=new java.util.HashSet<>(queue);ArrayList<Library.Track> staged=new ArrayList<>();
        for(Library.Track track:tracks)if(ids.contains(track.id))staged.add(track);
        library.stage(staged);startQueue(queue,id,radio,origin,feedToken);if(open)showNativePlayer();
    }
    private void showPlaylistManager(){
        if(isFinishing())return;
        LinearLayout body=new LinearLayout(this);body.setOrientation(LinearLayout.VERTICAL);
        MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle("编辑歌单").setView(body).setNegativeButton("关闭",null).create();
        try{JSONArray rows=new JSONObject(libraryState.read()).optJSONArray("playlists");
            for(int i=0;rows!=null&&i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;String id=row.optString("id"),name=row.optString("title");if(id.isEmpty()||name.isEmpty())continue;
                LinearLayout line=new LinearLayout(this);line.setOrientation(LinearLayout.HORIZONTAL);line.setGravity(android.view.Gravity.CENTER_VERTICAL);line.setMinimumHeight(MiuixSheet.dp(this,56));
                TextView label=new TextView(this);label.setText(name);label.setTextSize(15);label.setTextColor(0xff19202b);line.addView(label,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1));
                Button rename=new Button(this);rename.setText("重命名");MiuixSheet.styleButton(rename,false);rename.setOnClickListener(v->{sheet.dismiss();renamePlaylist(id,name);});line.addView(rename,new LinearLayout.LayoutParams(MiuixSheet.dp(this,76),MiuixSheet.dp(this,40)));
                Button remove=new Button(this);remove.setText("删除");MiuixSheet.styleButton(remove,false);remove.setTextColor(0xffa92327);remove.setOnClickListener(v->{sheet.dismiss();deletePlaylist(id,name);});line.addView(remove,new LinearLayout.LayoutParams(MiuixSheet.dp(this,64),MiuixSheet.dp(this,40)));
                body.addView(line);
            }}catch(Exception ignored){}
        if(body.getChildCount()==0){TextView empty=new TextView(this);empty.setText("还没有可编辑的歌单。");empty.setTextSize(14);empty.setTextColor(0xff596575);body.addView(empty);}
        sheet.show();
    }
    private void renamePlaylist(String id,String oldName){
        EditText input=new EditText(this);input.setText(oldName);input.setSelectAllOnFocus(true);input.setSingleLine(true);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle("重命名歌单").setView(input).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{String name=input.getText().toString().trim();if(name.isEmpty()){input.setError("请输入歌单名称。");return;}sheet.dismiss();try{libraryState.renamePlaylist(id,name);showNativeLibrary();}catch(Exception e){toast(PublicHttps.message(e,"重命名失败。"));}});sheet.show();
    }
    private void deletePlaylist(String id,String name){
        MiuixSheet sheet=new MiuixSheet.Builder(this).setTitle("删除歌单").setView(new TextView(this){{setText("仅删除「"+name+"」这个歌单，不删除下载的音频文件。");setTextSize(14);setTextColor(0xff19202b);setLineSpacing(MiuixSheet.dp(MainActivity.this,4),1);}}).setNegativeButton("取消",null).setPositiveButton("确认删除",(d,w)->{try{libraryState.deletePlaylist(id);showNativeLibrary();}catch(Exception e){toast(PublicHttps.message(e,"删除失败。"));}}).create();sheet.show();
    }
    private void showNativeLibrary(){
        if(isFinishing())return;
        NativeLibraryView screen=new NativeLibraryView(this,this::nativeNavigate,this::nativeHomeControl,this::leaveNativeHome,this::openOwnedPlaylist,()->askNewPlaylist(Collections.emptyList()),this::showPlaylistManager,this::openPlatformPlaylist);
        screen.bindPlatformAccounts(platformSnapshot(),this::openNativeAccountLists,platformPlaylistSnapshot());
        nativeLibrary=screen;nativeHome=null;nativeDiscover=null;
        applyUiTheme(false);NativeShell shell=ensureShell();shell.setChromeVisible(true);shell.setPage(screen,NativeHomePolicy.Route.LIBRARY);setContentView(shell);
        FILES.execute(()->{
            String mirror=nativeLibrarySnapshot(),cat="[]";int downloads=0,connected=0;
            try{cat=library.listJson();JSONArray rows=new JSONArray(cat);for(int i=0;i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row==null)continue;String kind=row.optString("kind");if(row.optBoolean("offline")&&!"demo".equals(kind))downloads++;}
                JSONObject state=new JSONObject(accounts.state());for(String key:new String[]{"netease","qq","qishui"})if(state.optJSONObject(key)!=null&&state.optJSONObject(key).optBoolean("connected"))connected++;
            }catch(Exception ignored){}
            final String snapshot=PlaybackService.state(MainActivity.this);final String mirrorNow=mirror;final int downloadsNow=downloads,connectedNow=connected;
            runOnUiThread(()->{if(nativeLibrary!=screen||isFinishing())return;screen.bind(mirrorNow,downloadsNow,connectedNow);String id="";try{id=new JSONObject(snapshot==null?"{}":snapshot).optString("id");}catch(JSONException ignored){}Library.Track track=id.isEmpty()?null:library.find(id);screen.bindPlayback(track,id.isEmpty()?"idle":"paused");});
        });
    }
    private void bindFullPlayer(NativePlayerPage screen,Library.Track track,JSONObject row){
        screen.bind(track,row.optString("status"),row.optLong("position",0),row.optLong("duration",0));screen.playbackMode(row.optString("mode"));
        nativePlayerActions.bind(screen,track,row);
    }
    private void bindNativePlayback(String snapshot){
        if(nativeShell==null||!nativeShell.isAttachedToWindow())return;
        try{
            JSONObject row=new JSONObject(snapshot);String id=row.optString("id");
            if(nativeQueue!=null&&nativeQueue.watching())nativeQueue.bind(row);
            Library.Track track=id.isEmpty()?null:library.find(id);nativeTrackReady=track!=null;
            if(nativeHome!=null)nativeHome.bindPlayback(track,row.optString("status"),row.optLong("position",0));
            if(nativeLibrary!=null)nativeLibrary.bindPlayback(track,row.optString("status"));
            if(nativePlaylist!=null)nativePlaylist.playbackChanged();
            if(nativeDiscover!=null)nativeDiscover.playback(row);
            nativeShell.bindPlayback(track,row.optString("status"),row.optLong("position",0),row.optLong("duration",0));
            if(nativePlayer!=null&&nativePlayer.isAttachedToWindow()){
                bindFullPlayer(nativePlayer,track,row);
            }
        }catch(JSONException invalid){nativeTrackReady=false;if(nativeHome!=null)nativeHome.bindPlayback(null,"idle",0);if(nativeLibrary!=null)nativeLibrary.bindPlayback(null,"idle");if(nativeDiscover!=null)nativeDiscover.playback(new JSONObject());}
    }
    private void nativeHomeControl(String op){
        if(nativeTrackReady)controlPlayback(op,0);
        else if("toggle".equals(op))showLegacy(NativeHomePolicy.Route.LIBRARY,null);
    }
    private void leaveNativeHome(){
        showLegacy(NativeHomePolicy.Route.HOME,null);
    }
    private void showLegacy(NativeHomePolicy.Route route,Bundle state){
        nativeHome=null;nativeLibrary=null;nativeDiscover=null;
        if(web==null)createLegacyWebView();
        applyUiTheme(route==NativeHomePolicy.Route.PLAYER);
        setContentView(web);
        if(state!=null&&web.restoreState(state)!=null)return;
        String target=HOME+(route==NativeHomePolicy.Route.HOME?"":"#"+route.fragment);
        if(!target.equals(web.getUrl()))web.loadUrl(target);
    }
    private void createLegacyWebView(){
        Diagnostics.log("ui-runtime","create=legacy-main-webview");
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
                    Library.Track track=library.find(id),candidate;
                    synchronized (onlineCandidates) { candidate=onlineCandidates.get(id); }
                    if (candidate!=null && (track==null || track.artwork.isEmpty())) track=candidate;
                    if (track==null||"script".equals(track.kind)) {
                        Library.Track plugin=sources.artwork(id);if(plugin!=null)track=plugin;
                    }
                    if (track==null) { try { return artwork.responseById(id); } catch (IOException e) { return denied(); } }
                    try { return artwork.response(track); } catch(IOException e) { return denied(); }
                }
                if (path.matches("/cover/[a-z0-9-]{1,48}/source[.]jpg")) {
                    try { return artwork.responseSource(path.split("/")[2]); } catch(IOException e) { return denied(); }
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
        boolean classic=web!=null&&web.isAttachedToWindow();state.putBoolean(CLASSIC_VISIBLE,classic);
        state.putBoolean("nativeLocalBackupOpen",nativeLocalBackupVisible());
        state.putBoolean("nativeImportOpen",nativeRoute()==NativeHomePolicy.Route.IMPORT);
        state.putBoolean("importFromSettings",importParent==NativeHomePolicy.Route.SETTINGS);
        if(classic)web.saveState(state);
    }
    @Override public void onBackPressed() {
        if(nativeQueue!=null&&nativeQueue.isShowing()){nativeQueue.dismiss();return;}
        NativeHomePolicy.Route route=nativeRoute();
        if(route==NativeHomePolicy.Route.SOURCES){
            if(nativeSources!=null&&nativeSources.back())return;
            if(sourcesFromPlayer){sourcesFromPlayer=false;showNativePlayer(true);return;}
        }
        if(route==NativeHomePolicy.Route.STORAGE||route==NativeHomePolicy.Route.SOURCES||route==NativeHomePolicy.Route.ACCOUNTS||route==NativeHomePolicy.Route.PLAY_REPORTING){showNativeSettings();return;}
        if(route==NativeHomePolicy.Route.SETTINGS){if(settingsParent==NativeHomePolicy.Route.PLAYER)showNativePlayer(true);else nativeNavigate(settingsParent);return;}
        if(route==NativeHomePolicy.Route.CHARTS){nativeNavigate(NativeHomePolicy.Route.HOME);return;}
        if(downloadsVisible()){if(!nativeDownloads.back())nativeNavigate(downloadsParent);return;}
        if(nativeRoute()==NativeHomePolicy.Route.PLAYER&&playerFromDownloads){playerFromDownloads=false;showNativeDownloads(true);return;}
        if(nativeRoute()==NativeHomePolicy.Route.PLAYER&&playerPlaylistFrom!=null&&nativePlaylist!=null){
            applyUiTheme(false);showNativePage(nativePlaylist,playerPlaylistFrom,true);playerPlaylistFrom=null;
            if("account-browse".equals(nativePlaylist.key)){
                if(!accountDetailCurrent(nativePlaylist,accountDetailScope))clearAccountDetail(nativePlaylist);
                else if(nativePlaylist.refreshing())loadAccountDetail(nativePlaylist);
            }else loadPlaylist(nativePlaylist);return;
        }
        if(nativeRoute()==NativeHomePolicy.Route.PLAYER&&searchReturn!=null){restoreSearch();return;}
        if(nativePlaylist!=null&&playlistVisible(nativePlaylist)){
            if(!nativePlaylist.back()){
                if(playlistParent==NativeHomePolicy.Route.SEARCH&&searchReturn!=null)restoreSearch();else nativeNavigate(playlistParent);
            }
            return;
        }
        if(nativeRoute()==NativeHomePolicy.Route.SEARCH){nativeNavigate(searchParent);return;}
        if(nativeShell!=null&&nativeShell.currentRoute()==NativeHomePolicy.Route.IMPORT){nativeNavigate(importParent);return;}
        if(nativeShell!=null&&nativeShell.currentRoute()==NativeHomePolicy.Route.LOCAL_BACKUP_SCOPE){showNativeLocalBackup();return;}
        if(nativeLocalBackupVisible()){showNativeImport();return;}
        if(nativeScanVisible()){nativeNavigate(scanParent);return;}
        if(nativeWebDavScope!=null&&nativeWebDavScope.isShown()&&nativeWebDavScope.isAttachedToWindow()){showNativeWebDav();return;}
        if(nativeWebDav!=null&&nativeWebDav.isShown()&&nativeWebDav.isAttachedToWindow()){showNativeImport();return;}
        if(route!=null&&(nativeLibrary!=null||nativeDiscover!=null||nativePlayer!=null||nativeSearch!=null||nativePlaylist!=null)){showNativeHome(false);return;}
        if(nativeHome!=null||web==null||!web.isAttachedToWindow()){super.onBackPressed();return;}
        web.evaluateJavascript("Boolean(window.tingyuBack && window.tingyuBack())", value->{
            if(!"true".equals(value)&&!isFinishing()&&!isDestroyed())launchLibrary(null);
        });
    }
    private void restoreSearch(){NativeSearchPage page=searchReturn;searchReturn=null;mountSearch(page);}
    @Override protected void onDestroy() {
        libraryLaunch++;legacyLocalReader.close();
        if(nativeAccountPlaylists!=null)nativeAccountPlaylists.close();
        if(nativeQueue!=null){nativeQueue.close();nativeQueue=null;}
        if(nativeLyrics!=null)nativeLyrics.close();
        if(nativePlayerActions!=null)nativePlayerActions.close();
        if(nativeQishui!=null)nativeQishui.close();
        if(nativeSearch!=null)nativeSearch.close();
        if(searchReturn!=null)searchReturn.close();
        // The source instance is shared with the playback service; only this window's event sink goes away.
        if (sources != null) sources.unlisten(sourceEvents);
        if(webdav!=null)webdav.close();
        if (accounts!=null) accounts.close();
        if (web != null) { web.removeJavascriptInterface("TingyuNative"); web.destroy(); web = null; }
        super.onDestroy();
    }

    private void musicFreeSettingsChanged(){
        if(nativeSearch!=null)nativeSearch.pluginChanged();
        if(searchReturn!=null&&searchReturn!=nativeSearch)searchReturn.pluginChanged();
        if(nativePlaylist!=null&&"script-browse".equals(nativePlaylist.key)&&scriptDetail!=null&&!sources.browseCurrent(scriptDetail)){
            scriptDetail=null;nativePlaylist.clearRecommendation(nativePlaylist.title(),"MusicFree · 仅播放");
            nativePlaylist.failed("插件设置已变更，请返回搜索重新读取。");
        }
    }
    private void send(String name, String value) {
        runOnUiThread(() -> {
            if(nativeLyrics!=null&&nativeRoute()!=null&&"source-lyric".equals(name)){nativeLyrics.scriptLyrics(value);return;}
            if(nativeRoute()==NativeHomePolicy.Route.PLAYER&&("library-state".equals(name)||"webdav-restored".equals(name))){
                if(nativeLyrics!=null)nativeLyrics.refresh();if(nativePlayerActions!=null)nativePlayerActions.refreshCollection();
            }
            if(nativeSettings!=null&&nativeRoute()==NativeHomePolicy.Route.SETTINGS){
                if("download-dir".equals(name))nativeSettings.folderChanged(value);
                if("library-state".equals(name)||"webdav-restored".equals(name))nativeSettings.reload();
            }
            if(downloadsVisible()){
                if("download-dir".equals(name))nativeDownloads.folderChanged(value);
                if("download-tasks".equals(name))nativeDownloads.updateTasks();
                if("library".equals(name)||"library-state".equals(name)||"webdav-restored".equals(name)){nativeDownloads.reload();nativeDownloads.updateTasks();}
            }
            if("source-changed".equals(name)||"source-variables-saved".equals(name))musicFreeSettingsChanged();
            if(sourcesVisible(nativeSources)&&("source-changed".equals(name)||"source-error".equals(name)))
                nativeSources.changed(value,"source-error".equals(name));
            if("account-state".equals(name)){
                if(nativeAccountPlaylists!=null)nativeAccountPlaylists.accountChanged();
                if(nativeAccounts!=null&&nativeRoute()==NativeHomePolicy.Route.ACCOUNTS){nativeAccounts.bind(platformSnapshot());nativeAccounts.message("");}
                if(nativeLibrary!=null&&nativeRoute()==NativeHomePolicy.Route.LIBRARY)nativeLibrary.bindPlatformAccounts(platformSnapshot(),this::openNativeAccountLists,platformPlaylistSnapshot());
                if(nativePlaylist!=null&&"account-browse".equals(nativePlaylist.key)&&!accountDetailCurrent(nativePlaylist,accountDetailScope))clearAccountDetail(nativePlaylist);
            }
            if(nativeAccounts!=null&&nativeRoute()==NativeHomePolicy.Route.ACCOUNTS&&("account-error".equals(name)||"account-notice".equals(name)))nativeAccounts.message(value);
            if("account-state".equals(name)&&recommendations!=null){
                if(nativeQishui!=null)nativeQishui.accountChanged();
                recommendations.accountChanged();
                if(nativeHome!=null){nativeHome.clearPreviousAccount();homeDaily(nativeHome);}
                if(nativePlaylist!=null)nativeDaily.accountChanged(nativePlaylist);
            }
            if(nativeScanVisible()){
                switch(name){
                    case "scan-progress": nativeScan.progress(Integer.parseInt(value));return;
                    case "scan-complete": if(scanBatch!=null)nativeScan.results(scanBatch);return;
                    case "scan-error": nativeScan.idle(value);return;
                    case "scan-add-error": nativeScan.addFailed(value);return;
                    case "scan-added": nativeScan.added(value);send("library","");return;
                    default: break;
                }
            }
            if("library".equals(name)||"webdav-restored".equals(name)||"library-state".equals(name)){
                if(recommendations!=null){
                    recommendations.libraryChanged();
                    if(nativeHome!=null)homeDaily(nativeHome);
                    if(nativePlaylist!=null)nativeDaily.libraryChanged(nativePlaylist);
                    if(nativeDiscover!=null)nativeDiscover.libraryChanged();
                }
                if(nativePlaylist!=null&&playlistVisible(nativePlaylist))loadPlaylist(nativePlaylist);
                if(nativeSearch!=null&&nativeRoute()==NativeHomePolicy.Route.SEARCH)nativeSearch.refreshLocal();
            }
            boolean localBackup=nativeLocalBackupVisible()&&!isFinishing();
            boolean webDavVisible=nativeWebDav!=null&&nativeWebDav.isShown()&&nativeWebDav.isAttachedToWindow()&&!isFinishing();
            if("webdav-status".equals(name)){
                if(localBackup)nativeLocalBackup.setStatus(value);
                if(webDavVisible)nativeWebDav.setStatus(value);
            }else if("webdav-saved".equals(name)&&webDavVisible)nativeWebDav.saved("1".equals(value));
            else if("webdav-preview".equals(name)&&(localBackup||webDavVisible)){
                try{
                    JSONObject preview=new JSONObject(value);
                    if(preview.optBoolean("local")==localBackup){showBackupRestore(preview);return;}
                }catch(JSONException invalid){toast("无法读取备份预览。");return;}
            }
            if (web != null && !isFinishing()) {
                String url = web.getUrl();
                if (url != null && local(Uri.parse(url))) web.evaluateJavascript("window.tingyuEvent && window.tingyuEvent(" +
                    JSONObject.quote(name) + "," + JSONObject.quote(value == null ? "" : value) + ")", null);
            }
        });
    }
    private void applyUiTheme(boolean dark){
        int color=Color.parseColor(dark?"#132527":"#F4F5F7");
        getWindow().setStatusBarColor(color);getWindow().setNavigationBarColor(color);
        getWindow().getDecorView().setSystemUiVisibility(dark?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(web!=null&&nativeHome==null)web.setBackgroundColor(color);
    }
    private void controlPlayback(String op,int value){controlPlayback(op,value,null);}
    private void controlPlayback(String op,int value,String seekTrack){
        if(op==null||!op.matches("toggle|next|prev|seek|mode|sleep|stop"))return;
        runOnUiThread(()->{
            if(op.equals("mode")){PlaybackService.cycleMode(this);if(PlaybackService.stateText()==null)bindNativePlayback(PlaybackService.state(this));return;}
            if(op.equals("sleep")){PlaybackService.setSleep(value);return;}
            try{startService(new Intent(this,PlaybackService.class).setAction(PlaybackService.CONTROL).putExtra("op",op).putExtra("value",value).putExtra("seekTrack",seekTrack));}
            catch(RuntimeException e){toast("无法操作当前播放器。");}
        });
    }
    private void toast(String message) {
        runOnUiThread(() -> { if (!isFinishing()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); });
    }
    private boolean webDavSecureOwned;
    private void secureWebDavInput(boolean active){
        int flag=android.view.WindowManager.LayoutParams.FLAG_SECURE;
        if(active&&(getWindow().getAttributes().flags&flag)==0){getWindow().addFlags(flag);webDavSecureOwned=true;}
        else if(!active&&webDavSecureOwned){getWindow().clearFlags(flag);webDavSecureOwned=false;}
    }
    private java.io.File localBackupPending(){return new java.io.File(getCacheDir(),"tingyu-local-backup-pending.json");}
    private void saveLocalBackup(byte[] bytes){
        if(pickerBusy||isFinishing())return;
        FILES.execute(()->{
            try{java.nio.file.Files.write(localBackupPending().toPath(),bytes);
                runOnUiThread(()->{if(!pickerBusy&&!isFinishing())launchPicker(LOCAL_EXPORT,"听屿-加密备份.json");});
            }catch(IOException error){toast("无法准备本地备份文件。");}
        });
    }
    private boolean openPlayerLyricPicker(LyricTimeline.Ticket ticket,boolean folder){
        if(pickerBusy||isFinishing())return false;playerLyricPick=ticket;
        launchPicker(folder?PLAYER_LYRIC_FOLDER:PLAYER_LYRICS,"");
        if(!pickerBusy)playerLyricPick=null;return pickerBusy;
    }
    private void launchPicker(int request, String name) {
        if (pickerBusy) return;
        boolean folder = request == DOWNLOAD_FOLDER || request == LYRIC_FOLDER || request == AUDIO_FOLDER || request == PLAYER_LYRIC_FOLDER;
        Intent i = new Intent(folder ? Intent.ACTION_OPEN_DOCUMENT_TREE : (request == EXPORT || request == LOCAL_EXPORT) ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        if (folder) i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            | (request == DOWNLOAD_FOLDER ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0));
        else {
            i.addCategory(Intent.CATEGORY_OPENABLE);
            if (request == AUDIO) i.setType("audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            else if (request == EXPORT || request == LOCAL_EXPORT) i.setType("application/json").putExtra(Intent.EXTRA_TITLE, name);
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
        if (request < AUDIO || request > NATIVE_SOURCE || request == SCAN_AUDIO) return;
        pickerBusy = false;
        if(request==NATIVE_SOURCE){
            NativeSourcesPage page=nativeSourcePicker;int ticket=nativeSourcePickerTicket;nativeSourcePicker=null;nativeSourcePickerTicket=0;
            if(!sourcesVisible(page)||!page.acceptsFile(ticket))return;
            Uri chosen=result==RESULT_OK&&data!=null?data.getData():null;
            if(chosen==null){page.message("已取消文件选择，原配置未改动。");return;}
            if(!"content".equals(chosen.getScheme())){page.message("请选择系统文件选择器中的文档。");return;}
            page.message("正在读取所选脚本…");FILES.execute(()->{
                try{String text=readText(chosen,SourceVersions.MAX_SCRIPT).replaceFirst("^\ufeff","");
                    runOnUiThread(()->{if(sourcesVisible(page))page.previewFile(ticket,text);});
                }catch(Exception unavailable){runOnUiThread(()->{if(sourcesVisible(page)&&page.acceptsFile(ticket))page.message("未能读取脚本；请确认文件存在、未超出 4 MB 并重试。");});}
            });return;
        }
        if(request==PLAYER_LYRICS||request==PLAYER_LYRIC_FOLDER){
            LyricTimeline.Ticket ticket=playerLyricPick;playerLyricPick=null;
            nativeLyrics.picked(ticket,request==PLAYER_LYRIC_FOLDER,result==RESULT_OK&&data!=null?data.getData():null,data==null?0:data.getFlags());return;
        }
        final String payload = exportText, track = lyricTrack, replace = replaceScriptId;
        if (request == SOURCE) replaceScriptId="";
        if (request == EXPORT) exportText = null;
        if(request==LOCAL_EXPORT){
            Uri destination=result==RESULT_OK&&data!=null?data.getData():null;
            FILES.execute(()->{
                java.io.File file=localBackupPending();
                try{
                    if(destination==null||!"content".equals(destination.getScheme()))return;
                    if(!file.isFile()||file.length()<=0||file.length()>WebDavBackup.MAX)throw new IOException();
                    try(OutputStream out=getContentResolver().openOutputStream(destination,"wt")){
                        if(out==null)throw new IOException();java.nio.file.Files.copy(file.toPath(),out);
                    }
                    toast("已保存加密本地备份。");
                }catch(IOException|RuntimeException ignored){toast("无法保存本地备份，请重新导出。");}
                finally{try{java.nio.file.Files.deleteIfExists(file.toPath());}catch(IOException ignored){}}
            });return;
        }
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
        }else if(request==AUDIO_FOLDER){
            if(uri==null)return;
            FILES.execute(()->{
                int added=0,failed=0;
                try{for(Uri file:library.documents.audioFolder(uri,data.getFlags(),Library.TRACK_LIMIT)){
                    try{if(library.addFile(file,true))added++;}catch(IOException|RuntimeException invalid){failed++;}
                }}catch(IOException|RuntimeException unavailable){toast("无法读取所选文件夹，请重新选择。");return;}
                send("library","");toast("已从文件夹导入 "+added+" 首"+(failed>0?"，"+failed+" 首未加入":""));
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
            final boolean nativeBackup=request==LOCAL_IMPORT&&nativeLocalBackupVisible();
            final boolean nativeCollection=request==COLLECTION&&nativeRoute()==NativeHomePolicy.Route.IMPORT;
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
                            String text = LyricsLookup.imported(in,TEXT_LIMIT);
                            send("lyrics", new JSONObject().put("id", track).put("text", text).put("source", "手动导入").toString());
                        }
                    } else if(request==SOURCE){
                        String text=readText(uri,SourceVersions.MAX_SCRIPT).replaceFirst("^\uFEFF", "");
                        if(replace.isEmpty()&&(text.trim().startsWith("{")||text.trim().startsWith("[")))send("sources",text);
                        else sources.previewFile(text,replace);
                    } else if(request==LOCAL_IMPORT){
                        try(InputStream in=getContentResolver().openInputStream(uri)){
                            byte[] bytes=LyricsLookup.readBounded(in,WebDavBackup.MAX);
                            String text=LyricsLookup.decode(bytes);boolean encrypted=false;
                            try{encrypted="tingyu-webdav-v1".equals(new JSONObject(text).optString("format"));}catch(JSONException ignored){}
                            if(encrypted)runOnUiThread(()->webdav.previewLocal(bytes));
                            else if(bytes.length<=TEXT_LIMIT){
                                if(nativeBackup){
                                    try{previewPlainBackup(text,NativeHomePolicy.Route.LOCAL_BACKUP);}catch(JSONException invalid){toast("请选择听屿导出的 JSON 备份；M3U 请从「选择歌单文件」导入。");}
                                }else send("collection",text);
                            }
                            else toast("不是有效的加密备份，或旧版文件超过 512 KB。");
                        }
                    }else if(nativeCollection){
                        String text=readText(uri,TEXT_LIMIT).replaceFirst("^\uFEFF","");
                        if(text.trim().startsWith("{")){
                            try{previewPlainBackup(text,NativeHomePolicy.Route.IMPORT);}
                            catch(JSONException invalid){toast("不是有效的听屿歌单 JSON。加密文件请从「本地备份」导入。");}
                        }else try{
                            PlaylistImporter.Draft draft=PlaylistImporter.fromM3u(text,new JSONArray(library.listJson()));
                            runOnUiThread(()->{if(nativeRoute()==NativeHomePolicy.Route.IMPORT)previewTrackImport(draft);});
                        }catch(IOException invalid){toast(invalid.getMessage());}
                    }else send("collection",readText(uri,TEXT_LIMIT));
                } catch (IOException | JSONException | RuntimeException e) { toast(request==SOURCE?"无法读取脚本，或文件超过 4 MB。":"文件无法读取或写入，或超过 512 KB。"); }
            });
        }
    }
    private Library.Track sourceTrack(String id){
        if(id==null||!id.matches("[a-z0-9-]{1,48}"))return null;
        Library.Track track=library.find(id);
        if(track==null)synchronized(onlineCandidates){track=onlineCandidates.get(id);}
        return track;
    }
    private void beginScan(){
        if(scanBusy)return;
        if(nativeScanVisible())nativeScan.busy();
        if(library.hasAudioPermission())scanMusic();
        else requestPermissions(new String[]{Library.audioPermission()},SCAN_AUDIO);
    }
    private void addScannedSelection(java.util.Set<String> chosen){
        Library.ScanBatch batch=scanBatch;
        if(batch==null||chosen.isEmpty()){send("scan-add-error","扫描结果已过期，请重新扫描。");return;}
        FILES.execute(()->{
            try{
                if(scanBatch!=batch){send("scan-add-error","扫描结果已更新，请重新选择。");return;}
                int added=library.addScanned(batch,chosen);
                if(scanBatch==batch)scanBatch=null;
                send("scan-added","已加入 "+added+" 首本地音乐。");
            }catch(SecurityException e){send("scan-add-error","音频权限已关闭，未加入歌曲。");}
            catch(IOException e){send("scan-add-error",e.getMessage());}
            catch(RuntimeException e){send("scan-add-error","加入失败，听屿原列表未改动。");}
        });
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
    private PlatformCatalog.LyricText platformLyrics(Library.Track track)throws IOException,JSONException{return LyricsLookup.platform(this,track);}
    private void lookupLyrics(String id, boolean online) { lookupLyrics(id,online,null,null); }
    private void lookupLyrics(String id, boolean online,String newTitle,String newArtist) {
        Library.Track track=library.find(id);
        if(track==null)synchronized(onlineCandidates){track=onlineCandidates.get(id);}
        if(track==null){send("lyrics-error","曲目已不可用。");return;}
        try {
            int duration=track.duration;
            if(online){JSONObject player=new JSONObject(PlaybackService.state(this));if(id.equals(player.optString("id")))duration=player.optInt("duration",duration);}
            LyricsLookup.Match match=LyricsLookup.match(this,library,track,online,newTitle,newArtist,duration);
            if(!online||!match.text.isEmpty()){deliverLyrics(id,match.text,match.translation,match.source);return;}
            lyricDraft=new LyricDraft(id,match.hits);
            JSONArray rows=new JSONArray();for(int i=0;i<match.hits.size();i++)rows.put(match.hits.get(i).view(i));
            send("lyrics-candidates",new JSONObject().put("id",id).put("rows",rows).toString());
        } catch(Exception e){send("lyrics-error",PublicHttps.message(e,online?"歌词服务连接失败，请检查网络后重试。":"无法读取歌词文件夹，可重新选择或手动导入。"));}
    }
    private void startQueue(ArrayList<String> valid,String id,boolean radio,String origin,String queueFeed) {
        runOnUiThread(()->{
            if(isFinishing()||isDestroyed())return;
            Intent intent=PlaybackService.loadIntent(this,valid,id,radio,origin,queueFeed);
            Diagnostics.log("play","start service queue="+valid.size()+" id="+id+" origin="+origin);
            try { startForegroundService(intent); }
            catch(RuntimeException e){Diagnostics.log("play","start service failed: "+e);toast("无法启动播放，请让听屿保持在前台后重试。");}
        });
    }
    private void startScriptTrack(String id) { startQueue(new ArrayList<>(Collections.singletonList(id)),id,false,"自定义音源",""); }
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
        @JavascriptInterface public String playedTracks(){return library.playedJson();}
        @JavascriptInterface public String player() { return PlaybackService.state(MainActivity.this); }
        @JavascriptInterface public void scan() {runOnUiThread(MainActivity.this::beginScan);}
        @JavascriptInterface public String scanPage(int offset) {
            Library.ScanBatch batch = scanBatch;
            try { return batch == null ? "[]" : batch.page(offset); }
            catch (JSONException e) { return "[]"; }
        }
        @JavascriptInterface public void addScanned(String json){
            if(json==null||json.length()>80000){send("scan-add-error","扫描结果已过期，请重新扫描。");return;}
            try{
                JSONArray rows=new JSONArray(json);java.util.Set<String> chosen=new java.util.HashSet<>();
                for(int i=0;i<Math.min(rows.length(),Library.TRACK_LIMIT);i++){
                    String id=rows.optString(i);if(id.matches("[0-9a-f]{32}"))chosen.add(id);
                }
                addScannedSelection(chosen);
            }catch(JSONException invalid){send("scan-add-error","无效的扫描选择。");}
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
        @JavascriptInterface public void theme(boolean dark){runOnUiThread(()->{if(nativeHome==null)applyUiTheme(dark);});}
        @JavascriptInterface public void pick(String kind, String id) {
            if (kind == null) return;
            runOnUiThread(() -> {
                switch (kind) {
                    case "audio": launchPicker(AUDIO, ""); break;
                    case "audio-folder": launchPicker(AUDIO_FOLDER,""); break;
                    case "collection": launchPicker(COLLECTION, ""); break;
                    case "local-backup": launchPicker(LOCAL_IMPORT, ""); break;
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
        @JavascriptInterface public String saveSources(String text){return saveSources(text,100);}
        @JavascriptInterface public String savePlaylistSources(String text){return saveSources(text,Library.TRACK_LIMIT);}
        private String saveSources(String text,int limit) {
            try {
                if (text == null || text.length() > TEXT_LIMIT) throw new IOException("音源清单过大。");
                return new JSONObject().put("ids", library.saveUrls(new JSONArray(text),limit)).toString();
            } catch (IOException e) { return "{\"error\":" + JSONObject.quote(e.getMessage()) + "}"; }
            catch (JSONException | RuntimeException e) { return "{\"error\":\"音源清单格式不正确。\"}"; }
        }
        @JavascriptInterface public void publicCatalog(String kind, String value, int request) {
            ONLINE.execute(() -> {
                try {
                    if ("qishui-scenes".equals(kind)) {
                        send("public-catalog",new JSONObject().put("request",request).put("scenes",QishuiCar.scenes()).toString());
                        return;
                    } else if ("script-entity".equals(kind)) {
                        JSONObject selected=new JSONObject(value);
                        sources.entity(selected.optString("plugin"),selected.optString("type"),selected.optJSONObject("item"),request);
                        return;
                    }
                    CatalogRequests.Reply reply=CatalogRequests.readBridge(MainActivity.this,accounts,kind,value);
                    AudiusCatalog.Result result=reply.result;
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
                    JSONObject payload=new JSONObject().put("request",request).put("title",result.title).put("cover",art).put("entities",entities)
                        .put("skipped",result.skipped).put("personal",reply.personal).put("nextPage",result.nextPage).put("note",reply.note);
                    if(tracks.length()>200){
                        payload.put("trackCount",tracks.length());
                        for(int start=0;start<tracks.length();start+=100){
                            JSONArray part=new JSONArray();for(int i=start;i<Math.min(start+100,tracks.length());i++)part.put(tracks.opt(i));
                            send("public-catalog-part",new JSONObject().put("request",request).put("offset",start).put("tracks",part).toString());
                        }
                    }else payload.put("tracks",tracks);
                    send("public-catalog",payload.toString());
                } catch (Exception e) {
                    String error=PublicHttps.message(e,"暂时无法读取该音源，请检查网络或账号关联后重试。");
                    send("public-catalog", "{\"request\":" + request + ",\"error\":" + JSONObject.quote(error) + "}");
                }
            });
        }
        @JavascriptInterface public String keepPublic(String text) {
            try {
                if(text==null||text.length()>PlatformCatalog.MAX_TRACKS*52+2)throw new IOException("所选曲目清单超过本机容量。");
                JSONArray ids=new JSONArray(text);
                if(ids.length()<1||ids.length()>PlatformCatalog.MAX_TRACKS)throw new IOException("所选曲目超过本机曲库可容纳的数量。");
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
        @JavascriptInterface public String readLibraryState(){
            try{return libraryState.read();}catch(IOException|JSONException failure){return null;}
        }
        @JavascriptInterface public boolean writeLibraryState(String expected,String json){
            try{
                return expected!=null&&!expected.isEmpty()&&libraryState.replace(expected,json);
            }catch(IOException|JSONException failure){
                Diagnostics.log("library-state","save_failed="+failure.getClass().getSimpleName());
                return false;
            }
        }
        @JavascriptInterface public String logs() { return Diagnostics.shareableDump(); }
        @JavascriptInterface public void clearLogs() { Diagnostics.clear(); }
        @JavascriptInterface public void copyLogs() {
            String text = Diagnostics.shareableDump();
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
        @JavascriptInterface public boolean exclusivePlayback() { return PlaybackService.exclusivePlayback(MainActivity.this); }
        @JavascriptInterface public void setExclusivePlayback(boolean enabled) {
            runOnUiThread(() -> PlaybackService.setExclusivePlayback(MainActivity.this,enabled));
        }
        @JavascriptInterface public boolean reportOption(String option) { return PlaybackService.reportOption(MainActivity.this,option); }
        private String reportStatusJson(){
            JSONObject all=new JSONObject();
            try{for(String key:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS,PlayReportResult.QISHUI_HISTORY}){
                String platform=key.equals(PlayReportResult.QISHUI_HISTORY)?PlatformCatalog.QS:key;
                if(!PlaybackService.reportEnabled(MainActivity.this,platform))continue;
                JSONObject row=PlayReportResult.view(key,PlatformAccounts.reportBinding(MainActivity.this,platform));
                if(row!=null)all.put(key,row);
            }}catch(JSONException ignored){}
            return all.toString();
        }
        @JavascriptInterface public String reportStatus(){return reportStatusJson();}
        @JavascriptInterface public void setReportOption(String option,boolean enabled) {
            if(option!=null)runOnUiThread(() -> PlaybackService.setReportOption(MainActivity.this,option,enabled));
        }
        @JavascriptInterface public void restorePlatformAccounts() { accounts.restore(); }
        @JavascriptInterface public void trace(String message) {
            if("perf:first-content-ready".equals(message)){
                if(firstContentLogged.compareAndSet(false,true))Diagnostics.log("perf","activity_to_web_content_ms="+(android.os.SystemClock.elapsedRealtime()-activityStartedMs));
                return;
            }
            Diagnostics.log("ui", message == null ? "" : message);
        }
        @JavascriptInterface public String cacheStats(){
            try{return StorageUsage.read(MainActivity.this,library,libraryState).json().toString();}catch(Exception unavailable){return "{}";}
        }
        @JavascriptInterface public boolean setCacheLimit(int mb){
            try{return PlaybackCache.get(MainActivity.this).setLimitMb(mb);}catch(RuntimeException unavailable){return false;}
        }
        @JavascriptInterface public String clearCache(String kind){
            try{
                CacheFiles.Removal report;
                if("audio".equals(kind))report=PlaybackCache.get(MainActivity.this).clear();
                else if("covers".equals(kind))report=ArtworkCache.get(MainActivity.this).clearDisk();else return "不支持清理此项。";
                return "已清理 "+report.names.size()+" 个缓存文件"+(report.failed>0?"，另有 "+report.failed+" 个未清理":"")+"。";
            }catch(RuntimeException failed){return "未能清理缓存，请重试。";}
        }
        @JavascriptInterface public void queueEdit(String op, String item, String target) {
            if(op==null||!op.matches("move|remove|clear|select")||item==null||!item.matches("[a-z0-9-]{1,48}"))return;
            if("move".equals(op)&&(target==null||!target.matches("[a-z0-9-]{1,48}")))return;
            try {
                startForegroundService(new Intent(MainActivity.this, PlaybackService.class)
                    .setAction(PlaybackService.QUEUE_EDIT).putExtra("op", op).putExtra("item",item).putExtra("target",target));
            } catch (RuntimeException e) { toast("无法调整播放队列。"); }
        }
        @JavascriptInterface public String playerSourceChoices(String id){
            try{
                return new JSONObject().put("keys",PlaybackService.sourceChoices(MainActivity.this,sources,sourceTrack(id)))
                    .put("preferred",PlaybackService.preferredSource(MainActivity.this)).toString();
            }catch(Exception ignored){return "{}";}
        }
        @JavascriptInterface public String hideDownloadRecords(String raw){
            try{
                java.util.Set<String> requested=DownloadRecords.parse(raw),known=new java.util.LinkedHashSet<>();
                for(String id:requested)if(library.savedCopy(id)!=null)known.add(id);
                int count=libraryState.clearDownloadRecords(requested,known);if(count>0)send("library-state","");
                return new JSONObject().put("count",count).toString();
            }catch(Exception failed){return "{\"error\":"+JSONObject.quote(PublicHttps.message(failed,"未能清除下载记录，音频文件已保留。"))+"}";}
        }
        @JavascriptInterface public String editSourceGroups(String action,String first,String second,String expected){
            if(!TrackSourceGroups.validId(first)||!TrackSourceGroups.validId(second)||expected==null||expected.length()>TrackSourceGroups.MAX_JSON)
                return "无效的音源关联请求。";
            try{
                TrackSourceGroups.edit(library,libraryState,expected,action,first,second,MainActivity.this::sourceTrack);
                send("library-state","");return "";
            }catch(Exception failure){return PublicHttps.message(failure,"未能保存音源关联。原记录未改动。");}
        }
        @JavascriptInterface public void selectPlayerSource(String id,String key,String related,boolean remember){
            if(key==null||key.length()>100||id==null||!id.matches("[a-z0-9-]{1,48}"))return;
            Library.Track alternate=related==null||related.isEmpty()?null:sourceTrack(related);
            if(related!=null&&!related.isEmpty()&&alternate==null){toast("合并的来源已不在本机。");return;}
            runOnUiThread(()->{if(!PlaybackService.selectSource(id,key,alternate,remember))toast("该音源目前不可切换，请检查网络或音源设置。");});
        }
        @JavascriptInterface public void resetPlayerSource(){runOnUiThread(()->PlaybackService.resetPreferredSource(MainActivity.this));}
        @JavascriptInterface public void setQuality(String value){runOnUiThread(()->PlaybackService.setQuality(MainActivity.this,value));}
        @JavascriptInterface public String downloadTasks(){return DownloadTasks.snapshot();}
        @JavascriptInterface public void clearDownloadHistory(){DownloadTasks.clearHistory();}
        @JavascriptInterface public void offline(String text,boolean save,boolean wifiOnly){
            if(text==null||text.length()>24000)return;
            try{java.util.List<String> ids=stringRows(new JSONArray(text));if(save)queueOfflineCopies(ids);else removeOfflineCopies(ids);}
            catch(JSONException invalid){toast("歌曲列表格式错误。");}
        }
        @JavascriptInterface public void stageCachedPlaylist(String text) {
            if(text==null||text.length()>TEXT_LIMIT)return;
            try{
                JSONArray rows=new JSONArray(text);
                PlaybackCache cache=PlaybackCache.get(MainActivity.this);
                synchronized(onlineCandidates){
                    for(int i=0;i<Math.min(rows.length(),PlatformCatalog.MAX_TRACKS);i++){
                        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                        String id=row.optString("id"),kind=row.optString("kind"),source=row.optString("source");
                        if(!id.matches("[0-9a-f]{32}")||!PlatformCatalog.valid(kind)||onlineCandidates.containsKey(id))continue;
                        boolean reference=PlatformCatalog.trackId(kind,source);
                        if(cache.ready(id)==null&&!reference)continue;
                        String title=Library.label(row.optString("title"),"已缓存的曲目",160);
                        String artist=Library.label(row.optString("artist"),"未知歌手",160);
                        int duration=Math.max(0,row.optInt("duration"));
                        Library.Track cached=reference?new Library.Track(id,title,artist,kind,source,duration,"cover/"+id+"/0.jpg")
                            :new Library.Track(id,title,artist,"cached","",duration,"cover/"+id+"/0.jpg");
                        onlineCandidates.put(id,cached);
                    }
                    while(onlineCandidates.size()>4000)onlineCandidates.remove(onlineCandidates.keySet().iterator().next());
                }
            }catch(JSONException ignored){}
        }
        @JavascriptInterface public boolean play(String text, String id, boolean radio, String origin, String queueFeed) {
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
                        if(track==null||"script".equals(track.kind)){
                            track=sources.playableResult(key);
                            if(track!=null)transientRows.add(track);
                        }
                        if(track!=null&&!"collection".equals(track.kind)&&!valid.contains(key))valid.add(key);
                    }
                }
                Diagnostics.log("queue","want="+ids.length()+" matched="+valid.size()+" id="+id);
                if(!valid.contains(id)){
                    toast("还没读取到这首歌，请联网刷新歌单后重试。");return false;
                }
                library.stage(transientRows);
                startQueue(valid,id,radio,origin,queueFeed);
                return true;
            }catch(JSONException e){toast("播放队列格式不正确。");return false;}
        }
        @JavascriptInterface public void askSigner() {
            runOnUiThread(()->{
                android.widget.LinearLayout form=new android.widget.LinearLayout(MainActivity.this);
                form.setOrientation(android.widget.LinearLayout.VERTICAL);
                android.widget.TextView help=new android.widget.TextView(MainActivity.this);
                help.setText("填写你的签名服务地址，可先测试再保存。留空并保存将关闭签名器。");form.addView(help);
                android.widget.TextView urlLabel=new android.widget.TextView(MainActivity.this);urlLabel.setText("服务地址");form.addView(urlLabel);
                android.widget.EditText url=new android.widget.EditText(MainActivity.this);
                url.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_URI);
                url.setSingleLine(true);url.setHint("http://192.168.1.10:8080/sign");url.setText(accounts.signerUrl());form.addView(url);
                android.widget.TextView tokenLabel=new android.widget.TextView(MainActivity.this);tokenLabel.setText("访问令牌（可选）");form.addView(tokenLabel);
                android.widget.EditText token=new android.widget.EditText(MainActivity.this);
                token.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
                token.setSingleLine(true);token.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
                token.setHint("没有令牌则留空");token.setText(accounts.signerToken());form.addView(token);
                MiuixSheet sheet=new MiuixSheet.Builder(MainActivity.this).setTitle("汽水签名器").setView(form)
                    .setPositiveButton("保存",(d,w)->{
                        accounts.saveSigner(url.getText().toString().trim(),token.getText().toString().trim());
                        toast("签名器已保存");
                    }).setNeutralButton("测试连接",null).setNegativeButton("取消",null).create();
                sheet.show();sheet.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener(v->
                    testSigner(url.getText().toString().trim(),token.getText().toString().trim()));
            });
        }
        /** Tests the form without saving or touching the stored configuration. */
        private void testSigner(String endpoint,String token){
            if(endpoint.isEmpty()){toast("请填写要测试的签名器地址。");return;}
            toast("正在测试签名器…");
            ONLINE.execute(()->{
                long started=System.currentTimeMillis();String host="?";
                try{host=java.net.URI.create(endpoint).getHost();}catch(Exception ignored){}
                try{
                    boolean openhongguo=endpoint.contains("/feature-hash");
                    JSONObject request=new JSONObject().put("url","https://api.qishui.com/").put("method","GET");
                    if(openhongguo)request.put("body_hex","");
                    else request.put("body","").put("ts_ms",System.currentTimeMillis()).put("headers",new JSONObject());
                    java.net.HttpURLConnection conn=(java.net.HttpURLConnection)java.net.URI.create(endpoint).toURL().openConnection();
                    conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(6000);conn.setReadTimeout(8000);
                    conn.setRequestMethod("POST");conn.setDoOutput(true);
                    conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
                    if(!token.isEmpty()){
                        conn.setRequestProperty("Authorization","Bearer "+token);
                        conn.setRequestProperty("X-Signer-Token",token);
                    }
                    byte[] payload=request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    conn.setFixedLengthStreamingMode(payload.length);
                    try(java.io.OutputStream out=conn.getOutputStream()){out.write(payload);}
                    int code=conn.getResponseCode();long ms=System.currentTimeMillis()-started;
                    Diagnostics.log("qishui-signer","test host="+host+" status="+code+" "+ms+"ms");
                    toast(code==200?"签名器可用 · "+ms+"ms":"签名器返回 HTTP "+code+" · "+ms+"ms");
                }catch(Exception e){
                    long ms=System.currentTimeMillis()-started;
                    String detail=PublicHttps.message(e,"连接失败");
                    Diagnostics.log("qishui-signer","test host="+host+" fail="+detail+" "+ms+"ms");
                    toast("签名器不可用："+detail+"（"+ms+"ms）");
                }
            });
        }
        @JavascriptInterface public void appendQueue(String text,String queueFeed) {
            if (text == null || text.length() > 24000 || queueFeed==null || !queueFeed.matches("[0-9a-f]{32}")) return;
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
                Intent intent = new Intent(MainActivity.this, PlaybackService.class).setAction(PlaybackService.APPEND).putStringArrayListExtra("queue", more).putExtra("queueFeed",queueFeed);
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
        @JavascriptInterface public String resolvedArtwork(){return artwork.sourceIds();}
        @JavascriptInterface public String webdavStatus(){return webdav.statusJson();}
        @JavascriptInterface public void webdavSaveConfig(String config){runOnUiThread(()->webdav.saveInline(config));}
        @JavascriptInterface public void webdavPrivacy(boolean active){runOnUiThread(()->secureWebDavInput(active));}
        @JavascriptInterface public void exportLocalBackup(int mask){runOnUiThread(()->webdav.exportLocal(mask,MainActivity.this::saveLocalBackup));}
        @JavascriptInterface public void webdavOptions(int mask,int autoMask,boolean enabled){runOnUiThread(()->webdav.options(mask,autoMask,enabled));}
        @JavascriptInterface public void webdavInterval(int minutes){runOnUiThread(()->webdav.interval(minutes));}
        @JavascriptInterface public void webdavBackup(){runOnUiThread(()->webdav.backup(false,true));}
        @JavascriptInterface public void webdavPreview(){runOnUiThread(webdav::preview);}
        @JavascriptInterface public void webdavRestore(String token,int mask){runOnUiThread(()->webdav.restore(token,mask));}
        @JavascriptInterface public String accountState() { return accounts.state(); }
        @JavascriptInterface public void accountLogin(String platform,boolean website) { accounts.begin(platform,website); }
        @JavascriptInterface public void accountCookie(String platform) { accounts.cookie(platform); }
        @JavascriptInterface public void accountQqQr(boolean wechat) { accounts.qqQr(wechat); }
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
        @JavascriptInterface public String playbackSources(){return sources.playbackSources();}
        @JavascriptInterface public void enablePlaybackSource(String id,boolean on){sources.enableSource(id,on);}
        @JavascriptInterface public void movePlaybackSource(String id,int delta){sources.moveSource(id,delta);}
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
        @JavascriptInterface public void searchScript(String id,String query,int request) { sources.search(id,query,"music",request,false); }
        @JavascriptInterface public void searchScriptType(String id,String query,String type,int request) { sources.search(id,query,type,request,false); }
        @JavascriptInterface public void searchTestScript(String id,String query,int request) { sources.search(id,query,"music",request,true); }
        @JavascriptInterface public void enableScript(String id,boolean on){sources.enableScript(id,on);}
        @JavascriptInterface public void moveScript(String id,int delta){sources.moveScript(id,delta);}
        @JavascriptInterface public void openScriptHomepage(String id){
            String url=sources.homepage(id);if(url.isEmpty()){toast("脚本未声明可用的主页。");return;}
            runOnUiThread(()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException e){toast("没有可打开该链接的浏览器。");}});
        }
        @JavascriptInterface public void sourceDomains(String id,String raw){if(raw!=null&&raw.length()<=1800)sources.setDomains(id,raw);}
        @JavascriptInterface public void readSourceVariables(String id,int request){sources.readVariables(id,request);}
        @JavascriptInterface public void saveSourceVariables(String id,String revision,String patch,int request){sources.saveVariables(id,revision,patch,request);}
        @JavascriptInterface public void setSourceAllowDomains(String id,boolean on) { sources.setAllowDomains(id,on); }
        @JavascriptInterface public boolean fuzzyMatch() { return sources.fuzzyMatch(); }
        @JavascriptInterface public void setFuzzyMatch(boolean on) { sources.setFuzzyMatch(on); }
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
        @JavascriptInterface public void control(String op,int value){controlPlayback(op,value);}
    }
}
