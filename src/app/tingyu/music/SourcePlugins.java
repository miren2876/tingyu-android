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
    private final LinkedHashMap<String,Item> results=new LinkedHashMap<>();
    private volatile Draft pending;
    final SourceSubscriptions subscriptions;
    private SourcePlugins(Context context,Library library) {
        this.prefs=context.getSharedPreferences("source_scripts",Context.MODE_PRIVATE);
        this.context=context; this.library=library; sandbox=new SourceSandbox(context);
        subscriptions=new SourceSubscriptions(context,this,this::send);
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
            if(!prefs.edit().putBoolean(g+"-enabled-"+id,on).commit())throw new IOException("无法保存插件状态。");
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
            if(!g.isEmpty())saveOrder(g+"-order",PlaybackOrder.move(scriptIds(g),key->scriptOn(key,g),id,delta));
        }catch(Exception e){fail(e,"无法调整脚本顺序。");}});
    }
    private String storedPriority(){return prefs.getString("playback-priority",StreamQuality.DEFAULT_PRIORITY);}
    private List<String> groupOrder(){
        return PlaybackOrder.groups(prefs.getString("source-order",""),storedPriority(),
            context.getSharedPreferences("playback",Context.MODE_PRIVATE).getBoolean("qishui-official-first",true));
    }
    private boolean groupOn(String key){return prefs.getBoolean("source-on-"+key,true);}
    String playbackGroups(){
        JSONArray rows=new JSONArray();
        for(String key:groupOrder())try{
            int ready=PlaybackOrder.LX.equals(key)||PlaybackOrder.MF.equals(key)?(int)scriptIds(key).stream().filter(id->scriptOn(id,key)).count():-1;
            rows.put(new JSONObject().put("id",key).put("on",groupOn(key)).put("ready",ready));
        }catch(Exception ignored){}
        return rows.toString();
    }
    void enableGroup(String key,boolean on){
        if(!PlaybackOrder.GROUPS.contains(key))return;
        IO.execute(()->{
            if(prefs.edit().putBoolean("source-on-"+key,on).commit())send("source-changed",on?"已启用此来源。":"已关闭此来源，不改变已保存的脚本。");
            else send("source-error","无法保存来源设置。");
        });
    }
    void moveGroup(String key,int delta){
        IO.execute(()->{try{
            Set<String> enabled=new HashSet<>();for(String g:groupOrder())if(groupOn(g)&&(!PlaybackOrder.LX.equals(g)&&!PlaybackOrder.MF.equals(g)||!activeScripts(g).isEmpty()))enabled.add(g);
            saveOrder("source-order",PlaybackOrder.move(groupOrder(),enabled::contains,key,delta));
        }catch(Exception e){fail(e,"无法调整来源顺序。");}});
    }
    private void saveOrder(String key,List<String> order)throws IOException{
        if(order==null)return;
        if(!prefs.edit().putString(key,String.join(",",order)).commit())throw new IOException("排序保存失败。");
        send("source-changed","已保存顺序，下次取流生效。");
    }
    void setCrossSource(boolean on){ prefs.edit().putBoolean("cross-source",on).apply(); }
    boolean crossSource(){ return prefs.getBoolean("cross-source",false); }
    void setDomains(String id,String raw){
        IO.execute(()->{try{
            JSONObject record=read(id);Set<String> next=PublicHttps.hosts(raw);
            // Hosts the script declares for itself are not the user's to remove; only their own additions are replaced.
            for(String host:declaredHosts(record.optString("code","")))addHost(next,host);
            next.addAll(PublicHttps.hosts(record.getJSONObject("view").optString("origin")));
            if(next.size()>MAX_HOSTS)throw new IOException("最多允许 "+MAX_HOSTS+" 个域名（含导入域名）。");
            record.put("hosts",new JSONArray(next));
            if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("未能保存域名许可。");
            send("source-changed","允许域名已更新。");
        }catch(Exception e){fail(e,"无法更新允许域名。");}});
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
        List<String> groups=groupOrder();groups.removeIf(g->!groupOn(g));
        return new PlaybackResolver(context,track,preference,groups,storedPriority(),crossSource(),
            groups.contains(PlaybackOrder.LX)?activeScripts(PlaybackOrder.LX):Collections.emptyList(),
            groups.contains(PlaybackOrder.MF)?activeScripts(PlaybackOrder.MF):Collections.emptyList(),false);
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
        final String plugin; final JSONObject raw; final Library.Track view;
        Item(String plugin,JSONObject raw,Library.Track view){this.plugin=plugin;this.raw=raw;this.view=view;}
    }
    static String digest(byte[] bytes)throws Exception {
        StringBuilder digest=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.ROOT,"%02x",b&255));
        return digest.toString();
    }
    String catalog(){
        JSONArray rows=new JSONArray();
        for(String g:new String[]{PlaybackOrder.LX,PlaybackOrder.MF}){
            int rank=0;
            for(String id:scriptIds(g))try{
                JSONObject rec=read(id),view=rec.getJSONObject("view");Update update=updates.get(id);
                String address=updateAddress(rec),code=rec.optString("code");boolean on=scriptOn(id,g);
                String homepage=homepage(rec);
                rows.put(view.put("active",on).put("playOrder",on?rank++:-1).put("hosts",rec.optJSONArray("hosts"))
                    .put("author",Library.label(view.optString("author",SourceVersions.header(code,"author")),"",100))
                    .put("description",Library.label(view.optString("description",SourceVersions.header(code,"description")),"",300))
                    .put("homepage",homepage.isEmpty()?"":URI.create(homepage).getHost())
                    .put("local",rec.optBoolean("local",view.optString("origin").startsWith("本地")))
                    .put("updateState",update!=null?update.status:address.isEmpty()?"no-url":checking.get()?"checking":"ready")
                    .put("updateVersion",update==null?"":update.version).put("updateHost",address.isEmpty()?"":URI.create(address).getHost()));
            }catch(Exception ignored){}
        }
        return rows.toString();
    }
    static Set<String> playbackHosts(JSONObject record)throws Exception{return hosts(record);}
    static boolean scriptId(String id){return id!=null&&id.matches("js-[0-9a-f]{24}");}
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
        return url.isEmpty()?declaredUpdate(record.optString("code"),hosts(record)):url;
    }
    private static String storedHash(JSONObject record)throws Exception{return digest(record.getString("code").getBytes(java.nio.charset.StandardCharsets.UTF_8));}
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
                        JSONObject record=read(id);String address=updateAddress(record),protocol=mode(record),installed=record.getJSONObject("view").optString("version");
                        Update result;
                        if(address.isEmpty())result=new Update("no-url");
                        else if(!SourceVersions.valid(installed))result=new Update("unknown");
                        else{
                            String code=SourceVersions.download(URI.create(address));
                            String version=SourceVersions.version(code,protocol);
                            if(version.isEmpty())result=new Update("unknown");
                            else if(SourceVersions.compare(version,installed)>0)result=new Update("available",version,code,address,storedHash(record));
                            else result=new Update(SourceVersions.compare(version,installed)==0?"current":"older");
                        }
                        if(record.toString().equals(prefs.getString(id,"")))updates.put(id,result);
                    }catch(Exception e){if(prefs.contains(id))updates.put(id,new Update("failed"));}
                }
            }finally{checking.set(false);send("source-versions","");}
        });
    }
    void setUpdateUrl(String id,String value){
        IO.execute(()->{try{
            JSONObject record=read(id);record.put("updateUrl",SourceVersions.url(value).toASCIIString());
            if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("未能保存更新地址。");
            updates.remove(id);send("source-changed","更新链接已保存。");checkUpdates(false);
        }catch(Exception e){fail(e,"不能保存该地址，原设置未改动。");}});
    }
    void previewUpdate(String id){
        IO.execute(()->{try{
            JSONObject record=read(id);Update candidate=updates.get(id);String before=record.getJSONObject("view").optString("version");
            if(candidate==null||!"available".equals(candidate.status)||!candidate.address.equals(updateAddress(record))||!candidate.baseHash.equals(storedHash(record)))
                throw new IOException("没有可用的新版，请重新检查更新。");
            Set<String> allowed=hosts(record);
            if(!allowed.containsAll(declaredHosts(candidate.code)))throw new IOException("新版声明了额外域名。请使用导入预览核对新版权限，旧版本未改动。");
            Draft draft=new Draft(candidate.code,mode(record),record.getJSONObject("view").optString("origin"),allowed,
                digest(candidate.code.getBytes(java.nio.charset.StandardCharsets.UTF_8)),candidate.address,id,candidate.baseHash,candidate.version,record.optBoolean("local",record.getJSONObject("view").optString("origin").startsWith("本地")));
            pending=draft;
            send("source-update-preview",new JSONObject().put("id",id).put("token",draft.token).put("name",record.getJSONObject("view").optString("name"))
                .put("from",before).put("version",draft.version).put("host",URI.create(candidate.address).getHost()));
        }catch(Exception e){fail(e,"未能准备更新，原音源未改动。");}});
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
    void installSubscription(JSONObject member,String extra,Consumer<String> done){
        IO.execute(()->{try{
            String address=PublicHttps.parse(member.getString("url"),null).toASCIIString();
            PublicHttps.Data got=PublicHttps.get(address,null,SourceVersions.MAX_SCRIPT,"application/javascript, text/plain, */*");
            String code=got.utf8().replaceFirst("^\uFEFF","").trim();
            if(code.isEmpty()||code.startsWith("<")||code.startsWith("{")||code.startsWith("["))throw new IOException("插件地址没有返回 JS 脚本。");
            String protocol=member.optString("mode","musicfree"),hash=digest(code.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String existing="";JSONObject previous=null;
            for(String key:prefs.getAll().keySet())if(key.matches("js-[0-9a-f]{24}")){
                JSONObject record=read(key);
                if(address.equals(record.optString("subscriptionUrl"))||address.equals(record.optString("updateUrl"))){existing=key;previous=record;break;}
            }
            final String id=existing.isEmpty()?"js-"+hash.substring(0,24):existing;
            final JSONObject old=previous;
            final String snapshot=prefs.getString(id,"");
            if(old!=null&&hash.equals(storedHash(old))){done.accept("");return;}
            Set<String> allow=PublicHttps.hosts(extra==null?"":extra);
            addHost(allow,got.uri.getHost());for(String host:declaredHosts(code))addHost(allow,host);
            if(old!=null){
                Set<String> prior=hosts(old);
                if(!prior.containsAll(declaredHosts(code)))throw new IOException("新版增加了访问域名，请单独预览确认后更新。");
                allow.clear();allow.addAll(prior);
            }
            if(allow.size()>MAX_HOSTS)throw new IOException("插件域名声明超过上限。");
            sandbox.run(SourceSandbox.INSPECT,new JSONObject().put("code",code).put("mode",protocol).put("op","inspect").put("args",new JSONObject()),allow,result->IO.execute(()->{
                try{
                    JSONObject info=result.optJSONObject("value");
                    if(info==null)throw new IOException(result.optString("error","隔离校验失败。"));
                    if(!snapshot.equals(prefs.getString(id,"")))throw new IOException("插件已被修改，请重新更新订阅。");
                    long count=prefs.getAll().keySet().stream().filter(k->k.matches("js-[0-9a-f]{24}")).count();
                    if(count>=64&&!prefs.contains(id))throw new IOException("最多保存 64 个插件。");
                    JSONObject view=new JSONObject().put("id",id).put("mode",protocol).put("origin",got.uri.getHost())
                        .put("name",Library.label(info.optString("name"),member.optString("name","MusicFree"),80))
                        .put("platform",info.optString("platform")).put("version",info.optString("version"))
                        .put("providers",info.optJSONArray("providers")).put("lyric",info.optBoolean("lyric"));
                    JSONObject record=new JSONObject().put("view",view).put("code",code).put("hosts",new JSONArray(allow)).put("updateUrl",address).put("subscriptionUrl",address);
                    if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("无法保存插件。");
                    synchronized(results){results.values().removeIf(item->item.plugin.equals(id));}updates.remove(id);
                    done.accept("");
                }catch(Exception e){done.accept(PublicHttps.message(e,"导入失败，旧插件保留。"));}
            }));
        }catch(Exception e){done.accept(PublicHttps.message(e,"插件下载失败。"));}});
    }
    void fetch(String address,String mode,String allowed){
        pending=null;
        IO.execute(()->{
            try{
                if(mode==null||!mode.matches("auto|musicfree|lx|json"))throw new IOException("请选择支持的音源格式。");
                URI url=PublicHttps.parse(address,null);
                Set<String> hosts=PublicHttps.hosts(allowed);
                addHost(hosts,url.getHost());
                PublicHttps.Data downloaded=PublicHttps.get(url.toString(),null,4*1024*1024,"application/javascript, text/plain, application/json, */*");
                addHost(hosts,downloaded.uri.getHost());
                String code=downloaded.utf8().replaceFirst("^\uFEFF", "").trim();
                if(code.isEmpty()||code.startsWith("<"))throw new IOException("链接返回的是网页或空内容，请复制 JS／JSON 的直链。");
                if(code.startsWith("{")||code.startsWith("[")) {
                    send("source-feed",new JSONObject().put("text",code).put("url",downloaded.uri.toASCIIString()).put("domains",allowed));
                    return;
                }
                // The script calls its own API hosts; without them every request is refused and it reports a
                // generic network failure. Declared hosts are added silently and shown in the preview.
                for(String declared:declaredHosts(code))addHost(hosts,declared);
                String protocol="auto".equals(mode)?detectProtocol(code):mode;
                String up=declaredUpdate(code,hosts);
                if(up.isEmpty())up=safeUpdateAddress(downloaded.uri.toASCIIString());
                preview(new Draft(code,protocol,downloaded.uri.getHost(),hosts,digest(downloaded.bytes),up,"","","",false));
            } catch(Exception e){fail(e,"无法读取在线音源，请检查 HTTPS 地址与网络。");}
        });
    }
    /** Preview permissions before running either a new local script or its replacement. */
    void previewFile(String text,String replaceId){
        IO.execute(()->{try{
            if(text==null||text.trim().isEmpty())throw new IOException("文件是空的。");
            byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if(bytes.length>SourceVersions.MAX_SCRIPT)throw new IOException("脚本超过 4 MB，未导入。");
            JSONObject old=replaceId.isEmpty()?null:read(replaceId);
            Set<String> allow=new LinkedHashSet<>(declaredHosts(text));
            if(old!=null)allow.addAll(hosts(old));
            if(allow.size()>MAX_HOSTS)throw new IOException("脚本域名超出限制，原脚本未改动。");
            String update=old==null?declaredUpdate(text,allow):updateAddress(old);
            String protocol=old==null?detectProtocol(text):mode(old);
            String base=old==null?"":storedConfigHash(old);
            preview(new Draft(text,protocol,"本地脚本",allow,digest(bytes),update,replaceId,base,"",true));
        }catch(Exception e){fail(e,"无法预览本地脚本，原配置未改动。");}});
    }
    private void preview(Draft draft)throws Exception{
        pending=draft;
        send("source-preview",new JSONObject().put("token",draft.token).put("mode",draft.mode).put("origin",draft.origin)
            .put("hosts",new JSONArray(draft.hosts)).put("sha256",draft.hash).put("local",draft.local).put("replace",!draft.replaceId.isEmpty()));
    }
    private static String storedConfigHash(JSONObject record)throws Exception{
        return digest(record.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    void install(String token){
        Draft draft=pending;
        if(draft==null||!draft.token.equals(token)){send("source-error","请重新读取 JS 链接。");return;}
        pending=null;
        invoke(draft.code,draft.mode,draft.hosts,"inspect",new JSONObject(),result->{
            IO.execute(()->{
                try{
                    if("json".equals(draft.mode)){
                        JSONArray rows=result.getJSONArray("tracks");
                        for(int i=0;i<rows.length();i++) PublicHttps.parse(rows.getJSONObject(i).optString("url"),draft.hosts);
                        library.saveUrls(rows); send("library",""); send("source-changed","音源清单已加入音乐库。"); return;
                    }
                    boolean replacing=!draft.replaceId.isEmpty();
                    String id=replacing?draft.replaceId:"js-"+draft.hash.substring(0,24);
                    JSONObject current=replacing?read(id):null;
                    boolean manual=draft.manualReplace();
                    if(replacing&&(manual?!draft.baseHash.equals(storedConfigHash(current)):
                        !draft.baseHash.equals(storedHash(current))||!draft.updateUrl.equals(updateAddress(current))||!draft.hosts.equals(hosts(current))))
                        throw new IOException("音源设置已变化，旧脚本未改动，请重新操作。");
                    if(!replacing&&prefs.contains(id)){send("source-changed","相同脚本已导入，保留原设置。");return;}
                    if(prefs.getAll().keySet().stream().filter(SourcePlugins::scriptId).count()>=64&&!prefs.contains(id))throw new IOException("最多保存 64 个 JS 音源。");
                    String version=Library.label(result.optString("version"),"",32);
                    if(replacing&&!manual&&(!SourceVersions.valid(version)||SourceVersions.compare(version,draft.version)!=0))throw new IOException("新版声明与检查结果不符，旧版本未改动。");
                    JSONObject view=new JSONObject().put("id",id).put("mode",draft.mode).put("origin",draft.origin)
                        .put("name",Library.label(result.optString("name"),"JS 音源",80)).put("version",version).put("platform",Library.label(result.optString("platform"),"",80))
                        .put("providers",result.optJSONArray("providers")).put("lyric",result.optBoolean("lyric"));
                    addMetadata(view,result);
                    JSONObject record=new JSONObject().put("view",view).put("code",draft.code).put("hosts",new JSONArray(draft.hosts))
                        .put("updateUrl",draft.updateUrl).put("local",draft.local);
                    if(current!=null&&current.has("subscriptionUrl"))record.put("subscriptionUrl",current.optString("subscriptionUrl"));
                    if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("无法保存 JS 音源。");
                    if(replacing)synchronized(results){results.values().removeIf(item->item.plugin.equals(id));}
                    if(replacing&&!manual)updates.put(id,new Update("current"));else updates.remove(id);
                    send("source-changed",manual?"脚本已替换，原开关和顺序已保留。":replacing?"音源已更新至 "+version+"。":"音源已导入。");
                    if(!replacing)checkUpdates(false);
                }catch(Exception e){fail(e,draft.replaceId.isEmpty()?"脚本格式不兼容，未导入。":"更新校验失败，旧音源未改动。");}
            });
        },false,!draft.replaceId.isEmpty());
    }
    private static void addMetadata(JSONObject view,JSONObject result)throws Exception{
        for(String tag:new String[]{"homepage","author","description"})if(!result.optString(tag).isEmpty())view.put(tag,Library.label(result.optString(tag),"",300));
    }
    void remove(String id){
        IO.execute(()->{try{
            String g=group(mode(read(id)));List<String> order=scriptIds(g);order.remove(id);
            SharedPreferences.Editor change=prefs.edit().remove(id).remove(g+"-enabled-"+id).putString(g+"-order",String.join(",",order));
            if(id.equals(prefs.getString("active-lx","")))change.remove("active-lx");
            if(!change.commit())throw new IOException("无法移除音源。");
            updates.remove(id);synchronized(results){results.values().removeIf(item->item.plugin.equals(id));}
            send("source-changed","已移除脚本，不影响曲库和歌单。");
        }catch(Exception e){fail(e,"未能移除音源。");}});
    }
    void search(String id,String query,int request,boolean testing){
        IO.execute(()->{try{
            JSONObject record=read(id);
            if(!testing&&!scriptOn(id,PlaybackOrder.MF))throw new IOException("请先启用这个 MusicFree 插件。");
            if(!mode(record).equals("musicfree")||query==null||query.trim().isEmpty()||query.length()>100)throw new IOException("请输入单曲关键词并选择 MusicFree 音源。");
            JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode","musicfree").put("op","search")
                .put("args",new JSONObject().put("query",query.trim()));
            Set<String> allow=hosts(record);
            sandbox.run(SourceSandbox.SEARCH,job,testing?allow:null,result->IO.execute(()->{
                try{
                    JSONObject value=result.optJSONObject("value");
                    if(value==null)throw new IOException(result.optString("error","脚本未完成搜索。"));
                    JSONArray array=value.getJSONArray("rows"),views=new JSONArray();
                    synchronized(results){
                        for(int i=0;i<Math.min(25,array.length());i++) {
                            JSONObject raw=array.optJSONObject(i);
                            if(raw==null||raw.toString().length()>8500)continue;
                            Library.Track t=describe(id,raw,allow);
                            results.remove(t.id);results.put(t.id,new Item(id,raw,t));views.put(t.json(false,false));
                        }
                        while(results.size()>100)results.remove(results.keySet().iterator().next());
                    }
                    send("source-results",new JSONObject().put("request",request).put("tracks",views));
                }catch(Exception e){searchError(request,e);}
            }));
        }catch(Exception e){searchError(request,e);}});
    }
    private void searchError(int request,Exception e){
        try{send("source-results",new JSONObject().put("request",request).put("error",PublicHttps.message(e,"无法搜索这个 JS 音源。")));}catch(Exception ignored){}
    }
    private Library.Track describe(String id,JSONObject item,Set<String> allow) throws Exception {
        String key=Library.label(item.optString("id"),"",240),title=Library.label(item.optString("title",item.optString("name")),"JS 音源曲目",160);
        String art="";
        try{art=PublicHttps.parse(item.optString("artwork",item.optString("pic")),allow).toASCIIString();}catch(IOException ignored){}
        int ms=(int)(Math.min(86400,Math.max(0,item.optDouble("duration",0)))*1000);
        String artist=TrackCredits.names(item,"artists","ar","artist","singers","singer");
        return Library.networkTrack("script",id+":"+(key.isEmpty()?title+":"+artist:key),title,artist.isEmpty()?"未知歌手":artist,ms).withArtwork(art);
    }
    /** Only the chosen script and track participate; no cache or player changes. */
    void test(String id,String trackId,Library.Track track,int request){
        IO.execute(()->{try{
            JSONObject record=read(id);String protocol=mode(record);
            if("lx".equals(protocol)){
                if(track==null||!PlatformCatalog.isReference(track)||!lxCapabilities(record).containsKey(PlatformBrowse.code(track.kind)))
                    throw new IOException("请选一首该脚本支持的平台歌曲。");
                PlaybackResolver test=new PlaybackResolver(context,track,"auto",Collections.singletonList(PlaybackOrder.LX),
                    StreamQuality.DEFAULT_PRIORITY,false,Collections.singletonList(record),Collections.emptyList(),true);
                test.next(candidate->sendTest(request,candidate,test.error()));
            }else if("musicfree".equals(protocol)){
                Item item;synchronized(results){item=results.get(trackId);}
                if(item==null||!item.plugin.equals(id))throw new IOException("请用该插件重新搜索测试曲目。");
                JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode",protocol).put("op","play")
                    .put("args",new JSONObject().put("item",item.raw).put("quality","standard").put("exact",true));
                new SourceSandbox(context).run(SourceSandbox.PLAY,job,hosts(record),result->IO.execute(()->{
                    PlaybackResolver.Candidate candidate=PlaybackResolver.inspectResult("",result.optJSONObject("value"),null);
                    sendTest(request,candidate,result.optString("error","未收到可用的音频响应。"));
                }));
            }else throw new IOException("此格式不支持取流测试。");
        }catch(Exception e){sendTest(request,null,PublicHttps.message(e,"无法测试这个音源。"));}});
    }
    private void sendTest(int request,PlaybackResolver.Candidate candidate,String error){
        try{send("source-test",new JSONObject().put("request",request).put("ok",candidate!=null).put("message",
            candidate==null?Library.label(error,"没有收到可用的音频响应。",220):"媒体有响应，未开始播放。"));}catch(Exception ignored){}
    }
    void playResult(String id,Consumer<String> start){
        Item item; synchronized(results){item=results.get(id);}
        if(item==null){send("source-error","请重新搜索这个曲目。");return;}
        try{JSONObject record=read(item.plugin); if(!prefs.getBoolean("mf-enabled-"+item.plugin,false))throw new IOException("这个插件已停用。");play(record,item.view,new JSONObject().put("item",item.raw),record.getJSONObject("view").optBoolean("lyric"),start);}
        catch(Exception e){fail(e,"无法播放这个 JS 音源曲目。");}
    }
    private void play(JSONObject record,Library.Track track,JSONObject args,boolean hasLyrics,Consumer<String> start)throws Exception{
        invoke(record,"play",args,value->IO.execute(()->{
            try{
                String media=PublicHttps.media(value.optString("url"),null).toASCIIString();
                Library.Track playable=new Library.Track(track.id,track.title,track.artist,"script",media,track.duration,track.cover,track.artwork);
                library.stage(Collections.singletonList(playable));
                send("source-playing",playable.json(false,false));start.accept(playable.id);
                if(hasLyrics)invoke(record,"lyric",args,result->{
                    String text=result.optString("text");
                    if(!text.isEmpty()&&text.length()<=90000)try{send("source-lyric",new JSONObject().put("id",playable.id).put("text",text).put("translation",result.optString("translation","")).put("source","JS 音源"));}catch(Exception ignored){}
                },true);
            }catch(Exception e){fail(e,"脚本未返回可用的已授权 HTTPS 音频。");}
        }));
    }
    private static String mode(JSONObject row)throws Exception{return row.getJSONObject("view").getString("mode");}
    private static Set<String> hosts(JSONObject row)throws Exception{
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
        try{
            sandbox.run(jobTag(op),new JSONObject().put("code",code).put("mode",mode).put("op",op).put("args",args),strict?hosts:null,result->{
                JSONObject value=result.optJSONObject("value");
                if(value==null){
                    // A cancelled job is not a failure; the caller is already moving on.
                    if(!result.optBoolean("cancelled")&&!quiet)send("source-error",Library.label(result.optString("error"),"脚本未完成操作。",220));
                }
                else callback.accept(value);
            });
        }catch(Exception e){if(!quiet)fail(e,"无法执行音源脚本。");}
    }
    /** Playback and searching run in the same sandbox, so each job carries the tag a cancel looks for. */
    private static String jobTag(String op){
        // Only the URL lookup is worth abandoning on a track change; a lyric fetch is quiet and still useful.
        return "play".equals(op)?SourceSandbox.PLAY:"lyric".equals(op)?SourceSandbox.LYRIC
            :"search".equals(op)?SourceSandbox.SEARCH:SourceSandbox.INSPECT;
    }
}
