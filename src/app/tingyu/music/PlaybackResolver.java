package app.tingyu.music;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** One cursor per track/reload. Quality is outermost, then platform priority, then the adapter. */
final class PlaybackResolver {
    private static final ExecutorService RESOLVE=Executors.newFixedThreadPool(2);
    private static final ExecutorService MATCH=Executors.newFixedThreadPool(3);
    private final Context context;
    private final Library.Track track;
    private final String origin, mode;
    private final boolean testing,fuzzy;
    private final SourceSandbox sandbox;
    private final Set<String> platforms=new java.util.LinkedHashSet<>();
    private final Map<String,JSONObject> scripts=new HashMap<>();
    private final Map<String,Set<String>> permissions=new HashMap<>();
    private final Map<String,Future<TrackMatcher.Match>> matches=new ConcurrentHashMap<>();
    private final Map<String,TrackMatcher.Match> knownMatches=new HashMap<>();
    private final ArrayDeque<PlaybackOrder.Step> steps=new ArrayDeque<>();
    private final Map<String,Candidate> deferred=new HashMap<>();
    private final Map<String,String> sessions=new HashMap<>();
    private final Map<String,JSONObject> mfRecords=new java.util.LinkedHashMap<>(),mfMatches=new HashMap<>();
    private final Set<String> mfSearched=new HashSet<>(),mfTried=new HashSet<>();
    private final Set<String> seenUrls=new HashSet<>();
    private final ArrayDeque<Candidate> unclassified=new ArrayDeque<>();
    private final PlaybackCache.Entry cache;
    private List<PlatformCatalog.Media> qishui;
    private boolean matchesStarted, cachedUsed;
    private volatile boolean cancelled;
    private volatile Future<?> active;
    private String error="没有找到符合音质与歌曲版本的可播放音源。";
    private static final LinkedUrlOwners URL_OWNERS=new LinkedUrlOwners();
    /** Source that last produced a playable stream; try it first so a pile of dead mirrors does not slow every track. */
    private static final Map<String,Long> GOOD=new ConcurrentHashMap<>();
    static void noteGood(String source){if(source!=null&&!source.isEmpty())GOOD.put(source,System.currentTimeMillis());}
    private static long goodScore(String source){Long at=GOOD.get(source);return at==null?0:at;}
    /** A qishui track can always be resolved by the app's own signed track_v2; broken third-party plugins should not block it. */
    /** Only reorder inside one quality tier: a remembered 128k source must never jump ahead of a lossless step. */
    static java.util.List<PlaybackOrder.Step> preferGood(java.util.List<PlaybackOrder.Step> planned){
        java.util.List<PlaybackOrder.Step> out=new java.util.ArrayList<>(planned.size());
        int i=0;
        while(i<planned.size()){
            int j=i+1;
            while(j<planned.size()&&planned.get(j).tier==planned.get(i).tier)j++;
            java.util.List<PlaybackOrder.Step> run=new java.util.ArrayList<>(planned.subList(i,j));
            run.sort((a,b)->Long.compare(goodScore(b.source()),goodScore(a.source())));
            out.addAll(run);i=j;
        }
        return out;
    }
    /** Qishui often exposes an MP4 music-video URL that still carries an mp4a audio track; it is playable. */
    static boolean playableMediaUrl(java.net.URI uri){
        return uri!=null&&uri.getScheme()!=null&&(uri.getScheme().equals("https")||uri.getScheme().equals("http"));
    }
    private static final class LinkedUrlOwners extends java.util.LinkedHashMap<String,String>{
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,String> entry){return size()>48;}
        synchronized boolean owns(String url,String id){String owner=get(url);if(owner==null){put(url,id);return true;}return owner.equals(id);}
    }

    static final class Candidate {
        final File file;
        final String url,headers,platform,note,artwork;
        final PlayReporting.Track report;
        final StreamQuality tier;
        final byte[] cek;
        Candidate(File file,String url,String headers,String platform,StreamQuality tier,String note){this(file,url,headers,platform,tier,note,null);}
        Candidate(File file,String url,String headers,String platform,StreamQuality tier,String note,byte[] cek){
            this(file,url,headers,platform,tier,note,cek,null,"");
        }
        private Candidate(File file,String url,String headers,String platform,StreamQuality tier,String note,byte[] cek,PlayReporting.Track report,String artwork){
            this.file=file;this.url=url;this.headers=headers;this.platform=platform;this.tier=tier;this.note=note;this.artwork=artwork;this.cek=cek==null?null:cek.clone();this.report=report;
        }
        Candidate withReport(PlayReporting.Track track){return track==null?this:new Candidate(file,url,headers,platform,tier,note,cek,track,artwork);}
        Candidate withArtwork(String art){String safe=PlatformCatalog.artUrl(art);return safe.isEmpty()?this:new Candidate(file,url,headers,platform,tier,note,cek,report,safe);}
        Candidate decryptedFile(File ready){return new Candidate(ready,null,"",platform,tier,note,null,report,artwork);}
        static Candidate cached(PlaybackCache.Entry e,String note){return new Candidate(e.file,null,"",e.platform,e.tier,note);}
    }
    PlaybackResolver(Context context,Library.Track track,String mode,List<String> groups,String legacy,boolean cross,
            List<JSONObject> lx,List<JSONObject> musicFree,boolean testing){
        this.context=context;this.track=track;this.mode=mode;this.testing=testing;this.fuzzy=context.getSharedPreferences("playback",Context.MODE_PRIVATE).getBoolean("fuzzyMatch",false);
        origin=PlatformBrowse.code(track.kind);sandbox=new SourceSandbox(context);
        Map<String,Map<String,List<String>>> lxTypes=new java.util.LinkedHashMap<>();
        Map<String,String> mfPlatforms=new java.util.LinkedHashMap<>();
        for(JSONObject script:lx){String id=addScript(script);if(!id.isEmpty())lxTypes.put(id,SourcePlugins.lxCapabilities(script));}
        for(JSONObject script:musicFree){String id=addScript(script);if(!id.isEmpty())mfPlatforms.put(id,MusicFreeMatch.platform(script.optJSONObject("view").optString("platform")));}
        java.util.List<PlaybackOrder.Step> rawPlan=PlaybackOrder.plan(mode,origin,cross,groups,legacy,lxTypes,mfPlatforms);
        // LX 的 worker 在一次调用内会自己按音质降档，同一平台不需要每个档位再起一个步骤。
        java.util.List<PlaybackOrder.Step> planned=new java.util.ArrayList<>(rawPlan.size());
        java.util.Set<String> lxPlatforms=new java.util.HashSet<>();
        for(PlaybackOrder.Step row:rawPlan){
            if(PlaybackOrder.LX.equals(row.group)&&!lxPlatforms.add(row.provider))continue;
            planned.add(row);
        }
        StringBuilder plan=new StringBuilder();for(PlaybackOrder.Step row:planned){if(plan.length()>0)plan.append(',');plan.append(row.source()).append(':').append(row.tier.key);}
        Diagnostics.log("play","plan origin="+origin+" mode="+mode+" steps="+planned.size()+" ["+(plan.length()>300?plan.substring(0,300)+"…":plan)+"]");
        steps.addAll(planned);
        for(PlaybackOrder.Step step:steps)if(!PlaybackOrder.MF.equals(step.group))platforms.add(step.provider);
        PlaybackCache.Entry saved=testing?null:PlaybackCache.get(context).entry(track.id);
        cache=saved!=null&&steps.stream().anyMatch(step->step.source().equals(saved.platform))?saved:null;
    }
    org.json.JSONArray choices(){
        java.util.LinkedHashSet<String> out=new java.util.LinkedHashSet<>();
        for(PlaybackOrder.Step step:steps)if(step.offered())out.add(step.choice());
        return new org.json.JSONArray(out);
    }
    boolean prefer(String choice,boolean chosenForCurrentSong){
        if(choice==null||choice.isEmpty())return false;
        java.util.List<PlaybackOrder.Step> normal=new java.util.ArrayList<>(steps),ordered=PlaybackOrder.prefer(normal,choice);
        if(ordered==normal)return false;
        if(!chosenForCurrentSong){
            ordered=new java.util.ArrayList<>();
            for(StreamQuality tier:StreamQuality.tiers(mode)){
                java.util.List<PlaybackOrder.Step> sameTier=new java.util.ArrayList<>();
                for(PlaybackOrder.Step step:normal)if(step.tier==tier)sameTier.add(step);
                ordered.addAll(PlaybackOrder.prefer(sameTier,choice));
            }
        }
        steps.clear();steps.addAll(ordered);return true;
    }
    private String addScript(JSONObject record){
        try{
            String id=record.getJSONObject("view").getString("id");
            permissions.put(id,SourcePlugins.playbackHosts(record));scripts.put(id,record);return id;
        }catch(Exception e){Diagnostics.log("play","跳过无法读取的音源配置。");return "";}
    }
    void cancel(){
        cancelled=true;Future<?> pending=active;if(pending!=null)pending.cancel(true);
        for(Future<?> task:matches.values())task.cancel(true);
        sandbox.cancel(SourceSandbox.PLAY);
    }
    void next(Consumer<Candidate> done){if(!cancelled)active=RESOLVE.submit(()->advance(done));}
    String error(){return error;}
    private void advance(Consumer<Candidate> done){
        for(PlaybackOrder.Step step;!cancelled&&(step=steps.pollFirst())!=null;){
            if(!cachedUsed&&cache!=null&&cache.file.isFile()&&cache.matches(step.tier,step.source())){
                cachedUsed=true;deliver(done,Candidate.cached(cache,""));return;
            }
            Candidate seen=deferred.remove(step.key(step.tier));
            if(seen!=null&&emitIfNew(done,seen))return;
            if(PlaybackOrder.MF.equals(step.group)){
                if(runMusicFree(step,done))return;continue;
            }
            if(PlaybackOrder.LX.equals(step.group)&&step.type.isEmpty())continue;
            if(PlaybackOrder.LX.equals(step.group)){
                if("script".equals(track.kind)&&!lxProvider.isEmpty()&&!lxProvider.equals(step.provider))continue;
                if(!"script".equals(track.kind)&&!origin.isEmpty()&&!origin.equals(step.provider))continue;
            }
            TrackMatcher.Match song=match(step.provider);
            if(cancelled||song==null)continue;
            if(PlaybackOrder.LX.equals(step.group)){
                if(runScript(step,song,done))return;
            }else try{
                Candidate choice=nativeMedia(step,song);
                if(offer(step,choice,done))return;
            }catch(Exception e){
                error=Library.label(PublicHttps.message(e,"原平台暂未提供可播版本。"),error,160);
            }
        }
        if(cancelled)return;
        while(!unclassified.isEmpty())if(emitIfNew(done,unclassified.removeFirst()))return;
        if(!cachedUsed&&cache!=null&&cache.file.isFile()&&cache.tier.withinPreference(mode)){
            cachedUsed=true;deliver(done,Candidate.cached(cache,"未取得在线播放地址，正在播放本地缓存。"));return;
        }
        deliver(done,null);
    }
    private void deliver(Consumer<Candidate> done,Candidate value){if(!cancelled)done.accept(value);}
    private final java.util.Map<String,TrackMatcher.Match> lxItems=new java.util.LinkedHashMap<>();
    private String lxProvider="";
    void lxItem(org.json.JSONObject raw){
        if(raw==null)return;String provider=PlatformBrowse.code(raw.optString("source"));if(provider.isEmpty())provider=PlatformBrowse.code(raw.optString("platform"));if(provider.isEmpty())return;
        String id=Library.label(raw.optString("id",raw.optString("songmid",raw.optString("hash",raw.optString("musicrid")))),"",240);if(id.isEmpty())return;
        String title=Library.label(raw.optString("title",raw.optString("name")),"JS 音源曲目",160),artist=TrackCredits.names(raw,"artists","ar","artist","singers","singer");
        int seconds=(int)Math.min(86400,Math.max(0,raw.optDouble("duration",0)));
        lxItems.put(provider,new TrackMatcher.Match(id,raw.optString("mediaMid",raw.optString("media_mid")),title,artist,seconds));lxProvider=provider;
    }
    private TrackMatcher.Match match(String key){
        TrackMatcher.Match preset=lxItems.get(key);if(preset!=null)return preset;
        if(key.equals(origin))return PlatformCatalog.trackId(track.kind,track.source)?TrackMatcher.own(track):null;
        if(TrackMatcher.knownOnly(key)){
            if(!knownMatches.containsKey(key)){
                String kind=PlatformBrowse.kind(key);
                knownMatches.put(key,TrackMatcher.known(kind,track,SourcePlugins.get(context).knownTracks(kind)));
            }
            return knownMatches.get(key);
        }
        if(!matchesStarted){
            matchesStarted=true;
            for(String provider:platforms)if(!cancelled&&!provider.equals(origin)&&TrackMatcher.supported(provider))
                matches.put(provider,MATCH.submit(()->TrackMatcher.find(provider,track)));
        }
        Future<TrackMatcher.Match> future=matches.get(key);
        if(future==null)return null;
        try{return future.get(4,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){future.cancel(true);return null;}
    }
    /** 试听片段一律不播：用户关掉官方源就是为了走完整音源，不能再偷偷放试听。 */
    static boolean usableMedia(PlatformCatalog.Media media){
        return media!=null&&(media.note==null||media.note.isEmpty());
    }
    private Candidate nativeMedia(PlaybackOrder.Step step,TrackMatcher.Match song)throws Exception{
        String p=step.provider,kind=PlatformBrowse.kind(p);
        Library.Track item=p.equals(origin)?track:Library.networkTrack(kind,song.id,song.title,song.artist,song.seconds*1000);
        if(!sessions.containsKey(p))sessions.put(p,PlatformAccounts.availableSession(context,kind));
        PlatformCatalog.Media media;
        if("qs".equals(p)){
            if(qishui==null){
                qishui=new ArrayList<>();
                if(QishuiPlayback.configured(context))try{qishui.addAll(QishuiPlayback.choices(context,item,sessions.get(p)));}
                catch(Exception e){Diagnostics.log("qishui-play",PublicHttps.message(e,"官方取流失败，保留音源回退。"));}
            }
            media=null;
            for(PlatformCatalog.Media row:qishui)if(usableMedia(row)&&row.tier==step.tier){media=row;break;}
            if(media==null&&step.tier==StreamQuality.LOW)for(PlatformCatalog.Media row:qishui)if(usableMedia(row)&&row.tier==StreamQuality.UNKNOWN){media=row;break;}
        }else media=PlatformCatalog.mediaForTier(item,sessions.get(p),step.tier);
        if(media==null)return null;
        Candidate picked=new Candidate(null,media.url,media.headers,step.source(),media.tier,media.note).withArtwork(song.artwork);
        return !testing&&usableMedia(media)?picked.withReport(PlayReporting.Track.resolved(track,item.kind,item.source,item.duration,false)):picked;
    }
    void pluginItem(String plugin,JSONObject item){mfMatches.put(plugin,item);}
    static JSONObject preferredScriptMatch(Library.Track original,String provider,org.json.JSONArray rows,boolean fuzzy){
        if("qs".equals(provider)&&PlatformCatalog.QS.equals(original.kind)&&PlatformCatalog.songId(original.source)&&rows!=null){
            org.json.JSONArray exact=new org.json.JSONArray();
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);
                if(row!=null&&original.source.equals(row.optString("id")))exact.put(row);
            }
            JSONObject verified=MusicFreeMatch.best(original.title,original.artist,original.duration/1000,exact,fuzzy);
            if(verified!=null)return verified;
        }
        return MusicFreeMatch.best(original.title,original.artist,original.duration/1000,rows,fuzzy);
    }
    static String providerArtwork(JSONObject... rows){
        for(JSONObject row:rows)if(row!=null)for(String key:new String[]{"artwork","cover","coverUrl","albumCover","picUrl"}){
            String safe=PlatformCatalog.artUrl(row.optString(key));if(!safe.isEmpty())return safe;
        }
        return "";
    }
    private boolean runMusicFree(PlaybackOrder.Step step,Consumer<Candidate> done){
        try{
            JSONObject record=scripts.get(step.plugin),matched=mfMatches.get(step.plugin);
            if(matched==null&&mfSearched.contains(step.plugin))return false;
            boolean search=matched==null;
            if(!search&&!mfTried.add(step.plugin+":"+step.type))return false;
            JSONObject args=search?new JSONObject().put("query",Library.label(fuzzy?track.title:track.title+" "+track.artist,"",100)):new JSONObject().put("item",matched).put("quality",step.type);
            JSONObject job=SourcePlugins.get(context).musicFreeJob(step.plugin,record,search?"search":"play",args);
            if(cancelled)return false;
            sandbox.run(SourceSandbox.PLAY,job,permissions.get(step.plugin),result->{
                if(cancelled||result.optBoolean("cancelled"))return;
                active=RESOLVE.submit(()->{
                    if(cancelled)return;
                    JSONObject value=result.optJSONObject("value");
                    if(search){
                        mfSearched.add(step.plugin);
                        int rows=value==null||value.optJSONArray("rows")==null?0:value.optJSONArray("rows").length();
                        JSONObject hit=preferredScriptMatch(track,step.provider,value==null?null:value.optJSONArray("rows"),fuzzy);
                        Diagnostics.log("mf","search plugin="+step.plugin+" rows="+rows+" hit="+(hit==null?"none":"matched"));
                        if(hit!=null){mfMatches.put(step.plugin,hit);steps.addFirst(step);}
                    }else{
                        Candidate choice=inspectResult(step.source(),value,track.id);
                        if(choice!=null&&!testing)choice=choice.withReport(PlayReporting.Track.resolved(track,PlatformBrowse.kind(step.provider),
                            matched.optString("id"),PlayReporting.Track.scriptDuration(matched.optDouble("duration",0)),true)).withArtwork(providerArtwork(value,matched));
                        Diagnostics.log("mf","play plugin="+step.plugin+" tier="+step.tier.key+" "+(choice==null?"no-url":"ok"));
                        if(choice!=null&&offer(step,choice,done))return;
                    }
                    if(value==null)error=Library.label(result.optString("error"),error,180);
                    advance(done);
                });
            });return true;
        }catch(Exception e){error=Library.label(PublicHttps.message(e,"MusicFree 取流失败。"),error,180);return false;}
    }
    private boolean raceLx(PlaybackOrder.Step first,Consumer<Candidate> done){
        try{
            java.util.List<PlaybackOrder.Step> group=new java.util.ArrayList<>();group.add(first);
            while(!steps.isEmpty()){PlaybackOrder.Step next=steps.peekFirst();if(!PlaybackOrder.LX.equals(next.group)||!next.plugin.equals(first.plugin))break;group.add(steps.pollFirst());}
            JSONArray providers=new JSONArray();Map<String,PlaybackOrder.Step> byProvider=new java.util.LinkedHashMap<>();
            for(PlaybackOrder.Step step:group){TrackMatcher.Match song=match(step.provider);if(song==null)continue;JSONObject item=lxItem(step,song);providers.put(new JSONObject().put("provider",step.provider).put("quality",step.type).put("exact",false).put("item",item));byProvider.put(step.provider,step);}
            if(providers.length()==0){advance(done);return true;}
            JSONObject job=new JSONObject().put("code",scripts.get(first.plugin).getString("code")).put("mode","lx").put("op","play").put("args",new JSONObject().put("providers",providers));
            sandbox.run(SourceSandbox.PLAY,job,permissions.get(first.plugin),result->{
                if(cancelled||result.optBoolean("cancelled"))return;
                active=RESOLVE.submit(()->{
                    if(cancelled)return;JSONObject value=result.optJSONObject("value");String provider=value==null?"":value.optString("provider");PlaybackOrder.Step step=byProvider.get(provider);
                    Candidate choice=value==null?null:inspectResult(step==null?first.source():step.source(),value,testing?null:track.id);
                    if(choice!=null&&!testing)choice=choice.withReport(PlayReporting.Track.resolved(track,PlatformBrowse.kind(provider),provider,0,true));
                    if(choice==null)error=Library.label(result.optString("error"),error,180);
                    Diagnostics.log("lx-race","providers="+byProvider.keySet()+" "+(choice==null?"fail:"+result.optString("error"):"ok:"+provider));
                    if(step==null||!offer(step,choice,done))advance(done);
                });
            });return true;
        }catch(Exception failure){return false;}
    }
    private JSONObject lxItem(PlaybackOrder.Step step,TrackMatcher.Match song)throws Exception{
        long seconds=song.seconds>0?song.seconds:track.duration/1000;String interval=String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
        return new JSONObject().put("id",song.id).put("musicId",song.id).put("songmid",song.id).put("hash",song.id).put("albumAudioId",song.id)
            .put("name",song.title).put("title",song.title).put("singer",song.artist).put("artist",song.artist).put("duration",seconds)
            .put("interval",interval).put("source",step.provider).put("musicrid",song.id).put("mediaMid",song.mediaMid)
            .put("albumName","").put("album","").put("albumId","");
    }
    private boolean runScript(PlaybackOrder.Step step,TrackMatcher.Match song,Consumer<Candidate> done){
        try{
            String platform=step.provider,id=song.id;
            long seconds=song.seconds>0?song.seconds:track.duration/1000;
            String interval=String.format(java.util.Locale.ROOT,"%02d:%02d",seconds/60,seconds%60);
            JSONObject item=new JSONObject().put("id",id).put("musicId",id).put("songmid",id).put("hash",id).put("albumAudioId",id)
                .put("name",song.title).put("title",song.title).put("singer",song.artist).put("artist",song.artist).put("duration",seconds)
                .put("interval",interval).put("source",platform).put("musicrid",id).put("mediaMid",song.mediaMid)
                .put("albumName","").put("album","").put("albumId","")
                .put("meta",new JSONObject().put("qq",new JSONObject().put("mid",id).put("songid",id)).put("qs",new JSONObject().put("id",id)));
            if("mg".equals(platform))item.put("copyrightId",id);
            JSONObject args=new JSONObject().put("provider",platform).put("item",item).put("quality",step.type).put("exact",testing);
            JSONObject job=new JSONObject().put("code",scripts.get(step.plugin).getString("code")).put("mode","lx").put("op","play").put("args",args);
            if(cancelled)return false;
            sandbox.run(SourceSandbox.PLAY,job,permissions.get(step.plugin),result->{
                if(cancelled||result.optBoolean("cancelled"))return;
                active=RESOLVE.submit(()->{
                    if(cancelled)return;
                    Candidate choice=inspectResult(step.source(),result.optJSONObject("value"),testing?null:track.id);
                    if(choice!=null&&!testing)choice=choice.withReport(PlayReporting.Track.resolved(track,PlatformBrowse.kind(platform),id,song.seconds*1000,true)).withArtwork(song.artwork).withArtwork(providerArtwork(result.optJSONObject("value")));
                    if(choice==null)error=Library.label(result.optString("error"),error,180);
                    JSONObject raw=result.optJSONObject("value");
                    Diagnostics.log("lx-play","plugin="+step.plugin+" provider="+step.provider+" type="+(raw==null?"":raw.optString("type"))+" tier="+(choice==null?"null":choice.tier.name())+" "+(choice==null?"fail:"+result.optString("error"):"ok"));
                    if(!offer(step,choice,done))advance(done);
                });
            });
            return true;
        }catch(Exception e){return false;}
    }
    /** MusicFree/LX 插件常把结果包成 {code,msg,data:{url,headers}}；只读顶层 url 会把成功当失败。 */
    static JSONObject unwrapMedia(JSONObject value){
        if(value==null)return null;
        if(!value.optString("url").isEmpty())return value;
        JSONObject data=value.optJSONObject("data");
        if(data==null){
            String raw=value.optString("data","");
            if(raw.startsWith("{"))try{data=new JSONObject(raw);}catch(Exception ignored){}
        }
        if(data!=null){
            JSONObject inner=data.optJSONObject("data");
            if(!data.optString("url").isEmpty())return data;
            if(inner!=null&&!inner.optString("url").isEmpty())return inner;
        }
        return value;
    }
    static Candidate inspectResult(String platform,JSONObject value,String trackId){
        if(value==null)return null;
        JSONObject outer=value;
        value=unwrapMedia(value);
        try{
            java.net.URI uri=PublicHttps.media(value.optString("url"),null);
            if(!playableMediaUrl(uri))return null;
            String url=uri.toASCIIString();
            if(uri.getHost().matches("\\d{1,3}(?:\\.\\d{1,3}){3}")&&uri.getPath().matches(".*/\\d{4}-\\d{2}-\\d{2}[_-]\\d+[^/]*\\.(?:mp3|m4a|flac|aac)$"))return null;
            if(trackId!=null&&!URL_OWNERS.owns(url,trackId))return null;
            Map<String,String> headers=new HashMap<>();JSONObject sent=value.optJSONObject("headers");
            if(sent==null&&outer!=null)sent=outer.optJSONObject("headers");
            if(sent!=null)for(java.util.Iterator<String> names=sent.keys();names.hasNext();){
                String key=names.next(),name=key.toLowerCase(java.util.Locale.ROOT),h=sent.optString(key);
                if(name.matches("user-agent|referer|origin")&&!h.isEmpty()&&h.length()<=512&&h.indexOf('\r')<0&&h.indexOf('\n')<0)headers.put(name,h);
            }
            String rawKey=value.optString("cek","");byte[] cek=rawKey.isEmpty()?null:QishuiAudio.cek(rawKey);
            StreamQuality tier=scriptTier(value.optString("type",""));
            if(Qmc2.looksEncryptedUrl(url)){
                if(Qmc2.ekeyFor(url)==null)return null;
                if(tier==StreamQuality.UNKNOWN&&trackId==null){
                    PublicHttps.Data prefix=PublicHttps.mediaPrefix(url,headers,0,8192);
                    if(prefix.bytes.length<512||String.valueOf(prefix.type).startsWith("text/"))return null;
                }
            }else if(tier==StreamQuality.UNKNOWN){
                PublicHttps.Data prefix=PublicHttps.mediaPrefix(url,headers,0,8192);
                if(prefix.bytes.length<128)return null;
                int at=StreamQuality.audioOffset(prefix.bytes);
                if(at>prefix.bytes.length-1300&&at<=2*1024*1024){prefix=PublicHttps.mediaPrefix(url,headers,at,4096);at=0;}
                tier=StreamQuality.inspect(prefix.bytes,at);
                String probeType=String.valueOf(prefix.type).toLowerCase(java.util.Locale.ROOT);
                if(tier==StreamQuality.UNKNOWN&&!probeType.startsWith("audio/")&&!probeType.startsWith("video/"))return null;
            }
            return new Candidate(null,url,new JSONObject(headers).toString(),platform,tier,"",cek);
        }catch(Exception e){return null;}
    }
    private static StreamQuality scriptTier(String type){
        String value=type==null?"":type.trim().toLowerCase(java.util.Locale.ROOT);
        if(value.contains("flac")||value.contains("hires")||value.contains("24bit")||"sq".equals(value)||"lossless".equals(value)||"master".equals(value))return StreamQuality.FLAC;
        if(value.startsWith("320")||"high".equals(value))return StreamQuality.HIGH;
        if(value.startsWith("256"))return StreamQuality.AAC256;
        if(value.startsWith("192"))return StreamQuality.MEDIUM;
        if(value.startsWith("128")||"standard".equals(value))return StreamQuality.STANDARD;
        if(value.startsWith("64")||value.startsWith("96")||"low".equals(value))return StreamQuality.LOW;
        return StreamQuality.UNKNOWN;
    }
    private static boolean scriptStep(PlaybackOrder.Step step){String s=step.source();return s.startsWith("lx:")||s.startsWith("mf:");}
    private boolean offer(PlaybackOrder.Step step,Candidate value,Consumer<Candidate> done){
        if(value==null||cancelled||seenUrls.contains(value.url))return false;
        if(testing)return emitIfNew(done,value);
        // 脚本音源一次调用内部已经按音质降档；它拿到的最高可播档就是实际可用的，不能再按目标档拒绝。
        if(!value.tier.withinPreference(mode)&&!scriptStep(step))return false;
        if(scriptStep(step)&&(value.tier==StreamQuality.LOW||value.tier==StreamQuality.UNKNOWN))return false;
        if(!value.note.isEmpty()||value.tier==StreamQuality.UNKNOWN){unclassified.addLast(value);return false;}
        if(value.tier==step.tier)return emitIfNew(done,value);
        if(value.tier.ordinal()>step.tier.ordinal()){
            if(steps.stream().anyMatch(next->next.key(next.tier).equals(step.key(value.tier))))deferred.putIfAbsent(step.key(value.tier),value);
            else unclassified.addLast(value);
        }
        return false;
    }
    private boolean emitIfNew(Consumer<Candidate> done,Candidate value){
        if(cancelled||!seenUrls.add(value.url))return false;
        noteGood(value.platform);
        deliver(done,value);return true;
    }
}
