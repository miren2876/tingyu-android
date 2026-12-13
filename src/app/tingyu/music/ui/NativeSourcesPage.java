package app.tingyu.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.text.InputFilter;
import android.text.InputType;
import android.view.DragEvent;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Reads the actual source order and script state; the sandbox and its persisted data remain in SourcePlugins. */
final class NativeSourcesPage extends NativeBackupLayout {
    private final Activity activity;
    private final NativePageHost host;
    private final SourcePlugins sources;
    private final NativeSourceTools tools;
    private final NativeSourceFeeds feeds;
    private final Executor files;
    private final BiConsumer<NativeSourcesPage,SourcePlugins.EditTarget> pick;
    private final Consumer<Boolean> chrome;
    private final TextView title,tip,status;
    private final LinearLayout content;
    private String group="";
    private JSONArray channels=new JSONArray(),scripts=new JSONArray();
    private boolean originalFirst,cross,fuzzy,loaded,reading,installing;
    private int revision,importRead;
    private SourcePlugins.ImportReview review;
    private MiuixSheet reviewSheet,actionSheet;
    private SourcePlugins.EditTarget fileTarget;

    NativeSourcesPage(Activity activity,NativePageHost host,SourcePlugins sources,Executor files,BiConsumer<NativeSourcesPage,SourcePlugins.EditTarget> pick,Consumer<Boolean> chrome){
        super(activity,"设置",host::nativeBack);this.activity=activity;this.host=host;this.sources=sources;this.files=files;this.pick=pick;this.chrome=chrome;
        tools=new NativeSourceTools(activity,this,sources);feeds=new NativeSourceFeeds(activity,this,sources.subscriptions,files);
        title=heading("音乐源");title.setTextSize(32);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);append(body,title,0);
        tip=text("启用哪些来源、按什么顺序取流",14,MUTED);append(body,tip,10);
        status=note("正在读取音乐源…");status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);append(body,status,8);
        content=column();append(body,content,6);
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();reload();}
    @Override protected void onDetachedFromWindow(){revision++;importRead++;fileTarget=null;cancelReview();closeAction();super.onDetachedFromWindow();}
    boolean back(){
        if(group.isEmpty())return false;showGroup("");return true;
    }
    private void showGroup(String value){
        importRead++;fileTarget=null;cancelReview();closeAction();if(!installing)message("");
        group=value;utilityTitle(group.isEmpty()?"设置":"音乐源");
        body.setPadding(dp(16),dp(8),dp(16),dp(24));chrome.accept(false);render();
    }
    void message(String value){status.setText(value);status.setVisibility(value.isEmpty()?GONE:VISIBLE);}
    void changed(String value,boolean error){if(isAttachedToWindow()){message(error?"操作未完成，现有配置保持不变。":value);reload();}}
    void reload(){
        int ticket=++revision;reading=true;
        files.execute(()->{
            try{
                JSONObject snapshot=new JSONObject(sources.playbackSources());JSONArray order=snapshot.getJSONArray("rows"),catalog=new JSONArray(sources.catalog());
                boolean original=snapshot.optBoolean("originalFirst"),across=sources.crossSource(),match=sources.fuzzyMatch();
                activity.runOnUiThread(()->{
                    if(!isAttachedToWindow()||ticket!=revision)return;
                    reading=false;channels=order;scripts=catalog;originalFirst=original;cross=across;fuzzy=match;
                    if(!loaded&&"正在读取音乐源…".contentEquals(status.getText()))message("");loaded=true;render();
                });
            }catch(Exception failed){activity.runOnUiThread(()->{
                if(isAttachedToWindow()&&ticket==revision){reading=false;message("未能读取当前音源，原有配置未改动。");render();}
            });}
        });
    }
    private void render(){
        content.removeAllViews();boolean custom=!group.isEmpty();
        title.setText(custom?"自定义音源":"音乐源");tip.setText(custom?"导入、启用和排列 "+name(group)+" 脚本":"启用哪些来源、按什么顺序取流");
        if(!loaded){append(content,button("重新读取",0,false,this::reload),12);return;}
        if(custom)renderScripts();else renderOverview();
        if(custom)append(content,button("订阅与清单",0,false,feeds::manage),20);
    }
    private void renderOverview(){
        List<JSONObject> on=new ArrayList<>(),off=new ArrayList<>();
        for(int i=0;i<channels.length();i++){
            JSONObject row=channels.optJSONObject(i);if(row==null||!PlaybackOrder.SOURCES.contains(row.optString("id")))continue;
            (row.optBoolean("on")&&row.optInt("ready")>0?on:off).add(row);
        }
        sectionHead("已启用",on.size()+" 个 · 越靠前越优先");
        if(on.isEmpty())append(content,note("至少启用一个来源才能联网取流。"),8);else addChannels(on,true);
        sectionHead("已关闭",off.size()+" 个");
        if(off.isEmpty())append(content,note("没有关闭的来源。"),8);else addChannels(off,false);
        append(content,note("同一音质按此顺序取流，全部失败才降档。酷狗、酷我、咪咕仍可搜索，通过支持它们的脚本取流。"),12);
        LinearLayout preferences=card();addToggle(preferences,"允许跨平台换源",cross,sources::setCrossSource);divider(preferences);
        addToggle(preferences,"模糊匹配（视频源）",fuzzy,sources::setFuzzyMatch);append(content,preferences,8);
        append(content,note("关闭跨平台换源时仅尝试歌曲原平台及匹配该平台的脚本。模糊匹配可能选中不同录音。"),10);
    }
    private void sectionHead(String title,String detail){
        LinearLayout head=row();head.addView(heading(title),new LayoutParams(0,-2,1));head.addView(note(detail));append(content,head,18);
    }
    private void addChannels(List<JSONObject> rows,boolean enabled){
        LinearLayout box=card();box.setPadding(dp(12),0,dp(8),0);
        List<String> dragIds=new ArrayList<>();List<View> dragLines=new ArrayList<>();
        for(int i=0;i<rows.size();i++){
            if(i>0)divider(box);JSONObject row=rows.get(i);String id=row.optString("id"),label=name(id);int ready=row.optInt("ready");boolean custom=custom(id);
            LinearLayout line=row();line.setMinimumHeight(dp(64));line.setPadding(0,dp(4),0,dp(4));
            if(enabled){TextView index=text(String.valueOf(i+1),13,MUTED);index.setGravity(Gravity.CENTER);line.addView(index,new LayoutParams(dp(22),dp(32)));}
            TextView badge=text(badge(id),13,PRIMARY);badge.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));badge.setGravity(Gravity.CENTER);badge.setBackground(shape(0xffdbe8ff,10));
            LayoutParams bp=new LayoutParams(dp(36),dp(36));bp.setMarginEnd(dp(10));line.addView(badge,bp);
            LinearLayout copy=column();line.addView(copy,new LayoutParams(0,-2,1));TextView nameView=text(label,15,TEXT);nameView.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));copy.addView(nameView);
            append(copy,note(custom?ready+" 个启用 · 管理 ›":"官方"),2);
            if(custom){copy.setFocusable(true);copy.setOnClickListener(v->showGroup(id));line.setFocusable(true);line.setOnClickListener(v->showGroup(id));}
            MiuixSwitch control=new MiuixSwitch(activity);control.setChecked(enabled);control.setEnabled(ready>0);
            control.setContentDescription(label+(enabled?"，已启用":"，已关闭"));
            control.setOnChange(value->sources.enableSource(id,value));
            line.addView(control,new LayoutParams(dp(44),dp(44)));
            box.addView(line,new LayoutParams(-1,-2));dragIds.add(id);dragLines.add(line);
        }dragOrder(box,dragIds,dragLines,enabled?sources::moveSource:sources::moveSourceDisabled);append(content,box,8);
    }
    private void renderScripts(){
        List<JSONObject> rows=new ArrayList<>();int enabled=0;String mode=PlaybackOrder.MF.equals(group)?"musicfree":"lx";
        for(int i=0;i<scripts.length();i++){
            JSONObject row=scripts.optJSONObject(i);if(row!=null&&mode.equals(row.optString("mode"))&&SourcePlugins.scriptId(row.optString("id"))){rows.add(row);if(row.optBoolean("active"))enabled++;}
        }
        LinearLayout add=row();add.setBackground(shape(0xffdbe8ff,20));add.setMinimumHeight(dp(72));add.setPadding(dp(12),dp(10),dp(12),dp(10));
        sourceBadge(add,"+",SURFACE);copy(add,"添加自定义音源","在线地址或本地文件 · 已添加 "+rows.size()+" 个");
        add.addView(icon(R.drawable.ic_chevron,MUTED),new LayoutParams(dp(20),dp(20)));add.setFocusable(true);add.setOnClickListener(v->importMenu());add.setEnabled(!installing);
        append(content,add,15);
        LinearLayout head=row();head.addView(heading("我的音源"),new LayoutParams(0,-2,1));head.addView(note(enabled+" / "+rows.size()+" 已启用"));append(content,head,20);
        if(rows.isEmpty()){append(content,note("这里还没有脚本。可先选择一个信任的 JS 脚本预览。"),10);return;}
        LinearLayout box=card();box.setPadding(dp(12),0,dp(12),0);
        List<String> dragIds=new ArrayList<>();List<View> dragLines=new ArrayList<>();
        for(int i=0;i<rows.size();i++){
            if(i>0)divider(box);JSONObject script=rows.get(i);String id=script.optString("id"),label=script.optString("name","JS 音源");boolean on=script.optBoolean("active");
            LinearLayout line=row();line.setPadding(0,dp(10),0,dp(10));line.setMinimumHeight(dp(72));
            sourceBadge(line,"</>",0xffdbe8ff);
            LinearLayout copy=copy(line,label,scriptMeta(script));copy.setFocusable(true);copy.setOnClickListener(v->details(id));
            line.addView(toggle(label,on,true,value->sources.enableScript(id,value)));line.setFocusable(true);line.setOnClickListener(v->details(id));box.addView(line,new LayoutParams(-1,-2));dragIds.add(id);dragLines.add(line);
        }dragOrder(box,dragIds,dragLines,sources::moveScriptAny);append(content,box,10);
        append(content,note("长按脚本上下拖动排序。关闭时保留脚本与配置。"),12);
        for(int i=0;i<channels.length();i++){JSONObject row=channels.optJSONObject(i);if(row!=null&&group.equals(row.optString("id"))&&!row.optBoolean("on")){
            append(content,note("此来源组已关闭；脚本设置保留，暂不参与自动取流。"),8);break;
        }}
    }
    private String scriptMeta(JSONObject script){
        List<String> parts=new ArrayList<>();for(String key:new String[]{"version","author","platform"}){
            String text=Library.label(script.optString(key),"",80);if(!text.isEmpty())parts.add(text);
        }
        parts.add(script.optBoolean("local")?"本地脚本":"已导入脚本");
        JSONArray providers=script.optJSONArray("providers");
        for(int i=0;providers!=null&&i<providers.length();i++){JSONObject provider=providers.optJSONObject(i);
            if(provider==null)continue;String kind=PlatformBrowse.kind(provider.optString("key"));
            if(!kind.isEmpty()&&PlatformCatalog.valid(kind))parts.add(PlatformCatalog.name(kind));
        }return String.join(" · ",parts);
    }
    private void sourceBadge(LinearLayout target,String value,int color){
        TextView glyph=text(value,17,PRIMARY);glyph.setGravity(Gravity.CENTER);glyph.setBackground(shape(color,12));glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LayoutParams position=new LayoutParams(dp(40),dp(40));position.setMarginEnd(dp(10));target.addView(glyph,position);
    }
    void details(String id){
        if(installing||!isAttachedToWindow())return;
        cancelReview();int ticket=++importRead;message("正在读取脚本详情…");
        sources.readEditTarget(id,(target,error)->activity.runOnUiThread(()->{
            if(!isAttachedToWindow()||ticket!=importRead||activity.isDestroyed())return;
            if(target==null){message(error);return;}message("");showDetails(target);
        }));
    }
    private void showDetails(SourcePlugins.EditTarget target){
        JSONObject script=target.view;LinearLayout box=column();box.addView(note(scriptMeta(script)));
        String description=Library.label(script.optString("description"),"",300);if(!description.isEmpty())append(box,note(description),8);
        JSONArray hosts=script.optJSONArray("hosts");List<String> names=new ArrayList<>();for(int i=0;hosts!=null&&i<hosts.length();i++)names.add(hosts.optString(i));
        String scope=names.isEmpty()?"无":String.join("、",names);
        append(box,note(script.optBoolean("allowDomains")?"按现有沙箱规则校验的域名范围："+scope:
            "此脚本沿用原有规则；可收紧至已列域名："+scope+"。"),10);
        String name=script.optString("name","JS 音源"),updateHost=script.optString("updateHost");int rank=script.optInt("playOrder",-1);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(name).setView(box).setNegativeButton("关闭",null).create();
        append(box,note(rank<0?"启用后可在「我的音源」长按拖动排序":"第 "+(rank+1)+" 位 · 共 "+target.activeCount+" 个启用 · 长按拖动排序"),12);
        append(box,button("测试取流",0,false,()->tools.test(target)),8);
        if(!script.optString("homepage").isEmpty())append(box,button("脚本主页 · "+script.optString("homepage"),0,false,()->openHomepage(target)),8);
        if(script.optBoolean("allowDomains")){
            append(box,button("编辑域名白名单…",0,false,()->editDomains(target)),8);
            append(box,button("关闭域名限制",0,false,()->mutate("正在关闭域名限制…",done->sources.setAllowDomains(target.id,false,done))),8);
        }else append(box,button("设置域名白名单…",0,false,()->editDomains(target)),8);
        if("musicfree".equals(script.optString("mode")))append(box,button("插件变量",0,false,()->tools.variables(target)),8);
        if(!updateHost.isEmpty()){
            append(box,note("更新来源："+updateHost+" · 检查时只读取版本，不运行脚本。"),10);
            append(box,button("检查更新",0,false,()->{sheet.dismiss();beginRead(done->sources.prepareUpdate(target,done));}),8);
        }
        append(box,button(updateHost.isEmpty()?"设置更新链接":"修改更新链接",0,false,()->{sheet.dismiss();editUpdateLink(target);}),8);
        append(box,button("选择本地文件替换",0,false,()->{sheet.dismiss();pick.accept(this,target);}),8);
        Button remove=button("移除音源…",0,false,()->{sheet.dismiss();confirmRemove(target);});remove.setTextColor(0xffa92327);append(box,remove,12);
        showAction(sheet);
    }
    private void openHomepage(SourcePlugins.EditTarget target){
        String url=sources.homepage(target);if(url.isEmpty()){message("主页不可用或脚本已变化。");return;}
        try{activity.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse(url)));}
        catch(RuntimeException failure){message("设备没有可打开网页的应用。");}
    }
    private void editDomains(SourcePlugins.EditTarget target){
        JSONArray hosts=target.view.optJSONArray("hosts");StringBuilder current=new StringBuilder();for(int i=0;hosts!=null&&i<hosts.length();i++){String host=hosts.optString(i);if(!host.isEmpty()){if(current.length()>0)current.append("\n");current.append(host);}}
        EditText input=new EditText(activity);input.setHint("每行一个域名，例如 api.example.com");input.setSingleLine(false);input.setMinLines(4);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);input.setText(current.toString());input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4096)});
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("域名白名单").setView(input).setNegativeButton("取消",null).setPositiveButton("保存并开启",null).create();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String raw=input.getText().toString().trim();if(raw.isEmpty()){input.setError("至少填写一个域名。");return;}sheet.dismiss();mutate("正在保存域名白名单…",done->sources.setDomains(target.id,raw,done));
        });showAction(sheet);
    }
    private void confirmDomainLimit(SourcePlugins.EditTarget target){
        TextView warning=note("仅保留此脚本现有域名范围，不添加任何域名。限制后，未声明的站点可能无法播放。" );
        showAction(new MiuixSheet.Builder(activity).setTitle("限制脚本访问范围？").setView(warning).setNegativeButton("取消",null)
            .setPositiveButton("确认限制",(d,w)->mutate("正在保存域名限制…",done->sources.restrictDomains(target,done))).create());
    }
    private void editUpdateLink(SourcePlugins.EditTarget target){
        EditText input=new EditText(activity);input.setHint("发布者的公开 HTTPS 文件地址");input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("设置更新链接").setView(input)
            .setNegativeButton("取消",null).setPositiveButton("保存链接",null).create();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            if(installing||!isAttachedToWindow())return;String url=input.getText().toString().trim();
            try{SourceVersions.url(url);}catch(Exception invalid){input.setError("只接受无账号、无参数的公开 HTTPS 文件地址。");return;}
            sheet.dismiss();mutate("正在保存更新链接…",done->sources.setUpdateUrl(target,url,done));
        });showAction(sheet);
    }
    private void confirmRemove(SourcePlugins.EditTarget target){
        String name=target.view.optString("name","JS 音源"),version=target.view.optString("version");
        TextView warning=note(name+(version.isEmpty()?"":" · "+version)+"\n仅移除这个本机脚本及其本机变量和顺序记录。已导入的歌单、下载和原音频会保留。");
        showAction(new MiuixSheet.Builder(activity).setTitle("移除此音源？").setView(warning).setNegativeButton("取消",null)
            .setPositiveButton("确认移除",(d,w)->mutate("正在移除脚本…",done->sources.remove(target,done))).create());
    }
    private void mutate(String label,Consumer<BiConsumer<Boolean,String>> task){
        if(installing||!isAttachedToWindow())return;
        installing=true;message(label);task.accept((ok,result)->activity.runOnUiThread(()->{
            installing=false;if(isAttachedToWindow()){message(result);reload();}
        }));
    }
    boolean actionCurrent(MiuixSheet sheet){return isAttachedToWindow()&&actionSheet==sheet&&sheet.isShowing()&&!activity.isDestroyed();}
    void showAction(MiuixSheet sheet){showAction(sheet,()->{});}
    void showAction(MiuixSheet sheet,Runnable dismissed){
        closeAction();actionSheet=sheet;sheet.setOnDismissListener(d->{if(actionSheet==sheet)actionSheet=null;dismissed.run();});sheet.show();
    }
    private void closeAction(){MiuixSheet shown=actionSheet;actionSheet=null;if(shown!=null)shown.dismiss();}
    private void addToggle(LinearLayout target,String label,boolean state,Consumer<Boolean> set){
        LinearLayout row=row();row.setMinimumHeight(dp(48));row.addView(text(label,14,TEXT),new LayoutParams(0,-2,1));row.addView(toggle(label,state,true,set),new LayoutParams(dp(44),dp(44)));target.addView(row);
    }
    private MiuixSwitch toggle(String label,boolean on,boolean enabled,Consumer<Boolean> change){
        MiuixSwitch control=new MiuixSwitch(activity);control.setChecked(on);control.setContentDescription(label);
        control.setEnabled(enabled&&!reading);control.setOnChange(value->{
            if(!isAttachedToWindow())return;
            control.setChecked(on);control.setEnabled(false);message("正在保存…");change.accept(value);
        });return control;
    }
    private LinearLayout copy(LinearLayout row,String title,String value){
        LinearLayout view=column();view.setPadding(0,0,dp(6),0);view.addView(heading(title));append(view,note(value),4);row.addView(view,new LayoutParams(0,-2,1));return view;
    }
    private void dragOrder(LinearLayout box,List<String> ids,List<View> lines,java.util.function.BiConsumer<String,Integer> move){
        if(ids.size()<2||lines.size()!=ids.size())return;int[] target={-1};boolean[] after={false};List<View> markers=new ArrayList<>();
        for(int i=0;i<lines.size();i++){
            final String id=ids.get(i);final View line=lines.get(i);line.setTag(id);
            View marker=new View(activity);marker.setBackgroundColor(PRIMARY);marker.setVisibility(View.GONE);((android.view.ViewGroup)line).getOverlay().add(marker);markers.add(marker);
            bindLongPress(line,line,id);
        }
        box.setOnDragListener((v,event)->{if(!(event.getLocalState() instanceof String))return false;String from=(String)event.getLocalState();if(!ids.contains(from))return false;
            switch(event.getAction()){case DragEvent.ACTION_DRAG_STARTED:return true;case DragEvent.ACTION_DRAG_LOCATION:target[0]=dragIndex(lines,event.getY());after[0]=dropAfter(lines,target[0],event.getY());highlight(lines,markers,target[0],after[0]);return true;case DragEvent.ACTION_DROP:int to=dragIndex(lines,event.getY());boolean dropAfter=dropAfter(lines,to,event.getY());int fromIndex=ids.indexOf(from);int dest=fromIndex==to?to:dropAfter?(fromIndex<to?to:Math.min(lines.size()-1,to+1)):(fromIndex<to?Math.max(0,to-1):to);int delta=dest-fromIndex;highlight(lines,markers,-1,false);if(delta!=0){message("正在保存顺序…");move.accept(from,delta);}return true;case DragEvent.ACTION_DRAG_ENDED:highlight(lines,markers,-1,false);return true;default:return true;}
        });
    }
    private void bindLongPress(View root,View shadow,String id){
        root.setOnLongClickListener(v->{if(reading)return false;return shadow.startDragAndDrop(ClipData.newPlainText("source-order",id),new View.DragShadowBuilder(shadow),id,0);});
        if(root instanceof android.view.ViewGroup){android.view.ViewGroup group=(android.view.ViewGroup)root;for(int i=0;i<group.getChildCount();i++){View child=group.getChildAt(i);if(child instanceof LinearLayout)bindLongPress(child,shadow,id);}}
    }
    private int dragIndex(List<View> lines,float y){if(lines.isEmpty())return -1;for(int i=0;i<lines.size();i++){View line=lines.get(i);if(y<line.getTop())return i;if(y<=line.getBottom())return i;}return lines.size()-1;}
    private boolean dropAfter(List<View> lines,int at,float y){return at>=0&&at<lines.size()&&y>=lines.get(at).getTop()+lines.get(at).getHeight()/2f;}
    private void highlight(List<View> lines,List<View> markers,int at,boolean after){for(int i=0;i<lines.size();i++){View line=lines.get(i);line.setBackgroundColor(i==at?0xffe8efff:0);View marker=markers.get(i);marker.setVisibility(i==at?View.VISIBLE:View.GONE);if(i==at){int h=dp(3),top=after?Math.max(0,line.getHeight()-h):0;marker.layout(0,top,line.getWidth(),top+h);}}}
    private void addOrder(LinearLayout row,String name,int at,int count,Consumer<Integer> move){
        LinearLayout actions=row();
        for(int delta:new int[]{-1,1}){
            android.widget.ImageButton arrow=new android.widget.ImageButton(activity);
            arrow.setImageResource(R.drawable.ic_chevron);arrow.setColorFilter(MUTED);arrow.setRotation(delta<0?-90:90);
            arrow.setBackgroundColor(0);arrow.setPadding(0,0,0,0);
            arrow.setContentDescription((delta<0?"上移 ":"下移 ")+name);
            arrow.setEnabled(!reading&&at>=0&&at+delta>=0&&at+delta<count);
            arrow.setOnClickListener(v->{if(isAttachedToWindow()){message("正在保存顺序…");move.accept(delta);}});
            actions.addView(arrow,new LayoutParams(dp(32),dp(40)));
        }
        row.addView(actions,new LayoutParams(dp(64),dp(44)));
    }
    private static String badge(String id){
        if(PlaybackOrder.LX.equals(id))return "LX";if(PlaybackOrder.MF.equals(id))return "MF";
        if(PlaybackOrder.OFFICIAL.equals(id))return "官";
        if("tx".equals(id)||"qq".equals(id))return "QQ";
        String code=PlatformBrowse.code(id);return "tx".equals(code)?"QQ":code.isEmpty()?id.toUpperCase(java.util.Locale.ROOT):code.toUpperCase(java.util.Locale.ROOT);
    }
    private void importMenu(){
        if(installing)return;LinearLayout options=column();
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("添加自定义音源").setView(options).setNegativeButton("取消",null).create();
        append(options,button("公开 HTTPS 脚本链接",0,false,()->{sheet.dismiss();askLink();}),0);
        append(options,button("选择本地 JS 或 JSON",0,false,()->{sheet.dismiss();pick.accept(this,null);}),8);
        append(options,button("在线订阅或音源清单",0,false,feeds::online),8);showAction(sheet);
    }
    private void askLink(){
        EditText address=new EditText(activity);address.setHint("HTTPS 脚本直链");address.setSingleLine(true);
        address.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);address.setFilters(new InputFilter[]{new InputFilter.LengthFilter(2048)});
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("在线添加 JS 音源").setView(address).setNegativeButton("取消",null).setPositiveButton("读取预览",null).create();
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String link=address.getText().toString().trim();if(!link.startsWith("https://")){address.setError("请输入公开 HTTPS 脚本直链。");return;}
            sheet.dismiss();beginRead(done->sources.prepareLink(link,done));
        });sheet.show();
    }
    int beginFilePick(SourcePlugins.EditTarget target){
        if(installing||group.isEmpty()||!isAttachedToWindow())return 0;
        cancelReview();fileTarget=target;message(target==null?"等待选择本地脚本…":"等待选择替换文件…");return ++importRead;
    }
    boolean acceptsFile(int ticket){return ticket>0&&ticket==importRead&&!installing&&isAttachedToWindow();}
    void previewFile(int ticket,String text){if(acceptsFile(ticket)){
        SourcePlugins.EditTarget target=fileTarget;fileTarget=null;String clean=text.trim();
        if(target==null&&(clean.startsWith("{")||clean.startsWith("["))){importRead++;cancelReview();feeds.file(text);}
        else beginRead(done->sources.prepareFile(text,target,done));
    }}
    private void beginRead(Consumer<BiConsumer<SourcePlugins.ImportReview,String>> read){
        if(installing||group.isEmpty()||!isAttachedToWindow())return;cancelReview();int ticket=++importRead;message("正在读取并生成预览，不运行脚本。" );
        read.accept((draft,error)->activity.runOnUiThread(()->{
            if(!isAttachedToWindow()||ticket!=importRead||activity.isDestroyed()){if(draft!=null)draft.cancel();return;}
            if(draft==null){message(error);return;}showReview(draft);
        }));
    }
    private void showReview(SourcePlugins.ImportReview draft){
        review=draft;LinearLayout box=column();String operation=draft.update?"更新":draft.replacing?"替换":"导入";
        box.addView(heading(draft.replacing?draft.name:name(PlaybackOrder.LX.equals(draft.mode)?PlaybackOrder.LX:PlaybackOrder.MF)+" · "+draft.origin));
        if(draft.replacing)append(box,note("当前："+(draft.from.isEmpty()?"无版本声明":draft.from)+" · 新脚本："+(draft.version.isEmpty()?"无版本声明":draft.version)),8);
        append(box,note("校验使用的域名范围："+(draft.hosts.isEmpty()?"无需联网":String.join("、",draft.hosts))+"（沿用现有沙箱的域名匹配规则）"),8);
        append(box,note("SHA-256："+draft.hash),8);
        append(box,note(draft.replacing?"确认后才隔离校验，失败保留旧脚本。开关、顺序及域名配置不变。\n"+
            (draft.update?"仅保留同一更新来源下兼容的变量。":"替换后的代码若有变化，原有本机变量可能需要重新设置。"):
            "确认后才由隔离环境校验。新脚本导入后保持关闭；启用前请核对来源。"),12);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("确认"+operation+" JS 音源").setView(box).setNegativeButton("取消",null)
            .setPositiveButton("确认"+operation,null).create();reviewSheet=sheet;message("预览完成，尚未运行脚本。");
        sheet.setOnDismissListener(d->{draft.cancel();if(review==draft){review=null;reviewSheet=null;if(!installing&&isAttachedToWindow())message(draft.replacing?"已取消，原脚本未改动。":"未导入脚本。");}});
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            if(review!=draft||installing||!isAttachedToWindow())return;v.setEnabled(false);
            mutate("正在隔离校验…",done->sources.install(draft,done));sheet.dismiss();
        });sheet.show();
    }
    private void cancelReview(){if(review!=null)review.cancel();if(reviewSheet!=null)reviewSheet.dismiss();review=null;reviewSheet=null;}
    private static boolean custom(String id){return PlaybackOrder.LX.equals(id)||PlaybackOrder.MF.equals(id);}
    private static String name(String id){
        if(PlaybackOrder.LX.equals(id))return "洛雪";if(PlaybackOrder.MF.equals(id))return "MusicFree";
        return PlatformCatalog.name(PlatformBrowse.kind(id));
    }
}
