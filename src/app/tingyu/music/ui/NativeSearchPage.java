package app.tingyu.music;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiConsumer;

/** Submitted searches keep local hits while independent public providers load. */
final class NativeSearchPage extends LinearLayout {
    private static final int BG=NativeBackupLayout.BG,TEXT=NativeBackupLayout.TEXT,SURFACE=NativeBackupLayout.SURFACE;
    private static final int MUTED=NativeBackupLayout.MUTED,PRIMARY=NativeBackupLayout.PRIMARY,FIELD=0xffe9ebf0,TINT=0xffdbe8ff;
    private static final String[] TYPES={"songs","artists","lists"}, LABELS={"单曲","歌手","歌单"};
    private static final ExecutorService COVERS=Executors.newFixedThreadPool(2);
    private final Activity activity;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files;
    private final SourcePlugins plugins;
    private final ExecutorService network;
    private final List<Future<?>> jobs=new ArrayList<>();
    private final EditText input;
    private final ListView list;
    private final LinearLayout controls,history,tabStrip;
    private final LinearLayout sourceControl;
    private final TextView sourceNameText;
    private final Button more,retry;
    private final TextView feedback;
    private final TextView[] tabs=new TextView[3];
    private final View[] tabBars=new View[3];
    private final BaseAdapter rows;
    private final BiConsumer<CatalogSearch.Hit,Boolean> open;
    private final java.util.function.Supplier<List<String>> recommended;
    private List<CatalogSearch.Hit> hits=Collections.emptyList();
    private List<Library.Track> catalog=Collections.emptyList();
    private JSONObject collections=new JSONObject();
    private List<String> words=Collections.emptyList();
    private CatalogSearch search;
    private boolean closed,readingLocal,historyExpanded;
    private String scope="all",localNotice="";
    private SourcePlugins.MusicFreeSource selectedPlugin;
    private int type;

