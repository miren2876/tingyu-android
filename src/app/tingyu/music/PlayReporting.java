package app.tingyu.music;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/** Report from the prepared playback candidate, never from the browse or queue origin. */
final class PlayReporting {
    static final int HISTORY=1, STATISTICS=2, QISHUI=HISTORY|STATISTICS;
    static final int START=1, PROGRESS=2, END=3;
    private static final long REQUIRED_MS=3000, MAX_GAP_MS=1500;

    static final class Track {
        final String platform,id;
        final int expectedMs;
        final boolean script,originalQishui;
        private Track(String platform,String id,int expectedMs,boolean script,boolean originalQishui){
            this.platform=platform;this.id=id;this.expectedMs=expectedMs;this.script=script;this.originalQishui=originalQishui;
        }
        static Track resolved(Library.Track original,String platform,String id,int expectedMs,boolean script){
            if(!PlatformCatalog.accountPlatform(platform)||!PlatformCatalog.trackId(platform,id)||"script".equals(original.kind))return null;
            boolean sameRecording=platform.equals(original.kind)&&id.equals(original.source);
            // A script cannot establish the full length of an already identified catalog recording.
            return new Track(platform,id,sameRecording?original.duration:expectedMs,script,sameRecording&&PlatformCatalog.QS.equals(platform));
        }
        static Track cached(Library.Track original,String source){
            if(!source.equals("native:"+PlatformBrowse.code(original.kind)))return null;
            return resolved(original,original.kind,original.source,original.duration,false);
        }
        static int scriptDuration(double seconds){return seconds>0&&seconds<=86400?(int)Math.round(seconds*1000):0;}
        boolean fullLength(int mediaMs){return expectedMs>0&&mediaMs>0&&Math.abs((long)expectedMs-mediaMs)<=2000;}
        int qishuiConsent(int mediaMs,boolean enabled,boolean scripts){
            return enabled&&PlatformCatalog.QS.equals(platform)&&fullLength(mediaMs)&&(!script||scripts&&originalQishui)?QISHUI:0;
        }
    }

    static final class Event {
        final Track track;
        final int consent,phase,durationMs,positionMs;
        final long playedMs,startedAt;
        final boolean completed;
        Event(Track track,int consent,int phase,int durationMs,int positionMs,long playedMs,long startedAt,boolean completed){
            this.track=track;this.consent=consent;this.phase=phase;this.durationMs=durationMs;this.positionMs=positionMs;
            this.playedMs=playedMs;this.startedAt=startedAt;this.completed=completed;
        }
        boolean statistics(){return (consent&STATISTICS)!=0;}
        boolean history(){return (consent&HISTORY)!=0;}
        boolean substantial(){return durationMs>0&&playedMs*5>=(long)durationMs*4;}
    }
    interface Sender { void send(Event event,String binding,BooleanSupplier authorized); }

    private final Function<String,String> account;
    private final Executor executor;
    private final Sender sender;
    private final Consumer<String> diagnostics;
    private final QishuiPlayedMedia recent;
    private volatile long generation;
    private Track current;
    private String bound="";
    private int serial=-1,attempted=-1,previous,mediaDuration,consent;
    private long last=-1,played,startedAt;
    private boolean seeking,started,progressSent,discarded;

    PlayReporting(Function<String,String> account,Executor executor,Sender sender,Consumer<String> diagnostics,QishuiPlayedMedia recent){
        this.account=account;this.executor=executor;this.sender=sender;this.diagnostics=diagnostics;this.recent=recent;
    }
    void interrupt(){last=-1;}
    void seeking(boolean value){seeking=value;interrupt();}
    void invalidate(){generation++;current=null;interrupt();}

    void sample(int playSerial,Track track,int allowed,long now,int position,int duration){
        if(track==null||allowed==0||seeking||position<0){interrupt();return;}
        if(current!=track||serial!=playSerial){
            finish(false);
            if(attempted==playSerial)return;
            serial=playSerial;current=track;consent=allowed;played=0;started=false;progressSent=false;discarded=false;
            bound=account.apply(track.platform);startedAt=System.currentTimeMillis()/1000;interrupt();
            if(bound.isEmpty())diagnostics.accept(PlatformCatalog.name(track.platform)+"未关联可用账号，本次未发送。");
        }
        if(discarded||bound.isEmpty())return;
        if(allowed!=consent||!bound.equals(account.apply(track.platform))){
            discarded=true;generation++;interrupt();
            diagnostics.accept("播放期间账号或上报授权变更，本次不补报。");return;
        }
        if(last>=0){
            long elapsed=now-last;
            int advanced=position-previous;
            if(elapsed>0&&elapsed<=MAX_GAP_MS&&advanced>0&&advanced<=elapsed+250)played+=Math.min(elapsed,advanced);
        }
        last=now;previous=position;mediaDuration=duration;
        if(consent==QISHUI&&PlatformCatalog.QS.equals(track.platform)&&played>=REQUIRED_MS)recent.observe(bound,track.id,duration,played);
        if(!started&&played>=REQUIRED_MS){
            attempted=playSerial;started=emit(START,false);
            if(!started)discarded=true;
        }
        if(started&&!progressSent&&PlatformCatalog.QS.equals(track.platform)&&(consent&STATISTICS)!=0&&played>=10_000){
            progressSent=true;emit(PROGRESS,false);
        }
    }
    void finish(boolean completed){
        if(current!=null&&started&&!discarded&&(consent&STATISTICS)!=0)emit(END,completed);
        current=null;interrupt();
    }
    private boolean emit(int phase,boolean completed){
        Event event=new Event(current,consent,phase,mediaDuration,previous,played,startedAt,completed);
        long accepted=generation;
        String snapshot=bound;
        try{
            executor.execute(()->{
                BooleanSupplier authorized=()->generation==accepted&&snapshot.equals(account.apply(event.track.platform));
                if(authorized.getAsBoolean())sender.send(event,snapshot,authorized);
            });
            return true;
        }catch(RejectedExecutionException e){diagnostics.accept("上报队列已满，本次未发送，不会补报。");return false;}
    }
}
