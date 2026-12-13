package app.tingyu.music;

import android.app.Activity;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashMap;
import java.util.Map;

/** Native dialog counterpart to the WebView's rounded Miuix utility sheet. */
final class MiuixSheet extends Dialog {
    private static final int BG=0xfff2f3f5, TEXT=0xff171b22, MUTED=0xff585e68, LINE=0xffd8dbe1, SECONDARY=0xffe8ebef, BLUE=0xff075ed6;
    private final Activity activity;
    private final boolean centered;
    private final Map<Integer,Button> buttons=new HashMap<>();

    static final class Builder {
        private final Activity activity;
        private String title="";
        private View view;
        private boolean dark,centered;
        private final Map<Integer,String> labels=new HashMap<>();
        private final Map<Integer,DialogInterface.OnClickListener> actions=new HashMap<>();
        Builder(Activity activity){this.activity=activity;}
        Builder setTitle(String value){title=value;return this;}
        Builder setView(View value){view=value;return this;}
        Builder setDark(){dark=true;return this;}
        Builder setCentered(){centered=true;return this;}
        private Builder action(int key,String label,DialogInterface.OnClickListener callback){labels.put(key,label);actions.put(key,callback);return this;}
        Builder setPositiveButton(String label,DialogInterface.OnClickListener callback){return action(BUTTON_POSITIVE,label,callback);}
        Builder setNeutralButton(String label,DialogInterface.OnClickListener callback){return action(BUTTON_NEUTRAL,label,callback);}
        Builder setNegativeButton(String label,DialogInterface.OnClickListener callback){return action(BUTTON_NEGATIVE,label,callback);}
        MiuixSheet create(){return new MiuixSheet(this);}
    }

