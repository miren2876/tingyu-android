package app.tingyu.music;

import android.app.Activity;
import android.net.Uri;
import android.text.InputFilter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.json.JSONException;
import org.json.JSONObject;

/** Native player lyric requests are bound to a specific track and player visit. */
final class NativePlayerLyrics {
    interface Picker {boolean open(LyricTimeline.Ticket ticket,boolean folder);}
    private static final LibraryStateStore.LyricState EMPTY=new LibraryStateStore.LyricState("","",true,false);
    private final Activity activity;
    private final Library library;
    private final LibraryStateStore store;
    private final Executor files,network;
    private final Predicate<NativePlayerPage> visible;
    private final Picker picker;
    private final Runnable changed;
    private final Consumer<String> scriptLyric;
    private final LyricTimeline.Requests requests=new LyricTimeline.Requests();
    private final Set<String> automaticLookups=new LinkedHashSet<>();
    private NativePlayerPage page;
    private Library.Track track;
    private int duration;
    private String status="",note="";
    private long reading;
    private boolean lyricTab,ready;
    private LibraryStateStore.LyricState document=EMPTY;
    private MiuixSheet dialog;
    private LyricTimeline.Ticket candidateTicket,autoPending;
    private List<LyricsLookup.Hit> candidates;

    NativePlayerLyrics(Activity activity,Library library,LibraryStateStore store,Executor files,Executor network,
                       Predicate<NativePlayerPage> visible,Picker picker,Runnable changed,Consumer<String> scriptLyric){
        this.activity=activity;this.library=library;this.store=store;this.files=files;this.network=network;
        this.visible=visible;this.picker=picker;this.changed=changed;this.scriptLyric=scriptLyric;
    }
    void attach(NativePlayerPage page){close();this.page=page;}
    void close(){page=null;track=null;requests.bind("");requests.clear();reading++;lyricTab=false;ready=false;document=EMPTY;note="";candidates=null;candidateTicket=null;autoPending=null;dismiss();}
    void frame(NativePlayerPage view,Library.Track row,String status,long duration){
        if(page!=view||!visible.test(view))return;
        this.status=status;this.duration=(int)Math.min(Math.max(0,duration),Integer.MAX_VALUE);
        String old=id();track=row;
        if(!id().equals(old)){
            requests.bind(id());ready=false;document=EMPTY;note=row==null?"":"正在读取本机歌词…";candidates=null;candidateTicket=null;dismiss();redraw();
            refresh();
        }
        maybeAutomatic();
    }
    void tab(NativePlayerPage view,boolean on){if(page==view){lyricTab=on;maybeAutomatic();}}
    private String id(){return track==null?"":track.id;}
    private boolean showing(){return page!=null&&visible.test(page)&&!activity.isFinishing()&&!activity.isDestroyed();}
    void refresh(){
        if(!showing()||id().isEmpty())return;
        NativePlayerPage view=page;String expected=id();long revision=++reading;
        files.execute(()->{
            try{LibraryStateStore.LyricState data=store.lyrics(expected);ui(()->{
                if(!showing()||page!=view||!expected.equals(id())||revision!=reading)return;
                ready=true;document=data;if(!requests.busy()&&note.equals("正在读取本机歌词…"))note="";redraw();maybeAutomatic();
            });}catch(Exception error){ui(()->{if(showing()&&page==view&&expected.equals(id())&&revision==reading){note="未能读取本机歌词。";redraw();}});}
        });
    }
    private boolean live(String expected,boolean requireService){
        if(activity.isFinishing()||activity.isDestroyed())return false;
        String snapshot=PlaybackService.stateText();if(snapshot==null)return !requireService;
        try{return expected.equals(new JSONObject(snapshot).optString("id"));}catch(JSONException invalid){return false;}
    }
    private boolean active(LyricTimeline.Ticket ticket){return showing()&&requests.active(ticket)&&live(ticket.id,false);}
    private void redraw(){if(showing())page.lyricContent(id(),document,note,candidates!=null);}
    private void display(String message){note=message;redraw();}
    private void ui(Runnable run){activity.runOnUiThread(()->{if(!activity.isFinishing()&&!activity.isDestroyed())run.run();});}
    private void dismiss(){if(dialog!=null){dialog.dismiss();dialog=null;}}
    private void show(MiuixSheet.Builder builder){dismiss();dialog=builder.create();dialog.show();}

