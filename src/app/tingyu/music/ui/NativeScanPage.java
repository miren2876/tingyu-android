package app.tingyu.music;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;

/** Real MediaStore results; only the explicit add action writes tracks. */
final class NativeScanPage extends NativeBackupLayout {
    private static final int PAGE_SIZE=80;
    private static final int SOFT=0xffdbe8ff;
    private final Runnable start,pick,openLibrary;
    private final Consumer<Set<String>> add;
    private final LinearLayout content,footer;
    private final Button selectAll,apply;
    private final Set<String> selected=new LinkedHashSet<>();
    private final LinkedHashMap<String,CheckBox> visible=new LinkedHashMap<>();
    private Library.ScanBatch batch;
    private LinearLayout rows;
    private Button more;
    private TextView feedback;
    private ProgressBar progress;
    private int shown,available;
    private boolean adding,updatingChecks;

    NativeScanPage(Context context,Runnable back,Runnable start,Runnable pick,Runnable openLibrary,Consumer<Set<String>> add){
        super(context,"听屿",back);this.start=start;this.pick=pick;this.openLibrary=openLibrary;this.add=add;
        body.setPadding(dp(20),dp(8),dp(20),dp(32));
        TextView heading=heading("扫描本机音乐");heading.setTextSize(32);body.addView(heading);
        append(body,text("扫描后勾选需要加入听屿的歌曲。",14,MUTED),12);
        content=column();append(body,content,24);
        footer=row();footer.setPadding(dp(20),dp(8),dp(20),dp(12));footer.setBackgroundColor(BG);
        selectAll=button("全选未加入",0,false,this::selectAll);
        apply=button("加入本地音乐（0）",R.drawable.ic_plus,true,()->{
            if(adding||selected.isEmpty()||batch==null)return;
            adding=true;updateChecks();add.accept(new LinkedHashSet<>(selected));
        });
        footer.addView(selectAll,new LayoutParams(0,WRAP_CONTENT,1));
        LayoutParams ap=new LayoutParams(0,WRAP_CONTENT,1.6f);ap.setMarginStart(dp(8));footer.addView(apply,ap);
        addView(footer);idle("");
    }

    void idle(String error){
        batch=null;progress=null;footer.setVisibility(GONE);visible.clear();selected.clear();content.removeAllViews();
        statusCard(error.isEmpty()?"查找本机歌曲":"暂时无法扫描",error.isEmpty()?"读取 Android 音乐库，扫描不会复制文件或自动加入。":error,error.isEmpty()?"开始扫描":"重试扫描",start,false);
        append(content,button("手动导入",R.drawable.ic_plus,false,pick),12);
        append(content,note("首次需要系统音频权限。没有被系统识别的文件仍可手动导入。"),8);
    }

    void busy(){
        content.removeAllViews();footer.setVisibility(GONE);progress=null;
        statusCard("正在扫描本机音乐","等待读取系统音乐库，首次需授权。",null,null,true);
    }

    void progress(int percent){
        if(progress==null)return;
        feedback.setText("已扫描 "+percent+"%");progress.setIndeterminate(false);progress.setProgress(percent);
    }

