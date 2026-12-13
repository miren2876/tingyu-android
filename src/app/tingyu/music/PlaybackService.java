package app.tingyu.music;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.media.MediaMetadata;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Random;

public final class PlaybackService extends Service {
    static final String LOAD = "app.tingyu.music.LOAD";
    static final String APPEND = "app.tingyu.music.APPEND";
    static final String CONTROL = "app.tingyu.music.CONTROL";
    /** 队列排序与删除。 */
    static final String QUEUE_EDIT = "app.tingyu.music.QUEUE_EDIT";
    private static final int NOTICE = 197;
    private static final String CHANNEL = "audio";
    private static final String PREFS = "playback";
    private static final QishuiPlayedMedia QISHUI_PLAYED=new QishuiPlayedMedia();
    private static PlaybackService active;
    private static volatile String snapshot;
    /** 状态变化回调；由 Activity 注入，每次 publish 后触发一次。 */
    static volatile Runnable onChanged;
    private static final SleepSchedule SLEEP=new SleepSchedule();

    static boolean playingNow(){return active!=null&&"playing".equals(active.status);}
    static void setSleep(int minutes) {
        PlaybackService service=active;SLEEP.select(minutes,playingNow(),SystemClock.elapsedRealtime());
        if(service!=null)service.publish();
    }
    static String sleepStatus(){return SleepSchedule.label(SLEEP.remaining(SystemClock.elapsedRealtime()),SLEEP.pending());}

