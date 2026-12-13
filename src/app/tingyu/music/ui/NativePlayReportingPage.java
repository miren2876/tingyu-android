package app.tingyu.music;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Native 播放上报页：开关与最近一次上报状态都来自真实 PlaybackService。 */
final class NativePlayReportingPage extends LinearLayout {
    private static final int BACKGROUND=0xfff7f7f9, SURFACE=0xffffffff, TEXT=0xff19202b, MUTED=0xff596575;
    private static final int PRIMARY=0xff2e5bc7, TINT=0xffe8efff, LINE=0xfff4f5f7, PILL=0xffeceff3;
    private static final String FRAGMENT="play-reporting";
    private static final String[] NAMES={"网易云音乐","QQ 音乐","汽水音乐"};
    private static final String[] NOTES={"网易云播放记录","QQ 音乐播放统计","汽水播放上报"};
    private static final int[] ICONS={R.drawable.ic_music,R.drawable.ic_headphones,R.drawable.ic_play};
    private static final String[][] STATES={
        {"等待实播","已开启上报，等待有效播放。"},
        {"未发送","本次条件不满足，没有发送。"},
        {"接口有回执","平台接口已响应，但不等于入账。"},
        {"未确认接收","没有拿到可靠回执，需要再核对。"}
    };
    private final NativePageHost host;
    private final java.util.Map<String,TextView> statusViews=new java.util.LinkedHashMap<>();

