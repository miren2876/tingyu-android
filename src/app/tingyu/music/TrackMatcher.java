package app.tingyu.music;

import java.text.Normalizer;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public catalog matching only: each returned ID belongs to the catalog that supplied it. */
final class TrackMatcher {
    private static final long TTL=15*60*1000L;
    private static final LinkedHashMap<String,Match> hits=new LinkedHashMap<String,Match>(64,.75f,true){
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,Match> item){return size()>128;}
    };
    private static final Pattern VERSION=Pattern.compile("(?:\\b(live|cover|remix|instrumental|karaoke|acoustic|demo|dj)\\b|现场|演唱会|翻唱|混音|伴奏|纯音乐|原声版|片段|试唱|重制)",Pattern.CASE_INSENSITIVE);
    private static final Pattern ANNOTATION=Pattern.compile("[（(\\[【]([^）)\\]】]{1,72})[）)\\]】]|\\s+-\\s+(.{1,72})$");
    private TrackMatcher(){}
    static final class Match {
        final String id,mediaMid,title,artist;
        final int seconds; final long stored;
        Match(String id,String mediaMid,String title,String artist,int seconds){
            this.id=id;this.mediaMid=mediaMid;this.title=title;this.artist=artist;this.seconds=seconds;stored=System.currentTimeMillis();
        }
    }
    static boolean supported(String platform){return "kg".equals(platform)||"kw".equals(platform)||"tx".equals(platform)||"wy".equals(platform);}
    static Match own(Library.Track track){return new Match(track.source,track.source,track.title,track.artist,track.duration/1000);}
    static boolean knownOnly(String platform){return "mg".equals(platform)||"qs".equals(platform);}
    /** Providers with no confirmed anonymous search use real catalog IDs, never IDs from another platform. */
    static Match known(String kind,Library.Track target,Iterable<Library.Track> rows){
        if(target.duration<=0)return null;
        Library.Track best=null;int highest=-1;boolean ambiguous=false;
        Set<String> artist=performers(target.artist);
        for(Library.Track row:rows){
            if(!kind.equals(row.kind)||!PlatformCatalog.trackId(kind,row.source)||row.duration<=0||Math.abs((long)row.duration-target.duration)>6000||!artist.equals(performers(row.artist)))continue;
            int rank=score(target.title,target.artist,target.duration/1000,row.title,row.artist,row.duration/1000);
            if(rank<0)continue;
            if(rank>highest){best=row;highest=rank;ambiguous=false;}
            else if(rank==highest&&!row.source.equals(best.source))ambiguous=true;
        }
        return best==null||ambiguous?null:own(best);
    }
    static Match find(String platform,Library.Track track){
        String key=platform+":"+track.id;
        synchronized(hits){Match match=hits.get(key);if(match!=null&&System.currentTimeMillis()-match.stored<TTL)return match;}
        if(Thread.currentThread().isInterrupted())return null;
        try{
            Match match=read(platform,track);
            if(match!=null)synchronized(hits){hits.put(key,match);}
            return match;
        }catch(Exception e){
            Diagnostics.log("match",platform+" 查询暂不可用（"+e.getClass().getSimpleName()+"）");return null;
        }
    }
    private static Match read(String platform,Library.Track track)throws Exception{
        String title=track.title,artist=track.artist;
        if(performers(artist).isEmpty())return null;
        String query=Library.label(title+" "+artist,"",100);
        PlatformBrowse.Page page=PlatformBrowse.songPage(platform,query,1,15);
        Match best=null;int highest=-1;
        for(PlatformBrowse.Hit hit:page.hits){
            Library.Track row=hit.track;int seconds=row.duration/1000;
            int rank=score(title,artist,track.duration/1000,row.title,row.artist,seconds);
            if(rank>highest){highest=rank;best=new Match(row.source,hit.mediaMid,row.title,row.artist,seconds);}
        }
        return best;
    }
    static int score(String title,String artist,int seconds,String candidate,String credited,int candidateSeconds){
        String a=titleBase(title), b=titleBase(candidate);
        if(a.isEmpty()||!a.equals(b)||!versions(title).equals(versions(candidate)))return -1;
        Set<String> wanted=performers(artist), seen=performers(credited);
        if(wanted.isEmpty()||seen.isEmpty()||(!wanted.containsAll(seen)&&!seen.containsAll(wanted)))return -1;
        int diff=seconds>0&&candidateSeconds>0?Math.abs(seconds-candidateSeconds):0;
        if(diff>Math.max(8,seconds/14))return -1;
        return 100+(fold(title).equals(fold(candidate))?20:0)+(wanted.equals(seen)?12:0)+(seconds>0&&candidateSeconds>0?12-Math.min(diff,12):0);
    }
    private static String clean(String value){return Normalizer.normalize(value==null?"":value.replace("&nbsp;"," ").replace("&amp;","&"),Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();}
    private static String fold(String value){return clean(value).replaceAll("[^\\p{L}\\p{N}]","");}
    private static String titleBase(String value){return fold(ANNOTATION.matcher(clean(value)).replaceAll(" "));}
    private static Set<String> performers(String artist){
        Set<String> out=new LinkedHashSet<>();
        for(String name:clean(artist).split("\\s*(?:/|、|,|&|;|\\bfeat\\.?\\s+|\\bft\\.?\\s+)\\s*")){
            String v=fold(name);if(!v.isEmpty()&&!v.matches("未知歌手|未知|unknown|variousartists"))out.add(v);
        }
        return out;
    }
    private static Set<String> versions(String title){
        Set<String> out=new LinkedHashSet<>();String value=clean(title);
        Matcher annotation=ANNOTATION.matcher(value);
        while(annotation.find()){
            String part=annotation.group(1)==null?annotation.group(2):annotation.group(1);
            Matcher tags=VERSION.matcher(part);
            while(tags.find()){
                String tag=tags.group().toLowerCase(Locale.ROOT);
                if(tag.matches("现场|演唱会"))tag="live";
                else if(tag.equals("翻唱"))tag="cover";
                else if(tag.matches("伴奏|纯音乐"))tag="instrumental";
                else if(tag.equals("混音"))tag="remix";
                out.add(tag);
                // Named concerts/remixes are different recordings, even with the same performer and duration.
                String extra=fold(VERSION.matcher(part).replaceAll(""));
                if(!extra.isEmpty()&&!extra.matches("版|version|ver"))out.add(extra);
            }
        }
        return out;
    }
}
