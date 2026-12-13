package app.tingyu.music;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.widget.EditText;
import android.widget.LinearLayout;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** This owner is native: connection credentials and encrypted account sections never enter WebView. */
final class WebDavController {
    private static final String ALIAS="tingyu-webdav-v1";
    private static final int LOG_MAX=160,LOG_CHARS=48*1024;
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Activity activity;
    private final SharedPreferences prefs, playback;
    private final Library library;
    private final LibraryStateStore libraryState;
    private final SourcePlugins sources;
    private final PlatformAccounts accounts;
    private final BiConsumer<String,String> emit;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private volatile boolean closed,busy;
    private volatile String message="";
    private final java.util.ArrayDeque<String> logs=new java.util.ArrayDeque<>();
    private boolean stateReady;
    private volatile String lastAuto="";
    private Pending pending;
    private final Runnable auto=this::runAuto;
    private void runAuto(){if(busy){handler.postDelayed(auto,8000);return;}backup(true);}
    private static final class Pending{
        final String token=UUID.randomUUID().toString();
        final JSONObject data;final String tag,config;final boolean local;
        int mask(){return (data.optJSONObject("playlists")!=null?1:0)|(data.optJSONArray("sources")!=null?2:0)|(data.optJSONObject("accounts")!=null?4:0)|(data.optJSONObject("settings")!=null?8:0);}
        Pending(JSONObject data,String tag,String config,boolean local){this.data=data;this.tag=tag;this.config=config;this.local=local;}
    }
    WebDavController(Activity a,Library library,LibraryStateStore libraryState,SourcePlugins sources,PlatformAccounts accounts,BiConsumer<String,String> emit){
        activity=a;this.library=library;this.libraryState=libraryState;this.sources=sources;this.accounts=accounts;this.emit=emit;
        prefs=a.getSharedPreferences("webdav",Context.MODE_PRIVATE);playback=a.getSharedPreferences("playback",Context.MODE_PRIVATE);
        loadLogs();
    }
    int manualMask(){return prefs.getInt("mask",1)&15;}
    int automaticMask(){return prefs.getInt("autoMask",1)&15;}
    void close(){closed=true;handler.removeCallbacksAndMessages(null);pending=null;}
    private String config(){return prefs.getString("credentials","");}
    private void event(String name,JSONObject body){if(!closed)emit.accept(name,body.toString());}
    private void status(String note){
        message=note;
        if(closed)return;
        String stamp=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT).format(new java.util.Date());
        synchronized(logs){logs.addLast("["+stamp+"] "+note);trimLogs();saveLogs();}
        emit.accept("webdav-status",statusJson());
    }
    private void loadLogs(){
        try{JSONArray stored=new JSONArray(prefs.getString("logs","[]"));for(int i=0;i<stored.length();i++){String row=stored.optString(i);if(!row.isEmpty())logs.addLast(row);}if(trimLogs())saveLogs();}catch(Exception ignored){}
    }
    private boolean trimLogs(){
        boolean changed=false;while(logs.size()>LOG_MAX){logs.removeFirst();changed=true;}int chars=0;for(String row:logs)chars+=row.length()+1;while(chars>LOG_CHARS&&logs.size()>1){String row=logs.removeFirst();chars-=row.length()+1;changed=true;}return changed;
    }
    private void saveLogs(){try{JSONArray out=new JSONArray();for(String row:logs)out.put(row);prefs.edit().putString("logs",out.toString()).apply();}catch(Exception ignored){}}
    private JSONObject prior(){try{return config().isEmpty()?new JSONObject():credentials(config());}catch(Exception ignored){return new JSONObject();}}
    private static String serverOf(JSONObject cfg){return cfg.optString("server",cfg.optString("uri"));}
    String statusJson(){try{
        JSONObject cfg=prior();JSONArray log=new JSONArray();synchronized(logs){for(String row:logs)log.put(row);}
        return new JSONObject().put("configured",cfg.has("uri")).put("busy",busy).put("note",message)
            .put("server",serverOf(cfg)).put("user",cfg.optString("user")).put("path",cfg.optString("path"))
            .put("hasPassword",!cfg.optString("pass").isEmpty()).put("interval",prefs.getInt("interval",60)).put("logs",log)
            .put("mask",manualMask()).put("autoMask",automaticMask()).put("auto",prefs.getBoolean("auto",false)).toString();
    }catch(Exception ignored){return "{}";}}
    private EditText input(LinearLayout container,String hint,int type){
        EditText field=new EditText(activity);field.setHint(hint);field.setContentDescription(hint);field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT|type);container.addView(field,new LinearLayout.LayoutParams(-1,-2));return field;
    }
    void saveInline(String json){
        if(closed)return;
        if(busy){status("等当前操作结束后再保存配置。");emit.accept("webdav-saved","0");return;}
        try{
            if(json==null||json.length()>8000)throw new IOException("配置长度不正确。");
            JSONObject form=new JSONObject(json),previous=prior();
            String server=form.getString("server").trim(),folder=form.optString("path").trim();
            if(server.length()>2048)throw new IOException("服务器地址过长。");
            URI destination=WebDavBackup.resource(server,folder);
            String user=form.optString("user").trim(),pass=form.optString("pass"),key=form.optString("key");
            boolean sameLogin=server.equals(serverOf(previous))&&user.equals(previous.optString("user"));
            if(sameLogin&&pass.isEmpty()&&!form.optBoolean("clearPassword"))pass=previous.optString("pass");
            if(sameLogin&&key.isEmpty())key=previous.optString("key");
            if(user.length()>250||user.contains(":")||pass.length()>1000||key.length()<10||key.length()>1024)throw new IOException("请检查用户名、密码与加密口令。口令至少 10 位。");
            JSONObject record=new JSONObject().put("uri",destination.toString()).put("server",server).put("path",folder).put("user",user).put("pass",pass).put("key",key);
            String sealed=LocalSecretBox.seal(ALIAS,ALIAS,record.toString());
            boolean sameBackup=destination.toString().equals(previous.optString("uri"))&&sameLogin&&key.equals(previous.optString("key"));
            SharedPreferences.Editor change=prefs.edit().putString("credentials",sealed);
            if(!sameBackup)change.putBoolean("auto",false).remove("etag").remove("lastAttempt");
            if(!change.commit())throw new IOException("保存配置失败。");
            pending=null;lastAuto="";status("配置已保存，尚未连接或写入。");scheduleAuto();
            emit.accept("webdav-saved","1");
        }catch(Exception error){status(safe(error,"无法保存配置，请检查 HTTPS 地址、备份路径和加密口令。"));emit.accept("webdav-saved","0");}
    }
    private void localPassphrase(boolean export,java.util.function.Consumer<char[]> use){
        if(closed||busy){if(!closed)status("已有备份操作正在运行。");return;}
        LinearLayout fields=new LinearLayout(activity);fields.setOrientation(LinearLayout.VERTICAL);
        EditText first=input(fields,export?"设置备份口令（至少 10 位）":"输入该备份的加密口令",InputType.TYPE_TEXT_VARIATION_PASSWORD);
        EditText again=export?input(fields,"再次输入口令",InputType.TYPE_TEXT_VARIATION_PASSWORD):null;
        new MiuixSheet.Builder(activity).setTitle(export?"加密本地备份":"解密本地备份").setView(fields)
            .setNegativeButton("取消",null).setPositiveButton(export?"生成备份":"读取备份",(d,w)->{
                String value=first.getText().toString();boolean matches=again==null||value.contentEquals(again.getText());
                first.setText("");if(again!=null)again.setText("");
                if(!matches||value.length()<10||value.length()>1024){status("请确认两次口令一致且至少 10 位。");return;}
                if(closed||busy)return;use.accept(value.toCharArray());
            }).create().show();
    }
    void exportLocal(int mask,java.util.function.Consumer<byte[]> ready){
        if(mask<1||mask>15)return;
        localPassphrase(true,key->{busy=true;status("正在加密本地备份…");IO.execute(()->{
            try{byte[] result=WebDavBackup.encrypt(payload(mask),key);
                handler.post(()->{busy=false;if(!closed){status("请选择本地备份的保存位置。");ready.accept(result);}});
            }catch(Exception error){handler.post(()->{busy=false;status(safe(error,"未能生成本地备份。"));});}
            finally{Arrays.fill(key,'\0');}
        });});
    }
    void previewLocal(byte[] bytes){
        if(bytes==null||bytes.length==0||bytes.length>WebDavBackup.MAX)return;
        localPassphrase(false,key->{busy=true;status("正在解密本地备份…");IO.execute(()->{
            try{Pending item=new Pending(WebDavBackup.decrypt(bytes,key),"","",true);handler.post(()->acceptPreview(item));}
            catch(Exception error){handler.post(()->{busy=false;status("无法解密本地备份，请检查口令。");});}
            finally{Arrays.fill(key,'\0');}
        });});
    }
    private void acceptPreview(Pending ready){
        busy=false;if(closed||!ready.local&&!ready.config.equals(config()))return;
        int mask=ready.mask();
        if(mask==0){pending=null;status("备份中没有支持恢复的内容。");return;}
        pending=ready;status("已解密，尚未写入本机。");
        try{event("webdav-preview",new JSONObject().put("token",ready.token).put("mask",mask).put("local",ready.local));}catch(Exception ignored){}
    }
    boolean autoBackupEnabled(){return prefs.getBoolean("auto",false);}
    boolean options(int mask,int autoMask,boolean enabled){
        if(closed||busy)return false;
        if(mask<1||mask>15||autoMask<0||autoMask>15||enabled&&autoMask==0){status("请选择使用中的备份范围。");return false;}
        if(enabled&&config().isEmpty()){status("请先配置 WebDAV。");return false;}
        if(!prefs.edit().putInt("mask",mask).putInt("autoMask",autoMask).putBoolean("auto",enabled).commit()){
            status("未能保存同步范围。");return false;
        }
        status(enabled?"已开启自动推送。":"自动推送已关闭。");scheduleAuto();return true;
    }
    void interval(int minutes){
        if(closed||busy||!WebDavBackup.validInterval(minutes))return;
        prefs.edit().putInt("interval",minutes).apply();status("同步间隔已更新。");scheduleAuto();
    }
    private void scheduleAuto(){
        handler.removeCallbacks(auto);
        if(closed||!prefs.getBoolean("auto",false)||config().isEmpty()||!stateReady)return;
        long gap=prefs.getInt("interval",60)*60000L,last=prefs.getLong("lastAttempt",0L);
        handler.postDelayed(auto,Math.max(8000L,Math.min(gap,last+gap-System.currentTimeMillis())));
    }
    void libraryReady(){if(!stateReady&&!closed){stateReady=true;scheduleAuto();}}
    private JSONObject credentials(String config)throws Exception{return new JSONObject(LocalSecretBox.open(ALIAS,ALIAS,config));}
    private boolean begin(String note){if(closed||busy)return false;if(config().isEmpty()){status("请先配置 WebDAV。");return false;}busy=true;status(note);return true;}
    static String safe(Exception error,String fallback){
        String text=error.getMessage();
        return error instanceof IOException&&text!=null&&text.length()<120&&text.matches("[\\p{IsHan}a-zA-Z0-9 。，（）！：、-]+")&&text.matches(".*[\\p{IsHan}].*")?text:fallback;
    }
    private JSONObject payload(int mask)throws Exception{
        String snapshot=libraryState.snapshot();
        if(snapshot.isEmpty())throw new IOException("本机曲库未完成迁移。请重启后再试。");
        JSONObject local=new JSONObject(snapshot),out=new JSONObject().put("version",1);
        if((mask&1)!=0){
            JSONObject rules=local.optJSONObject("library");if(rules==null)throw new IOException("歌单数据不可用，未备份。");
            out.put("playlists",rules);JSONArray refs=new JSONArray(),ids=local.optJSONArray("ids");
            for(int i=0;ids!=null&&i<Math.min(Library.TRACK_LIMIT,ids.length());i++){
                Library.Track t=library.find(ids.optString(i));if(!QueueStore.catalogReference(t))continue;
                refs.put(new JSONObject().put("id",t.id).put("kind",t.kind).put("source",t.source).put("title",t.title).put("artist",t.artist).put("duration",t.duration));
            }
            out.put("references",refs);
        }
        if((mask&2)!=0)out.put("sources",sources.backupScripts());
        if((mask&4)!=0)out.put("accounts",accounts.backupAccounts());
        if((mask&8)!=0){
            JSONObject settings=local.getJSONObject("settings");
            out.put("settings",settings.put("quality",playback.getString("quality","auto")).put("mode",playback.getString("mode","all")).put("fuzzyMatch",playback.getBoolean("fuzzyMatch",false)));
        }
        return out;
    }
    void backup(boolean automatic){backup(automatic,false);}
    void backup(boolean automatic,boolean overwrite){
        int mask=automatic?automaticMask():manualMask();
        if(mask==0){status("请选择备份内容。");return;}
        if(automatic&&(!prefs.getBoolean("auto",false)||config().isEmpty()))return;
        if(!begin(automatic?"正在准备自动推送…":"正在准备加密推送…"))return;
        prefs.edit().putLong("lastAttempt",System.currentTimeMillis()).apply();
        String bound=config();
        IO.execute(()->{
            String note;
            try{
                JSONObject bundle=payload(mask);String digest=SourcePlugins.digest(bundle.toString().getBytes(StandardCharsets.UTF_8));
                if(automatic&&digest.equals(lastAuto)){handler.post(()->{busy=false;status("内容未改变，跳过推送。");scheduleAuto();});return;}
                JSONObject cfg=credentials(bound);URI uri=WebDavBackup.resource(cfg.getString("uri"));String user=cfg.optString("user"),pass=cfg.optString("pass");
                WebDavBackup.Remote remote=WebDavBackup.read(uri,user,pass);
                String expected=remote.bytes==null?"missing":overwrite?remote.etag:prefs.getString("etag","");
                if(remote.bytes!=null&&!overwrite&&!remote.etag.equals(expected))throw new IOException("远端已有不同版本，未覆盖。请先预览并恢复所需内容。");
                char[] key=cfg.getString("key").toCharArray();byte[] bytes;
                try{bytes=WebDavBackup.encrypt(bundle,key);}finally{Arrays.fill(key,'\0');}
                if(closed||!bound.equals(config())||automatic&&!prefs.getBoolean("auto",false))throw new IOException("备份配置已变化，已停止上传。");
                String tag=WebDavBackup.put(uri,user,pass,bytes,expected,overwrite);
                if(tag.isEmpty()){WebDavBackup.Remote saved=WebDavBackup.read(uri,user,pass);if(Arrays.equals(bytes,saved.bytes)&&WebDavBackup.strongTag(saved.etag))tag=saved.etag;}
                if(bound.equals(config()))prefs.edit().putString("etag",tag).apply();
                lastAuto=digest;note=overwrite&&remote.bytes!=null?"已覆盖远端备份。":tag.isEmpty()?"本次已上传。服务器未提供版本标识，下次不会覆盖。":"加密备份已上传。";
            }catch(Exception error){note=safe(error,"备份失败。请检查服务器、登录信息或网络。");}
            final String result=note;handler.post(()->{busy=false;status(result);scheduleAuto();});
        });
    }
    void preview(){
        if(!begin("正在读取加密备份…"))return;
        String bound=config();
        IO.execute(()->{
            try{
                JSONObject cfg=credentials(bound);WebDavBackup.Remote remote=WebDavBackup.read(WebDavBackup.resource(cfg.getString("uri")),cfg.optString("user"),cfg.optString("pass"));
                if(remote.bytes==null)throw new IOException("该目录没有听屿备份。");
                char[] key=cfg.getString("key").toCharArray();JSONObject bundle;
                try{bundle=WebDavBackup.decrypt(remote.bytes,key);}finally{Arrays.fill(key,'\0');}
                Pending ready=new Pending(bundle,remote.etag,bound,false);
                handler.post(()->acceptPreview(ready));
            }catch(Exception error){handler.post(()->{busy=false;status(safe(error,"无法读取或解密备份。请检查备份口令和服务器。"));});}
        });
    }
    void restore(String token,int mask){
        Pending selected=pending;
        if(closed||busy||selected==null||!selected.token.equals(token)||!selected.local&&!selected.config.equals(config()))return;
        if(mask<=0||(mask&~selected.mask())!=0){status("请选择备份中可恢复的内容。");return;}
        pending=null;busy=true;status("正在恢复所选数据…");
        IO.execute(()->{
            try{
                if(libraryState.read().isEmpty())throw new IOException("本机曲库未完成迁移，未恢复备份。");
                JSONObject b=selected.data,local=new JSONObject();int scripts=0,accountCount=0;
                if((mask&1)!=0&&b.optJSONObject("playlists")!=null){
                    JSONArray rows=b.optJSONArray("references");ArrayList<Library.Track> tracks=new ArrayList<>();
                    for(int i=0;rows!=null&&i<Math.min(Library.TRACK_LIMIT,rows.length());i++){
                        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                        String kind=row.optString("kind"),source=row.optString("source");
                        Library.Track track=Library.networkTrack(kind,source,Library.label(row.optString("title"),"未命名歌曲",160),Library.label(row.optString("artist"),"未知歌手",160),Math.max(0,row.optInt("duration")));
                        if(QueueStore.catalogReference(track)&&row.optString("id").equals(track.id))tracks.add(track);
                    }
                    if(!tracks.isEmpty())library.rememberNetwork(tracks);local.put("library",b.getJSONObject("playlists"));
                }
                JSONObject settings=(mask&8)!=0?b.getJSONObject("settings"):null;
                if(settings!=null)local.put("settings",settings);
                libraryState.applyRestore(local);
                if((mask&2)!=0)scripts=sources.restoreBackupScripts(b.getJSONArray("sources"));
                if((mask&4)!=0)accountCount=accounts.restoreBackupAccounts(b.getJSONObject("accounts"));
                if(settings!=null){
                    SharedPreferences.Editor p=playback.edit();String q=settings.optString("quality");
                    if(StreamQuality.validMode(q))p.putString("quality",q);
                    if(settings.has("mode"))p.putString("mode",PlaybackMode.fromKey(settings.optString("mode")).key);
                    if(settings.opt("fuzzyMatch") instanceof Boolean)p.putBoolean("fuzzyMatch",settings.optBoolean("fuzzyMatch"));
                    if(!p.commit())throw new IOException("未能保存播放设置。");
                }
                JSONObject result=new JSONObject().put("sources",scripts).put("accounts",accountCount);
                handler.post(()->{
                    busy=false;if(closed)return;
                    if(!selected.local&&selected.config.equals(config()))prefs.edit().putString("etag",selected.tag).apply();
                    status("恢复已完成，保留了本机原有内容。");
                    event("webdav-restored",result);scheduleAuto();
                });
            }catch(Exception error){handler.post(()->{busy=false;status(safe(error,"恢复未全部完成，未确认远端版本。"));event("library-state",new JSONObject());scheduleAuto();});}
        });
    }
}
