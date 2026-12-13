package app.tingyu.music;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Displays actual local or provider recommendations; playback chrome is Activity-owned. */
final class NativeDiscoverView extends LinearLayout {
    interface Play {void start(List<Library.Track> tracks,String id,String origin);}
    private static final int BG=NativeBackupLayout.BG,SURFACE=NativeBackupLayout.SURFACE,TEXT=NativeBackupLayout.TEXT;
    private static final int MUTED=NativeBackupLayout.MUTED,PRIMARY=NativeBackupLayout.PRIMARY,TINT=0xffdbe8ff;
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    private final Activity activity;
    private final NativeRecommendations feeds;
    private final NativePageHost host;
    private final Play play;
    private final Consumer<CatalogSearch.Hit> open;
    private final Consumer<List<Library.Track>> openRoam;
    private final ScrollView scroll;
    private final LinearLayout roam,lists;
    private final NativeQishuiModes mode;
    private final FrameLayout deck,coverBox;
    private final ImageView cover,nextPreview,prevPreview;
    private final TextView trackTitle,trackArtist,count,feedStatus,listStatus,roamSources,roamStatus;
    private final Button sourceButton,start,previous,next,reload,reloadLists,roamStart,roamConfigure;
    private final Map<String,Button> filters=new LinkedHashMap<>();
    private List<String> selectedSources=RecommendationFeed.DEFAULT_ROAM;
    private List<Library.Track> tracks=Collections.emptyList();
    private List<CatalogSearch.Hit> shownLists=Collections.emptyList();
    private String source="",filter="all",trackId="";
    private Object roaming;
    private boolean follow;
    private List<Library.Track> roamTracks=Collections.emptyList();

