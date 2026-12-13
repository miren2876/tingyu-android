package app.tingyu.music;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Only confirmed, same-authorization reads can update the private account list or its local cache. */
final class NativeAccountPlaylists {
    private final Activity activity;
    private final PlatformAccounts accounts;
    private final LibraryStateStore store;
    private final Executor files;
    private final Runnable updated;
    private final BiConsumer<AccountPlaylists.Scope,JSONObject> openDetail;
    private Session active;

    NativeAccountPlaylists(Activity activity,PlatformAccounts accounts,LibraryStateStore store,Executor files,Runnable updated,
                           BiConsumer<AccountPlaylists.Scope,JSONObject> openDetail){
        this.activity=activity;this.accounts=accounts;this.store=store;this.files=files;this.updated=updated;this.openDetail=openDetail;
    }
    private final class Session {
        final AccountPlaylists.Scope scope;
        final MiuixSheet sheet;
        final TextView status;
        final LinearLayout list;
        final Button sync;
        AccountPlaylists.Request request;
        Session(AccountPlaylists.Scope scope){
            this.scope=scope;LinearLayout box=column();status=new TextView(activity);status.setText("正在读取当前账号的本机记录…");
            status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);box.addView(status);
            list=column();box.addView(list);
            sync=button("同步平台歌单",()->sync(this));sync.setEnabled(false);box.addView(sync);
            sheet=new MiuixSheet.Builder(activity).setTitle(PlatformCatalog.name(scope.platform)+" · 我的歌单").setView(box).setNegativeButton("关闭",null).create();
            sheet.setOnDismissListener(d->{cancel();if(active==this)active=null;});
        }
        void cancel(){if(request!=null){request.cancel();request=null;}}
    }
    boolean open(String platform){
        close();AccountPlaylists.Scope scope=accounts.playlistScope(platform);
        if(scope==null||!scope.verified())return false;
        Session session=new Session(scope);active=session;session.sheet.show();
        files.execute(()->{
            try{JSONArray saved=store.accountPlaylists(scope.platform,scope.owner);ui(()->{
                if(!shown(session))return;render(session,saved);
                session.status.setText(saved==null?"这个账号还没有本机同步记录。":saved.length()==0?"本机记录：没有可读取的个人歌单。":"本机记录 · "+saved.length()+" 个歌单");session.sync.setEnabled(true);
            });}catch(Exception unavailable){ui(()->{
                if(shown(session)){session.status.setText("未能读取本机记录，可尝试同步。" );session.sync.setEnabled(true);}
            });}
        });
        return true;
    }
    void close(){if(active!=null){Session old=active;active=null;old.cancel();old.sheet.dismiss();}}
    void accountChanged(){
        if(active!=null&&!accounts.current(active.scope)){
            active.cancel();active.list.removeAllViews();active.sync.setEnabled(false);active.status.setText("账号已变化。请关闭后重新选择已验证的账号。");
        }
    }
    private boolean shown(Session session){return active==session&&session.sheet.isShowing()&&accounts.current(session.scope);}
    private void sync(Session session){
        if(!shown(session)||session.request!=null)return;
        session.sync.setEnabled(false);session.status.setText("正在同步… 已有记录会保留，关闭可取消接收结果。");
        AccountPlaylists.Request loading=new AccountPlaylists.Request(session.scope);session.request=loading;
        java.util.function.BooleanSupplier permitted=()->loading.accepts(accounts.playlistScope(session.scope.platform));
        accounts.loadPlaylists(session.scope,permitted,(rows,error)->{
            if(error!=null){ui(()->failed(session,loading,error));return;}
            files.execute(()->{
                try{
                    boolean saved=store.saveAccountPlaylists(session.scope.platform,session.scope.owner,rows,permitted);
                    if(saved)ui(()->{
                        updated.run();if(!shown(session)||session.request!=loading)return;
                        session.cancel();render(session,rows);session.status.setText(rows.length()==0?"已同步 · 没有可读取的个人歌单。":"已同步 "+rows.length()+" 个歌单。");session.sync.setEnabled(true);
                    });
                }catch(Exception failure){ui(()->failed(session,loading,"未能保存本机记录，原歌单仍保留。请重试。"));}
            });
        });
    }
    private void failed(Session session,AccountPlaylists.Request loading,String error){
        if(!shown(session)||session.request!=loading)return;
        session.cancel();session.status.setText(error);session.sync.setEnabled(true);
    }
    private void render(Session session,JSONArray rows){
        session.list.removeAllViews();
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            Button choice=button(row.optString("title")+"  ·  "+row.optInt("count")+" 首",()->{
                if(!shown(session))return;close();openDetail.accept(session.scope,row);
            });
            choice.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);choice.setMaxLines(2);
            LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(-1,-2);gap.topMargin=MiuixSheet.dp(activity,6);session.list.addView(choice,gap);
        }
    }
    private void ui(Runnable task){activity.runOnUiThread(()->{if(!activity.isFinishing()&&!activity.isDestroyed())task.run();});}
    private LinearLayout column(){LinearLayout view=new LinearLayout(activity);view.setOrientation(LinearLayout.VERTICAL);return view;}
    private Button button(String text,Runnable action){Button b=new Button(activity);MiuixSheet.styleButton(b,false);b.setText(text);b.setOnClickListener(v->action.run());return b;}
}
