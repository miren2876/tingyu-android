package app.tingyu.music;

import android.app.Activity;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.json.JSONException;
import org.json.JSONObject;

/** One active mode; the view and playback binding can outlive one another. */
final class NativeQishuiFeed {
    interface Start {void play(List<Library.Track> rows,String id,String title,String token,boolean openPlayer);}
    private static final class Session {
        final QishuiMode mode;
        final PlatformAccounts.QishuiScope scope;
        final QishuiContinuation continuation=new QishuiContinuation();
        NativePlaylistPage page;
        List<Library.Track> tracks=Collections.emptyList();
        String title,note="",art="";
        Object load;
        boolean playWhenReady,includesAccountSummary;
        Session(QishuiMode mode,PlatformAccounts.QishuiScope scope,NativePlaylistPage page){
            this.mode=mode;this.scope=scope;this.page=page;title="汽水 · "+mode.title;
        }
    }
    private final Activity host;
    private final PlatformAccounts accounts;
    private final Executor network;
    private final Predicate<NativePlaylistPage> visible;
    private final Start start;
    private final Consumer<String> notice;
    private Session active;

    NativeQishuiFeed(Activity host,PlatformAccounts accounts,Executor network,Predicate<NativePlaylistPage> visible,Start start,Consumer<String> notice){
        this.host=host;this.accounts=accounts;this.network=network;this.visible=visible;this.start=start;this.notice=notice;
    }
    void open(QishuiMode mode,PlatformAccounts.QishuiScope scope,NativePlaylistPage page,boolean playNow){
        Session state=active;
        if(state==null||!state.mode.key().equals(mode.key())||!valid(state)){
            close();active=state=new Session(mode,scope,page);
        }else state.page=page;
        if(state.tracks.isEmpty()){state.playWhenReady=playNow;load(state);return;}
        paint(state);if(playNow)play(state,state.tracks,state.tracks.get(0).id,true);
    }
    boolean permitted(NativePlaylistPage page){Session state=active;return state!=null&&state.page==page&&valid(state);}
    void reload(NativePlaylistPage page){
        if(permitted(page))load(active);else{invalidateChangedAccount();notice.accept("请返回发现并重新选择汽水模式。");}
    }
    void nextBatch(NativePlaylistPage page){Session state=active;if(state!=null&&state.page==page&&!invalidateChangedAccount())more(state,frame(),false);}
    void play(NativePlaylistPage page,List<String> request,boolean open){
        Session state=active;
        if(request.size()<2||state==null||state.page!=page||invalidateChangedAccount())return;
        play(state,page.tracksFor(request.subList(1,request.size())),request.get(0),open);
    }
    private void play(Session state,List<Library.Track> rows,String id,boolean open){
        if(active!=state||!valid(state)||!visible.test(state.page)||rows.isEmpty()||!PlaylistOrder.ids(rows).contains(id))return;
        String token=UUID.randomUUID().toString().replace("-","");
        state.load=null;state.playWhenReady=false;state.continuation.bind(token);paint(state);
        start.play(rows,id,state.title,token,open);
    }
    void playback(String snapshot){
        Session state=active;
        if(state==null||!state.continuation.bound()||state.tracks.isEmpty()||invalidateChangedAccount()||state.load!=null||state.continuation.busy())return;
        try{more(state,new JSONObject(snapshot),true);}catch(JSONException ignored){}
    }
    void accountChanged(){invalidateChangedAccount();}
    boolean invalidateChangedAccount(){
        Session state=active;
        if(state==null||valid(state))return false;
        state.page.finishSelection();close();state.page.clearRecommendation("汽水 · 按我的口味","账号已变更");
        state.page.failed("汽水账号已变更，请返回重新选择模式。");state.page.setFeedMore("再听一批",false);
        return true;
    }
    void close(){if(active!=null){active.continuation.close();active.tracks=Collections.emptyList();}active=null;}
    private boolean valid(Session state){return state.scope==null||accounts.qishuiScopeCurrent(state.scope);}