    NativeSearchPage(Activity context,NativePageHost host,Library library,LibraryStateStore store,SourcePlugins plugins,Executor files,ExecutorService network,BiConsumer<CatalogSearch.Hit,Boolean> open,java.util.function.Supplier<List<String>> recommended){
        super(context);this.recommended=recommended;this.activity=context;this.library=library;this.store=store;this.files=files;this.network=network;this.open=open;this.plugins=plugins;
        setOrientation(VERTICAL);setBackgroundColor(BG);setFocusableInTouchMode(true);
        LinearLayout bar=row();bar.setPadding(dp(12),dp(6),dp(12),dp(6));
        FrameLayout back=iconButton(R.drawable.ic_chevron,"返回",host::nativeBack);back.getChildAt(0).setRotation(180);bar.addView(back,new LayoutParams(dp(44),dp(48)));
        LinearLayout field=row();field.setBackground(shape(FIELD,24));field.setPadding(dp(12),0,dp(6),0);
        ImageView glass=icon(R.drawable.ic_search,MUTED);field.addView(glass,new LayoutParams(dp(22),dp(22)));
        input=new EditText(context);input.setContentDescription("搜索音乐");input.setHint("歌曲、歌手、歌单");input.setTextSize(14);input.setTextColor(TEXT);input.setHintTextColor(MUTED);input.setBackgroundColor(0);
        input.setSingleLine(true);input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(100)});
        input.setPadding(dp(8),0,0,0);field.addView(input,new LayoutParams(0,dp(48),1));bar.addView(field,new LayoutParams(0,dp(48),1));
        bar.addView(textAction("搜索",this::submit),new LayoutParams(dp(56),dp(48)));addView(bar);
        input.setOnEditorActionListener((v,action,event)->{
            if(action==EditorInfo.IME_ACTION_SEARCH||event!=null&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER&&event.getAction()==KeyEvent.ACTION_UP){submit();return true;}
            return false;
        });
        list=new ListView(context);list.setPadding(dp(20),0,dp(20),dp(144));list.setVerticalScrollBarEnabled(false);list.setClipToPadding(false);list.setDivider(null);list.setItemsCanFocus(true);
        LinearLayout head=column();controls=column();
        tabStrip=row();tabStrip.setPadding(0,dp(2),0,dp(2));
        for(int i=0;i<tabs.length;i++){
            final int selection=i;LinearLayout tab=column();tab.setGravity(Gravity.CENTER);
            tabs[i]=text(LABELS[i],14,MUTED);tabs[i].setGravity(Gravity.CENTER);tabs[i].setMinWidth(dp(44));tabs[i].setMinHeight(dp(40));
            tabBars[i]=new View(activity);tabBars[i].setBackground(shape(PRIMARY,2));
            LayoutParams barParams=new LayoutParams(dp(20),dp(3));barParams.gravity=Gravity.CENTER_HORIZONTAL;
            tab.addView(tabs[i],new LayoutParams(-2,dp(36)));tab.addView(tabBars[i],barParams);tabBars[i].setVisibility(i==0?VISIBLE:INVISIBLE);
            tab.setOnClickListener(v->{if(type!=selection&&search!=null){type=selection;start(search.word);}});
            LayoutParams tabParams=new LayoutParams(-2,dp(48));if(i>0)tabParams.setMarginStart(dp(22));tabStrip.addView(tab,tabParams);
        }
        controls.addView(tabStrip);
        sourceControl=row();sourceControl.setMinimumHeight(dp(60));sourceControl.setBackground(shape(SURFACE,16));sourceControl.setPadding(dp(14),dp(8),dp(12),dp(8));
        FrameLayout sourceIcon=new FrameLayout(activity);sourceIcon.setBackground(shape(TINT,10));sourceIcon.addView(icon(R.drawable.ic_music,PRIMARY),new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));sourceControl.addView(sourceIcon,new LayoutParams(dp(34),dp(34)));
        LinearLayout sourceCopy=column();LayoutParams sourceCopyParams=new LayoutParams(0,-2,1);sourceCopyParams.setMarginStart(dp(10));sourceCopy.addView(text("搜索来源",14,TEXT));sourceNameText=text("全部来源",12,MUTED);sourceCopy.addView(sourceNameText);sourceControl.addView(sourceCopy,sourceCopyParams);
        sourceControl.addView(icon(R.drawable.ic_chevron,MUTED),new LayoutParams(dp(20),dp(20)));sourceControl.setOnClickListener(v->chooseSource());
        LayoutParams sourceParams=new LayoutParams(-1,dp(60));sourceParams.topMargin=dp(8);controls.addView(sourceControl,sourceParams);
        controls.setVisibility(GONE);head.addView(controls);
        history=column();head.addView(history);
        feedback=text("",13,MUTED);feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);feedback.setPadding(0,dp(14),0,dp(12));head.addView(feedback);
        retry=button("重试",()->{if(search!=null){if(search.hasFailures())launch(CatalogSearch.RETRY);else start(search.word);}});head.addView(retry);
        list.addHeaderView(head,null,false);
        LinearLayout tail=column();more=button("加载更多",()->launch(CatalogSearch.MORE));tail.addView(more);list.addFooterView(tail,null,false);
        rows=new BaseAdapter(){
            public int getCount(){return hits.size();}
            public Object getItem(int position){return hits.get(position);}
            public long getItemId(int position){return position;}
            public View getView(int position,View convert,ViewGroup parent){
                SearchRow row=convert instanceof SearchRow?(SearchRow)convert:new SearchRow();
                row.bind(hits.get(position),position==0,position==hits.size()-1);return row;
            }
        };
        list.setAdapter(rows);addView(list,new LayoutParams(-1,0,1));render();requestFocus();refreshLocal();
    }

    void refreshLocal(){
        if(closed||readingLocal)return;
        readingLocal=true;
        files.execute(()->{
            List<Library.Track> tracks=new ArrayList<>();JSONObject app=new JSONObject();String warning="";
            try{
                JSONArray records=new JSONArray(library.listJson());
                for(int i=0;i<records.length();i++){
                    JSONObject row=records.optJSONObject(i);Library.Track track=row==null?null:library.find(row.optString("id"));if(track!=null)tracks.add(track);
                }
                String raw=store.read();if(!raw.isEmpty())app=new JSONObject(raw);
            }catch(Exception failure){warning="本机曲库或搜索记录暂不可读，仍可搜索公开曲库。";}
            JSONObject state=app;String note=warning;
            activity.runOnUiThread(()->{
                if(closed||activity.isDestroyed())return;readingLocal=false;catalog=tracks;collections=state;localNotice=note;
                List<String> latest=new ArrayList<>();JSONArray items=state.optJSONArray("searchHistory");
                for(int i=0;items!=null&&i<Math.min(12,items.length());i++){String word=items.optString(i);if(!word.isEmpty())latest.add(word);}
                words=latest;if(search!=null)search.replaceLocal(search.localMatches(catalog,collections));render();
            });
        });
    }
    void close(){closed=true;search=null;cancelQueued();}
    List<Library.Track> publicTracks(){
        List<Library.Track> rows=new ArrayList<>();
        for(CatalogSearch.Hit hit:hits)if(PlatformCatalog.isReference(hit.track)){rows.add(hit.track);if(rows.size()>=120)break;}
        return rows;
    }
    void shown(){render();}
    private void cancelQueued(){for(Future<?> task:jobs)task.cancel(false);jobs.clear();}
    private void submit(){
        String word=input.getText().toString().trim();
        InputMethodManager keyboard=(InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
        if(keyboard!=null)keyboard.hideSoftInputFromWindow(input.getWindowToken(),0);
        input.clearFocus();
        if(word.isEmpty()){cancelQueued();search=null;render();return;}
        historyEdit(word,false);start(word);
    }
    private void start(String word){
        cancelQueued();search=new CatalogSearch(word,TYPES[type],scope,selectedPlugin);
        search.replaceLocal(search.localMatches(catalog,collections));launch(CatalogSearch.FIRST);
        list.setSelection(0);
    }
    private void launch(int action){
        final CatalogSearch active=search;if(active==null||closed)return;
        jobs.removeIf(Future::isDone);
        for(CatalogSearch.Request request:active.requests(action)){
            if(active.plugin!=null){
                String kind="artists".equals(active.type)?"artist":"lists".equals(active.type)?"playlist":"music";
                plugins.searchBrowse(active.plugin,active.word,kind,result->activity.runOnUiThread(()->{
                    if(closed||activity.isDestroyed()||search!=active)return;
                    String failure=!result.error.isEmpty()?result.error:!plugins.browseCurrent(result)?"插件设置已变更，请重新读取。":null;
                    if(active.answerPlugin(request,result,failure))render();
                }));
                continue;
            }
            jobs.add(network.submit(()->{
            AudiusCatalog.Result result=null;String error=null;
            try{result=CatalogRequests.search(PlatformBrowse.code(request.provider),active.type,active.word,request.page);}
            catch(Exception failure){error=PublicHttps.message(failure,"暂时未收到结果，请重试。");}
            AudiusCatalog.Result reply=result;String note=error;
            activity.runOnUiThread(()->{if(!closed&&!activity.isDestroyed()&&search==active&&active.answer(request,reply,note))render();});
            }));
        }
        render();
    }
    void pluginChanged(){if(!closed&&search!=null&&search.plugin!=null){search.pluginChanged();render();}}
    private String sourceName(){return selectedPlugin!=null?selectedPlugin.name+" · MusicFree":"all".equals(scope)?"全部来源":PlatformCatalog.name(scope);}
    private void chooseSource(){
        ScrollView scroller=new ScrollView(activity);scroller.setVerticalScrollBarEnabled(false);
        LinearLayout items=column();items.setPadding(0,dp(4),0,dp(12));scroller.addView(items,new FrameLayout.LayoutParams(-1,-2));
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("搜索来源").setView(scroller).setNegativeButton("取消",null).create();
        List<String> options=new ArrayList<>();options.add("all");Collections.addAll(options,CatalogSearch.PROVIDERS);
        for(String key:options){
            String name="all".equals(key)?"全部来源":PlatformCatalog.name(key);
            String detail="all".equals(key)?"本机与公开曲库结果":"公开曲库 · "+PlatformBrowse.code(key).toUpperCase(java.util.Locale.ROOT);
            addSourceOption(items,name,detail,scope.equals(key),()->selectSource(sheet,key,null));
        }
        TextView note=text("正在读取已启用的 MusicFree 插件…",13,MUTED);note.setPadding(dp(16),dp(10),dp(16),dp(4));items.addView(note);sheet.show();
        plugins.musicFreeSources(list->activity.runOnUiThread(()->{
            if(closed||activity.isDestroyed()||!sheet.isShowing())return;
            note.setText(list.isEmpty()?"没有已启用的 MusicFree 插件。":"选择插件后，当前搜索词只发给该插件；结果仅用于播放。");
            for(SourcePlugins.MusicFreeSource item:list)addSourceOption(items,item.name,"MusicFree · 单曲搜索",scope.equals(item.id),()->selectSource(sheet,item.id,item));
        }));
    }
    private void addSourceOption(LinearLayout parent,String name,String detail,boolean selected,Runnable click){
        if(parent.getChildCount()>0){View line=new View(activity);line.setBackgroundColor(0xfff0f2f5);parent.addView(line,new LayoutParams(-1,dp(1)));}
        LinearLayout row=row();row.setMinimumHeight(dp(64));row.setPadding(dp(14),dp(8),dp(12),dp(8));row.setBackground(shape(selected?TINT:SURFACE,14));
        LinearLayout copy=column();TextView title=text(name,15,TEXT);copy.addView(title);copy.addView(text(detail,12,MUTED));row.addView(copy,new LayoutParams(0,-2,1));
        TextView mark=text(selected?"✓":"",16,PRIMARY);row.addView(mark,new LayoutParams(dp(24),-2));
        row.setOnClickListener(v->click.run());parent.addView(row,new LayoutParams(-1,-2));
    }
    private void selectSource(MiuixSheet sheet,String key,SourcePlugins.MusicFreeSource plugin){
        sheet.dismiss();if(scope.equals(key)&&plugin==null)return;
        scope=key;selectedPlugin=plugin;if(search!=null)start(search.word);else render();
    }
    private void historyEdit(String word,boolean remove){
        files.execute(()->{
            try{
                List<String> updated=store.updateSearchHistory(word,remove);
                activity.runOnUiThread(()->{if(!closed&&!activity.isDestroyed()){words=updated;render();}});
            }catch(Exception failure){activity.runOnUiThread(()->{
                if(!closed&&!activity.isDestroyed()){localNotice="搜索记录未能保存。";render();}
            });}
        });
    }
    private void confirmHistory(String word){
        new MiuixSheet.Builder(activity).setTitle(word.isEmpty()?"清空搜索记录？":"删除这条搜索记录？")
            .setNegativeButton("取消",null).setPositiveButton(word.isEmpty()?"清空":"删除",(d,w)->historyEdit(word,true)).create().show();
    }
    private void render(){
        boolean submitted=search!=null;controls.setVisibility(submitted?VISIBLE:GONE);tabStrip.setVisibility(submitted?VISIBLE:GONE);history.setVisibility(submitted?GONE:VISIBLE);sourceControl.setVisibility(submitted?VISIBLE:GONE);
        sourceNameText.setText(sourceName());sourceControl.setContentDescription("搜索来源："+sourceName());
        for(int i=0;i<tabs.length;i++){
            tabs[i].setTextColor(i==type?TEXT:MUTED);tabs[i].setTypeface(Typeface.create("sans-serif",i==type?Typeface.BOLD:Typeface.NORMAL));tabBars[i].setVisibility(i==type?VISIBLE:INVISIBLE);
        }
        if(submitted){
            hits=search.hits();StringBuilder line=new StringBuilder("「"+search.word+"」 · "+sourceName()+" · "+hits.size()+new String[]{" 首"," 位歌手"," 个歌单"}[type]);
            if(search.busy())line.append("\n正在查询来源…");
            if(search.hasFailures())line.append("\n").append(hits.isEmpty()?"搜索未完成：":"部分来源未返回：").append(search.error());
            if(hits.isEmpty()&&!search.busy()&&!search.hasFailures())line.append("\n没有找到结果，试试其他关键词或来源。");
            if(!localNotice.isEmpty())line.append("\n").append(localNotice);feedback.setText(line);
            retry.setVisibility(!search.busy()&&(search.hasFailures()||hits.isEmpty())?VISIBLE:GONE);retry.setText(search.hasFailures()?"重试失败来源":"重新查询");
            more.setVisibility(search.mayContinue()?VISIBLE:GONE);more.setEnabled(!search.busy());more.setText(search.busy()?"加载中…":"加载更多");
        }else{
            hits=Collections.emptyList();retry.setVisibility(GONE);more.setVisibility(GONE);
            history.removeAllViews();
            if(!words.isEmpty()){
                LinearLayout top=row();TextView label=text("最近搜索",20,TEXT);label.setAccessibilityHeading(true);top.addView(label,new LayoutParams(0,-2,1));
                LinearLayout chipWrap=column();List<LinearLayout> chipRows=new ArrayList<>();LinearLayout chipRow=row();LayoutParams firstRow=new LayoutParams(-1,dp(40));chipWrap.addView(chipRow,firstRow);chipRows.add(chipRow);int chipMax=getResources().getDisplayMetrics().widthPixels-dp(40),chipUsed=0;
                for(String word:words){TextView pick=text(word,14,TEXT);pick.setGravity(Gravity.CENTER);pick.setMinHeight(dp(40));pick.setPadding(dp(16),0,dp(16),0);pick.setBackground(shape(0xffe9ebf0,22));pick.setOnClickListener(v->{input.setText(word);submit();});pick.setOnLongClickListener(v->{confirmHistory(word);return true;});int chipWidth=dp(32)+(int)pick.getPaint().measureText(word);if(chipUsed>0&&chipUsed+chipWidth+dp(8)>chipMax){chipRow=row();LayoutParams crp=new LayoutParams(-1,dp(40));crp.topMargin=dp(8);chipWrap.addView(chipRow,crp);chipRows.add(chipRow);chipUsed=0;}LayoutParams cp=new LayoutParams(-2,dp(40));if(chipRow.getChildCount()>0)cp.setMarginStart(dp(8));chipRow.addView(pick,cp);chipUsed+=chipWidth+dp(8);}
                for(int i=3;i<chipRows.size();i++)chipRows.get(i).setVisibility(historyExpanded?VISIBLE:GONE);
                if(chipRows.size()>3){FrameLayout expand=iconButton(R.drawable.ic_chevron,historyExpanded?"收起最近搜索":"展开更多最近搜索",()->{historyExpanded=!historyExpanded;render();});expand.getChildAt(0).setRotation(historyExpanded?270:90);top.addView(expand,new LayoutParams(dp(36),dp(36)));}
                top.addView(textAction("清空",()->confirmHistory("")));history.addView(top);
                LayoutParams chipParams=new LayoutParams(-1,-2);chipParams.topMargin=dp(8);history.addView(chipWrap,chipParams);
            }
            LinearLayout hotHead=row();hotHead.setPadding(0,dp(18),0,dp(8));TextView hotTitle=text("推荐搜索",20,TEXT);hotTitle.setAccessibilityHeading(true);hotHead.addView(hotTitle,new LayoutParams(0,-2,1));hotHead.addView(text(recommendedTerms().isEmpty()?"推荐":"公开推荐",12,MUTED));history.addView(hotHead);
            LinearLayout hotCard=column();hotCard.setBackground(shape(SURFACE,16));String[][] hot=hotWords();
            for(int i=0;i<hot.length;i++){final String word=hot[i][0];final String note=hot[i][1];LinearLayout hotRow=row();hotRow.setMinimumHeight(dp(58));hotRow.setPadding(dp(16),dp(6),dp(16),dp(6));TextView num=text(String.valueOf(i+1),16,0xffb8432b);num.setGravity(Gravity.CENTER);hotRow.addView(num,new LayoutParams(dp(24),-2));TextView term=text(word,16,TEXT);hotRow.addView(term,new LayoutParams(0,-2,1));if(!note.isEmpty())hotRow.addView(text(note,12,MUTED));hotRow.setOnClickListener(v->{input.setText(word);submit();});hotCard.addView(hotRow,-1,-2);}
            history.addView(hotCard,-1,-2);
            feedback.setText(!localNotice.isEmpty()?localNotice:"输入歌曲、歌手或歌单；最近搜索可长按删除。");
        }
        rows.notifyDataSetChanged();
    }
    private List<String> recommendedTerms(){
        List<String> out=new ArrayList<>();if(recommended==null)return out;try{for(String word:recommended.get()){if(word==null)continue;String clean=word.trim();if(!clean.isEmpty()&&!out.contains(clean))out.add(clean);if(out.size()>=4)break;}}catch(Exception ignored){}return out;
    }
    private String[][] hotWords(){
        List<String> terms=recommendedTerms();String[][] fallback={{"向云端",""},{"梁博","歌手与作品"},{"海风","歌单"},{"如果有来生",""}};if(terms.isEmpty())return fallback;List<String[]> out=new ArrayList<>();for(String term:terms)out.add(new String[]{term,""});while(out.size()<4)out.add(fallback[out.size()]);return out.toArray(new String[0][]);
    }
    private final class SearchRow extends LinearLayout {
        final FrameLayout imageBox,action;
        final TextView placeholder,name,caption;
        final ImageView image,arrow;
        CatalogSearch.Hit bound;
        SearchRow(){
            super(activity);setGravity(Gravity.CENTER_VERTICAL);setPadding(dp(12),0,dp(4),0);setMinimumHeight(dp(72));
            imageBox=new FrameLayout(activity);imageBox.setClipToOutline(true);
            placeholder=text("",17,PRIMARY);placeholder.setGravity(Gravity.CENTER);imageBox.addView(placeholder,new FrameLayout.LayoutParams(-1,-1));
            image=new ImageView(activity);image.setScaleType(ImageView.ScaleType.CENTER_CROP);imageBox.addView(image,new FrameLayout.LayoutParams(-1,-1));addView(imageBox,new LayoutParams(dp(48),dp(48)));
            LinearLayout copy=column();copy.setPadding(dp(12),0,0,0);name=text("",16,TEXT);caption=text("",12,MUTED);
            for(TextView label:new TextView[]{name,caption}){label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);copy.addView(label);}
            addView(copy,new LayoutParams(0,-2,1));
            action=iconButton(R.drawable.ic_more,"曲目选项",()->open.accept(bound,true));arrow=(ImageView)action.getChildAt(0);addView(action,new LayoutParams(dp(44),dp(48)));
            setFocusable(true);setOnClickListener(v->open.accept(bound,false));
        }
        void bind(CatalogSearch.Hit hit,boolean first,boolean last){
            setBackground(shapeEdges(SURFACE,first,last));name.setText(hit.title);caption.setText(hit.caption);
            action.setVisibility(hit.track!=null&&hit.pluginResult!=null?GONE:VISIBLE);
            arrow.setImageResource(hit.track==null?R.drawable.ic_chevron:R.drawable.ic_more);action.setContentDescription(hit.track==null?"打开 "+hit.title:hit.title+"的歌曲操作");
            if(bound==hit)return;bound=hit;
            imageBox.setBackground(shape(TINT,8));image.setImageDrawable(null);placeholder.setText(hit.title.isEmpty()?"♪":hit.title.substring(0,hit.title.offsetByCodePoints(0,1)));
            Library.Track cover=hit.track==null?(hit.artwork.isEmpty()?null:Library.networkTrack("collection",hit.artwork,hit.title,"",0).withArtwork(hit.artwork)):hit.track;
            if(cover!=null)COVERS.execute(()->{Bitmap bitmap=ArtworkCache.get(activity).thumbnail(cover);post(()->{if(bound==hit&&!closed&&bitmap!=null)image.setImageBitmap(bitmap);});});
        }
    }
    private int dp(int n){return MiuixSheet.dp(this,n);}
    private LinearLayout row(){LinearLayout out=new LinearLayout(activity);out.setGravity(Gravity.CENTER_VERTICAL);return out;}
    private LinearLayout column(){LinearLayout out=new LinearLayout(activity);out.setOrientation(VERTICAL);return out;}
    private TextView text(String name,int size,int color){TextView out=new TextView(activity);out.setText(name);out.setTextSize(size);out.setTextColor(color);out.setIncludeFontPadding(false);if(size>=16)out.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return out;}
    private GradientDrawable shapeEdges(int color,boolean first,boolean last){
        GradientDrawable out=new GradientDrawable();out.setColor(color);float r=dp(12);
        out.setCornerRadii(new float[]{first?r:0,first?r:0,first?r:0,first?r:0,last?r:0,last?r:0,last?r:0,last?r:0});return out;
    }
    private GradientDrawable shape(int color,int radius){GradientDrawable out=new GradientDrawable();out.setColor(color);out.setCornerRadius(dp(radius));return out;}
    private ImageView icon(int drawable,int color){ImageView out=new ImageView(activity);out.setImageResource(drawable);out.setColorFilter(color);out.setScaleType(ImageView.ScaleType.FIT_CENTER);return out;}
    private FrameLayout iconButton(int drawable,String name,Runnable run){FrameLayout out=new FrameLayout(activity);out.setFocusable(true);out.setContentDescription(name);out.addView(icon(drawable,MUTED),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));out.setOnClickListener(v->run.run());return out;}
    private Button button(String name,Runnable run){Button out=new Button(activity);MiuixSheet.styleButton(out,false);out.setText(name);out.setOnClickListener(v->run.run());return out;}
    private Button textAction(String name,Runnable run){Button out=button(name,run);out.setTextColor(PRIMARY);out.setBackgroundColor(0);return out;}
}
