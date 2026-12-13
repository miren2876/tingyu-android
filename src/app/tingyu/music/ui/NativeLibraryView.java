package app.tingyu.music;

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
import java.util.function.Consumer;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;
import static app.tingyu.music.NativeHomePolicy.Route;

/** Native “我的音乐” matching the existing 106 library layout. */
final class NativeLibraryView extends LinearLayout {
    private static final int BACKGROUND=0xfff7f7f9, SURFACE=0xffffffff, TEXT=0xff19202b, MUTED=0xff596575;
    private static final int PRIMARY=0xff2e5bc7, TINT=0xffe8efff, ALT=0xfff0f2f5;
    private static final java.util.concurrent.ExecutorService COVERS=java.util.concurrent.Executors.newFixedThreadPool(2);
    private final Consumer<Route> navigate;
    private final Consumer<String> openOwned;
    private final BiConsumer<String,JSONObject> openPlatform;
    private final TextView profileNote, likesCount, downloadsCount, trackTitle, trackNote, recentCount;
    private final LinearLayout playlistRows,platformRows;
    private TextView createdChip,savedChip;
    private String libraryTab="created";
    private JSONArray libraryLists=new JSONArray();
    private JSONArray platformLists=new JSONArray();
    private JSONObject platformState=new JSONObject();
    private String platformFilter="all";
    private boolean featuredSaved;
    private final ImageButton play;
    private final ImageView dockCover;
    private final TextView dockLetter;

