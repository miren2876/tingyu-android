package app.tingyu.music;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import org.json.JSONArray;

/** 106-style Qishui modes: one switchable tab strip plus the current mode's open/play row. */
final class NativeQishuiModes extends LinearLayout {
    private final Activity activity;
    private final Executor network;
    private final BiConsumer<QishuiMode,Boolean> choose;
    private final LinearLayout tabs;
    private final TextView note,openTitle,openNote,status;
    private final Button play,retry;
    private final Runnable openSigner;
    private final boolean personalReady;
    private List<QishuiMode> modes;
    private QishuiMode selected;
    private boolean requested,loading;

    NativeQishuiModes(Activity context,Executor network,BiConsumer<QishuiMode,Boolean> choose,Runnable openSigner,boolean personalReady){
        super(context);activity=context;this.network=network;this.choose=choose;this.openSigner=openSigner;this.personalReady=personalReady;modes=accountModes(QishuiMode.modes(null));selected=personalReady?QishuiMode.PERSONAL:QishuiMode.DEFAULT;setOrientation(VERTICAL);
        LinearLayout head=new LinearLayout(context);head.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=text("汽水播放模式",20,NativeBackupLayout.TEXT);heading.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));heading.setAccessibilityHeading(true);
        head.addView(heading,new LayoutParams(0,-2,1));note=text("",12,NativeBackupLayout.MUTED);head.addView(note);addView(head);
        HorizontalScrollView scroll=new HorizontalScrollView(context);scroll.setHorizontalScrollBarEnabled(false);
        tabs=new LinearLayout(context);scroll.addView(tabs,new FrameLayout.LayoutParams(-2,-2));put(scroll,8);
        LinearLayout card=new LinearLayout(context);card.setOrientation(VERTICAL);card.setPadding(dp(12),dp(10),dp(12),dp(10));card.setBackground(shape(NativeBackupLayout.SURFACE,20));
        LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(56));
        LinearLayout openRow=new LinearLayout(context);openRow.setGravity(Gravity.CENTER_VERTICAL);openRow.setFocusable(true);
        LinearLayout openCopy=new LinearLayout(context);openCopy.setOrientation(VERTICAL);openTitle=text("",14,NativeBackupLayout.TEXT);openTitle.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));openCopy.addView(openTitle);
        openNote=text("",12,NativeBackupLayout.MUTED);putIn(openCopy,openNote,3);openRow.addView(openCopy,new LayoutParams(0,-2,1));
        ImageView chevron=new ImageView(context);chevron.setImageResource(R.drawable.ic_chevron);chevron.setColorFilter(NativeBackupLayout.MUTED);openRow.addView(chevron,new LayoutParams(dp(18),dp(18)));
        openRow.setOnClickListener(v->choose.accept(selected,false));
        row.addView(openRow,new LayoutParams(0,-2,1));
        play=button("播放此模式",true,()->choose.accept(selected,true));MiuixSheet.playText(play,"播放此模式",0xffffffff);
        LayoutParams playSize=new LayoutParams(-2,dp(44));playSize.setMarginStart(dp(8));row.addView(play,playSize);card.addView(row);put(card,8);
        status=text("",13,NativeBackupLayout.MUTED);status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);status.setVisibility(GONE);put(status,6);
        retry=button("重试读取场景",false,this::load);retry.setVisibility(GONE);put(retry,4);
        LinearLayout signerRow=new LinearLayout(context);signerRow.setGravity(Gravity.CENTER_VERTICAL);signerRow.setMinimumHeight(dp(44));
        ImageView gear=new ImageView(context);gear.setImageResource(R.drawable.ic_settings);gear.setColorFilter(NativeBackupLayout.PRIMARY);signerRow.addView(gear,new LayoutParams(dp(18),dp(18)));
        TextView signer=text("设置汽水签名器",13,NativeBackupLayout.PRIMARY);LayoutParams sp=new LayoutParams(-2,-2);sp.setMarginStart(dp(6));signerRow.addView(signer,sp);
        signerRow.setContentDescription("设置汽水签名器");signerRow.setFocusable(true);signerRow.setOnClickListener(v->openSigner.run());addView(signerRow);
        populateTabs();showChoice();
    }
    void resume(){if(!requested&&isShown())load();}
    private void load(){
        if(loading)return;loading=true;requested=true;status.setText("正在读取汽水场景…");status.setVisibility(VISIBLE);retry.setVisibility(GONE);
        network.execute(()->{
            try{JSONArray results=QishuiCar.scenes();List<QishuiMode> updated=QishuiMode.modes(results);activity.runOnUiThread(()->{
                if(activity.isFinishing()||activity.isDestroyed())return;
                String key=selected.key();modes=personalReady?accountModes(updated):updated;selected=personalReady?QishuiMode.PERSONAL:QishuiMode.DEFAULT;
                for(QishuiMode mode:modes)if(mode.key().equals(key)){selected=mode;break;}
                loading=false;populateTabs();showChoice();status.setText(modes.size()==2?"平台暂未返回可选场景。":"");status.setVisibility(modes.size()==2?VISIBLE:GONE);retry.setVisibility(modes.size()==2?VISIBLE:GONE);
            });}catch(Exception failure){String why=PublicHttps.message(failure,"暂时无法读取汽水场景。");activity.runOnUiThread(()->{
                if(activity.isFinishing()||activity.isDestroyed())return;loading=false;status.setText(why);status.setVisibility(VISIBLE);retry.setVisibility(VISIBLE);
            });}
        });
    }
    private List<QishuiMode> accountModes(List<QishuiMode> source){
        if(!personalReady)return source;List<QishuiMode> out=new java.util.ArrayList<>();for(QishuiMode mode:source){if("default".equals(mode.key()))continue;out.add("personal".equals(mode.key())?mode:mode.forAccount());}return out;
    }
    private void populateTabs(){
        tabs.removeAllViews();
        for(QishuiMode mode:modes){
            Button tab=button(mode.title,false,()->{selected=mode;showChoice();});
            tab.setTag(mode);LayoutParams size=new LayoutParams(-2,dp(40));if(tabs.getChildCount()>0)size.setMarginStart(dp(8));tabs.addView(tab,size);
        }
    }
    private void showChoice(){
        note.setText(selected.description);openTitle.setText(selected.title);openNote.setText(selected.description);
        play.setContentDescription("播放"+selected.title);
        for(int i=0;i<tabs.getChildCount();i++){
            Button tab=(Button)tabs.getChildAt(i);boolean on=tab.getTag()==selected;
            tab.setSelected(on);tab.setTextColor(on?NativeBackupLayout.PRIMARY:NativeBackupLayout.TEXT);
            GradientDrawable bg=new GradientDrawable();bg.setColor(on?0xffdbe8ff:NativeBackupLayout.SURFACE);bg.setCornerRadius(dp(20));tab.setBackground(bg);
        }
    }
    private void put(android.view.View view,int gap){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(gap);addView(view,p);}
    private void putIn(LinearLayout parent,android.view.View view,int gap){LayoutParams p=new LayoutParams(-1,-2);p.topMargin=dp(gap);parent.addView(view,p);}
    private GradientDrawable shape(int color,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;}
    private int dp(int value){return MiuixSheet.dp(this,value);}
    private TextView text(String value,int size,int color){TextView t=new TextView(activity);t.setText(value);t.setTextColor(color);t.setTextSize(size);return t;}
    private Button button(String title,boolean primary,Runnable work){Button b=new Button(activity);MiuixSheet.styleButton(b,primary);b.setText(title);b.setOnClickListener(v->work.run());return b;}
}
