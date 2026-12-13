package app.tingyu.music;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.content.ClipData;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Shared, recycled song rows for the native collection pages. */
final class NativePlaylistPage extends LinearLayout {
    interface Actions {void run(NativePlaylistPage page,String action,List<String> ids);}
    private static final int BG=NativeBackupLayout.BG,SURFACE=NativeBackupLayout.SURFACE,TEXT=NativeBackupLayout.TEXT;
    private static final int MUTED=NativeBackupLayout.MUTED,PRIMARY=NativeBackupLayout.PRIMARY,TINT=0xffdbe8ff;
    private static final int CHROME=132;
    private static final String[] SORT={"歌单顺序","按歌名","按歌手","歌单倒序"};
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    final String key;
    private final boolean browsing,temporary;
    private final ImageView heroCover;
    private final TextView noteView,sourceLabel;
    private final FrameLayout sourceAction;
    private Button importList,feedMore;
    private String artKey="";
    private boolean refreshing;
    private final Activity activity;
    private final Actions actions;
    private final TextView label,title,summary,count,message,hint;
    private final EditText search;
    private final ListView list;
    private final Button play,restore;
    private final View select,all,sort;
    private final View add,like,remove;
    private View jumpCurrent;
    private final Handler jumpHandler=new Handler(Looper.getMainLooper());
    private final Runnable hideJump=new Runnable(){public void run(){if(jumpCurrent==null)return;if(System.currentTimeMillis()-lastScrollAt>=3000)jumpCurrent.setVisibility(GONE);else jumpHandler.postDelayed(this,500);}};
    private long lastScrollAt;
    private boolean jumpShown;
    private int scrollState=android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE;
    private String currentId="";
    private String dropId="";
    private boolean dropAfter;
    private final boolean playPrimary;
    private final String playLabel;
    private final LinearLayout batch;
    private final BaseAdapter adapter;
    private List<Library.Track> source=Collections.emptyList(),ordered=Collections.emptyList(),shown=Collections.emptyList();
    private List<String> manual=Collections.emptyList();
    private final Set<String> selected=new HashSet<>();
    private boolean searching,selecting,loaded,draggable;
    private String error="",query="",stamp="";
    private int sortMode;

