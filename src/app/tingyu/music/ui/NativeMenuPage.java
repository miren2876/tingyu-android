package app.tingyu.music;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.function.Consumer;

/** Native list page for settings/accounts/sources/import and similar top-level screens. */
final class NativeMenuPage extends LinearLayout {
    private static final int BG=0xfff7f7f9, SURFACE=0xffffffff, TEXT=0xff19202b, MUTED=0xff596575, PRIMARY=0xff2e5bc7, TINT=0xffe8efff;
    private final NativePageHost host;
    private final LinearLayout body;
    private LinearLayout current;

    NativeMenuPage(Context context, NativePageHost host, String title, String subtitle) {
        super(context);this.host=host;setOrientation(VERTICAL);setFitsSystemWindows(true);setBackgroundColor(BG);
        LinearLayout header=new LinearLayout(context);header.setOrientation(HORIZONTAL);header.setGravity(Gravity.CENTER_VERTICAL);header.setPadding(dp(12),dp(10),dp(12),dp(6));
        ImageView back=new ImageView(context);back.setImageResource(R.drawable.ic_chevron);back.setColorFilter(MUTED);back.setRotation(180);back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);back.setContentDescription("返回");back.setOnClickListener(v->host.nativeBack());header.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout titles=new LinearLayout(context);titles.setOrientation(VERTICAL);
        TextView h=text(title,32,TEXT,true);h.setAccessibilityHeading(true);titles.addView(h);
        if(subtitle!=null&&!subtitle.isEmpty())titles.addView(text(subtitle,14,MUTED,false));
        header.addView(titles,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        addView(header);
        ScrollView scroll=new ScrollView(context);scroll.setFillViewport(true);scroll.setVerticalScrollBarEnabled(false);
        body=new LinearLayout(context);body.setOrientation(VERTICAL);body.setPadding(dp(20),dp(4),dp(20),dp(136));
        scroll.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));addView(scroll,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
    }

    NativeMenuPage section(String title){TextView h=text(title,14,MUTED,false);h.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));body.addView(h,margin(24,12));current=new LinearLayout(getContext());current.setOrientation(VERTICAL);current.setBackground(round(SURFACE,20));body.addView(current,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));return this;}
    NativeMenuPage row(String title,String note,int icon,Runnable action){
        if(current==null)section("");
        LinearLayout row=new LinearLayout(getContext());row.setOrientation(HORIZONTAL);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(16),dp(12),dp(16),dp(12));row.setMinimumHeight(dp(64));
        FrameLayout symbol=new FrameLayout(getContext());symbol.setBackground(round(TINT,12));ImageView symbolIcon=new ImageView(getContext());symbolIcon.setImageResource(icon);symbolIcon.setColorFilter(PRIMARY);symbolIcon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);symbol.addView(symbolIcon,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));row.addView(symbol,new LinearLayout.LayoutParams(dp(40),dp(40)));
        LinearLayout copy=new LinearLayout(getContext());copy.setOrientation(VERTICAL);LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));
        copy.addView(text(title,16,TEXT,false));copy.addView(text(note,12,MUTED,false));row.addView(copy,cp);
        ImageView arrow=new ImageView(getContext());arrow.setImageResource(R.drawable.ic_chevron);arrow.setColorFilter(MUTED);arrow.setScaleType(ImageView.ScaleType.CENTER_INSIDE);row.addView(arrow,new LinearLayout.LayoutParams(dp(16),dp(16)));
        row.setOnClickListener(v->action.run());current.addView(row);
        if(current.getChildCount()>1){View line=new View(getContext());line.setBackgroundColor(0xfff4f5f7);current.addView(line,new LinearLayout.LayoutParams(MATCH_PARENT,dp(1)));}
        return this;
    }
    NativeMenuPage note(String value){body.addView(text(value,12,MUTED,false),margin(8,0));return this;}
    private LinearLayout.LayoutParams margin(int top,int bottom){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);p.topMargin=dp(top);p.bottomMargin=dp(bottom);return p;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String label,int size,int color,boolean strong){TextView v=new TextView(getContext());v.setText(label);v.setTextSize(size);v.setTextColor(color);if(strong&&size>=20)v.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));return v;}
    private TextView icon(int drawable,String hint){TextView v=new TextView(getContext());v.setGravity(Gravity.CENTER);v.setContentDescription(hint);v.setCompoundDrawablesWithIntrinsicBounds(drawable,0,0,0);if(v.getCompoundDrawables()[0]!=null)v.getCompoundDrawables()[0].setTint(MUTED);return v;}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private static final int MATCH_PARENT=LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
