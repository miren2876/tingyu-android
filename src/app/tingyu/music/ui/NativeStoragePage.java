package app.tingyu.music;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.concurrent.Executor;

final class NativeStoragePage extends NativeBackupLayout {
    private static final int COVER=0xff11634d,OFFLINE=0xffb83e40;
    private final Activity activity;
    private final NativePageHost host;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files;
    private final Runnable changed;
    private final TextView total,audio,covers,offline,lyrics,audioDetails,coverDetails,offlineDetails,lyricDetails,limitLabel,status;
    private final View audioSegment,coverSegment,offlineSegment;
    private final EditText limitInput;
    private final SeekBar limitSlider;
    private final Button save,clearAudio,clearCovers,clearLyrics,refresh;
    private StorageUsage usage;
    private boolean busy,writingLimit;
    private int reading;

    NativeStoragePage(Activity activity,NativePageHost host,Library library,LibraryStateStore store,Executor files,Runnable changed){
        super(activity,"设置",host::nativeBack);this.activity=activity;this.host=host;this.library=library;this.store=store;this.files=files;this.changed=changed;
        TextView title=heading("清理缓存");title.setTextSize(32);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);append(body,title,0);
        append(body,text("总占用看全部，上限只管播放缓存。",14,MUTED),12);
        append(body,heading("总占用"),24);LinearLayout overview=card();append(body,overview,12);
        total=text("正在读取…",28,TEXT);total.setTypeface(Typeface.DEFAULT,Typeface.BOLD);overview.addView(total);
        append(overview,note("播放 + 封面 + 离线 · 已知体积合计"),6);
        LinearLayout bar=row();bar.setBackground(shape(ALT,6));bar.setClipToOutline(true);
        audioSegment=segment(bar,PRIMARY);coverSegment=segment(bar,COVER);offlineSegment=segment(bar,OFFLINE);
        LayoutParams track=new LayoutParams(-1,dp(9));track.topMargin=dp(14);overview.addView(bar,track);
        audio=legend(overview,"播放缓存",PRIMARY);covers=legend(overview,"封面缓存",COVER);
        offline=legend(overview,"离线文件",OFFLINE);lyrics=legend(overview,"歌词",0xff6e819b);
        append(overview,note("只有播放缓存受上限约束。已下载文件需要单独管理；歌词按首数统计。"),12);
        status=note("");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(body,status,8);
        refresh=button("重新读取",0,false,this::reload);refresh.setVisibility(GONE);append(body,refresh,6);