    private void load(Session state){
        if(state.load!=null){state.page.loading();return;}
        Object request=state.load=new Object();state.continuation.cancelRead();state.page.loading();state.page.setFeedMore("再听一批",false);
        fetch(state,(reply,error)->{
            if(state.load!=request)return;state.load=null;
            List<Library.Track> tracks=reply==null?Collections.emptyList():QishuiContinuation.fresh(Collections.emptyList(),reply.result.tracks);
            if(tracks.isEmpty()){
                state.playWhenReady=false;
                state.page.failed(error.isEmpty()?"平台暂未返回推荐。":error);state.page.setFeedMore("再听一批",!state.tracks.isEmpty());
                return;
            }
            state.tracks=tracks;state.title=state.mode.personal?reply.result.title:"汽水 · "+state.mode.title;
            state.includesAccountSummary=state.mode.personal&&!reply.personal;
            state.note=reply.note;state.art=reply.result.cover;paint(state);
            boolean autoStart=state.playWhenReady;state.playWhenReady=false;
            if(autoStart&&visible.test(state.page))play(state,tracks,tracks.get(0).id,true);
        });
    }
    private void more(Session state,JSONObject now,boolean automatic){
        if(state.load!=null||state.tracks.isEmpty()||state.tracks.size()>=QishuiContinuation.LIMIT)return;
        QishuiContinuation.Read read=state.continuation.begin(now,automatic);if(read==null)return;
        state.page.setFeedMore("正在读取…",false);
        fetch(state,(reply,error)->{
            List<Library.Track> fresh=reply==null?Collections.emptyList():QishuiContinuation.fresh(state.tracks,reply.result.tracks);
            if(!state.continuation.finish(read,fresh.isEmpty()))return;
            if(fresh.isEmpty()){
                state.page.setFeedMore("重试下一批",true);
                if(visible.test(state.page)||automatic&&state.continuation.belongsToQueue(read,frame()))notice.accept(error.isEmpty()?"平台暂未返回新曲目。":error);
                return;
            }
            List<Library.Track> combined=new ArrayList<>(state.tracks);combined.addAll(fresh);state.tracks=combined;
            state.includesAccountSummary|=state.mode.personal&&!reply.personal;
            if(state.includesAccountSummary){
                state.title="汽水 · 账号曲目";state.note="含此账号的曲库汇总，不全是平台个性化推荐。";
            }
            paint(state);
            int added=-1;
            if(state.continuation.belongsToQueue(read,frame()))added=PlaybackService.appendFeed(read.queue,fresh,()->active==state&&valid(state));
            if(!automatic&&visible.test(state.page))notice.accept(added>0?"已向当前播放追加 "+added+" 首。":"已在此模式加载 "+fresh.size()+" 首，当前播放不变。");
        });
    }
    private interface ReplyHandler {void complete(CatalogRequests.Reply reply,String error);}
    private void fetch(Session state,ReplyHandler done){
        network.execute(()->{
            CatalogRequests.Reply value=null;String failure="";
            try{value=state.mode.personal?(state.mode.scene.isEmpty()?CatalogRequests.qishuiPrivate(accounts,state.scope):CatalogRequests.qishuiPersonal(accounts,state.scope,state.mode.scene)):CatalogRequests.qishuiPublic(state.mode.scene);}
            catch(Exception e){failure=PublicHttps.message(e,"暂未能读取该汽水模式。");}
            CatalogRequests.Reply reply=value;String error=failure;
            host.runOnUiThread(()->{
                if(host.isFinishing()||host.isDestroyed()||active!=state||invalidateChangedAccount())return;
                done.complete(reply,error);
            });
        });
    }
    private JSONObject frame(){try{return new JSONObject(PlaybackService.state(host));}catch(JSONException error){return new JSONObject();}}
    private void paint(Session state){
        state.page.bindBrowse(state.title,state.tracks,state.art,state.note);
        state.page.setFeedMore(state.tracks.size()>=QishuiContinuation.LIMIT?"已达列表上限":state.continuation.busy()?"正在读取…":"再听一批",
            !state.continuation.busy()&&!state.tracks.isEmpty()&&state.tracks.size()<QishuiContinuation.LIMIT);
    }
}
