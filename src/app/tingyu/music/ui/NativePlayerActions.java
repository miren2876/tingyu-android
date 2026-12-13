package app.tingyu.music;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputFilter;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.json.JSONArray;
import org.json.JSONObject;

final class NativePlayerActions {
    private static final int TEXT=0xfff2f6f7,MUTED=0xffb4c3d6,TINT=0xff263454,ACTIVE=0xff314c76;
    private final Activity activity;
    private final Library library;
    private final LibraryStateStore store;
    private final SourcePlugins plugins;
    private final Executor files;
    private final Predicate<NativePlayerPage> visible;
    private final Runnable changed;
    private final Consumer<String> notice;
    private final Supplier<List<Library.Track>> searchTracks;
    private final Consumer<Runnable> migrateGroups;
    private boolean editingGroup;
    private final Map<String,String> sourceNames=new LinkedHashMap<>();
    private NativePlayerPage page;
    private MiuixSheet sheet;
    private Library.Track track;
    private PlayerAudioChoices.Frame frame=new PlayerAudioChoices.Frame(new JSONObject());
    private boolean liked,knownLike;
    private String saving="";
    private long likesRead;

    NativePlayerActions(Activity activity,Library library,LibraryStateStore store,SourcePlugins plugins,Executor files,
                        Predicate<NativePlayerPage> visible,Runnable changed,Consumer<String> notice,
                        Supplier<List<Library.Track>> searchTracks,Consumer<Runnable> migrateGroups){
        this.activity=activity;this.library=library;this.store=store;this.plugins=plugins;this.files=files;
        this.visible=visible;this.changed=changed;this.notice=notice;this.searchTracks=searchTracks;this.migrateGroups=migrateGroups;
    }
    void attach(NativePlayerPage view){close();page=view;}
    void close(){dismiss();page=null;track=null;frame=new PlayerAudioChoices.Frame(new JSONObject());knownLike=false;liked=false;likesRead++;}
    void bind(NativePlayerPage view,Library.Track song,JSONObject snapshot){
        if(view!=page||!showing())return;
        PlayerAudioChoices.Frame next=new PlayerAudioChoices.Frame(snapshot);
        boolean changedTrack=!frame.id.equals(next.id),newSource=!frame.source.equals(next.source);
        if(changedTrack||!frame.run.equals(next.run))dismiss();
        frame=next;track=song;paintAudio();
        if(changedTrack){knownLike=false;liked=false;paintCollection();refreshCollection();}else paintCollection();
        if(newSource){
            String script=PlayerAudioChoices.pluginId(next.source);
            if(!script.isEmpty()&&!sourceNames.containsKey(script))files.execute(()->{
                String label=plugins.displayName(script);ui(()->{sourceNames.put(script,label);if(showing()&&frame.source.equals(next.source))paintAudio();});
            });
        }
    }
    private boolean showing(){return page!=null&&!activity.isFinishing()&&!activity.isDestroyed()&&visible.test(page);}
    private void ui(Runnable run){activity.runOnUiThread(()->{if(!activity.isDestroyed()&&!activity.isFinishing())run.run();});}
    private void dismiss(){if(sheet!=null){sheet.dismiss();sheet=null;}}
    private boolean current(PlayerAudioChoices.Frame expected){
        if(!showing())return false;
        String latest=PlaybackService.stateText();
        if(latest==null)return expected.run.isEmpty()&&expected.id.equals(frame.id);
        try{
            PlayerAudioChoices.Frame now=new PlayerAudioChoices.Frame(new JSONObject(latest));
            return expected.id.isEmpty()?now.id.isEmpty()&&expected.run.equals(now.run):expected.same(now);
        }catch(org.json.JSONException invalid){return false;}
    }
    private boolean accepts(MiuixSheet dialog,PlayerAudioChoices.Frame expected){return sheet==dialog&&dialog.isShowing()&&current(expected);}
    private String name(String value){return PlayerAudioChoices.sourceName(value,sourceNames.getOrDefault(PlayerAudioChoices.pluginId(value),""));}
    private void paintAudio(){if(showing())page.audioState(frame,PlayerAudioChoices.sourceLabel(frame,track,sourceNames.getOrDefault(PlayerAudioChoices.pluginId(frame.source),"")));}
    private void paintCollection(){if(showing())page.collectionState(PlaylistImporter.playbackSavable(track),knownLike,liked,!saving.isEmpty());}
    void refreshCollection(){
        if(!showing()||!PlaylistImporter.playbackSavable(track)){paintCollection();return;}
        String id=frame.id;NativePlayerPage target=page;long token=++likesRead;
        files.execute(()->{
            try{boolean saved=store.isLiked(id);ui(()->{if(showing()&&page==target&&id.equals(frame.id)&&token==likesRead){knownLike=true;liked=saved;paintCollection();}});}
            catch(Exception ignored){ui(()->{if(page==target&&id.equals(frame.id)&&token==likesRead){knownLike=false;paintCollection();}});}
        });
    }
    void sources(){
        if(!showing())return;
        PlayerAudioChoices.Frame expected=frame;Library.Track target=track;
        LinearLayout body=column();TextView status=text("正在读取已启用的音源…",14,MUTED);status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);
        if(target!=null)body.addView(text(target.title+" · "+target.artist,14,MUTED));body.addView(status);
        MiuixSheet panel=show("选择音源",body,true);
        files.execute(()->{
            try{
                Map<String,Library.Track> options=new LinkedHashMap<>();JSONArray keys=PlaybackService.sourceChoices(activity,plugins,target);
                for(int i=0;i<keys.length();i++)options.put(keys.optString(i),null);
                Map<String,Library.Track> linked=new LinkedHashMap<>();String revision=null;
                if(PlatformCatalog.isReference(target))try{
                    JSONArray groups=store.sourceGroups();
                    if(groups!=null){
                        revision=groups.toString();
                        for(String id:TrackSourceGroups.members(groups,target.id))if(!id.equals(target.id)){
                            Library.Track other=library.find(id);linked.put(id,other);
                            if(!TrackSourceGroups.sameRecording(target,other))continue;
                            String key="native:"+PlatformBrowse.code(other.kind);JSONArray optionsForVersion=PlaybackService.sourceChoices(activity,plugins,other);
                            for(int i=0;i<optionsForVersion.length();i++)if(key.equals(optionsForVersion.optString(i))&&options.get(key)==null){options.put(key,other);break;}
                        }
                    }
                }catch(Exception unavailable){}
                String groupRevision=revision;Map<String,String> labels=new LinkedHashMap<>();
                String preferred=PlaybackService.preferredSource(activity);
                for(int i=0;i<keys.length();i++){String key=keys.optString(i),id=PlayerAudioChoices.pluginId(key);if(!id.isEmpty())labels.put(id,plugins.displayName(id));}
                ui(()->{
                    if(!accepts(panel,expected))return;sourceNames.putAll(labels);paintAudio();
                    String actual=name(frame.source);status.setText(actual.isEmpty()?"":("当前音源："+actual));
                    status.setVisibility(actual.isEmpty()?TextView.GONE:TextView.VISIBLE);
                    MiuixSwitch remember=new MiuixSwitch(activity);remember.setContentDescription("以后先放这个平台");
                    LinearLayout preference=row();preference.setGravity(Gravity.CENTER_VERTICAL);preference.setMinimumHeight(dp(52));preference.setPadding(dp(12),0,dp(8),0);
                    LinearLayout preferenceCopy=column();preferenceCopy.addView(text("以后先放这个平台",15,TEXT));preferenceCopy.addView(text("换源模式改成「首选平台」，可在播放与换源里改回",12,MUTED));preference.addView(preferenceCopy,new LinearLayout.LayoutParams(0,-2,1));preference.addView(remember,new LinearLayout.LayoutParams(dp(44),dp(44)));
                    List<Map.Entry<String,Library.Track>> alternatives=new ArrayList<>();Map<String,TextView> probeViews=new LinkedHashMap<>();Map<String,String> probeBases=new LinkedHashMap<>();Map<String,Library.Track> probeAlternates=new LinkedHashMap<>();int count=0;
                    for(Map.Entry<String,Library.Track> option:options.entrySet()){
                        String key=option.getKey(),label=name(key);Library.Track alternate=option.getValue();if(label.isEmpty())continue;
                        if(alternate!=null){alternatives.add(option);continue;}
                        count++;
                        boolean selected=key.equals(PlayerAudioChoices.optionKey(frame.source));
                        boolean pinned=key.equals(preferred);
                        String detail=selected?"当前来源 · "+PlayerAudioChoices.qualityLabel(frame.tier):"lx".equals(key)?"按已启用的洛雪脚本顺序解析":"mf".equals(key)?"按已启用的 MusicFree 插件解析":"原生平台 · 尝试查找同一录音";
                        TextView probeView=sourceChoice(body,key,label,detail,selected,pinned,true,()->{
                            if(!accepts(panel,expected))return;
                            if(!PlaybackService.selectSource(expected.id,expected.run,key,null,remember.isChecked())&&!PlaybackService.selectSource(expected.id,key,null,remember.isChecked())&&!PlaybackService.selectSourceCurrent(key,null,remember.isChecked())){
                                Diagnostics.log("source-select","failed id="+expected.id+" key="+key+" run="+expected.run);
                                status.setVisibility(TextView.VISIBLE);status.setText("此音源当前无法切换，请检查网络或音源设置。");return;
                            }
                            Diagnostics.log("source-select","ok key="+key);
                            dismiss();
                        });probeViews.put(key,probeView);probeBases.put(key,detail);probeAlternates.put(key,null);
                    }
                    if(!alternatives.isEmpty()){
                        LinearLayout altHead=row();altHead.setGravity(Gravity.CENTER_VERTICAL);altHead.setMinimumHeight(dp(52));altHead.setPadding(dp(12),0,dp(8),0);
                        TextView altTitle=text("其他版本 · "+alternatives.size(),14,TEXT);altTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);altHead.addView(altTitle,new LinearLayout.LayoutParams(0,-2,1));
                        ImageView altArrow=new ImageView(activity);altArrow.setImageResource(R.drawable.ic_chevron);altArrow.setColorFilter(MUTED);altArrow.setRotation(90);altHead.addView(altArrow,new LinearLayout.LayoutParams(dp(18),dp(18)));
                        LinearLayout altBox=column();altBox.setVisibility(android.view.View.GONE);
                        for(Map.Entry<String,Library.Track> option:alternatives){
                            String key=option.getKey(),label=name(key);Library.Track alternate=option.getValue();
                            boolean selected=key.equals(PlayerAudioChoices.optionKey(frame.source));
                            String detail=PlatformCatalog.name(alternate.kind)+" · 本机关联"+(alternate.duration>0?" · "+NativePlayerPage.clock(alternate.duration):"");
                            TextView probeView=sourceChoice(altBox,key,label,detail,selected,false,true,()->{
                                if(!accepts(panel,expected))return;
                                if(!PlaybackService.selectSource(expected.id,expected.run,key,alternate,remember.isChecked())&&!PlaybackService.selectSource(expected.id,key,alternate,remember.isChecked())&&!PlaybackService.selectSourceCurrent(key,alternate,remember.isChecked())){Diagnostics.log("source-select","failed alternate key="+key+" id="+expected.id);status.setVisibility(TextView.VISIBLE);status.setText("此版本当前无法切换。");return;}
                                dismiss();
                            });probeViews.put(key,probeView);probeBases.put(key,detail);probeAlternates.put(key,alternate);
                        }
                        altHead.setOnClickListener(v->{boolean show=altBox.getVisibility()!=android.view.View.VISIBLE;altBox.setVisibility(show?android.view.View.VISIBLE:android.view.View.GONE);altArrow.setRotation(show?270:90);});
                        add(body,altHead,8);add(body,altBox,0);
                    }
                    for(String key:probeViews.keySet())probeAvailability(panel,expected,probeViews.get(key),probeBases.get(key),key,probeAlternates.get(key));
                    if(count>0||!alternatives.isEmpty()){
                        if(expected.run.isEmpty())add(body,text("请先开始播放，再为这首歌切换音源。",14,MUTED),8);
                        else add(body,preference,8);
                    }else add(body,text(target==null?"请先选择一首歌曲。":"当前没有适用的已启用音源，本地音频无需换源。",14,MUTED),8);
                    if(!preferred.isEmpty()){
                        String preferredLabel=name(preferred);
                        action(body,(preferredLabel.isEmpty()?"已设置首选音源":"首选："+preferredLabel)+" · 恢复原顺序",true,()->{
                            if(!accepts(panel,expected))return;PlaybackService.resetPreferredSource(activity);sources();
                        });
                    }
                    if(PlatformCatalog.isReference(target))appendGroupActions(panel,expected,target,body,groupRevision,linked);
                    add(body,text("换源保留当前歌曲与进度。所选音源不可用时会尝试其他已启用来源，不转移会员权益。",13,MUTED),12);
                });
            }catch(RuntimeException failure){ui(()->{if(accepts(panel,expected))status.setText("未能读取音源，可关闭后重试。");});}
        });
    }
    private String sourceBadge(String key){
        if("lx".equals(key))return "LX";if("mf".equals(key)||key.startsWith("mf:"))return "MF";if(key.startsWith("native:")){String code=PlatformBrowse.code(key.substring(7));return "tx".equals(code)||"qq".equals(code)?"QQ":code.isEmpty()?"音":code.toUpperCase(java.util.Locale.ROOT);}return "音";
    }
    private TextView sourceChoice(LinearLayout body,String key,String title,String detail,boolean selected,boolean pinned,boolean enabled,Runnable action){
        LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(68));row.setPadding(dp(12),dp(8),dp(12),dp(8));
        TextView badge=text(sourceBadge(key),12,selected?TEXT:0xffbfd4ff);badge.setTypeface(Typeface.DEFAULT,Typeface.BOLD);badge.setGravity(Gravity.CENTER);badge.setBackground(background(selected?ACTIVE:TINT));row.addView(badge,new LinearLayout.LayoutParams(dp(38),dp(38)));
        LinearLayout copy=column();LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,-2,1);slot.setMarginStart(dp(12));row.addView(copy,slot);
        LinearLayout titleRow=row();TextView titleText=text(title,16,TEXT);titleText.setTypeface(Typeface.DEFAULT,Typeface.BOLD);titleText.setMaxLines(1);titleText.setEllipsize(TextUtils.TruncateAt.END);titleRow.addView(titleText,new LinearLayout.LayoutParams(0,-2,1));
        if(pinned){TextView pin=text("首选",10,0xffdbe8ff);pin.setGravity(Gravity.CENTER);pin.setBackground(background(0xff2e5bc7));pin.setPadding(dp(6),dp(2),dp(6),dp(2));titleRow.addView(pin,new LinearLayout.LayoutParams(-2,-2));}
        copy.addView(titleRow);TextView detailView=text(detail,12,MUTED);copy.addView(detailView);
        if(selected){ImageView check=new ImageView(activity);check.setImageResource(R.drawable.ic_check_white);check.setColorFilter(0xff9dc4ff);row.addView(check,new LinearLayout.LayoutParams(dp(18),dp(18)));}
        else row.addView(text("播放",12,0xff9dc4ff),new LinearLayout.LayoutParams(-2,-2));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),background(selected?ACTIVE:TINT),null));
        row.setContentDescription(title+"，"+detail);row.setSelected(selected);row.setEnabled(enabled);row.setFocusable(enabled);row.setOnClickListener(v->{if(enabled)action.run();});add(body,row,6);return detailView;
    }
    private void probeAvailability(MiuixSheet panel,PlayerAudioChoices.Frame expected,TextView view,String base,String key,Library.Track alternate){
        Library.Track probe=alternate!=null?alternate:track;if(view==null||probe==null)return;
        if(key.equals(PlayerAudioChoices.optionKey(expected.source))&&!expected.run.isEmpty()){view.setText(base+" · 完整");view.setTextColor(availabilityColor(SourceAvailability.State.PLAYABLE));return;}
        view.setText(base+" · 检测中…");
        files.execute(()->{
            SourceAvailability.State state=SourceAvailability.probe(activity,probe,key,alternate);
            ui(()->{if(!accepts(panel,expected))return;view.setText(base+" · "+state.label);view.setTextColor(availabilityColor(state));});
        });
    }
    private int availabilityColor(SourceAvailability.State state){return state==SourceAvailability.State.PLAYABLE?0xff79d7aa:state==SourceAvailability.State.PREVIEW?0xfff0b36b:state==SourceAvailability.State.VIP?0xffe0b35a:state==SourceAvailability.State.UNAVAILABLE?0xffe48a8a:MUTED;}
    private void appendGroupActions(MiuixSheet panel,PlayerAudioChoices.Frame expected,Library.Track target,LinearLayout body,String revision,Map<String,Library.Track> linked){
        if(revision==null){
            add(body,text("旧音源关联尚未迁入。原记录仍保留，可重新读取。",13,MUTED),8);
            action(body,"重试读取旧关联",true,()->{if(accepts(panel,expected))migrateGroups.accept(()->{if(accepts(panel,expected))sources();});});return;
        }
        action(body,"合并到…",true,()->{if(accepts(panel,expected))mergeSheet(expected,target,revision);});
        for(Map.Entry<String,Library.Track> member:linked.entrySet()){
            String id=member.getKey();Library.Track other=member.getValue();
            String caption=other==null?"已失效的来源":PlatformCatalog.name(other.kind)+(TrackSourceGroups.sameRecording(target,other)?" · 本机关联":" · 待核对");
            action(body,caption+"  ·  拆分",true,()->{
                if(!accepts(panel,expected))return;dismiss();
                MiuixSheet confirm=new MiuixSheet.Builder(activity).setTitle("拆分音源关联？").setCentered()
                    .setView(text("仅移除这一条本机关联，不会删除歌曲、下载或歌单。",14,NativeBackupLayout.MUTED))
                    .setNegativeButton("返回音源",(d,w)->{if(current(expected))sources();}).setPositiveButton("确认拆分",null).create();
                sheet=confirm;Button save=confirm.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
                save.setOnClickListener(v->editGroup(confirm,expected,target,null,id,revision,"split",save));confirm.show();
            });
        }
    }
    private void mergeSheet(PlayerAudioChoices.Frame expected,Library.Track target,String revision){
        dismiss();List<Library.Track> searched=searchTracks.get();LinearLayout body=column();
        body.addView(text("关联「"+target.title+" · "+target.artist+"」在不同平台的同一录音。仅在本机生效，可拆分，不删除歌曲或歌单。",14,NativeBackupLayout.MUTED));
        TextView status=text("正在核对已有曲目…",14,NativeBackupLayout.MUTED);status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);add(body,status,8);
        LinearLayout choices=column();final int[] picked={-1};add(body,choices,8);
        MiuixSheet panel=new MiuixSheet.Builder(activity).setTitle("合并到…").setCentered().setView(body)
            .setNegativeButton("返回音源",(d,w)->{if(current(expected))sources();}).setPositiveButton("合并",null).create();
        sheet=panel;Button save=panel.getButton(android.content.DialogInterface.BUTTON_POSITIVE);save.setEnabled(false);panel.show();
        files.execute(()->{
            try{
                JSONArray groups=store.sourceGroups();if(groups==null||!groups.toString().equals(revision))throw new java.io.IOException("音源关联已变更，请返回重新打开。");
                Map<String,Library.Track> pool=new LinkedHashMap<>();
                for(Library.Track item:searched)pool.put(item.id,item);
                for(String kind:CatalogSearch.PROVIDERS)for(Library.Track item:library.knownTracks(kind))pool.putIfAbsent(item.id,item);
                List<Library.Track> matching=new ArrayList<>();List<String> attached=TrackSourceGroups.members(groups,target.id);
                for(Library.Track item:pool.values())if(!attached.contains(item.id)&&TrackSourceGroups.sameRecording(target,item)){
                    matching.add(item);if(matching.size()==20)break;
                }
                if(matching.isEmpty())for(String provider:new String[]{"wy","tx","kg","kw","mg","qs"})try{
                    PlatformBrowse.Page page=PlatformBrowse.songPage(provider,target.title+" "+target.artist,1,12);
                    for(PlatformBrowse.Hit hit:page.hits){Library.Track item=hit.track;if(item==null||attached.contains(item.id)||!TrackSourceGroups.sameRecording(target,item))continue;if(pool.putIfAbsent(item.id,item)==null)matching.add(item);if(matching.size()>=20)break;}
                    if(matching.size()>=20)break;
                }catch(Exception ignored){}
                ui(()->{
                    if(!accepts(panel,expected))return;
                    status.setText(matching.isEmpty()?"没有已核对的其他来源。请先搜索到另一平台的同一录音。":"请选择要关联的版本。仅同名、不同录音不会合并。");
                    final TextView[] labels=new TextView[matching.size()];final ImageView[] checks=new ImageView[matching.size()];
                    for(int i=0;i<matching.size();i++){
                        final int index=i;Library.Track item=matching.get(i);LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(54));row.setPadding(dp(14),dp(6),dp(14),dp(6));
                        GradientDrawable bg=new GradientDrawable();bg.setColor(0xffffffff);bg.setCornerRadius(dp(14));row.setBackground(bg);
                        TextView label=text(item.title+"\n"+item.artist+" · "+PlatformCatalog.name(item.kind)+" · "+NativePlayerPage.clock(item.duration),14,NativeBackupLayout.TEXT);labels[i]=label;row.addView(label,new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1));
                        ImageView check=new ImageView(activity);check.setImageResource(R.drawable.ic_check_white);check.setColorFilter(NativeBackupLayout.PRIMARY);check.setVisibility(ImageView.INVISIBLE);checks[i]=check;row.addView(check,new LinearLayout.LayoutParams(dp(18),dp(18)));
                        row.setOnClickListener(v->{picked[0]=index;for(int j=0;j<labels.length;j++){boolean on=j==index;labels[j].setTextColor(on?NativeBackupLayout.PRIMARY:NativeBackupLayout.TEXT);checks[j].setVisibility(on?ImageView.VISIBLE:ImageView.INVISIBLE);GradientDrawable rowBg=new GradientDrawable();rowBg.setColor(on?0xffdbe8ff:0xffffffff);rowBg.setCornerRadius(dp(14));if(choices.getChildAt(j)!=null)choices.getChildAt(j).setBackground(rowBg);}save.setEnabled(!editingGroup);});
                        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,LinearLayout.LayoutParams.WRAP_CONTENT);rp.bottomMargin=dp(4);choices.addView(row,rp);
                    }
                    save.setOnClickListener(v->{int at=picked[0];if(at<0||at>=matching.size())return;
                        Library.Track other=matching.get(at);editGroup(panel,expected,target,other,other.id,revision,"merge",save);
                    });
                });
            }catch(Exception failure){ui(()->{if(accepts(panel,expected))status.setText(PublicHttps.message(failure,"未能读取可合并曲目。"));});}
        });
    }
    private void editGroup(MiuixSheet panel,PlayerAudioChoices.Frame expected,Library.Track target,Library.Track other,String id,String revision,String op,Button save){
        if(editingGroup||!accepts(panel,expected))return;
        editingGroup=true;save.setEnabled(false);panel.setCancelable(false);
        Button back=panel.getButton(android.content.DialogInterface.BUTTON_NEGATIVE);if(back!=null)back.setEnabled(false);
        files.execute(()->{
            try{
                TrackSourceGroups.edit(library,store,revision,op,target.id,id,key->key.equals(target.id)?target:other!=null&&key.equals(other.id)?other:library.find(key));
                ui(()->{editingGroup=false;changed.run();if(accepts(panel,expected))sources();notice.accept("split".equals(op)?"已拆分关联，未删除任何歌曲。":"已在本机关联，可随时拆分。");});
            }catch(Exception failure){ui(()->{
                editingGroup=false;if(!accepts(panel,expected))return;
                save.setEnabled(true);if(back!=null)back.setEnabled(true);panel.setCancelable(true);panel.setCanceledOnTouchOutside(true);
                notice.accept(PublicHttps.message(failure,"未能保存音源关联。"));
            });}
        });
    }
    void quality(){
        if(!showing())return;PlayerAudioChoices.Frame expected=frame;LinearLayout body=column();
        add(body,text("实际音质："+PlayerAudioChoices.qualityLabel(expected.tier)+"。此设置是取流偏好，是否可用以实际播放结果为准。",14,MUTED),0);
        String selected=PlaybackService.quality(activity);
        for(String option:new String[]{"auto","flac","high","medium","standard"}){
            boolean checked=option.equals(selected);
            choice(body,PlayerAudioChoices.preferenceLabel(option),checked?"当前偏好":"",checked,checked?"当前偏好":"",true,()->{
                if(!current(expected)){dismiss();return;}dismiss();
                if(!checked&&!PlaybackService.setQuality(activity,option))notice.accept("未能保存首选音质，原设置保留。");
            });
        }
        show("选择音质",body,true);
    }
    void toggleLike(){
        if(!showing()||!knownLike||!PlaylistImporter.playbackSavable(track)||!saving.isEmpty())return;
        final PlayerAudioChoices.Frame expected=frame;Library.Track target=track;
        if(!current(expected))return;boolean add=!liked;saving=target.id;paintCollection();
        files.execute(()->{
            try{
                if(add){PlaylistImporter.Draft draft=PlaylistImporter.fromTracks(target.title,Collections.singletonList(target));PlaylistImporter.commit(library,store,draft,"likes",draft.choices);}
                else store.changeTracks("likes",Collections.singleton(target.id),false);
                boolean stored=store.isLiked(target.id);
                ui(()->{
                    saving="";if(target.id.equals(frame.id)){likesRead++;knownLike=true;liked=stored;paintCollection();}
                    changed.run();notice.accept(stored?"已加入本地喜欢。":"已取消喜欢，原歌曲未删除。");
                });
            }catch(Exception failure){ui(()->{saving="";paintCollection();notice.accept(PublicHttps.message(failure,"未能修改喜欢状态。"));refreshCollection();});}
        });
    }
    void addToPlaylist(){
        if(!showing()||!PlaylistImporter.playbackSavable(track)||!saving.isEmpty())return;
        PlayerAudioChoices.Frame expected=frame;Library.Track target=track;LinearLayout body=column();
        body.addView(text("添加「"+target.title+"」到听屿本地歌单",14,NativeBackupLayout.MUTED));
        TextView status=text("正在读取歌单…",14,NativeBackupLayout.MUTED);status.setAccessibilityLiveRegion(TextView.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
        MiuixSheet panel=show("加入歌单",body,false);
        files.execute(()->{
            try{JSONArray lists=new JSONObject(store.read()).getJSONArray("playlists");ui(()->{
                if(!accepts(panel,expected))return;
                status.setText(lists.length()==0?"还没有自建歌单，可以新建一个。":"选择目标歌单后添加，不覆盖已有曲目。");
                for(int i=0;i<lists.length();i++){
                    JSONObject row=lists.optJSONObject(i);if(row==null)continue;
                    String key=row.optString("id"),name=row.optString("title");if(!key.matches("[a-z0-9-]{1,48}")||name.isEmpty())continue;
                    action(body,name,false,()->saveToPlaylist(panel,expected,target,key,name));
                }
                action(body,"新建歌单",false,()->newPlaylist(panel,expected,target));
            });}catch(Exception failure){ui(()->{if(accepts(panel,expected))status.setText("无法读取本地歌单，可关闭后重试。");});}
        });
    }
    private void newPlaylist(MiuixSheet from,PlayerAudioChoices.Frame expected,Library.Track track){
        if(!accepts(from,expected))return;dismiss();EditText title=new EditText(activity);title.setSingleLine(true);title.setHint("歌单名称");
        title.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        MiuixSheet panel=new MiuixSheet.Builder(activity).setTitle("新建歌单").setView(title).setNegativeButton("取消",null).setPositiveButton("创建并添加",null).create();
        sheet=panel;panel.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->{
            String name=title.getText().toString().trim();if(name.isEmpty()){title.setError("请输入歌单名称。");return;}
            saveToPlaylist(panel,expected,track,"",name);
        });panel.show();
    }
    private void saveToPlaylist(MiuixSheet panel,PlayerAudioChoices.Frame expected,Library.Track item,String key,String name){
        if(!accepts(panel,expected)||!saving.isEmpty())return;
        saving=item.id;paintCollection();
        files.execute(()->{
            try{
                PlaylistImporter.Draft draft=PlaylistImporter.fromTracks(name,Collections.singletonList(item));
                PlaylistImporter.Result result=PlaylistImporter.commit(library,store,draft,key,draft.choices);
                ui(()->{saving="";if(sheet==panel)dismiss();paintCollection();changed.run();notice.accept(result.added>0?"已加入「"+name+"」。":"歌曲已在该歌单中。");});
            }catch(Exception failure){ui(()->{saving="";paintCollection();notice.accept(PublicHttps.message(failure,"未能保存到所选歌单。"));});}
        });
    }
    private MiuixSheet show(String title,LinearLayout body,boolean dark){
        dismiss();MiuixSheet.Builder builder=new MiuixSheet.Builder(activity).setTitle(title).setNegativeButton("关闭",null);
        if(dark){FrameLayout frame=new FrameLayout(activity);frame.addView(body);builder.setDark().setView(frame);}else builder.setView(body);
        sheet=builder.create();sheet.show();return sheet;
    }
    private int dp(int n){return MiuixSheet.dp(activity,n);}
    private LinearLayout row(){LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.HORIZONTAL);return layout;}
    private LinearLayout column(){LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);return layout;}
    private TextView text(String value,int size,int color){TextView view=new TextView(activity);view.setText(value);view.setTextSize(size);view.setTextColor(color);return view;}
    private void add(LinearLayout parent,android.view.View child,int margin){LinearLayout.LayoutParams size=new LinearLayout.LayoutParams(-1,-2);size.topMargin=dp(margin);parent.addView(child,size);}
    private void action(LinearLayout parent,String title,boolean dark,Runnable run){
        Button button=new Button(activity);MiuixSheet.styleButton(button,false);button.setText(title);if(dark){button.setTextColor(TEXT);button.setBackground(background(TINT));}
        button.setOnClickListener(v->run.run());add(parent,button,8);
    }
    private GradientDrawable background(int color){GradientDrawable bg=new GradientDrawable();bg.setColor(color);bg.setCornerRadius(dp(14));return bg;}
    private void choice(LinearLayout body,String title,String detail,boolean selected,String end,boolean enabled,Runnable action){
        LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(60));
        ImageView icon=new ImageView(activity);icon.setImageResource(R.drawable.ic_music);icon.setColorFilter(MUTED);icon.setScaleType(ImageView.ScaleType.CENTER);row.addView(icon,new LinearLayout.LayoutParams(dp(32),dp(32)));
        LinearLayout copy=column();LinearLayout.LayoutParams slot=new LinearLayout.LayoutParams(0,-2,1);slot.setMarginStart(dp(10));row.addView(copy,slot);
        TextView titleText=text(title,16,TEXT);titleText.setTypeface(Typeface.DEFAULT,Typeface.BOLD);titleText.setMaxLines(2);titleText.setEllipsize(TextUtils.TruncateAt.END);copy.addView(titleText);
        if(!detail.isEmpty())copy.addView(text(detail,12,MUTED));if(!end.isEmpty())row.addView(text(end,13,MUTED));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x30ffffff),background(selected?ACTIVE:TINT),null));
        row.setContentDescription(title+"，"+detail+(end.isEmpty()?"":"，"+end));row.setSelected(selected);row.setEnabled(enabled);row.setFocusable(enabled);row.setOnClickListener(v->{if(enabled)action.run();});add(body,row,6);
    }
}
