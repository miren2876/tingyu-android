package app.tingyu.music;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

final class NativeDownloadsPage extends LinearLayout {
    private static final int BG=NativeBackupLayout.BG,WHITE=NativeBackupLayout.SURFACE,TEXT=NativeBackupLayout.TEXT,MUTED=NativeBackupLayout.MUTED,BLUE=NativeBackupLayout.PRIMARY;
    private static final int RED=0xffb22332;
    private static final Executor COVERS=Executors.newFixedThreadPool(2);
    private static final Object TASKS=new Object(),SAVED=new Object(),NO_TASKS=new Object(),EMPTY=new Object();
    private final Activity activity;
    private final NativePageHost host;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files;
    private final Runnable chooseFolder,changed;
    private final Consumer<Runnable> migrate;
    private final Consumer<String> retry;
    private final BiConsumer<List<Library.Track>,String> play;
    private final ListView list;
    private final TextView folder;
    private final BaseAdapter adapter;
    private final List<Object> rows=new ArrayList<>();
    private final Set<String> selected=new LinkedHashSet<>();
    private List<Library.DownloadCopy> copies=Collections.emptyList(),shown=Collections.emptyList();
    private Set<String> hidden;
    private JSONArray tasks=new JSONArray();
    private String lastTasks="",feedback="",loadError="";
    private boolean selecting,busy,loaded;
    private int serial;
    private final Runnable pulse=this::updateTasks;

