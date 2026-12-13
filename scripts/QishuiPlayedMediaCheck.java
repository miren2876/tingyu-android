package app.tingyu.music;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Uses real player sampling, never a network account or a pre-existing library history. */
public final class QishuiPlayedMediaCheck {
    private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        Library.Track original=Library.networkTrack(PlatformCatalog.QS,"1234","fixture","artist",180000);
        PlayReporting.Track nativeTrack=PlayReporting.Track.resolved(original,PlatformCatalog.QS,"1234",180000,false);
        PlayReporting.Track script=PlayReporting.Track.resolved(original,PlatformCatalog.QS,"1234",180000,true);
        PlayReporting.Track different=PlayReporting.Track.resolved(original,PlatformCatalog.QS,"1235",180000,true);
        check(nativeTrack.qishuiConsent(180000,false,true)==0,"main opt-in required");
        check(nativeTrack.qishuiConsent(180000,true,false)==PlayReporting.QISHUI,"one opt-in combines history and statistics");
        check(script.qishuiConsent(180000,true,false)==0&&script.qishuiConsent(180000,true,true)==PlayReporting.QISHUI,"known same-source script is a separate opt-in");
        check(script.qishuiConsent(30000,true,true)==0&&different.qishuiConsent(180000,true,true)==0,"no preview or different script ID");
        QishuiPlayedMedia recent=new QishuiPlayedMedia();List<PlayReporting.Event> events=new ArrayList<>();
        PlayReporting p=new PlayReporting(platform->"fixture-A",Runnable::run,(event,binding,allowed)->events.add(event),message->{},recent);
        for(int i=0;i<=5;i++)p.sample(1,nativeTrack,0,i*500,i*500,180000);
        check(recent.snapshot("fixture-A").size()==0,"opt-out cannot collect history");
        for(int i=0;i<=6;i++)p.sample(2,nativeTrack,PlayReporting.QISHUI,3000+i*500,i*500,180000);
        check(events.size()==1&&events.get(0).history()&&events.get(0).statistics(),"same real start drives both existing channels");
        p.seeking(true);p.sample(2,nativeTrack,PlayReporting.QISHUI,7000,91000,180000);p.seeking(false);
        p.sample(2,nativeTrack,PlayReporting.QISHUI,7250,91000,180000);
        p.sample(2,nativeTrack,PlayReporting.QISHUI,7750,91500,180000);
        p.interrupt();
        p.sample(2,nativeTrack,PlayReporting.QISHUI,9000,91500,180000);
        p.sample(2,nativeTrack,PlayReporting.QISHUI,9500,92000,180000);
        JSONObject item=recent.snapshot("fixture-A").json().getJSONObject(0);
        check(item.length()==4&&item.getString("media_id").equals("1234")&&item.getString("type").equals("track")&&item.getInt("duration")==180&&item.getLong("played_mills")==4000,"current item has duration in seconds and only listened milliseconds, no seek/pause padding");
        p.finish(false);
        check(events.size()==2&&events.get(1).playedMs==4000&&recent.snapshot("fixture-A").size()==1,"keeps recently finished track without double counting");
        check(recent.snapshot("fixture-B").size()==0,"wrong account can't read the list");
        QishuiPlayedMedia.Snapshot before=recent.snapshot("fixture-A");
        recent.clear();recent.observe("fixture-A","4444",60000,3000);
        check(!recent.current("fixture-A",before),"queued pre-revocation snapshot cannot be reused after re-enable");
        recent.observe("fixture-B","5555",60000,3000);
        check(recent.snapshot("fixture-A").size()==0,"new account removes prior account's in-memory rows");
        for(int i=1;i<=35;i++)recent.observe("fixture-B",String.valueOf(7000+i),60000,3000+i);
        JSONArray items=recent.snapshot("fixture-B").json();
        check(items.length()==30&&items.getJSONObject(0).getString("media_id").equals("7035")&&items.getJSONObject(29).getString("media_id").equals("7006"),"recent-first and bounded to 30");
        System.out.println("PASS: unified Qishui consent, real-progress history, wire units, scope invalidation and bounded list");
    }
}