    NativePlaylistPage(Activity context,NativePageHost host,String key,String kindLabel,String name,String subtitle,Actions actions){
        super(context);activity=context;this.key=key;this.actions=actions;boolean daily="daily".equals(key),qishui="qishui-feed".equals(key);temporary="script-browse".equals(key);browsing=daily||qishui||temporary||"browse".equals(key)||"account-browse".equals(key)||"roam".equals(key);
        setOrientation(VERTICAL);setBackgroundColor(BG);setFocusableInTouchMode(true);
        LinearLayout top=row();top.setPadding(dp(12),0,dp(12),0);
        FrameLayout back=iconButton(R.drawable.ic_chevron,"返回",host::nativeBack);back.getChildAt(0).setRotation(180);
        top.addView(back,new LayoutParams(dp(44),dp(44)));
        label=text(kindLabel,16,TEXT,true);label.setGravity(Gravity.CENTER);top.addView(label,new LayoutParams(0,MATCH_PARENT,1));
        search=new EditText(context);search.setSingleLine(true);search.setTextSize(14);search.setHint("搜索歌名、歌手");search.setContentDescription("在歌单中搜索");
        search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});search.setPadding(dp(12),0,dp(12),0);search.setBackground(bg(SURFACE,18));search.setVisibility(GONE);
        top.addView(search,new LayoutParams(0,dp(44),1));
        top.addView(iconButton(R.drawable.ic_search,"搜索或取消搜索",()->toggleSearch(!searching)),new LayoutParams(dp(44),dp(44)));
        if(daily){sourceAction=iconButton(R.drawable.ic_settings,"选择每日推荐来源",()->action("recommendation-source"));sourceAction.setEnabled(false);top.addView(sourceAction,new LayoutParams(dp(44),dp(44)));}
        else sourceAction=null;
        addView(top,new LayoutParams(MATCH_PARENT,dp(56)));
        list=new ListView(context);list.setDivider(null);list.setVerticalScrollBarEnabled(false);list.setClipToPadding(false);
        list.setPadding(dp(20),0,dp(20),dp(CHROME+16));list.setItemsCanFocus(true);
        LinearLayout header=column();
        LinearLayout hero=row();hero.setPadding(0,dp(8),0,0);
        FrameLayout art=new FrameLayout(context);art.setBackground(bg(TINT,20));
        int drawable="likes".equals(key)?R.drawable.ic_heart:"downloads".equals(key)?R.drawable.ic_download:R.drawable.ic_music;
        art.addView(icon(drawable,PRIMARY),new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));
        boolean artist=browsing&&"歌手".equals(kindLabel);
        if(artist){hero.setBackground(bg(SURFACE,20));hero.setPadding(dp(16),dp(16),dp(16),dp(16));art.setBackground(bg(TINT,36));}
        art.setClipToOutline(true);heroCover=new ImageView(context);heroCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.addView(heroCover,new FrameLayout.LayoutParams(-1,-1));
        int artSize=artist?72:daily?104:132;hero.addView(art,new LayoutParams(dp(artSize),dp(artSize)));
        LinearLayout meta=column();sourceLabel=text(subtitle,12,MUTED,false);meta.addView(sourceLabel);title=text(name,24,TEXT,true);title.setAccessibilityHeading(true);title.setMaxLines(3);title.setEllipsize(TextUtils.TruncateAt.END);put(meta,title,8);
        summary=text("",12,MUTED,false);put(meta,summary,8);
        LayoutParams mp=new LayoutParams(0,WRAP_CONTENT,1);mp.setMarginStart(dp(16));hero.addView(meta,mp);header.addView(hero);
        LinearLayout controls=row();
        if("local".equals(key))controls.addView(button("扫描本机音乐",true,()->action("scan")),new LayoutParams(0,WRAP_CONTENT,1.35f));
        playPrimary=!"local".equals(key);playLabel=artist?"播放全部作品":"播放全部";play=button(playLabel,playPrimary,()->{if(!ordered.isEmpty())action("play",playQueue(ordered.get(0).id));});MiuixSheet.playText(play,playLabel,playPrimary?0xffffffff:PRIMARY);
        appendButton(controls,play,1);
        if(browsing&&!daily&&!temporary){importList=button("导入列表",false,()->action("browse-import",PlaylistOrder.ids(ordered)));appendButton(controls,importList,1);}
        put(header,controls,20);
        if(qishui){feedMore=button("再听一批",false,()->action("feed-more"));feedMore.setEnabled(false);put(header,feedMore,8);}
        noteView=text("",13,MUTED,false);noteView.setVisibility(GONE);put(header,noteView,8);
        if("local".equals(key)){
            LinearLayout local=row();local.addView(small("手动导入",()->action("pick")));restore=small("恢复隐藏歌曲",()->action("restore-hidden"));restore.setVisibility(GONE);local.addView(restore);put(header,local,4);
        }else restore=null;
        LinearLayout tools=row(),section=column();section.addView(text(artist?"代表作品":daily?"推荐曲目":"歌曲",16,TEXT,true));
        count=text("",12,MUTED,false);section.addView(count);tools.addView(section,new LayoutParams(0,WRAP_CONTENT,1));
        sort=toolButton(R.drawable.ic_order,"排序",this::sortMenu);tools.addView(sort);all=toolButton(R.drawable.ic_check_white,"全选",this::toggleAll);tools.addView(all);
        select=toolButton(R.drawable.ic_edit,"多选",()->setSelecting(!selecting));tools.addView(select);put(header,tools,16);
        hint=text("长按歌曲上下拖动排序，轻点仍可勾选。",12,MUTED,false);put(header,hint,4);
        message=text("正在读取曲目…",14,MUTED,false);message.setGravity(Gravity.CENTER);message.setPadding(dp(12),dp(28),dp(12),dp(28));
        message.setBackground(bg(SURFACE,20));message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);put(header,message,12);
        list.addHeaderView(header,null,false);
        adapter=new BaseAdapter(){
            public int getCount(){return shown.size();}
            public Object getItem(int position){return shown.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View convert,ViewGroup parent){
                TrackRow row=convert instanceof TrackRow?(TrackRow)convert:new TrackRow();
                row.bind(shown.get(position),position==0,position==shown.size()-1);return row;
            }
        };
        list.setAdapter(adapter);list.setOnDragListener(this::drop);
        listenForRefresh();
        batch=row();batch.setPadding(dp(8),dp(6),dp(8),dp(6));batch.setBackground(bg(SURFACE,22));batch.setElevation(dp(8));
        add=batchAction("加入歌单",R.drawable.ic_plus,()->action("add",chosen()));batch.addView(add,new LayoutParams(0,dp(56),1));
        like=batchAction("加入喜欢",R.drawable.ic_heart,()->action("like",chosen()));if(!"likes".equals(key))batch.addView(like,new LayoutParams(0,dp(56),1));
        boolean removable=!browsing&&!key.matches("daily|recent");
        remove=new BatchAction(removable?"likes".equals(key)?"取消喜欢":"移出歌单":"下载",removable?R.drawable.ic_trash:R.drawable.ic_download,removable,()->action(removable?"remove":"download",chosen()));batch.addView(remove,new LayoutParams(0,dp(56),1));
        FrameLayout content=new FrameLayout(activity);content.addView(list,new FrameLayout.LayoutParams(MATCH_PARENT,MATCH_PARENT));
        FrameLayout.LayoutParams batchParams=new FrameLayout.LayoutParams(MATCH_PARENT,WRAP_CONTENT,Gravity.BOTTOM);batchParams.setMargins(dp(12),dp(6),dp(12),dp(40));content.addView(batch,batchParams);
        jumpCurrent=iconButton(R.drawable.ic_current,"回到当前播放",this::jumpToCurrent);jumpCurrent.setBackground(bg(TINT,24));FrameLayout.LayoutParams jp=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.BOTTOM|Gravity.END);jp.setMargins(dp(12),0,dp(12),dp(150));content.addView(jumpCurrent,jp);jumpCurrent.setVisibility(GONE);
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener(){
            public void onScrollStateChanged(android.widget.AbsListView view,int state){scrollState=state;jumpHandler.removeCallbacks(hideJump);if(state==android.widget.AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL||state==android.widget.AbsListView.OnScrollListener.SCROLL_STATE_FLING)jumpShown=false;if(state==android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE)jumpHandler.postDelayed(hideJump,500);}
            public void onScroll(android.widget.AbsListView view,int first,int visible,int total){int at=PlaylistOrder.ids(shown).indexOf(currentId);if(scrollState!=android.widget.AbsListView.OnScrollListener.SCROLL_STATE_IDLE&&!jumpShown&&at>=0&&!selecting&&(at<first||at>=first+visible)){jumpShown=true;lastScrollAt=System.currentTimeMillis();jumpCurrent.setVisibility(VISIBLE);jumpHandler.removeCallbacks(hideJump);jumpHandler.postDelayed(hideJump,500);}}
        });
        addView(content,new LayoutParams(MATCH_PARENT,0,1));
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int n,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int n){query=PlaylistOrder.fold(s.toString());render();}
            public void afterTextChanged(Editable s){}
        });
        render();requestFocus();
    }

    void bind(String name,List<Library.Track> tracks,List<String> order,boolean hasHidden,String state){
        title.setText(name);source=tracks;manual=order;stamp=state;error="";loaded=true;
        if(restore!=null)restore.setVisibility(hasHidden?VISIBLE:GONE);
        render();
    }
    void failed(String why){error=why;refreshing=false;if(!browsing)loaded=false;render();}
    void loading(){refreshing=true;error="";render();}
    boolean refreshing(){return refreshing;}
    void enableRecommendationSource(boolean enabled){if(sourceAction!=null)sourceAction.setEnabled(enabled);}
    View recommendationSourceAnchor(){return sourceAction;}
    void resetRecommendation(String sourceName){clearRecommendation("每日推荐",sourceName);loading();}
    void clearRecommendation(String name,String sourceName){
        sourceLabel.setText(sourceName);title.setText(name);source=Collections.emptyList();selected.clear();loaded=false;refreshing=false;error="";
        artKey="";heroCover.setImageDrawable(null);noteView.setText("");noteView.setVisibility(GONE);render();
    }
    void setFeedMore(String label,boolean enabled){if(feedMore!=null){feedMore.setText(label);feedMore.setEnabled(enabled);}}
    void bindBrowse(String name,List<Library.Track> songs,String artwork,String note){
        refreshing=false;bind(name,songs,Collections.emptyList(),false,"");
        noteView.setText(note);noteView.setVisibility(note.isEmpty()?GONE:VISIBLE);
        if(artwork.isEmpty()||artKey.equals(artwork))return;artKey=artwork;heroCover.setImageDrawable(null);
        Library.Track art=Library.networkTrack("collection",artwork,name,"",0).withArtwork(artwork);
        COVERS.execute(()->{Bitmap bitmap=ArtworkCache.get(activity).thumbnail(art);heroCover.post(()->{if(artwork.equals(artKey)&&bitmap!=null)heroCover.setImageBitmap(bitmap);});});
    }
    List<Library.Track> tracksFor(List<String> ids){
        java.util.Map<String,Library.Track> byId=new java.util.HashMap<>();for(Library.Track track:source)byId.put(track.id,track);
        List<Library.Track> answer=new ArrayList<>();for(String id:ids){Library.Track track=byId.get(id);if(track!=null)answer.add(track);}return answer;
    }
    private void listenForRefresh(){
        list.setOnTouchListener(new OnTouchListener(){
            float start;boolean atTop;
            public boolean onTouch(View v,android.view.MotionEvent event){
                if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){start=event.getY();atTop=!list.canScrollVertically(-1);jumpShown=false;jumpHandler.removeCallbacks(hideJump);}
                else if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP&&atTop&&!selecting&&!refreshing&&event.getY()-start>dp(88))action("reload");
                return false;
            }
        });
    }
    String title(){return title.getText().toString();}
    String stamp(){return stamp;}
    boolean back(){if(selecting){setSelecting(false);return true;}if(searching){toggleSearch(false);return true;}return false;}
    void finishSelection(){if(selecting)setSelecting(false);}

    private void render(){
        ordered=PlaylistOrder.sorted(source,manual,sortMode);
        List<Library.Track> hits=new ArrayList<>();for(Library.Track t:ordered)if(PlaylistOrder.matches(t.title,t.artist,query))hits.add(t);
        shown=hits;selected.retainAll(PlaylistOrder.ids(shown));draggable=!browsing&&selecting&&sortMode==0&&query.isEmpty();
        summary.setText(loaded?source.size()+" 首歌曲":"");
        String copy=!error.isEmpty()?error+" · 点此重试":!loaded||refreshing?"正在读取曲目…":!query.isEmpty()?"没有找到歌曲，换个歌名或歌手试试。":"歌单还是空的";
        message.setText(copy);message.setVisibility(shown.isEmpty()||!error.isEmpty()||refreshing?VISIBLE:GONE);
        message.setOnClickListener(!error.isEmpty()?v->action("reload"):null);
        sort.setVisibility(browsing?GONE:VISIBLE);sort.setEnabled(!browsing&&source.size()>1);sort.setContentDescription("排序："+SORT[sortMode]);boolean canPlay=loaded&&!ordered.isEmpty();play.setEnabled(canPlay);play.setAlpha(1f);if(canPlay){MiuixSheet.styleButton(play,playPrimary);MiuixSheet.playText(play,playLabel,playPrimary?0xffffffff:PRIMARY);}else{play.setTextColor(0xff6b7280);play.setBackground(bg(0xffe6e8ec,22));MiuixSheet.playText(play,playLabel,0xff6b7280);}
        if(importList!=null)importList.setEnabled(loaded&&!ordered.isEmpty());
        select.setVisibility(temporary||selecting?GONE:VISIBLE);select.setEnabled(!temporary&&!shown.isEmpty());select.setContentDescription("多选");
        refreshJump();
        all.setVisibility(selecting?VISIBLE:GONE);hint.setVisibility(!browsing&&selecting&&source.size()>1?VISIBLE:GONE);
        hint.setText(draggable?"长按歌曲上下拖动排序，轻点仍可勾选。":"切回完整歌单顺序后可长按拖动。");
        batch.setVisibility(selecting?VISIBLE:GONE);list.setPadding(dp(20),0,dp(20),dp(selecting?96:CHROME+16));
        updateCount();adapter.notifyDataSetChanged();
    }
    private void updateCount(){
        int n=selected.size();count.setText(selecting?"已选 "+n+" 首":query.isEmpty()?shown.size()+" 首":shown.size()+" 条结果");
        all.setEnabled(!shown.isEmpty());all.setContentDescription(n>0&&n==shown.size()?"取消全选":"全选");
        for(View action:new View[]{add,like,remove})if(action instanceof BatchAction)((BatchAction)action).setActionEnabled(n>0);
    }
    private List<String> chosen(){List<String> ids=new ArrayList<>();for(Library.Track track:shown)if(selected.contains(track.id))ids.add(track.id);return ids;}
    private void toggleAll(){boolean on=selected.size()!=shown.size();selected.clear();if(on)selected.addAll(PlaylistOrder.ids(shown));updateCount();adapter.notifyDataSetChanged();}
    private void setSelecting(boolean on){selecting=on;selected.clear();render();action(on?"selection-on":"selection-off");}
    private List<String> playQueue(String first){return PlaylistOrder.queueRequest(PlaylistOrder.ids(ordered),first);}
    private void sortMenu(){
        LinearLayout choices=column();
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("歌曲排序").setView(choices).setNegativeButton("取消",null).create();
        for(int i=0;i<SORT.length;i++){
            final int next=i;boolean on=i==sortMode;
            LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(50));row.setPadding(dp(14),0,dp(14),0);
            GradientDrawable bg=new GradientDrawable();bg.setColor(on?0xffdbe8ff:SURFACE);bg.setCornerRadius(dp(14));row.setBackground(bg);
            TextView label=text(SORT[i],15,on?PRIMARY:TEXT,on);row.addView(label,new LayoutParams(0,WRAP_CONTENT,1));
            ImageView check=icon(R.drawable.ic_check_white,PRIMARY);check.setVisibility(on?VISIBLE:INVISIBLE);row.addView(check,new LayoutParams(dp(18),dp(18)));
            row.setContentDescription(SORT[i]);row.setOnClickListener(v->{sheet.dismiss();sortMode=next;render();});
            LayoutParams rp=new LayoutParams(MATCH_PARENT,WRAP_CONTENT);rp.bottomMargin=dp(4);choices.addView(row,rp);
        }
        sheet.show();
    }
    private void toggleSearch(boolean on){
        searching=on;search.setVisibility(on?VISIBLE:GONE);label.setVisibility(on?GONE:VISIBLE);
        InputMethodManager keyboard=(InputMethodManager)getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if(on){search.requestFocus();search.post(()->{if(search.hasFocus()&&keyboard!=null)keyboard.showSoftInput(search,InputMethodManager.SHOW_IMPLICIT);});}
        else{if(keyboard!=null)keyboard.hideSoftInputFromWindow(search.getWindowToken(),0);search.setText("");requestFocus();}
    }
    private boolean drop(View target,DragEvent event){
        if(!(event.getLocalState() instanceof TrackRow)||!draggable)return false;
        TrackRow from=(TrackRow)event.getLocalState();
        switch(event.getAction()){
            case DragEvent.ACTION_DRAG_STARTED:return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                int pos=list.pointToPosition((int)event.getX(),(int)event.getY())-list.getHeaderViewsCount();
                dropId=pos>=0&&pos<shown.size()?shown.get(pos).id:"";dropAfter=pos>=0&&pos>PlaylistOrder.ids(shown).indexOf(from.dragged);repaintDrop();
                int y=(int)event.getY();if(y<dp(40)&&list.canScrollVertically(-1))list.smoothScrollBy(-dp(56),80);
                else if(y>list.getHeight()-dp(40)&&list.canScrollVertically(1))list.smoothScrollBy(dp(56),80);return true;
            case DragEvent.ACTION_DROP:
                int to=list.pointToPosition((int)event.getX(),(int)event.getY())-list.getHeaderViewsCount();
                List<String> ids=PlaylistOrder.ids(shown);String targetId=dropId;dropId="";repaintDrop();
                List<String> moved=PlaylistOrder.move(ids,ids.indexOf(from.dragged),ids.indexOf(targetId));
                if(moved!=ids)action("order",moved);return moved!=ids;
            case DragEvent.ACTION_DRAG_ENDED:dropId="";repaintDrop();return true;
            default:return true;
        }
    }
    private void repaintDrop(){for(int i=0;i<list.getChildCount();i++)if(list.getChildAt(i) instanceof TrackRow)((TrackRow)list.getChildAt(i)).paintDrop();}
    private String currentTrackId(){try{String raw=PlaybackService.stateText();return raw==null?"":new org.json.JSONObject(raw).optString("id");}catch(Exception ignored){return "";}}
    void playbackChanged(){refreshJump();if(adapter!=null)adapter.notifyDataSetChanged();}
    private void refreshJump(){if(jumpCurrent==null)return;String next=currentTrackId();if(!next.equals(currentId)){jumpHandler.removeCallbacks(hideJump);lastScrollAt=0;jumpShown=false;currentId=next;jumpCurrent.setVisibility(GONE);}jumpCurrent.setEnabled(!currentId.isEmpty());}
    private void jumpToCurrent(){jumpHandler.removeCallbacks(hideJump);String id=currentTrackId();int at=PlaylistOrder.ids(shown).indexOf(id);if(at>=0)list.setSelectionFromTop(at+list.getHeaderViewsCount(),Math.max(0,list.getHeight()/2-dp(36)));if(jumpCurrent!=null)jumpCurrent.setVisibility(GONE);}
    private void action(String name){action(name,Collections.emptyList());}
    private void action(String name,List<String> ids){actions.run(this,name,ids);}
    private final class TrackRow extends LinearLayout {
        final ImageView image;
        final TextView letter,name,artist;
        final CheckBox check;
        final FrameLayout more;
        final ImageView playingBadge;
        boolean dropMark;
        Library.Track track;
        String dragged="";
        TrackRow(){
            super(NativePlaylistPage.this.getContext());setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(12),0,dp(4),0);setMinimumHeight(dp(72));
            FrameLayout art=new FrameLayout(getContext());art.setBackground(bg(TINT,12));art.setClipToOutline(true);
            letter=text("",16,PRIMARY,true);letter.setGravity(Gravity.CENTER);art.addView(letter,new FrameLayout.LayoutParams(-1,-1));
            image=new ImageView(getContext());image.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(image,new FrameLayout.LayoutParams(-1,-1));
            playingBadge=new ImageView(getContext());playingBadge.setImageResource(R.drawable.ic_equalizer);playingBadge.setColorFilter(0xffffffff);playingBadge.setBackgroundColor(0x99000000);playingBadge.setScaleType(ImageView.ScaleType.CENTER);art.addView(playingBadge,new FrameLayout.LayoutParams(-1,-1));addView(art,new LayoutParams(dp(48),dp(48)));
            LinearLayout copy=column();name=text("",16,TEXT,false);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
            artist=text("",12,MUTED,false);artist.setSingleLine(true);artist.setEllipsize(TextUtils.TruncateAt.END);put(copy,artist,4);
            LayoutParams p=new LayoutParams(0,WRAP_CONTENT,1);p.setMarginStart(dp(12));addView(copy,p);
            more=iconButton(R.drawable.ic_more,"歌曲操作",()->action("more",Collections.singletonList(track.id)));addView(more,new LayoutParams(dp(44),dp(44)));
            check=new CheckBox(getContext());check.setButtonDrawable(R.drawable.check_circle);check.setButtonTintList(null);check.setGravity(Gravity.CENTER);check.setPadding(0,0,0,0);check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
            check.setOnClickListener(v->toggle());addView(check,new LayoutParams(dp(44),dp(48)));
            setFocusable(true);setOnClickListener(v->{if(selecting)toggle();else action("play-open",playQueue(track.id));});
            setOnLongClickListener(v->{
                if(!draggable||track==null)return false;
                dragged=track.id;return startDragAndDrop(ClipData.newPlainText("", ""),new DragShadowBuilder(this),this,0);
            });
        }
        void bind(Library.Track song,boolean first,boolean last){
            setBackground(bgEdges(selected.contains(song.id)?TINT:SURFACE,first,last));
            check.setVisibility(selecting?VISIBLE:GONE);check.setChecked(selected.contains(song.id));check.setContentDescription("选中 "+song.title);
            more.setVisibility(temporary||selecting?GONE:VISIBLE);more.setContentDescription(song.title+"的歌曲操作");
            name.setText(song.title);artist.setText(song.artist);boolean current=song.id.equals(currentId);name.setTextColor(current?PRIMARY:TEXT);playingBadge.setVisibility(current?VISIBLE:GONE);
            if(track==song)return;
            track=song;image.setImageDrawable(null);letter.setText(song.title.isEmpty()?"♪":song.title.substring(0,song.title.offsetByCodePoints(0,1)));paintDrop();
            COVERS.execute(()->{Bitmap bitmap=ArtworkCache.get(getContext()).thumbnail(song);post(()->{if(track==song&&bitmap!=null)image.setImageBitmap(bitmap);});});
        }
        void toggle(){if(!selected.add(track.id))selected.remove(track.id);check.setChecked(selected.contains(track.id));updateCount();adapter.notifyDataSetChanged();}
        void paintDrop(){boolean on=track!=null&&track.id.equals(dropId);if(on!=dropMark){dropMark=on;invalidate();}}
        @Override protected void dispatchDraw(android.graphics.Canvas canvas){super.dispatchDraw(canvas);if(dropMark){android.graphics.Paint paint=new android.graphics.Paint();paint.setColor(PRIMARY);int y=dropAfter?getHeight()-dp(3):0;canvas.drawRect(0,y,getWidth(),y+dp(3),paint);}}
    }
    private int dp(int n){return MiuixSheet.dp(this,n);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(getContext());v.setOrientation(VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(getContext());v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private void put(LinearLayout p,View v,int gap){LayoutParams lp=new LayoutParams(MATCH_PARENT,WRAP_CONTENT);lp.topMargin=dp(gap);p.addView(v,lp);}
    private void appendButton(LinearLayout p,Button b,float weight){LayoutParams lp=new LayoutParams(0,WRAP_CONTENT,weight);if(p.getChildCount()>0)lp.setMarginStart(dp(8));p.addView(b,lp);}
    private TextView text(String label,int size,int color,boolean medium){TextView v=new TextView(getContext());v.setText(label);v.setTextSize(size);v.setTextColor(color);v.setIncludeFontPadding(false);if(medium)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;}
    private GradientDrawable bgEdges(int color,boolean first,boolean last){
        GradientDrawable d=new GradientDrawable();d.setColor(color);float r=dp(12);
        d.setCornerRadii(new float[]{first?r:0,first?r:0,first?r:0,first?r:0,last?r:0,last?r:0,last?r:0,last?r:0});return d;
    }
    private GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private final class BatchAction extends LinearLayout {
        final ImageView icon;
        final TextView label;
        final int drawable;
        final boolean destructive;
        BatchAction(String text,int drawable,boolean destructive,Runnable call){
            super(activity);setOrientation(VERTICAL);setGravity(Gravity.CENTER);setMinimumHeight(dp(56));setFocusable(true);
            this.drawable=drawable;this.destructive=destructive;
            icon=new ImageView(activity);icon.setImageResource(drawable);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);addView(icon,new LayoutParams(dp(22),dp(22)));
            label=text(text,12,MUTED,false);LayoutParams np=new LayoutParams(-2,-2);np.topMargin=dp(4);addView(label,np);
            setOnClickListener(v->call.run());setActionEnabled(false);
        }
        void setActionEnabled(boolean enabled){
            setEnabled(enabled);setAlpha(1f);
            int tint=enabled?(destructive?0xffaa2638:PRIMARY):MUTED;
            icon.setColorFilter(tint);label.setTextColor(tint);
        }
    }
    private View batchAction(String label,int drawable,Runnable call){return new BatchAction(label,drawable,false,call);}
    private Button button(String name,boolean primary,Runnable call){Button b=new Button(getContext());b.setText(name);MiuixSheet.styleButton(b,primary);b.setOnClickListener(v->call.run());return b;}
    private View toolButton(int drawable,String description,Runnable call){
        FrameLayout box=new FrameLayout(activity);ImageView icon=icon(drawable,TEXT);box.addView(icon,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));box.setContentDescription(description);box.setFocusable(true);box.setOnClickListener(v->call.run());
        LayoutParams p=new LayoutParams(dp(40),dp(40));p.setMarginStart(dp(4));box.setLayoutParams(p);return box;
    }
    private Button small(String name,Runnable call){Button b=button(name,false,call);b.setTextSize(13);b.setBackgroundColor(ColorStateList.valueOf(BG).getDefaultColor());b.setPadding(dp(8),0,dp(8),0);return b;}
    private ImageView icon(int drawable,int tint){ImageView v=new ImageView(getContext());v.setImageResource(drawable);v.setColorFilter(tint);v.setScaleType(ImageView.ScaleType.FIT_CENTER);return v;}
    private FrameLayout iconButton(int drawable,String name,Runnable call){FrameLayout v=new FrameLayout(getContext());v.addView(icon(drawable,TEXT),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));v.setContentDescription(name);v.setFocusable(true);v.setOnClickListener(w->call.run());return v;}
}
