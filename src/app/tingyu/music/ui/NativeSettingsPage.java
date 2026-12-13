package app.tingyu.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.concurrent.Executor;

/** Values are read back from the same owners used by playback, download jobs and the classic settings. */
final class NativeSettingsPage extends NativeBackupLayout {
    private static final String[] QUALITY={"auto","flac","high","medium","standard"};
    private static final int[] SLEEP={0,15,30,45,60,90};
    private final Activity activity;
    private final NativePageHost host;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files;
    private final Runnable chooseFolder,changed;
    private final TextView quality,sleep,folder,usage,wifiNotice;
    private final MiuixSwitch wifi,exclusive;
    private boolean painting,savingWifi;
    private int readSerial;
    private final Runnable refreshSleep=this::refreshSleep;

    NativeSettingsPage(Activity activity,NativePageHost host,Library library,LibraryStateStore store,Executor files,Runnable chooseFolder,Runnable changed){
        super(activity,"听屿",host::nativeBack);this.activity=activity;this.host=host;this.library=library;this.store=store;
        this.files=files;this.chooseFolder=chooseFolder;this.changed=changed;
        TextView title=heading("设置");title.setTextSize(32);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);append(body,title,0);
        append(body,text("管理播放、账号和本地存储。",14,MUTED),12);
        LinearLayout playback=section("播放");
        link(playback,"音乐源","顺序、插件与换源",()->host.nativeOpen(NativeHomePolicy.Route.SOURCES));
        link(playback,"播放上报","平台与授权",()->host.nativeOpen(NativeHomePolicy.Route.PLAY_REPORTING));
        quality=link(playback,"在线播放音质",qualityName(PlaybackService.quality(activity)),this::qualityMenu);
        sleep=link(playback,"睡眠定时",PlaybackService.sleepStatus(),this::sleepMenu);
        exclusive=toggle(playback,"独占播放","关闭后不请求音频焦点，可与游戏同时出声。",PlaybackService.exclusivePlayback(activity));
        exclusive.setOnChange(enabled->{
            if(painting)return;
            if(!PlaybackService.setExclusivePlayback(activity,enabled)){
                painting=true;exclusive.setChecked(!enabled);painting=false;host.nativeToast("未能保存独占播放设置。");
            }
        });
        LinearLayout accounts=section("账号与歌单");
        link(accounts,"平台账号","登录与歌单同步",()->host.nativeOpen(NativeHomePolicy.Route.ACCOUNTS));
        link(accounts,"导入与备份","本机音乐、歌单与备份",()->host.nativeOpen(NativeHomePolicy.Route.IMPORT));
        LinearLayout downloading=section("下载与存储");
        wifi=toggle(downloading,"仅在 Wi-Fi 下下载",null,false);wifi.setEnabled(false);
        wifi.setOnChange(enabled->{if(!painting&&!savingWifi)saveWifi(enabled);});
        folder=link(downloading,"下载保存目录",library.documents.downloadLabel(),()->DownloadFolderSheet.show(activity,library,files,chooseFolder,this::folderChanged,host::nativeToast));
        usage=link(downloading,"清理缓存","正在读取…",()->host.nativeOpen(NativeHomePolicy.Route.STORAGE));
        wifiNotice=note("");wifiNotice.setVisibility(GONE);wifiNotice.setOnClickListener(v->reload());append(body,wifiNotice,8);
        append(body,note("离线保存保留平台提供的原始音质，不转码。"),12);
        LinearLayout about=section("关于与诊断");
        link(about,"诊断日志","查看本机脱敏记录",this::diagnostics);
        link(about,"关于听屿","版本与音源协议",this::about);
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();reload();refreshSleep();}
    @Override protected void onDetachedFromWindow(){removeCallbacks(refreshSleep);readSerial++;super.onDetachedFromWindow();}
    void folderChanged(String value){folder.setText(value);}
    void reload(){
        if(!isAttachedToWindow())return;int serial=++readSerial;
        files.execute(()->{
            Boolean wifiValue;StorageUsage stats;
            try{wifiValue=store.wifiOnly();}catch(Exception ignored){wifiValue=null;}
            try{stats=StorageUsage.read(activity,library,store);}catch(RuntimeException ignored){stats=null;}
            Boolean read=wifiValue;StorageUsage measured=stats;
            activity.runOnUiThread(()->{if(isAttachedToWindow()&&serial==readSerial){
                if(!savingWifi){
                    wifi.setEnabled(read!=null);wifiNotice.setVisibility(read==null?VISIBLE:GONE);
                    if(read!=null){painting=true;wifi.setChecked(read);painting=false;}
                    else wifiNotice.setText("未能读取下载设置，点此重试。");
                }
                usage.setText(measured==null?"读取失败":StorageUsage.size(measured.total())+(measured.unknownOffline>0?" 已知":""));
            }});
        });
    }
    private void saveWifi(boolean enabled){
        savingWifi=true;wifi.setEnabled(false);readSerial++;
        files.execute(()->{
            boolean ok;
            try{store.setWifiOnly(enabled);ok=true;}catch(Exception failure){ok=false;}
            boolean saved=ok;activity.runOnUiThread(()->{
                savingWifi=false;if(isAttachedToWindow()){
                    painting=true;wifi.setChecked(saved?enabled:!enabled);painting=false;wifi.setEnabled(true);
                    if(!saved)host.nativeToast("未能保存仅 Wi-Fi 下载设置，原设置保留。");
                }
                if(saved)changed.run();
            });
        });
    }
    private void refreshSleep(){
        removeCallbacks(refreshSleep);if(!isAttachedToWindow())return;
        String value=PlaybackService.sleepStatus();sleep.setText(value);
        if(!"关闭".equals(value))postDelayed(refreshSleep,1000);
    }
    private void qualityMenu(){
        LinearLayout options=column();options.addView(note("从首选档位开始，不能取得该档位时才降档。"));
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("在线播放音质").setView(options).setNegativeButton("取消",null).create();
        String current=PlaybackService.quality(activity);
        for(String key:QUALITY)append(options,button(qualityName(key)+(key.equals(current)?" · 当前":""),0,false,()->{
            if(PlaybackService.setQuality(activity,key)){quality.setText(qualityName(PlaybackService.quality(activity)));sheet.dismiss();}
            else host.nativeToast("未能保存首选音质，原设置保留。");
        }),8);sheet.show();
    }
    private void sleepMenu(){
        LinearLayout options=column();options.addView(note(PlaybackService.sleepStatus()+"。"+(PlaybackService.playingNow()?"现在开始计时，到点暂停。":"开始播放后再计时，到点暂停。")));
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("睡眠定时").setView(options).setNegativeButton("取消",null).create();
        for(int minutes:SLEEP)append(options,button(minutes==0?"关闭":minutes+" 分钟",0,false,()->{
            host.nativeControl("sleep",minutes);refreshSleep();sheet.dismiss();
        }),8);sheet.show();
    }
    private void diagnostics(){
        TextView data=text(Diagnostics.fullDump(),12,TEXT);data.setTextIsSelectable(true);
        ScrollView scroller=new ScrollView(activity){
            @Override protected void onMeasure(int width,int height){super.onMeasure(width,MeasureSpec.makeMeasureSpec(dp(430),MeasureSpec.AT_MOST));}
        };scroller.addView(data);
        new MiuixSheet.Builder(activity).setTitle("诊断日志").setView(scroller).setNegativeButton("关闭",null).setNeutralButton("清除日志",(d,w)->{
            Diagnostics.clear();host.nativeToast("已清除本进程诊断日志。");
        }).setPositiveButton("复制完整日志",(d,w)->{
            ClipboardManager clipboard=activity.getSystemService(ClipboardManager.class);
            if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("听屿诊断",data.getText()));host.nativeToast("已复制完整日志，未自动分享。");}
        }).create().show();
    }
    private void about(){
        String version;
        try{version=activity.getPackageManager().getPackageInfo(activity.getPackageName(),0).versionName;}
        catch(Exception unavailable){version="无法读取";}
        new MiuixSheet.Builder(activity).setTitle("关于听屿").setView(text("版本："+version+"\n支持本地音频、平台公开曲目及用户启用的洛雪和 MusicFree 脚本。换源不会转移平台会员权益。",14,TEXT))
            .setNegativeButton("关闭",null).create().show();
    }
    static String qualityName(String mode){
        switch(mode){case "flac":return "无损";case "high":return "高 320k";case "medium":return "中 192k";case "standard":return "标准 128k";default:return "自动";}
    }
    private LinearLayout section(String title){
        TextView label=text(title,14,MUTED);label.setAccessibilityHeading(true);append(body,label,24);
        LinearLayout card=card();card.setPadding(dp(16),dp(4),dp(16),dp(4));append(body,card,12);return card;
    }
    private void subrow(LinearLayout card,View row){if(card.getChildCount()>0)divider(card);card.addView(row,new LayoutParams(-1,-2));}
    private TextView link(LinearLayout card,String name,String summary,Runnable action){
        LinearLayout row=row();row.setMinimumHeight(dp(64));row.setFocusable(true);row.setOnClickListener(v->action.run());
        row.addView(text(name,14,TEXT),new LayoutParams(0,-2,1));TextView right=text(summary,13,MUTED);right.setMaxWidth(dp(185));row.addView(right);
        LayoutParams arrow=new LayoutParams(dp(16),dp(16));arrow.setMarginStart(dp(8));row.addView(icon(R.drawable.ic_chevron,MUTED),arrow);subrow(card,row);return right;
    }
    private MiuixSwitch toggle(LinearLayout card,String name,String summary,boolean value){
        LinearLayout row=row();row.setMinimumHeight(dp(summary==null?62:74));LinearLayout copy=column();row.addView(copy,new LayoutParams(0,-2,1));
        copy.addView(text(name,14,TEXT));if(summary!=null)append(copy,note(summary),5);
        MiuixSwitch control=new MiuixSwitch(activity);control.setContentDescription(name);control.setChecked(value);row.addView(control,new LayoutParams(dp(44),dp(44)));subrow(card,row);return control;
    }
}
