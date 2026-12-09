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
    private final boolean testing;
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
    private final Set<String> mfSearched=new HashSet<>();
    private final Set<String> seenUrls=new HashSet<>();
    private final ArrayDeque<Candidate> unclassified=new ArrayDeque<>();
    private final PlaybackCache.Entry cache;
    private List<PlatformCatalog.Media> qishui;
    private boolean matchesStarted, cachedUsed;
    private volatile boolean cancelled;
    private volatile Future<?> active;
    private String error="没有找到符合音质与歌曲版本的可播放音源。";
    private static final LinkedUrlOwners URL_OWNERS=new LinkedUrlOwners();
    private static final class LinkedUrlOwners extends java.util.LinkedHashMap<String,String>{
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,String> entry){return size()>48;}
        synchronized boolean owns(String url,String id){String owner=get(url);if(owner==null){put(url,id);return true;}return owner.equals(id);}
    }

    static final class Candidate {
        final File file;
        final String url,headers,platform,note;
        final StreamQuality tier;
        Candidate(File file,String url,String headers,String platform,StreamQuality tier,String note){
            this.file=file;this.url=url;this.headers=headers;this.platform=platform;this.tier=tier;this.note=note;
        }
        static Candidate cached(PlaybackCache.Entry e,String note){return new Candidate(e.file,null,"",e.platform,e.tier,note);}
    }
    PlaybackResolver(Context context,Library.Track track,String mode,List<String> groups,String legacy,boolean cross,
            List<JSONObject> lx,List<JSONObject> musicFree,boolean testing){
        this.context=context;this.track=track;this.mode=mode;this.testing=testing;
        origin=PlatformBrowse.code(track.kind);sandbox=new SourceSandbox(context);
        Map<String,Map<String,List<String>>> lxTypes=new java.util.LinkedHashMap<>();
        Map<String,String> mfPlatforms=new java.util.LinkedHashMap<>();
        for(JSONObject script:lx){String id=addScript(script);if(!id.isEmpty())lxTypes.put(id,SourcePlugins.lxCapabilities(script));}
        for(JSONObject script:musicFree){String id=addScript(script);if(!id.isEmpty())mfPlatforms.put(id,MusicFreeMatch.platform(script.optJSONObject("view").optString("platform")));}
        steps.addAll(PlaybackOrder.plan(mode,origin,cross,groups,legacy,lxTypes,mfPlatforms));
        for(PlaybackOrder.Step step:steps)if(!PlaybackOrder.MF.equals(step.group))platforms.add(step.provider);
        PlaybackCache.Entry saved=testing?null:PlaybackCache.get(context).entry(track.id);
        cache=saved!=null&&steps.stream().anyMatch(step->step.source().equals(saved.platform))?saved:null;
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
    private TrackMatcher.Match match(String key){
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
        try{return future.get(7,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception e){future.cancel(true);return null;}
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
                if(qishui.isEmpty())qishui.addAll(PlatformCatalog.qishuiChoices(item,sessions.get(p)));
            }
            media=null;
            for(PlatformCatalog.Media row:qishui)if(row.tier==step.tier){media=row;break;}
            if(media==null&&step.tier==StreamQuality.LOW)for(PlatformCatalog.Media row:qishui)if(row.tier==StreamQuality.UNKNOWN){media=row;break;}
        }else media=PlatformCatalog.mediaForTier(item,sessions.get(p),step.tier);
        return media==null?null:new Candidate(null,media.url,media.headers,step.source(),media.tier,media.note);
    }
    private boolean runMusicFree(PlaybackOrder.Step step,Consumer<Candidate> done){
        try{
            JSONObject record=scripts.get(step.plugin),matched=mfMatches.get(step.plugin);
            if(matched==null&&mfSearched.contains(step.plugin))return false;
            boolean search=matched==null;
            JSONObject args=search?new JSONObject().put("query",Library.label(track.title+" "+track.artist,"",100)):new JSONObject().put("item",matched).put("quality",step.type);
            JSONObject job=new JSONObject().put("code",record.getString("code")).put("mode","musicfree").put("op",search?"search":"play").put("args",args);
            if(cancelled)return false;
            sandbox.run(SourceSandbox.PLAY,job,permissions.get(step.plugin),result->{
                if(cancelled||result.optBoolean("cancelled"))return;
                active=RESOLVE.submit(()->{
                    if(cancelled)return;
                    JSONObject value=result.optJSONObject("value");
                    if(search){
                        mfSearched.add(step.plugin);
                        JSONObject hit=MusicFreeMatch.best(track.title,track.artist,track.duration/1000,value==null?null:value.optJSONArray("rows"));
                        if(hit!=null){mfMatches.put(step.plugin,hit);steps.addFirst(step);}
                    }else{
                        Candidate choice=inspectResult(step.source(),value,track.id);
                        if(choice!=null&&offer(step,choice,done))return;
                    }
                    if(value==null)error=Library.label(result.optString("error"),error,180);
                    advance(done);
                });
            });return true;
        }catch(Exception e){error=Library.label(PublicHttps.message(e,"MusicFree 取流失败。"),error,180);return false;}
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
            JSONObject args=new JSONObject().put("provider",platform).put("item",item).put("quality",step.type).put("exact",true);
            JSONObject job=new JSONObject().put("code",scripts.get(step.plugin).getString("code")).put("mode","lx").put("op","play").put("args",args);
            if(cancelled)return false;
            sandbox.run(SourceSandbox.PLAY,job,permissions.get(step.plugin),result->{
                if(cancelled||result.optBoolean("cancelled"))return;
                active=RESOLVE.submit(()->{
                    if(cancelled)return;
                    Candidate choice=inspectResult(step.source(),result.optJSONObject("value"),testing?null:track.id);
                    if(choice==null)error=Library.label(result.optString("error"),error,180);
                    if(!offer(step,choice,done))advance(done);
                });
            });
            return true;
        }catch(Exception e){return false;}
    }
    static Candidate inspectResult(String platform,JSONObject value,String trackId){
        if(value==null)return null;
        try{
            java.net.URI uri=PublicHttps.media(value.optString("url"),null);
            String url=uri.toASCIIString();
            if(uri.getHost().matches("\\d{1,3}(?:\\.\\d{1,3}){3}")&&uri.getPath().matches(".*/\\d{4}-\\d{2}-\\d{2}[_-]\\d+[^/]*\\.(?:mp3|m4a|flac|aac)$"))return null;
            if(trackId!=null&&!URL_OWNERS.owns(url,trackId))return null;
            Map<String,String> headers=new HashMap<>();JSONObject sent=value.optJSONObject("headers");
            if(sent!=null)for(String name:new String[]{"user-agent","referer","origin"}){
                String h=sent.optString(name);if(!h.isEmpty()&&h.length()<=512&&h.indexOf('\r')<0&&h.indexOf('\n')<0)headers.put(name,h);
            }
            StreamQuality tier=StreamQuality.UNKNOWN;
            if(Qmc2.looksEncryptedUrl(url)){
                if(Qmc2.ekeyFor(url)==null)return null;
                if(trackId==null){
                    PublicHttps.Data prefix=PublicHttps.mediaPrefix(url,headers,0,8192);
                    if(prefix.bytes.length<512||String.valueOf(prefix.type).startsWith("text/"))return null;
                }
            }else{
                PublicHttps.Data prefix=PublicHttps.mediaPrefix(url,headers,0,8192);
                if(prefix.bytes.length<128)return null;
                int at=StreamQuality.audioOffset(prefix.bytes);
                if(at>prefix.bytes.length-1300&&at<=2*1024*1024){prefix=PublicHttps.mediaPrefix(url,headers,at,4096);at=0;}
                tier=StreamQuality.inspect(prefix.bytes,at);
                if(tier==StreamQuality.UNKNOWN&&!String.valueOf(prefix.type).toLowerCase(java.util.Locale.ROOT).startsWith("audio/"))return null;
            }
            return new Candidate(null,url,new JSONObject(headers).toString(),platform,tier,"");
        }catch(Exception e){return null;}
    }
    private boolean offer(PlaybackOrder.Step step,Candidate value,Consumer<Candidate> done){
        if(value==null||cancelled||seenUrls.contains(value.url))return false;
        if(testing)return emitIfNew(done,value);
        if(!value.tier.withinPreference(mode))return false;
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
        deliver(done,value);return true;
    }
}