    NativePlayReportingPage(Context context, NativePageHost host) {
        super(context);
        this.host=host;
        setOrientation(VERTICAL);
        setFitsSystemWindows(true);
        setBackgroundColor(BACKGROUND);
        addView(utilityHeader("设置"),new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        FrameLayout body=new FrameLayout(context);
        addView(body,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        ScrollView scroller=new ScrollView(context);
        scroller.setFillViewport(true);
        scroller.setVerticalScrollBarEnabled(false);
        body.addView(scroller,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));

        LinearLayout main=column();
        main.setPadding(dp(20),dp(8),dp(20),dp(40));
        scroller.addView(main,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        TextView heading=text("播放上报",32,TEXT,true);
        heading.setLetterSpacing(-.02f);
        heading.setAccessibilityHeading(true);
        main.addView(heading);

        TextView subtitle=text("按实际播放曲目的平台上报，需关联对应账号。\n不补报历史，平台回执不等于入账。",14,MUTED,false);
        subtitle.setLineSpacing(dp(4),1f);
        LinearLayout.LayoutParams subtitleParams=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        subtitleParams.topMargin=dp(8);
        main.addView(subtitle,subtitleParams);

        addSectionTitle(main,"网易云音乐","");
        LinearLayout netease=column();netease.setBackground(round(SURFACE,20));netease.addView(toggleRow("网易云播放记录","有效播放按实际收听时长计算。",PlaybackService.reportOption(getContext(),"netease"),on->PlaybackService.setReportOption(getContext(),"netease",on)));main.addView(netease,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        addSectionTitle(main,"QQ 音乐","");
        LinearLayout qq=column();qq.setBackground(round(SURFACE,20));qq.addView(toggleRow("QQ 音乐播放统计","上报本人编号、曲目和实际播放时长。",PlaybackService.reportOption(getContext(),"qq"),on->PlaybackService.setReportOption(getContext(),"qq",on)));main.addView(qq,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        addSectionTitle(main,"汽水音乐","");
        LinearLayout qishui=column();qishui.setBackground(round(SURFACE,20));qishui.addView(toggleRow("汽水播放上报","进度、时长、播放计数和最近播放。",PlaybackService.reportOption(getContext(),"qishuiReport"),on->PlaybackService.setReportOption(getContext(),"qishuiReport",on)));addDivider(qishui);qishui.addView(toggleRow("包含同曲目的脚本音源","需确认是同一首汽水全曲。",PlaybackService.reportOption(getContext(),"qishuiReportScripts"),on->PlaybackService.setReportOption(getContext(),"qishuiReportScripts",on)));main.addView(qishui,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        addSectionTitle(main,"上报状态","3 个平台");
        LinearLayout statuses=column();
        statuses.setBackground(round(SURFACE,20));
        for(int index=0;index<NAMES.length;index++){
            if(index>0)addDivider(statuses);
            String key=index==0?"netease":index==1?"qq":"qishui";
            statuses.addView(statusRow(key,NAMES[index],NOTES[index],ICONS[index]));
        }
        main.addView(statuses,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        addSectionTitle(main,"状态说明","回执含义");
        LinearLayout legend=column();
        legend.setBackground(round(SURFACE,20));
        for(int index=0;index<STATES.length;index++){
            if(index>0)addDivider(legend);
            legend.addView(legendRow(STATES[index][0],STATES[index][1]));
        }
        main.addView(legend,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        TextView note=text("有回执只代表接口响应；是否记入账号，请查看对应平台记录。",12,MUTED,false);
        note.setLineSpacing(dp(4),1f);
        LinearLayout.LayoutParams noteParams=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        noteParams.topMargin=dp(16);
        main.addView(note,noteParams);


    }

    private View toggleRow(String title,String note,boolean checked,SwitchHandler handler){LinearLayout row=horizontal();row.setMinimumHeight(dp(72));row.setPadding(dp(16),dp(8),dp(12),dp(8));LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);copy.addView(text(title,15,TEXT,false));TextView detail=text(note,12,MUTED,false);detail.setLineSpacing(dp(2),1f);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);np.topMargin=dp(4);copy.addView(detail,np);row.addView(copy,cp);MiuixSwitch sw=new MiuixSwitch(getContext());sw.setChecked(checked);sw.setContentDescription(title);sw.setOnChange(handler::onChanged);row.addView(sw,new LinearLayout.LayoutParams(dp(44),dp(44)));return row;}
    private interface SwitchHandler{void onChanged(boolean on);}
    private LinearLayout statusRow(String key,String name,String note,int icon){
        LinearLayout row=horizontal();
        row.setMinimumHeight(dp(76));
        row.setPadding(dp(16),dp(8),dp(16),dp(8));

        FrameLayout emblem=new FrameLayout(getContext());
        rounded(emblem,TINT,12);
        emblem.addView(iconImage(icon,PRIMARY),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
        row.addView(emblem,new LinearLayout.LayoutParams(dp(40),dp(40)));

        LinearLayout copy=column();
        LinearLayout.LayoutParams copyParams=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);
        copyParams.setMarginStart(dp(12));
        TextView title=text(name,15,TEXT,false);
        title.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        TextView detail=text(note,12,MUTED,false);
        detail.setSingleLine(true);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title);
        copy.addView(detail);
        row.addView(copy,copyParams);

        TextView status=text("暂无记录",13,MUTED,false);
        statusViews.put(key,status);
        status.setGravity(Gravity.CENTER);
        status.setMinHeight(dp(28));
        status.setPadding(dp(10),0,dp(10),0);
        rounded(status,PILL,10);
        row.addView(status,new LinearLayout.LayoutParams(WRAP_CONTENT,dp(28)));

        clickableRow(row,()->showStatus(key,name));
        return row;
    }

    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();refreshStatuses();}
    private void refreshStatuses(){
        try{
            org.json.JSONObject all=new org.json.JSONObject(host.nativeReportStatus());
            for(java.util.Map.Entry<String,TextView> entry:statusViews.entrySet()){
                org.json.JSONObject row=all.optJSONObject(entry.getKey());String state=row==null?"":row.optString("state");
                entry.getValue().setText(stateLabel(state));
            }
        }catch(Exception ignored){}
    }
    private void showStatus(String key,String name){
        String detail="暂无记录";
        try{
            org.json.JSONObject row=new org.json.JSONObject(host.nativeReportStatus()).optJSONObject(key);
            if(row!=null)detail=stateLabel(row.optString("state"))+(row.optString("note").isEmpty()?"":"\n"+row.optString("note"));
        }catch(Exception ignored){}
        TextView body=text(detail,14,TEXT,false);body.setLineSpacing(dp(4),1);
        new MiuixSheet.Builder((Activity)getContext()).setTitle(name+" · 上报状态").setView(body).setNegativeButton("关闭",null).create().show();
    }
    private static String stateLabel(String state){
        if("waiting".equals(state))return "等待实播";if("skipped".equals(state))return "未发送";
        if("receipt".equals(state))return "接口有回执";if("failed".equals(state)||"unconfirmed".equals(state))return "未确认接收";
        return "暂无记录";
    }
    private LinearLayout legendRow(String title,String detail){
        LinearLayout row=column();
        row.setMinimumHeight(dp(58));
        row.setPadding(dp(16),dp(10),dp(16),dp(10));
        TextView name=text(title,14,TEXT,false);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        TextView note=text(detail,12,MUTED,false);
        note.setLineSpacing(dp(2),1f);
        row.addView(name);
        row.addView(note);
        return row;
    }

    private void addSectionTitle(LinearLayout parent,String title,String count){
        LinearLayout head=horizontal();
        head.setPadding(dp(4),0,dp(4),0);
        TextView name=text(title,14,TEXT,true);
        name.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        TextView value=text(count,12,MUTED,false);
        head.addView(name,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        head.addView(value);
        LinearLayout.LayoutParams headParams=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        headParams.topMargin=dp(20);
        headParams.bottomMargin=dp(8);
        parent.addView(head,headParams);
    }

    private void addDivider(LinearLayout parent){
        View line=new View(getContext());
        line.setBackgroundColor(LINE);
        parent.addView(line,new LinearLayout.LayoutParams(MATCH_PARENT,dp(1)));
    }

    private LinearLayout utilityHeader(String label){
        LinearLayout header=horizontal();
        header.setMinimumHeight(dp(56));
        header.setPadding(dp(12),dp(4),dp(12),dp(4));
        ImageButton back=new ImageButton(getContext());
        back.setImageResource(R.drawable.ic_chevron);
        back.setColorFilter(MUTED);
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        back.setContentDescription("返回");
        back.setBackgroundColor(0x00000000);
        back.setRotation(180);
        back.setOnClickListener(v->host.nativeBack());
        header.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        TextView title=text(label,14,MUTED,false);
        title.setGravity(Gravity.CENTER);
        header.addView(title,new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        header.addView(new View(getContext()),new LinearLayout.LayoutParams(dp(44),dp(44)));
        return header;
    }

    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(VERTICAL);return out;}
    private LinearLayout horizontal(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(HORIZONTAL);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private TextView text(String label,int size,int color,boolean emphasize){TextView view=new TextView(getContext());view.setText(label);view.setTextSize(size);view.setTextColor(color);if(emphasize)view.setTypeface(Typeface.create("sans-serif",size>=20?Typeface.BOLD:Typeface.NORMAL));return view;}
    private ImageView iconImage(int drawable,int tint){ImageView view=new ImageView(getContext());view.setImageResource(drawable);view.setColorFilter(tint);view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return view;}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private void rounded(View view,int color,int radius){view.setBackground(round(color,radius));}
    private void activate(View view,int color,int radius,Runnable action){
        GradientDrawable shape=round(color,radius);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x242e5bc7),shape,null));
        view.setFocusable(true);view.setOnClickListener(v->action.run());
    }
    private void clickableRow(View row,Runnable action){
        GradientDrawable shape=new GradientDrawable();
        shape.setColor(0x00000000);
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x1f2e5bc7),shape,null));
        row.setFocusable(true);row.setOnClickListener(v->action.run());
    }
    private static final int MATCH_PARENT=LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
