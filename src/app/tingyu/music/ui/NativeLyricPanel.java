package app.tingyu.music;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;

/** Scrolls the lyric list inside the fixed player; the time cue never changes another track. */
final class NativeLyricPanel extends FrameLayout {
    private static final int TEXT=0xfff5f8f7,MUTED=0xffc0ccca,ACCENT=0xffc2d9d2,NIGHT=0xff132527;
    private final ListView list;
    private final ScrollView plainScroll;
    private final TextView plain,status,cueTime,cueText;
    private final LinearLayout empty,side;
    private final FrameLayout cue;
    private final FrameLayout cueAction;
    private final View cueRule;
    private final Button match,choose;
    private final BaseAdapter adapter;
    private final BiConsumer<String,Integer> seek;
    private final Runnable resume=()->cancelPreview(true);
    private List<LyricTimeline.Line> rows=Collections.emptyList();
    private String id="",original="",translation="",previewId="";
    private boolean translated=true,seekable,manual,scrolling;
    private int playing=-1,preview=-1;
    private long position,max;

    NativeLyricPanel(Context context,Runnable find,Runnable choices,BiConsumer<String,Integer> seek){
        super(context);this.seek=seek;
        list=new ListView(context);list.setDivider(null);list.setSelector(android.R.color.transparent);list.setVerticalScrollBarEnabled(false);
        list.setClipToPadding(false);list.setContentDescription("歌曲歌词");addView(list,new FrameLayout.LayoutParams(-1,-1));
        adapter=new BaseAdapter(){
            @Override public int getCount(){return rows.size();}
            @Override public Object getItem(int index){return rows.get(index);}
            @Override public long getItemId(int index){return index;}
            @Override public View getView(int index,View reusable,ViewGroup parent){
                Row row=reusable instanceof Row?(Row)reusable:new Row();row.bind(index);return row;
            }
        };list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            @Override public void onScrollStateChanged(AbsListView view,int value){
                scrolling=value!=SCROLL_STATE_IDLE;if(value==SCROLL_STATE_TOUCH_SCROLL)beginPreview();else if(manual&&value==SCROLL_STATE_IDLE){showCue();removeCallbacks(resume);postDelayed(resume,4200);}else if(manual)showCue();
            }
            @Override public void onScroll(AbsListView view,int first,int count,int total){if(manual)showCue();}
        });
        list.setOnKeyListener((v,key,event)->{
            if(event.getAction()==KeyEvent.ACTION_DOWN&&(key==KeyEvent.KEYCODE_DPAD_DOWN||key==KeyEvent.KEYCODE_DPAD_UP
                    ||key==KeyEvent.KEYCODE_PAGE_DOWN||key==KeyEvent.KEYCODE_PAGE_UP)){beginPreview();list.post(()->{if(manual)showCue();});}
            return false;
        });
        plainScroll=new ScrollView(context);plainScroll.setVerticalScrollBarEnabled(false);
        plain=label("",16,TEXT);plain.setPadding(dp(6),dp(12),dp(6),dp(12));plain.setLineSpacing(dp(4),1);plainScroll.addView(plain);
        addView(plainScroll,new FrameLayout.LayoutParams(-1,-1));
        empty=column();empty.setGravity(Gravity.CENTER);empty.setPadding(dp(12),0,dp(12),0);
        TextView title=label("暂无歌词",18,TEXT);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);empty.addView(title);
        TextView hint=label("可匹配同名 LRC，或主动查找在线歌词。",13,MUTED);hint.setGravity(Gravity.CENTER);hint.setPadding(0,dp(8),0,0);empty.addView(hint);
        match=action("匹配歌词",find);empty.addView(match);addView(empty,new FrameLayout.LayoutParams(-1,-1));
        cue=new FrameLayout(context);cue.setMinimumHeight(dp(56));cue.setPadding(dp(12),0,dp(4),0);cue.setElevation(dp(10));
        cueRule=new View(context);cueRule.setBackgroundColor(0x66ffffff);cue.addView(cueRule,new FrameLayout.LayoutParams(-1,dp(1),Gravity.CENTER_VERTICAL));
        LinearLayout cueRow=new LinearLayout(context);cueRow.setGravity(Gravity.CENTER_VERTICAL);
        cueTime=label("",13,TEXT);cueRow.addView(cueTime);
        cueText=label("",17,TEXT);cueText.setSingleLine(true);cueText.setGravity(Gravity.CENTER);cueText.setEllipsize(android.text.TextUtils.TruncateAt.END);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);tp.setMarginStart(dp(12));cueRow.addView(cueText,tp);
        cueAction=new FrameLayout(context);cueAction.setFocusable(true);cueAction.setContentDescription("跳到这句歌词");
        android.widget.ImageView play=icon(R.drawable.ic_play,ACCENT);cueAction.addView(play,new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER));cueAction.setOnClickListener(v->seekCue());cueRow.addView(cueAction,new LinearLayout.LayoutParams(dp(40),dp(40)));
        cue.addView(cueRow,new FrameLayout.LayoutParams(-1,-1));FrameLayout.LayoutParams cueParams=new FrameLayout.LayoutParams(-1,dp(56),Gravity.TOP);cueParams.setMargins(dp(8),0,dp(8),0);addView(cue,cueParams);cue.setVisibility(GONE);
        side=column();side.setGravity(Gravity.END);side.setPadding(dp(8),dp(4),dp(8),dp(4));
        status=label("",12,MUTED);status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);side.addView(status);
        choose=action("选择歌词版本",choices);choose.setVisibility(GONE);side.addView(choose);
        side.setBackground(shape(0xf0132527,8));side.setVisibility(GONE);addView(side,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        list.setVisibility(GONE);plainScroll.setVisibility(GONE);
        content("","","",true,"",false);
    }
    void content(String track,String original,String translated,boolean showTranslation,String note,boolean hasChoices){
        boolean newTrack=!track.equals(id);id=track;match.setEnabled(!id.isEmpty());
        if(newTrack||!this.original.equals(original)||!translation.equals(translated)||this.translated!=showTranslation){
            cancelPreview(false);this.original=original;translation=translated;this.translated=showTranslation;
            rows=LyricTimeline.lines(original,translated);ensureTimed();playing=LyricTimeline.active(rows,position);adapter.notifyDataSetChanged();
            boolean unTimed=rows.isEmpty();list.setVisibility(unTimed?GONE:VISIBLE);
            plainScroll.setVisibility(unTimed&&!original.isEmpty()?VISIBLE:GONE);empty.setVisibility(original.isEmpty()?VISIBLE:GONE);
            plain.setText(original+(showTranslation&&!translated.isEmpty()?"\n\n"+translated:""));
            if(newTrack)plainScroll.scrollTo(0,0);
            center(playing);
        }else if(original.isEmpty())empty.setVisibility(VISIBLE);
        status.setText(note);status.setVisibility(note.isEmpty()?GONE:VISIBLE);choose.setVisibility(hasChoices?VISIBLE:GONE);
        side.setVisibility(note.isEmpty()&&!hasChoices?GONE:VISIBLE);
    }
    void playback(long position,long duration,boolean enabled){
        this.position=position;max=duration;seekable=enabled&&duration>0&&!id.isEmpty();
        if(manual&&!seekable)cancelPreview(false);
        ensureTimed();
        int active=LyricTimeline.active(rows,position);
        if(active!=playing){playing=active;paintVisible();if(!manual)center(active);}
    }
    private void ensureTimed(){if(!rows.isEmpty()||original.trim().isEmpty()||max<=0)return;rows=LyricTimeline.fallback(original,translation,max);list.setVisibility(VISIBLE);plainScroll.setVisibility(GONE);adapter.notifyDataSetChanged();}
    void shown(){if(!manual)center(playing);}
    void hidden(){cancelPreview(false);}
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);int offset=Math.max(0,(h-dp(54))/2);
        list.setPadding(0,offset,0,offset);if(!manual)center(playing);
    }
    @Override protected void onDetachedFromWindow(){cancelPreview(false);super.onDetachedFromWindow();}
    private void beginPreview(){if(rows.isEmpty()||!seekable)return;removeCallbacks(resume);manual=true;scrolling=true;previewId=id;showCue();}
    private void showCue(){
        if(!manual||!seekable||!previewId.equals(id))return;
        int middle=list.getHeight()/2,best=-1;float distance=Float.MAX_VALUE;
        for(int i=0;i<list.getChildCount();i++){
            View child=list.getChildAt(i);float delta=Math.abs((child.getTop()+child.getBottom())/2f-middle);
            if(delta<distance){distance=delta;best=list.getFirstVisiblePosition()+i;}
        }
        if(best<0||best>=rows.size())return;
        if(preview!=best){preview=best;paintVisible();}
        String point=NativePlayerPage.clock(cuePosition());cueTime.setText(point);cueText.setText(rows.get(preview).text);cueAction.setContentDescription("跳到 "+point+" 的歌词");cue.setBackground(scrolling?shape(0xcc132527,16):shape(0xee132527,16));cueRule.setVisibility(scrolling?VISIBLE:GONE);cue.setVisibility(VISIBLE);
        View row=list.getChildAt(best-list.getFirstVisiblePosition());if(row!=null){int top=Math.max(0,Math.min(getHeight()-cue.getHeight(),row.getTop()+(row.getBottom()-row.getTop())/2-cue.getHeight()/2));FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)cue.getLayoutParams();lp.topMargin=top;cue.setLayoutParams(lp);}
    }
    private int cuePosition(){return (int)Math.min(max,rows.get(preview).time);}
    private void seekCue(){
        if(manual&&seekable&&previewId.equals(id)&&preview>=0&&preview<rows.size()){
            int ms=cuePosition();String expected=previewId;cancelPreview(false);seek.accept(expected,ms);
        }
    }
    private void cancelPreview(boolean follow){
        boolean was=manual;removeCallbacks(resume);manual=false;scrolling=false;preview=-1;previewId="";cue.setVisibility(GONE);
        if(was){paintVisible();if(follow)center(playing);}
    }
    private void center(int index){
        if(list.getVisibility()!=VISIBLE||getVisibility()!=VISIBLE||manual||rows.isEmpty())return;
        final int item=Math.max(0,index);String expected=id;
        list.setSelectionFromTop(item,0);
        list.post(()->{
            if(manual||!expected.equals(id)||Math.max(0,playing)!=item||getVisibility()!=VISIBLE)return;
            int at=item-list.getFirstVisiblePosition();View row=at>=0&&at<list.getChildCount()?list.getChildAt(at):null;
            if(row!=null)list.setSelectionFromTop(item,(list.getHeight()-row.getHeight())/2-list.getPaddingTop());
        });
    }
    private void paintVisible(){for(int i=0;i<list.getChildCount();i++){View view=list.getChildAt(i);if(view instanceof Row)((Row)view).highlight(list.getFirstVisiblePosition()+i);}}
    private final class Row extends LinearLayout {
        final TextView text,translatedLine;
        Row(){super(NativeLyricPanel.this.getContext());setOrientation(VERTICAL);setMinimumHeight(dp(46));setPadding(dp(6),dp(10),dp(6),dp(10));
            text=label("",17,MUTED);translatedLine=label("",13,MUTED);translatedLine.setPadding(0,dp(4),0,0);addView(text);addView(translatedLine);}
        void bind(int index){LyricTimeline.Line line=rows.get(index);text.setText(line.text);translatedLine.setText(line.translation);
            translatedLine.setVisibility(translated&&!line.translation.isEmpty()?VISIBLE:GONE);highlight(index);}
        void highlight(int index){boolean selected=index==playing,peek=index==preview;text.setTextColor(selected||peek?TEXT:MUTED);text.setAlpha(peek?0f:1f);translatedLine.setAlpha(peek?0f:1f);setBackgroundColor(peek?0x33ffffff:0);
            text.setTypeface(Typeface.DEFAULT,selected||peek?Typeface.BOLD:Typeface.NORMAL);translatedLine.setTextColor(selected?ACCENT:MUTED);}
    }
    private int dp(int value){return MiuixSheet.dp(this,value);}
    private LinearLayout column(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(LinearLayout.VERTICAL);return out;}
    private TextView label(String text,int size,int color){TextView out=new TextView(getContext());out.setText(text);out.setTextSize(size);out.setTextColor(color);out.setIncludeFontPadding(false);return out;}
    private android.widget.ImageView icon(int res,int tint){android.widget.ImageView view=new android.widget.ImageView(getContext());view.setImageResource(res);view.setColorFilter(tint);view.setScaleType(android.widget.ImageView.ScaleType.CENTER_INSIDE);return view;}
    private Button action(String text,Runnable run){Button out=new Button(getContext());MiuixSheet.styleButton(out,false);out.setText(text);out.setTextColor(ACCENT);out.setBackground(shape(NIGHT,12));out.setOnClickListener(v->run.run());return out;}
    private GradientDrawable shape(int color,int radius){GradientDrawable out=new GradientDrawable();out.setColor(color);out.setCornerRadius(dp(radius));return out;}
}
