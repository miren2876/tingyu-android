package app.tingyu.music;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Backup screens share the classic utility header, 16dp gutters and 20dp cards. */
class NativeBackupLayout extends LinearLayout {
    static final int BG=0xfff2f3f5, SURFACE=0xffffffff, TEXT=0xff171b22, MUTED=0xff585e68;
    static final int LINE=0xffd8dbe1, ALT=0xffe8ebef, PRIMARY=0xff075ed6;
    final LinearLayout body;
    private final TextView headerTitle;

    NativeBackupLayout(Context context,String title,Runnable back){
        super(context);
        setOrientation(VERTICAL);
        setBackgroundColor(BG);
        setFocusableInTouchMode(true);
        LinearLayout header=row();
        header.setPadding(dp(12),0,dp(12),0);
        FrameLayout backButton=new FrameLayout(context);
        ImageView arrow=icon(R.drawable.ic_chevron,MUTED);
        arrow.setRotation(180);
        backButton.addView(arrow,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        backButton.setContentDescription("返回上一页");
        backButton.setFocusable(true);
        backButton.setOnClickListener(v->back.run());
        header.addView(backButton,new LayoutParams(dp(44),dp(44)));
        TextView label=headerTitle=text(title,14,MUTED);
        label.setGravity(Gravity.CENTER);
        label.setAccessibilityHeading(true);
        header.addView(label,new LayoutParams(0,MATCH_PARENT,1));
        header.addView(new View(context),new LayoutParams(dp(44),dp(44)));
        addView(header,new LayoutParams(MATCH_PARENT,dp(56)));
        ScrollView scroll=new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        body=column();body.setPadding(dp(16),dp(8),dp(16),dp(64));
        scroll.addView(body,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));
        addView(scroll,new LayoutParams(MATCH_PARENT,0,1));
    }

    void utilityTitle(String value){headerTitle.setText(value);}
    int dp(int value){return MiuixSheet.dp(this,value);}
    LinearLayout column(){LinearLayout view=new LinearLayout(getContext());view.setOrientation(VERTICAL);return view;}
    LinearLayout row(){LinearLayout view=new LinearLayout(getContext());view.setGravity(Gravity.CENTER_VERTICAL);return view;}
    TextView text(String value,int size,int color){TextView view=new TextView(getContext());view.setText(value);view.setTextSize(size);view.setTextColor(color);view.setIncludeFontPadding(false);return view;}
    TextView heading(String value){TextView view=text(value,16,TEXT);view.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));view.setAccessibilityHeading(true);return view;}
    TextView note(String value){TextView view=text(value,12,MUTED);view.setLineSpacing(dp(4),1);return view;}
    GradientDrawable shape(int color,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(radius));return bg;}
    ImageView icon(int drawable,int color){ImageView view=new ImageView(getContext());view.setImageResource(drawable);view.setImageTintList(ColorStateList.valueOf(color));view.setScaleType(ImageView.ScaleType.FIT_CENTER);return view;}
    Button button(String title,int drawable,boolean primary,Runnable click){
        Button b=new Button(getContext());b.setText(title);MiuixSheet.styleButton(b,primary);
        if(drawable!=0){
            android.graphics.drawable.Drawable icon=getContext().getDrawable(drawable).mutate();
            icon.setTintList(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,primary?SURFACE:TEXT}));icon.setBounds(0,0,dp(18),dp(18));
            b.setCompoundDrawablePadding(dp(6));b.setCompoundDrawablesRelative(icon,null,null,null);b.setGravity(Gravity.CENTER);
        }
        b.setOnClickListener(v->click.run());return b;
    }
    void append(LinearLayout parent,View view,int gap){LayoutParams p=new LayoutParams(MATCH_PARENT,WRAP_CONTENT);p.topMargin=dp(gap);parent.addView(view,p);}
    LinearLayout card(){LinearLayout view=column();view.setPadding(dp(16),dp(16),dp(16),dp(16));view.setBackground(shape(SURFACE,20));return view;}
    void divider(LinearLayout parent){View line=new View(getContext());line.setBackgroundColor(LINE);parent.addView(line,new LayoutParams(MATCH_PARENT,dp(1)));}
    static final int MATCH_PARENT=LayoutParams.MATCH_PARENT, WRAP_CONTENT=LayoutParams.WRAP_CONTENT;
}