        append(body,heading("缓存明细"),18);LinearLayout details=card();details.setPadding(dp(16),dp(8),dp(16),dp(8));append(body,details,12);
        audioDetails=note("—");clearAudio=detail(details,"播放缓存",audioDetails,"清理",()->confirmCache(true));
        LinearLayout limits=column();limits.setPadding(0,dp(10),0,dp(14));
        LinearLayout limitHead=row();limitHead.addView(heading("播放缓存上限"),new LayoutParams(0,-2,1));limitLabel=text("—",16,PRIMARY);limitHead.addView(limitLabel);limits.addView(limitHead);
        limitSlider=new SeekBar(activity);limitSlider.setMax(4096);limitSlider.setContentDescription("调整播放缓存上限");limits.addView(limitSlider,new LayoutParams(-1,dp(44)));
        LinearLayout inputRow=row();inputRow.addView(note("0 表示不限制"),new LayoutParams(0,-2,1));
        limitInput=new EditText(activity);limitInput.setContentDescription("自定义播放缓存上限 MB");limitInput.setInputType(InputType.TYPE_CLASS_NUMBER);
        limitInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(10)});limitInput.setTextSize(15);limitInput.setSingleLine(true);limitInput.setGravity(Gravity.CENTER);inputRow.addView(limitInput,new LayoutParams(dp(104),dp(48)));inputRow.addView(note(" MB"));limits.addView(inputRow);
        save=button("保存上限",0,true,this::applyLimit);append(limits,save,8);
        append(limits,note("保存后超出上限时，先清理较早保存的播放缓存。不影响封面或下载副本。"),8);details.addView(limits);divider(details);
        coverDetails=note("—");clearCovers=detail(details,"封面缓存",coverDetails,"清理",()->confirmCache(false));divider(details);
        offlineDetails=note("—");detail(details,"离线文件",offlineDetails,"管理",()->host.nativeOpen(NativeHomePolicy.Route.DOWNLOADS));divider(details);
        lyricDetails=note("—");clearLyrics=detail(details,"歌词",lyricDetails,"清理旧歌词",this::previewLyrics);
        limitSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar b,int p,boolean fromUser){if(fromUser)limitInput.setText(String.valueOf(p));}
            @Override public void onStartTrackingTouch(SeekBar b){}
            @Override public void onStopTrackingTouch(SeekBar b){}
        });
        limitInput.addTextChangedListener(new TextWatcher(){
            @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            @Override public void onTextChanged(CharSequence s,int start,int before,int count){if(!writingLimit)inputChanged();}
            @Override public void afterTextChanged(Editable e){}
        });enableControls();
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();reload();}
    @Override protected void onDetachedFromWindow(){reading++;super.onDetachedFromWindow();}
    private void reload(){
        if(!isAttachedToWindow())return;int version=++reading;
        files.execute(()->{
            try{StorageUsage result=StorageUsage.read(activity,library,store);ui(()->{if(version==reading){usage=result;refresh.setVisibility(GONE);renderUsage();}});}
            catch(Exception failure){ui(()->{if(version==reading){usage=null;status.setText("未能读取缓存占用，原数据未改动。");refresh.setVisibility(VISIBLE);enableControls();}});}
        });
    }
    private void ui(Runnable action){activity.runOnUiThread(()->{if(isAttachedToWindow()&&!activity.isDestroyed()&&!activity.isFinishing())action.run();});}
    private void renderUsage(){
        StorageUsage st=usage;
        total.setText(StorageUsage.size(st.total()));audio.setText("播放缓存  "+StorageUsage.size(st.audio));covers.setText("封面缓存  "+StorageUsage.size(st.covers));
        String missing=st.unknownOffline>0?" · "+st.unknownOffline+" 个未报告大小":"";
        offline.setText("离线文件  "+StorageUsage.size(st.offline)+missing);lyrics.setText(st.lyrics<0?"歌词计数未读到":"歌词  "+st.lyrics+" 首，不计体积");
        weight(audioSegment,st.audio,st.total());weight(coverSegment,st.covers,st.total());weight(offlineSegment,st.offline,st.total());
        String percent=st.limit>0?"（已用 "+Math.round(st.audio*100d/(st.limit*1048576L))+"%）":"";
        audioDetails.setText(StorageUsage.size(st.audio)+" · "+st.audioCount+" 首"+percent);
        coverDetails.setText(StorageUsage.size(st.covers)+" · 不计入上限");offlineDetails.setText(StorageUsage.size(st.offline)+missing);
        lyricDetails.setText(st.lyrics<0?"暂未读到歌词计数":st.lyrics+" 首 · 不计入上限");
        writingLimit=true;limitSlider.setMax(Math.max(4096,st.limit));limitInput.setText(String.valueOf(st.limit));writingLimit=false;inputChanged();enableControls();
    }
    private void inputChanged(){
        int value=StorageUsage.parseLimit(limitInput.getText().toString(),limitSlider.getMax());
        if(value>=0){limitSlider.setProgress(value);limitLabel.setText(value==0?"不限制":value+" MB");limitInput.setError(null);}
        else limitLabel.setText("—");save.setEnabled(usage!=null&&!busy&&value>=0&&value!=usage.limit);
    }
    private void enableControls(){
        boolean ready=usage!=null&&!busy;limitSlider.setEnabled(ready);limitInput.setEnabled(ready);
        clearAudio.setEnabled(ready&&usage.audioCount>0);clearCovers.setEnabled(ready&&usage.covers>0);clearLyrics.setEnabled(ready&&usage.lyrics>0);inputChanged();
    }
    private void applyLimit(){
        if(usage==null||busy)return;int value=StorageUsage.parseLimit(limitInput.getText().toString(),limitSlider.getMax());
        if(value<0){limitInput.setError("请输入 0–"+limitSlider.getMax()+" 的整数");return;}
        busy=true;enableControls();files.execute(()->{
            boolean saved;
            try{saved=PlaybackCache.get(activity).setLimitMb(value);}catch(Exception failed){saved=false;}
            boolean ok=saved;ui(()->{busy=false;status.setText(ok?"已保存播放缓存上限。":"未能保存缓存上限，请重试。");enableControls();reload();});
        });
    }
    private void confirmCache(boolean playback){
        if(usage==null||busy)return;String part=playback?"播放缓存":"封面缓存";
        TextView explanation=text("只清理听屿已写完的"+part+"，不会删除下载副本、原始文件、歌单或歌词。",14,MUTED);
        new MiuixSheet.Builder(activity).setTitle("清理"+part+"？").setView(explanation).setNegativeButton("取消",null)
            .setPositiveButton("确认清理",(d,w)->{
                if(busy||!isAttachedToWindow())return;busy=true;enableControls();
                files.execute(()->{
                    String result;
                    try{
                        CacheFiles.Removal files=playback?PlaybackCache.get(activity).clear():ArtworkCache.get(activity).clearDisk();
                        result="已清理 "+files.names.size()+" 个缓存文件，释放 "+StorageUsage.size(files.bytes)+(files.failed>0?"，另有 "+files.failed+" 个未清理":"")+"。";
                    }catch(Exception failed){result="未能清理该缓存，请重试。";}
                    String report=result;ui(()->{busy=false;status.setText(report);enableControls();reload();});
                });
            }).create().show();
    }
    private void previewLyrics(){
        if(usage==null||busy)return;busy=true;enableControls();
        files.execute(()->{
            try{
                LibraryStateStore.LyricCleanup plan=store.previewLyricCleanup(StorageUsage.protectedLyrics(activity,library));
                ui(()->{
                    busy=false;enableControls();if(plan.count()==0){status.setText("没有可清理的旧歌词。");return;}
                    new MiuixSheet.Builder(activity).setTitle("清理 "+plan.count()+" 首旧歌词？").setView(text("保留正在播放、喜欢和最近播放的歌曲歌词。其他旧歌词与译文（可能包括手动导入）将永久移除；歌单与音频保留。",14,MUTED))
                        .setNegativeButton("取消",null).setPositiveButton("确认移除旧歌词",(d,w)->cleanLyrics(plan)).create().show();
                });
            }catch(Exception failure){ui(()->{busy=false;enableControls();status.setText("未能读取歌词清理范围。");});}
        });
    }
    private void cleanLyrics(LibraryStateStore.LyricCleanup plan){
        if(!isAttachedToWindow()||busy)return;busy=true;enableControls();
        files.execute(()->{
            int count=0;String feedback;
            try{count=store.cleanLyrics(plan,StorageUsage.protectedLyrics(activity,library));feedback="已移除 "+count+" 首旧歌词和译文。";}
            catch(Exception failure){feedback=PublicHttps.message(failure,"未能清理歌词，原记录保留。");}
            String report=feedback;int removed=count;
            activity.runOnUiThread(()->{busy=false;if(isAttachedToWindow()){status.setText(report);enableControls();reload();}if(removed>0)changed.run();});
        });
    }
    private View segment(LinearLayout bar,int color){View view=new View(activity);view.setBackgroundColor(color);bar.addView(view,new LayoutParams(0,-1,0));return view;}
    private void weight(View v,long part,long all){v.setVisibility(part>0&&all>0?VISIBLE:GONE);v.setLayoutParams(new LayoutParams(0,-1,all>0?(float)(part/(double)all):0));}
    private TextView legend(LinearLayout parent,String label,int tint){
        LinearLayout row=row();View chip=new View(activity);chip.setBackground(shape(tint,5));row.addView(chip,new LayoutParams(dp(8),dp(8)));
        TextView detail=note(label+"  —");LayoutParams p=new LayoutParams(-2,-2);p.setMarginStart(dp(8));row.addView(detail,p);append(parent,row,8);return detail;
    }
    private Button detail(LinearLayout parent,String title,TextView value,String action,Runnable click){
        LinearLayout row=row();row.setMinimumHeight(dp(66));LinearLayout copy=column();copy.addView(heading(title));append(copy,value,4);row.addView(copy,new LayoutParams(0,-2,1));
        Button b=button(action,0,false,click);row.addView(b);parent.addView(row);return b;
    }
}