    NativeLibraryView(Context context, Consumer<Route> navigate, Consumer<String> control, Runnable useClassic,Consumer<String> openOwned,Runnable newPlaylist,Runnable editPlaylists,BiConsumer<String,JSONObject> openPlatform) {
        super(context);
        this.navigate=navigate;this.openOwned=openOwned;this.openPlatform=openPlatform;
        setOrientation(VERTICAL);setFitsSystemWindows(true);setBackgroundColor(BACKGROUND);

        FrameLayout body=new FrameLayout(context);
        addView(body,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        ScrollView scroller=new ScrollView(context);scroller.setFillViewport(true);scroller.setVerticalScrollBarEnabled(false);
        body.addView(scroller,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        LinearLayout main=column();main.setPadding(dp(20),dp(12),dp(20),dp(136));
        scroller.addView(main,new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT));

        LinearLayout masthead=horizontal();masthead.setPadding(0,dp(12),0,dp(20));
        TextView title=text("我的音乐",32,TEXT,true);title.setAccessibilityHeading(true);
        masthead.addView(title,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        FrameLayout settings=iconBox(R.drawable.ic_settings,22,TEXT,44,0,0);settings.setContentDescription("打开设置");
        activate(settings,TINT,14,()->navigate.accept(Route.SETTINGS));
        masthead.addView(settings,new LinearLayout.LayoutParams(dp(44),dp(44)));
        main.addView(masthead);

        LinearLayout profile=horizontal();
        profile.setPadding(0,dp(16),0,dp(20));
        TextView avatar=text("屿",22,0xff48627d,false);avatar.setGravity(Gravity.CENTER);rounded(avatar,0xffdce6ef,32);
        profile.addView(avatar,new LinearLayout.LayoutParams(dp(64),dp(64)));
        LinearLayout profileCopy=column();LinearLayout.LayoutParams pcp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);pcp.setMarginStart(dp(16));
        profileCopy.addView(text("本地音乐库",22,TEXT,true));
        profileNote=text("未连接平台 · 仅本地保存",12,MUTED,false);profileNote.setPadding(0,dp(4),0,0);
        profileCopy.addView(profileNote);
        profile.addView(profileCopy,pcp);
        profile.addView(iconBox(R.drawable.ic_chevron,18,MUTED,18,0,0),new LinearLayout.LayoutParams(dp(18),dp(18)));
        activate(profile,0x00000000,0,()->navigate.accept(Route.ACCOUNTS));
        main.addView(profile);

        LinearLayout grid=horizontal();
        LinearLayout left=column();
        LinearLayout likesTile=column();likesTile.setPadding(dp(16),dp(16),dp(16),dp(16));rounded(likesTile,TINT,20);likesTile.setMinimumHeight(dp(176));
        likesTile.addView(iconBox(R.drawable.ic_heart,24,PRIMARY,24,0,0),new LinearLayout.LayoutParams(dp(24),dp(24)));
        likesTile.addView(new View(getContext()),new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        likesTile.addView(text("我喜欢的音乐",14,PRIMARY,true),new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT));
        likesCount=text("0 首",32,PRIMARY,true);LinearLayout.LayoutParams lcp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);lcp.topMargin=dp(8);
        likesTile.addView(likesCount,lcp);
        activate(likesTile,TINT,20,()->navigate.accept(Route.LIKES));
        left.addView(likesTile,new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        grid.addView(left,new LinearLayout.LayoutParams(0,dp(176),1.17f));
        LinearLayout right=column();
        LinearLayout recentTile=column();recentTile.setPadding(dp(16),dp(16),dp(16),dp(16));rounded(recentTile,SURFACE,20);recentTile.setMinimumHeight(dp(84));
        recentTile.addView(text("最近播放",14,TEXT,true));
        recentTile.addView(new View(getContext()),new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        recentCount=text("查看收听记录",12,MUTED,false);recentTile.addView(recentCount);
        activate(recentTile,SURFACE,20,()->navigate.accept(Route.RECENT));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(MATCH_PARENT,dp(84));rp.bottomMargin=dp(8);
        right.addView(recentTile,rp);
        LinearLayout downloadTile=column();downloadTile.setPadding(dp(16),dp(16),dp(16),dp(16));rounded(downloadTile,ALT,20);downloadTile.setMinimumHeight(dp(84));
        downloadTile.addView(text("下载",14,TEXT,true));
        downloadTile.addView(new View(getContext()),new LinearLayout.LayoutParams(MATCH_PARENT,0,1));
        downloadsCount=text("还没有下载",12,MUTED,false);downloadTile.addView(downloadsCount);
        activate(downloadTile,ALT,20,()->navigate.accept(Route.DOWNLOADS));
        right.addView(downloadTile,new LinearLayout.LayoutParams(MATCH_PARENT,dp(84)));
        LinearLayout.LayoutParams gridRight=new LinearLayout.LayoutParams(0,dp(176),1f);gridRight.setMarginStart(dp(8));
        grid.addView(right,gridRight);
        addWithMargin(main,grid,0,20);

        addWithMargin(main,linkRow("本地音乐","设备文件、已导入链接与已下载歌曲",R.drawable.ic_music,Route.LOCAL),0,12);
        addWithMargin(main,linkRow("导入与备份","本机音乐、公开歌单与本地备份",R.drawable.ic_plus,Route.IMPORT),0,0);

        LinearLayout sectionHead=horizontal();sectionHead.setMinimumHeight(dp(44));
        LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);hp.topMargin=dp(16);hp.bottomMargin=dp(12);
        TextView listTitle=text("我的歌单",22,TEXT,true);listTitle.setAccessibilityHeading(true);
        sectionHead.addView(listTitle,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        sectionHead.addView(iconAction(R.drawable.ic_edit,"编辑歌单",editPlaylists),new LinearLayout.LayoutParams(dp(36),dp(36)));
        LinearLayout.LayoutParams cp2=new LinearLayout.LayoutParams(dp(36),dp(36));cp2.setMarginStart(dp(4));sectionHead.addView(iconAction(R.drawable.ic_plus,"新建歌单",newPlaylist),cp2);
        main.addView(sectionHead,hp);

        LinearLayout chips=horizontal();
        createdChip=chip("我创建的",true);savedChip=chip("我收藏的",false);
        createdChip.setOnClickListener(v->selectLibraryTab("created"));savedChip.setOnClickListener(v->selectLibraryTab("saved"));
        chips.addView(createdChip,new LinearLayout.LayoutParams(WRAP_CONTENT,dp(38)));
        LinearLayout.LayoutParams scp=new LinearLayout.LayoutParams(WRAP_CONTENT,dp(38));scp.setMarginStart(dp(8));
        chips.addView(savedChip,scp);
        addWithMargin(main,chips,0,12);

        playlistRows=column();
        playlistRows.setBackground(round(SURFACE,20));
        main.addView(playlistRows);
        platformRows=column();addWithMargin(main,platformRows,16,0);


        LinearLayout dock=horizontal();FrameLayout.LayoutParams dockParams=new FrameLayout.LayoutParams(MATCH_PARENT,dp(64),Gravity.BOTTOM);
        dockParams.setMargins(dp(12),0,dp(12),dp(68));dock.setPadding(dp(10),dp(8),dp(8),dp(8));
        dock.setBackground(round(SURFACE,20));dock.setElevation(dp(6));
        FrameLayout dockArt=new FrameLayout(getContext());
        dockCover=new ImageView(getContext());dockCover.setScaleType(ImageView.ScaleType.CENTER_CROP);dockCover.setClipToOutline(true);rounded(dockCover,0xffdbe4ee,10);
        dockArt.addView(dockCover,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        dockLetter=text("♪",14,0xff5b6c83,true);dockLetter.setGravity(Gravity.CENTER);rounded(dockLetter,0xffdbe4ee,10);
        dockArt.addView(dockLetter,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        dock.addView(dockArt,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout dockCopy=column();dockCopy.setMinimumHeight(dp(48));dockCopy.setGravity(Gravity.CENTER_VERTICAL);
        trackTitle=text("还没有歌曲",14,TEXT,true);trackTitle.setSingleLine(true);trackTitle.setEllipsize(TextUtils.TruncateAt.END);
        trackNote=text("打开完整播放器",12,MUTED,false);trackNote.setSingleLine(true);trackNote.setEllipsize(TextUtils.TruncateAt.END);
        dockCopy.addView(trackTitle);dockCopy.addView(trackNote);
        activate(dockCopy,0x00000000,0,()->navigate.accept(Route.PLAYER));
        dock.addView(dockCopy,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));
        ImageButton prev=mediaButton(R.drawable.ic_prev,"上一首",()->control.accept("prev"));
        play=mediaButton(R.drawable.ic_play,"播放或选择曲目",()->control.accept("toggle"));play.setBackground(round(TINT,26));
        ImageButton next=mediaButton(R.drawable.ic_next,"下一首",()->control.accept("next"));
        ImageButton queue=mediaButton(R.drawable.ic_menu,"播放队列",()->navigate.accept(Route.PLAYER));
        dock.addView(prev,new LinearLayout.LayoutParams(dp(40),dp(44)));dock.addView(play,new LinearLayout.LayoutParams(dp(52),dp(52)));dock.addView(next,new LinearLayout.LayoutParams(dp(40),dp(44)));dock.addView(queue,new LinearLayout.LayoutParams(dp(40),dp(44)));
        body.addView(dock,dockParams);dock.setVisibility(GONE);

        LinearLayout tabs=horizontal();FrameLayout.LayoutParams tabParams=new FrameLayout.LayoutParams(MATCH_PARENT,dp(64),Gravity.BOTTOM);
        tabs.setPadding(dp(24),dp(2),dp(24),dp(4));tabs.setBackgroundColor(0xfff8f9fb);
        tabs.addView(tab("听音乐",R.drawable.ic_nav_home,false,Route.HOME),new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        tabs.addView(tab("发现",R.drawable.ic_nav_discover,false,Route.DISCOVER),new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        tabs.addView(tab("我的",R.drawable.ic_nav_library,true,Route.LIBRARY),new LinearLayout.LayoutParams(0,MATCH_PARENT,1));
        body.addView(tabs,tabParams);tabs.setVisibility(GONE);
    }

    void bindPlatformAccounts(org.json.JSONObject state,java.util.function.Consumer<String> open,JSONArray playlists){
        platformState=state;platformLists=playlists==null?new JSONArray():playlists;platformFilter="all";renderPlatforms();
    }
    private void renderPlatforms(){
        platformRows.removeAllViews();int count=0;
        for(String platform:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS}){
            JSONObject account=platformState.optJSONObject(platform);
            if(account==null||!account.optBoolean("connected")||!AccountPlaylists.validOwner(account.optString("accountKey")))continue;count++;
        }
        profileNote.setText(count>0?"已验证 "+count+" 个平台 · 查看平台歌单":"未验证平台账号 · 仅本地保存");
        if(count==0){platformRows.setVisibility(GONE);return;}
        LinearLayout head=horizontal();head.setGravity(Gravity.CENTER_VERTICAL);TextView heading=text("平台歌单",22,TEXT,true);heading.setAccessibilityHeading(true);head.addView(heading,new LinearLayout.LayoutParams(0,WRAP_CONTENT,1));TextView manage=text("管理账号",14,PRIMARY,false);manage.setPadding(dp(8),0,0,0);manage.setOnClickListener(v->navigate.accept(Route.ACCOUNTS));head.addView(manage);addWithMargin(platformRows,head,0,8);
        LinearLayout chips=horizontal();
        if(count>1)chips.addView(platformChip("全部","all"),new LinearLayout.LayoutParams(WRAP_CONTENT,dp(38)));
        for(String platform:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS}){JSONObject account=platformState.optJSONObject(platform);if(account==null||!account.optBoolean("connected")||!AccountPlaylists.validOwner(account.optString("accountKey")))continue;LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(WRAP_CONTENT,dp(38));cp.setMarginStart(chips.getChildCount()==0?0:dp(6));chips.addView(platformChip(PlatformCatalog.name(platform),platform),cp);}
        addWithMargin(platformRows,chips,0,12);
        int shown=0;
        for(int i=0;i<platformLists.length();i++){JSONObject row=platformLists.optJSONObject(i);if(row==null)continue;String platform=row.optString("platform");if(!"all".equals(platformFilter)&&!platformFilter.equals(platform))continue;platformRows.addView(platformPlaylistRow(row));shown++;}
        if(shown==0){TextView empty=text("还没有同步歌单。到平台账号管理同步范围。",14,MUTED,false);empty.setPadding(dp(16),dp(12),dp(16),dp(12));platformRows.addView(empty);}
        platformRows.setVisibility(VISIBLE);
    }
    private TextView platformChip(String label,String key){boolean on=key.equals(platformFilter);TextView chip=text(label,13,on?PRIMARY:TEXT,on);chip.setGravity(Gravity.CENTER);chip.setPadding(dp(14),0,dp(14),0);chip.setBackground(round(on?TINT:SURFACE,19));chip.setContentDescription(label);chip.setOnClickListener(v->{platformFilter=key;renderPlatforms();});return chip;}
    private LinearLayout platformPlaylistRow(JSONObject row){
        String platform=row.optString("platform"),title=row.optString("title"),cover=row.optString("cover");
        LinearLayout item=horizontal();item.setMinimumHeight(dp(72));item.setPadding(dp(16),dp(8),dp(8),dp(8));
        FrameLayout art=new FrameLayout(getContext());art.setBackground(round(0xffe3eaf3,12));art.setClipToOutline(true);ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(image,new FrameLayout.LayoutParams(-1,-1));TextView letter=text(title.isEmpty()?"♪":title.substring(0,title.offsetByCodePoints(0,1)),18,0xff5b6c83,true);letter.setGravity(Gravity.CENTER);art.addView(letter,new FrameLayout.LayoutParams(-1,-1));item.addView(art,new LinearLayout.LayoutParams(dp(48),dp(48)));
        if(!cover.isEmpty()){Library.Track track=Library.networkTrack("collection",cover,title,"",0).withArtwork(cover);COVERS.execute(()->{android.graphics.Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(track);image.post(()->{if(bitmap!=null){image.setImageBitmap(bitmap);letter.setVisibility(GONE);}});});}
        LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));TextView name=text(title,16,TEXT,false);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);copy.addView(text(row.optInt("count",0)+" 首 · "+PlatformCatalog.name(platform),12,MUTED,false));item.addView(copy,cp);item.addView(iconBox(R.drawable.ic_chevron,16,MUTED,16,0,0),new LinearLayout.LayoutParams(dp(16),dp(16)));
        activate(item,SURFACE,12,()->openPlatform.accept(platform,row));return item;
    }
    void bind(String mirror,int downloads,int connected){
        downloadsCount.setText(downloads>0?"已下载 "+downloads+" 首":"还没有下载");int liked=0;
        try{JSONObject root=new JSONObject(mirror==null||mirror.isEmpty()?"{}":mirror);featuredSaved=root.optBoolean("saved");
            JSONObject library=root.optJSONObject("library");
            if(library!=null){JSONArray likedRows=library.optJSONArray("liked");liked=likedRows==null?0:likedRows.length();libraryLists=library.optJSONArray("playlists");if(libraryLists==null)libraryLists=new JSONArray();}
        }catch(Exception ignored){libraryLists=new JSONArray();}
        renderPlaylists();
        likesCount.setText(liked+" 首");
        try{JSONArray recent=new JSONObject(mirror==null||mirror.isEmpty()?"{}":mirror).optJSONArray("recent");recentCount.setText((recent==null?0:recent.length())+" 首");}catch(Exception ignored){recentCount.setText("0 首");}
    }
    private void selectLibraryTab(String tab){
        if(tab.equals(libraryTab))return;libraryTab=tab;
        boolean created="created".equals(tab);
        createdChip.setTextColor(created?PRIMARY:TEXT);createdChip.setBackground(round(created?TINT:SURFACE,22));createdChip.setTypeface(Typeface.create("sans-serif",created?Typeface.BOLD:Typeface.NORMAL));
        savedChip.setTextColor(created?TEXT:PRIMARY);savedChip.setBackground(round(created?SURFACE:TINT,22));savedChip.setTypeface(Typeface.create("sans-serif",created?Typeface.NORMAL:Typeface.BOLD));
        renderPlaylists();
    }
    private void renderPlaylists(){
        playlistRows.removeAllViews();
        if("saved".equals(libraryTab)){
            if(featuredSaved)playlistRows.addView(linkRow("听屿精选","把日子，调成慢半拍。",R.drawable.ic_music,Route.DAILY));
            else{TextView empty=text("还没有收藏歌单\n收藏一张歌单，它就会出现在这里。",14,MUTED,false);empty.setPadding(dp(16),dp(18),dp(16),dp(18));playlistRows.addView(empty);}
            return;
        }
        int playlists=0;
        for(int i=0;i<libraryLists.length()&&i<150;i++){JSONObject row=libraryLists.optJSONObject(i);if(row==null)continue;String id=row.optString("id"),name=row.optString("title");if(id.isEmpty()||name.isEmpty())continue;JSONArray tracks=row.optJSONArray("tracks");playlistRows.addView(playlistRow(id,name,tracks));if(++playlists<libraryLists.length()){View line=new View(getContext());line.setBackgroundColor(0xfff4f5f7);playlistRows.addView(line,new LinearLayout.LayoutParams(MATCH_PARENT,dp(1)));}}
    }
    void bindPlayback(Library.Track track,String status){boolean present=track!=null,playing=present&&"playing".equals(status);trackTitle.setText(present?track.title:"还没有歌曲");trackNote.setText(present?track.artist:"打开完整播放器");play.setImageResource(playing?R.drawable.ic_pause:R.drawable.ic_play);play.setContentDescription(!present?"选择曲目":playing?"暂停播放":"开始播放");if(present){COVERS.execute(()->{android.graphics.Bitmap bmp=ArtworkCache.get(getContext()).thumbnail(track);dockCover.post(()->{if(bmp!=null){dockCover.setImageBitmap(bmp);dockLetter.setVisibility(GONE);}});});}}

    private LinearLayout playlistRow(String id,String name,JSONArray tracks){
        int count=tracks==null?0:tracks.length();
        LinearLayout row=horizontal();row.setMinimumHeight(dp(72));row.setPadding(dp(16),dp(8),dp(8),dp(8));
        FrameLayout art=new FrameLayout(getContext());art.setBackground(round(0xffe3eaf3,12));art.setClipToOutline(true);ImageView image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(image,new FrameLayout.LayoutParams(-1,-1));TextView letter=text(name.isEmpty()?"♪":name.substring(0,name.offsetByCodePoints(0,1)),18,0xff5b6c83,true);letter.setGravity(Gravity.CENTER);art.addView(letter,new FrameLayout.LayoutParams(-1,-1));row.addView(art,new LinearLayout.LayoutParams(dp(48),dp(48)));
        if(tracks!=null&&tracks.length()>0){String trackId=tracks.optString(0);Library.Track track=Library.get(getContext()).find(trackId);if(track!=null&&!track.artwork.isEmpty()){COVERS.execute(()->{android.graphics.Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(track);image.post(()->{if(bitmap!=null){image.setImageBitmap(bitmap);letter.setVisibility(GONE);}});});}}
        LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));
        TextView title=text(name,16,TEXT,false);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);
        copy.addView(text(count+" 首歌曲",12,MUTED,false));
        row.addView(copy,cp);row.addView(iconBox(R.drawable.ic_chevron,16,MUTED,16,0,0),new LinearLayout.LayoutParams(dp(16),dp(16)));
        activate(row,SURFACE,12,()->openOwned.accept(id));return row;
    }
    private LinearLayout linkRow(String title,String note,int icon,Route route){
        LinearLayout row=horizontal();row.setPadding(dp(16),dp(12),dp(16),dp(12));row.setMinimumHeight(dp(68));rounded(row,SURFACE,20);
        FrameLayout symbol=iconBox(icon,20,PRIMARY,40,TINT,12);
        row.addView(symbol,new LinearLayout.LayoutParams(dp(40),dp(40)));
        LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,WRAP_CONTENT,1);cp.setMarginStart(dp(12));
        copy.addView(text(title,16,TEXT,false));copy.addView(text(note,12,MUTED,false));
        row.addView(copy,cp);row.addView(iconBox(R.drawable.ic_chevron,16,MUTED,16,0,0),new LinearLayout.LayoutParams(dp(16),dp(16)));
        activate(row,SURFACE,20,()->navigate.accept(route));return row;
    }
    private TextView chip(String label,boolean selected){TextView v=text(label,13,selected?PRIMARY:TEXT,selected);v.setGravity(Gravity.CENTER);v.setPadding(dp(14),0,dp(14),0);rounded(v,selected?TINT:SURFACE,19);return v;}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(VERTICAL);return out;}
    private LinearLayout horizontal(){LinearLayout out=new LinearLayout(getContext());out.setOrientation(HORIZONTAL);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private TextView text(String label,int size,int color,boolean emphasize){TextView view=new TextView(getContext());view.setText(label);view.setTextSize(size);view.setTextColor(color);if(emphasize)view.setTypeface(Typeface.create("sans-serif",size>=20?Typeface.BOLD:Typeface.NORMAL));return view;}
    private ImageView iconImage(int drawable,int tint){ImageView view=new ImageView(getContext());view.setImageResource(drawable);view.setColorFilter(tint);view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return view;}
    private FrameLayout iconAction(int drawable,String hint,Runnable action){FrameLayout frame=new FrameLayout(getContext());ImageView image=iconImage(drawable,MUTED);frame.addView(image,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));frame.setContentDescription(hint);frame.setFocusable(true);frame.setOnClickListener(v->action.run());return frame;}
    private FrameLayout iconBox(int drawable,int size,int tint,int box,int bg,int radius){FrameLayout frame=new FrameLayout(getContext());if(bg!=0)rounded(frame,bg,radius);ImageView image=iconImage(drawable,tint);frame.addView(image,new FrameLayout.LayoutParams(dp(size),dp(size),Gravity.CENTER));return frame;}
    private TextView iconView(int drawable,int size,int tint){TextView view=new TextView(getContext());view.setGravity(Gravity.CENTER);view.setCompoundDrawablesWithIntrinsicBounds(drawable,0,0,0);if(view.getCompoundDrawables()[0]!=null)view.getCompoundDrawables()[0].setTint(tint);view.setMinWidth(dp(size));view.setMinHeight(dp(size));return view;}
    private ImageButton mediaButton(int icon,String hint,Runnable action){ImageButton button=new ImageButton(getContext());button.setImageResource(icon);button.setColorFilter(PRIMARY);button.setContentDescription(hint);activate(button,0x00000000,12,action);return button;}
    private View tab(String label,int icon,boolean selected,Route route){FrameLayout cell=new FrameLayout(getContext());LinearLayout inner=column();inner.setGravity(Gravity.CENTER);inner.setMinimumWidth(dp(64));inner.setMinimumHeight(dp(48));if(selected)inner.setBackground(round(TINT,20));inner.addView(iconImage(icon,selected?PRIMARY:MUTED),new LinearLayout.LayoutParams(dp(22),dp(22)));TextView t=text(label,12,selected?PRIMARY:MUTED,selected);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT);tp.topMargin=dp(2);inner.addView(t,tp);cell.addView(inner,new FrameLayout.LayoutParams(WRAP_CONTENT,WRAP_CONTENT,Gravity.CENTER));cell.setFocusable(true);cell.setOnClickListener(v->navigate.accept(route));return cell;}
    private GradientDrawable round(int color,int radius){GradientDrawable shape=new GradientDrawable();shape.setColor(color);shape.setCornerRadius(dp(radius));return shape;}
    private void rounded(View view,int color,int radius){view.setBackground(round(color,radius));}
    private void activate(View view,int color,int radius,Runnable action){GradientDrawable shape=round(color,radius);view.setBackground(new RippleDrawable(ColorStateList.valueOf(0x242e5bc7),shape,null));view.setFocusable(true);view.setOnClickListener(v->action.run());}
    private void addWithMargin(LinearLayout parent,View view,int top,int bottom){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT);p.topMargin=dp(top);p.bottomMargin=dp(bottom);parent.addView(view,p);}
    private static final int MATCH_PARENT=LinearLayout.LayoutParams.MATCH_PARENT;
    private static final int WRAP_CONTENT=LinearLayout.LayoutParams.WRAP_CONTENT;
}
