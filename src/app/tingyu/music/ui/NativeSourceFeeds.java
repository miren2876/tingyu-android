package app.tingyu.music;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONArray;

/** Subscription review keeps the confirmed members, not a second download of the manifest. */
final class NativeSourceFeeds {
    private final Activity activity;
    private final NativeSourcesPage page;
    private final SourceSubscriptions owner;
    private final Executor files;
    NativeSourceFeeds(Activity activity,NativeSourcesPage page,SourceSubscriptions owner,Executor files){this.activity=activity;this.page=page;this.owner=owner;this.files=files;}
    void manage(){
        LinearLayout box=page.column();box.addView(page.button("读取在线 JSON 清单",0,false,this::online));
        TextView status=page.note("正在读取本机订阅…");page.append(box,status,12);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("订阅与清单").setView(box).setNegativeButton("关闭",null).create();page.showAction(sheet);
        files.execute(()->{
            java.util.List<SourceSubscriptions.Saved> saved=owner.saved();activity.runOnUiThread(()->{
                if(!page.actionCurrent(sheet))return;status.setText(saved.isEmpty()?"还没有订阅。":"已订阅 · "+saved.size()+" 个");
                for(SourceSubscriptions.Saved row:saved){
                    page.append(box,page.heading(row.host+" · "+row.count+" 个插件"),12);
                    page.append(box,page.button("检查此订阅",0,false,()->read(done->owner.previewSaved(row,done))),6);
                    page.append(box,page.button("取消订阅…",0,false,()->unsubscribe(row)),6);
                }
            });
        });
    }
    void online(){
        EditText address=new EditText(activity);address.setSingleLine(true);address.setHint("公开 HTTPS JSON 地址");
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("读取在线清单").setView(address).setNegativeButton("取消",null).setPositiveButton("预览",null).create();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            if(!page.actionCurrent(sheet))return;String link=address.getText().toString().trim();
            try{PublicHttps.httpsAddress(link);}catch(Exception invalid){address.setError("需要公开的 HTTPS 文件地址。");return;}
            read(done->owner.previewUrl(link,done));
        });page.showAction(sheet);
    }
    void file(String text){read(done->owner.previewFile(text,done));}
    private void read(Consumer<BiConsumer<SourceSubscriptions.Review,String>> work){
        TextView status=page.note("正在读取清单；不会运行脚本或保存数据。");
        MiuixSheet loading=new MiuixSheet.Builder(activity).setTitle("读取清单").setView(status).setNegativeButton("取消",null).create();page.showAction(loading);
        work.accept((review,error)->activity.runOnUiThread(()->{
            if(!page.actionCurrent(loading)){if(review!=null)review.cancel();return;}
            if(review==null){status.setText(error);return;}
            review(review);
        }));
    }
    private void review(SourceSubscriptions.Review review){
        LinearLayout box=page.column();box.addView(page.heading(review.host+" · "+review.labels.size()+" 项"));
        page.append(box,page.note(review.tracks?"确认后保存音频条目，不试播或执行脚本。":
            "只处理此清单列出的有效链接。脚本逐项离线隔离校验，新插件保持关闭，失败保留旧版。"),8);
        for(String item:review.labels)page.append(box,page.note(item),5);
        TextView status=page.note("");page.append(box,status,8);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(review.tracks?"确认保存音源清单":"确认导入插件清单").setView(box).setNegativeButton("取消",null)
            .setPositiveButton(review.subscribe?"导入并订阅":"确认导入",null).create();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{if(page.actionCurrent(sheet))run(review,status);});page.showAction(sheet,review::cancel);
    }
    private void run(SourceSubscriptions.Review review,TextView prior){
        TextView status=page.note("正在准备已确认的清单…");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        MiuixSheet progress=new MiuixSheet.Builder(activity).setTitle("处理清单").setView(status).setNegativeButton("停止剩余任务",null).create();
        Button stop=progress.getButton(DialogInterface.BUTTON_NEGATIVE);
        SourceSubscriptions.Batch batch=owner.confirm(review,row->activity.runOnUiThread(()->{
            if(!page.actionCurrent(progress))return;
            if(!row.optBoolean("done")){
                if(stop.isEnabled())status.setText(row.optInt("completed")+" / "+row.optInt("total")+" · "+row.optString("name"));return;
            }
            String error=row.optString("error");JSONArray failures=row.optJSONArray("failures");int failed=failures==null?0:failures.length();
            StringBuilder result=new StringBuilder(error.isEmpty()?(row.optBoolean("cancelled")?"已停止剩余任务。":"处理完成。")+" 成功 "+row.optInt("success")+" 项，失败 "+failed+" 项。":error);
            for(int i=0;i<failed;i++)result.append('\n').append(failures.optString(i));
            status.setText(result.toString());stop.setText("完成");stop.setEnabled(true);stop.setOnClickListener(v->progress.dismiss());page.reload();
        }));
        if(batch==null){prior.setText("正在处理另一份清单或这次确认已失效，请稍后重试。");return;}
        stop.setOnClickListener(v->{batch.cancel();stop.setEnabled(false);status.setText("当前项结束后停止，已完成的内容保留…");});
        page.showAction(progress,batch::cancel);
    }
    private void unsubscribe(SourceSubscriptions.Saved target){
        TextView text=page.note("只取消 "+target.host+" 这一条本机订阅。已导入的插件与歌单保留。");
        page.showAction(new MiuixSheet.Builder(activity).setTitle("取消订阅？").setView(text).setNegativeButton("返回",null)
            .setPositiveButton("确认取消订阅",(d,w)->files.execute(()->owner.remove(target,(ok,result)->activity.runOnUiThread(()->{
                if(page.isAttachedToWindow()){page.message(result);if(ok)manage();}
            })))).create());
    }
}