    NativeDiscoverView(Activity context,NativePageHost host,NativeRecommendations feeds,Play play,Consumer<CatalogSearch.Hit> open,Consumer<List<Library.Track>> openRoam,
                       java.util.concurrent.Executor network,java.util.function.BiConsumer<QishuiMode,Boolean> openMode,Runnable openSigner,boolean qishuiConnected){
        super(context);this.activity=context;this.host=host;this.feeds=feeds;this.play=play;this.open=open;this.openRoam=openRoam;
        setOrientation(VERTICAL);setBackgroundColor(BG);
        scroll=new ScrollView(context);scroll.setVerticalScrollBarEnabled(false);
        LinearLayout main=column();main.setPadding(dp(20),dp(12),dp(20),dp(144));scroll.addView(main,new FrameLayout.LayoutParams(-1,-2));
        addView(scroll,new LayoutParams(-1,0,1));
        LinearLayout masthead=row(),labels=column();labels.addView(title("发现",32));append(labels,text("听歌模式与平台推荐",14,MUTED),4);
        masthead.addView(labels,new LayoutParams(0,-2,1));masthead.addView(iconButton(R.drawable.ic_search,"搜索音乐",()->host.nativeOpen(NativeHomePolicy.Route.SEARCH)),new LayoutParams(dp(44),dp(44)));
        append(main,masthead,8);
        LinearLayout intro=row();intro.addView(title("随心听",22),new LayoutParams(0,-2,1));
        sourceButton=button("读取来源…",false,this::chooseDiscoverySource);intro.addView(sourceButton);append(main,intro,20);
        count=text("",12,MUTED);append(main,count,6);
        deck=new FrameLayout(context);deck.setClipChildren(false);deck.setClipToOutline(true);
        nextPreview=new ImageView(context);nextPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);nextPreview.setBackground(shape(0xff293c42,20));nextPreview.setClipToOutline(true);deck.addView(nextPreview,new FrameLayout.LayoutParams(-1,-1));
        prevPreview=new ImageView(context);prevPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);prevPreview.setBackground(shape(0xff293c42,20));prevPreview.setClipToOutline(true);deck.addView(prevPreview,new FrameLayout.LayoutParams(-1,-1));
        coverBox=new FrameLayout(context);coverBox.setBackground(shape(0xff293c42,20));coverBox.setClipToOutline(true);
        cover=new ImageView(context);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);coverBox.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        View shade=new View(context);shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,new int[]{0xdd18262e,0x0018262e}));coverBox.addView(shade,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout caption=column();caption.setPadding(dp(16),dp(12),dp(16),dp(16));trackTitle=text("",24,SURFACE);trackTitle.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));trackArtist=text("",14,SURFACE);
        for(TextView name:new TextView[]{trackTitle,trackArtist}){name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);caption.addView(name);}
        coverBox.addView(caption,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));deck.addView(coverBox,new FrameLayout.LayoutParams(-1,-1));
        int height=Math.min(dp(260),Math.max(dp(156),(getResources().getDisplayMetrics().widthPixels-dp(40))/2));
        LayoutParams art=new LayoutParams(-1,height);art.topMargin=dp(12);main.addView(deck,art);swipe();
        LinearLayout controls=row();previous=button("",false,()->step(-1));symbol(previous,R.drawable.ic_prev,"上一首推荐");next=button("",false,()->step(1));symbol(next,R.drawable.ic_next,"下一首推荐");
        start=button("开始连播",true,this::playSelected);MiuixSheet.playText(start,"开始连播",0xffffffff);controls.addView(previous,new LayoutParams(dp(44),dp(48)));weighted(controls,start,8);LayoutParams nextSize=new LayoutParams(dp(44),dp(48));nextSize.setMarginStart(dp(8));controls.addView(next,nextSize);append(main,controls,12);
        feedStatus=text("正在读取推荐来源…",13,MUTED);feedStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(main,feedStatus,8);
        reload=button("重新读取",false,()->{if(source.isEmpty())openSettings();else loadMain(true);});append(main,reload,8);

        HorizontalScrollView filterScroll=new HorizontalScrollView(context);filterScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout filterRow=row();filterScroll.addView(filterRow,new FrameLayout.LayoutParams(-2,-2));
        List<String> order=new ArrayList<>();order.add("all");order.add("qishui");for(String key:RecommendationFeed.PROVIDERS)if(!"qishui".equals(key))order.add(key);
        for(String key:order){
            Button item=button("all".equals(key)?"全部来源":RecommendationFeed.name(key),false,()->changeFilter(key));filters.put(key,item);
            LayoutParams p=new LayoutParams(-2,dp(44));if(filterRow.getChildCount()>0)p.setMarginStart(dp(8));filterRow.addView(item,p);
        }
        append(main,filterScroll,24);
        roam=column();roam.setPadding(dp(16),dp(16),dp(16),dp(16));roam.setBackground(shape(TINT,24));
        roam.addView(title("聚合漫游",22));append(roam,text("多平台推荐，交替接着听",14,MUTED),4);
        roamSources=text("",13,MUTED);append(roam,roamSources,12);LinearLayout roamActions=row();
        roamStart=button("开始漫游",true,()->startRoam(false));MiuixSheet.playText(roamStart,"开始漫游",0xffffffff);roamConfigure=button("配置来源",false,this::chooseRoamSources);
        weighted(roamActions,roamStart,0);weighted(roamActions,roamConfigure,8);append(roam,roamActions,12);
        roamStatus=text("",13,MUTED);roamStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(roam,roamStatus,4);append(main,roam,16);
        roam.setOnClickListener(v->{if(!roamTracks.isEmpty()){openRoam.accept(roamTracks);}else{startRoam(true);}});
        mode=new NativeQishuiModes(context,network,openMode,openSigner,qishuiConnected);append(main,mode,20);

        append(main,title("平台精选歌单",22),20);
        listStatus=text("正在读取平台精选…",13,MUTED);listStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(main,listStatus,8);
        reloadLists=button("刷新精选",false,()->loadLists(true));append(main,reloadLists,8);
        lists=column();append(main,lists,8);
        renderDeck();renderRoam();renderLists();
    }

    void openSettings(){
        feeds.settings(settings->{
            if(getParent()==null)return;
            source=settings.discover;selectedSources=settings.roam;trackId="";follow=false;
            renderRoam();loadMain("local".equals(source));loadLists(false);
        },error->{if(getParent()!=null){feedStatus.setText(error);sourceButton.setText("重新读取来源");reload.setVisibility(VISIBLE);}});
    }
    void resumeFeeds(){mode.resume();if(source.isEmpty())openSettings();else{loadMain(false);loadLists(false);}}
    void libraryChanged(){if("local".equals(source)&&getParent()!=null)loadMain(false);}
    void showRoam(){scroll.post(()->scroll.smoothScrollTo(0,roam.getTop()));}
    private void chooseDiscoverySource(){
        if(source.isEmpty()){openSettings();return;}
        chooseSource(activity,"随心听来源",source,key->{
            if(key.equals(source))return;
            sourceButton.setEnabled(false);
            feeds.changeSource(false,key,()->{
                if(getParent()==null)return;
                sourceButton.setEnabled(true);source=key;tracks=Collections.emptyList();trackId="";follow=false;
                loadMain("local".equals(key));
            },error->{sourceButton.setEnabled(true);host.nativeToast(error);});
        });
    }
    static void chooseSource(Activity activity,String title,String current,Consumer<String> chosen){
        LinearLayout rows=new LinearLayout(activity);rows.setOrientation(VERTICAL);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(title).setView(rows).setNegativeButton("取消",null).create();
        List<String> keys=new ArrayList<>();keys.add("local");keys.addAll(RecommendationFeed.PROVIDERS);
        for(String key:keys){
            boolean on=key.equals(current);LinearLayout row=new LinearLayout(activity);row.setGravity(android.view.Gravity.CENTER_VERTICAL);row.setMinimumHeight(MiuixSheet.dp(activity,50));row.setPadding(MiuixSheet.dp(activity,14),0,MiuixSheet.dp(activity,14),0);
            GradientDrawable bg=new GradientDrawable();bg.setColor(on?0xffdbe8ff:NativeBackupLayout.SURFACE);bg.setCornerRadius(MiuixSheet.dp(activity,14));row.setBackground(bg);
            TextView label=new TextView(activity);label.setText(RecommendationFeed.name(key)+(on?"（当前）":""));label.setTextSize(15);label.setTextColor(on?NativeBackupLayout.PRIMARY:NativeBackupLayout.TEXT);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            ImageView check=new ImageView(activity);check.setImageResource(R.drawable.ic_check_white);check.setColorFilter(NativeBackupLayout.PRIMARY);check.setVisibility(on?VISIBLE:INVISIBLE);row.addView(check,new LinearLayout.LayoutParams(MiuixSheet.dp(activity,18),MiuixSheet.dp(activity,18)));
            row.setContentDescription(RecommendationFeed.name(key));row.setOnClickListener(v->{sheet.dismiss();chosen.accept(key);});
            LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);rp.bottomMargin=MiuixSheet.dp(activity,4);rows.addView(row,rp);
        }
        sheet.show();
    }
    private void loadMain(boolean refresh){
        String key=source;if(key.isEmpty())return;
        feeds.load(key,false,refresh,response->{
            if(!key.equals(source)||getParent()==null)return;
            tracks=response.tracks();if(currentIndex()<0)trackId=tracks.isEmpty()?"":tracks.get(0).id;
            renderDeck();
            String line=response.loading?"正在读取 "+RecommendationFeed.name(source)+" 推荐…":!response.error.isEmpty()?(tracks.isEmpty()?"暂时不能加载：":"刷新失败，已保留上一批推荐：")+response.error
                :tracks.isEmpty()?("local".equals(source)?"音乐库还是空的。":"暂无公开曲目，可以重新读取。"):response.reply.note;
            feedStatus.setText(line);reload.setVisibility(!response.loading&&(!response.error.isEmpty()||tracks.isEmpty())?VISIBLE:GONE);
            if(visibleSources().contains(key))renderLists();
        });
    }
    private int currentIndex(){for(int i=0;i<tracks.size();i++)if(tracks.get(i).id.equals(trackId))return i;return -1;}
    private void renderDeck(){
        int index=currentIndex();boolean available=index>=0;
        deck.setVisibility(available?VISIBLE:GONE);coverBox.setVisibility(VISIBLE);previous.setEnabled(tracks.size()>1);next.setEnabled(tracks.size()>1);start.setEnabled(available);MiuixSheet.playText(start,"开始连播",available?0xffffffff:0xff6b7280);
        sourceButton.setText(source.isEmpty()?"读取来源…":RecommendationFeed.name(source)+"  ›");
        count.setText(available?(index+1)+" / "+tracks.size()+" 首":"");count.setVisibility(available?VISIBLE:GONE);
        if(available){Library.Track track=tracks.get(index);trackTitle.setText(track.title);trackArtist.setText(track.artist);loadCover(activity,cover,track);
            nextPreview.setVisibility(INVISIBLE);prevPreview.setVisibility(INVISIBLE);nextPreview.setTranslationX(0);prevPreview.setTranslationX(0);coverBox.setTranslationX(0);
            if(tracks.size()>1){loadCover(activity,nextPreview,tracks.get((index+1)%tracks.size()));loadCover(activity,prevPreview,tracks.get((index-1+tracks.size())%tracks.size()));}
        }
    }
    private void swipe(){
        deck.setOnTouchListener(new OnTouchListener(){
            float x,y;boolean horizontal;
            @Override public boolean onTouch(View view,MotionEvent event){
                switch(event.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=event.getX();y=event.getY();horizontal=false;coverBox.animate().cancel();nextPreview.animate().cancel();prevPreview.animate().cancel();coverBox.setTranslationX(0);nextPreview.setVisibility(INVISIBLE);prevPreview.setVisibility(INVISIBLE);break;
                    case MotionEvent.ACTION_MOVE:{
                        float dx=event.getX()-x,dy=event.getY()-y;
                        if(!horizontal&&Math.abs(dx)>dp(10)&&Math.abs(dx)>Math.abs(dy)*1.3f){
                            horizontal=true;view.getParent().requestDisallowInterceptTouchEvent(true);
                        }
                        if(horizontal){
                            int width=deck.getWidth();
                            if(dx<0){nextPreview.setVisibility(VISIBLE);prevPreview.setVisibility(INVISIBLE);nextPreview.setTranslationX(width+dx);}
                            else{prevPreview.setVisibility(VISIBLE);nextPreview.setVisibility(INVISIBLE);prevPreview.setTranslationX(-width+dx);}
                            coverBox.setTranslationX(dx);
                        }
                        break;
                    }
                    case MotionEvent.ACTION_UP:{
                        float dx=event.getX()-x;view.getParent().requestDisallowInterceptTouchEvent(false);
                        int width=deck.getWidth();boolean commit=horizontal&&Math.abs(dx)>=Math.min(dp(82),width*.24f);
                        View preview=dx<0?nextPreview:prevPreview;float off=dx<0?width:-width;
                        if(commit){
                            coverBox.animate().translationX(dx<0?-width:width).setDuration(190).start();
                            preview.animate().translationX(0).setDuration(190).withEndAction(()->{step(dx<0?1:-1);coverBox.setTranslationX(0);nextPreview.setTranslationX(0);prevPreview.setTranslationX(0);nextPreview.setVisibility(INVISIBLE);prevPreview.setVisibility(INVISIBLE);}).start();
                        }else{
                            coverBox.animate().translationX(0).setDuration(180).start();
                            preview.animate().translationX(off).setDuration(180).withEndAction(()->{preview.setVisibility(INVISIBLE);preview.setTranslationX(0);}).start();
                        }
                        break;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        view.getParent().requestDisallowInterceptTouchEvent(false);coverBox.animate().translationX(0).setDuration(180).start();nextPreview.setVisibility(INVISIBLE);prevPreview.setVisibility(INVISIBLE);break;
                    default:break;
                }
                return true;
            }
        });
    }
    private void step(int delta){
        if(tracks.size()<2)return;int i=Math.max(0,currentIndex());trackId=tracks.get(Math.floorMod(i+delta,tracks.size())).id;
        if(follow)playSelected();else renderDeck();
    }
    private void playSelected(){if(currentIndex()<0)return;play.start(tracks,trackId,"随心听 · "+RecommendationFeed.name(source));renderDeck();}
    void playback(JSONObject frame){
        follow=false;
        if(source.isEmpty()||!frame.optBoolean("radio")||!"playing".equals(frame.optString("status"))||!("随心听 · "+RecommendationFeed.name(source)).equals(frame.optString("queueOrigin")))return;
        JSONArray queue=frame.optJSONArray("queue");if(queue==null||queue.length()!=tracks.size())return;
        for(int i=0;i<tracks.size();i++)if(!tracks.get(i).id.equals(queue.optString(i)))return;
        follow=true;String id=frame.optString("id");if(!id.equals(trackId)){trackId=id;renderDeck();}
    }

    private void changeFilter(String key){
        if(key.equals(filter))return;
        filter=key;roaming=null;roamStatus.setText("");renderRoam();mode.resume();loadLists(false);
    }
    private List<String> visibleSources(){return "all".equals(filter)?RecommendationFeed.PROVIDERS:Collections.singletonList(filter);}
    private void loadLists(boolean refresh){
        renderLists();
        List<String> targets="all".equals(filter)&&!refresh?Collections.singletonList("netease"):visibleSources();
        for(String key:targets)feeds.load(key,false,refresh,response->{if(getParent()!=null&&visibleSources().contains(key))renderLists();});
    }
    private void renderLists(){
        for(Map.Entry<String,Button> entry:filters.entrySet()){
            boolean selected=filter.equals(entry.getKey());entry.getValue().setSelected(selected);entry.getValue().setTextColor(selected?PRIMARY:TEXT);
            entry.getValue().setBackground(shape(selected?TINT:SURFACE,20));
        }
        boolean busy=false;List<String> problems=new ArrayList<>();List<CatalogSearch.Hit> data=new ArrayList<>();
        for(String key:visibleSources()){
            RecommendationFeed.State feed=feeds.current(key,false);busy|=feed.loading;
            if(!feed.error.isEmpty())problems.add(RecommendationFeed.name(key)+"："+feed.error);
            if(feed.reply!=null)data.addAll(RecommendationFeed.lists(feed.reply.result,key));
        }
        listStatus.setText(busy?"正在读取平台精选…":!problems.isEmpty()?(data.isEmpty()?"平台精选暂未读取：":"部分平台暂未更新：")+String.join("；",problems):data.isEmpty()?"暂无可浏览的精选歌单。":"");
        listStatus.setVisibility(listStatus.length()==0?GONE:VISIBLE);reloadLists.setEnabled(!busy);
        if(sameLists(data,shownLists))return;shownLists=data;lists.removeAllViews();
        for(int i=0;i<data.size();i+=2){
            LinearLayout row=row();row.setGravity(Gravity.TOP);
            weighted(row,playlistCard(data.get(i)),0);
            if(i+1<data.size())weighted(row,playlistCard(data.get(i+1)),12);else weighted(row,new View(activity),12);
            append(lists,row,i==0?0:16);
        }
    }
    private static boolean sameLists(List<CatalogSearch.Hit> a,List<CatalogSearch.Hit> b){
        if(a.size()!=b.size())return false;
        for(int i=0;i<a.size();i++)if(!a.get(i).key().equals(b.get(i).key())||!a.get(i).title.equals(b.get(i).title)||!a.get(i).artwork.equals(b.get(i).artwork))return false;
        return true;
    }
    private View playlistCard(CatalogSearch.Hit hit){
        LinearLayout card=column();ImageView art=new ImageView(activity);art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setBackground(shape(TINT,16));art.setClipToOutline(true);
        card.addView(art,new LayoutParams(-1,dp(120)));loadCover(activity,art,albumArt(hit));
        TextView title=text(hit.title,14,TEXT);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);append(card,title,8);append(card,text(RecommendationFeed.name(hit.platform),12,MUTED),4);
        card.setFocusable(true);card.setContentDescription(hit.title+" · "+RecommendationFeed.name(hit.platform));card.setOnClickListener(v->open.accept(hit));return card;
    }
    private void renderRoam(){
        boolean all="all".equals(filter);roam.setVisibility(all?VISIBLE:GONE);mode.setVisibility(all||"qishui".equals(filter)?VISIBLE:GONE);
        List<String> names=new ArrayList<>();for(String key:selectedSources)names.add(RecommendationFeed.name(key));roamSources.setText(String.join(" · ",names));
        roamStart.setEnabled(roaming==null&&!source.isEmpty());roamConfigure.setEnabled(roaming==null&&!source.isEmpty());boolean roamOn=roaming==null&&!source.isEmpty();roamStart.setEnabled(roamOn);roamConfigure.setEnabled(roamOn);MiuixSheet.playText(roamStart,roaming==null?"开始漫游":"读取中…",roamOn?0xffffffff:0xff6b7280);
    }
    private void chooseRoamSources(){
        LinearLayout fields=column();TextView intro=text("至少选择两个来源，不影响默认推荐。",13,MUTED);fields.addView(intro);
        Map<String,MiuixSwitch> options=new LinkedHashMap<>();
        for(String key:RecommendationFeed.PROVIDERS){
            LinearLayout row=row();row.setMinimumHeight(dp(52));row.setPadding(dp(14),0,dp(14),0);
            row.addView(text(RecommendationFeed.name(key),14,NativeBackupLayout.TEXT),new LayoutParams(0,-2,1));
            MiuixSwitch choice=new MiuixSwitch(activity);choice.setChecked(selectedSources.contains(key));row.addView(choice,new LayoutParams(dp(44),dp(44)));fields.addView(row);options.put(key,choice);
        }
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("配置漫游来源").setView(fields).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
        Button save=sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE);save.setOnClickListener(v->{
            List<String> keys=new ArrayList<>();for(String key:selectedSources)if(options.get(key).isChecked())keys.add(key);
            for(Map.Entry<String,MiuixSwitch> entry:options.entrySet())if(entry.getValue().isChecked()&&!keys.contains(entry.getKey()))keys.add(entry.getKey());
            if(keys.size()<2){intro.setText("请至少选择两个漫游来源。");return;}
            save.setEnabled(false);feeds.changeRoam(keys,()->{selectedSources=keys;sheet.dismiss();renderRoam();},error->{intro.setText(error);save.setEnabled(true);});
        });sheet.show();
    }
    private void startRoam(){startRoam(false);}
    private void startRoam(boolean openPage){
        if(roaming!=null||selectedSources.size()<2)return;
        Object token=roaming=new Object();List<String> requested=new ArrayList<>(selectedSources);
        Map<String,List<Library.Track>> completed=new LinkedHashMap<>();roamStatus.setText("正在读取所选来源…");renderRoam();
        for(String key:requested)feeds.load(key,false,false,feed->{
            if(feed.loading||roaming!=token||getParent()==null)return;
            completed.put(key,feed.tracks());if(completed.size()!=requested.size())return;
            roaming=null;List<List<Library.Track>> usable=new ArrayList<>();for(String each:requested)if(!completed.get(each).isEmpty())usable.add(completed.get(each));
            List<Library.Track> queue=RecommendationFeed.roam(usable);
            if(usable.size()<2||queue.size()<2)roamStatus.setText("暂时不足两个可用来源，当前播放不变。");
            else{roamTracks=queue;play.start(queue,queue.get(0).id,"聚合漫游");roamStatus.setText("已提交 "+usable.size()+" 个来源的 "+queue.size()+" 首曲目。");if(openPage&&openRoam!=null)openRoam.accept(queue);}
            renderRoam();renderLists();
        });
    }
    @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();if(roaming!=null){roaming=null;roamStatus.setText("");renderRoam();}}

    static Library.Track albumArt(CatalogSearch.Hit hit){return hit.artwork.isEmpty()?null:Library.networkTrack("collection",hit.artwork,hit.title,"",0).withArtwork(hit.artwork);}
    static void loadCover(Activity owner,ImageView image,Library.Track track){
        if(track==null){image.setTag(null);image.setImageDrawable(null);return;}
        String key=track.id+"|"+track.artwork;if(key.equals(image.getTag()))return;
        image.setTag(key);image.setImageDrawable(null);
        COVERS.execute(()->{Bitmap bitmap=ArtworkCache.get(owner).thumbnail(track);image.post(()->{if(key.equals(image.getTag())&&bitmap!=null&&!owner.isDestroyed())image.setImageBitmap(bitmap);});});
    }
    private void symbol(Button button,int res,String hint){
        button.setContentDescription(hint);android.graphics.drawable.Drawable icon=getContext().getDrawable(res).mutate();icon.setTint(TEXT);icon.setBounds(0,0,dp(18),dp(18));button.setCompoundDrawables(icon,null,null,null);button.setGravity(Gravity.CENTER);button.setPadding(dp(13),0,dp(13),0);
    }
    private int dp(int n){return MiuixSheet.dp(this,n);}
    private void weighted(LinearLayout row,View view,int gap){LayoutParams p=new LayoutParams(0,-2,1);p.setMarginStart(dp(gap));row.addView(view,p);}
    private void append(LinearLayout p,View v,int gap){LayoutParams lp=new LayoutParams(-1,-2);lp.topMargin=dp(gap);p.addView(v,lp);}
    private LinearLayout row(){LinearLayout out=new LinearLayout(activity);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private LinearLayout column(){LinearLayout out=new LinearLayout(activity);out.setOrientation(VERTICAL);return out;}
    private TextView text(String content,int size,int color){TextView out=new TextView(activity);out.setText(content);out.setTextSize(size);out.setTextColor(color);out.setIncludeFontPadding(false);return out;}
    private TextView title(String content,int size){TextView out=text(content,size,TEXT);out.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));out.setAccessibilityHeading(true);return out;}
    private GradientDrawable shape(int color,int corner){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(corner));return bg;}
    private Button button(String name,boolean main,Runnable run){Button out=new Button(activity);MiuixSheet.styleButton(out,main);out.setText(name);out.setOnClickListener(v->run.run());return out;}
    private FrameLayout iconButton(int res,String name,Runnable run){FrameLayout out=new FrameLayout(activity);ImageView icon=new ImageView(activity);icon.setImageResource(res);icon.setImageTintList(ColorStateList.valueOf(TEXT));out.addView(icon,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));out.setBackground(shape(NativeBackupLayout.ALT,22));out.setContentDescription(name);out.setFocusable(true);out.setOnClickListener(v->run.run());return out;}
}
