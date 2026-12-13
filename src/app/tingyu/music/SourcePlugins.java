package app.tingyu.music;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.net.URI;
import java.security.MessageDigest;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Stores confirmed script bytes privately; normal app UI never receives the source code. */
final class SourcePlugins {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final ExecutorService VERSION_IO=Executors.newSingleThreadExecutor();
    private final java.util.concurrent.atomic.AtomicBoolean checking=new java.util.concurrent.atomic.AtomicBoolean();
    private final java.util.Map<String,Update> updates=new java.util.concurrent.ConcurrentHashMap<>();
    private static SourcePlugins instance;
    private final SharedPreferences prefs;
    private final Library library;
    private final SourceSandbox sandbox;
    private final Context context;
    private final java.util.List<BiConsumer<String,String>> listeners=new java.util.concurrent.CopyOnWriteArrayList<>();
    private final LinkedHashMap<String,Item> results=new LinkedHashMap<>(),testResults=new LinkedHashMap<>();
    private final java.util.Map<String,Object> browseEpoch=new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.atomic.AtomicReference<Draft> pending=new java.util.concurrent.atomic.AtomicReference<>();
    final SourceSubscriptions subscriptions;
    private SourcePlugins(Context context,Library library) {
        this.prefs=context.getSharedPreferences("source_scripts",Context.MODE_PRIVATE);
        this.context=context; this.library=library; sandbox=new SourceSandbox(context);
        subscriptions=new SourceSubscriptions(context,this,this::send);
        migrateDomainDefaults();
    }
    private void migrateDomainDefaults(){
        try{
            SharedPreferences.Editor edit=null;
            for(String key:prefs.getAll().keySet())if(scriptId(key)){
                JSONObject record=new JSONObject(prefs.getString(key,"{}"));
                if(!record.optBoolean("allowDomains",false))continue;
                Set<String> configured=configuredHosts(record),declared=new LinkedHashSet<>();
                for(String host:declaredHosts(record.optString("code","")))addHost(declared,host);
                declared.addAll(PublicHttps.hosts(record.getJSONObject("view").optString("origin")));
                if(!configured.equals(declared))continue;
                record.put("allowDomains",false);
                if(edit==null)edit=prefs.edit();edit.putString(key,record.toString());
            }
            if(edit!=null)edit.apply();
        }catch(Exception ignored){}
    }
    /** One instance per process: the playback service and the UI must share the sandbox and the result cache. */
    static synchronized SourcePlugins get(Context context) {
        if (instance == null) { Context app = context.getApplicationContext(); instance = new SourcePlugins(app, Library.get(app)); }
        return instance;
    }
    /** The instance outlives every activity and the service, so listeners come and go instead of closing it. */
    void listen(BiConsumer<String,String> listener){if(listener!=null&&!listeners.contains(listener))listeners.add(listener);}
    void unlisten(BiConsumer<String,String> listener){if(listener!=null)listeners.remove(listener);}
    void cancelPlayback(){sandbox.cancel(SourceSandbox.PLAY);}
    private static String group(String mode){return "lx".equals(mode)?PlaybackOrder.LX:"musicfree".equals(mode)?PlaybackOrder.MF:"";}
    private boolean scriptOn(String id,String group){
        String key=group+"-enabled-"+id;
        if(!PlaybackOrder.LX.equals(group))return PlaybackOrder.MF.equals(group)&&prefs.getBoolean(key,false);
        return PlaybackOrder.scriptEnabled(id,prefs.getString("active-lx",""),prefs.contains(key)?prefs.getBoolean(key,false):null);
    }
    void enableScript(String id,boolean on){
        IO.execute(()->{try{
            JSONObject rec=read(id);String g=group(mode(rec));
            if(g.isEmpty()||on&&PlaybackOrder.LX.equals(g)&&lxCapabilities(rec).isEmpty())throw new IOException("这个脚本没有可用的播放平台。");
            boolean before=scriptOn(id,g);
            if(!persistToggle(prefs,g+"-enabled-"+id,on))throw new IOException("无法保存插件状态。");
            if(PlaybackOrder.MF.equals(g)&&before!=on)forgetBrowse(id,false);
            send("source-changed",on?"已启用脚本。":"已关闭脚本，文件仍保留。");
        }catch(Exception e){fail(e,"无法修改脚本状态。");}});
    }
    private List<String> scriptIds(String g){
        Set<String> keys=new java.util.TreeSet<>();
        for(String id:prefs.getAll().keySet())if(scriptId(id))try{if(g.equals(group(mode(read(id)))))keys.add(id);}catch(Exception ignored){}
        return PlaybackOrder.ordered(prefs.getString(g+"-order",""),keys);
    }
    private List<JSONObject> activeScripts(String g){
        List<JSONObject> out=new java.util.ArrayList<>();
        for(String id:scriptIds(g))if(scriptOn(id,g))try{out.add(read(id));}catch(Exception ignored){}
        return out;
    }
    void moveScript(String id,int delta){
        IO.execute(()->{try{
            String g=group(mode(read(id)));
            if(!g.isEmpty())saveOrder(g+"-order",shift(scriptIds(g),key->scriptOn(key,g),id,delta));
        }catch(Exception e){fail(e,"无法调整脚本顺序。");}});
    }
    void moveScriptAny(String id,int delta){
        IO.execute(()->{try{
            String g=group(mode(read(id)));
            if(!g.isEmpty())saveOrder(g+"-order",shift(scriptIds(g),key->true,id,delta));
        }catch(Exception e){fail(e,"无法调整脚本顺序。");}});
    }
    private static final String LIST_ORDER="source-list-order";
    private static final String ENABLED="source-enabled-";
    private String storedPriority(){return prefs.getString("playback-priority",StreamQuality.DEFAULT_PRIORITY);}
    private List<String> legacyOrder(){
        return PlaybackOrder.legacySources(prefs.getString("source-order",""),storedPriority(),
            context.getSharedPreferences("playback",Context.MODE_PRIVATE).getBoolean("qishui-official-first",true));
    }
    private boolean legacyOn(String key){return prefs.getBoolean("source-on-"+key,true);}
    private List<String> rankedSources(List<String> legacy){
        return PlaybackOrder.rankedSources(prefs.getString(LIST_ORDER,""),prefs.getString("source-group-order",""),legacy,this::legacyOn);
    }
    private boolean sourceOn(String key){
        String pref=ENABLED+key;
        return PlaybackOrder.sourceEnabled(key,prefs.contains(pref)?prefs.getBoolean(pref,false):null,this::legacyOn);
    }
    private int readyCount(String key){
        return PlaybackOrder.OFFICIAL_PROVIDERS.contains(key)?1:(int)scriptIds(key).stream().filter(id->scriptOn(id,key)).count();
    }
    String playbackSources(){
        List<String> legacy=legacyOrder(), ranked=rankedSources(legacy);
        JSONArray rows=new JSONArray();
        try{
            for(String key:PlaybackOrder.activeSources(ranked,legacy,id->true,""))
                rows.put(new JSONObject().put("id",key).put("on",sourceOn(key)).put("ready",readyCount(key)));
            return new JSONObject().put("rows",rows).put("originalFirst",ranked.contains(PlaybackOrder.OFFICIAL)).toString();
        }catch(Exception e){return "{}";}
    }
    void enableSource(String key,boolean on){
        if(!PlaybackOrder.SOURCES.contains(key))return;
        IO.execute(()->{
            if(persistToggle(prefs,ENABLED+key,on))send("source-changed",on?"已启用此来源。":"已关闭此来源，其他配置不变。");
            else send("source-error","无法保存来源设置。");
        });
    }
    void moveSource(String key,int delta){
        IO.execute(()->{try{
            List<String> legacy=legacyOrder();
            List<String> rows=PlaybackOrder.activeSources(rankedSources(legacy),legacy,id->true,"");
            saveOrder(LIST_ORDER,shift(rows,id->sourceOn(id)&&readyCount(id)>0,key,delta));
        }catch(Exception e){fail(e,"无法调整来源顺序。");}});
    }
    void moveSourceDisabled(String key,int delta){
        IO.execute(()->{try{
            List<String> legacy=legacyOrder();
            List<String> rows=PlaybackOrder.activeSources(rankedSources(legacy),legacy,id->true,"");
            saveOrder(LIST_ORDER,shift(rows,id->!sourceOn(id),key,delta));
        }catch(Exception e){fail(e,"无法调整来源顺序。");}});
    }
    private static List<String> shift(List<String> order,java.util.function.Predicate<String> enabled,String id,int delta){
        if(delta==0||order==null)return null;int step=delta>0?1:-1;List<String> next=order;
        for(int i=0;i<Math.abs(delta);i++){next=PlaybackOrder.move(next,enabled,id,step);if(next==null)return null;}return next;
    }
    private void saveOrder(String key,List<String> order)throws IOException{
        if(order==null)throw new IOException("此来源已在边界或启用状态已变化。");
        String before=prefs.getString(key,null);
        if(!prefs.edit().putString(key,String.join(",",order)).commit()){
            prefs.edit().putString(key,before).apply();throw new IOException("排序保存失败。");
        }
        send("source-changed","已保存顺序，下次取流生效。");
    }
    void setCrossSource(boolean on){saveToggle(prefs,"cross-source",on);}
    boolean crossSource(){return prefs.getBoolean("cross-source",false);}
    boolean fuzzyMatch(){return context.getSharedPreferences("playback",Context.MODE_PRIVATE).getBoolean("fuzzyMatch",false);}
    void setFuzzyMatch(boolean on){saveToggle(context.getSharedPreferences("playback",Context.MODE_PRIVATE),"fuzzyMatch",on);}
    private static boolean persistToggle(SharedPreferences owner,String key,boolean value){
        boolean existing=owner.contains(key),previous=owner.getBoolean(key,false);
        if(owner.edit().putBoolean(key,value).commit())return true;
        SharedPreferences.Editor undo=owner.edit();if(existing)undo.putBoolean(key,previous);else undo.remove(key);undo.apply();return false;
    }
    private void saveToggle(SharedPreferences owner,String key,boolean value){IO.execute(()->{
        if(persistToggle(owner,key,value))send("source-changed","播放与换源设置已保存。");
        else send("source-error","未能保存设置。");
    });}
    void setAllowDomains(String id,boolean on){setAllowDomains(id,on,(ok,note)->{});}
    void setAllowDomains(String id,boolean on,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            JSONObject record=read(id);record.put("allowDomains",on);
            if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("未能保存域名开关。");
            send("source-changed",on?"已允许为这个音源设置域名。":"已关闭自定义域名，仅使用脚本声明的域名。");
            done.accept(true,on?"已开启域名限制。":"已关闭域名限制，脚本可访问任意公网地址。");
        }catch(Exception e){fail(e,"无法更新域名开关。");done.accept(false,editError(e,"无法更新域名开关。"));}});
    }
    void setDomains(String id,String raw){setDomains(id,raw,(ok,note)->{});}
    void setDomains(String id,String raw,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            JSONObject record=read(id);Set<String> next=PublicHttps.hosts(raw);
            // Hosts the script declares for itself are not the user's to remove; only their own additions are replaced.
            for(String host:declaredHosts(record.optString("code","")))addHost(next,host);
            next.addAll(PublicHttps.hosts(record.getJSONObject("view").optString("origin")));
            if(next.size()>MAX_HOSTS)throw new IOException("最多允许 "+MAX_HOSTS+" 个域名（含导入域名）。");
            record.put("hosts",new JSONArray(next)).put("allowDomains",true);
            if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("未能保存域名许可。");
            send("source-changed","允许域名已更新。");done.accept(true,"域名白名单已保存并开启。");
        }catch(Exception e){fail(e,"无法更新允许域名。");done.accept(false,editError(e,"无法更新允许域名。"));}});
    }
    static JSONArray playbackProviders(JSONObject record){
        JSONObject view=record==null?null:record.optJSONObject("view");
        return view!=null&&"lx".equals(view.optString("mode"))?view.optJSONArray("providers"):null;
    }
    static java.util.Map<String,List<String>> lxCapabilities(JSONObject record){
        java.util.Map<String,List<String>> out=new LinkedHashMap<>();
        JSONArray rows=playbackProviders(record);
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String key=row.optString("key");if(PlatformBrowse.kind(key).isEmpty())continue;
            List<String> types=new java.util.ArrayList<>();JSONArray declared=row.optJSONArray("qualitys");
            for(int j=0;declared!=null&&j<declared.length();j++){String type=declared.optString(j);if(!type.isEmpty())types.add(type);}
            out.put(key,types);
        }
        return out;
    }
    PlaybackResolver resolve(Library.Track track,String preference){
        if("script".equals(track.kind))try{
            Item item=playableItem(track.id);
            if(item==null)return null;
            JSONObject record=new JSONObject(item.stamp.record);boolean lx="lx".equals(mode(record));
            PlaybackResolver request=new PlaybackResolver(context,track,preference,Collections.singletonList(lx?PlaybackOrder.LX:PlaybackOrder.MF),storedPriority(),true,
                lx?Collections.singletonList(record):Collections.emptyList(),lx?Collections.emptyList():Collections.singletonList(record),false);
            if(lx)request.lxItem(item.raw);else request.pluginItem(item.plugin,item.raw);return request;
        }catch(Exception e){return null;}
        List<String> legacy=legacyOrder();
        List<String> groups=PlaybackOrder.activeSources(rankedSources(legacy),legacy,this::sourceOn,PlatformBrowse.code(track.kind));
        boolean pluginFallback=!groups.contains(PlatformBrowse.code(track.kind));
        return new PlaybackResolver(context,track,preference,groups,storedPriority(),crossSource()||pluginFallback,
            groups.contains(PlaybackOrder.LX)?activeScripts(PlaybackOrder.LX):Collections.emptyList(),
            groups.contains(PlaybackOrder.MF)?activeScripts(PlaybackOrder.MF):Collections.emptyList(),false);
    }

    PlaybackResolver resolveFor(Library.Track track,String preference,String key){
        if("script".equals(track.kind))return resolve(track,preference);
        String provider=key!=null&&key.startsWith("native:")?PlatformBrowse.code(key.substring(7)):key;
        if(!PlaybackOrder.LX.equals(provider)&&!PlaybackOrder.MF.equals(provider)&&(provider==null||provider.startsWith("mf:")))return null;
        if(provider.startsWith("mf:"))provider=PlaybackOrder.MF;
        java.util.List<org.json.JSONObject> lx=PlaybackOrder.LX.equals(provider)?activeScripts(PlaybackOrder.LX):Collections.emptyList();
        java.util.List<org.json.JSONObject> mf=PlaybackOrder.MF.equals(provider)?activeScripts(PlaybackOrder.MF):Collections.emptyList();
        return new PlaybackResolver(context,track,preference,Collections.singletonList(provider),storedPriority(),true,lx,mf,false);
    }
    private void send(String key,Object val){
        String text=String.valueOf(val);
        for(BiConsumer<String,String> listener:listeners)try{listener.accept(key,text);}catch(RuntimeException ignored){}
    }
    private void fail(Exception e,String text){send("source-error",PublicHttps.message(e,text));}
    private static final class Draft {
        final String code,mode,origin,token,hash,updateUrl,replaceId,baseHash,version;
        final Set<String> hosts;
        final boolean local;
        Draft(String code,String mode,String origin,Set<String> hosts,String digest,String updateUrl,String replaceId,String baseHash,String version,boolean local){
            this.code=code;this.mode=mode;this.origin=origin;this.hosts=Collections.unmodifiableSet(hosts);this.local=local;
            this.hash=digest;this.updateUrl=updateUrl;this.replaceId=replaceId;this.baseHash=baseHash;this.version=version;token=UUID.randomUUID().toString();
        }
        boolean manualReplace(){return local&&!replaceId.isEmpty()&&version.isEmpty();}
    }
    private static final class Item {
        final String plugin;final BrowseStamp stamp;final JSONObject raw;final Library.Track view;
        Item(BrowseStamp stamp,JSONObject raw,Library.Track view){this.stamp=stamp;this.plugin=stamp.id;this.raw=raw;this.view=view;}
    }
    static String digest(byte[] bytes)throws Exception {
        StringBuilder digest=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.ROOT,"%02x",b&255));
        return digest.toString();
    }
    private JSONObject catalogRow(String id,JSONObject record,boolean enabled,int rank)throws Exception{
        JSONObject view=new JSONObject(record.getJSONObject("view").toString());Update update=updates.get(id);
        String address=updateAddress(record),code=record.optString("code"),home=homepage(record);
        return view.put("active",enabled).put("playOrder",rank).put("hosts",record.optJSONArray("hosts")).put("allowDomains",record.optBoolean("allowDomains",false))
            .put("author",Library.label(view.optString("author",SourceVersions.header(code,"author")),"",100))
            .put("description",Library.label(view.optString("description",SourceVersions.header(code,"description")),"",300))
            .put("homepage",home.isEmpty()?"":URI.create(home).getHost())
            .put("local",record.optBoolean("local",view.optString("origin").startsWith("本地")))
            .put("updateState",update!=null?update.status:address.isEmpty()?"no-url":checking.get()?"checking":"ready")
            .put("updateVersion",update==null?"":update.version).put("updateHost",address.isEmpty()?"":URI.create(address).getHost());
    }
    String catalog(){
        JSONArray rows=new JSONArray();
        for(String g:new String[]{PlaybackOrder.LX,PlaybackOrder.MF}){
            int rank=0;
            for(String id:scriptIds(g))try{boolean enabled=scriptOn(id,g);rows.put(catalogRow(id,read(id),enabled,enabled?rank++:-1));}
            catch(Exception ignored){}
        }
        return rows.toString();
    }
    static final class EditTarget {
        final String id;
        final JSONObject view;
        final int activeCount;
        private final SourceEditStamp stamp;
        private EditTarget(String id,JSONObject view,int activeCount,SourceEditStamp stamp){this.id=id;this.view=view;this.activeCount=activeCount;this.stamp=stamp;}
    }
    private SourceEditStamp editStamp(String id,String group)throws Exception{
        return new SourceEditStamp(browseEpoch.computeIfAbsent(id,ignored->new Object()),id,prefs.getString(id,null),
            prefs.getString(MusicFreeVariables.slot(id),null),prefs.getString(group+"-order",null),String.valueOf(scriptOn(id,group)));
    }
    private JSONObject requireEdit(EditTarget target)throws Exception{
        if(target==null||!prefs.contains(target.id))throw new IOException(SourceEditStamp.STALE);
        JSONObject record=read(target.id);
        if(!target.stamp.matches(editStamp(target.id,group(mode(record)))))throw new IOException(SourceEditStamp.STALE);
        return record;
    }
    private static String editError(Exception failure,String fallback){String reason=failure.getMessage();return SourceEditStamp.STALE.equals(reason)||SourceEditStamp.HOSTS_CHANGED.equals(reason)?reason:fallback;}
    private EditTarget editTarget(String id,JSONObject record)throws Exception{
        String g=group(mode(record));List<String> active=scriptIds(g);active.removeIf(key->!scriptOn(key,g));int rank=active.indexOf(id);
        JSONObject view=catalogRow(id,record,rank>=0,rank).put("hosts",new JSONArray(configuredHosts(record)));
        return new EditTarget(id,view,active.size(),editStamp(id,g));
    }
    void readEditTarget(String id,BiConsumer<EditTarget,String> done){IO.execute(()->{
        try{done.accept(editTarget(id,read(id)),null);}
        catch(Exception missing){done.accept(null,"该脚本已移除或暂时无法读取。");}
    });}
    String displayName(String id){try{return Library.label(read(id).getJSONObject("view").optString("name"),"",80);}catch(Exception unavailable){return "";}}
    static Set<String> playbackHosts(JSONObject record)throws Exception{return hosts(record);}
    static boolean scriptId(String id){return id!=null&&id.matches("js-[0-9a-f]{24}");}
    JSONArray backupScripts()throws Exception{
        JSONArray result=new JSONArray();
        for(String id:new java.util.TreeSet<>(prefs.getAll().keySet()))if(scriptId(id)){
            JSONObject row=read(id);if(row!=null)result.put(row);
        }
        return result;
    }
    synchronized int restoreBackupScripts(JSONArray rows)throws Exception{
        SharedPreferences.Editor edit=prefs.edit();int added=0;
        long remaining=64-prefs.getAll().keySet().stream().filter(SourcePlugins::scriptId).count();
        java.util.Set<String> seen=new java.util.HashSet<>();
        for(int i=0;i<Math.min(64,rows.length())&&added<remaining;i++){
            JSONObject row=rows.optJSONObject(i),view=row==null?null:row.optJSONObject("view");if(view==null)continue;
            String code=row.optString("code"),protocol=view.optString("mode"),g=group(protocol);
            byte[] bytes=code.getBytes(java.nio.charset.StandardCharsets.UTF_8);if(bytes.length==0||bytes.length>SourceVersions.MAX_SCRIPT||g.isEmpty())continue;
            String id="js-"+digest(bytes).substring(0,24);if(prefs.contains(id)||!seen.add(id))continue;
            view.put("id",id);JSONObject record=new JSONObject().put("view",view).put("code",code).put("hosts",new JSONArray())
                .put("updateUrl","").put("local",true);
            edit.putString(id,record.toString()).putBoolean(g+"-enabled-"+id,false);added++;
        }
        if(added>0&&!edit.commit())throw new IOException("恢复音源失败，未覆盖已有脚本。");
        return added;
    }
    private JSONObject read(String id)throws Exception {
        if(!scriptId(id)||!prefs.contains(id))throw new IOException("该音源未导入或已移除。");
        return new JSONObject(prefs.getString(id,"{}"));
    }
    private static String homepage(JSONObject record){
        try{
            String url=record.getJSONObject("view").optString("homepage");
            if(url.isEmpty())url=SourceVersions.header(record.getString("code"),"homepage");
            return SourceVersions.url(url).toASCIIString();
        }catch(Exception e){return "";}
    }
    String homepage(String id){try{return homepage(read(id));}catch(Exception e){return "";}}
    String homepage(EditTarget target){try{return homepage(requireEdit(target));}catch(Exception e){return "";}}
    void restrictDomains(EditTarget target,BiConsumer<Boolean,String> done){IO.execute(()->{try{
        JSONObject record=requireEdit(target);Set<String> allowed=configuredHosts(record);
        if(allowed.size()>MAX_HOSTS)throw new IOException("域名范围过长。");
        record.put("hosts",new JSONArray(allowed)).put("allowDomains",true);
        commitEdit(prefs.edit().putString(target.id,record.toString()),"未能保存域名限制。",target.id);
        forgetBrowse(target.id,false);installResult(done,true,"已限制到当前已列域名范围。");
    }catch(Exception e){installResult(done,false,editError(e,"未保存域名限制，原设置保留。"));}}); }
    private static class Update{
        final String status,version,code,address,baseHash;
        final long checked=android.os.SystemClock.elapsedRealtime();
        Update(String status){this(status,"","","","");}
        Update(String status,String version,String code,String address,String baseHash){this.status=status;this.version=version;this.code=code;this.address=address;this.baseHash=baseHash;}
    }
    private static String safeUpdateAddress(String raw){try{return SourceVersions.url(raw).toASCIIString();}catch(IOException e){return "";}}
    private static String declaredUpdate(String code,Set<String> allowed){
        String u=safeUpdateAddress(SourceVersions.header(code,"updateUrl"));
        return !u.isEmpty()&&allowed.contains(URI.create(u).getHost().toLowerCase(Locale.ROOT))?u:"";
    }
    private static String updateAddress(JSONObject record)throws Exception{
        String url=safeUpdateAddress(record.optString("updateUrl"));
        return url.isEmpty()?declaredUpdate(record.optString("code"),configuredHosts(record)):url;
    }
    private static String storedHash(JSONObject record)throws Exception{return digest(record.getString("code").getBytes(java.nio.charset.StandardCharsets.UTF_8));}
    private Update fetchUpdate(JSONObject record)throws Exception{
        String address=updateAddress(record),protocol=mode(record),installed=record.getJSONObject("view").optString("version");
        if(address.isEmpty())return new Update("no-url");
        if(!SourceVersions.valid(installed))return new Update("unknown");
        String code=SourceVersions.download(URI.create(address)),version=SourceVersions.version(code,protocol);
        if(version.isEmpty())return new Update("unknown");int order=SourceVersions.compare(version,installed);
        return order>0?new Update("available",version,code,address,storedHash(record)):new Update(order==0?"current":"older");
    }
    void checkUpdates(boolean manual){
        if(!checking.compareAndSet(false,true))return;
        send("source-versions","");
        VERSION_IO.execute(()->{
            try{
                for(String id:prefs.getAll().keySet()){
                    if(!id.matches("js-[0-9a-f]{24}"))continue;
                    Update old=updates.get(id);
                    if(!manual&&old!=null&&android.os.SystemClock.elapsedRealtime()-old.checked<6*60*60*1000L)continue;
                    try{
                        JSONObject record=read(id);Update result=fetchUpdate(record);
                        if(record.toString().equals(prefs.getString(id,"")))updates.put(id,result);
                    }catch(Exception e){if(prefs.contains(id))updates.put(id,new Update("failed"));}
                }
            }finally{checking.set(false);send("source-versions","");}
        });
    }
    void setUpdateUrl(String id,String value){saveUpdateUrl(id,value,null,null);}
    void setUpdateUrl(EditTarget target,String value,BiConsumer<Boolean,String> done){saveUpdateUrl(target.id,value,target,done);}
    private void saveUpdateUrl(String id,String value,EditTarget expected,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            String address=SourceVersions.url(value).toASCIIString();
            synchronized(this){
                JSONObject record=expected==null?read(id):requireEdit(expected);record.put("updateUrl",address);
                commitEdit(prefs.edit().putString(id,record.toString()),"未能保存更新地址。",id);updates.remove(id);
            }
            installResult(done,true,"更新链接已保存。");if(done==null)checkUpdates(false);
        }catch(Exception e){if(done==null)fail(e,"不能保存该地址，原设置未改动。");
            else installResult(done,false,editError(e,"未保存。请使用无账号、无参数的公开 HTTPS 文件地址。"));}});
    }
    private Draft updateDraft(String id,JSONObject record,Update candidate,boolean preserveHosts)throws Exception{
        if(candidate==null||!"available".equals(candidate.status)||!candidate.address.equals(updateAddress(record))||!candidate.baseHash.equals(storedHash(record)))
            throw new IOException("没有可用的新版，请重新检查更新。");
        Set<String> allowed=configuredHosts(record);
        if(preserveHosts||record.optBoolean("allowDomains",false))allowed=SourceEditStamp.keepHosts(allowed,declaredHosts(candidate.code));
        return new Draft(candidate.code,mode(record),record.getJSONObject("view").optString("origin"),allowed,
            digest(candidate.code.getBytes(java.nio.charset.StandardCharsets.UTF_8)),candidate.address,id,candidate.baseHash,candidate.version,
            record.optBoolean("local",record.getJSONObject("view").optString("origin").startsWith("本地")));
    }
    void previewUpdate(String id){
        IO.execute(()->{try{
            JSONObject record=read(id);Draft draft=updateDraft(id,record,updates.get(id),false);pending.set(draft);
            send("source-update-preview",new JSONObject().put("id",id).put("token",draft.token).put("name",record.getJSONObject("view").optString("name"))
                .put("from",record.getJSONObject("view").optString("version")).put("version",draft.version).put("host",URI.create(draft.updateUrl).getHost()));
        }catch(Exception e){fail(e,"未能准备更新，原音源未改动。");}});
    }
    void prepareUpdate(EditTarget target,BiConsumer<ImportReview,String> done){
        VERSION_IO.execute(()->{try{
            JSONObject record=requireEdit(target);Update result=fetchUpdate(record);requireEdit(target);
            if("available".equals(result.status))done.accept(new ImportReview(updateDraft(target.id,record,result,true),target),null);
            else done.accept(null,"current".equals(result.status)?"已是最新版，未修改脚本。":"older".equals(result.status)?"线上版本较旧，未降级。":
                "no-url".equals(result.status)?"未配置更新链接。":"本地或线上脚本未声明可比较的版本。旧脚本未改动。");
        }catch(Exception failure){done.accept(null,editError(failure,"检查更新失败，旧脚本仍保留。请检查网络或地址。"));}});
    }
    java.util.List<Library.Track> knownTracks(String kind){
        java.util.List<Library.Track> rows=library.knownTracks(kind);
        if(!PlatformCatalog.MG.equals(kind))return rows;
        java.util.List<Item> items;
        synchronized(results){items=new java.util.ArrayList<>(results.values());}
        java.util.Map<String,Boolean> migu=new java.util.HashMap<>();
        for(Item item:items){
            String id=item.raw.optString("copyrightId");
            if(!PlatformCatalog.trackId(kind,id))continue;
            boolean typed=migu.computeIfAbsent(item.plugin,key->{try{
                JSONObject view=read(key).getJSONObject("view");
                return "musicfree".equals(view.optString("mode"))&&view.optString("platform",view.optString("name")).trim().matches("(?i)咪咕(?:音乐)?|migu|mg");
            }catch(Exception e){return false;}});
            if(typed)rows.add(Library.networkTrack(kind,id,item.view.title,item.view.artist,item.view.duration));
        }
        return rows;
    }
    Library.Track artwork(String id){synchronized(results){Item item=results.get(id);return item==null?null:item.view;}}
    static String detectProtocol(String code){
        if(code==null)return "musicfree";
        // LX 的特征比 MusicFree 宽：脚本常见写法有 globalThis.lx、globalThis['lx']、解构 EVENT_NAMES、lx.utils。
        boolean lx=java.util.regex.Pattern.compile(
            "\\bEVENT_NAMES\\b"
            + "|\\b(?:globalThis|window|self)\\s*(?:\\.\\s*lx\\b|\\[\\s*['\"]lx['\"]\\s*\\])"
            + "|\\blx\\s*\\.\\s*(?:on|send|request|utils|env|version)\\b"
        ).matcher(code).find();
        if(lx)return "lx";
        // MusicFree 的正脸特征：导出对象里带 getMediaSource / getMusicInfo。
        boolean musicfree=java.util.regex.Pattern.compile("module\\s*\\.\\s*exports\\s*=|\\b(?:getMediaSource|getMusicInfo)\\b").matcher(code).find();
        // MusicFree 有硬性特征（播放必须实现 getMediaSource）；认不出来的一律按 LX 处理。
        // 之前反过来兜底成 MusicFree，导致混淆过的 LX 脚本（标识符 unicode 转义）被误判。
        return musicfree?"musicfree":"lx";
    }
    /** Public hosts a script declares for itself, so its own API calls are not blocked as unapproved. */
    static Set<String> declaredHosts(String code){
        Set<String> hosts=new LinkedHashSet<>();
        if(code==null||code.isEmpty()||code.length()>SourceVersions.MAX_SCRIPT)return hosts;
        for(Matcher url=HTTPS_HOST.matcher(code);url.find()&&hosts.size()<MAX_HOSTS;){
            String host=cleanHost(url.group(1));
            if(!host.isEmpty())hosts.add(host);
        }
        for(Matcher quoted=QUOTED.matcher(code);quoted.find()&&hosts.size()<MAX_HOSTS;){
            String literal=quoted.group(1).toLowerCase(Locale.ROOT);
            if(!BARE_HOST.matcher(literal).matches())continue;
            String suffix=literal.substring(literal.lastIndexOf('.')+1);
            if(!suffix.matches("[a-z]{2,10}")||FILE_SUFFIX.contains(suffix))continue;
            addHost(hosts,literal);
        }
        return hosts;
    }
    static final int MAX_HOSTS=20;
    private static final Pattern HTTPS_HOST=Pattern.compile("(?i)https://([a-z0-9][a-z0-9.\\-]{2,252})");
    private static final Pattern QUOTED=Pattern.compile("['\"`]([a-z0-9][a-z0-9.\\-]{2,119})['\"`]",Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_HOST=Pattern.compile("^[a-z0-9-]+(?:\\.[a-z0-9-]+)+$");
    private static final Set<String> FILE_SUFFIX=new HashSet<>(java.util.Arrays.asList("js","json","php","html","css","png","jpg","jpeg","webp","gif","mp3","flac","m4a","wav","ogg","lrc","txt","xml","svg"));
    private static String cleanHost(String value){
        try{return PublicHttps.hostname(value);}catch(IOException e){return "";}
    }
    private static void addHost(Set<String> hosts,String value){
        if(value==null||hosts.size()>=MAX_HOSTS)return;
        String host=cleanHost(value);
        if(!host.isEmpty())hosts.add(host);
    }
    void installSubscription(JSONObject member,String extra,boolean reviewed,Consumer<String> done){
        IO.execute(()->{try{
            URI declared=reviewed?SourceVersions.url(member.getString("url")):PublicHttps.parse(member.getString("url"),null);
            String address=declared.toASCIIString();
            PublicHttps.Data got=reviewed?null:PublicHttps.get(address,null,SourceVersions.MAX_SCRIPT,"application/javascript, text/plain, */*");
            String origin=got==null?declared.getHost():got.uri.getHost();
            String code=got==null?SourceVersions.download(declared):got.utf8().replaceFirst("^\uFEFF","").trim();
            if(code.isEmpty()||code.startsWith("<")||code.startsWith("{")||code.startsWith("["))throw new IOException("插件地址没有返回 JS 脚本。");
            String protocol=member.optString("mode","musicfree"),hash=digest(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String existing="";JSONObject previous=null;
            for(String key:prefs.getAll().keySet())if(scriptId(key)){
                JSONObject record=read(key);
                if(address.equals(record.optString("subscriptionUrl"))||address.equals(record.optString("updateUrl"))){existing=key;previous=record;break;}
            }
            final String id=existing.isEmpty()?"js-"+hash.substring(0,24):existing;
            final JSONObject old=previous;
            final String snapshot=prefs.getString(id,"");
            if(old==null&&!snapshot.isEmpty()||old!=null&&hash.equals(storedHash(old))){done.accept("");return;}
            final EditTarget expected=reviewed&&old!=null?editTarget(id,old):null;
            String offered=SourceVersions.version(code,protocol);
            if(expected!=null){
                String current=old.getJSONObject("view").optString("version");
                if(!mode(old).equals(protocol)||!SourceVersions.valid(current)||offered.isEmpty()||SourceVersions.compare(offered,current)<=0){
                    done.accept("没有可确认的更高兼容版本，保留旧插件。");return;
                }
            }
            Set<String> allowed=PublicHttps.hosts(reviewed?"":extra==null?"":extra);
            addHost(allowed,origin);for(String host:declaredHosts(code))addHost(allowed,host);
            if(old!=null){
                Set<String> prior=configuredHosts(old);
                if(reviewed||old.optBoolean("allowDomains",false))SourceEditStamp.keepHosts(prior,declaredHosts(code));
                allowed.clear();allowed.addAll(prior);
            }
            if(allowed.size()>MAX_HOSTS)throw new IOException("插件域名声明超过上限。");
            sandbox.run(SourceSandbox.INSPECT,new JSONObject().put("code",code).put("mode",protocol).put("op","inspect").put("args",new JSONObject()),
                reviewed?Collections.emptySet():allowed,result->IO.execute(()->{
                try{
                    JSONObject info=result.optJSONObject("value");
                    if(info==null)throw new IOException("隔离校验失败。");
                    if(!snapshot.equals(prefs.getString(id,"")))throw new IOException(SourceEditStamp.STALE);
                    long count=prefs.getAll().keySet().stream().filter(SourcePlugins::scriptId).count();
                    if(count>=64&&!prefs.contains(id))throw new IOException("最多保存 64 个插件。");
                    String version=Library.label(info.optString("version"),"",32);
                    if(expected!=null&&(!SourceVersions.valid(version)||SourceVersions.compare(version,offered)!=0))throw new IOException("版本不一致。");
                    JSONObject view=new JSONObject().put("id",id).put("mode",protocol).put("origin",origin)
                        .put("name",Library.label(info.optString("name"),member.optString("name","MusicFree"),80))
                        .put("platform",Library.label(info.optString("platform"),"",80)).put("version",version)
                        .put("providers",info.optJSONArray("providers")).put("lyric",info.optBoolean("lyric"));
                    addMetadata(view,info);
                    JSONObject record=new JSONObject().put("view",view).put("code",code).put("hosts",new JSONArray(allowed)).put("updateUrl",address).put("subscriptionUrl",address);
                    if(old!=null)record.put("allowDomains",old.optBoolean("allowDomains",false));else record.put("allowDomains",false);
                    savePluginRecord(id,old,record,hash,true,reviewed,expected);
                    forgetBrowse(id,false);updates.remove(id);done.accept("");
                }catch(Exception e){done.accept(reviewed?editError(e,"未能校验或保存此插件，原版本保留。"):PublicHttps.message(e,"导入失败，旧插件保留。"));}
            }));
        }catch(Exception e){done.accept(reviewed?editError(e,"未能读取或校验此插件，原版本保留。"):PublicHttps.message(e,"插件下载失败。"));}});
    }
    void fetch(String address,String mode,String allowed){fetch(address,mode,allowed,null);}
    void prepareLink(String address,BiConsumer<ImportReview,String> done){fetch(address,"auto","",done);}
    private void fetch(String address,String mode,String allowed,BiConsumer<ImportReview,String> done){
        if(done==null)pending.set(null);
        IO.execute(()->{
            try{
                if(mode==null||!mode.matches("auto|musicfree|lx|json"))throw new IOException("请选择支持的音源格式。");
                URI url=done==null?PublicHttps.parse(address,null):PublicHttps.httpsAddress(address);
                Set<String> hosts=PublicHttps.hosts(allowed);
                addHost(hosts,url.getHost());
                String accept="application/javascript, text/plain, application/json, */*";
                PublicHttps.Data downloaded=done==null?PublicHttps.get(url.toString(),null,SourceVersions.MAX_SCRIPT,accept):
                    PublicHttps.getHttps(url.toString(),SourceVersions.MAX_SCRIPT,accept);
                addHost(hosts,downloaded.uri.getHost());
                String code=downloaded.utf8().replaceFirst("^\uFEFF", "").trim();
                if(code.isEmpty()||code.startsWith("<"))throw new IOException("链接返回的是网页或空内容，请复制 JS／JSON 的直链。");
                if(code.startsWith("{")||code.startsWith("[")) {
                    if(done!=null){done.accept(null,"该地址是 JSON 清单或订阅，请使用订阅与清单入口。");return;}
                    send("source-feed",new JSONObject().put("text",code).put("url",downloaded.uri.toASCIIString()).put("domains",allowed));
                    return;
                }
                // The script calls its own API hosts; without them every request is refused and it reports a
                // generic network failure. Declared hosts are added silently and shown in the preview.
                for(String declared:declaredHosts(code))addHost(hosts,declared);
                String protocol="auto".equals(mode)?detectProtocol(code):mode;
                String up=declaredUpdate(code,hosts);
                if(up.isEmpty())up=safeUpdateAddress(downloaded.uri.toASCIIString());
                deliverReview(new Draft(code,protocol,downloaded.uri.getHost(),hosts,digest(downloaded.bytes),up,"","","",false),done);
            }catch(Exception e){if(done==null)fail(e,"无法读取在线音源，请检查 HTTPS 地址与网络。");else done.accept(null,"未能读取 JS 直链，请检查公开 HTTPS 地址与网络。");}
        });
    }
    /** Preview permissions before running either a new local script or its replacement. */
    void previewFile(String text,String replaceId){previewFile(text,replaceId,null,null);}
    void prepareFile(String text,EditTarget target,BiConsumer<ImportReview,String> done){previewFile(text,target==null?"":target.id,target,done);}
    private void previewFile(String text,String replaceId,EditTarget target,BiConsumer<ImportReview,String> done){
        IO.execute(()->{try{
            if(text==null||text.trim().isEmpty())throw new IOException("文件是空的。");
            char first=text.trim().charAt(0);
            if(done!=null&&(first=='{'||first=='['||first=='<')){
                done.accept(null,"该文件不是可导入的 JS 脚本，清单与订阅请使用相应入口。");return;
            }
            byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(bytes.length>SourceVersions.MAX_SCRIPT)throw new IOException("脚本超过 4 MB，未导入。");
            JSONObject old=target!=null?requireEdit(target):replaceId.isEmpty()?null:read(replaceId);
            Set<String> allow=new LinkedHashSet<>(declaredHosts(text));
            if(target!=null)allow=SourceEditStamp.keepHosts(configuredHosts(old),allow);
            else if(old!=null)allow.addAll(configuredHosts(old));
            if(allow.size()>MAX_HOSTS)throw new IOException("脚本域名超出限制，原脚本未改动。");
            String update=old==null?declaredUpdate(text,allow):updateAddress(old);
            String protocol=old==null?detectProtocol(text):mode(old);
            String base=old==null?"":storedConfigHash(old);
            Draft draft=new Draft(text,protocol,"本地脚本",allow,digest(bytes),update,replaceId,base,"",true);
            if(target==null)deliverReview(draft,done);else done.accept(new ImportReview(draft,target),null);
        }catch(Exception e){if(done==null)fail(e,"无法预览本地脚本，原配置未改动。");else done.accept(null,editError(e,"未能预览本地脚本，文件为空、过大或格式不支持。"));}});
    }
    static final class ImportReview {
        final String mode,origin,hash,name,from,version;
        final boolean replacing,update;
        final Set<String> hosts;
        private final EditTarget target;
        private final SourceApproval<Draft> approval;
        private ImportReview(Draft draft,EditTarget target){
            this.target=target;mode=draft.mode;origin=draft.origin;hash=draft.hash;
            replacing=target!=null;update=replacing&&!draft.version.isEmpty();
            name=replacing?target.view.optString("name","JS 音源"):"";from=replacing?target.view.optString("version"):"";
            version=update?draft.version:SourceVersions.version(draft.code,draft.mode);
            hosts=java.util.Collections.unmodifiableSet(new LinkedHashSet<>(draft.hosts));approval=new SourceApproval<>(draft);
        }
        void cancel(){approval.cancel();}
    }
    private void deliverReview(Draft draft,BiConsumer<ImportReview,String> done)throws Exception{
        if(done==null)preview(draft);else done.accept(new ImportReview(draft,null),null);
    }
    private void preview(Draft draft)throws Exception{
        pending.set(draft);
        send("source-preview",new JSONObject().put("token",draft.token).put("mode",draft.mode).put("origin",draft.origin)
            .put("hosts",new JSONArray(draft.hosts)).put("sha256",draft.hash).put("local",draft.local).put("replace",!draft.replaceId.isEmpty()));
    }
    private static String storedConfigHash(JSONObject record)throws Exception{
        return digest(record.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    void install(String token){
        Draft draft=pending.get();
        if(draft==null||!draft.token.equals(token)||!pending.compareAndSet(draft,null)){send("source-error","请重新读取 JS 链接。");return;}
        install(draft,null,null);
    }
    void install(ImportReview review,BiConsumer<Boolean,String> done){
        Draft draft=review==null?null:review.approval.confirm();
        if(draft==null){done.accept(false,"确认已失效，请重新预览。");return;}
        EditTarget expected=review.target;
        IO.execute(()->{
            try{if(expected!=null)requireEdit(expected);install(draft,expected,done);}
            catch(Exception failure){installResult(done,false,editError(failure,"未能确认脚本，原配置未改动。"));}
        });
    }
    private void installResult(BiConsumer<Boolean,String> done,boolean ok,String message){
        send(ok?"source-changed":"source-error",message);if(done!=null)done.accept(ok,message);
    }
    private void install(Draft draft,EditTarget expected,BiConsumer<Boolean,String> done){
        boolean reviewed=done!=null;
        if("json".equals(draft.mode)){
            IO.execute(()->{try{
                JSONArray rows=SourceSubscriptions.audioRows(SourceSubscriptions.audioDocument(draft.code),draft.hosts);
                library.saveUrls(rows);send("library","");installResult(done,true,"音源清单已加入音乐库。");
            }catch(Exception invalid){installResult(done,false,"清单格式或地址无效，原有曲库未改动。");}});
            return;
        }
        invoke(draft.code,draft.mode,draft.hosts,"inspect",new JSONObject(),result->{
            IO.execute(()->{
                try{
                    boolean replacing=!draft.replaceId.isEmpty();
                    String id=replacing?draft.replaceId:"js-"+draft.hash.substring(0,24);
                    JSONObject current=expected!=null?requireEdit(expected):replacing?read(id):null;
                    boolean manual=draft.manualReplace();
                    if(replacing&&(manual?!draft.baseHash.equals(storedConfigHash(current)):
                        !draft.baseHash.equals(storedHash(current))||!draft.updateUrl.equals(updateAddress(current))||!draft.hosts.equals(configuredHosts(current))))
                        throw new IOException("音源设置已变化，旧脚本未改动，请重新操作。");
                    if(!replacing&&prefs.contains(id)){installResult(done,true,"相同脚本已导入，保留原设置。");return;}
                    if(prefs.getAll().keySet().stream().filter(SourcePlugins::scriptId).count()>=64&&!prefs.contains(id))throw new IOException("最多保存 64 个 JS 音源。");
                    String version=Library.label(result.optString("version"),"",32);
                    if(replacing&&!manual&&(!SourceVersions.valid(version)||SourceVersions.compare(version,draft.version)!=0))throw new IOException("新版声明与检查结果不符，旧版本未改动。");
                    JSONObject view=new JSONObject().put("id",id).put("mode",draft.mode).put("origin",draft.origin)
                        .put("name",Library.label(result.optString("name"),"JS 音源",80)).put("version",version).put("platform",Library.label(result.optString("platform"),"",80))
                        .put("providers",result.optJSONArray("providers")).put("lyric",result.optBoolean("lyric"));
                    addMetadata(view,result);
                    JSONObject record=new JSONObject().put("view",view).put("code",draft.code).put("hosts",new JSONArray(draft.hosts))
                        .put("updateUrl",draft.updateUrl).put("local",draft.local);
                    if(current!=null){
                        if(current.has("subscriptionUrl"))record.put("subscriptionUrl",current.optString("subscriptionUrl"));
                        record.put("allowDomains",current.optBoolean("allowDomains",false));
                    }
                    if(reviewed&&current==null)record.put("allowDomains",false);
                    savePluginRecord(id,current,record,draft.hash,!manual,reviewed,expected);
                    if(replacing)synchronized(results){results.values().removeIf(item->item.plugin.equals(id));}
                    if(replacing&&!manual)updates.put(id,new Update("current"));else updates.remove(id);
                    installResult(done,true,manual?"脚本已替换，原开关和顺序已保留。":replacing?"音源已更新至 "+version+"。":reviewed?"已导入，默认关闭；域名范围已按本次预览保存。":"音源已导入。");
                    if(!replacing&&!reviewed)checkUpdates(false);
                }catch(Exception e){if(!reviewed)fail(e,draft.replaceId.isEmpty()?"脚本格式不兼容，未导入。":"更新校验失败，旧音源未改动。");
                    else installResult(done,false,editError(e,"未完成写入，已保留原配置。请检查脚本格式或保存空间。"));}
            });
        },reviewed,reviewed||!draft.replaceId.isEmpty(),reviewed?()->installResult(done,false,"隔离校验未完成，未导入脚本。"):null);
    }
    private static void addMetadata(JSONObject view,JSONObject result)throws Exception{
        for(String tag:new String[]{"homepage","author","description"})if(!result.optString(tag).isEmpty())view.put(tag,Library.label(result.optString(tag),"",300));
        if("musicfree".equals(view.optString("mode")))view.put("userVariables",MusicFreeVariables.describe(result.optJSONArray("vars")));
    }
    private synchronized void savePluginRecord(String id,JSONObject previous,JSONObject next,String revision,boolean normalUpdate,boolean startDisabled,EditTarget expected)throws Exception{
        if(expected!=null)requireEdit(expected);
        SharedPreferences.Editor edit=prefs.edit().putString(id,next.toString());
        String enabled=startDisabled&&previous==null?group(mode(next))+"-enabled-"+id:null;
        if(enabled!=null)edit.putBoolean(enabled,false);
        if(prefs.contains(MusicFreeVariables.slot(id))){
            boolean compatible=previous!=null&&"musicfree".equals(mode(previous))&&"musicfree".equals(mode(next))&&
                previous.getJSONObject("view").optString("platform").equals(next.getJSONObject("view").optString("platform"));
            if(!compatible)edit.remove(MusicFreeVariables.slot(id));
            else{
                String oldRevision=storedHash(previous);
                if(!revision.equals(oldRevision)){
                    String origin=updateAddress(next);
                    JSONObject envelope=MusicFreeVariables.envelope(prefs,id);
                    if(!normalUpdate||origin.isEmpty()||!origin.equals(envelope.optString("origin")))edit.remove(MusicFreeVariables.slot(id));
                    else MusicFreeVariables.store(edit,id,revision,origin,MusicFreeVariables.select(next.getJSONObject("view").optJSONArray("userVariables"),MusicFreeVariables.open(envelope,id,oldRevision)));
                }
            }
        }
        commitEdit(edit,"无法保存插件。",id,MusicFreeVariables.slot(id),enabled);
    }
    // SharedPreferences changes memory before reporting a failed disk commit.
    private void commitEdit(SharedPreferences.Editor edit,String error,String... keys)throws IOException{
        java.util.Map<String,?> before=prefs.getAll();if(edit.commit())return;
        SharedPreferences.Editor undo=prefs.edit();
        for(String key:keys){if(key==null)continue;Object value=before.get(key);
            if(value instanceof String)undo.putString(key,(String)value);else if(value instanceof Boolean)undo.putBoolean(key,(Boolean)value);else if(value==null)undo.remove(key);
        }undo.apply();throw new IOException(error);
    }
    JSONObject musicFreeJob(String id,JSONObject record,String op,JSONObject args)throws Exception{
        JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode","musicfree").put("op",op).put("args",args);
        if(prefs.contains(MusicFreeVariables.slot(id))){
            JSONObject values=MusicFreeVariables.select(record.getJSONObject("view").optJSONArray("userVariables"),
                MusicFreeVariables.open(MusicFreeVariables.envelope(prefs,id),id,storedHash(record)));
            if(values.length()>0)job.put("vars",values);
        }
        return job;
    }
    static final class VariablesForm {
        final JSONArray fields;
        private final EditTarget target;
        private final String revision;
        private VariablesForm(EditTarget target,String revision,JSONArray fields){this.target=target;this.revision=revision;this.fields=fields;}
    }
    void readVariables(String id,int request){loadVariables(id,null,(form,error)->{
        if(form==null){variableResult(id,request,error,false);return;}
        try{send("source-variables",new JSONObject().put("id",id).put("request",request).put("revision",form.revision).put("fields",form.fields));}
        catch(org.json.JSONException invalid){variableResult(id,request,"无法读取变量声明。",false);}
    });}
    void readVariables(EditTarget target,BiConsumer<VariablesForm,String> done){loadVariables(target.id,target,done);}
    private void loadVariables(String id,EditTarget target,BiConsumer<VariablesForm,String> done){
        IO.execute(()->{try{
            JSONObject record=target==null?read(id):requireEdit(target),view=record.getJSONObject("view");
            if(!"musicfree".equals(mode(record)))throw new IOException("只有 MusicFree 插件支持变量。");
            String revision=storedHash(record);
            if(view.has("userVariables")){done.accept(variableForm(id,target,record,revision),null);return;}
            JSONObject inspect=new JSONObject().put("mode","musicfree").put("op","inspect").put("code",record.getString("code"));
            sandbox.run(SourceSandbox.INSPECT,inspect,Collections.emptySet(),result->IO.execute(()->{try{
                JSONObject metadata=result.optJSONObject("value"),current=target==null?read(id):requireEdit(target);
                if(metadata==null||!revision.equals(storedHash(current)))throw new IOException("未读到当前脚本声明。");
                addMetadata(current.getJSONObject("view"),metadata);
                commitEdit(prefs.edit().putString(id,current.toString()),"无法保存脚本声明。",id);
                done.accept(variableForm(id,target,current,revision),null);
            }catch(Exception e){done.accept(null,editError(e,"未能读取变量声明，请返回后重试。"));}}));
        }catch(Exception e){done.accept(null,editError(e,"无法读取该插件的变量。"));}});
    }
    private VariablesForm variableForm(String id,EditTarget target,JSONObject record,String revision)throws Exception{
        JSONArray schema=record.getJSONObject("view").getJSONArray("userVariables");
        JSONObject values=MusicFreeVariables.open(MusicFreeVariables.envelope(prefs,id),id,revision);
        return new VariablesForm(target==null?null:editTarget(id,record),revision,MusicFreeVariables.form(schema,values));
    }
    void saveVariables(String id,String revision,String patch,int request){
        saveVariablePatch(id,revision,patch,null,(ok,message)->variableResult(id,request,ok?"":message,true));
    }
    void saveVariables(VariablesForm form,String patch,BiConsumer<Boolean,String> done){
        saveVariablePatch(form.target.id,form.revision,patch,form.target,(ok,message)->installResult(done,ok,message));
    }
    private void saveVariablePatch(String id,String revision,String patch,EditTarget target,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            JSONObject record=target==null?read(id):requireEdit(target);
            if(!"musicfree".equals(mode(record))||!storedHash(record).equals(revision))throw new IOException(SourceEditStamp.STALE);
            JSONArray fields=record.getJSONObject("view").getJSONArray("userVariables");
            JSONObject values=MusicFreeVariables.open(MusicFreeVariables.envelope(prefs,id),id,revision);
            JSONObject next=MusicFreeVariables.change(fields,values,patch);
            SharedPreferences.Editor edit=prefs.edit();
            MusicFreeVariables.store(edit,id,revision,updateAddress(record),next);
            commitEdit(edit,"无法保存插件变量。",MusicFreeVariables.slot(id));
            forgetBrowse(id,false);done.accept(true,"插件变量已保存。");
        }catch(Exception e){done.accept(false,editError(e,"保存失败，原设置未改动。请检查输入后重试。"));}});
    }
    private void variableResult(String id,int request,String error,boolean save){
        try{send(save?"source-variables-saved":"source-variables",new JSONObject().put("id",id).put("request",request).put("error",error));}
        catch(org.json.JSONException ignored){}
    }
    void remove(String id){remove(id,null,null);}
    void remove(EditTarget target,BiConsumer<Boolean,String> done){remove(target.id,target,done);}
    private void remove(String id,EditTarget expected,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            synchronized(this){
                String g=group(mode(expected==null?read(id):requireEdit(expected)));List<String> order=scriptIds(g);order.remove(id);
                String variables=MusicFreeVariables.slot(id),enabled=g+"-enabled-"+id,position=g+"-order";
                SharedPreferences.Editor change=prefs.edit().remove(id).remove(variables).remove(enabled).putString(position,String.join(",",order));
                if(id.equals(prefs.getString("active-lx","")))change.remove("active-lx");
                commitEdit(change,"无法移除音源。",id,variables,enabled,position,"active-lx");
                updates.remove(id);forgetBrowse(id,true);
            }
            installResult(done,true,"已移除脚本；曲库和歌单保留。");
        }catch(Exception e){if(done==null)fail(e,"未能移除音源。");else installResult(done,false,editError(e,"未能移除音源，原设置保留。"));}});
    }
    static final class MusicFreeSource {
        final String id,name;
        MusicFreeSource(String id,String name){this.id=id;this.name=name;}
    }
    private void forgetBrowse(String id,boolean removed){
        if(removed)browseEpoch.remove(id);else browseEpoch.put(id,new Object());
        synchronized(results){results.values().removeIf(item->item.plugin.equals(id));testResults.values().removeIf(item->item.plugin.equals(id));}
    }
    private static final class BrowseStamp {
        final String id,record,variables;
        final Object epoch;
        BrowseStamp(String id,String record,String variables,Object epoch){this.id=id;this.record=record;this.variables=variables;this.epoch=epoch;}
        boolean same(BrowseStamp other){return epoch==other.epoch&&id.equals(other.id)&&record.equals(other.record)&&variables.equals(other.variables);}
    }
    static final class BrowseEntity {
        final String id,title,subtitle,artwork,kind,plugin;
        private final BrowseStamp stamp;
        private final JSONObject raw;
        private BrowseEntity(BrowseStamp stamp,String kind,JSONObject raw){
            this.stamp=stamp;this.raw=raw;this.kind=kind;plugin=stamp.id;
            title=Library.label(raw.optString("name",raw.optString("title")),"未命名",160);
            id=Library.label(raw.optString("id",title),title,240);
            subtitle=Library.label(raw.optString("description",raw.optString("desc",raw.optString("worksNum",""))),"",160);
            artwork=pluginCover(raw);
        }
    }
    static final class BrowseResult {
        final List<Library.Track> tracks;
        final List<BrowseEntity> entities;
        final String title,artwork,error;
        private final BrowseStamp stamp;
        private BrowseResult(BrowseStamp stamp,List<Library.Track> tracks,List<BrowseEntity> entities,String title,String artwork,String error){
            this.stamp=stamp;this.tracks=Collections.unmodifiableList(tracks);this.entities=Collections.unmodifiableList(entities);
            this.title=title;this.artwork=artwork;this.error=error;
        }
    }
    private BrowseStamp snapshot(String id){return new BrowseStamp(id,prefs.getString(id,""),prefs.getString(MusicFreeVariables.slot(id),""),browseEpoch.computeIfAbsent(id,ignored->new Object()));}
    private boolean browseCurrent(BrowseStamp stamp,boolean testing){
        return stamp!=null&&(testing||scriptOn(stamp.id,PlaybackOrder.MF))&&!stamp.record.isEmpty()&&stamp.same(snapshot(stamp.id));
    }
    boolean browseCurrent(BrowseResult result){return result!=null&&browseCurrent(result.stamp,false);}
    void musicFreeSources(Consumer<List<MusicFreeSource>> reply){
        IO.execute(()->{
            List<MusicFreeSource> selected=new java.util.ArrayList<>();
            for(String id:scriptIds(PlaybackOrder.MF))if(scriptOn(id,PlaybackOrder.MF))try{
                JSONObject view=read(id).getJSONObject("view");selected.add(new MusicFreeSource(id,Library.label(view.optString("name"),"MusicFree",80)));
            }catch(Exception ignored){}
            reply.accept(selected);
        });
    }
    void searchBrowse(MusicFreeSource source,String query,String type,Consumer<BrowseResult> reply){browse(source.id,query,type,null,null,false,reply);}
    void detailBrowse(BrowseEntity selected,Consumer<BrowseResult> reply){browse(selected.plugin,null,selected.kind,selected.raw,selected.stamp,false,reply);}
    void search(String id,String query,String type,int request,boolean testing){
        String kind=type==null||!type.matches("music|artist|playlist|album|lyric")?"music":type;
        browse(id,query==null?"":query,kind,null,null,testing,result->legacyBrowse("source-results",request,result));
    }
    void entity(String id,String type,JSONObject item,int request){
        browse(id,null,type,item,null,false,result->legacyBrowse("public-catalog",request,result));
    }
    private void browse(String id,String query,String kind,JSONObject item,BrowseStamp expected,boolean testing,Consumer<BrowseResult> reply){
        browse(id,query,kind,item,expected,testing,null,reply);
    }
    private void browse(String id,String query,String kind,JSONObject item,BrowseStamp expected,boolean testing,EditTarget target,Consumer<BrowseResult> reply){
        final boolean search=query!=null;
        IO.execute(()->{try{
            if(!scriptId(id))throw new IOException("这个 MusicFree 插件不可用。");
            if(target!=null)requireEdit(target);BrowseStamp stamp=snapshot(id);
            if(!browseCurrent(stamp,testing)||expected!=null&&!stamp.same(expected))throw new IOException("插件已更新、移除或停用，请重新选择。");
            JSONObject record=new JSONObject(stamp.record);
            if(!"musicfree".equals(mode(record)))throw new IOException("当前来源不是 MusicFree 插件。");
            if(search&&(query.trim().isEmpty()||query.length()>100))throw new IOException("请输入有效的搜索关键词。");
            if(!search&&(item==null||!("artist".equals(kind)||"playlist".equals(kind))))throw new IOException("无法读取这个条目。");
            JSONObject args=new JSONObject().put("type",kind);
            if(search)args.put("query",query.trim());else args.put("item",item);
            JSONObject job=musicFreeJob(id,record,search?"search":"entity",args);
            sandbox.run(SourceSandbox.SEARCH,job,hosts(record),result->IO.execute(()->{
                try{
                    if(target!=null)requireEdit(target);
                    if(!browseCurrent(stamp,testing))throw new IOException("插件设置已变更，请重新读取。");
                    JSONObject value=result.optJSONObject("value");
                    if(value==null)throw new IOException(result.optString("error",search?"脚本未完成搜索。":"脚本没有返回内容。"));
                    JSONArray rows=search?value.getJSONArray("rows"):value.optJSONArray("rows");
                    List<Library.Track> tracks=new java.util.ArrayList<>();List<BrowseEntity> entries=new java.util.ArrayList<>();
                    for(int i=0;rows!=null&&i<Math.min(search?25:Library.TRACK_LIMIT,rows.length());i++){
                        JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                        if(search&&!"music".equals(kind))entries.add(new BrowseEntity(stamp,kind,row));else tracks.add(register(stamp,row,testing));
                    }
                    reply.accept(new BrowseResult(stamp,tracks,entries,Library.label(value.optString("title"),"",160),pluginCover(new JSONObject().put("cover",value.optString("cover"))),""));
                }catch(Exception error){reply.accept(browseError(error,search));}
            }));
        }catch(Exception error){reply.accept(browseError(error,search));}});
    }
    private BrowseResult browseError(Exception error,boolean search){
        return new BrowseResult(null,Collections.emptyList(),Collections.emptyList(),"","",PublicHttps.message(error,search?"无法搜索这个 JS 音源。":"无法读取这个条目。"));
    }
    private void legacyBrowse(String event,int request,BrowseResult result){
        try{
            JSONObject out=new JSONObject().put("request",request);
            if(!result.error.isEmpty()){send(event,out.put("error",result.error));return;}
            JSONArray tracks=new JSONArray(),entities=new JSONArray();
            for(Library.Track track:result.tracks)tracks.put(track.json(false,false));
            for(BrowseEntity row:result.entities)entities.put(new JSONObject().put("id",row.id).put("title",row.title).put("kind",row.kind)
                .put("platform","script").put("plugin",row.plugin).put("cover",coverView(row.title,row.artwork)).put("subtitle",row.subtitle).put("raw",row.raw));
            send(event,out.put("tracks",tracks).put("entities",entities).put("title",result.title).put("cover",coverView(result.title,result.artwork)));
        }catch(Exception error){try{send(event,new JSONObject().put("request",request).put("error","无法读取插件结果。"));}catch(Exception ignored){}}
    }
    List<Library.Track> browseTracks(BrowseResult result,List<String> ids){
        if(!browseCurrent(result))return Collections.emptyList();
        Set<String> allowed=new HashSet<>();for(Library.Track track:result.tracks)allowed.add(track.id);
        Set<String> added=new HashSet<>();List<Library.Track> tracks=new java.util.ArrayList<>();
        synchronized(results){for(String id:ids){
            if(tracks.size()==400)break;
            Item item=results.get(id);
            if(allowed.contains(id)&&item!=null&&result.stamp.same(item.stamp)&&added.add(id))tracks.add(item.view);
        }}
        return tracks;
    }
    private String coverView(String title,String url){
        try{url=PublicHttps.parse(url,null).toASCIIString();}catch(IOException e){return "";}
        Library.Track image=Library.networkTrack("collection",url,title,"",0).withArtwork(url);
        library.stage(Collections.singletonList(image));return image.coverPath();
    }
    static String pluginCover(JSONObject item){
        if(item==null)return "";
        for(String key:new String[]{"artwork","avatar","coverImg","pic","picUrl","cover"}){
            String url=item.optString(key,"");if(url.isEmpty())continue;
            try{return PublicHttps.parse(url.startsWith("//")?"https:"+url:url,null).toASCIIString();}catch(IOException ignored){}
        }
        return pluginCover(item.optJSONObject("album"));
    }
    private Library.Track register(BrowseStamp stamp,JSONObject raw,boolean testing){
        Library.Track track=describe(stamp.id,raw);LinkedHashMap<String,Item> table=testing?testResults:results;
        synchronized(results){table.remove(track.id);table.put(track.id,new Item(stamp,raw,track));while(table.size()>(testing?120:1200))table.remove(table.keySet().iterator().next());}
        return track;
    }
    static Library.Track describe(String id,JSONObject item) {
        String key=Library.label(item.optString("id"),"",240),title=Library.label(item.optString("title",item.optString("name")),"JS 音源曲目",160);
        String art=pluginCover(item);
        int ms=(int)(Math.min(86400,Math.max(0,item.optDouble("duration",0)))*1000);
        String artist=TrackCredits.names(item,"artists","ar","artist","singers","singer");
        return Library.networkTrack("script",id+":"+(key.isEmpty()?title+":"+artist:key),title,artist.isEmpty()?"未知歌手":artist,ms).withArtwork(art);
    }
    void testSearch(EditTarget target,String query,String provider,BiConsumer<List<Library.Track>,String> done){
        if(query==null||query.trim().isEmpty()||query.length()>80){done.accept(null,"请输入有效的歌名或歌手。");return;}
        if("musicfree".equals(target.view.optString("mode"))){
            browse(target.id,query,"music",null,null,true,target,result->{
                if(result.error.isEmpty())done.accept(firstSix(result.tracks),null);
                else done.accept(null,SourceEditStamp.STALE.equals(result.error)?result.error:"脚本搜索未完成，请检查设置或重试。");
            });return;
        }
        VERSION_IO.execute(()->{try{
            JSONObject record=requireEdit(target);
            if("qs".equals(provider)||!PlatformBrowse.hasSongs(provider)||!lxCapabilities(record).containsKey(provider))
                throw new IOException("脚本不支持该公开搜索平台。");
            AudiusCatalog.Result result=CatalogRequests.search(provider,"songs",query.trim(),1);requireEdit(target);
            done.accept(firstSix(result.tracks),null);
        }catch(Exception failure){done.accept(null,editError(failure,"平台搜索未完成，请检查网络或重试。"));}});
    }
    private static List<Library.Track> firstSix(List<Library.Track> tracks){return new java.util.ArrayList<>(tracks.subList(0,Math.min(6,tracks.size())));}
    /** Only the chosen script and track participate; no cache, playback, report or queue changes. */
    void test(String id,String trackId,Library.Track track,int request){
        testOne(id,trackId,track,null,(ok,message)->{try{send("source-test",new JSONObject().put("request",request).put("ok",ok).put("message",message));}catch(Exception ignored){}});
    }
    void test(EditTarget target,Library.Track track,BiConsumer<Boolean,String> done){testOne(target.id,track.id,track,target,done);}
    private void testOne(String id,String trackId,Library.Track track,EditTarget target,BiConsumer<Boolean,String> done){
        IO.execute(()->{try{
            JSONObject record=target==null?read(id):requireEdit(target);String protocol=mode(record);
            if("lx".equals(protocol)){
                if(track==null||!PlatformCatalog.isReference(track)||!lxCapabilities(record).containsKey(PlatformBrowse.code(track.kind)))
                    throw new IOException("请选一首该脚本支持的平台歌曲。");
                PlaybackResolver test=new PlaybackResolver(context,track,"auto",Collections.singletonList(PlaybackOrder.LX),
                    StreamQuality.DEFAULT_PRIORITY,false,Collections.singletonList(record),Collections.emptyList(),true);
                test.next(candidate->IO.execute(()->finishTest(target,candidate,test.error(),done)));
            }else if("musicfree".equals(protocol)){
                Item item;synchronized(results){item=testResults.get(trackId);}
                if(item==null||!item.plugin.equals(id)||!browseCurrent(item.stamp,true))throw new IOException("请用该插件重新搜索测试曲目。");
                JSONObject job=musicFreeJob(id,record,"play",new JSONObject().put("item",item.raw).put("quality","standard").put("exact",true));
                new SourceSandbox(context).run(SourceSandbox.PLAY,job,hosts(record),result->IO.execute(()->{
                    PlaybackResolver.Candidate candidate=PlaybackResolver.inspectResult("",result.optJSONObject("value"),null);
                    finishTest(target,candidate,result.optString("error","未收到可用的音频响应。"),done);
                }));
            }else throw new IOException("此格式不支持取流测试。");
        }catch(Exception failure){done.accept(false,target==null?PublicHttps.message(failure,"无法测试这个音源。"):editError(failure,"脚本或测试曲目已不可用；请重新打开并搜索。"));}});
    }
    private void finishTest(EditTarget target,PlaybackResolver.Candidate candidate,String error,BiConsumer<Boolean,String> done){
        try{if(target!=null)requireEdit(target);}
        catch(Exception stale){done.accept(false,SourceEditStamp.STALE);return;}
        done.accept(candidate!=null,candidate!=null?"媒体有响应，未开始播放。":target==null?Library.label(error,"没有收到可用的音频响应。",220):"没有收到可用的音频响应，请检查脚本或网络。");
    }
    private Item playableItem(String id){
        synchronized(results){Item item=results.get(id);return item!=null&&browseCurrent(item.stamp,false)?item:null;}
    }
    Library.Track playableResult(String id){Item item=playableItem(id);return item==null?null:item.view;}
    void playResult(String id,Consumer<String> start){
        Library.Track track=playableResult(id);
        if(track==null){send("source-error","插件曲目已失效或插件已停用，请重新读取。");return;}
        library.stage(Collections.singletonList(track));
        try{send("source-playing",track.json(false,false));}catch(Exception ignored){}
        start.accept(track.id);
    }
    void lyric(String id){
        IO.execute(()->{
            try{
                Item item=playableItem(id);if(item==null)return;
                JSONObject record=read(item.plugin);
                if(!record.getJSONObject("view").optBoolean("lyric"))return;
                JSONObject job=musicFreeJob(item.plugin,record,"lyric",new JSONObject().put("item",item.raw));
                sandbox.run(SourceSandbox.LYRIC,job,hosts(record),result->{
                    JSONObject value=result.optJSONObject("value");if(value==null||value.optString("text").isEmpty())return;
                    try{send("source-lyric",value.put("id",id).put("source","JS 音源"));}catch(Exception ignored){}
                });
            }catch(Exception ignored){}
        });
    }

    private static String mode(JSONObject row)throws Exception{return row.getJSONObject("view").getString("mode");}
    private static Set<String> hosts(JSONObject row)throws Exception{
        // 开关关闭 = 不做域名白名单（脚本可访问任意公网地址）；只有开启后才按列表限制。
        return row.optBoolean("allowDomains",false)?configuredHosts(row):null;
    }
    private static Set<String> configuredHosts(JSONObject row)throws Exception{
        JSONArray values=row.getJSONArray("hosts");StringBuilder raw=new StringBuilder();
        for(int i=0;i<values.length();i++)raw.append(values.getString(i)).append(' ');
        Set<String> out=PublicHttps.hosts(raw.toString());
        // 导入时记录的域名可能是旧代码算出来的；每次取链都按当前脚本重新提取一遍，
        // 否则脚本后来新增的 API 域名会一直被白名单挡住（表现为「获取服务器令牌失败」）。
        for(String declared:declaredHosts(row.optString("code","")))addHost(out,declared);
        return out;
    }
    private void invoke(JSONObject record,String op,JSONObject args,Consumer<JSONObject> callback)throws Exception{invoke(record,op,args,callback,false);}
    private void invoke(JSONObject record,String op,JSONObject args,Consumer<JSONObject> callback,boolean quiet)throws Exception{
        invoke(record.getString("code"),mode(record),hosts(record),op,args,callback,quiet);
    }
    private void invoke(String code,String mode,Set<String> hosts,String op,JSONObject args,Consumer<JSONObject> callback){invoke(code,mode,hosts,op,args,callback,false);}
    private void invoke(String code,String mode,Set<String> hosts,String op,JSONObject args,Consumer<JSONObject> callback,boolean quiet){invoke(code,mode,hosts,op,args,callback,quiet,false);}
    private void invoke(String code,String mode,Set<String> hosts,String op,JSONObject args,Consumer<JSONObject> callback,boolean quiet,boolean strict){
        invoke(code,mode,hosts,op,args,callback,quiet,strict,null);
    }
    private void invoke(String code,String mode,Set<String> hosts,String op,JSONObject args,Consumer<JSONObject> callback,boolean quiet,boolean strict,Runnable failure){
        try{
            sandbox.run(jobTag(op),new JSONObject().put("code",code).put("mode",mode).put("op",op).put("args",args),strict?hosts:null,result->{
                JSONObject value=result.optJSONObject("value");
                if(value==null){
                    // A cancelled job is not a failure; the caller is already moving on.
                    if(failure!=null)failure.run();
                    else if(!result.optBoolean("cancelled")&&!quiet)send("source-error",Library.label(result.optString("error"),"脚本未完成操作。",220));
                }
                else callback.accept(value);
            });
        }catch(Exception e){if(failure!=null)failure.run();else if(!quiet)fail(e,"无法执行音源脚本。");}
    }
    /** Playback and searching run in the same sandbox, so each job carries the tag a cancel looks for. */
    private static String jobTag(String op){
        // Only the URL lookup is worth abandoning on a track change; a lyric fetch is quiet and still useful.
        return "play".equals(op)?SourceSandbox.PLAY:"lyric".equals(op)?SourceSandbox.LYRIC
            :"search".equals(op)?SourceSandbox.SEARCH:SourceSandbox.INSPECT;
    }
}
