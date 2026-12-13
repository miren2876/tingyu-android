package app.tingyu.music;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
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
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static app.tingyu.music.NativeHomePolicy.Route;

/** Native full-screen player matching the 106 player page (dark stage, cover/lyrics tabs). */
final class NativePlayerPage extends LinearLayout {
    private static final int BACKGROUND=0xff132527;
    private static final int TEXT=0xfff5f8f7, MUTED=0xffc0ccca, ACCENT=0xffc2d9d2;
    private static final int CONTROL=0xfff3f7f4, ON_CONTROL=0xff16302a;
    private static final int ART=0xff1c3537, ART_LETTER=0xffcfe3e0;
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    private final NativePageHost host;
    private final FrameLayout coverPanel;
    private final NativeLyricPanel lyricsPanel;
    private final NativePlayerLyrics lyrics;
    private final NativePlayerActions actions;
    private final ImageButton like,add;
    private final TextView playbackMessage;
    private final ImageView translate;
    private final TextView modeOne;
    private final ImageButton modeButton;
    private final ImageView cover;
    private final TextView coverLetter, title, artist, quality, currentTime, totalTime;
    private TextView sourcePill;
    private ImageView sourceIcon;
    private final TextView songsTab, lyricsTab;
    private final View songsBar, lyricsBar;
    private final ImageButton play;
    private final SeekBar seek;
    private LinearLayout infoRow,controlsRow;
    private View bottom;
    private Library.Track track;
    private String coverId="",coverSong="";
    private long duration;
    private long position;
    private boolean userSeeking;
    private String dragTrack="",currentMode="";