    private MiuixSheet(Builder config){
        super(config.activity,android.R.style.Theme_Material_Light_NoActionBar);
        activity=config.activity;centered=config.centered;
        Window window=getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));window.setGravity(centered?Gravity.CENTER:Gravity.BOTTOM);
        window.setDimAmount(.38f);window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND|WindowManager.LayoutParams.FLAG_SECURE);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        setCanceledOnTouchOutside(true);
        LinearLayout root=new LinearLayout(activity);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20),dp(10),dp(20),dp(16));
        float radius=dp(28);GradientDrawable shape=new GradientDrawable();shape.setColor(config.dark?0xff132527:BG);
        if(centered)shape.setCornerRadius(radius);else shape.setCornerRadii(new float[]{radius,radius,radius,radius,0,0,0,0});root.setBackground(shape);
        View handle=new View(activity);handle.setBackground(rounded(handle,0xffb7bbc3,4));
        LinearLayout.LayoutParams grip=new LinearLayout.LayoutParams(dp(36),dp(4));grip.gravity=Gravity.CENTER_HORIZONTAL;if(!centered)root.addView(handle,grip);
        TextView title=new TextView(activity);title.setText(config.title);title.setTextColor(config.dark?0xfff2f6f7:TEXT);title.setTextSize(23);
        title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);title.setAccessibilityHeading(true);
        LinearLayout.LayoutParams heading=new LinearLayout.LayoutParams(-1,-2);heading.topMargin=dp(14);heading.bottomMargin=dp(12);root.addView(title,heading);
        if(config.view!=null){
            config.view.setPadding(0,0,0,0);styleForm(config.view);
            ScrollView scroll=new ScrollView(activity){
                @Override protected void onMeasure(int width,int height){
                    int max=Math.max(dp(160),activity.getResources().getDisplayMetrics().heightPixels-dp(224));
                    if(MeasureSpec.getMode(height)!=MeasureSpec.UNSPECIFIED)max=Math.min(max,MeasureSpec.getSize(height));
                    super.onMeasure(width,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST));
                }
            };
            scroll.setFillViewport(false);scroll.addView(config.view,new ScrollView.LayoutParams(-1,-2));
            root.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        }
        Button main=button(config,BUTTON_POSITIVE,true);
        if(main!=null&&!centered){LinearLayout.LayoutParams row=new LinearLayout.LayoutParams(-1,-2);row.topMargin=dp(12);root.addView(main,row);}
        LinearLayout other=new LinearLayout(activity);other.setOrientation(LinearLayout.HORIZONTAL);
        for(int id:new int[]{BUTTON_NEGATIVE,BUTTON_NEUTRAL}){
            Button control=button(config,id,false);if(control==null)continue;
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1f);if(other.getChildCount()>0)p.setMarginStart(dp(8));other.addView(control,p);
        }
        if(main!=null&&centered){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,-2,1f);if(other.getChildCount()>0)p.setMarginStart(dp(8));other.addView(main,p);}
        if(other.getChildCount()>0){LinearLayout.LayoutParams row=new LinearLayout.LayoutParams(-1,-2);row.topMargin=dp(8);root.addView(other,row);}
        setContentView(root);
    }
    @Override public void show(){super.show();getWindow().setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels-(centered?dp(40):0),dp(520)),-2);}
    Button getButton(int which){return buttons.get(which);}
    /** Only for a ready QR image; authorization and all private forms use the secure default. */
    void setQrCapture(boolean ready){
        if(ready)getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        else getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    private int dp(int n){return dp(activity,n);}
    static int dp(View view,int n){return dp(view.getContext(),n);}
    static int dp(android.content.Context context,int n){return Math.round(n*context.getResources().getDisplayMetrics().density);}
    private Button button(Builder config,int key,boolean primary){
        if(!config.labels.containsKey(key))return null;
        Button b=new Button(activity);b.setText(config.labels.get(key));styleButton(b,primary);
        if(config.dark){b.setTextColor(0xffb4c3d6);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),rounded(b,0xff233839,24),null));}
        b.setOnClickListener(v->{dismiss();DialogInterface.OnClickListener cb=config.actions.get(key);if(cb!=null)cb.onClick(this,key);});
        buttons.put(key,b);return b;
    }
    private static GradientDrawable rounded(View view,int color,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(view,radius));return bg;
    }
    static void iconText(Button b,int res,String label,int tint){
        android.graphics.drawable.Drawable icon=b.getContext().getDrawable(res).mutate();icon.setTint(tint);
        int size=dp(b.getContext(),16);icon.setBounds(0,0,size,size);
        android.text.SpannableString text=new android.text.SpannableString("  "+label);
        text.setSpan(new android.text.style.ImageSpan(icon,android.text.style.ImageSpan.ALIGN_CENTER),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(text);
    }
    static void playText(Button b,String label,int tint){
        android.graphics.drawable.Drawable icon=b.getContext().getDrawable(R.drawable.ic_play).mutate();icon.setTint(tint);
        int size=dp(b.getContext(),14);icon.setBounds(0,0,size,size);
        android.text.SpannableString text=new android.text.SpannableString("  "+label);
        text.setSpan(new android.text.style.ImageSpan(icon,android.text.style.ImageSpan.ALIGN_CENTER),0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setText(text);
    }
    static void styleButton(Button b,boolean primary){
        b.setAllCaps(false);b.setTextSize(15);b.setMinHeight(dp(b,48));b.setMinimumHeight(dp(b,48));b.setPadding(dp(b,12),dp(b,8),dp(b,12),dp(b,8));
        b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{MUTED,primary?Color.WHITE:TEXT}));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setStateListAnimator(null);b.setElevation(0);b.setMinWidth(0);b.setMinimumWidth(0);b.setBackgroundTintList(null);b.setGravity(android.view.Gravity.CENTER);b.setAlpha(1f);
        android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
        states.addState(new int[]{-android.R.attr.state_enabled},rounded(b,0xffe6e8ec,24));
        states.addState(new int[]{},new RippleDrawable(ColorStateList.valueOf(0x26075ed6),rounded(b,primary?BLUE:SECONDARY,24),null));
        b.setBackground(states);
    }
    private static void styleForm(View view){
        if(view instanceof EditText){
            EditText input=(EditText)view;GradientDrawable field=rounded(input,Color.WHITE,14);field.setStroke(dp(input,1),LINE);
            input.setBackground(field);input.setTextColor(TEXT);input.setHintTextColor(MUTED);input.setTextSize(15);input.setMinHeight(dp(input,54));
            input.setPadding(dp(input,14),dp(input,10),dp(input,14),dp(input,10));
        }else if(view instanceof Button)styleButton((Button)view,false);
        else if(view instanceof TextView){TextView text=(TextView)view;text.setTextColor(MUTED);text.setTextSize(14);text.setLineSpacing(dp(text,4),1f);}
        if(view instanceof LinearLayout){
            LinearLayout group=(LinearLayout)view;
            for(int i=0;i<group.getChildCount();i++){
                View child=group.getChildAt(i);styleForm(child);
                if(i>0&&child.getLayoutParams() instanceof LinearLayout.LayoutParams){
                    LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)child.getLayoutParams();p.topMargin=Math.max(p.topMargin,dp(child,8));
                }
            }
        }
    }
}
