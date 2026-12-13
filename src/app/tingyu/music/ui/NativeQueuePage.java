package app.tingyu.music;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Function;
import org.json.JSONObject;

/** Bottom sheet shared by the mini and full players; never replaces the underlying route. */
final class NativeQueuePage extends Dialog {
    interface Edit {boolean apply(PlaybackQueue.Frame expected,String op,List<String> ids,String target);}
    interface Batch {void apply(String op,List<Library.Track> rows,Consumer<String> done);}
    private static final int WHITE=0xffffffff,TEXT=0xff19202b,MUTED=0xff596575,PRIMARY=0xff075ed6,TINT=0xffeaf0fd,LINE=0xffeef0f4;
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    private final Activity activity;
    private final Function<String,Library.Track> lookup;
    private final Edit edit;
    private final Batch batch;
    private final Runnable library;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ListView list;
    private final FrameLayout body;
    private final LinearLayout batchBar,feedbackBar,empty;
    private final TextView count,origin,hint,feedback;
    private final View like,add,download,removeSelected;
    private final Button undoRemove;
    private final View jump;
    private final ImageButton more;
    private final Handler jumpHandler=new Handler(Looper.getMainLooper());
    private final Runnable hideJump=new Runnable(){public void run(){if(jump==null)return;if(System.currentTimeMillis()-lastScrollAt>=3000){jump.setVisibility(View.GONE);jumpShown=false;}else jumpHandler.postDelayed(this,500);}};
    private long lastScrollAt;
    private boolean jumpShown;
    private final BaseAdapter adapter;
    private final Set<String> marked=new LinkedHashSet<>();
    private PlaybackQueue.Frame frame=PlaybackQueue.Frame.from(new JSONObject()),undoFrame;
    private List<String> visible=Collections.emptyList(),undoOrder;
    private String reveal="",message="";
    private boolean selecting,busy,disposed;
    private Pending removal;
    private Drag drag;
    private int dragY,edge;
    private final Runnable dragScroll=new Runnable(){@Override public void run(){
        if(drag==null||edge==0)return;list.scrollListBy(dp(11)*edge);dragTarget(dragY);handler.postDelayed(this,28);
    }};
    private final class Pending {
        final PlaybackQueue.Frame before=frame;
        final List<String> ids;
        final Runnable expire=()->finishRemoval(this);
        Pending(List<String> ids){this.ids=new ArrayList<>(ids);}
    }
    private static final class Drag {
        final PlaybackQueue.Frame before;
        final String id;
        String target="";boolean after;
        Drag(PlaybackQueue.Frame before,String id){this.before=before;this.id=id;}
    }

