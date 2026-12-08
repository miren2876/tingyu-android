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
    private static PlaybackService active;
    private static volatile String snapshot;
    /** 状态变化回调；由 Activity 注入，每次 publish 后触发一次。 */
    static volatile Runnable onChanged;
    private static volatile int pendingSleep;

    static void setSleep(int value) {
        int minutes = Math.min(120, Math.max(0,value));
        PlaybackService service = active;
        if (service != null && minutes > 0 && "playing".equals(service.status)) {
            pendingSleep = 0;
            service.sleepUntil = SystemClock.elapsedRealtime() + minutes * 60000L;
        } else {
            pendingSleep = minutes;
            if (service != null) service.sleepUntil = 0;
        }
        if (service != null) service.publish();
    }

    private static PlaybackMode savedMode(Context context) {
        return PlaybackMode.fromKey(context.getSharedPreferences(PREFS, MODE_PRIVATE).getString("mode", null));
    }
    static String quality(Context context){
        String value=context.getSharedPreferences(PREFS,MODE_PRIVATE).getString("quality","auto");
        return StreamQuality.validMode(value)?value:"auto";
    }
    static void reloadQuality(){PlaybackService service=active;if(service!=null)service.reload();}
    static String state(Context context) {
        String current = snapshot;
        return current != null ? current : "{\"status\":\"idle\",\"queue\":[],\"id\":\"\",\"position\":0,\"duration\":0,\"error\":\"\",\"notice\":\"\",\"sleep\":0,\"sleepPending\":" + pendingSleep + ",\"mode\":\"" + savedMode(context).key + "\"}";
    }
    // Called on the application main thread; no player has to be started to set a preference.
    static void cycleMode(Context context) {
        PlaybackMode next = (active == null ? savedMode(context) : active.mode).next();
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString("mode", next.key).apply();
        if (active != null) { active.mode = next; active.publish(); }
    }
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayList<String> queue = new ArrayList<>();
    private final Random random = new Random();
    private final AudioAttributes attributes = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    private Library library;
    private SourcePlugins playbackSources;
    private AudioManager audio;
    private AudioFocusRequest focus;
    private NotificationManager notifications;
    private MediaSession session;
    private MediaPlayer player;
    private static final java.util.concurrent.ExecutorService MEDIA=java.util.concurrent.Executors.newFixedThreadPool(2);
    private android.graphics.Bitmap trackArtwork;
    private int index = -1, duration, position, consecutiveFailures;
    private PlaybackResolver resolver;
    private int openSerial;
    private String actualQuality="",actualSource="",proxyUrl;
    private String status = "idle", error = "", notice = "";
    private PlaybackMode mode = PlaybackMode.ALL;
    private boolean prepared, wantsPlay, hasFocus, resumeOnGain, foreground, radio;
    private long sleepUntil;

    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) { if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause(true); }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (sleepUntil != 0 && SystemClock.elapsedRealtime() >= sleepUntil) { sleepUntil = 0; pause(true); }
            if (prepared && player != null) {
                try { position = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
            }
            publish();
            handler.postDelayed(this, 400);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        mode = savedMode(this);
        active = this;
        library = Library.get(this);
        playbackSources=SourcePlugins.get(this);
        audio = getSystemService(AudioManager.class);
        notifications = getSystemService(NotificationManager.class);
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "音乐播放", NotificationManager.IMPORTANCE_LOW));
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes)
            .setWillPauseWhenDucked(true).setOnAudioFocusChangeListener(this::focusChanged, handler).build();
        session = new MediaSession(this, "Tingyu");
        session.setSessionActivity(launcher());
        session.setCallback(new MediaSession.Callback() {
            @Override public void onPlay() { resume(); }
            @Override public void onPause() { pause(true); }
            @Override public void onSkipToNext() { step(1, false); }
            @Override public void onSkipToPrevious() { step(-1, false); }
            @Override public void onSeekTo(long pos) { seek((int) Math.max(0, Math.min(pos, Integer.MAX_VALUE))); }
            @Override public void onStop() { stopSelf(); }
        }, handler);
        session.setActive(true);
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(noisy, filter);
        handler.post(ticker);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) { stopSelf(); return START_NOT_STICKY; }
        if (LOAD.equals(intent.getAction())) {
            foreground();
            ArrayList<String> ids = intent.getStringArrayListExtra("queue");
            String id = intent.getStringExtra("id");
            ArrayList<String> valid = new ArrayList<>();
            if (ids != null) for (String key : ids) if (valid.size() < 400 && library.find(key) != null && !valid.contains(key)) valid.add(key);
            int next = valid.indexOf(id);
            if (next < 0) { fail("列表中找不到这首歌，请刷新音乐库。"); return START_NOT_STICKY; }
            queue.clear(); queue.addAll(valid);
            consecutiveFailures=0;
            radio = intent.getBooleanExtra("radio",false);
            mode = radio ? PlaybackMode.ALL : savedMode(this);
            open(next);
        } else if (APPEND.equals(intent.getAction())) {
            ArrayList<String> more = intent.getStringArrayListExtra("queue");
            int added = 0;
            if (more != null) for (String key : more) {
                if (queue.size() >= 400) break;
                if (library.find(key) == null || queue.contains(key)) continue;
                queue.add(key); added++;
            }
            if (added > 0) { Diagnostics.log("queue", "追加 " + added + " 首，现在 " + queue.size()); changed(); }
        } else if (QUEUE_EDIT.equals(intent.getAction())) {
            edit(intent.getStringExtra("op"), intent.getIntExtra("a", -1), intent.getIntExtra("b", -1));
        } else if (CONTROL.equals(intent.getAction())) {
            String op = intent.getStringExtra("op");
            int value = intent.getIntExtra("value", 0);
            if (op != null) switch (op) {
                case "toggle": if (wantsPlay) pause(true); else resume(); break;
                case "next": step(1, false); break;
                case "prev": step(-1, false); break;
                case "seek": seek(value); break;
                case "sleep": setSleep(value); break;
                case "stop": stopSelf(); break;
                default: break;
            }
            if (index < 0) stopSelf();
        }
        return START_NOT_STICKY;
    }

    /** op=move(a→b) / remove(a)。正在播放的那首不允许删，避免播放中与队列脱节。 */
    private void edit(String op, int a, int b) {
        Diagnostics.log("queue", "队列操作 " + op + " a=" + a + " b=" + b + " size=" + queue.size());
        if (a < 0 || (a >= queue.size() && !"clear".equals(op))) return;
        if ("move".equals(op)) {
            if (b < 0 || b >= queue.size() || a == b) return;
            String item = queue.remove(a);
            queue.add(b, item);
            if (index == a) index = b;
            else if (a < index && b >= index) index--;
            else if (a > index && b <= index) index++;
            changed();
        } else if ("clear".equals(op)) {
            if (index < 0 || index >= queue.size()) return;
            String keep = queue.get(index);
            queue.clear();
            queue.add(keep);
            index = 0;
            changed();
        } else if ("remove".equals(op)) {
            if (a == index || queue.size() <= 1) return;
            queue.remove(a);
            if (a < index) index--;
            changed();
        }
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
    private void open(int next,boolean play,int at){
        Library.Track track=trackAt(next);
        if(track==null){fail("歌曲已不可用。");return;}
        cancelResolution();releasePlayer();handler.removeCallbacks(prepareGuard);
        int run=++openSerial;
        index=next;position=at;duration=track.duration;wantsPlay=play;resumeOnGain=false;
        status="loading";error="";notice="";stage="resolve";trackArtwork=null;
        actualQuality="";actualSource="";
        changed();
        MEDIA.execute(()->{
            android.graphics.Bitmap image=ArtworkCache.get(this).thumbnail(track);
            handler.post(()->{if(run==openSerial&&active==this&&image!=null){trackArtwork=image;changed();}});
        });
        PlaybackCache.Entry cached=PlaybackCache.get(this).entry(track.id);
        if(PlatformCatalog.isReference(track)){
            android.net.ConnectivityManager network=getSystemService(android.net.ConnectivityManager.class);
            if(network==null||network.getActiveNetwork()!=null){
                resolver=playbackSources.resolve(track,quality(this));
                nextCandidate(resolver,track);return;
            }
            if(cached==null){failedTrack("当前没有网络或可用的播放缓存。");return;}
        }
        if(cached!=null){
            prepare(newPlayer(),track,PlaybackResolver.Candidate.cached(cached,PlatformCatalog.isReference(track)?"离线播放本地缓存。":""));return;
        }
        if("cached".equals(track.kind)){failedTrack("播放缓存已失效，请联网刷新歌单后重试。");return;}
        prepare(newPlayer(),track,null);
    }
    private MediaPlayer newPlayer(){player=new MediaPlayer();return player;}
    private void cancelResolution(){PlaybackResolver old=resolver;resolver=null;if(old!=null)old.cancel();playbackSources.cancelPlayback();}
    private void nextCandidate(PlaybackResolver request,Library.Track track){
        releasePlayer();handler.removeCallbacks(prepareGuard);
        stage="resolve";status="loading";actualQuality="";actualSource="";notice="";changed();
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
        if(candidate!=null&&candidate.file!=null)PlaybackCache.get(this).remove(track.id);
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
            prepare(target,track,PlaybackResolver.Candidate.cached(entry,candidate.note));return;
        }
        if(tries>=60){failedCandidate(target,track,candidate,"加密音频未能准备完成。");return;}
        handler.postDelayed(()->awaitDecrypted(target,track,candidate,tries+1),500);
    }
    private void prepare(MediaPlayer fresh,Library.Track track,PlaybackResolver.Candidate candidate){
        File saved=candidate==null?null:candidate.file;
        String grantedUrl=candidate==null?null:candidate.url;
        String headers=candidate==null?"":candidate.headers;
        StreamQuality tier=candidate==null?StreamQuality.UNKNOWN:candidate.tier;
        String source=candidate==null?"":candidate.platform;
        stage="buffering";changed();
        if(grantedUrl!=null&&(Qmc2.looksEncryptedUrl(grantedUrl)||QishuiPlayback.keyFor(grantedUrl)!=null)){
            if(QishuiPlayback.keyFor(grantedUrl)==null&&Qmc2.ekeyFor(grantedUrl)==null){failedCandidate(fresh,track,candidate,"音频没有可用解密数据。");return;}
            PlaybackCache.get(this).save(track.id,grantedUrl,headers,tier,source);
            awaitDecrypted(fresh,track,candidate,0);return;
        }
        try{
            fresh.setAudioAttributes(attributes);
            fresh.setWakeMode(getApplicationContext(),PowerManager.PARTIAL_WAKE_LOCK);
            fresh.setOnPreparedListener(p->{
                if(p!=player)return;
                handler.removeCallbacks(prepareGuard);
                stage="";prepared=true;duration=Math.max(0,p.getDuration());
                actualQuality=candidate==null?"":tier.key;actualSource=source;
                notice=candidate==null?"":candidate.note;
                if(position>0&&duration>0)try{p.seekTo(Math.min(position,Math.max(0,duration-1)));}catch(IllegalStateException ignored){}
                if(grantedUrl!=null&&notice.isEmpty())PlaybackCache.get(this).save(track.id,grantedUrl,headers,tier,source);
                Diagnostics.log("play","就绪 "+track.id+" "+source+" "+tier.key+(saved!=null?"（缓存）":""));
                if(wantsPlay)resume();else{status="paused";changed();}
            });
            fresh.setOnCompletionListener(p->{if(p==player)step(1,true);});
            fresh.setOnErrorListener((p,what,extra)->{
                Diagnostics.log("play","media player error what="+what+" extra="+extra+" kind="+track.kind+" src="+(track.source==null?"":track.source.substring(0,Math.min(80,track.source.length()))));
            failedCandidate(p,track,candidate,"播放器无法打开此音源（"+what+"/"+extra+"）。");return true;
            });
            if(saved!=null)PlaybackCache.bind(saved,fresh::setDataSource);
            else if(grantedUrl==null&&"url".equals(track.kind)){
            // Streams straight from the CDN prepare but stay silent on some devices, so download the
            // file first (the same path offline saving already uses) and hand MediaPlayer a local file.
            File localFile=library.offlineFile(track);
            if(localFile.isFile()&&localFile.length()>0){fresh.setDataSource(localFile.getPath());}
            else{
                status="loading";stage="download";changed();
                MediaPlayer target=fresh;
                MEDIA.execute(()->{
                    final String problem=downloadAudio(track.id);
                    final File got=library.offlineFile(track);
                    handler.post(()->{
                        if(target!=player)return;
                        if(got.isFile()&&got.length()>0){releasePlayer();handler.post(()->{if(active==this)prepare(newPlayer(),track,null);});return;}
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
        if (player == null) { if(resolver==null)open(index); else {status="loading";changed();} return; }
        if (!prepared) { status = "loading"; changed(); return; }
        if (!hasFocus) hasFocus = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        if (!hasFocus) { wantsPlay = false; error = "暂时无法取得音频焦点。"; status = "paused"; changed(); return; }
        try {
            if (duration > 0 && position >= duration) player.seekTo(0);
            player.start();
            consecutiveFailures=0;
            if (pendingSleep>0) { sleepUntil=SystemClock.elapsedRealtime()+pendingSleep*60000L; pendingSleep=0; }
            error = ""; status = "playing"; changed();
        } catch (IllegalStateException e) { fail("无法继续播放，请重新选择歌曲。"); }
    }

    private void pause(boolean giveUpFocus) {
        wantsPlay = false;
        if (giveUpFocus) { resumeOnGain = false; abandon(); }
        if (prepared && player != null) {
            try { player.pause(); position = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        }
        if (index >= 0 && !status.equals("error")) status = "paused";
        if (foreground && giveUpFocus) { stopForeground(STOP_FOREGROUND_DETACH); foreground = false; }
        changed();
    }

    private void abandon() { audio.abandonAudioFocusRequest(focus); hasFocus = false; }
    private void focusChanged(int change) {
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            hasFocus = true;
            if (resumeOnGain) { resumeOnGain = false; resume(); }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) pause(true);
        else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
            resumeOnGain = wantsPlay; hasFocus = false; pause(false);
        }
    }
    private void seek(int ms) {
        if (prepared && player != null) try { player.seekTo(Math.max(0, Math.min(duration, ms))); publish(); }
        catch (IllegalStateException ignored) {}
    }
    private void step(int delta, boolean ended) {
        if (queue.isEmpty()) return;
        int next = mode.trackIndex(index, queue.size(), delta, ended, random);
        if (next < 0) { pause(true); position = duration; publish(); return; }
        foreground(); open(next);
    }
    private void failedTrack(String message) {
        if(radio&&queue.size()>1&&++consecutiveFailures<=Math.min(3,queue.size()-1)) { step(1,false); return; }
        fail(message);
    }
    private void fail(String message) {
        cancelResolution();releasePlayer();abandon();wantsPlay=false;resumeOnGain=false;actualQuality="";actualSource="";
        stage=""; handler.removeCallbacks(prepareGuard);
        status = "error"; error = message; notice = "";
        if (foreground) { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false; }
        changed();
    }
    static String stateText() { return snapshot; }
    private void releasePlayer() {
        prepared=false;
        if(proxyUrl!=null){LocalAudioProxy.get().unregister(proxyUrl);proxyUrl=null;}
        MediaPlayer old = player; player = null;
        if (old != null) old.release();
    }

    private void publish() {
        try {
            snapshot = new JSONObject().put("status", status).put("id", index < 0 || index >= queue.size() ? "" : queue.get(index))
                .put("position", position).put("duration", duration).put("queue", new JSONArray(queue)).put("mode", mode.key)
                // `error` keeps carrying the trial/fallback note so the current UI shows it; `notice` is the
                // explicit field for the same text and never means the track failed.
                .put("error", error.isEmpty() ? notice : error).put("notice", notice).put("stage",stage)
                .put("quality",actualQuality).put("audioSource",actualSource).put("radio",radio).put("sleep", Math.max(0, sleepUntil - SystemClock.elapsedRealtime())).put("sleepPending",pendingSleep).toString();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        final Runnable hook = onChanged;
        if (hook != null) { try { hook.run(); } catch (RuntimeException ignored) {} }
    }
    private void changed() {
        publish();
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
        // Never close the shared source instance here: the UI keeps using it after this service stops.
        if(playbackSources!=null)cancelResolution();
        handler.removeCallbacksAndMessages(null);unregisterReceiver(noisy);releasePlayer();abandon();
        session.setActive(false); session.release(); notifications.cancel(NOTICE); active = null; snapshot = null;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
