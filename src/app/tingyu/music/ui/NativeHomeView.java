package app.tingyu.music;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;
import static app.tingyu.music.NativeHomePolicy.Route;

/** Native homepage matching the existing 106 home layout and spacing. */
final class NativeHomeView extends LinearLayout {
    private static final int BACKGROUND=0xfff7f7f9, SURFACE=0xffffffff, TEXT=0xff19202b, MUTED=0xff596575;
    private static final int PRIMARY=0xff2e5bc7, TINT=0xffe8efff, PILL=0xffeceff3;
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(3);
    private final Consumer<Route> navigate;
    private final TextView resumeTitle,resumeMeta,likesCount,heroTagText,heroTitleText,heroStatus;
    private final LinearLayout recentRows,hotRows;
    private final ImageView resumeCover,heroImage,chartCover;
    private final TextView resumeLetter;
    private boolean personalDaily;
    private final int coverSize;

    NativeHomeView(Context context, Consumer<Route> navigate) {
        super(context);
        this.navigate=navigate;
        setOrientation(VERTICAL);
        setFitsSystemWindows(true);
        setBackgroundColor(BACKGROUND);
        int width=getResources().getDisplayMetrics().widthPixels;
        coverSize=Math.max(dp(72),(width-dp(40)-dp(24))/3);

        FrameLayout body=new FrameLayout(context);
        addView(body,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        ScrollView scroller=new ScrollView(context);
        scroller.setFillViewport(true);
        scroller.setVerticalScrollBarEnabled(false);
        body.addView(scroller,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout main=column();
        main.setPadding(dp(20),dp(12),dp(20),dp(136));
        scroller.addView(main,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        LinearLayout masthead=horizontal();
        masthead.setPadding(0,dp(4),0,dp(20));
        LinearLayout headings=column();
        LinearLayout eyebrowRow=horizontal();
        TextView eyebrow=text("听屿 · 让喜欢的声音留下来",12,MUTED,false);
        eyebrow.setLetterSpacing(.02f);
        eyebrowRow.addView(eyebrow);
        LinearLayout.LayoutParams erp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);erp.bottomMargin=dp(4);
        headings.addView(eyebrowRow,erp);
        TextView title=text("听音乐",32,TEXT,true);
        title.setLetterSpacing(-.03f);title.setAccessibilityHeading(true);
        headings.addView(title);
        masthead.addView(headings,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        TextView avatar=text("屿",16,0xff3f5d86,true);
        avatar.setGravity(Gravity.CENTER);avatar.setContentDescription("打开我的音乐");
        activate(avatar,0xffe2eaf4,22,()->navigate.accept(Route.LIBRARY));
        masthead.addView(avatar,new LinearLayout.LayoutParams(dp(44),dp(44)));
        main.addView(masthead);

        LinearLayout search=horizontal();
        search.setPadding(dp(16),0,dp(16),0);rounded(search,PILL,24);search.setMinimumHeight(dp(48));
        search.addView(iconImage(R.drawable.ic_search,MUTED),new LinearLayout.LayoutParams(dp(18),dp(18)));
        TextView placeholder=text("搜索歌曲、歌手、歌单",14,MUTED,false);
        LinearLayout.LayoutParams grow=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);grow.setMarginStart(dp(12));
        search.addView(placeholder,grow);
        View divider=new View(context);divider.setBackgroundColor(0xffd4d8de);
        LinearLayout.LayoutParams dv=new LinearLayout.LayoutParams(dp(1),dp(20));dv.setMarginEnd(dp(12));
        search.addView(divider,dv);
        search.addView(text("找首歌",14,TEXT,false));
        activate(search,PILL,24,()->navigate.accept(Route.SEARCH));
        addWithMargin(main,search,0,20);

        FrameLayout hero=new FrameLayout(context);
        hero.setContentDescription("今日为你，打开每日推荐");
        hero.setClipToOutline(true);hero.setBackground(round(0xff235e70,28));
        heroImage=new ImageView(context);
        heroImage.setScaleType(ImageView.ScaleType.CENTER_CROP);heroImage.setClipToOutline(true);rounded(heroImage,0xff235e70,28);
        hero.addView(heroImage,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        View shade=new View(context);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xcc053b4e,0x33053b4e,0x22053b4e}));
        hero.addView(shade,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout heroCopy=column();heroCopy.setPadding(dp(20),dp(20),dp(20),dp(18));
        LinearLayout tagRow=horizontal();
        View dot=new View(context);rounded(dot,0xffc5eee5,3);
        tagRow.addView(dot,new LinearLayout.LayoutParams(dp(5),dp(5)));
        heroTagText=text("每日推荐",12,0xffffffff,false);
        TextView tag=heroTagText;
        LinearLayout.LayoutParams tagGap=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);tagGap.setMarginStart(dp(8));
        tagRow.addView(tag,tagGap);heroCopy.addView(tagRow);
        heroTitleText=text("今日为你",32,0xffffffff,true);
        heroTitleText.setLetterSpacing(-.03f);heroTitleText.setMaxWidth(dp(250));
        LinearLayout.LayoutParams heroTitleParams=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);heroTitleParams.topMargin=dp(12);
        heroCopy.addView(heroTitleText,heroTitleParams);
        heroCopy.addView(new View(context),new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        LinearLayout bottom=horizontal();
        heroStatus=text("正在读取推荐…",12,0xffffffff,false);bottom.addView(heroStatus,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        FrameLayout playCircle=new FrameLayout(context);playCircle.setBackground(round(0xffffffff,22));
        ImageView arrow=new ImageView(context);arrow.setImageResource(R.drawable.ic_chevron);arrow.setColorFilter(0xff174b59);arrow.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        playCircle.addView(arrow,new FrameLayout.LayoutParams(dp(18),dp(18),Gravity.CENTER));
        bottom.addView(playCircle,new LinearLayout.LayoutParams(dp(44),dp(44)));
        heroCopy.addView(bottom);
        hero.addView(heroCopy,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        hero.setOnClickListener(v->navigate.accept(Route.DAILY));
        addFixedHeight(main,hero,0,dp(216));

        LinearLayout shortcuts=horizontal();
        shortcuts.setPadding(0,dp(20),0,dp(2));
        weighted(shortcuts,shortcut("每日推荐",R.drawable.ic_headphones,Route.DAILY),0);
        weighted(shortcuts,shortcut("在线发现",R.drawable.ic_compass,Route.DISCOVER),8);
        weighted(shortcuts,shortcut("导入音乐",R.drawable.ic_plus,Route.IMPORT),8);
        main.addView(shortcuts);

        sectionLink(main,"继续听","最近播放",()->navigate.accept(Route.RECENT));
        LinearLayout resumeRow=horizontal();
        resumeRow.setPadding(dp(16),dp(12),dp(16),dp(12));
        resumeRow.setMinimumHeight(dp(72));resumeRow.setBackground(round(SURFACE,20));
        FrameLayout resumeArt=new FrameLayout(context);
        resumeCover=new ImageView(context);resumeCover.setScaleType(ImageView.ScaleType.CENTER_CROP);resumeCover.setClipToOutline(true);rounded(resumeCover,0xffdbe4ee,12);
        resumeArt.addView(resumeCover,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        resumeLetter=text("♪",16,0xff5b6c83,true);resumeLetter.setGravity(Gravity.CENTER);rounded(resumeLetter,0xffdbe4ee,12);
        resumeArt.addView(resumeLetter,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        resumeRow.addView(resumeArt,new LinearLayout.LayoutParams(dp(48),dp(48)));
        LinearLayout resumeCopy=column();
        LinearLayout.LayoutParams rcp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);rcp.setMarginStart(dp(12));
        resumeTitle=text("最近播放",16,TEXT,true);resumeTitle.setSingleLine(true);resumeTitle.setEllipsize(TextUtils.TruncateAt.END);
        resumeMeta=text("查看收听记录",12,MUTED,false);resumeMeta.setSingleLine(true);resumeMeta.setEllipsize(TextUtils.TruncateAt.END);
        resumeCopy.addView(resumeTitle);resumeCopy.addView(resumeMeta);
        resumeRow.addView(resumeCopy,rcp);
        resumeRow.addView(iconBox(R.drawable.ic_play,16,PRIMARY,40,TINT,12),new LinearLayout.LayoutParams(dp(40),dp(40)));
        activate(resumeRow,SURFACE,20,()->navigate.accept(Route.RECENT));
        addWithMargin(main,resumeRow,0,8);
        recentRows=column();recentRows.setBackground(round(SURFACE,20));
        main.addView(recentRows,new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        section(main,"常用歌单",()->navigate.accept(Route.LIBRARY));
        LinearLayout albums=horizontal();
        likesCount=text("0 首",12,MUTED,false);
        chartCover=addAlbum(albums,"音乐榜单",text("网易云公开榜单",12,MUTED,false),"",Route.CHARTS,0);
        addAlbum(albums,"心动收藏",likesCount,"web/assets/ai-photo-scenery-01.jpg",Route.LIKES,12);
        addAlbum(albums,"音乐漫游",text("多平台持续发现",12,MUTED,false),"web/assets/ai-photo-scenery-03.jpg",Route.ROAM,12);
        main.addView(albums);

        section(main,"今天，大家都在听",()->navigate.accept(Route.CHARTS));
        hotRows=column();hotRows.setBackground(round(SURFACE,20));
        main.addView(hotRows);

        loadAsset(heroImage,"web/assets/ai-photo-scenery-03.jpg");
        bindPlayback(null,"idle",0);
    }

    void clearPreviousAccount(){if(personalDaily)bindDaily("netease",new RecommendationFeed.State(null,"",true));}
    void bindDaily(String source,RecommendationFeed.State state){
        personalDaily=state.reply!=null&&state.reply.personal;
        List<Library.Track> tracks=state.tracks();boolean local="local".equals(source);
        boolean demo=local&&!tracks.isEmpty()&&"demo".equals(tracks.get(0).kind);
        heroTagText.setText(local?demo?"听屿精选 · 原创试听":"每日推荐 · 本机":state.reply!=null&&state.reply.personal?"按你的网易云账号推荐":RecommendationFeed.name(source)+" · 公开精选");
        heroTitleText.setText(demo?"把日子，调成\n慢半拍。":"今日为你");
        heroStatus.setText(state.loading?"正在读取推荐…":!state.error.isEmpty()?"暂未更新 · 查看详情":tracks.size()+" 首 · 查看推荐");
        if(!tracks.isEmpty())NativeDiscoverView.loadCover((android.app.Activity)getContext(),heroImage,tracks.get(0));
        else {NativeDiscoverView.loadCover((android.app.Activity)getContext(),heroImage,null);if(local)loadAsset(heroImage,"web/assets/ai-photo-scenery-03.jpg");}
    }
    void bindLibrary(int liked,String mirrorJson){
        likesCount.setText(liked+" 首");recentRows.removeAllViews();
        List<Library.Track> recent=recentTracks(mirrorJson,3);
        for(int i=0;i<recent.size();i++){
            Library.Track item=recent.get(i);
            LinearLayout row=horizontal();row.setMinimumHeight(dp(72));row.setPadding(dp(12),0,dp(8),0);
            row.addView(coverView(item),new LinearLayout.LayoutParams(dp(48),dp(48)));
            LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));
            TextView title=text(item.title,16,TEXT,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
            TextView artist=text(item.artist,12,MUTED,false);artist.setSingleLine(true);artist.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(title);copy.addView(artist);row.addView(copy,cp);
            row.addView(iconImage(R.drawable.ic_more,MUTED),new LinearLayout.LayoutParams(dp(40),dp(40)));
            row.setOnClickListener(v->navigate.accept(Route.PLAYER));recentRows.addView(row);
            if(i<recent.size()-1){View line=new View(getContext());line.setBackgroundColor(0xfff4f5f7);recentRows.addView(line,new LinearLayout.LayoutParams(MATCH_PARENT,dp(1)));}
        }
    }
    void bindCharts(RecommendationFeed.State state,java.util.function.BiConsumer<List<Library.Track>,String> play){
        hotRows.removeAllViews();List<Library.Track> queue=state.tracks();List<Library.Track> tracks=queue.subList(0,Math.min(4,queue.size()));
        List<CatalogSearch.Hit> charts=state.reply==null?java.util.Collections.emptyList():RecommendationFeed.lists(state.reply.result,"netease");
        NativeDiscoverView.loadCover((android.app.Activity)getContext(),chartCover,charts.isEmpty()?null:NativeDiscoverView.albumArt(charts.get(0)));
        if(!state.error.isEmpty()||tracks.isEmpty()){
            TextView empty=text(state.loading?"正在读取公开热歌…":!state.error.isEmpty()?"热歌未能更新 · 查看榜单":"暂无热歌 · 查看榜单",13,MUTED,false);
            empty.setPadding(dp(12),dp(12),dp(12),dp(12));empty.setMinHeight(dp(48));hotRows.addView(empty);
            if(!state.loading)empty.setOnClickListener(v->navigate.accept(Route.CHARTS));
        }
        for(int i=0;i<tracks.size();i++){
            Library.Track track=tracks.get(i);
            LinearLayout row=horizontal();row.setMinimumHeight(dp(68));row.setPadding(dp(12),0,dp(8),0);
            row.addView(coverView(track),new LinearLayout.LayoutParams(dp(44),dp(44)));
            LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));
            TextView title=text(track.title,16,TEXT,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);
            TextView artist=text(track.artist,12,MUTED,false);artist.setSingleLine(true);artist.setEllipsize(TextUtils.TruncateAt.END);
            copy.addView(title);copy.addView(artist);row.addView(copy,cp);
            row.setOnClickListener(v->play.accept(queue,track.id));
            hotRows.addView(row);
            if(i<tracks.size()-1){View line=new View(getContext());line.setBackgroundColor(0xffe8ebef);hotRows.addView(line,new LinearLayout.LayoutParams(MATCH_PARENT,dp(1)));}
        }
    }

    void bindPlayback(Library.Track track,String status,long position){
        boolean present=track!=null;resumeTitle.setText(present?track.title:"最近播放");
        resumeMeta.setText(present?track.artist+" · "+clock(position):"查看收听记录");
        if(present&&!track.id.equals(resumeCover.getTag())){resumeCover.setTag(track.id);resumeCover.setImageDrawable(null);resumeLetter.setVisibility(VISIBLE);loadTrack(resumeCover,resumeLetter,track);}
        else if(!present){resumeCover.setTag(null);resumeCover.setImageDrawable(null);resumeLetter.setVisibility(VISIBLE);}
    }

    private List<Library.Track> recentTracks(String mirror,int limit){List<Library.Track> out=new ArrayList<>();try{JSONArray ids=new JSONObject(mirror==null||mirror.isEmpty()?"{}":mirror).optJSONArray("recent");for(int i=0;ids!=null&&i<ids.length()&&out.size()<limit;i++){Library.Track t=Library.get(getContext()).find(ids.optString(i));if(t!=null)out.add(t);}}catch(Exception ignored){}return out;}
    static String clock(long ms){long seconds=Math.max(0,ms/1000);return String.format(Locale.ROOT,"%d:%02d",seconds/60,seconds%60);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(VERTICAL);return out;}
    private LinearLayout horizontal(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(HORIZONTAL);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private TextView text(String label,int size,int color,boolean emphasize){TextView view=new TextView(getContext());view.setText(label);view.setTextSize(size);view.setTextColor(color);if(emphasize)view.setTypeface(Typeface.create("sans-serif",size>=20?Typeface.BOLD:Typeface.NORMAL));return view;}
    private ImageView iconImage(int drawable,int tint){ImageView view=new ImageView(getContext());view.setImageResource(drawable);view.setColorFilter(tint);view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return view;}
    private FrameLayout iconBox(int drawable,int size,int tint,int box,int bg,int radius){FrameLayout frame=new FrameLayout(getContext());frame.setMinimumWidth(dp(box));frame.setMinimumHeight(dp(box));rounded(frame,bg,radius);frame.addView(iconImage(drawable,tint),new FrameLayout.LayoutParams(dp(size),dp(size),Gravity.CENTER));return frame;}
    private LinearLayout shortcut(String name,int icon,Route route){LinearLayout view=horizontal();view.setGravity(Gravity.CENTER);view.setMinimumHeight(dp(48));view.addView(iconImage(icon,PRIMARY),new LinearLayout.LayoutParams(dp(22),dp(22)));TextView label=text(name,14,TEXT,false);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);lp.setMarginStart(dp(8));view.addView(label,lp);activate(view,0x00000000,12,()->navigate.accept(route));return view;}
    private ImageView addAlbum(LinearLayout parent,String title,TextView meta,String asset,Route route,int gap){
        LinearLayout album=column();
        FrameLayout cover=new FrameLayout(getContext());
        ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setClipToOutline(true);rounded(image,0xffc5d8d9,12);
        cover.addView(image,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));if(!asset.isEmpty())loadAsset(image,asset);
        TextView caption=text(title,14,TEXT,false);caption.setSingleLine(true);caption.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);cp.topMargin=dp(8);
        album.addView(cover,new LinearLayout.LayoutParams(coverSize,coverSize));album.addView(caption,cp);album.addView(meta);
        album.setOnClickListener(v->navigate.accept(route));
        LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);params.setMarginStart(dp(gap));parent.addView(album,params);return image;
    }
    private void sectionLink(LinearLayout parent,String name,String label,Runnable more){LinearLayout head=horizontal();head.setMinimumHeight(dp(44));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);hp.topMargin=dp(16);hp.bottomMargin=dp(8);TextView title=text(name,22,TEXT,true);title.setAccessibilityHeading(true);head.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));TextView action=text(label,13,MUTED,false);action.setMinHeight(dp(44));action.setGravity(Gravity.CENTER_VERTICAL);action.setOnClickListener(v->more.run());head.addView(action);parent.addView(head,hp);}
    private void section(LinearLayout parent,String name,Runnable more){
        LinearLayout head=horizontal();head.setMinimumHeight(dp(44));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);hp.topMargin=dp(16);hp.bottomMargin=dp(12);
        TextView title=text(name,22,TEXT,true);title.setAccessibilityHeading(true);
        head.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        if(more!=null){TextView action=text("更多 ›",13,PRIMARY,false);action.setMinHeight(dp(44));action.setGravity(Gravity.CENTER_VERTICAL);action.setOnClickListener(v->more.run());head.addView(action);}
        parent.addView(head,hp);
    }
    private FrameLayout coverView(Library.Track track){
        FrameLayout frame=new FrameLayout(getContext());
        ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);image.setClipToOutline(true);rounded(image,0xffdbe4ee,12);
        frame.addView(image,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        TextView letter=text(track==null?"♪":initials(track.title),16,0xff5b6c83,true);letter.setGravity(Gravity.CENTER);rounded(letter,0xffdbe4ee,12);
        frame.addView(letter,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        if(track!=null)loadTrack(image,letter,track);
        return frame;
    }
    private static String initials(String text){return text==null||text.isEmpty()?"♪":text.substring(0,1);}
    private void loadAsset(ImageView view,String asset){
        String key="asset:"+asset;if(key.equals(view.getTag()))return;view.setTag(key);
        COVERS.execute(()->{try(InputStream in=getContext().getAssets().open(asset)){
            Bitmap bitmap=BitmapFactory.decodeStream(in);if(bitmap!=null)view.post(()->{if(key.equals(view.getTag()))view.setImageBitmap(bitmap);});
        }catch(Exception ignored){}});
    }
    private void loadTrack(ImageView view,TextView letter,Library.Track track){
        view.setTag(track.id);COVERS.execute(()->{
            Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(track);
            view.post(()->{if(track.id.equals(view.getTag())&&bitmap!=null){view.setImageBitmap(bitmap);letter.setVisibility(GONE);}});
        });
    }
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private void rounded(View view,int color,int radius){view.setBackground(round(color,radius));}
    private void activate(View view,int color,int radius,Runnable action){
        GradientDrawable shape=round(color,radius);
        view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x242e5bc7),shape,null));
        view.setFocusable(true);view.setOnClickListener(v->action.run());
    }
    private void addWithMargin(LinearLayout parent,View view,int top,int bottom){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);p.topMargin=dp(top);p.bottomMargin=dp(bottom);parent.addView(view,p);}
    private void addFixedHeight(LinearLayout parent,View view,int top,int height){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH_PARENT,height);p.topMargin=dp(top);parent.addView(view,p);}
    private void weighted(LinearLayout parent,View view,int gap){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);p.setMarginStart(dp(gap));parent.addView(view,p);}
    private static final int MATCH_PARENT=LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
