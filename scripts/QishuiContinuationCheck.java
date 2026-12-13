package app.tingyu.music;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public final class QishuiContinuationCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static JSONObject frame(String token,String status,String id,JSONArray tracks)throws Exception{
        return new JSONObject().put("queueFeed",token).put("status",status).put("id",id).put("queue",tracks);
    }
    private static Library.Track song(String id,String kind,int platformId){return new Library.Track(id,id,"fixture",kind,String.valueOf(platformId),10000,"");}
    private static JSONObject scene(String id,String title)throws Exception{return new JSONObject().put("id",id).put("title",title);}
    public static void main(String[] args)throws Exception{
        List<QishuiMode> modes=QishuiMode.modes(new JSONArray().put(scene("0007","跑步")).put(scene("7","重复")).put(scene("2147483648","溢出")).put(scene("not-a-scene","非法")).put(scene("8","")));
        check(modes.size()==3&&modes.get(0)==QishuiMode.DEFAULT&&modes.get(1)==QishuiMode.PERSONAL&&"7".equals(modes.get(2).scene),"mode identities preserved, bad and repeated scenes omitted");
        check(!modes.get(0).personal&&!modes.get(2).personal&&modes.get(1).personal,"only explicitly selected taste mode needs account scope");
        try{CatalogRequests.qishuiPublic("9999999999");throw new AssertionError("invalid scene reached provider");}catch(IOException expected){}
        AudiusCatalog.Result sample=new AudiusCatalog.Result("fixture",Collections.emptyList(),0);
        CatalogRequests.Reply fallback=CatalogRequests.qishuiAccountReply(new PlatformAccounts.PersonalFeed(sample,false));
        check(!fallback.personal&&fallback.note.contains("曲库汇总")&&CatalogRequests.qishuiAccountReply(new PlatformAccounts.PersonalFeed(sample,true)).personal,"do not advertise an account summary as provider-personalized");

        JSONArray ids=new JSONArray(Arrays.asList("a","b","c","d"));
        JSONObject atStart=frame("old-feed","playing","a",ids),nearEnd=frame("old-feed","playing","c",ids),newQueue=frame("new-feed","playing","c",ids);
        QishuiContinuation session=new QishuiContinuation();session.bind("old-feed");
        check(session.begin(atStart,true)==null&&session.begin(frame("old-feed","paused","c",ids),true)==null,"automatic continuation requires an active near-tail playing frame");
        QishuiContinuation.Read automatic=session.begin(nearEnd,true);
        check(automatic!=null&&session.busy()&&session.begin(nearEnd,false)==null,"only one fetch at a time");
        check(session.finish(automatic,false)&&session.belongsToQueue(automatic,nearEnd)&&!session.belongsToQueue(automatic,newQueue),"an accepted result cannot append after queue replacement");
        check(session.begin(nearEnd,true)==null,"automatic fetch only once for a playing song");
        QishuiContinuation.Read failed=session.begin(nearEnd,false);check(failed!=null&&session.finish(failed,true),"manual attempt records a provider failure");
        JSONObject last=frame("old-feed","playing","d",ids);
        check(session.begin(last,true)==null,"a failed feed stays paused until an explicit retry");
        QishuiContinuation.Read retry=session.begin(last,false);check(retry!=null,"manual retry stays available");
        session.close();check(!session.finish(retry,false)&&!session.belongsToQueue(retry,last),"invalidating a mode or account discards its in-flight result");
        session.bind("new-feed");QishuiContinuation.Read preview=session.begin(nearEnd,false);
        check(preview!=null&&preview.queue.isEmpty()&&session.finish(preview,false)&&!session.belongsToQueue(preview,newQueue),"manual preview cannot be rebound to a later queue");
        QishuiContinuation.Read cancelled=session.begin(newQueue,false);session.cancelRead();
        check(!session.finish(cancelled,false),"refresh cancels previous batch read without clearing player");
        check(session.begin(newQueue,false)!=null,"refresh did not invalidate live queue token");

        Library.Track old=song("old","qishui",100),fresh=song("fresh","qishui",101),other=song("foreign","qq",102);
        Library.Track badIdentity=song("invalid","qishui",0);
        check(QishuiContinuation.fresh(Collections.singletonList(old),Arrays.asList(old,null,fresh,other,badIdentity,fresh)).equals(Collections.singletonList(fresh)),"preserve queue order and accept only unique valid provider references");
        List<Library.Track> nearlyFull=new ArrayList<>();for(int i=0;i<399;i++)nearlyFull.add(song("song"+i,"qishui",300+i));
        check(QishuiContinuation.fresh(nearlyFull,Arrays.asList(fresh,song("extra","qishui",9999))).equals(Collections.singletonList(fresh)),"continuation retains 400-track limit");
        System.out.println("PASS Qishui modes, account-vs-summary labels, stale continuations, retry and scoped queue append model.");
    }
}
