package app.tingyu.music;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/** Exercises the platform selection and timing without a device, user session or network. */
public final class PlayReportingCheck {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    private static void frames(PlayReporting tracker,int serial,PlayReporting.Track picked,int mask,long at,int from,int count){
        for(int i=0;i<=count;i++)tracker.sample(serial,picked,mask,at+i*500L,from+i*500,picked.expectedMs);
    }
    public static void main(String[] args){
        Library.Track original=Library.networkTrack("qishui","111","song","author",12000);
        PlayReporting.Track wy=PlayReporting.Track.resolved(original,"netease","222",12000,true);
        PlayReporting.Track qs=PlayReporting.Track.resolved(original,"qishui","111",12000,false);
        PlayReporting.Track qq=PlayReporting.Track.resolved(original,"qq","0123456789ABCD",12000,true);
        check(wy!=null&&wy.id.equals("222")&&!wy.originalQishui,"actual matched ID supersedes Qishui selection origin");
        check(qs!=null&&qs.originalQishui&&qq!=null,"real account platform proofs");
        check(PlayReporting.Track.resolved(original,"kugou","222",12000,true)==null&&PlayReporting.Track.cached(original,"native:wy")==null,"unknown/cross-cached ownership is not inferred");
        check(!wy.fullLength(8000)&&!wy.fullLength(0)&&wy.fullLength(12000),"duration check rejects samples");
        PlayReporting.Track shortQs=PlayReporting.Track.resolved(original,"qishui","111",6000,true);
        check(shortQs.originalQishui&&!shortQs.fullLength(6000)&&shortQs.fullLength(12000),"same catalog ID does not let a script redefine the complete duration");
        Library.Track unknown=Library.networkTrack("netease","222","song","author",0);
        PlayReporting.Track guessed=PlayReporting.Track.resolved(unknown,"netease","222",12000,true);
        check(!guessed.fullLength(12000),"same catalog ID with unknown duration cannot be proven full-length by a script alone");
        PlaybackResolver.Candidate file=new PlaybackResolver.Candidate(null,"https://example.invalid/","","mf:test",StreamQuality.STANDARD,"",new byte[16]).withReport(wy).decryptedFile(new java.io.File("synthetic"));
        check(file.report==wy&&file.cek==null,"decrypted candidate preserves the original report proof");
        List<Runnable> queue=new ArrayList<>();List<PlayReporting.Event> sent=new ArrayList<>();
        AtomicReference<String> bound=new AtomicReference<>("fixture-A");
        PlayReporting tracker=new PlayReporting(p->bound.get(),queue::add,(event,key,allowed)->{
            check(allowed.getAsBoolean(),"sender only runs for authorized account");sent.add(event);
        },message->{},new QishuiPlayedMedia());
        frames(tracker,1,wy,0,100,0,12);
        check(queue.isEmpty(),"not opted in");
        frames(tracker,2,wy,PlayReporting.STATISTICS,10000,0,4);
        check(queue.isEmpty(),"must observe real playback before start");
        tracker.interrupt();tracker.seeking(true);
        frames(tracker,2,wy,PlayReporting.STATISTICS,18000,8000,6);
        tracker.seeking(false);
        frames(tracker,2,wy,PlayReporting.STATISTICS,23000,9500,2);
        check(queue.size()==1,"only the two advancing intervals after seek are added");
        tracker.finish(true);tracker.finish(false);
        for(Runnable task:queue)task.run();queue.clear();
        check(sent.size()==2&&sent.get(0).phase==PlayReporting.START&&sent.get(0).track==wy,"one start for final platform");
        check(sent.get(1).phase==PlayReporting.END&&sent.get(1).playedMs==3000&&!sent.get(1).substantial(),"seek-to-end does not count as an effective play");
        frames(tracker,3,qq,PlayReporting.STATISTICS,30000,0,6);
        tracker.finish(false);bound.set("fixture-B");
        for(Runnable task:queue)task.run();queue.clear();
        check(sent.size()==2,"queued requests cannot switch account");
        frames(tracker,4,qs,PlayReporting.HISTORY,40000,0,8);tracker.finish(false);
        check(queue.size()==1,"old recent-only authorization never emits time or counters");
        queue.remove(0).run();
        check(sent.get(2).history()&&!sent.get(2).statistics(),"legacy Qishui consent is not broadened");
        frames(tracker,5,qs,PlayReporting.STATISTICS,50000,0,20);
        tracker.finish(false);
        check(queue.size()==3,"independent statistics supports start, progress, end");
        tracker.invalidate();for(Runnable task:queue)task.run();
        check(sent.size()==3,"revocation invalidates all queued phases");
        System.out.println("PASS: actual provider identity, precise time, account and consent boundaries, no seek padding");
    }
}