    void menu(){
        if(!showing())return;
        String expected=id();LinearLayout items=column();
        if(!expected.isEmpty()){
            action(items,"匹配歌词",()->ifTrack(expected,this::matchMenu));
            action(items,"导入本地 LRC",()->ifTrack(expected,()->pick(false)));
        }
        action(items,"播放设置",()->{dismiss();page.openPlaybackSettings();});
        show(new MiuixSheet.Builder(activity).setTitle("播放操作").setView(items).setNegativeButton("取消",null));
    }
    void matchMenu(){
        if(!showing()||id().isEmpty())return;
        if(candidates!=null&&active(candidateTicket)){choose();return;}
        String expected=id();LinearLayout items=column();items.addView(text("为「"+track.title+"」查找歌词。"));
        action(items,"在线匹配歌词",()->ifTrack(expected,this::confirmOnline));
        action(items,"校对歌名与歌手",()->ifTrack(expected,this::editQuery));
        action(items,"匹配本地同名 LRC",()->ifTrack(expected,()->{if(library.documents.hasLyricFolder())lookup(false,null,null,false);else pick(true);}));
        action(items,"选择歌词文件夹",()->ifTrack(expected,()->pick(true)));
        action(items,"导入本地 LRC",()->ifTrack(expected,()->pick(false)));
        if(document.automatic)action(items,"关闭自动匹配",()->ifTrack(expected,()->preference(true,false,null)));
        show(new MiuixSheet.Builder(activity).setTitle("匹配歌词").setView(items).setNegativeButton("取消",null));
    }
    private void ifTrack(String expected,Runnable work){dismiss();if(showing()&&expected.equals(id())&&live(expected,false))work.run();}
    private void confirmOnline(){
        String expected=id();LinearLayout items=column();
        items.addView(text("先尝试平台歌词。向 LRCLIB 查找时只发送歌名、歌手及已知时长，不上传音频或文件路径。"));
        action(items,"仅匹配本首",()->ifTrack(expected,()->lookup(true,null,null,false)));
        if(!document.automatic)action(items,"匹配并开启自动",()->ifTrack(expected,()->preference(true,true,()->lookup(true,null,null,false))));
        show(new MiuixSheet.Builder(activity).setTitle("在线匹配歌词").setView(items).setNegativeButton("取消",null));
    }
    private void editQuery(){
        String expected=id();LinearLayout items=column();
        items.addView(text("仅用于本次向 LRCLIB 查找，不修改曲库或上传文件。"));
        EditText title=field(track.title,"歌名"),artist=field(track.artist,"歌手");items.addView(title);items.addView(artist);
        show(new MiuixSheet.Builder(activity).setTitle("校对歌名与歌手").setView(items).setNegativeButton("取消",null)
            .setPositiveButton("查找歌词",(d,w)->ifTrack(expected,()->lookup(true,title.getText().toString(),artist.getText().toString(),false))));
    }
    void toggleTranslation(){if(showing()&&!document.translation.isEmpty())preference(false,!document.showTranslation,null);}
    private void preference(boolean automatic,boolean enabled,Runnable after){
        NativePlayerPage view=page;String expected=id();
        if(automatic&&!enabled&&requests.active(autoPending)){requests.finish(autoPending);autoPending=null;candidates=null;candidateTicket=null;display("");}
        files.execute(()->{
            try{LibraryStateStore.LyricState data=store.lyricPreference(expected,automatic,enabled);ui(()->{
                changed.run();if(!showing()||page!=view||!expected.equals(id()))return;
                reading++;document=data;ready=true;redraw();if(after!=null)after.run();else maybeAutomatic();
            });}catch(Exception error){ui(()->{if(showing()&&page==view&&expected.equals(id()))display("未能保存歌词设置。");});}
        });
    }
    private void maybeAutomatic(){
        if(!ready||!showing()||track==null||!document.automatic||!document.text.isEmpty()||requests.busy()
                ||"demo".equals(track.kind)||"loading".equals(status)||"error".equals(status)||!automaticLookups.add(track.id))return;
        if(automaticLookups.size()>128)automaticLookups.remove(automaticLookups.iterator().next());
        if("script".equals(track.kind)&&scriptLyric!=null)scriptLyric.accept(track.id);
        boolean local="file".equals(track.kind)||"media".equals(track.kind);
        lookup(!local||!library.documents.hasLyricFolder(),null,null,true);
    }
    private LyricTimeline.Ticket begin(){
        if(!showing()||track==null||!live(id(),false))return null;
        candidates=null;candidateTicket=null;return requests.begin();
    }
    private void lookup(boolean online,String title,String artist,boolean automatic){
        LyricTimeline.Ticket ticket=begin();if(ticket==null)return;
        autoPending=automatic?ticket:null;
        if(online&&title!=null&&title.trim().isEmpty()){fail(ticket,"请输入歌名。");return;}
        Library.Track target=track;int length=duration;display(online?"正在匹配歌词…":"正在查找同名 LRC…");
        (online?network:files).execute(()->{
            try{
                if(!requests.active(ticket)||!live(ticket.id,false))return;
                LyricsLookup.Match match=LyricsLookup.match(activity,library,target,online,title,artist,length);
                ui(()->{
                    if(!active(ticket))return;
                    if(!match.text.isEmpty()){save(ticket,match.text,match.translation,match.source,automatic);return;}
                    if(match.hits.isEmpty()){fail(ticket,"未找到可用歌词。");return;}
                    candidates=match.hits;candidateTicket=ticket;display(candidates.size()>1?"找到多个版本，请选择与你正在听的版本一致的歌词。":"找到候选歌词，请核对歌曲版本后选择。");
                    if(!automatic)choose();
                });
            }catch(Exception error){ui(()->fail(ticket,PublicHttps.message(error,online?"歌词服务暂不可用，请重试。":"没有读到同名歌词，可重新选择文件夹。")));}
        });
    }
    void choose(){
        LyricTimeline.Ticket ticket=candidateTicket;if(candidates==null||!active(ticket))return;
        LinearLayout items=column();items.addView(text("选中前不会更改本机歌词。"));
        for(LyricsLookup.Hit hit:candidates){
            String title=hit.title+(hit.artist.isEmpty()?"":" · "+hit.artist)+"\n"+(hit.synced?"时间轴歌词":"纯文本歌词")
                +(hit.seconds>0?" · "+NativePlayerPage.clock(hit.seconds*1000L):"")+(hit.album.isEmpty()?"":" · "+hit.album);
            action(items,title,()->{dismiss();if(active(ticket))save(ticket,hit.text,"","LRCLIB · 手动选择",false);});
        }
        show(new MiuixSheet.Builder(activity).setTitle("选择歌词版本").setView(items).setNegativeButton("取消",(d,w)->fail(ticket,"已取消，未更换歌词。")));
        dialog.setOnCancelListener(ignored->fail(ticket,"已取消，未更换歌词。"));
    }
    private void pick(boolean folder){
        LyricTimeline.Ticket ticket=begin();if(ticket==null)return;
        if(!picker.open(ticket,folder)){fail(ticket,"无法打开文件选择器，请完成其他选择后重试。");return;}
        display(folder?"正在选择歌词文件夹…":"正在选择本地歌词…");
    }
    void picked(LyricTimeline.Ticket ticket,boolean folder,Uri uri,int flags){
        if(!active(ticket))return;
        if(uri==null){fail(ticket,"已取消，未更换歌词。");return;}
        if(!"content".equals(uri.getScheme())){fail(ticket,"未选中可读取的本机文件。");return;}
        Library.Track target=track;display("正在读取本地歌词…");
        files.execute(()->{
            try{
                if(!requests.active(ticket)||!live(ticket.id,false))return;
                String text;
                if(folder){library.documents.selectFolder(uri,flags,false);text=library.documents.matchLocal(target);}
                else try(InputStream in=activity.getContentResolver().openInputStream(uri)){text=LyricsLookup.imported(in,512*1024);}
                ui(()->save(ticket,text,"",folder?"同名 LRC":"手动导入",false));
            }catch(IOException|RuntimeException error){ui(()->fail(ticket,PublicHttps.message(error,"无法读取本地歌词，原歌词未更换。")));}
        });
    }
    private void save(LyricTimeline.Ticket ticket,String text,String translation,String source,boolean automatic){
        if(!active(ticket))return;
        candidates=null;candidateTicket=null;
        if(text==null||text.trim().isEmpty()){fail(ticket,"没有可显示的歌词，原歌词未更换。");return;}
        files.execute(()->{
            try{
                if(!requests.active(ticket)||!live(ticket.id,false))return;
                LibraryStateStore.LyricState saved=store.saveLyrics(ticket.id,text,translation,automatic);
                ui(()->{
                    if(active(ticket)){requests.finish(ticket);reading++;document=saved;ready=true;display(automatic||source.isEmpty()?"":"歌词已载入 · "+source);if(!automatic)page.showLyrics();}
                    changed.run();
                });
            }catch(Exception error){ui(()->fail(ticket,"保存歌词失败，原歌词未更换。"));}
        });
    }
    private void fail(LyricTimeline.Ticket ticket,String message){
        if(!active(ticket)||!requests.finish(ticket))return;candidates=null;candidateTicket=null;display(message);
    }
    void scriptLyrics(String payload){
        try{
            JSONObject value=new JSONObject(payload);String id=value.optString("id"),text=value.optString("text");
            if(!id.matches("[a-z0-9-]{1,48}")||text.trim().isEmpty()||!live(id,true))return;
            String translation=value.optString("translation");
            files.execute(()->{try{
                if(!live(id,true))return;store.saveLyrics(id,text,translation,true);ui(changed);
            }catch(Exception ignored){}});
        }catch(JSONException ignored){}
    }
    private LinearLayout column(){LinearLayout out=new LinearLayout(activity);out.setOrientation(LinearLayout.VERTICAL);return out;}
    private TextView text(String content){TextView out=new TextView(activity);out.setText(content);out.setTextSize(14);out.setTextColor(NativeBackupLayout.MUTED);return out;}
    private EditText field(String value,String hint){EditText out=new EditText(activity);out.setText(value);out.setHint(hint);out.setSingleLine(true);out.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});return out;}
    private void action(LinearLayout parent,String title,Runnable run){
        Button button=new Button(activity);MiuixSheet.styleButton(button,false);button.setText(title);
        android.widget.LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=MiuixSheet.dp(activity,8);parent.addView(button,lp);button.setOnClickListener(v->run.run());
    }
}