    NativeDownloadsPage(Activity activity,NativePageHost host,Library library,LibraryStateStore store,Executor files,Runnable chooseFolder,
                        Consumer<Runnable> migrate,Consumer<String> retry,BiConsumer<List<Library.Track>,String> play,Runnable changed){
        super(activity);this.activity=activity;this.host=host;this.library=library;this.store=store;this.files=files;
        this.chooseFolder=chooseFolder;this.migrate=migrate;this.retry=retry;this.play=play;this.changed=changed;
        setOrientation(VERTICAL);setBackgroundColor(BG);
        LinearLayout top=row();top.setPadding(dp(12),0,dp(12),0);
        ImageButton back=iconButton(R.drawable.ic_chevron,"返回",host::nativeBack);back.setRotation(180);top.addView(back,new LayoutParams(dp(44),dp(48)));
        TextView title=heading("下载");title.setGravity(Gravity.CENTER);top.addView(title,new LayoutParams(0,-1,1));top.addView(new View(activity),new LayoutParams(dp(44),-1));addView(top,new LayoutParams(-1,dp(56)));
        list=new ListView(activity);list.setDivider(null);list.setItemsCanFocus(true);list.setVerticalScrollBarEnabled(false);
        list.setPadding(dp(16),0,dp(16),dp(144));list.setClipToPadding(false);addView(list,new LayoutParams(-1,0,1));
        LinearLayout header=column();put(header,heading("保存位置"),0);
        LinearLayout location=row();location.setPadding(dp(16),0,dp(10),0);location.setMinimumHeight(dp(60));location.setBackground(shape(WHITE,20));
        location.addView(text("新下载保存到",14,MUTED),new LayoutParams(0,-2,1));folder=text("正在读取…",14,TEXT);folder.setSingleLine(true);folder.setMaxWidth(dp(168));folder.setEllipsize(TextUtils.TruncateAt.END);location.addView(folder);
        ImageButton arrow=iconButton(R.drawable.ic_chevron,"选择保存位置",this::folderMenu);location.addView(arrow,new LayoutParams(dp(40),dp(48)));
        location.setOnClickListener(v->folderMenu());put(header,location,10);
        put(header,text("选择共享文件夹只影响新下载；以前保存的文件不会移动。",13,MUTED),10);list.addHeaderView(header,null,false);
        adapter=new BaseAdapter(){
            @Override public int getCount(){return rows.size();}
            @Override public Object getItem(int pos){return rows.get(pos);}
            @Override public long getItemId(int pos){return pos;}
            @Override public int getViewTypeCount(){return 2;}
            @Override public int getItemViewType(int pos){return rows.get(pos) instanceof Library.DownloadCopy?1:0;}
            @Override public View getView(int pos,View old,ViewGroup parent){
                Object item=rows.get(pos);
                if(item instanceof Library.DownloadCopy){SavedRow view=old instanceof SavedRow?(SavedRow)old:new SavedRow();view.bind((Library.DownloadCopy)item);return view;}
                if(item==TASKS)return tasksHeader();if(item==SAVED)return savedHeader();if(item==EMPTY)return emptySaved();
                if(item==NO_TASKS)return text("暂无下载任务",13,MUTED);
                return task((JSONObject)item);
            }
        };list.setAdapter(adapter);rebuild();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();reload();updateTasks();}
    @Override protected void onDetachedFromWindow(){serial++;removeCallbacks(pulse);super.onDetachedFromWindow();}
    boolean back(){if(!selecting)return false;selecting=false;selected.clear();rebuild();return true;}
    void reload(){
        if(!isAttachedToWindow())return;int version=++serial;
        files.execute(()->{
            try{
                List<Library.DownloadCopy> available=library.savedCopies();Set<String> dismissed=store.clearedDownloads();String directory=library.documents.downloadLabel();
                activity.runOnUiThread(()->{if(isAttachedToWindow()&&serial==version){copies=available;hidden=dismissed;folder.setText(directory);loaded=true;loadError="";rebuild();}});
            }catch(Exception failure){activity.runOnUiThread(()->{if(isAttachedToWindow()&&serial==version){hidden=null;loaded=true;loadError="未能读取下载列表。原文件未改变。";rebuild();}});}
        });
    }
    void updateTasks(){
        removeCallbacks(pulse);if(!isAttachedToWindow())return;
        String raw=DownloadTasks.snapshot();if(!raw.equals(lastTasks))try{tasks=new JSONArray(raw);lastTasks=raw;rebuild();}catch(org.json.JSONException ignored){}
        if(DownloadTasks.pending())postDelayed(pulse,650);
    }
    void folderChanged(String value){folder.setText(value);}
    private void folderMenu(){DownloadFolderSheet.show(activity,library,files,chooseFolder,v->{if(isAttachedToWindow())folderChanged(v);},host::nativeToast);}
    private void rebuild(){
        int at=list.getFirstVisiblePosition();View first=list.getChildAt(0);int top=first==null?0:first.getTop();
        List<Library.DownloadCopy> visible=new ArrayList<>();Set<String> saved=new LinkedHashSet<>(),visibleIds=new LinkedHashSet<>();
        for(Library.DownloadCopy copy:copies){saved.add(copy.track.id);if(hidden!=null&&!hidden.contains(copy.track.id)){visible.add(copy);visibleIds.add(copy.track.id);}}
        selected.retainAll(visibleIds);if(visible.isEmpty())selecting=false;shown=visible;
        rows.clear();rows.add(TASKS);int prior=rows.size();
        for(int i=0;i<tasks.length();i++){
            JSONObject job=tasks.optJSONObject(i);
            if(job!=null&&!"completed".equals(job.optString("state"))&&!saved.contains(job.optString("id")))rows.add(job);
        }
        if(rows.size()==prior)rows.add(NO_TASKS);rows.add(SAVED);if(visible.isEmpty())rows.add(EMPTY);else rows.addAll(visible);
        adapter.notifyDataSetChanged();if(at>0&&at<adapter.getCount()+list.getHeaderViewsCount())list.setSelectionFromTop(at,top);
    }
    private View tasksHeader(){
        LinearLayout bar=row();bar.setPadding(0,dp(16),0,dp(2));bar.addView(heading("下载任务"),new LayoutParams(0,dp(46),1));
        boolean ended=false;for(int i=0;i<tasks.length();i++){JSONObject job=tasks.optJSONObject(i);if(job!=null&&job.optString("state").matches("failed|completed")){ended=true;break;}}
        if(ended)bar.addView(button("清除任务记录",BLUE,()->new MiuixSheet.Builder(activity).setTitle("清除已结束的任务？")
            .setView(text("正在下载的任务和已保存的音频都保留。",14,MUTED)).setNegativeButton("取消",null)
            .setPositiveButton("清除记录",(d,w)->{DownloadTasks.clearHistory();updateTasks();}).create().show()));return bar;
    }
    private View savedHeader(){
        LinearLayout group=column();group.setPadding(0,dp(20),0,dp(8));
        LinearLayout bar=row();bar.addView(heading("已下载 · "+shown.size()+" 首"),new LayoutParams(0,-2,1));
        if(!shown.isEmpty()){
            if(selecting){bar.addView(button(selected.size()==shown.size()?"取消全选":"全选",BLUE,()->{if(selected.size()==shown.size())selected.clear();else for(Library.DownloadCopy copy:shown)selected.add(copy.track.id);rebuild();}));bar.addView(button("取消多选",BLUE,this::back));}
            else bar.addView(button("多选",BLUE,()->{selecting=true;rebuild();}));
        }
        group.addView(bar);if(selecting)group.addView(text("已选 "+selected.size()+" 首",12,MUTED));
        if(!shown.isEmpty()){
            LinearLayout ops=row();Button clear=button("清除下载记录",BLUE,()->confirm(false,picked()));Button delete=button("删除下载副本",RED,()->confirm(true,picked()));
            clear.setEnabled(!busy&&(!selecting||!selected.isEmpty()));delete.setEnabled(clear.isEnabled());
            ops.addView(clear,new LayoutParams(0,-2,1));ops.addView(delete,new LayoutParams(0,-2,1));group.addView(ops);
        }
        if(!feedback.isEmpty()){TextView status=text(feedback,13,MUTED);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);put(group,status,4);}
        return group;
    }
    private View emptySaved(){
        LinearLayout box=column();box.setPadding(dp(16),dp(18),dp(16),dp(14));box.setBackground(shape(WHITE,20));
        if(!loadError.isEmpty()){box.addView(text(loadError,14,MUTED));box.addView(button("重新读取",BLUE,this::reload));}
        else if(!loaded)box.addView(text("正在读取已保存的下载…",14,MUTED));
        else if(hidden==null){box.addView(text("旧下载记录尚未迁入，原文件保留。",14,MUTED));box.addView(button("重试读取旧记录",BLUE,()->migrate.accept(this::reload)));}
        else if(!copies.isEmpty()){box.addView(text("暂无下载记录。清除的文件仍可在「本地音乐」播放。",14,MUTED));box.addView(button("去本地音乐",BLUE,()->host.nativeOpen(NativeHomePolicy.Route.LOCAL)));}
        else{box.addView(text("还没有下载歌曲。可从歌曲菜单选择「下载」。",14,MUTED));box.addView(button("去找歌",BLUE,()->host.nativeOpen(NativeHomePolicy.Route.SEARCH)));}return box;
    }
    private View task(JSONObject job){
        LinearLayout entry=column();entry.setPadding(dp(16),dp(10),dp(12),dp(10));entry.setBackground(shape(WHITE,16));
        String state=job.optString("state"),id=job.optString("id"),note=job.optString("note");
        LinearLayout bar=row();TextView title=text(job.optString("title"),15,TEXT);title.setMaxLines(2);bar.addView(title,new LayoutParams(0,-2,1));
        if("failed".equals(state))bar.addView(button("重试",BLUE,()->retry.accept(id)));entry.addView(bar);
        long bytes=Math.max(0,job.optLong("bytes")),total=job.optLong("total",-1);
        String label="failed".equals(state)?"下载失败":"saving".equals(state)?"正在保存":"downloading".equals(state)?"下载中":"等待下载";
        put(entry,text(label+(bytes>0?" · "+size(bytes)+(total>0?" / "+size(total):""):""),12,MUTED),4);
        if("saving".equals(state)||"downloading".equals(state)){
            ProgressBar progress=new ProgressBar(activity,null,android.R.attr.progressBarStyleHorizontal);progress.setContentDescription("下载进度："+job.optString("title"));
            progress.setIndeterminate(total<=0);if(total>0){progress.setMax(1000);progress.setProgress((int)Math.min(1000,1000d*bytes/total));}put(entry,progress,4);
        }
        if(!note.isEmpty())put(entry,text(note,12,MUTED),4);return entry;
    }
    private List<Library.DownloadCopy> picked(){List<Library.DownloadCopy> result=new ArrayList<>();for(Library.DownloadCopy copy:shown)if(!selecting||selected.contains(copy.track.id))result.add(copy);return result;}
    private void confirm(boolean delete,List<Library.DownloadCopy> approved){
        if(busy||hidden==null||approved.isEmpty())return;
        String title=delete?"删除 "+approved.size()+" 个下载副本？":"清除 "+approved.size()+" 条下载记录？";
        String note=delete?"只删除已确认的听屿下载副本，不能撤销。不删除原始音频、歌单、喜欢或播放历史。":"只从下载列表隐藏记录，不会删除文件。副本仍可在「本地音乐」播放。";
        new MiuixSheet.Builder(activity).setTitle(title).setView(text(note,14,MUTED)).setNegativeButton("取消",null)
            .setPositiveButton(delete?"确认删除副本":"确认清除记录",(d,w)->apply(delete,approved)).create().show();
    }
    private void apply(boolean delete,List<Library.DownloadCopy> approved){
        if(!isAttachedToWindow()||busy)return;busy=true;feedback=delete?"正在核对并删除已确认副本…":"正在保存下载记录…";rebuild();
        files.execute(()->{
            String result;
            if(delete){
                int done=0,changed=0,failed=0;
                for(Library.DownloadCopy copy:approved)try{
                    if(library.removeConfirmedCopy(copy)){DownloadTasks.forget(copy.track.id);done++;}else changed++;
                }catch(Exception failure){failed++;}
                result="已删除 "+done+" 个下载副本"+(changed>0?"，跳过已变化或正在保存的 "+changed+" 个":"")+(failed>0?"，另有 "+failed+" 个删除失败":"")+"。";
            }else try{
                Set<String> ids=new LinkedHashSet<>();for(Library.DownloadCopy copy:approved)if(copy.same(library.savedCopy(copy.track.id)))ids.add(copy.track.id);
                int count=store.clearDownloadRecords(ids,ids);result="已清除 "+count+" 条下载记录，文件保留。";
                if(ids.size()<approved.size())result+=" 已跳过 "+(approved.size()-ids.size())+" 条已变化的记录。";
            }catch(Exception failure){result=PublicHttps.message(failure,"未能清除记录，文件仍保留。");}
            String message=result;activity.runOnUiThread(()->{
                busy=false;selecting=false;selected.clear();feedback=message;
                if(isAttachedToWindow()){reload();updateTasks();}changed.run();
            });
        });
    }
    private void details(Library.DownloadCopy copy){
        LinearLayout body=column();body.addView(heading(copy.track.title));put(body,text(copy.track.artist+" · "+NativePlayerPage.clock(copy.track.duration),14,MUTED),8);
        put(body,text("保存位置："+copy.location,14,TEXT),8);put(body,text("文件大小："+(copy.bytes>=0?size(copy.bytes):"未报告"),13,MUTED),6);
        MiuixSheet panel=new MiuixSheet.Builder(activity).setTitle("文件详情").setView(body).setNegativeButton("关闭",null).create();
        put(body,button("清除这条下载记录",BLUE,()->{panel.dismiss();confirm(false,Collections.singletonList(copy));}),8);
        put(body,button("删除下载副本",RED,()->{panel.dismiss();confirm(true,Collections.singletonList(copy));}),4);panel.show();
    }
    private final class SavedRow extends LinearLayout {
        final TextView title,note,placeholder,mark;
        final ImageView cover;
        final ImageButton more;
        String key="";
        SavedRow(){
            super(NativeDownloadsPage.this.activity);setGravity(Gravity.CENTER_VERTICAL);setMinimumHeight(dp(68));setPadding(dp(12),dp(6),dp(6),dp(6));setBackground(shape(WHITE,14));
            mark=text("",20,BLUE);mark.setGravity(Gravity.CENTER);addView(mark,new LayoutParams(dp(29),-1));
            FrameLayout art=new FrameLayout(activity);art.setBackground(shape(0xffdfebf7,8));art.setClipToOutline(true);addView(art,new LayoutParams(dp(48),dp(48)));
            placeholder=text("",17,MUTED);placeholder.setGravity(Gravity.CENTER);art.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
            cover=new ImageView(activity);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(cover,new FrameLayout.LayoutParams(-1,-1));
            LinearLayout copy=column();LayoutParams c=new LayoutParams(0,-2,1);c.setMarginStart(dp(10));addView(copy,c);
            title=text("",15,TEXT);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);
            note=text("",12,MUTED);note.setSingleLine();note.setEllipsize(TextUtils.TruncateAt.END);put(copy,note,5);
            more=iconButton(R.drawable.ic_more,"文件详情",()->{});addView(more,new LayoutParams(dp(44),dp(48)));setFocusable(true);
        }
        void bind(Library.DownloadCopy copy){
            Library.Track track=copy.track;title.setText(track.title);note.setText(track.artist+" · 已下载");
            String item=track.id+"\n"+track.artwork;if(!item.equals(key)){key=item;cover.setImageDrawable(null);placeholder.setText(track.title.isEmpty()?"♪":track.title.substring(0,track.title.offsetByCodePoints(0,1)));
                placeholder.setVisibility(VISIBLE);COVERS.execute(()->{android.graphics.Bitmap bitmap=ArtworkCache.get(activity).thumbnail(track);
                    activity.runOnUiThread(()->{if(item.equals(key)&&bitmap!=null){cover.setImageBitmap(bitmap);placeholder.setVisibility(GONE);}});});}
            mark.setVisibility(selecting?VISIBLE:GONE);mark.setText(selected.contains(track.id)?"✓":"○");more.setVisibility(selecting?GONE:VISIBLE);
            more.setContentDescription("文件详情："+track.title);more.setOnClickListener(v->details(copy));
            setSelected(selected.contains(track.id));setContentDescription(track.title+"，"+track.artist+(selecting?selected.contains(track.id)?"，已选中":"，未选中":"，已下载"));
            setOnClickListener(v->{if(busy)return;if(selecting){if(!selected.add(track.id))selected.remove(track.id);rebuild();}
                else{List<Library.Track> tracks=new ArrayList<>();for(Library.DownloadCopy row:shown)tracks.add(row.track);play.accept(tracks,track.id);}});
        }
    }
    private static String size(long n){if(n>=1024L*1024)return String.format(java.util.Locale.ROOT,"%.1f MB",n/1048576d);if(n>=1024)return String.format(java.util.Locale.ROOT,"%.1f KB",n/1024d);return n+" B";}
    private int dp(int n){return MiuixSheet.dp(activity,n);}
    private LinearLayout row(){LinearLayout box=new LinearLayout(activity);box.setGravity(Gravity.CENTER_VERTICAL);return box;}
    private LinearLayout column(){LinearLayout box=new LinearLayout(activity);box.setOrientation(VERTICAL);return box;}
    private TextView text(String value,int size,int color){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(3),1);return t;}
    private TextView heading(String value){TextView t=text(value,17,TEXT);t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);t.setGravity(Gravity.CENTER_VERTICAL);t.setAccessibilityHeading(true);return t;}
    private void put(LinearLayout parent,View view,int gap){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(gap);parent.addView(view,p);}
    private android.graphics.drawable.GradientDrawable shape(int color,int radius){android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;}
    private Button button(String label,int color,Runnable run){Button b=new Button(activity);MiuixSheet.styleButton(b,false);b.setTextSize(13);b.setText(label);b.setTextColor(color);b.setPadding(dp(6),0,dp(6),0);b.setBackgroundColor(0);b.setOnClickListener(v->run.run());return b;}
    private ImageButton iconButton(int res,String description,Runnable run){ImageButton b=new ImageButton(activity);b.setImageResource(res);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setBackgroundColor(0);b.setColorFilter(BLUE);b.setPadding(0,0,0,0);b.setContentDescription(description);b.setOnClickListener(v->run.run());return b;}
}
