package app.tingyu.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** One instance owned by NativeShell; every page shares this player bar. */
final class NativePlayerBar extends FrameLayout {
    private static final int SURFACE=0xffffffff, TEXT=0xff19202b, MUTED=0xff596575, PRIMARY=0xff2e5bc7, TINT=0xffe8efff;
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    private final TextView title,note;
    private final ImageView cover;
    private final TextView letter;
    private final ImageButton play;
    private final android.graphics.Paint strip=new android.graphics.Paint();
    private String coverId="";
    private long position,duration;

    NativePlayerBar(Context context, Consumer<NativeHomePolicy.Route> navigate, Consumer<String> control) {
        super(context);
        setBackground(round(SURFACE,20));
        strip.setColor(PRIMARY);setLayerType(View.LAYER_TYPE_HARDWARE,null);
        setElevation(dp(6));
        setOnClickListener(v->navigate.accept(NativeHomePolicy.Route.PLAYER));
        LinearLayout row=new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10),dp(8),dp(8),dp(8));
        addView(row,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        FrameLayout art=new FrameLayout(context);
        cover=new ImageView(context);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);cover.setClipToOutline(true);rounded(cover,0xffdbe4ee,10);
        art.addView(cover,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        letter=text("♪",14,0xff5b6c83,true);letter.setGravity(Gravity.CENTER);rounded(letter,0xffdbe4ee,10);
        art.addView(letter,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        row.addView(art,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout copy=new LinearLayout(context);copy.setOrientation(LinearLayout.VERTICAL);copy.setGravity(Gravity.CENTER_VERTICAL);
        title=text("还没有歌曲",14,TEXT,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
        note=text("打开完整播放器",12,MUTED,false);note.setSingleLine(true);note.setEllipsize(TextUtils.TruncateAt.END);
        copy.addView(title);copy.addView(note);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(10));row.addView(copy,cp);
        ImageButton prev=button(R.drawable.ic_prev,"上一首",()->control.accept("prev"));
        play=button(R.drawable.ic_play,"播放或选择曲目",()->control.accept("toggle"));
        ImageButton next=button(R.drawable.ic_next,"下一首",()->control.accept("next"));
        ImageButton queue=button(R.drawable.ic_menu,"播放队列",()->navigate.accept(NativeHomePolicy.Route.QUEUE));
        row.addView(prev,new LinearLayout.LayoutParams(dp(40),dp(44)));row.addView(play,new LinearLayout.LayoutParams(dp(44),dp(44)));row.addView(next,new LinearLayout.LayoutParams(dp(40),dp(44)));row.addView(queue,new LinearLayout.LayoutParams(dp(40),dp(44)));
    }

    void bind(Library.Track track,String status,long position,long duration){
        this.position=track==null?0:position;
        this.duration=track==null?0:PlaybackProgress.duration(duration,track.duration);
        boolean present=track!=null,playing=present&&"playing".equals(status),pending=present&&"loading".equals(status);
        String nextTitle=present?track.title:"还没有歌曲",nextNote=!present?"打开完整播放器":pending?"正在加载…":track.artist;
        if(!nextTitle.contentEquals(title.getText()))title.setText(nextTitle);
        if(!nextNote.contentEquals(note.getText()))note.setText(nextNote);
        int icon=playing?R.drawable.ic_pause:R.drawable.ic_play;if(play.getTag()==null||((Integer)play.getTag())!=icon){play.setTag(icon);play.setImageResource(icon);}
        play.setContentDescription(!present?"选择曲目":playing?"暂停播放":"开始播放");
        play.setEnabled(!pending);
        if(present){
            String id=track.id==null?"":track.id;
            if(!id.equals(coverId)){coverId=id;letter.setVisibility(VISIBLE);cover.setImageDrawable(null);COVERS.execute(()->{Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(track);post(()->{if(bitmap!=null&&id.equals(coverId)){cover.setImageBitmap(bitmap);letter.setVisibility(GONE);}});});}
        }else{coverId="";cover.setImageDrawable(null);letter.setVisibility(VISIBLE);}
        invalidate();
    }

    @Override protected void dispatchDraw(android.graphics.Canvas canvas){
        super.dispatchDraw(canvas);
        int inset=dp(12),height=getHeight();
        int fill=PlaybackProgress.pixels(getWidth()-2*inset,position,duration);
        if(fill>0)canvas.drawRect(inset,height-dp(2),inset+fill,height,strip);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String label,int size,int color,boolean emphasize){TextView view=new TextView(getContext());view.setText(label);view.setTextSize(size);view.setTextColor(color);if(emphasize)view.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));return view;}
    private ImageButton button(int icon,String hint,Runnable action){ImageButton b=new ImageButton(getContext());b.setImageResource(icon);b.setColorFilter(PRIMARY);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setContentDescription(hint);b.setBackgroundColor(0);b.setOnClickListener(v->action.run());return b;}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private void rounded(View view,int color,int radius){view.setBackground(round(color,radius));}
    private static final int MATCH_PARENT=FrameLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