    NativeQueuePage(Activity activity,Function<String,Library.Track> lookup,Edit edit,Batch batch,Runnable library){
        super(activity,android.R.style.Theme_Material_Light_NoActionBar);
        this.activity=activity;this.lookup=lookup;this.edit=edit;this.batch=batch;this.library=library;
        getWindow().setBackgroundDrawable(new ColorDrawable(0));getWindow().setGravity(Gravity.BOTTOM);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);getWindow().setDimAmount(.36f);setCanceledOnTouchOutside(true);
        LinearLayout root=column();root.setPadding(0,dp(12),0,dp(8));
        GradientDrawable shape=new GradientDrawable();shape.setColor(WHITE);float corner=dp(28);
        shape.setCornerRadii(new float[]{corner,corner,corner,corner,0,0,0,0});root.setBackground(shape);root.setClipToOutline(true);
        View handle=new View(activity);handle.setBackground(rounded(0xffb8bdc5,4));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(36),dp(4));hp.gravity=Gravity.CENTER;root.addView(handle,hp);
        LinearLayout header=row();header.setPadding(dp(16),dp(12),dp(8),0);root.addView(header,new LinearLayout.LayoutParams(-1,-2));
        count=text("当前播放 · 0 首",22,TEXT,true);count.setAccessibilityHeading(true);count.setMaxLines(2);header.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        more=icon(R.drawable.ic_more,"更多队列操作");more.setOnClickListener(v->options());header.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
        origin=text("",12,MUTED,false);origin.setPadding(dp(16),dp(4),dp(16),0);origin.setSingleLine();origin.setEllipsize(TextUtils.TruncateAt.END);root.addView(origin);
        hint=text("",12,MUTED,false);hint.setPadding(dp(16),dp(6),dp(16),dp(10));root.addView(hint);
        body=new FrameLayout(activity);root.addView(body,new LinearLayout.LayoutParams(-1,dp(220)));
        list=new ListView(activity);list.setItemsCanFocus(true);list.setDivider(new ColorDrawable(LINE));list.setDividerHeight(dp(1));
        list.setContentDescription("播放队列");list.setVerticalScrollBarEnabled(false);body.addView(list,new FrameLayout.LayoutParams(-1,-1));
        adapter=new BaseAdapter(){
            @Override public int getCount(){return visible.size();}
            @Override public Object getItem(int position){return visible.get(position);}
            @Override public long getItemId(int position){return position;}
            @Override public View getView(int position,View old,ViewGroup parent){Row row=old instanceof Row?(Row)old:new Row();row.bind(visible.get(position));return row;}
        };list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener(){
            @Override public void onScrollStateChanged(AbsListView view,int state){if(state==AbsListView.OnScrollListener.SCROLL_STATE_IDLE){jumpHandler.removeCallbacks(hideJump);jumpHandler.postDelayed(hideJump,500);}}
            @Override public void onScroll(AbsListView view,int first,int count,int total){updateJump();}
        });
        list.setOnDragListener((view,event)->dragEvent(event));
        empty=column();empty.setGravity(Gravity.CENTER);empty.setPadding(dp(16),dp(8),dp(16),dp(8));body.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        empty.addView(text("播放队列为空",18,TEXT,true));TextView intro=text("从歌单或音乐库选一首歌开始播放。",13,MUTED,false);intro.setGravity(Gravity.CENTER);empty.addView(intro);
        Button browse=action("去我的音乐",()->{dismiss();this.library.run();});browse.setTextColor(PRIMARY);empty.addView(browse);
        jump=icon(R.drawable.ic_current,"回到当前");jump.setOnClickListener(v->jumpToCurrent());jump.setBackground(rounded(TINT,24));
        FrameLayout.LayoutParams jp=new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.BOTTOM|Gravity.END);jp.setMarginEnd(dp(12));jp.bottomMargin=dp(8);body.addView(jump,jp);jump.setVisibility(View.GONE);
        feedbackBar=row();feedbackBar.setPadding(dp(16),0,dp(8),0);feedback=text("",13,MUTED,false);feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        feedbackBar.addView(feedback,new LinearLayout.LayoutParams(0,-2,1));undoRemove=action("撤销",()->{cancelRemoval("已撤销，队列未改动。");render();});undoRemove.setTextColor(PRIMARY);feedbackBar.addView(undoRemove);root.addView(feedbackBar);
        batchBar=row();batchBar.setPadding(dp(8),dp(4),dp(8),dp(4));batchBar.setBackgroundColor(WHITE);
        like=queueBatch("加入喜欢",R.drawable.ic_heart,()->batch("like"));add=queueBatch("加入歌单",R.drawable.ic_plus,()->batch("add"));download=queueBatch("下载",R.drawable.ic_download,()->batch("download"));
        removeSelected=queueBatch("移出队列",R.drawable.ic_trash,()->requestRemoval(new ArrayList<>(marked)));
        for(View action:new View[]{like,add,download,removeSelected})batchBar.addView(action,new LinearLayout.LayoutParams(0,dp(56),1));
        root.addView(batchBar);setContentView(root);render();
    }

    void open(JSONObject snapshot){
        if(disposed)return;
        if(!isShowing()){selecting=false;marked.clear();reveal="";if(removal==null)message="";}
        bind(snapshot);render();
        if(!isShowing()){
            show();getWindow().setLayout(Math.min(activity.getResources().getDisplayMetrics().widthPixels,dp(520)),-2);
            list.post(this::jumpToCurrent);
        }
    }
    void bind(JSONObject snapshot){
        if(disposed)return;
        String revision=snapshot.optString("queueRevision");
        if(!revision.isEmpty()&&revision.equals(frame.revision)&&frame.current.equals(snapshot.optString("id"))&&frame.status.equals(snapshot.optString("status")))return;
        PlaybackQueue.Frame next=PlaybackQueue.Frame.from(snapshot);
        boolean changed=!frame.matches(next)||!frame.current.equals(next.current)||!frame.status.equals(next.status);
        frame=next;
        if(!changed)return;
        if(undoFrame!=null&&!undoFrame.matches(next)){undoFrame=null;undoOrder=null;}
        if(removal!=null&&!PlaybackQueue.removable(removal.before,next,removal.ids))cancelRemoval("队列已变化，未移出歌曲。");
        if(drag!=null&&!drag.before.matches(next))stopDrag();
        if(reveal.equals(next.current)||!next.ids.contains(reveal))reveal="";
        marked.retainAll(next.ids);render();
    }
    boolean watching(){return isShowing()||removal!=null;}
    void close(){disposed=true;cancelRemoval("");stopDrag();dismiss();}
    @Override protected void onStop(){stopDrag();reveal="";super.onStop();}

    private void options(){
        LinearLayout rows=column();MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("队列操作").setView(rows).setNegativeButton("取消",null).create();
        addQueueOption(sheet,rows,R.drawable.ic_order,selecting?"结束多选":"多选",!frame.ids.isEmpty()&&!busy,()->{selecting=!selecting;marked.clear();reveal="";render();});
        addQueueOption(sheet,rows,R.drawable.ic_prev,"撤销顺序调整",undoFrame!=null&&removal==null,()->{
            PlaybackQueue.Frame expected=undoFrame;List<String> restored=undoOrder;undoFrame=null;undoOrder=null;
            if(expected!=null&&perform(expected,"restore-order",restored,""))setMessage("已恢复调整前的顺序。");
        });
        addQueueOption(sheet,rows,R.drawable.ic_trash,"清空队列",canClear(),this::confirmClear);
        addQueueOption(sheet,rows,R.drawable.ic_settings,"关于音质识别",!frame.ids.isEmpty(),()->new MiuixSheet.Builder(activity).setTitle("关于音质识别")
            .setView(text("音质在播放时识别，不会在队列中批量取流。",14,MUTED,false)).setNegativeButton("返回队列",null).create().show());
        sheet.show();
    }
    private boolean canClear(){return removal==null&&frame.ids.size()>1&&frame.ids.contains(frame.current);}
    private void confirmClear(){
        if(!canClear())return;PlaybackQueue.Frame expected=frame;
        Library.Track song=lookup.apply(expected.current);String title=song==null?"当前歌曲":song.title;
        new MiuixSheet.Builder(activity).setTitle("清空队列？")
            .setView(text("只保留「"+title+"」，不改变播放进度，也不会删除歌单、下载或原文件。",14,MUTED,false))
            .setNegativeButton("取消",null).setPositiveButton("确认清空",(d,w)->{
                if(!isShowing()||removal!=null)return;
                if(perform(expected,"clear",Collections.emptyList(),"")){marked.clear();selecting=false;setMessage("已清空其余曲目，保留当前播放。");}
            }).create().show();
    }
    private boolean perform(PlaybackQueue.Frame snapshot,String op,List<String> ids,String target){
        boolean ok=!disposed&&edit.apply(snapshot,op,ids,target);
        if(!ok&&!disposed)setMessage("队列或曲目已变化，请重试。");return ok;
    }
    private void move(PlaybackQueue.Frame expected,String id,String target){
        if(removal!=null||selecting||id.equals(target))return;
        if(perform(expected,"move",Collections.singletonList(id),target)){
            undoFrame=frame;undoOrder=expected.ids;setMessage("已调整顺序，可在更多操作中撤销。");
        }
    }
    private void requestRemoval(List<String> ids){
        if(removal!=null||disposed||!PlaybackQueue.removable(frame,frame,ids))return;
        reveal="";removal=new Pending(ids);handler.postDelayed(removal.expire,5000);render();
    }
    private void cancelRemoval(String note){
        if(removal!=null){handler.removeCallbacks(removal.expire);removal=null;}if(!note.isEmpty())message=note;
    }
    private void finishRemoval(Pending next){
        if(removal!=next||disposed)return;removal=null;
        if(perform(next.before,"remove",next.ids,"")){marked.removeAll(next.ids);setMessage("已移出 "+next.ids.size()+" 首，未删除文件。");}
    }
    private void setMessage(String note){message=note;render();}
    private void batch(String op){
        if(busy)return;
        List<Library.Track> rows=new ArrayList<>();for(String id:frame.ids)if(marked.contains(id)){
            Library.Track track=lookup.apply(id);if(track!=null&&("download".equals(op)?downloadable(track):savable(track)))rows.add(track);
        }
        if(rows.isEmpty())return;busy=true;render();
        batch.apply(op,rows,result->{if(disposed)return;busy=false;if(result!=null){marked.clear();message=result;}render();});
    }
    static boolean savable(Library.Track t){return PlaylistImporter.playbackSavable(t);}
    static boolean downloadable(Library.Track t){return t!=null&&(PlatformCatalog.isReference(t)||t.kind.matches("audius|url|file|media"));}
    private void render(){
        int previous=list.getFirstVisiblePosition();String anchor=previous>=0&&previous<visible.size()?visible.get(previous):"";
        View first=list.getChildAt(0);int top=first==null?0:first.getTop();
        List<String> rows=new ArrayList<>(frame.ids);if(removal!=null)rows.removeAll(removal.ids);visible=rows;
        count.setText("当前播放 · "+rows.size()+" 首");origin.setText("来自："+frame.origin);
        origin.setVisibility(frame.ids.isEmpty()?View.GONE:View.VISIBLE);hint.setVisibility(frame.ids.isEmpty()?View.GONE:View.VISIBLE);
        hint.setText(selecting?"已选 "+marked.size()+" 首":"按住行尾手柄拖动顺序，左滑可移除。");
        more.setEnabled(!frame.ids.isEmpty());empty.setVisibility(frame.ids.isEmpty()?View.VISIBLE:View.GONE);list.setVisibility(rows.isEmpty()?View.GONE:View.VISIBLE);
        boolean saving=false,downloading=false;for(String id:marked){Library.Track track=lookup.apply(id);saving|=savable(track);downloading|=downloadable(track);}
        batchBar.setVisibility(selecting&&!rows.isEmpty()?View.VISIBLE:View.GONE);
        setBatch(like,saving&&!busy);setBatch(add,saving&&!busy);setBatch(download,downloading&&!busy);
        setBatch(removeSelected,!busy&&removal==null&&!marked.isEmpty()&&!marked.contains(frame.current));
        String note=removal==null?message:"待移出 "+removal.ids.size()+" 首，5 秒内可撤销。";feedback.setText(note);
        undoRemove.setVisibility(removal==null?View.GONE:View.VISIBLE);feedbackBar.setVisibility(note.isEmpty()?View.GONE:View.VISIBLE);
        int max=Math.max(dp(80),Math.min(dp(428),activity.getResources().getDisplayMetrics().heightPixels-dp(selecting?310:254)));
        ViewGroup.LayoutParams bp=body.getLayoutParams();bp.height=Math.min(max,dp(frame.ids.isEmpty()?176:Math.max(1,rows.size())*72));body.setLayoutParams(bp);
        adapter.notifyDataSetChanged();int now=rows.indexOf(anchor);if(now>=0)list.setSelectionFromTop(now,top);updateJump();
    }
    private void updateJump(){
        if(jump==null)return;int at=visible.indexOf(frame.current);boolean away=at>=0&&(at<list.getFirstVisiblePosition()||at>list.getLastVisiblePosition());
        if(!away){jump.setVisibility(View.GONE);jumpShown=false;return;}
        if(!jumpShown){jumpShown=true;lastScrollAt=System.currentTimeMillis();jump.setVisibility(View.VISIBLE);jumpHandler.removeCallbacks(hideJump);jumpHandler.postDelayed(hideJump,500);}
    }
    private void jumpToCurrent(){jumpHandler.removeCallbacks(hideJump);jumpShown=false;int at=visible.indexOf(frame.current);if(at>=0)list.setSelectionFromTop(at,Math.max(0,list.getHeight()/2-dp(36)));if(jump!=null)jump.setVisibility(View.GONE);}
    private void openRow(String id){
        if(!reveal.isEmpty()){reveal="";render();return;}
        if(selecting){if(!marked.add(id))marked.remove(id);render();return;}
        if(lookup.apply(id)!=null&&perform(frame,"select",Collections.singletonList(id),""))dismiss();
    }
    private void rowMenu(Row row){
        PlaybackQueue.Frame expected=frame;String id=row.id;int at=expected.ids.indexOf(id);if(at<0)return;
        LinearLayout rows=column();MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("队列操作").setView(rows).setNegativeButton("取消",null).create();
        addQueueOption(sheet,rows,R.drawable.ic_chevron,"上移",at>0&&removal==null,()->move(expected,id,expected.ids.get(at-1)));
        addQueueOption(sheet,rows,R.drawable.ic_chevron,"下移",at+1<expected.ids.size()&&removal==null,()->move(expected,id,expected.ids.get(at+1)));
        addQueueOption(sheet,rows,R.drawable.ic_trash,"移出队列",!id.equals(expected.current)&&removal==null,()->{
            if(PlaybackQueue.removable(expected,frame,Collections.singletonList(id)))requestRemoval(Collections.singletonList(id));
            else setMessage("队列或曲目已变化，请重试。");
        });sheet.show();
    }
    private void addQueueOption(MiuixSheet sheet,LinearLayout rows,int iconRes,String label,boolean enabled,Runnable action){
        LinearLayout row=row();row.setMinimumHeight(dp(52));row.setPadding(dp(10),dp(4),dp(10),dp(4));row.setEnabled(enabled);row.setAlpha(enabled?1f:.4f);
        ImageView icon=new ImageView(activity);icon.setImageResource(iconRes);icon.setColorFilter(PRIMARY);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);row.addView(icon,new LinearLayout.LayoutParams(dp(20),dp(20)));
        TextView text=text(label,14,TEXT,false);LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,-2,1);tp.setMarginStart(dp(12));row.addView(text,tp);
        row.setOnClickListener(v->{if(enabled){sheet.dismiss();action.run();}});
        rows.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    private String neighbor(String id,int delta){int at=visible.indexOf(id),next=at+delta;return at>=0&&next>=0&&next<visible.size()?visible.get(next):id;}
    private boolean dragEvent(DragEvent event){
        if(drag==null||event.getLocalState()!=drag)return false;
        switch(event.getAction()){
            case DragEvent.ACTION_DRAG_STARTED:return true;
            case DragEvent.ACTION_DRAG_LOCATION:
                dragY=(int)event.getY();dragTarget(dragY);
                int next=dragY<dp(32)?-1:dragY>list.getHeight()-dp(32)?1:0;
                if(next!=edge){edge=next;handler.removeCallbacks(dragScroll);if(edge!=0)handler.post(dragScroll);}return true;
            case DragEvent.ACTION_DROP:
                Drag value=drag;dragTarget((int)event.getY());stopDrag();if(!value.target.isEmpty())move(value.before,value.id,value.target);return true;
            case DragEvent.ACTION_DRAG_EXITED:edge=0;handler.removeCallbacks(dragScroll);return true;
            case DragEvent.ACTION_DRAG_ENDED:stopDrag();return true;
            default:return true;
        }
    }
    private void dragTarget(int y){
        if(drag==null)return;int position=list.pointToPosition(list.getWidth()/2,Math.max(0,Math.min(list.getHeight()-1,y)));
        String target=position>=0&&position<visible.size()?visible.get(position):"";
        int from=visible.indexOf(drag.id),at=visible.indexOf(target);boolean after=from>=0&&at>from;
        if(!target.equals(drag.target)||after!=drag.after){drag.target=target;drag.after=after;repaintRows();}
    }
    private void stopDrag(){boolean was=drag!=null;drag=null;edge=0;handler.removeCallbacks(dragScroll);if(was)repaintRows();}
    private void repaintRows(){for(int i=0;i<list.getChildCount();i++)if(list.getChildAt(i) instanceof Row)((Row)list.getChildAt(i)).paint();}
    private void reveal(String id){reveal=id;repaintRows();}
    private final class Row extends FrameLayout {
        final LinearLayout face;
        final TextView title,artist,letter,check;
        final ImageView cover,playingBadge;
        final ImageButton grip;
        final Button remove;
        final View stripe,dropLine;
        String id="",artKey="";
        float downX,downY;
        boolean swiping;
        Row(){
            super(activity);setLayoutParams(new AbsListView.LayoutParams(-1,dp(72)));
            remove=action("移除",()->requestRemoval(Collections.singletonList(id)));remove.setBackgroundColor(0xffaa2638);remove.setTextColor(WHITE);
            addView(remove,new FrameLayout.LayoutParams(dp(80),-1,Gravity.END));
            face=row();face.setPadding(dp(16),0,dp(8),0);addView(face,new FrameLayout.LayoutParams(-1,-1));
            check=text("",22,PRIMARY,true);check.setGravity(Gravity.CENTER);face.addView(check,new LinearLayout.LayoutParams(dp(36),-1));
            FrameLayout art=new FrameLayout(activity);art.setBackground(rounded(0xffdfe7f0,10));art.setClipToOutline(true);
            letter=text("",19,MUTED,true);letter.setGravity(Gravity.CENTER);art.addView(letter,new FrameLayout.LayoutParams(-1,-1));
            cover=new ImageView(activity);cover.setScaleType(ImageView.ScaleType.CENTER_CROP);art.addView(cover,new FrameLayout.LayoutParams(-1,-1));
            playingBadge=new ImageView(activity);playingBadge.setImageResource(R.drawable.ic_equalizer);playingBadge.setColorFilter(0xffffffff);playingBadge.setBackgroundColor(0x99000000);playingBadge.setScaleType(ImageView.ScaleType.CENTER);art.addView(playingBadge,new FrameLayout.LayoutParams(-1,-1));face.addView(art,new LinearLayout.LayoutParams(dp(50),dp(50)));
            LinearLayout copy=column();LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.setMarginStart(dp(10));face.addView(copy,cp);
            title=text("",16,TEXT,true);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);copy.addView(title);
            artist=text("",12,MUTED,false);artist.setSingleLine();artist.setEllipsize(TextUtils.TruncateAt.END);artist.setPadding(0,dp(4),0,0);copy.addView(artist);
            grip=icon(R.drawable.ic_menu,"拖动排序");face.addView(grip,new LinearLayout.LayoutParams(dp(48),dp(48)));
            stripe=new View(activity);stripe.setBackgroundColor(PRIMARY);addView(stripe,new FrameLayout.LayoutParams(dp(3),-1,Gravity.START));
            dropLine=new View(activity);dropLine.setBackgroundColor(PRIMARY);addView(dropLine,new FrameLayout.LayoutParams(-1,dp(3),Gravity.TOP));dropLine.setVisibility(View.GONE);
            face.setFocusable(true);face.setOnClickListener(v->openRow(id));face.setOnTouchListener((v,event)->swipe(event));
            face.setOnKeyListener((v,key,event)->{if(event.getAction()==KeyEvent.ACTION_DOWN&&key==KeyEvent.KEYCODE_DPAD_LEFT&&canSwipe()){reveal(id);remove.requestFocus();return true;}return false;});
            grip.setOnClickListener(v->rowMenu(this));grip.setOnLongClickListener(v->{
                if(selecting||removal!=null||frame.ids.size()<2)return false;
                reveal("");Drag start=new Drag(frame,id);drag=start;
                if(face.startDragAndDrop(ClipData.newPlainText("queue",""),new View.DragShadowBuilder(face),start,0))return true;
                stopDrag();return false;
            });
            grip.setOnKeyListener((v,key,event)->{
                if(event.getAction()!=KeyEvent.ACTION_DOWN||key!=KeyEvent.KEYCODE_DPAD_UP&&key!=KeyEvent.KEYCODE_DPAD_DOWN)return false;
                move(frame,id,neighbor(id,key==KeyEvent.KEYCODE_DPAD_UP?-1:1));return true;
            });
        }
        void bind(String id){
            this.id=id;swiping=false;Library.Track track=lookup.apply(id);String name=track==null?"曲目暂不可用":track.title;
            title.setText(name);grip.setContentDescription("拖动排序："+name);remove.setContentDescription("移出队列："+name);
            String key=id+(track==null?"":"\n"+track.artwork);
            if(!key.equals(artKey)){
                artKey=key;cover.setImageDrawable(null);letter.setText(name.isEmpty()?"♪":name.substring(0,name.offsetByCodePoints(0,1)));letter.setVisibility(View.VISIBLE);
                if(track!=null)COVERS.execute(()->{android.graphics.Bitmap bitmap=ArtworkCache.get(activity).thumbnail(track);
                    activity.runOnUiThread(()->{if(!disposed&&key.equals(artKey)&&bitmap!=null){cover.setImageBitmap(bitmap);letter.setVisibility(View.GONE);}});});
            }
            paint();
        }
        void paint(){
            boolean current=id.equals(frame.current),selected=marked.contains(id),peek=canSwipe()&&id.equals(reveal);
            Library.Track track=lookup.apply(id);String label=track==null?"请从队列移出或重新读取":track.artist;
            if(current)label=("playing".equals(frame.status)?"正在播放":"当前曲目")+" · "+label;
            artist.setText(label);artist.setTextColor(current?PRIMARY:MUTED);title.setTextColor(current?PRIMARY:TEXT);
            face.setContentDescription(title.getText()+"，"+label);face.setSelected(selected||current);
            face.setBackgroundColor(current||selected||drag!=null&&id.equals(drag.target)?TINT:WHITE);face.setTranslationX(peek?-dp(80):0);boolean drop=drag!=null&&id.equals(drag.target);dropLine.setVisibility(drop?View.VISIBLE:View.GONE);if(drop){FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)dropLine.getLayoutParams();lp.gravity=drag.after?Gravity.BOTTOM:Gravity.TOP;dropLine.setLayoutParams(lp);}
            playingBadge.setVisibility(current?View.VISIBLE:View.GONE);stripe.setVisibility(current?View.VISIBLE:View.GONE);check.setText(selected?"✓":"○");check.setVisibility(selecting?View.VISIBLE:View.GONE);
            grip.setVisibility(selecting?View.GONE:View.VISIBLE);grip.setEnabled(removal==null);remove.setVisibility(peek?View.VISIBLE:View.INVISIBLE);
        }
        private boolean canSwipe(){return !selecting&&removal==null&&!id.equals(frame.current);}
        private void keepSwipe(boolean keep){if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(keep);}
        private boolean swipe(MotionEvent event){
            if(!canSwipe()){if(swiping){swiping=false;paint();keepSwipe(false);}return false;}
            switch(event.getActionMasked()){
                case MotionEvent.ACTION_DOWN:downX=event.getRawX();downY=event.getRawY();swiping=false;return false;
                case MotionEvent.ACTION_MOVE:
                    float dx=event.getRawX()-downX,dy=event.getRawY()-downY;
                    if(!swiping&&Math.abs(dx)>ViewConfiguration.get(activity).getScaledTouchSlop()&&Math.abs(dx)>1.35f*Math.abs(dy)&&(dx<0||id.equals(reveal))){
                        swiping=true;face.setPressed(false);keepSwipe(true);
                        if(!id.equals(reveal))reveal("");remove.setVisibility(View.VISIBLE);
                    }
                    if(swiping)face.setTranslationX(Math.min(0,Math.max(-dp(80),(id.equals(reveal)?-dp(80):0)+dx)));return swiping;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if(!swiping)return false;swiping=false;
                    boolean open=event.getActionMasked()==MotionEvent.ACTION_UP&&face.getTranslationX()<=-dp(36);
                    reveal(open?id:"");keepSwipe(false);return true;
                default:return false;
            }
        }
    }
    private void addMenu(PopupMenu menu,String name,boolean enabled,Runnable action){menu.getMenu().add(name).setEnabled(enabled).setOnMenuItemClickListener(item->{action.run();return true;});}
    private int dp(int size){return MiuixSheet.dp(activity,size);}
    private View queueBatch(String label,int drawable,Runnable work){
        LinearLayout cell=column();cell.setGravity(Gravity.CENTER);cell.setMinimumHeight(dp(56));cell.setFocusable(true);
        ImageView icon=new ImageView(activity);icon.setImageResource(drawable);icon.setColorFilter(PRIMARY);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);cell.addView(icon,new LinearLayout.LayoutParams(dp(20),dp(20)));
        TextView name=text(label,11,MUTED,false);LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-2,-2);np.topMargin=dp(3);cell.addView(name,np);
        cell.setOnClickListener(v->work.run());return cell;
    }
    private void setBatch(View view,boolean enabled){view.setEnabled(enabled);view.setAlpha(enabled?1f:.42f);}
    private LinearLayout column(){LinearLayout box=new LinearLayout(activity);box.setOrientation(LinearLayout.VERTICAL);return box;}
    private LinearLayout row(){LinearLayout box=new LinearLayout(activity);box.setGravity(Gravity.CENTER_VERTICAL);return box;}
    private TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(activity);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private GradientDrawable rounded(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private Button action(String label,Runnable run){Button b=new Button(activity);MiuixSheet.styleButton(b,false);b.setText(label);b.setTextSize(13);b.setPadding(dp(4),0,dp(4),0);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20075ed6),null,rounded(WHITE,12)));b.setOnClickListener(v->run.run());return b;}
    private ImageButton icon(int res,String label){ImageButton b=new ImageButton(activity);b.setImageResource(res);b.setScaleType(ImageView.ScaleType.CENTER_INSIDE);b.setColorFilter(MUTED);b.setContentDescription(label);b.setPadding(0,0,0,0);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x20075ed6),null,rounded(WHITE,20)));return b;}
}
