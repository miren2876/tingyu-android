package app.tingyu.music;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

/** 106-style pill switch: 44x26dp track, 20dp white thumb. */
final class MiuixSwitch extends FrameLayout {
    interface Change {void onChanged(boolean checked);}
    private static final int ON=0xff2e5bc7, OFF=0xffd6dae1, THUMB=0xffffffff;
    private final View track,thumb;
    private boolean checked,enabled=true;
    private Change change;

    MiuixSwitch(Context context){
        super(context);setClipChildren(false);
        track=new View(context);addView(track,new LayoutParams(dp(44),dp(26),Gravity.CENTER_VERTICAL));
        thumb=new View(context);thumb.setBackground(round(THUMB,10));addView(thumb,new LayoutParams(dp(20),dp(20),Gravity.CENTER_VERTICAL));
        setOnClickListener(v->{if(enabled)toggle();});
        setFocusable(true);render();
    }
    void setChecked(boolean value){if(checked==value)return;checked=value;render();}
    boolean isChecked(){return checked;}
    void setOnChange(Change listener){change=listener;}
    @Override public void setEnabled(boolean value){enabled=value;super.setEnabled(value);setAlpha(value?1f:.55f);render();}
    @Override public boolean isEnabled(){return enabled;}
    private void toggle(){checked=!checked;render();if(change!=null)change.onChanged(checked);}
    private void render(){
        track.setBackground(round(checked?ON:OFF,13));
        LayoutParams p=(LayoutParams)thumb.getLayoutParams();
        p.gravity=Gravity.CENTER_VERTICAL|(checked?Gravity.END:Gravity.START);
        p.leftMargin=dp(3);p.rightMargin=dp(3);p.topMargin=0;p.bottomMargin=0;
        thumb.setLayoutParams(p);
        setContentDescription((checked?"已开启":"已关闭"));
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
}
