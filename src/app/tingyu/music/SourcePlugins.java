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
    // 有些后端对任何歌都返回同一个文件（占位/示例音频）。不同曲目命中同一地址就判它无效。
    private static final java.util.Map<String,String> urlOwner=new java.util.LinkedHashMap<String,String>(){
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,String> eldest){return size()>32;}
    };
    private static synchronized boolean placeholderUrl(String url,String songId){
        if(url==null||url.isEmpty())return true;
        // 无历史的第一次也要能判：纯 IP 主机 + 日期时间戳文件名，是本地文件服务器而不是平台 CDN。
        if(looksLikeFileDump(url))return true;
        String owner=urlOwner.get(url);
        if(owner==null){urlOwner.put(url,songId);return false;}
        return !owner.equals(songId);
    }
    /** QQ 音乐的 QMC2 加密封装：地址能给到，但 Android 播放器解不开，等于播不了。 */
    /** 有 ekey 就能在本机解出来，不该再当失败处理。 */
    private static boolean playableEncrypted(String url){ return looksEncrypted(url) && Qmc2.ekeyFor(url) == null; }
    private static boolean looksEncrypted(String url){
        if(url==null||url.isEmpty())return false;
        String path=url.toLowerCase(java.util.Locale.ROOT);
        int query=path.indexOf('?');
        if(query>0)path=path.substring(0,query);
        return path.endsWith(".mflac")||path.endsWith(".mflac0")||path.endsWith(".mgg")
            ||path.endsWith(".mgg1")||path.endsWith(".mggl")||path.endsWith(".qmc0")
            ||path.endsWith(".qmc2")||path.endsWith(".qmcflac")||path.endsWith(".qmcogg");
    }
    private static boolean looksLikeFileDump(String url){
        try{
            java.net.URI u=new java.net.URI(url);
            String host=u.getHost()==null?"":u.getHost();
            String path=u.getPath()==null?"":u.getPath();
            boolean ipHost=host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
            boolean dumpName=path.matches(".*/\\d{4}-\\d{2}-\\d{2}[_-]\\d+[^/]*\\.(?:mp3|m4a|flac|aac)$");
            return ipHost&&dumpName;
        }catch(Exception e){return false;}
    }
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static SourcePlugins instance;
    private final SharedPreferences prefs;
    /** 播放失败降档重试时指定的档位；空表示按设置走。 */
    private volatile String forcedQuality="";
    private final Library library;
    private final SourceSandbox sandbox;
    private final Context context;
    /** 最近一次真正交付给播放器的音质（如 320k / flac），播放页要显示它。 */
    private static volatile String LAST="";
    private final java.util.List<BiConsumer<String,String>> listeners=new java.util.concurrent.CopyOnWriteArrayList<>();
    private final LinkedHashMap<String,Item> results=new LinkedHashMap<>();
    private volatile Draft pending;
    private SourcePlugins(Context context,Library library) {
        this.prefs=context.getSharedPreferences("source_scripts",Context.MODE_PRIVATE);
        this.context=context; this.library=library; sandbox=new SourceSandbox(context);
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
    private String enabled(){return prefs.getString("active-lx","");}
    static String lxPlatform(String kind){return "netease".equals(kind)?"wy":"qishui".equals(kind)?"qs":"";}
    void activate(String id){
        IO.execute(()->{try{
            if(!id.isEmpty()){
                JSONObject record=read(id);
                if(!"lx".equals(mode(record))||(provider(record,"wy")==null&&provider(record,"qs")==null))throw new IOException("这个脚本不支持听屿当前能对接的平台。");
            }
            if(!prefs.edit().putString("active-lx",id).commit())throw new IOException("未能保存默认播放音源。");
            send("source-changed",id.isEmpty()?"已切回原平台播放。":"已设为兼容曲目的播放音源。");
        }catch(Exception e){fail(e,"无法启用音源。");}});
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
    private static JSONObject provider(JSONObject record,String key)throws Exception{
        JSONArray rows=record.getJSONObject("view").optJSONArray("providers");
        for(int i=0;rows!=null&&i<rows.length();i++){JSONObject row=rows.optJSONObject(i);if(row!=null&&key.equals(row.optString("key")))return row;}
        return null;
    }
    /** complete(url, headersJson, note); empty url means the reason is in note. */
    // 平台刚失败过就不要再花二十秒重试一遍：跨平台有更快的路。
    /** 同一首同一档位取过的地址短时复用；来回切歌、重播时不必再走一遍网络。 */
    private static final java.util.Map<String,String[]> RESOLVED_CACHE=new java.util.concurrent.ConcurrentHashMap<>();
    private String playbackMode(){
        try{
            return context.getSharedPreferences("playback",Context.MODE_PRIVATE).getString("quality","auto");
        }catch(Exception e){return "auto";}
    }
    private String cacheKey(Library.Track track){return track==null?"":track.id+"|"+playbackMode();}
    private static void remember(String cacheKey,String url,String headers){
        if(cacheKey==null||cacheKey.isEmpty()||url==null||url.isEmpty())return;
        if(RESOLVED_CACHE.size()>200)RESOLVED_CACHE.clear();
        RESOLVED_CACHE.put(cacheKey,new String[]{url,headers==null?"":headers,String.valueOf(System.currentTimeMillis()+15*60*1000L)});
    }
    private static String[] cachedFor(String cacheKey){
        if(cacheKey==null||cacheKey.isEmpty())return null;
        String[] hit=RESOLVED_CACHE.get(cacheKey);
        if(hit==null)return null;
        if(Long.parseLong(hit[2])<=System.currentTimeMillis()){RESOLVED_CACHE.remove(cacheKey);return null;}
        return hit;
    }
    private static final java.util.Map<String,Long> DEAD=new java.util.concurrent.ConcurrentHashMap<>();
    private static boolean recentlyDead(String platform){
        Long until=DEAD.get(platform);
        return until!=null&&until>System.currentTimeMillis();
    }
    private static void markDead(String platform){
        if(platform!=null&&!platform.isEmpty())DEAD.put(platform,System.currentTimeMillis()+5*60*1000L);
    }
    boolean resolveEnabled(Library.Track track,Resolved complete){ return resolveEnabled(track,"",complete); }
    /** forced 非空表示这次必须用指定档位（播放失败后降档重试用）。 */
    boolean resolveEnabled(Library.Track track,String forced,Resolved complete){
        forcedQuality=forced==null?"":forced;
        String id=enabled(),key=lxPlatform(track.kind);
        if(id.isEmpty()||key.isEmpty()||!PlatformCatalog.songId(track.source))return false;
        try{
            JSONObject record=read(id), selected=provider(record,key);
            if(selected==null||!"lx".equals(mode(record)))return false;
            Set<String> allowed=hosts(record);
            String cacheKey=cacheKey(track);
            String[] cachedHit=cachedFor(cacheKey);
            if(cachedHit!=null){
                Diagnostics.log("lx-play","命中缓存 "+Diagnostics.safeUrl(cachedHit[0]));
                complete.done(cachedHit[0],cachedHit[1],"");
                return true;
            }
            // 酷狗曲目要的是 32 位 hash；库里存的若是数字 id，先换回来，否则后端一律「无数据」。
            String songId=track.source;
            if("kg".equals(key)&&!songId.matches("[0-9a-fA-F]{32}")){
                String real=kugouHash(track.title,track.artist);
                if(!real.isEmpty()){songId=real;Diagnostics.log("lx-play","酷狗 hash: "+real);}
            }
            long seconds=Math.max(0,track.duration/1000);
            // interval 是 mm:ss 字符串（多数脚本直接拼进 URL query），duration 才是秒数。
            String interval=String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
            JSONObject item=new JSONObject().put("id",songId).put("songmid",songId)
                // Sources differ on which key they read; every alias carries the same platform song id.
                .put("musicId",songId).put("hash",songId).put("albumAudioId",songId)
                .put("name",track.title).put("title",track.title)
                .put("singer",track.artist).put("artist",track.artist).put("duration",seconds)
                .put("interval",interval)
                // 有些脚本会读 musicInfo.source 判断平台（取值是 wy/tx/kw/kg/mg）。
                .put("source",key)
                // 星澜/墨澜 的 kg 分支要 musicrid，QQ 分支要 mediaMid；缺了会拼出 interval=undefined。
                .put("musicrid",songId).put("mediaMid",songId)
                .put("albumName","").put("album","").put("albumId","")
                // 非常刀/西瓜/裤佬 优先读 meta.qq.*，汽水读 meta.qs.id。
                .put("meta",new JSONObject()
                    .put("qq",new JSONObject().put("mid",songId).put("songid",songId))
                    .put("qs",new JSONObject().put("id",songId)));
            // 主源失败后按顺序换源：脚本按 source 取链，后端用歌名/歌手匹配，
            // 所以平台没有的曲子可以借别的平台的源播。
            JSONArray declared=record.getJSONObject("view").optJSONArray("providers");
            JSONArray fallback=new JSONArray();
            // 默认开着：所属平台的源失效时还要能出声。匹配成别的版本的风险在设置里可关。
            if(declared!=null&&prefs.getBoolean("cross-source",false))for(int i=0;i<declared.length();i++){
                JSONObject row=declared.optJSONObject(i);
                String other=row==null?"":row.optString("key","");
                if(!other.isEmpty()&&!other.equals(key))fallback.put(other);
            }
            JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode","lx").put("op","play")
                .put("args",new JSONObject().put("item",item).put("provider",key).put("fallback",fallback).put("quality",chooseQuality(selected)));
            if(prefs.getBoolean("cross-source",false)&&recentlyDead(key)){
                Diagnostics.log("lx-play",key+" 最近取不到地址，直接跨平台");
                crossOrFail(record,track,selected,"该平台最近取不到地址。",complete);
                return true;
            }
            sandbox.run(SourceSandbox.PLAY,job,null,result->IO.execute(()->{
                if(result.optBoolean("cancelled")){complete.done("","","");return;}
                JSONObject value=result.optJSONObject("value");
                if(value==null){
                    markDead(key);
                    // The script usually wraps our refusal into its own sentence, so surface the raw reason as well:
                    // a blocked domain must stay readable ("未允许域名「…」") instead of becoming "获取令牌失败".
                    String reason=Library.label(result.optString("error"),"音源脚本未返回地址。",180);
                    String underlying=SourceSandbox.lastFailure;SourceSandbox.lastFailure="";
                    if(!underlying.isEmpty()&&!reason.contains(underlying))reason=Library.label(reason+"（"+underlying+"）",reason,240);
                    // "正在处理上一个操作" is a transient collision, not something the listener can act on.
                    if(!reason.contains("正在处理上一个操作"))send("source-error","音源未取到播放地址："+reason);
                    Diagnostics.log("lx-play","× "+reason);
                    crossOrFail(record,track,selected,reason,complete);return;
                }
                String candidateUrl=value.optString("url");
                if(placeholderUrl(candidateUrl,track.source)){
                    String why="该后端对不同的歌返回了同一个文件，已跳过。";
                    markDead(key);
                    Diagnostics.log("lx-play","× 占位地址 "+Diagnostics.safeUrl(candidateUrl));
                    send("source-error","音源未取到播放地址："+why);
                    crossOrFail(record,track,selected,why,complete);return;
                }
                Diagnostics.log("lx-play","→ "+(value.optString("type").isEmpty()?"?":value.optString("type"))+" "+Diagnostics.safeUrl(value.optString("url")));
                try{
                    JSONObject sent=value.optJSONObject("headers"),safe=new JSONObject();
                    if(sent!=null)for(String name:new String[]{"user-agent","referer","origin"}){
                        String header=sent.optString(name,"");
                        if(!header.isEmpty()&&header.length()<=512&&header.indexOf('\r')<0&&header.indexOf('\n')<0)safe.put(name,header);
                    }
                    // 播放地址是脚本必须交付的结果，不能拿 API 白名单去卡它：
                    // 网易云等平台的 CDN（如 m801.music.126.net）跟脚本声明的域名完全不同。
                    LAST=Library.label(value.optString("type"),"",16);
                    String granted=PublicHttps.media(value.optString("url"),null).toASCIIString();
                    // 加密封装解不开：按失败处理，让上层继续降档或换平台，别把死地址交给播放器。
                    if(playableEncrypted(granted)){
                        Diagnostics.log("lx-play","× 主链只有加密格式 "+granted.substring(granted.lastIndexOf('/')+1));
                        complete.done("","","该曲只有加密格式（.mflac / .mgg），本机播放器解不开");
                        return;
                    }
                    remember(cacheKey,granted,safe.toString());
                    complete.done(granted,safe.toString(),"");
                }catch(Exception e){
                    String reason=PublicHttps.message(e,"音源未返回已允许的 HTTPS 音频地址。");
                    send("source-error","音源未取到播放地址："+reason);
                    complete.done("","",reason);
                }
            }));
            return true;
        }catch(Exception e){
            String reason=PublicHttps.message(e,"无法读取已启用音源。");
            send("source-error","音源未取到播放地址："+reason);
            complete.done("","",reason);return true;
        }
    }

    /** 本平台取不到时，按「歌名 + 歌手」去酷我找同一首；只有精确匹配才采用，宁可失败也不放错歌。 */
    /** 本平台取不到时按「歌名+歌手」换平台：先酷狗（曲库全、能出真链），再酷我。 */
    String lastQuality(){return LAST;}
    /** 设置里的自动/高/标准现在就作用在在线音源上；脚本没声明的档位不会硬要。 */
private String chooseQuality(JSONObject selected){
        String mode="auto";
        try{
            mode=context.getSharedPreferences("playback",Context.MODE_PRIVATE).getString("quality","auto");
        }catch(Exception ignored){}
        JSONArray declared=selected==null?null:selected.optJSONArray("qualitys");
        java.util.List<String> have=new java.util.ArrayList<>();
        if(declared!=null)for(int i=0;i<declared.length();i++){
            String q=declared.optString(i,"");
            if(!q.isEmpty())have.add(q);
        }
        String fallback=selected==null?"128k":selected.optString("quality","128k");
        String forced=forcedQuality;
        if(forced!=null&&!forced.isEmpty()){
            if(have.isEmpty()||have.contains(forced))return forced;
            return fallback;
        }
        // 自动：从脚本声明的首选（通常最高档）开始，worker 会逐级往下降直到能出流。
        if("auto".equals(mode))return fallback==null||fallback.isEmpty()?"128k":fallback;
        String want="standard".equals(mode)?"128k":"medium".equals(mode)?"192k":"high".equals(mode)?"320k":"flac".equals(mode)?"flac":"";
        if(want.isEmpty())return fallback;
        if(have.isEmpty()||have.contains(want))return want;
        for(String q:new String[]{"flac24bit","flac","320k","192k","128k","64k"})if(have.contains(q))return q;
        return have.get(0);
    }
    /** 本平台取不到时，按「歌名+歌手」逐个平台找同一首，用各平台自己的 id 去取链。 */
    private void crossOrFail(JSONObject record,Library.Track track,JSONObject selected,String reason,Resolved complete){
        if(!prefs.getBoolean("cross-source",false)){complete.done("","",reason);return;}
        tryNextMatch(record,track,selected,reason,complete,new String[]{"kg","kw","tx","wy"},0);
    }
    private void tryNextMatch(JSONObject record,Library.Track track,JSONObject selected,String reason,Resolved complete,String[] order,int index){
        if(index>=order.length){
            Diagnostics.log("lx-play","× 跨平台没有匹配到同歌名歌手");
            complete.done("","",reason);return;
        }
        String provider=order[index];
        IO.execute(()->{
            JSONObject hit=null;
            try{
                if("kg".equals(provider))hit=kugouMatch(track.title,track.artist);
                else if("kw".equals(provider))hit=kuwoMatch(track.title,track.artist);
                else if("tx".equals(provider))hit=txMatch(track.title,track.artist);
                else if("wy".equals(provider))hit=wyMatch(track.title,track.artist);
            }catch(Exception e){Diagnostics.log("lx-play",provider+" 匹配异常: "+PublicHttps.message(e,""));}
            if(hit==null){tryNextMatch(record,track,selected,reason,complete,order,index+1);return;}
            playMatched(record,selected,track,provider,hit,reason,complete,
                ()->tryNextMatch(record,track,selected,reason,complete,order,index+1));
        });
    }
    private void playMatched(JSONObject record,JSONObject selected,Library.Track track,String provider,JSONObject hit,String reason,Resolved complete,Runnable onFail){
        try{
            JSONObject targetProvider=provider(record,provider);
            // 拿网易云的数字 id 去问 QQ 必然失败，直接跳到下一家，省下几秒。
            if("tx".equals(provider)&&!validTxMid(hit.optString("id"))){
                Diagnostics.log("lx-play","跳过 tx：id 不是 mid（"+hit.optString("id")+"）");
                onFail.run();return;
            }
            String picked=chooseQuality(targetProvider);
            if("kg".equals(provider)){
                // 直连优先：一次请求就能问到服务器真实支持的档位，比脚本逐个后端试快得多。
                String direct=directKgDescend(hit.optString("id"),picked);
                if(!direct.isEmpty()){
                    try{
                        String fq=PublicHttps.media(direct,null).toASCIIString();
                        Diagnostics.log("lx-play","直连优先 "+Diagnostics.safeUrl(fq));
                        remember(track.id+"|"+playbackMode(),fq,"");
                        complete.done(fq,"","");return;
                    }catch(Exception ignored){}
                }
            }
            Diagnostics.log("lx-play","跨平台音质 "+picked);
            String id=hit.optString("id");
            String title=hit.optString("title",track.title),artist=hit.optString("artist",track.artist);
            long seconds=hit.optLong("duration",0);
            if(seconds<=0)seconds=Math.max(0,track.duration/1000);
            String interval=String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
            JSONObject item=new JSONObject().put("id",id).put("songmid",id).put("musicId",id).put("hash",id)
                .put("albumAudioId",id).put("name",title).put("title",title)
                .put("singer",artist).put("artist",artist).put("duration",seconds).put("interval",interval)
                .put("source",provider).put("musicrid",id).put("mediaMid",id)
                .put("albumName","").put("album","").put("albumId","")
                .put("meta",new JSONObject()
                    .put("qq",new JSONObject().put("mid",id).put("songid",id))
                    .put("qs",new JSONObject().put("id",id)));
            JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode","lx").put("op","play")
                .put("args",new JSONObject().put("item",item).put("provider",provider).put("fallback",new JSONArray())
                    .put("quality",picked));
            Diagnostics.log("lx-play","跨平台匹配到 "+provider+": "+id+" "+title+" / "+artist);
            sandbox.run(SourceSandbox.PLAY,job,null,result->IO.execute(()->{
                JSONObject value=result.optJSONObject("value");
                String url=value==null?"":value.optString("url");
                if(!url.isEmpty()&&playableEncrypted(url)){
                    Diagnostics.log("lx-play","× 跨平台("+provider+")只有加密格式 "+url.substring(url.lastIndexOf('/')+1)+"，换下一家");
                    onFail.run();return;
                }
                if(url.isEmpty()||placeholderUrl(url,id)){
                    if(reason!=null&&(reason.contains("404")||reason.contains("401"))){
                        markDead(provider);
                        Diagnostics.log("lx-play","404 记死 "+provider+"，后续直接跳过");
                    }
                    Diagnostics.log("lx-play","× 跨平台("+provider+")没取到可用地址");
                    // 酷狗的脚本映射会把高档位发成服务器不认识的值，这里直连接口再问一次。
                    if("kg".equals(provider)){
                        String direct=directKgDescend(id,picked);
                        if(!direct.isEmpty()){
                            try{complete.done(PublicHttps.media(direct,null).toASCIIString(),"","");return;}catch(Exception ignored){}
                        }
                    }
                    onFail.run();return;
                }
                try{
                    JSONObject sent=value.optJSONObject("headers"),safe=new JSONObject();
                    if(sent!=null)for(String name:new String[]{"user-agent","referer","origin"}){
                        String header=sent.optString(name,"");
                        if(!header.isEmpty()&&header.length()<=512&&header.indexOf('\r')<0&&header.indexOf('\n')<0)safe.put(name,header);
                    }
                    Diagnostics.log("lx-play","→ 跨平台 "+value.optString("type","?")+" "+Diagnostics.safeUrl(url));
                    LAST=Library.label(value.optString("type"),"",16);
                    complete.done(PublicHttps.media(url,null).toASCIIString(),safe.toString(),"");
                }catch(Exception e){
                    Diagnostics.log("lx-play","× 跨平台地址不可用: "+PublicHttps.message(e,""));
                    onFail.run();
                }
            }));
        }catch(Exception e){onFail.run();}
    }
    /** 去掉括号注释与「- xxx」，只留主标题，跨平台命名规则不同也能对上。 */
    private static String baseTitle(String title){
        if(title==null)return "";
        String v=title.replace("&nbsp;"," ");
        v=v.replaceAll("[（(\\[【<].*?[)）\\]】>]"," ");
        v=v.replaceAll("\\s+-\\s+.*$"," ");
        return kuwoNorm(v);
    }
    private static boolean tagged(String name,String tag){
        return name!=null&&name.toLowerCase(java.util.Locale.ROOT).contains(tag);
    }
    private static boolean kuwoBad(String name){
        if(name==null)return true;
        String v=name.toLowerCase(java.util.Locale.ROOT);
        return v.contains("伴奏")||v.contains("ktv")||v.contains("纯音乐")||v.contains("翻唱")
            ||v.contains("cover")||v.contains("remix")||v.contains("抖音")||v.contains("片段")||v.contains("翻奏");
    }
    /** 按主标题+歌手打分；Live/现场 与来源版本一致时优先。 */
    private static int matchScore(String wantTitle,String wantArtist,String candTitle,String candArtist){
        String wantBase=baseTitle(wantTitle),candBase=baseTitle(candTitle);
        if(wantBase.isEmpty()||!wantBase.equals(candBase))return -1;
        boolean wantLive=tagged(wantTitle,"live")||tagged(wantTitle,"现场");
        boolean candLive=tagged(candTitle,"live")||tagged(candTitle,"现场");
        if(kuwoBad(candTitle)&&!candLive)return -1;
        String a=kuwoNorm(candArtist),w=kuwoNorm(wantArtist);
        boolean same=w.isEmpty()||a.contains(w)||w.contains(a);
        if(!same)return -1;
        return 100+(wantLive?(candLive?20:-20):(candLive?-10:0));
    }
    private JSONObject kugouMatch(String title,String artist){
        try{
            String q=java.net.URLEncoder.encode(Library.label(title+" "+(artist==null?"":artist),"",100),"UTF-8");
            PublicHttps.Data data=PublicHttps.get("http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword="+q+"&page=1&pagesize=15",
                null,384*1024,"application/json, text/plain, */*");
            JSONObject root=new JSONObject(new String(data.bytes,java.nio.charset.StandardCharsets.UTF_8));
            JSONObject body=root.optJSONObject("data");
            JSONArray info=body==null?null:body.optJSONArray("info");
            if(info==null)return null;
            JSONObject best=null;int bestScore=-1;
            for(int i=0;i<info.length();i++){
                JSONObject row=info.optJSONObject(i);
                if(row==null)continue;
                String hash=row.optString("hash","");
                if(!hash.matches("[0-9a-fA-F]{32}"))continue;
                String name=row.optString("songname",""),singer=row.optString("singername","");
                int score=matchScore(title,artist,name,singer);
                if(score>bestScore){bestScore=score;best=new JSONObject().put("id",hash).put("title",name).put("artist",singer).put("duration",row.optLong("duration",0));}
            }
            return bestScore>=70?best:null;
        }catch(Exception e){Diagnostics.log("lx-play","酷狗匹配失败: "+PublicHttps.message(e,""));return null;}
    }
    /** QQ 的 mid 是 14 位字母数字；拿网易云的数字 id 去问必然失败。 */
    private static boolean validTxMid(String id){ return id!=null&&id.matches("[0-9A-Za-z]{14}"); }

    private JSONObject txMatch(String title,String artist){
        try{
            String q=java.net.URLEncoder.encode(Library.label(title+" "+(artist==null?"":artist),"",100),"UTF-8");
            java.util.Map<String,String> headers=new java.util.HashMap<>();
            headers.put("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36");
            headers.put("Referer","https://y.qq.com/");
            PublicHttps.Data data=PublicHttps.get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p=1&n=15&w="+q+"&format=json&cr=1&new_json=1",
                null,headers,512*1024,"application/json, text/plain, */*");
            JSONObject root=new JSONObject(new String(data.bytes,java.nio.charset.StandardCharsets.UTF_8));
            JSONObject list=root.optJSONObject("data")==null?null:root.optJSONObject("data").optJSONObject("song");
            JSONArray songs=list==null?null:list.optJSONArray("list");
            if(songs==null)return null;
            JSONObject best=null;int bestScore=-1;
            for(int i=0;i<songs.length();i++){
                JSONObject row=songs.optJSONObject(i);
                if(row==null)continue;
                String mid=row.optString("mid",row.optString("songmid",""));
                if(mid.isEmpty())continue;
                StringBuilder singers=new StringBuilder();
                JSONArray arr=row.optJSONArray("singer");
                if(arr!=null)for(int j=0;j<arr.length();j++){
                    JSONObject one=arr.optJSONObject(j);
                    if(one!=null){if(singers.length()>0)singers.append('/');singers.append(one.optString("name",""));}
                }
                String name=row.optString("name",row.optString("title",""));
                int score=matchScore(title,artist,name,singers.toString());
                if(score>bestScore){bestScore=score;best=new JSONObject().put("id",mid).put("title",name).put("artist",singers.toString()).put("duration",row.optLong("interval",0));}
            }
            return bestScore>=70?best:null;
        }catch(Exception e){Diagnostics.log("lx-play","QQ 匹配失败: "+PublicHttps.message(e,""));return null;}
    }
    private JSONObject wyMatch(String title,String artist){
        try{
            String q=java.net.URLEncoder.encode(Library.label(title+" "+(artist==null?"":artist),"",100),"UTF-8");
            java.util.Map<String,String> wyHeaders=new java.util.HashMap<>();
            wyHeaders.put("User-Agent","Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36");
            wyHeaders.put("Referer","https://music.163.com/");
            PublicHttps.Data data=PublicHttps.get("https://music.163.com/api/search/get?s="+q+"&type=1&limit=15&offset=0",
                null,wyHeaders,512*1024,"application/json, text/plain, */*");
            JSONObject root=new JSONObject(new String(data.bytes,java.nio.charset.StandardCharsets.UTF_8));
            JSONObject result=root.optJSONObject("result");
            JSONArray songs=result==null?null:result.optJSONArray("songs");
            if(songs==null)return null;
            JSONObject best=null;int bestScore=-1;
            for(int i=0;i<songs.length();i++){
                JSONObject row=songs.optJSONObject(i);
                if(row==null)continue;
                String id=row.optString("id","");
                if(id.isEmpty())continue;
                StringBuilder singers=new StringBuilder();
                JSONArray arr=row.optJSONArray("artists");
                if(arr!=null)for(int j=0;j<arr.length();j++){
                    JSONObject one=arr.optJSONObject(j);
                    if(one!=null){if(singers.length()>0)singers.append('/');singers.append(one.optString("name",""));}
                }
                String name=row.optString("name","");
                int score=matchScore(title,artist,name,singers.toString());
                if(score>bestScore){bestScore=score;best=new JSONObject().put("id",id).put("title",name).put("artist",singers.toString()).put("duration",row.optLong("duration",0)/1000);}
            }
            return bestScore>=70?best:null;
        }catch(Exception e){Diagnostics.log("lx-play","网易云匹配失败: "+PublicHttps.message(e,""));return null;}
    }
    private String kugouHash(String title,String artist){
        JSONObject hit=kugouMatch(title,artist);
        return hit==null?"":hit.optString("id");
    }

    /** 直接问酷狗第三方接口；它的档位表是 128k/320k/flac/flac24bit/hires/atmos/atmos_plus/master（没有 192k）。 */
    private String directKgUrl(String hash,String quality){
        try{
            String u="http://103.79.184.97/api/music/url?source=kg&songId="+java.net.URLEncoder.encode(hash,"UTF-8")
                +"&quality="+java.net.URLEncoder.encode(quality,"UTF-8")+"&key=MOLAN-BAIJI";
            PublicHttps.Data d=PublicHttps.get(u,null,128*1024,"application/json, text/plain, */*");
            JSONObject j=new JSONObject(new String(d.bytes,java.nio.charset.StandardCharsets.UTF_8));
            String url=j.optString("url","");
            return url.startsWith("http")?url:"";
        }catch(Exception e){
            Diagnostics.log("lx-play","直连酷狗失败("+quality+"): "+PublicHttps.message(e,""));
            return "";
        }
    }
    /** 按档位逐级往下降，跳过服务器不认的 192k。 */
    private String directKgDescend(String hash,String want){
        java.util.List<String> ladder=new java.util.ArrayList<>();
        if(want!=null&&!want.isEmpty()&&!"192k".equals(want))ladder.add(want);
        for(String q:new String[]{"flac","320k","128k","master"})if(!ladder.contains(q))ladder.add(q);
        for(String q:ladder){
            String url=directKgUrl(hash,q);
            if(!url.isEmpty()){
                LAST=q;
                Diagnostics.log("lx-play","直连酷狗 "+q+" "+Diagnostics.safeUrl(url));
                return url;
            }
        }
        return "";
    }
    private static String kuwoField(String row,String key){
        java.util.regex.Matcher m=java.util.regex.Pattern.compile("'"+key+"':'([^']*)'").matcher(row);
        return m.find()?m.group(1):"";
    }
    /** 归一化：去实体、去空白与标点、小写，只留文字和数字。 */
    private static String kuwoNorm(String value){
        if(value==null)return "";
        String v=value.replace("&nbsp;"," ").toLowerCase(java.util.Locale.ROOT);
        StringBuilder out=new StringBuilder();
        for(int i=0;i<v.length();i++){
            char c=v.charAt(i);
            if(Character.isLetterOrDigit(c))out.append(c);
        }
        return out.toString();
    }
    /** 伴奏/现场/翻唱这类版本都不算同一首。 */
    private static boolean kuwoNoisy(String name){
        if(name==null)return false;
        String v=name.toLowerCase(java.util.Locale.ROOT);
        return v.contains("伴奏")||v.contains("ktv")||v.contains("纯音乐")||v.contains("live")||v.contains("现场")
            ||v.contains("翻唱")||v.contains("remix")||v.contains("dj")||v.contains("抖音")||v.contains("片段");
    }
    private JSONObject kuwoMatch(String title,String artist){
        try{
            String q=Library.label(title+" "+(artist==null?"":artist),"",100);
            String url="http://search.kuwo.cn/r.s?all="+java.net.URLEncoder.encode(q,"UTF-8")
                +"&ft=music&itemset=web_2013&client=kt&pn=0&rn=12&rformat=json&encoding=utf8";
            PublicHttps.Data data=PublicHttps.get(url,null,256*1024,"application/json, text/plain, */*");
            String text=new String(data.bytes,java.nio.charset.StandardCharsets.UTF_8);
            int at=text.indexOf("'abslist'");
            if(at<0)return null;
            String wantTitle=kuwoNorm(title),wantArtist=kuwoNorm(artist);
            if(wantTitle.isEmpty())return null;
            JSONObject best=null;int bestScore=-1;
            for(String row:text.substring(at).split("\\},\\{")){
                String id=kuwoField(row,"DC_TARGETID"),name=kuwoField(row,"NAME"),singer=kuwoField(row,"ARTIST");
                if(id.isEmpty()||name.isEmpty())continue;
                String n=kuwoNorm(name),a=kuwoNorm(singer);
                boolean sameArtist=!wantArtist.isEmpty()&&(a.contains(wantArtist)||wantArtist.contains(a));
                int score=-1;
                if(n.equals(wantTitle)&&sameArtist)score=100;
                else if(n.startsWith(wantTitle)&&sameArtist&&!kuwoNoisy(name))score=70;
                if(score>bestScore){
                    bestScore=score;
                    best=new JSONObject().put("id",id).put("title",name.replace("&nbsp;"," "))
                        .put("artist",singer.replace("&nbsp;"," ")).put("duration",Long.parseLong(kuwoField(row,"DURATION").replaceAll("\\D","")+"0") / 10);
                }
            }
            return bestScore>=70?best:null;
        }catch(Exception e){
            Diagnostics.log("lx-play","跨平台搜索失败: "+PublicHttps.message(e,""));
            return null;
        }
    }

    interface Resolved{void done(String url,String headersJson,String note);}
    private void send(String key,Object val){
        String text=String.valueOf(val);
        for(BiConsumer<String,String> listener:listeners)try{listener.accept(key,text);}catch(RuntimeException ignored){}
    }
    private void fail(Exception e,String text){send("source-error",PublicHttps.message(e,text));}
    private static final class Draft {
        final String code,mode,origin,token,hash;
        final Set<String> hosts;
        Draft(String code,String mode,String origin,Set<String> hosts,String digest){
            this.code=code;this.mode=mode;this.origin=origin;this.hosts=Collections.unmodifiableSet(hosts);
            this.hash=digest;token=UUID.randomUUID().toString();
        }
    }
    private static final class Item {
        final String plugin; final JSONObject raw; final Library.Track view;
        Item(String plugin,JSONObject raw,Library.Track view){this.plugin=plugin;this.raw=raw;this.view=view;}
    }
    private static String digest(byte[] bytes)throws Exception {
        StringBuilder digest=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))digest.append(String.format(Locale.ROOT,"%02x",b&255));
        return digest.toString();
    }
    String catalog(){
        JSONArray rows=new JSONArray();
        for(String id:prefs.getAll().keySet()) try{
            if(!id.matches("js-[0-9a-f]{24}"))continue;
            JSONObject rec=read(id), view=rec.getJSONObject("view");
            rows.put(view.put("active",id.equals(enabled())).put("hosts",rec.optJSONArray("hosts")));
        }catch(Exception ignored){}
        return rows.toString();
    }
    private JSONObject read(String id)throws Exception {
        if(id==null||!id.matches("js-[0-9a-f]{24}")||!prefs.contains(id))throw new IOException("该音源未导入或已移除。");
        return new JSONObject(prefs.getString(id,"{}"));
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
        if(code==null||code.isEmpty()||code.length()>1024*1024)return hosts;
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
    void fetch(String address,String mode,String allowed){
        pending=null;
        IO.execute(()->{
            try{
                if(mode==null||!mode.matches("auto|musicfree|lx|json"))throw new IOException("请选择支持的音源格式。");
                URI url=PublicHttps.parse(address,null);
                Set<String> hosts=PublicHttps.hosts(allowed);
                addHost(hosts,url.getHost());
                PublicHttps.Data downloaded=PublicHttps.get(url.toString(),null,256*1024,"application/javascript, text/plain, application/json, */*");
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
                Draft draft=new Draft(code,protocol,downloaded.uri.getHost(),hosts,digest(downloaded.bytes));pending=draft;
                send("source-preview",new JSONObject().put("token",draft.token).put("mode",protocol).put("origin",draft.origin).put("hosts",new JSONArray(hosts)).put("sha256",draft.hash));
            } catch(Exception e){fail(e,"无法读取在线音源，请检查 HTTPS 地址与网络。");}
        });
    }
    /** 本地 .js 文件：内容直接校验并保存，不走网络。 */
    void installText(String text,String name){
        try{
            if(text==null||text.trim().isEmpty())throw new IOException("文件是空的。");
            if(text.length()>1024*1024)throw new IOException("脚本超过 1MB，未导入。");
            Set<String> hosts=new java.util.TreeSet<>();
            for(String declared:declaredHosts(text))addHost(hosts,declared);
            Draft draft=new Draft(text,detectProtocol(text),Library.label(name,"本地文件",120),hosts,digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            pending=draft;
            install(draft.token);
        }catch(Exception e){fail(e,"脚本格式不兼容，未导入。");}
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
                    String id="js-"+draft.hash.substring(0,24);
                    if(prefs.getAll().keySet().stream().filter(k->k.startsWith("js-")).count()>=8&&!prefs.contains(id))throw new IOException("最多保存 8 个 JS 音源。");
                    JSONObject view=new JSONObject().put("id",id).put("mode",draft.mode).put("origin",draft.origin)
                        .put("name",Library.label(result.optString("name"),"JS 音源",80)).put("version",Library.label(result.optString("version"),"",32))
                        .put("providers",result.optJSONArray("providers")).put("lyric",result.optBoolean("lyric"));
                    JSONObject record=new JSONObject().put("view",view).put("code",draft.code).put("hosts",new JSONArray(draft.hosts));
                    if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("无法保存 JS 音源。");
                    send("source-changed","音源已导入。");
                }catch(Exception e){fail(e,"脚本格式不兼容，未导入。");}
            });
        });
    }
    void remove(String id){
        IO.execute(()->{try{read(id);SharedPreferences.Editor change=prefs.edit().remove(id);if(id.equals(enabled()))change.remove("active-lx");if(!change.commit())throw new IOException("无法移除音源。");send("source-changed","已移除脚本，不影响其他音乐。");}catch(Exception e){fail(e,"未能移除音源。");}});
    }
    void search(String id,String query,int request){
        try{
            JSONObject record=read(id);
            if(!mode(record).equals("musicfree")||query==null||query.trim().isEmpty()||query.length()>100)throw new IOException("请输入单曲关键词并选择 MusicFree 音源。");
            invoke(record,"search",new JSONObject().put("query",query.trim()),value->{
                try{
                    JSONArray array=value.getJSONArray("rows"), views=new JSONArray();
                    synchronized(results){
                        for(int i=0;i<Math.min(25,array.length());i++) {
                            JSONObject raw=array.optJSONObject(i);
                            if(raw==null||raw.toString().length()>8500)continue;
                            Library.Track t=describe(id,record,raw);
                            results.remove(t.id);results.put(t.id,new Item(id,raw,t));views.put(t.json(false,false));
                        }
                        while(results.size()>100)results.remove(results.keySet().iterator().next());
                    }
                    send("source-results",new JSONObject().put("request",request).put("tracks",views));
                }catch(Exception e){fail(e,"无法解析脚本搜索结果。");}
            });
        }catch(Exception e){fail(e,"无法搜索这个 JS 音源。");}
    }
    private Library.Track describe(String id,JSONObject record,JSONObject item) throws Exception {
        String key=Library.label(item.optString("id"),"",240),title=Library.label(item.optString("title",item.optString("name")),"JS 音源曲目",160);
        String art="";
        try{art=PublicHttps.parse(item.optString("artwork",item.optString("pic")),hosts(record)).toASCIIString();}catch(IOException ignored){}
        int ms=(int)(Math.min(86400,Math.max(0,item.optDouble("duration",0)))*1000);
        String artist=TrackCredits.names(item,"artists","ar","artist","singers","singer");
        return Library.networkTrack("script",id+":"+(key.isEmpty()?title+":"+artist:key),title,artist.isEmpty()?"未知歌手":artist,ms).withArtwork(art);
    }
    /** 只验证能否取到可用地址：不 stage、不发 source-playing、不播放。 */
    void probeResult(String id){
        Item item; synchronized(results){item=results.get(id);}
        if(item==null){sendProbe(false,"请重新搜索这个曲目。",0);return;}
        final long started=System.currentTimeMillis();
        try{
            JSONObject record=read(item.plugin);
            invoke(record,"play",new JSONObject().put("item",item.raw),value->IO.execute(()->{
                String url=value.optString("url","");
                if(url.isEmpty()){sendProbe(false,"音源没有返回地址",System.currentTimeMillis()-started);return;}
                try{
                    PublicHttps.media(url,null);
                    // 只验证到「拿到了地址」是不够的：真去请求一小段，403/404/空文件/HTML 错误页才会暴露。
                    PublicHttps.Data head=PublicHttps.get(url,null,64*1024,"audio/*, */*");
                    String type=head.type==null?"":head.type;
                    boolean audio=type.isEmpty()||type.startsWith("audio/")||type.startsWith("application/octet-stream")||type.startsWith("binary/");
                    boolean ok=head.status>=200&&head.status<300&&head.bytes.length>512&&audio;
                    String quality=Library.label(value.optString("type"),"",16);
                    String detail="HTTP "+head.status+" · "+Math.max(1,head.bytes.length/1024)+"KB · "+(type.isEmpty()?"未知类型":type)+(quality.isEmpty()?"":" · 音质 "+quality);
                    sendProbe(ok,ok?detail:("地址不可用： "+detail),System.currentTimeMillis()-started);
                }
                catch(Exception e){sendProbe(false,PublicHttps.message(e,"地址不可用"),System.currentTimeMillis()-started);}
            }));
        }catch(Exception e){sendProbe(false,"无法测试这个音源。",0);}
    }
    private void sendProbe(boolean ok,String error,long ms){
        try{send("source-probe",new JSONObject().put("ok",ok).put("error",error).put("ms",ms));}catch(Exception ignored){}
    }
    void playResult(String id,Consumer<String> start){
        Item item; synchronized(results){item=results.get(id);}
        if(item==null){send("source-error","请重新搜索这个曲目。");return;}
        try{JSONObject record=read(item.plugin); play(record,item.view,new JSONObject().put("item",item.raw),record.getJSONObject("view").optBoolean("lyric"),start);}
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
    private void invoke(String code,String mode,Set<String> hosts,String op,JSONObject args,Consumer<JSONObject> callback,boolean quiet){
        try{
            sandbox.run(jobTag(op),new JSONObject().put("code",code).put("mode",mode).put("op",op).put("args",args),null,result->{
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