    void results(Library.ScanBatch next){
        batch=next;progress=null;shown=0;available=0;adding=false;selected.clear();visible.clear();content.removeAllViews();
        for(Library.Track track:next.entries)if(!next.contains(track))available++;
        LinearLayout summary=row(),copy=column();copy.addView(heading("扫描结果"));
        append(copy,note("找到 "+next.total+" 首 · "+(next.entries.size()-available)+" 首已加入"),4);
        summary.addView(copy,new LayoutParams(0,WRAP_CONTENT,1));
        TextView again=text("重新扫描",14,PRIMARY);again.setMinHeight(dp(44));again.setGravity(Gravity.CENTER);again.setPadding(dp(8),0,dp(8),0);
        again.setFocusable(true);again.setOnClickListener(v->{if(!adding)start.run();});summary.addView(again);content.addView(summary);
        if(next.entries.size()<next.total)append(content,note("显示前 "+next.entries.size()+" 首系统索引曲目。"),8);
        feedback=note("");feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);feedback.setVisibility(GONE);append(content,feedback,8);
        if(next.entries.isEmpty()){
            footer.setVisibility(GONE);statusCard("没有发现可选音乐","系统还未索引的歌曲可以通过文件选择器手动导入。","手动导入",pick,false);return;
        }
        rows=column();rows.setBackground(shape(SURFACE,20));append(content,rows,8);
        more=button("显示更多",0,false,this::appendPage);append(content,more,8);
        appendPage();footer.setVisibility(VISIBLE);updateChecks();
    }

    void addFailed(String message){
        if(batch==null){idle(message);return;}
        adding=false;feedback.setText(message);feedback.setVisibility(VISIBLE);updateChecks();
    }

    void added(String message){
        adding=false;batch=null;visible.clear();selected.clear();footer.setVisibility(GONE);
        content.removeAllViews();statusCard("已加入本地音乐",message,"查看本地音乐",openLibrary,false);
        append(content,button("继续扫描",R.drawable.ic_search,false,start),12);
    }

    private void statusCard(String title,String detail,String label,Runnable action,boolean scanning){
        LinearLayout card=card();card.setGravity(Gravity.CENTER_HORIZONTAL);card.setPadding(dp(16),dp(24),dp(16),dp(24));
        FrameLayout badge=new FrameLayout(getContext());badge.setBackground(shape(SOFT,36));
        badge.addView(icon(scanning?R.drawable.ic_search:R.drawable.ic_music,PRIMARY),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        card.addView(badge,new LayoutParams(dp(72),dp(72)));append(card,center(heading(title)),16);
        feedback=center(note(detail));feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(card,feedback,8);
        if(scanning){
            progress=new ProgressBar(getContext(),null,android.R.attr.progressBarStyleHorizontal);
            progress.setMax(100);progress.setIndeterminate(true);progress.setContentDescription("扫描进度");
            progress.setProgressTintList(ColorStateList.valueOf(PRIMARY));
            LayoutParams p=new LayoutParams(MATCH_PARENT,dp(8));p.topMargin=dp(12);card.addView(progress,p);
        }else if(action!=null)append(card,button(label,R.drawable.ic_search,true,action),16);
        append(content,card,8);
    }

    private TextView center(TextView text){text.setGravity(Gravity.CENTER);return text;}
    private void appendPage(){
        for(int end=Math.min(shown+PAGE_SIZE,batch.entries.size());shown<end;shown++){
            if(shown>0)divider(rows);
            Library.Track song=batch.entries.get(shown);boolean known=batch.contains(song);
            LinearLayout row=row();row.setPadding(dp(16),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(64));
            TextView badge=center(text(song.title.isEmpty()?"♪":song.title.substring(0,song.title.offsetByCodePoints(0,1)),16,PRIMARY));
            badge.setBackground(shape(SOFT,12));row.addView(badge,new LayoutParams(dp(44),dp(44)));
            LinearLayout copy=column();TextView title=text(song.title,14,TEXT);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);
            TextView detail=note(song.artist+(known?" · 已在本地":song.duration>0?" · "+NativePlayerPage.clock(song.duration):""));detail.setSingleLine();detail.setEllipsize(TextUtils.TruncateAt.END);append(copy,detail,4);
            LayoutParams cp=new LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));row.addView(copy,cp);
            CheckBox check=new CheckBox(getContext());check.setButtonDrawable(R.drawable.check_circle);check.setButtonTintList(null);check.setContentDescription("选中 "+song.title);
            check.setButtonTintList(ColorStateList.valueOf(known?MUTED:PRIMARY));
            check.setEnabled(!known&&!adding);check.setChecked(!known&&selected.contains(song.id));
            if(!known){
                visible.put(song.id,check);
                check.setOnCheckedChangeListener((v,on)->{
                    if(updatingChecks||adding)return;
                    if(on)selected.add(song.id);else selected.remove(song.id);updateActions();
                });
                row.setOnClickListener(v->{if(check.isEnabled())check.toggle();});
            }
            row.addView(check,new LayoutParams(dp(44),dp(44)));rows.addView(row);
        }
        more.setVisibility(shown<batch.entries.size()?VISIBLE:GONE);
        more.setText("显示更多（"+shown+"/"+batch.entries.size()+"）");
    }

    private void selectAll(){
        if(batch==null||adding)return;
        boolean select=selected.size()!=available;selected.clear();
        if(select)for(Library.Track song:batch.entries)if(!batch.contains(song))selected.add(song.id);
        updateChecks();
    }
    private void updateChecks(){
        updatingChecks=true;
        visible.forEach((id,check)->{check.setChecked(selected.contains(id));check.setEnabled(!adding);});
        if(more!=null)more.setEnabled(!adding);
        updatingChecks=false;updateActions();
    }
    private void updateActions(){
        selectAll.setText(available>0&&selected.size()==available?"取消全选":"全选");selectAll.setEnabled(!adding&&available>0);
        apply.setEnabled(!adding&&!selected.isEmpty());apply.setText(adding?"正在加入…":"加入本地音乐（"+selected.size()+"）");
    }
}
