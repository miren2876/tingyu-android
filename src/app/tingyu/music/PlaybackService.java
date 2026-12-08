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
    static final String CONTROL = "app.tingyu.music.CONTROL";
    /** 音质变了：同一首重新取链，并回到原来的播放进度。 */
    static final String RELOAD = "app.tingyu.music.RELOAD";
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
        return value.matches("auto|standard|high")?value:"auto";
    }
    private String qualityPreference(){return quality(this);}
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
    private boolean preparedCache;
    /** 播放失败降档重试用：非空表示本次强制用该档位。 */
    private String forceQuality = "";
    private int downgrades = 0;
    private boolean retrying = false;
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
        } else if (QUEUE_EDIT.equals(intent.getAction())) {
            edit(intent.getStringExtra("op"), intent.getIntExtra("a", -1), intent.getIntExtra("b", -1));
        } else if (RELOAD.equals(intent.getAction())) {
            foreground();
            reload();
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
    /** 等解密副本就绪（最多约 90 秒），好了就按本地文件播。 */
    private void awaitDecrypted(MediaPlayer fresh, Library.Track track, int tries) {
        if (player != fresh) return;
        if (PlaybackCache.get(this).has(track.id)) {
            prepare(fresh, track, "file://" + PlaybackCache.get(this).file(track.id).getAbsolutePath(), "");
            return;
        }
        if (tries > 180) { failedTrack("解密超时，请重试"); return; }
        handler.postDelayed(() -> awaitDecrypted(fresh, track, tries + 1), 500);
    }

    private void reload() {
        if (index < 0 || index >= queue.size()) return;
        int resume = position;
        try { if (player != null && prepared) resume = player.getCurrentPosition(); } catch (IllegalStateException ignored) {}
        final int at = Math.max(0, resume);
        open(index);
        resumeAt(at, 0);
    }
    /** 重新取链是异步的，等播放器准备好再跳回原来的位置。 */
    private void resumeAt(final int at, final int tries) {
        handler.postDelayed(() -> {
            if (active != this || index < 0) return;
            if (prepared) { seek(at); return; }
            if (tries < 30) resumeAt(at, tries + 1);
        }, 300);
    }
    private void open(int next) {
        Diagnostics.log("play", "open index=" + next + " queue=" + queue.size());
        Library.Track track = next < 0 || next >= queue.size() ? null : library.find(queue.get(next));
        if (track == null) { fail("歌曲已不可用。"); return; }
        playbackSources.cancelPlayback();releasePlayer();
        handler.removeCallbacks(prepareGuard);
        stage = PlatformCatalog.isReference(track) ? "resolve" : "";
        if (!retrying) { downgrades = 0; forceQuality = ""; }
        retrying = false;
        index = next; position = 0; duration = track.duration; wantsPlay = true; resumeOnGain = false;
        error = ""; notice = ""; status = "loading";
        MediaPlayer fresh=new MediaPlayer();
        player=fresh;trackArtwork=null;
        changed();
        MEDIA.execute(()->{
            android.graphics.Bitmap image=ArtworkCache.get(this).thumbnail(track);
            handler.post(()->{if(player==fresh&&active==this&&image!=null){trackArtwork=image;changed();}});
        });
        if(!PlatformCatalog.isReference(track)){prepare(fresh,track,null,"");return;}
        // 播过一次的音频已留在本地时直接用它，既快又能离线。
        if(PlaybackCache.get(this).has(track.id)){
            preparedCache=true;
            prepare(fresh,track,"file://"+PlaybackCache.get(this).file(track.id).getAbsolutePath(),"");
            preparedCache=false;
            return;
        }
        // An enabled script source tries first; when it yields no usable URL the platform's own address is
        // still fetched (even if only a trial clip), so a failing script never leaves the user with silence.
        if(playbackSources.resolveEnabled(track,forceQuality,(grant,headers,reason)->handler.post(()->{
            if(player!=fresh||active!=this)return;
            if(!grant.isEmpty()){prepare(fresh,track,grant,headers);return;}
            platformMedia(fresh,track,reason);
        })))return;
        platformMedia(fresh,track,"");
    }
    /** Resolves the platform address off the main thread and then prepares on it. */
    private void platformMedia(MediaPlayer fresh,Library.Track track,String scriptReason){
        final String script=Library.label(scriptReason,"",140);
        MEDIA.execute(()->{
            String url="",headers="",note="",denied="";
            try{
                PlatformCatalog.Media resolved=PlatformCatalog.media(track,PlatformAccounts.availableSession(this,track.kind),qualityPreference());
                url=resolved.url;headers=resolved.headers;note=resolved.note;
            }catch(Exception e){denied=PublicHttps.message(e,"原平台未返回可播放的地址。");}
            final String grant=url,extra=headers,noticeText=fallbackNote(script,note);
            final String failure=script.isEmpty()?"平台未授权播放："+denied:"音源脚本未取到地址（"+script+"），平台也未授权播放："+denied;
            handler.post(()->{
                if(player!=fresh||active!=this)return;
                if(grant.isEmpty()){failedTrack(Library.label(failure,"原平台未返回可播放地址。",220));return;}
                notice=noticeText;
                prepare(fresh,track,grant,extra);
            });
        });
    }
    /** Says which fallback happened; the platform's own trial note follows when there is one. */
    private static String fallbackNote(String scriptReason,String platformNote){
        String base=Library.label(platformNote,"",150);
        String script=Library.label(scriptReason,"",140);
        if(script.isEmpty())return base;
        String lead="音源未返回可用地址，已回退到平台。";
        // 脚本给的原始原因必须露出来：否则用户只能看到一句笼统的「未返回地址」，无从判断是域名、会员、还是脚本执行失败。
        String reason=script.isEmpty()?"":"（"+script+"）";
        return Library.label(lead+reason+(base.isEmpty()?"":" "+base),lead,220);
    }
    private static final int PREPARE_TIMEOUT_MS=20000;
    private String stage="";
    private final Runnable prepareGuard=()->{
        if(prepared||player==null)return;
        if(!"loading".equals(status)&&!"playing".equals(status))return;
        failedTrack("打开音频超时（20 秒）。音源地址可能需要特定网络、会员或已过期，可以换一首，或去音源设置换源。");
    };
    private void prepare(MediaPlayer fresh,Library.Track track,String grantedUrl,String headersJson){
        final MediaPlayer target=fresh;
        try {
            Diagnostics.log("play", "prepare track=" + track.id + " kind=" + track.kind + " url=" + Diagnostics.safeUrl(grantedUrl == null ? "(library)" : grantedUrl));
        } catch (RuntimeException ignored) {}
        // 加密流不能直接交给播放器：先下载+解密，落盘后再按本地文件播。
        if (grantedUrl != null && grantedUrl.startsWith("http") && Qmc2.looksEncryptedUrl(grantedUrl)) {
            String ekey = Qmc2.ekeyFor(grantedUrl);
            if (ekey == null) {
                // 脚本接口没给钥匙时，用配置好的 QQ 音乐登录态向官方接口要一次。
                String fetched = QqEkey.fetch(this, track.source, Qmc2.filenameOf(grantedUrl));
                if (!fetched.isEmpty()) {
                    Qmc2.rememberEkey(grantedUrl, fetched);
                    ekey = fetched;
                }
            }
            if (ekey == null || ekey.isEmpty()) {
                Diagnostics.log("qmc", "加密流没有 ekey，无法播放");
                failedTrack("该曲只有加密格式（.mflac / .mgg）；在设置里填入 QQ 音乐登录态后可本机解密");
                return;
            }
            stage = "buffering"; changed();
            PlaybackCache.get(this).save(track.id, grantedUrl, headersJson);
            awaitDecrypted(fresh, track, 0);
            return;
        }
        // 网络地址播出来的同时留一份本地副本；下一首之前就绪，不阻塞播放。
        if(grantedUrl!=null&&grantedUrl.startsWith("http"))PlaybackCache.get(this).save(track.id,grantedUrl,headersJson);
        try {
            fresh.setAudioAttributes(attributes);
            fresh.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);
            fresh.setOnPreparedListener(p -> {
                if (p != player) return;
                handler.removeCallbacks(prepareGuard);
                stage="";
                prepared = true; duration = Math.max(0, p.getDuration());
                downgrades = 0; forceQuality = "";
                if (wantsPlay) resume(); else { status = "paused"; changed(); }
            });
            fresh.setOnCompletionListener(p -> { if (p == player) step(1, true); });
            fresh.setOnErrorListener((p, what, extra) -> {
                if (p == player) {
                    handler.removeCallbacks(prepareGuard);
                    boolean online = track.kind.matches("url|audius|script|netease|qishui");
                    Diagnostics.log("play", "播放器报错 what=" + what + " extra=" + extra + " online=" + online + " downgrades=" + downgrades);
                    // 本地副本坏了先删掉，免得下次还用它。
                    if (PlaybackCache.get(PlaybackService.this).has(track.id)) {
                        PlaybackCache.get(PlaybackService.this).remove(track.id);
                    }
                    // 在线取流失败就降档再试：320k → 128k，两次为止。
                    if (online && downgrades < 2) {
                        downgrades++;
                        forceQuality = downgrades == 1 ? "320k" : "128k";
                        retrying = true;
                        Diagnostics.log("play", "× 播放失败，降到 " + forceQuality + " 重试");
                        open(index);
                        return true;
                    }
                    failedTrack(online ? "无法播放在线音源，请检查链接、账号状态和网络。" : "无法播放文件，请重新选择或检查格式。");
                }
                return true;
            });
            if(grantedUrl==null){
                library.bind(fresh,track);
                stage="buffering";
                handler.removeCallbacks(prepareGuard);
                handler.postDelayed(prepareGuard,PREPARE_TIMEOUT_MS);
                fresh.prepareAsync();
                changed();
                return;
            }
        } catch (IOException | RuntimeException e) {
            failedTrack(track.kind.equals("file") ? "无法读取文件，请从系统选择器重新导入。" : "无法打开音频来源。");
            return;
        }
        // 网络音源交给本地代理（照 YinDong 的 LocalAudioProxy）：播放器只连 127.0.0.1，
        // UA/Referer、Range、跨协议跳转、证书问题全部由代理处理，播放器网络栈不参与。
        String proxyUrl = LocalAudioProxy.get().register(grantedUrl, headersJson);
        if (proxyUrl == null) { failedTrack("无法建立本地播放通道。"); return; }
        stage="buffering";
        handler.removeCallbacks(prepareGuard);
        handler.postDelayed(prepareGuard,PREPARE_TIMEOUT_MS);
        try {
            target.setDataSource(proxyUrl);
            target.prepareAsync();
            changed();
        } catch (IOException | RuntimeException e) {
            handler.removeCallbacks(prepareGuard);
            failedTrack("无法打开本地播放通道。");
        }
    }

    private void resume() {
        if (index < 0) return;
        foreground();
        wantsPlay = true;
        if (player == null) { open(index); return; }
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
        releasePlayer(); abandon(); wantsPlay = false; resumeOnGain = false;
        stage=""; handler.removeCallbacks(prepareGuard);
        status = "error"; error = message; notice = "";
        if (foreground) { stopForeground(STOP_FOREGROUND_REMOVE); foreground = false; }
        changed();
    }
    static String stateText() { return snapshot; }
    private void releasePlayer() {
        prepared = false;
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
                .put("radio",radio).put("sleep", Math.max(0, sleepUntil - SystemClock.elapsedRealtime())).put("sleepPending",pendingSleep).toString();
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
        if(playbackSources!=null)playbackSources.cancelPlayback();
        handler.removeCallbacksAndMessages(null);unregisterReceiver(noisy);releasePlayer();abandon();
        session.setActive(false); session.release(); notifications.cancel(NOTICE); active = null; snapshot = null;
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