    private static PlaybackMode savedMode(Context context) {
        return PlaybackMode.fromKey(context.getSharedPreferences(PREFS, MODE_PRIVATE).getString("mode", null));
    }
    static String quality(Context context){
        String value=context.getSharedPreferences(PREFS,MODE_PRIVATE).getString("quality","auto");
        return StreamQuality.preferenceMode(value);
    }
    static boolean exclusivePlayback(Context context){
        return context.getSharedPreferences(PREFS,MODE_PRIVATE).getBoolean("exclusivePlayback",true);
    }
    // The preference and its effect on the current player are applied on the main thread.
    static boolean setExclusivePlayback(Context context,boolean enabled){
        android.content.SharedPreferences prefs=context.getSharedPreferences(PREFS,MODE_PRIVATE);boolean before=exclusivePlayback(context);
        if(!prefs.edit().putBoolean("exclusivePlayback",enabled).commit()){prefs.edit().putBoolean("exclusivePlayback",before).apply();return false;}
        PlaybackService service=active;if(service!=null)service.changeExclusivePlayback(enabled);return true;
    }
    private static String reportKey(String option){
        if(option==null)return "";
        switch(option){
            case "qishuiReport":return "qishuiReportAndRecommendations";
            case "qishuiReportScripts":return "qishuiReportAndRecommendationsScripts";
            case "netease":return "neteasePlayReports";
            case "qq":return "qqPlayReports";
            default:return "";
        }
    }
    static boolean reportOption(Context context,String option){
        String key=reportKey(option);
        return !key.isEmpty()&&context.getSharedPreferences(PREFS,MODE_PRIVATE).getBoolean(key,false);
    }
    static void setReportOption(Context context,String option,boolean enabled){
        String key=reportKey(option);
        if(key.isEmpty()||reportOption(context,option)==enabled)return;
        PlayReportResult.clear();
        if("qishuiReport".equals(option)||"qishuiReportScripts".equals(option))discardQishuiPlayed();
        context.getSharedPreferences(PREFS,MODE_PRIVATE).edit().putBoolean(key,enabled).apply();
        PlaybackService service=active;
        if(service!=null)service.playReport.invalidate();
    }
    private int reportConsent(){
        PlayReporting.Track track=reportTrack;
        if(track==null)return 0;
        if(!PlatformCatalog.QS.equals(track.platform))return track.fullLength(duration)&&reportOption(this,track.platform)?PlayReporting.STATISTICS:0;
        return track.qishuiConsent(duration,reportOption(this,"qishuiReport"),reportOption(this,"qishuiReportScripts"));
    }
    static boolean reportEnabled(Context context,String platform){
        return reportOption(context,PlatformCatalog.QS.equals(platform)?"qishuiReport":platform);
    }
    private int reportFeedbackSerial=-1;
    private void describeReport(Library.Track song){
        if(song==null||reportFeedbackSerial==openSerial)return;
        reportFeedbackSerial=openSerial;
        if(PlatformCatalog.QS.equals(song.kind)&&reportEnabled(this,PlatformCatalog.QS)&&(reportTrack==null||!PlatformCatalog.QS.equals(reportTrack.platform))){
            String reason=actualSource.endsWith(":qs")?"未核实脚本返回的汽水曲目。":"实际播放源不是可验证的汽水音源。";
            String binding=PlatformAccounts.reportBinding(this,PlatformCatalog.QS);
            PlayReportResult.put(PlatformCatalog.QS,binding,"skipped",reason);
            PlayReportResult.put(PlayReportResult.QISHUI_HISTORY,binding,"skipped",reason);
        }
        if(reportTrack==null||!reportEnabled(this,reportTrack.platform))return;
        String key=reportTrack.platform,binding=PlatformAccounts.reportBinding(this,key),reason="等待满足实际播放时长。";
        boolean qs=PlatformCatalog.QS.equals(key),eligible=reportConsent()!=0&&!binding.isEmpty();
        if(binding.isEmpty())reason="未关联对应平台账号。";
        else if(qs&&reportTrack.script&&!reportOption(this,"qishuiReportScripts"))reason="汽水脚本上报授权未开启。";
        else if(qs&&reportTrack.script&&!reportTrack.originalQishui)reason="脚本曲目 ID 与汽水原曲不一致。";
        else if(!reportTrack.fullLength(duration))reason="未确认是同一首全曲；试听或时长不符未发送。";
        else if(qs&&reportTrack.script)reason="已匹配同一汽水全曲，等待实播。";
        PlayReportResult.put(key,binding,eligible?"waiting":"skipped",reason);
        if(qs)PlayReportResult.put(PlayReportResult.QISHUI_HISTORY,binding,eligible?"waiting":"skipped",reason);
    }
    static void discardQishuiPlayed(){QISHUI_PLAYED.clear();}
    private static boolean qishuiBound(Context context,String binding){
        return !binding.isEmpty()&&reportOption(context,"qishuiReport")&&binding.equals(PlatformAccounts.qishuiAccountBinding(context));
    }
    static QishuiPlayedMedia.Snapshot qishuiPlayed(Context context,String binding){
        return QISHUI_PLAYED.snapshot(qishuiBound(context,binding)?binding:"");
    }
    static boolean allowQishuiPlayed(Context context,String binding,QishuiPlayedMedia.Snapshot snapshot){
        return qishuiBound(context,binding)&&QISHUI_PLAYED.current(binding,snapshot);
    }
    static JSONArray sourceChoices(Context context,SourcePlugins sources,Library.Track track){
        if(!PlayerAudioChoices.online(track))return new JSONArray();
        PlaybackResolver plan=sources.resolve(track,quality(context));return plan==null?new JSONArray():plan.choices();
    }
    static boolean selectSource(String trackId,String key,Library.Track alternate,boolean remember){return selectSource(trackId,null,key,alternate,remember);}
    static boolean selectSource(String trackId,String run,String key,Library.Track alternate,boolean remember){
        PlaybackService service=active;
        if(service==null||run!=null&&!run.equals(service.playbackRun()))return false;
        if(alternate==null)return service.selectPlayerSource(trackId,key,null,remember);
        try{
            LibraryStateStore state=LibraryStateStore.get(service.getFilesDir());
            synchronized(state){
                JSONArray groups=state.sourceGroups();
                if(groups==null?run!=null:!TrackSourceGroups.members(groups,trackId).contains(alternate.id))return false;
                if(!("native:"+PlatformBrowse.code(alternate.kind)).equals(key))return false;
                if(groups!=null&&!TrackSourceGroups.sameRecording(service.trackAt(service.index),alternate))return false;
                return service.selectPlayerSource(trackId,key,alternate,remember);
            }
        }catch(IOException|JSONException unavailable){return false;}
    }
    static boolean selectSourceCurrent(String key,Library.Track alternate,boolean remember){
        PlaybackService service=active;if(service==null)return false;Library.Track track=service.trackAt(service.index);return track!=null&&service.selectPlayerSource(track.id,key,alternate,remember);
    }
    static String preferredSource(Context context){return context.getSharedPreferences(PREFS,MODE_PRIVATE).getString("playerPreferredSource","");}
    static void resetPreferredSource(Context context){
        PlaybackService service=active;if(service!=null)service.rememberSource="";
        context.getSharedPreferences(PREFS,MODE_PRIVATE).edit().remove("playerPreferredSource").apply();
    }
    static boolean setQuality(Context context,String value){
        if(!StreamQuality.validMode(value))return false;
        android.content.SharedPreferences prefs=context.getSharedPreferences(PREFS,MODE_PRIVATE);String before=prefs.getString("quality","auto");
        if(!prefs.edit().putString("quality",value).commit()){prefs.edit().putString("quality",before).apply();return false;}
        PlaybackService service=active;if(service!=null)service.reload();return true;
    }
    static String state(Context context) {
        String current = snapshot;
        if(current!=null)return current;
        try{return QueueStore.load(context,Library.get(context)).frame(savedMode(context)).put("sleepPending",SLEEP.pending()).toString();}
        catch(JSONException invalid){return "{}";}
    }
    // Called on the application main thread; no player has to be started to set a preference.
    static void cycleMode(Context context) {
        PlaybackMode next = (active == null ? savedMode(context) : active.mode).next();
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("mode", next.key).apply();
        if (active != null) { active.mode = next; active.publish(); }
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> queue = new ArrayList<>();
    private String queueRevision=newQueueRevision();
    private static String newQueueRevision(){return java.util.UUID.randomUUID().toString();}
    private final Random random = new Random();
    private final AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private Library library;
    private SourcePlugins playbackSources;
    private AudioManager audio;
    private PlaybackFocus focus;
    private PlayReporting playReport;
    private PlayReporting.Track reportTrack;
    private static final java.util.concurrent.Executor REPORT_IO=new java.util.concurrent.ThreadPoolExecutor(
        1,1,0,java.util.concurrent.TimeUnit.MILLISECONDS,new java.util.concurrent.ArrayBlockingQueue<>(4),
        new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
    private NotificationManager notifications;
    private MediaSession session;
    private MediaPlayer player;
    private static final java.util.concurrent.ExecutorService MEDIA=java.util.concurrent.Executors.newFixedThreadPool(2);
    private android.graphics.Bitmap trackArtwork;
    private int index = -1, duration, position, consecutiveFailures;
    private PlaybackResolver resolver;
    private int openSerial;
    private final String playbackInstance=java.util.UUID.randomUUID().toString();
    private String rememberSource="";
    private String playbackRun(){return playbackInstance+":"+openSerial;}
    private String actualQuality="",actualSource="",proxyUrl;
    private String status = "idle", error = "", notice = "", queueOrigin = "", queueFeed = "";
    private PlaybackMode mode = PlaybackMode.ALL;
    private boolean prepared, wantsPlay, resumeOnGain, foreground, radio;
    private long lastQueueWrite;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause(true); }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if(SLEEP.expire(SystemClock.elapsedRealtime()))pause(true);
            if (prepared && player != null) {
                try {
                    position=player.getCurrentPosition();
                    if("playing".equals(status)&&player.isPlaying())
                        playReport.sample(openSerial,reportTrack,reportConsent(),SystemClock.elapsedRealtime(),position,duration);
                    else playReport.interrupt();
                } catch (IllegalStateException ignored) {playReport.interrupt();}
            }
            if(prepared&&"playing".equals(status)&&SystemClock.elapsedRealtime()-lastQueueWrite>=5000)saveQueue();
            publish();
            handler.postDelayed(this, 400);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        mode = savedMode(this);
        active = this;
        library = Library.get(this);
        QueueStore.Saved restored=QueueStore.load(this,library);
        queue.addAll(restored.ids);index=queue.indexOf(restored.id);
        if(index>=0){status="paused";position=restored.position;duration=restored.duration;queueOrigin=restored.origin;}
        playbackSources=SourcePlugins.get(this);
        playReport=new PlayReporting(platform->PlatformAccounts.reportBinding(this,platform),REPORT_IO,
            (event,binding,authorized)->PlatformAccounts.reportPlayback(this,event,binding,authorized),
            message->Diagnostics.log("play-report",message),QISHUI_PLAYED);
        audio = getSystemService(AudioManager.class);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW));
        focus = new PlaybackFocus(exclusivePlayback(this), listener -> {
            AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
                .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(listener::accept,handler).build();
            return new PlaybackFocus.Request(){
                public boolean acquire(){return audio.requestAudioFocus(request)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;}
                public void abandon(){audio.abandonAudioFocusRequest(request);}
            };
        },this::focusChanged);
        session = new MediaSession(this, "Tingyu");
        session.setPlaybackToLocal(attributes);
        session.setSessionActivity(launcher());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(true); }
            @Override public void onSkipToNext() { step(1, false); }
            @Override public void onSkipToPrevious() { step(-1, false); }
            @Override public void onSeekTo(long pos) { seek((int) Math.max(0, Math.min(pos, Integer.MAX_VALUE))); }
            @Override public void onStop() { stopSelf(); }
        }, handler);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, filter);
        handler.post(ticker);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (LOAD.equals(intent.getAction())) {
            foreground();
            Diagnostics.log("play","service LOAD");
            ArrayList<String> ids = intent.getStringArrayListExtra("queue");
            String id = intent.getStringExtra("id");
            ArrayList<String> valid = new ArrayList<>();
            if (ids != null) for (String key : ids) if (valid.size() < 400 && library.find(key) != null && !valid.contains(key)) valid.add(key);
            int next = valid.indexOf(id);
            Diagnostics.log("play","load valid="+valid.size()+" id="+id+" index="+next);
            if (next < 0) { fail("列表中找不到这首歌，请刷新音乐库。"); return START_NOT_STICKY; }
            queue.clear(); queue.addAll(valid);queueRevision=newQueueRevision();
            queueOrigin=Library.label(intent.getStringExtra("queueOrigin"),"",80);
            String feed=intent.getStringExtra("queueFeed");
            queueFeed=feed!=null&&feed.matches("[0-9a-f]{32}")?feed:"";
            consecutiveFailures=0;
            radio = intent.getBooleanExtra("radio",false);
            mode = radio ? PlaybackMode.ALL : savedMode(this);
            open(next);
        } else if (APPEND.equals(intent.getAction())) {
            if(!acceptsQueueFeed(queueFeed,intent.getStringExtra("queueFeed")))return START_NOT_STICKY;
            appendTracks(intent.getStringArrayListExtra("queue"));
        } else if (QUEUE_EDIT.equals(intent.getAction())) {
            edit(intent.getStringExtra("op"), intent.getStringExtra("item"), intent.getStringExtra("target"));
        } else if (CONTROL.equals(intent.getAction())) {
            String op = intent.getStringExtra("op");
            int value = intent.getIntExtra("value", 0);
            if (op != null) switch (op) {
                case "toggle": if (wantsPlay) pause(true); else resume(); break;
                case "next": step(1, false); break;
                case "prev": step(-1, false); break;
                case "seek":
                    if(acceptsSeekTrack(intent.getStringExtra("seekTrack"),queue,index))seek(value);
                    break;
                case "sleep": setSleep(value); break;
                case "stop": stopSelf(); break;
                default: break;
            }
            if (index < 0) stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void edit(String op, String item, String target) {
        if ("select".equals(op)) {
            int next=queue.indexOf(item);
            if(next>=0&&(next!=index||"error".equals(status)))open(next);
            return;
        }
        int next=mutateQueue(queue,index,op,item,target);
        if(next>=0)queueEdited(next,"clear".equals(op));
    }

    private int appendTracks(java.util.List<String> more){
        int added=0;
        if(more!=null)for(String key:more){
            if(queue.size()>=400)break;
            if(library.find(key)==null||queue.contains(key))continue;
            queue.add(key);added++;
        }
        if(added>0){Diagnostics.log("queue","追加 "+added+" 首，现在 "+queue.size());queueEdited(index,false);}
        return added;
    }
    /** Same main looper as LOAD and queue edits; never enqueue a delayed native append intent. */
    static int appendFeed(String token,java.util.List<Library.Track> rows,java.util.function.BooleanSupplier permitted){
        if(Looper.myLooper()!=Looper.getMainLooper())return -1;
        PlaybackService service=active;
        if(service==null||!acceptsQueueFeed(service.queueFeed,token)||!permitted.getAsBoolean())return -1;
        service.library.stage(rows);
        if(!permitted.getAsBoolean())return -1;
        return service.appendTracks(PlaylistOrder.ids(rows));
    }

    static boolean acceptsQueueFeed(String active,String requested){
        return active!=null&&!active.isEmpty()&&active.equals(requested);
    }

    private void queueEdited(int current,boolean clear){
        index=current;queueRevision=newQueueRevision();if(clear)queueFeed="";changed();
    }
    static int mutateQueue(java.util.List<String> rows,int current,String op,String item,String target){
        return PlaybackQueue.edit(rows,current,op,java.util.Collections.singletonList(item),target,item);
    }
    /** Native dialogs and the service share the main looper so this acknowledgement is not speculative. */
    static boolean editNativeQueue(Context context,PlaybackQueue.Frame expected,String op,java.util.List<String> rows,String target){
        if(expected==null||Looper.myLooper()!=Looper.getMainLooper())return false;
        PlaybackService service=active;
        Library library=service==null?Library.get(context):service.library;
        QueueStore.Saved saved=service==null?QueueStore.load(context,library):null;
        ArrayList<String> order=service==null?saved.ids:service.queue;
        String origin=service==null?saved.origin:service.queueOrigin;
        String revision=service==null?"":service.queueRevision;
        int current=service==null?order.indexOf(saved.id):service.index;
        if(!expected.matches(revision,origin.isEmpty()?"当前队列":origin,order))return false;
        if("select".equals(op)){
            if(rows.size()!=1)return false;String id=rows.get(0);int next=order.indexOf(id);
            if(next<0||library.find(id)==null)return false;
            if(service!=null){if(next!=current||!service.prepared||"error".equals(service.status)){service.foreground();service.open(next);}}
            else context.startForegroundService(loadIntent(context,new ArrayList<>(order),id,false,origin,""));
            return true;
        }
        int next=PlaybackQueue.edit(order,current,op,rows,target,expected.current);
        if(next<0)return false;
        if(service!=null)service.queueEdited(next,"clear".equals(op));
        else QueueStore.save(context,library,order,order.get(next),saved.position,saved.duration,origin);
        return true;
    }
    static Intent loadIntent(Context context,ArrayList<String> ids,String id,boolean radio,String origin,String feed){
        return new Intent(context,PlaybackService.class).setAction(LOAD).putStringArrayListExtra("queue",ids)
            .putExtra("id",id).putExtra("radio",radio).putExtra("queueOrigin",Library.label(origin,"",80)).putExtra("queueFeed",feed);
    }
    private int manualSourceRun=-1;
    private boolean selectPlayerSource(String id,String key,Library.Track alternate,boolean remember){
        Library.Track track=trackAt(index);
        if(track==null||!track.id.equals(id)||!PlatformCatalog.isReference(track)&&!"script".equals(track.kind))return false;
        if(alternate!=null&&!TrackMatcher.sameRecording(track,alternate))return false;
        PlaybackResolver request=playbackSources.resolve(alternate==null?track:alternate,quality(this));
        if(request==null||!request.prefer(key,true)){
            request=playbackSources.resolveFor(track,quality(this),key);
            if(request==null||!request.prefer(key,true))return false;
        }
        int at=position;try{if(player!=null&&prepared)at=player.getCurrentPosition();}catch(IllegalStateException ignored){}
        open(index,wantsPlay,Math.max(0,at),request,remember?key:"");return true;
    }
    private void reload(){
        Library.Track track=trackAt(index);
        if(!PlatformCatalog.isReference(track))return;
        int at=position;
        try{if(player!=null&&prepared)at=player.getCurrentPosition();}catch(IllegalStateException ignored){}
        open(index,wantsPlay,Math.max(at,0));
    }
    private Library.Track trackAt(int next){return next<0||next>=queue.size()?null:library.find(queue.get(next));}
    private void open(int next){open(next,true,0);}
    private void open(int next,boolean play,int at){open(next,play,at,null,"");}
    private void open(int next,boolean play,int at,PlaybackResolver requested,String remember){
        rememberSource=remember;
        Library.Track track=trackAt(next);
        if(track==null){index=next;wantsPlay=play;failedTrack("歌曲已不可用。");return;}
        cancelResolution();releasePlayer();handler.removeCallbacks(prepareGuard);
        int run=++openSerial;manualSourceRun=requested==null?-1:run;
        index=next;position=at;duration=track.duration;wantsPlay=play;resumeOnGain=false;
        status="loading";error="";notice="";stage="resolve";trackArtwork=null;
        actualQuality="";actualSource="";reportTrack=null;
        changed();
        MEDIA.execute(()->{
            android.graphics.Bitmap image=ArtworkCache.get(this).thumbnail(track);
            handler.post(()->{if(run==openSerial&&active==this&&image!=null){trackArtwork=image;changed();}});
        });
        if(requested!=null){resolver=requested;nextCandidate(requested,track);return;}
        if(library.hasOffline(track)){prepare(newPlayer(),track,null);return;}
        PlaybackCache.Entry cached=PlaybackCache.get(this).entry(track.id);
        if(PlatformCatalog.isReference(track)||"script".equals(track.kind)){
            android.net.ConnectivityManager network=getSystemService(android.net.ConnectivityManager.class);
            if(network==null||network.getActiveNetwork()!=null){
                resolver=playbackSources.resolve(track,quality(this));
                if(resolver==null)failedTrack("插件曲目已失效，请重新读取。");
                else {resolver.prefer(preferredSource(this),false);nextCandidate(resolver,track);}
                return;
            }
            if(cached==null){failedTrack("当前没有网络或可用的播放缓存。");return;}
        }
        if(cached!=null){
            prepare(newPlayer(),track,PlaybackResolver.Candidate.cached(cached,PlatformCatalog.isReference(track)?"离线播放本地缓存。":""));return;
        }
        if("cached".equals(track.kind)){failedTrack("播放缓存已失效，请联网刷新歌单后重试。");return;}
        prepare(newPlayer(),track,null);
    }
    private String localQuality(MediaPlayer p,Library.Track track){
        try{for(MediaPlayer.TrackInfo info:p.getTrackInfo()){if(info.getTrackType()!=MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO)continue;MediaFormat format=info.getFormat();if(format==null)continue;String mime=format.getString(MediaFormat.KEY_MIME);if(mime==null)mime="";int bits=format.containsKey("bits-per-sample")?format.getInteger("bits-per-sample"):0;if(mime.contains("flac")||mime.contains("alac")||mime.contains("wav")||mime.contains("raw")||bits>=24)return StreamQuality.FLAC.key;int bitrate=format.containsKey(MediaFormat.KEY_BIT_RATE)?format.getInteger(MediaFormat.KEY_BIT_RATE):0;if(bitrate>0)return Math.round(bitrate/1000f)+"k";}}catch(Exception ignored){}
        try{MediaMetadataRetriever mmr=new MediaMetadataRetriever();if("file".equals(track.kind)||"media".equals(track.kind))mmr.setDataSource(this,Uri.parse(track.source));else return StreamQuality.UNKNOWN.key;String mime=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE);String bits=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE);String rate=mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);mmr.release();if(mime!=null&&(mime.contains("flac")||mime.contains("alac")||mime.contains("wav")||mime.contains("raw"))||bits!=null&&Integer.parseInt(bits)>=24)return StreamQuality.FLAC.key;if(rate!=null&&!rate.isEmpty())return Math.round(Integer.parseInt(rate)/1000f)+"k";}catch(Exception ignored){}
        return StreamQuality.UNKNOWN.key;
    }
    private MediaPlayer newPlayer(){player=new MediaPlayer();return player;}
    private void cancelResolution(){PlaybackResolver old=resolver;resolver=null;if(old!=null)old.cancel();playbackSources.cancelPlayback();}
    private void nextCandidate(PlaybackResolver request,Library.Track track){
        releasePlayer();handler.removeCallbacks(prepareGuard);
        stage="resolve";status="loading";actualQuality="";actualSource="";reportTrack=null;notice="";changed();
        request.next(result->handler.post(()->{
            if(resolver!=request||active!=this)return;
            if(result==null){failedTrack(request.error());return;}
            prepare(newPlayer(),track,result);
        }));
    }
    private static final int PREPARE_TIMEOUT_MS=14000;
    private String stage="";
    private Runnable prepareGuard=()->{};
    private void failedCandidate(MediaPlayer target,Library.Track track,PlaybackResolver.Candidate candidate,String why){
        if(target!=player)return;
        handler.removeCallbacks(prepareGuard);
        if(candidate!=null&&candidate.file!=null&&cacheableSource(candidate.platform))PlaybackCache.get(this).remove(track.id);
        Diagnostics.log("play",why);
        if(resolver!=null){
            if(prepared)try{position=target.getCurrentPosition();}catch(IllegalStateException ignored){}
            nextCandidate(resolver,track);
        }else failedTrack(candidate!=null&&candidate.file!=null?"本地缓存无法打开，联网后可重新取流。":why);
    }
    /** Downloads a direct-url track so MediaPlayer reads a local file instead of the CDN stream. */
    private String downloadAudio(String id){
        try{library.cache(id,false);return "";}
        catch(IOException e){return e.getMessage()==null?"下载失败":e.getMessage();}
        catch(RuntimeException e){return "下载失败";}
    }
    private void awaitDecrypted(MediaPlayer target,Library.Track track,PlaybackResolver.Candidate candidate,int tries){
        if(target!=player)return;
        PlaybackCache.Entry entry=PlaybackCache.get(this).entry(track.id);
        if(entry!=null&&entry.matches(candidate.tier,candidate.platform)){
            prepare(target,track,candidate.decryptedFile(entry.file));return;
        }
        if(tries>=60){failedCandidate(target,track,candidate,"加密音频未能准备完成。");return;}
        handler.postDelayed(()->awaitDecrypted(target,track,candidate,tries+1),500);
    }
    /** LX/MusicFree 的播放链接是临时地址，存下来既占空间又放不出来；只缓存稳定来源。 */
    static boolean cacheableSource(String source){return source!=null&&!source.startsWith("mf:")&&!source.startsWith("lx:");}
    private void preparePluginAudio(MediaPlayer target,Library.Track track,PlaybackResolver.Candidate candidate){
        stage="download";changed();
        MEDIA.execute(()->{
            File tmp=null;
            try{
                java.util.Map<String,String> headers=new java.util.HashMap<>();JSONObject sent=new JSONObject(candidate.headers);
                for(java.util.Iterator<String> keys=sent.keys();keys.hasNext();){String key=keys.next();headers.put(key,sent.optString(key));}
                PluginHttp.Reply reply=PluginHttp.request(candidate.url,"GET",headers,"",null,30000,120*1024*1024);
                if(!reply.complete())throw new IOException("加密音频下载不完整（HTTP "+reply.status+"）。");
                byte[] plain=QishuiAudio.decryptInPlace(reply.bytes,candidate.cek);
                tmp=File.createTempFile("mf-audio-",".mp4",getCacheDir());java.nio.file.Files.write(tmp.toPath(),plain);
                final File ready=tmp;
                handler.post(()->{
                    if(target!=player||active!=this){ready.delete();return;}
                    try{prepare(target,track,candidate.decryptedFile(ready));}
                    finally{ready.delete();} // MediaPlayer holds its own descriptor after bind.
                });
            }catch(Exception e){
                if(tmp!=null)tmp.delete();
                handler.post(()->{if(target==player)failedCandidate(target,track,candidate,"插件音频准备失败："+PublicHttps.message(e,"解密失败。"));});
            }
        });
    }
    private void prepare(MediaPlayer fresh,Library.Track track,PlaybackResolver.Candidate candidate){
        if(candidate!=null&&candidate.cek!=null){preparePluginAudio(fresh,track,candidate);return;}
        File saved=candidate==null?null:candidate.file;
        String grantedUrl=candidate==null?null:candidate.url;
        String headers=candidate==null?"":candidate.headers;
        StreamQuality tier=candidate==null?StreamQuality.UNKNOWN:candidate.tier;
        String source=candidate==null?"":candidate.platform;
        stage="buffering";changed();
        if(grantedUrl!=null&&(Qmc2.looksEncryptedUrl(grantedUrl)||QishuiPlayback.keyFor(grantedUrl)!=null)){
            if(QishuiPlayback.keyFor(grantedUrl)==null&&Qmc2.ekeyFor(grantedUrl)==null){failedCandidate(fresh,track,candidate,"音频没有可用解密数据。");return;}
            if(cacheableSource(source))PlaybackCache.get(this).save(track.id,grantedUrl,headers,tier,source);
            awaitDecrypted(fresh,track,candidate,0);return;
        }
        try{
            fresh.setAudioAttributes(attributes);
            fresh.setWakeMode(getApplicationContext(),PowerManager.PARTIAL_WAKE_LOCK);
            fresh.setOnSeekCompleteListener(p->{if(p==player)playReport.seeking(false);});
            fresh.setOnPreparedListener(p->{
                if(p!=player)return;
                handler.removeCallbacks(prepareGuard);
                stage="";prepared=true;duration=Math.max(0,p.getDuration());
                actualQuality=candidate==null?localQuality(p,track):tier.key;actualSource=source;
                reportTrack=candidate==null?null:candidate.report!=null?candidate.report:saved!=null?PlayReporting.Track.cached(track,source):null;
                notice=candidate==null?"":candidate.note;
                if(candidate!=null&&!candidate.artwork.isEmpty()&&trackArtwork==null)loadSourceCover(track,candidate,p);
                if(position>0&&duration>0)try{seekPlayer(p,Math.min(position,Math.max(0,duration-1)));}catch(IllegalStateException ignored){}
                if(grantedUrl!=null&&notice.isEmpty()&&cacheableSource(source))PlaybackCache.get(this).save(track.id,grantedUrl,headers,tier,source);
                Diagnostics.log("play","就绪 "+track.id+" "+source+" "+tier.key+(saved!=null?"（缓存）":""));
                if(wantsPlay)resume();else{status="paused";changed();}
                if(p==player&&prepared&&("playing".equals(status)||"paused".equals(status))){
                    if(PlayerAudioChoices.preparedChoice(rememberSource,actualSource))getSharedPreferences(PREFS,MODE_PRIVATE).edit().putString("playerPreferredSource",rememberSource).apply();
                    rememberSource="";
                }
                if("script".equals(track.kind))playbackSources.lyric(track.id);
            });
            fresh.setOnCompletionListener(p->{if(p==player){playReport.finish(true);step(1,true);}});
            fresh.setOnErrorListener((p,what,extra)->{
                Diagnostics.log("play","media player error what="+what+" extra="+extra+" kind="+track.kind);
            failedCandidate(p,track,candidate,"播放器无法打开此音源（"+what+"/"+extra+"）。");return true;
            });
            if(saved!=null)PlaybackCache.bind(saved,fresh::setDataSource);
            else if(grantedUrl==null&&library.hasOffline(track))library.bind(fresh,track);
            else if(grantedUrl==null&&"url".equals(track.kind)){
            // Streams straight from the CDN prepare but stay silent on some devices, so download the
            // file first (the same path offline saving already uses) and hand MediaPlayer a local file.
            File localFile=library.offlineFile(track);
            if(localFile.isFile()&&localFile.length()>0){fresh.setDataSource(localFile.getPath());}
            else{
                status="loading";stage="download";changed();
                MediaPlayer target=fresh;int requested=openSerial;
                MEDIA.execute(()->{
                    final String problem=downloadAudio(track.id);
                    final boolean got=library.hasOffline(track);
                    handler.post(()->{
                        if(target!=player)return;
                        if(got){releasePlayer();handler.post(()->{if(active==this&&openSerial==requested)prepare(newPlayer(),track,null);});return;}
                        failedCandidate(target,track,null,"音频下载失败"+(problem.isEmpty()?"":("："+problem)));
                    });
                });
                return;
            }
        }
        else if(grantedUrl==null)library.bind(fresh,track);
            else{
                proxyUrl=LocalAudioProxy.get().register(grantedUrl,headers);
                if(proxyUrl==null)throw new IOException("无法建立本地播放通道。");
                fresh.setDataSource(proxyUrl);
            }
            prepareGuard=()->{if(!prepared)failedCandidate(fresh,track,candidate,"打开此音源超时。");};
            handler.postDelayed(prepareGuard,PREPARE_TIMEOUT_MS);
            fresh.prepareAsync();
        }catch(IOException|RuntimeException e){failedCandidate(fresh,track,candidate,"无法打开音频来源。");}
    }

    private void resume() {
        if (index < 0) return;
        foreground();
        wantsPlay = true;
        if (player == null) { if(resolver==null)open(index,true,position); else {status="loading";changed();} return; }
        if (!prepared) { status = "loading"; changed(); return; }
        if (!focus.acquire()) { wantsPlay = false; resumeOnGain = false; error = "暂时无法取得音频焦点。"; status = "paused"; changed(); return; }
        try {
            if (duration > 0 && position >= duration) seekPlayer(player,0);
            player.start();
            Library.Track started=trackAt(index);library.notePlayed(started);describeReport(started);
            consecutiveFailures=0;
            SLEEP.started(SystemClock.elapsedRealtime());
            error = ""; status = "playing"; changed();
        } catch (IllegalStateException e) { fail("无法继续播放，请重新选择歌曲。"); }
    }

    private void pause(boolean giveUpFocus) {
        playReport.interrupt();
        wantsPlay = false;
        if (giveUpFocus) { resumeOnGain = false; focus.release(); }
        if (prepared && player != null) {
            try { player.pause(); position = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        }
        if (index >= 0 && !status.equals("error")) status = "paused";
        if (foreground && giveUpFocus) { stopForeground(STOP_FOREGROUND_DETACH); foreground = false; }
        changed();
    }

    private void changeExclusivePlayback(boolean enabled){
        if(!focus.setExclusive(enabled))return;
        resumeOnGain=false;
        if(enabled&&"playing".equals(status)&&!focus.acquire()){
            error="暂时无法取得音频焦点。";
            pause(true);
        }
    }
    private void focusChanged(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (resumeOnGain) { resumeOnGain = false; resume(); }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) pause(true);
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            resumeOnGain = wantsPlay; pause(false);
        }
    }
    private void seekPlayer(MediaPlayer p,int position){
        playReport.seeking(true);
        try{p.seekTo(position);}catch(IllegalStateException e){playReport.seeking(false);throw e;}
    }
    static boolean acceptsSeekTrack(String expected,java.util.List<String> tracks,int current){
        return expected==null||!expected.isEmpty()&&current>=0&&current<tracks.size()&&expected.equals(tracks.get(current));
    }
    private void seek(int ms) {
        if (prepared && player != null) try { seekPlayer(player,Math.max(0, Math.min(duration, ms))); publish(); }
        catch (IllegalStateException ignored) {}
    }
    private void step(int delta, boolean ended) {
        if (queue.isEmpty()) return;
        int next = mode.trackIndex(index, queue.size(), delta, ended, random);
        if (next < 0) { pause(true); position = duration; publish(); return; }
        foreground(); open(next);
    }
    static int nextAfterFailure(int current,int count,int failures,PlaybackMode mode){
        if(current<0||current>=count||count<2||failures>=count)return -1;
        if(current+1<count)return current+1;
        return mode==PlaybackMode.ORDER?-1:0;
    }
    private void failedTrack(String message) {
        int next=wantsPlay&&manualSourceRun!=openSerial?nextAfterFailure(index,queue.size(),++consecutiveFailures,mode):-1;
        if(next>=0){foreground();open(next);return;}
        fail(message);
    }
    private void fail(String message) {
        cancelResolution();releasePlayer();focus.release();wantsPlay=false;resumeOnGain=false;actualQuality="";actualSource="";reportTrack=null;
        stage=""; handler.removeCallbacks(prepareGuard);
        status = "error"; error = message; notice = "";
        if (foreground) { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false; }
        changed();
    }
    static String stateText() { return snapshot; }
    private void releasePlayer() {
        playReport.finish(false);playReport.seeking(false);
        prepared=false;
        if(proxyUrl!=null){LocalAudioProxy.get().unregister(proxyUrl);proxyUrl=null;}
        MediaPlayer old = player; player = null;
        if (old != null) old.release();
    }

    private void loadSourceCover(Library.Track track,PlaybackResolver.Candidate candidate,MediaPlayer selected){
        int serial=openSerial;
        Library.Track cover=Library.networkTrack("collection",candidate.artwork,track.title,track.artist,0).withArtwork(candidate.artwork);
        MEDIA.execute(()->{
            android.graphics.Bitmap image=ArtworkCache.get(this).rememberSourceCover(track,cover);if(image==null)return;
            handler.post(()->{if(active==this&&serial==openSerial&&selected==player&&prepared&&trackArtwork==null){trackArtwork=image;changed();}else image.recycle();});
        });
    }
    private void publish() {
        try {
            snapshot = new JSONObject().put("status", status).put("id", index < 0 || index >= queue.size() ? "" : queue.get(index))
                .put("position", position).put("duration", duration).put("playbackRun",playbackRun()).put("queue", new JSONArray(queue)).put("queueRevision",queueRevision).put("queueOrigin",queueOrigin).put("queueFeed",queueFeed).put("mode", mode.key)
                // `error` keeps carrying the trial/fallback note so the current UI shows it; `notice` is the
                // explicit field for the same text and never means the track failed.
                .put("error", error.isEmpty() ? notice : error).put("notice", notice).put("stage",stage)
                .put("sourceCover",index < 0 || index >= queue.size()?"":ArtworkCache.get(this).storedSourcePath(queue.get(index))).put("quality",actualQuality).put("audioSource",actualSource).put("radio",radio).put("sleep",SLEEP.remaining(SystemClock.elapsedRealtime())).put("sleepPending",SLEEP.pending()).toString();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        final Runnable hook = onChanged;
        if (hook != null) { try { hook.run(); } catch (RuntimeException ignored) {} }
    }
    private void saveQueue(){
        if(index>=0&&index<queue.size())QueueStore.save(this,library,queue,queue.get(index),position,duration,queueOrigin);
        lastQueueWrite=SystemClock.elapsedRealtime();
    }
    private void changed() {
        saveQueue();publish();
        Library.Track track = index >= 0 && index < queue.size() ? library.find(queue.get(index)) : null;
        if (track == null) return;
        int playState = status.equals("playing") ? PlaybackState.STATE_PLAYING : status.equals("loading") ? PlaybackState.STATE_BUFFERING
            : status.equals("error") ? PlaybackState.STATE_ERROR : PlaybackState.STATE_PAUSED;
        MediaMetadata.Builder metadata=new MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE,track.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST,track.artist).putLong(MediaMetadata.METADATA_KEY_DURATION,duration);
        if(trackArtwork!=null)metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,trackArtwork).putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON,trackArtwork);
        session.setMetadata(metadata.build());
        session.setPlaybackState(new PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
            | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS
            | PlaybackState.ACTION_SEEK_TO | PlaybackState.ACTION_STOP)
            .setState(playState, position, playState == PlaybackState.STATE_PLAYING ? 1 : 0).build());
        // Let system controllers discover a session that already has a track and transport state.
        if (playState != PlaybackState.STATE_ERROR && !session.isActive()) session.setActive(true);
        if (!status.equals("error")) notifications.notify(NOTICE, notification());
    }
    private void foreground() { if (!foreground) { startForeground(NOTICE, notification()); foreground = true; } }
    private PendingIntent launcher() {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(this, 1, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private PendingIntent command(String op, int code) {
        Intent i = new Intent(this, PlaybackService.class).setAction(CONTROL).putExtra("op", op);
        return PendingIntent.getService(this, code, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }
    private Notification notification() {
        Library.Track track = index >= 0 && index < queue.size() ? library.find(queue.get(index)) : null;
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track == null ? "听屿" : track.title).setContentText(track == null ? "准备播放" : track.artist)
            .setContentIntent(launcher()).setOnlyAlertOnce(true).setShowWhen(false).setOngoing(wantsPlay).setLargeIcon(trackArtwork)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_previous, "上一首", command("prev", 2)).build())
            .addAction(new Notification.Action.Builder(wantsPlay ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play,
                wantsPlay ? "暂停" : "播放", command("toggle", 3)).build())
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_media_next, "下一首", command("next", 4)).build())
            .setStyle(new Notification.MediaStyle().setMediaSession(session.getSessionToken()).setShowActionsInCompactView(0, 1, 2)).build();
    }
    @Override public void onDestroy() {
        saveQueue();
        // Never close the shared source instance here: the UI keeps using it after this service stops.
        if(playbackSources!=null)cancelResolution();
        playReport.invalidate();
        handler.removeCallbacksAndMessages(null);unregisterReceiver(noisy);releasePlayer();focus.release();
        session.setActive(false); session.release(); notifications.cancel(NOTICE); active = null; snapshot = null; SLEEP.playerStopped();
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