    NativePlayerPage(Context context, NativePageHost host,NativePlayerLyrics lyrics,NativePlayerActions actions) {
        super(context);
        this.host=host;this.lyrics=lyrics;this.actions=actions;
        setOrientation(VERTICAL);
        setFitsSystemWindows(true);
        setBackgroundColor(BACKGROUND);
        int width=getResources().getDisplayMetrics().widthPixels;
        int coverSize=Math.min(dp(340),Math.max(dp(180),width-dp(56)));

        addView(header(),new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        songsTab=text("歌曲",13,TEXT,true);
        lyricsTab=text("歌词",13,MUTED,false);
        songsBar=indicator(true);
        lyricsBar=indicator(false);
        LinearLayout tabs=horizontal();
        tabs.setGravity(Gravity.CENTER);
        tabs.setPadding(0,dp(2),0,dp(8));
        tabs.addView(tab(songsTab,songsBar,()->selectTab(true)),new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        LinearLayout.LayoutParams tabGap=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);
        tabGap.setMarginStart(dp(28));
        tabs.addView(tab(lyricsTab,lyricsBar,()->selectTab(false)),tabGap);
        addView(tabs,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        LinearLayout main=column();this.main=main;
        main.setPadding(dp(32),dp(6),dp(32),dp(24));
        addView(main,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        bottom=bottomBar();addView(bottom,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        coverPanel=new FrameLayout(context){
            @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
                super.onSizeChanged(w,h,oldw,oldh);if(getChildCount()==0)return;
                int side=Math.max(0,Math.min(coverSize,Math.min(w,h)));View disc=getChildAt(0);
                FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)disc.getLayoutParams();
                if(p.width!=side||p.height!=side){p.width=side;p.height=side;disc.setLayoutParams(p);}
            }
        };
        FrameLayout disc=new FrameLayout(context);
        disc.setBackground(oval(ART));
        disc.setElevation(dp(10));
        cover=new ImageView(context);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackground(oval(ART));
        cover.setClipToOutline(true);
        disc.addView(cover,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        coverLetter=text("♪",56,ART_LETTER,true);
        coverLetter.setGravity(Gravity.CENTER);
        coverLetter.setBackground(oval(ART));
        disc.addView(coverLetter,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        coverPanel.addView(disc,new FrameLayout.LayoutParams(coverSize,coverSize,Gravity.CENTER));
        FrameLayout stage=new FrameLayout(context);
        stage.addView(coverPanel,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        lyricsPanel=new NativeLyricPanel(context,lyrics::matchMenu,lyrics::choose,host::nativeSeek);
        lyricsPanel.setVisibility(GONE);stage.addView(lyricsPanel,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        main.addView(stage,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));

        LinearLayout info=horizontal();infoRow=info;
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        ip.topMargin=dp(20);
        main.addView(info,ip);
        LinearLayout copy=column();
        title=text("暂无播放",22,TEXT,true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setAccessibilityHeading(true);
        copy.addView(title);
        LinearLayout meta=horizontal();
        LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        mp.topMargin=dp(6);
        copy.addView(meta,mp);
        artist=text("从音乐库选一首歌",14,MUTED,false);
        artist.setSingleLine(true);
        artist.setEllipsize(TextUtils.TruncateAt.END);
        artist.setMaxWidth(Math.max(0,width-dp(264)));meta.addView(artist,new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        quality=tag("待识别");quality.setContentDescription("选择音质");quality.setFocusable(true);quality.setOnClickListener(v->actions.quality());
        LinearLayout.LayoutParams qp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);
        qp.setMarginStart(dp(8));
        meta.addView(quality,qp);
        info.addView(copy,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        translate=new ImageView(context);translate.setImageResource(R.drawable.ic_translate);translate.setScaleType(ImageView.ScaleType.CENTER_INSIDE);translate.setColorFilter(MUTED);translate.setContentDescription("当前歌词暂无译文");translate.setFocusable(true);translate.setEnabled(false);translate.setAlpha(.4f);translate.setOnClickListener(v->lyrics.toggleTranslation());info.addView(translate,new LinearLayout.LayoutParams(dp(44),dp(44)));
        add=controlButton(R.drawable.ic_plus,"加入歌单",actions::addToPlaylist);info.addView(add,new LinearLayout.LayoutParams(dp(44),dp(44)));
        like=controlButton(R.drawable.ic_heart,"喜欢这首歌",actions::toggleLike);info.addView(like,new LinearLayout.LayoutParams(dp(44),dp(44)));
        collectionState(false,false,false,false);

        seek=new SeekBar(context);
        seek.setMax(1);
        seek.setProgress(0);
        seek.setProgressDrawable(getResources().getDrawable(R.drawable.seek_track,context.getTheme()));
        seek.setThumb(getResources().getDrawable(R.drawable.seek_thumb,context.getTheme()));
        seek.setSplitTrack(false);seek.setPadding(dp(6),0,dp(6),0);seek.setThumbOffset(0);seek.setMinimumHeight(0);seek.setMaxHeight(dp(3));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar bar,int value,boolean fromUser) {
                if(!fromUser)return;currentTime.setText(clock(value));
                if(!userSeeking&&track!=null&&bar.isEnabled())host.nativeSeek(track.id,value);
            }
            @Override public void onStartTrackingTouch(SeekBar bar){userSeeking=true;dragTrack=track==null?"":track.id;}
            @Override public void onStopTrackingTouch(SeekBar bar){
                userSeeking=false;String expected=dragTrack;dragTrack="";
                if(track!=null&&track.id.equals(expected)&&bar.isEnabled())host.nativeSeek(expected,bar.getProgress());
                else currentTime.setText(clock(position));
            }
        });
        LinearLayout.LayoutParams skp=new LinearLayout.LayoutParams(MATCH_PARENT,dp(28));
        skp.topMargin=dp(14);
        main.addView(seek,skp);

        LinearLayout times=horizontal();
        currentTime=text("0:00",12,MUTED,false);
        totalTime=text("0:00",12,MUTED,false);
        totalTime.setGravity(Gravity.END);
        times.addView(currentTime,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        times.addView(totalTime,new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        main.addView(times,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        LinearLayout controls=horizontal();controlsRow=controls;
        controls.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams cnp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);
        cnp.topMargin=dp(10);
        main.addView(controls,cnp);
        ImageButton prev=controlButton(R.drawable.ic_prev,"上一首",()->host.nativeControl("prev",0));
        play=circleButton(R.drawable.ic_play,"开始播放",()->host.nativeControl("toggle",0));
        ImageButton next=controlButton(R.drawable.ic_next,"下一首",()->host.nativeControl("next",0));
        modeButton=controlButton(R.drawable.ic_repeat,"切换播放模式",()->host.nativeControl("mode",0));
        FrameLayout mode=new FrameLayout(context);mode.addView(modeButton,new FrameLayout.LayoutParams(-1,-1));
        modeOne=text("1",9,TEXT,true);modeOne.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);modeOne.setGravity(Gravity.CENTER);
        mode.addView(modeOne,new FrameLayout.LayoutParams(dp(10),dp(12),Gravity.CENTER));modeOne.setVisibility(GONE);
        controls.addView(mode,new LinearLayout.LayoutParams(0,dp(48),1));
        controls.addView(prev,new LinearLayout.LayoutParams(0,dp(52),1));
        controls.addView(play,new LinearLayout.LayoutParams(dp(72),dp(72)));
        controls.addView(next,new LinearLayout.LayoutParams(0,dp(52),1));
        ImageButton queue=controlButton(R.drawable.ic_menu,"播放队列",()->host.nativeOpen(Route.QUEUE));controls.addView(queue,new LinearLayout.LayoutParams(0,dp(48),1));

        playbackMessage=text("",12,MUTED,false);playbackMessage.setMaxLines(2);playbackMessage.setEllipsize(TextUtils.TruncateAt.END);
        playbackMessage.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);playbackMessage.setVisibility(GONE);main.addView(playbackMessage);
        bind(null,"idle",0,0);
    }

    /** Called by the shell whenever playback state changes; cheap enough for the 400ms ticker. */
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);boolean land=w>h;
        if(bottom!=null)bottom.setVisibility(land?GONE:VISIBLE);
        if(main!=null)main.setPadding(dp(land?20:32),dp(land?2:6),dp(land?20:32),dp(land?8:24));
        margin(infoRow,land?6:20);margin(seek,land?6:14);margin(controlsRow,land?4:10);
    }
    private void margin(View view,int top){
        if(view==null||!(view.getLayoutParams() instanceof LinearLayout.LayoutParams))return;
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)view.getLayoutParams();
        if(p.topMargin!=dp(top)){p.topMargin=dp(top);view.setLayoutParams(p);}
    }
    private LinearLayout bottomBar(){LinearLayout bottom=horizontal();bottom.setPadding(dp(32),dp(4),dp(32),dp(16));LinearLayout settings=horizontal();settings.setMinimumHeight(dp(44));settings.addView(iconImage(R.drawable.ic_headphones,MUTED),new LinearLayout.LayoutParams(dp(18),dp(18)));TextView settingsLabel=text("播放设置",12,MUTED,false);LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);slp.setMarginStart(dp(8));settings.addView(settingsLabel,slp);activate(settings,0x00000000,12,this::openPlaybackSettings);bottom.addView(settings,new LinearLayout.LayoutParams(0,dp(44),1));LinearLayout discover=horizontal();discover.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);discover.setMinimumHeight(dp(44));discover.addView(text("去发现下一首",12,MUTED,false));ImageView chevron=iconImage(R.drawable.ic_chevron,MUTED);LinearLayout.LayoutParams chp=new LinearLayout.LayoutParams(dp(16),dp(16));chp.setMarginStart(dp(6));discover.addView(chevron,chp);activate(discover,0x00000000,12,()->host.nativeOpen(Route.DISCOVER));bottom.addView(discover,new LinearLayout.LayoutParams(WRAP_CONTENT,dp(44)));return bottom;}
    void bind(Library.Track track, String status, long position, long duration) {
        this.track=track;
        this.position=Math.max(0,position);
        this.duration=PlaybackProgress.duration(duration,track==null?0:track.duration);
        boolean present=track!=null;
        boolean playing=present&&"playing".equals(status);
        boolean pending=present&&"loading".equals(status);
        boolean failed=present&&"error".equals(status);
        title.setText(present?track.title:"暂无播放");
        artist.setText(!present?"从音乐库选一首歌":pending?"正在加载…":failed?"播放失败 · "+track.artist:track.artist);
        play.setImageResource(playing?R.drawable.ic_pause:R.drawable.ic_play);
        play.setContentDescription(!present?"开始播放":playing?"暂停播放":"开始播放");
        play.setEnabled(!pending);
        play.setAlpha(pending?.5f:1f);
        if(!present){
            coverId="";coverSong="";
            cover.setImageDrawable(null);
            coverLetter.setText("♪");
            coverLetter.setVisibility(VISIBLE);
        }
        int max=(int)Math.min(Integer.MAX_VALUE,Math.max(1L,this.duration));
        boolean seekable=present&&!pending&&!failed&&this.duration>0;
        seek.setEnabled(seekable);
        if(!userSeeking){
            seek.setMax(max);
            seek.setProgress((int)Math.min(max,this.position));
            currentTime.setText(clock(this.position));
        }
        totalTime.setText(clock(this.duration));
        lyrics.frame(this,track,status,this.duration);lyricsPanel.playback(this.position,this.duration,seekable);
    }
    void playbackMode(String key){
        if(key.equals(currentMode))return;currentMode=key;
        boolean shuffle="shuffle".equals(key),one="one".equals(key),order="order".equals(key);
        modeButton.setImageResource(shuffle?R.drawable.ic_shuffle:order?R.drawable.ic_order:R.drawable.ic_repeat);
        modeOne.setVisibility(one?VISIBLE:GONE);
        modeButton.setContentDescription("播放模式："+(shuffle?"随机播放":one?"单曲循环":order?"顺序播放":"列表循环")+"，点按切换");
    }
    void lyricContent(String id,LibraryStateStore.LyricState document,String note,boolean candidates){
        boolean available=!document.translation.isEmpty();translate.setEnabled(available);translate.setAlpha(available?1f:.4f);
        translate.setColorFilter(available&&document.showTranslation?ACCENT:MUTED);translate.setSelected(available&&document.showTranslation);
        translate.setContentDescription(!available?"当前歌词暂无译文":document.showTranslation?"隐藏歌词译文":"显示歌词译文");
        lyricsPanel.content(id,document.text,document.translation,document.showTranslation,note,candidates);
    }
    void showLyrics(){selectTab(false);}
    void openPlaybackSettings(){host.nativeOpen(Route.SETTINGS);}

    void audioState(PlayerAudioChoices.Frame frame,String source){
        if(!source.contentEquals(sourcePill.getText())){sourcePill.setText(source);sourceIcon.setImageResource(sourceIcon(source));sourceIcon.setColorFilter(ACCENT);}
        String grade=PlayerAudioChoices.qualityLabel(frame.tier);if(!grade.contentEquals(quality.getText()))quality.setText(grade);
        quality.setContentDescription("实际音质："+grade+"，点按选择取流偏好");
        if(!frame.message.contentEquals(playbackMessage.getText()))playbackMessage.setText(frame.message);
        playbackMessage.setVisibility(frame.message.isEmpty()?GONE:VISIBLE);
        if(track!=null)bindCover(track,frame.artwork);
    }
    void collectionState(boolean available,boolean known,boolean liked,boolean saving){
        add.setEnabled(available&&!saving);add.setAlpha(add.isEnabled()?1f:.4f);
        like.setEnabled(available&&known&&!saving);like.setAlpha(like.isEnabled()?1f:.4f);
        like.setSelected(known&&liked);like.setColorFilter(known&&liked?0xfff093ab:TEXT);
        like.setContentDescription(!available?"此曲目不支持收藏":!known?"正在读取喜欢状态":liked?"取消喜欢":"喜欢这首歌");
    }

    private LinearLayout header() {
        LinearLayout bar=horizontal();
        bar.setPadding(dp(12),dp(8),dp(12),dp(2));
        ImageButton back=controlButton(R.drawable.ic_chevron,"返回",()->host.nativeBack());
        back.setRotation(180);
        bar.addView(back,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout source=horizontal();source.setGravity(Gravity.CENTER);source.setMinimumHeight(dp(34));source.setPadding(dp(10),0,dp(8),0);source.setBackground(round(0x22ffffff,17));sourceIcon=iconImage(R.drawable.ic_music,ACCENT);source.addView(sourceIcon,new LinearLayout.LayoutParams(dp(14),dp(14)));sourcePill=text("选择音源",12,TEXT,false);sourcePill.setMaxWidth(dp(210));sourcePill.setSingleLine(true);sourcePill.setEllipsize(TextUtils.TruncateAt.END);LinearLayout.LayoutParams spp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);spp.setMarginStart(dp(4));source.addView(sourcePill,spp);ImageView down=iconImage(R.drawable.ic_chevron,ACCENT);down.setRotation(90);LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(dp(12),dp(12));dlp.setMarginStart(dp(2));source.addView(down,dlp);source.setContentDescription("选择音源");source.setFocusable(true);source.setOnClickListener(v->actions.sources());FrameLayout sourceWrap=new FrameLayout(getContext());sourceWrap.addView(source,new FrameLayout.LayoutParams(WRAP_CONTENT,dp(34),Gravity.CENTER));bar.addView(sourceWrap,new LinearLayout.LayoutParams(0,dp(44),1));
        ImageButton more=controlButton(R.drawable.ic_more,"更多播放操作",lyrics::menu);
        bar.addView(more,new LinearLayout.LayoutParams(dp(44),dp(44)));
        return bar;
    }

    private LinearLayout tab(TextView label,View bar,Runnable action) {
        LinearLayout cell=column();
        cell.setGravity(Gravity.CENTER);
        cell.setMinimumWidth(dp(56));
        cell.setMinimumHeight(dp(44));
        cell.addView(label,new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(18),dp(2));
        bp.topMargin=dp(5);
        cell.addView(bar,bp);
        cell.setFocusable(true);
        cell.setOnClickListener(v->action.run());
        return cell;
    }

    private View indicator(boolean visible) {
        View bar=new View(getContext());
        bar.setBackground(round(TEXT,1));
        bar.setVisibility(visible?VISIBLE:INVISIBLE);
        return bar;
    }

    private void selectTab(boolean songs) {
        coverPanel.setVisibility(songs?VISIBLE:GONE);
        lyricsPanel.setVisibility(songs?GONE:VISIBLE);
        styleTab(songsTab,songsBar,songs);
        styleTab(lyricsTab,lyricsBar,!songs);
        if(songs)lyricsPanel.hidden();else lyricsPanel.shown();lyrics.tab(this,!songs);
    }

    private void styleTab(TextView label,View bar,boolean selected) {
        label.setTextColor(selected?TEXT:MUTED);
        label.setTypeface(Typeface.create("sans-serif",selected?Typeface.BOLD:Typeface.NORMAL));
        bar.setVisibility(selected?VISIBLE:INVISIBLE);
    }

    private void bindCover(Library.Track item,String resolved) {
        String id=item.id, key=id+"\n"+resolved;
        if(key.equals(coverId))return;coverId=key;
        if(!id.equals(coverSong)){coverSong=id;cover.setImageDrawable(null);coverLetter.setText(initial(item.title));coverLetter.setVisibility(VISIBLE);}
        COVERS.execute(()->{
            Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(item);
            post(()->{
                if(key.equals(coverId)&&bitmap!=null){
                    cover.setImageBitmap(bitmap);
                    coverLetter.setVisibility(GONE);
                }
            });
        });
    }

    private int sourceIcon(String source){
        if(source==null)return R.drawable.ic_music;
        if(source.contains("网易云"))return R.drawable.platform_netease;
        if(source.contains("QQ"))return R.drawable.platform_qq;
        if(source.contains("汽水"))return R.drawable.platform_qishui;
        return R.drawable.ic_music;
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(VERTICAL);return out;}
    private LinearLayout horizontal(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(HORIZONTAL);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private TextView text(String label,int size,int color,boolean bold){TextView view=new TextView(getContext());view.setText(label);view.setTextSize(size);view.setTextColor(color);if(bold)view.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));return view;}
    private ImageView iconImage(int drawable,int tint){ImageView view=new ImageView(getContext());view.setImageResource(drawable);view.setColorFilter(tint);view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return view;}
    private ImageButton controlButton(int icon,String hint,Runnable action){ImageButton button=new ImageButton(getContext());button.setImageResource(icon);button.setColorFilter(TEXT);button.setScaleType(ImageView.ScaleType.CENTER_INSIDE);button.setContentDescription(hint);button.setPadding(0,0,0,0);activate(button,0x00000000,24,action);return button;}
    private ImageButton circleButton(int icon,String hint,Runnable action){
        ImageButton button=controlButton(icon,hint,action);
        button.setColorFilter(ON_CONTROL);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000),round(CONTROL,36),null));
        return button;
    }
    private TextView tag(String label){
        TextView view=text(label,10,ACCENT,false);
        view.setPadding(dp(7),dp(2),dp(7),dp(2));
        GradientDrawable shape=round(0x00000000,6);
        shape.setStroke(dp(1),0x66ffffff);
        view.setBackground(shape);
        return view;
    }
    private void activate(View view,int color,int radius,Runnable action){
        GradientDrawable shape=round(color,radius);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape,null));
        view.setFocusable(true);
        view.setOnClickListener(v->action.run());
    }
    private GradientDrawable round(int color,int radiusDp){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radiusDp));return shape;}
    private GradientDrawable oval(int color){GradientDrawable shape=new GradientDrawable();shape.setShape(GradientDrawable.OVAL);shape.setColor(color);return shape;}
    private static String initial(String value){return value==null||value.isEmpty()?"♪":value.substring(0,1);}
    static String clock(long ms){long seconds=Math.max(0,ms)/1000;return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);}
    private LinearLayout main;
    private static final int MATCH_PARENT=LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
