package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Parse and preview without saving or opening any M3U entry. */
final class PlaylistImporter {
    private static final Pattern SCHEME=Pattern.compile("^[a-z][a-z0-9+.-]*://",Pattern.CASE_INSENSITIVE);
    private PlaylistImporter() {}
    static final class Choice {
        final String id,title,artist;
        final Library.Track reference;
        Choice(String id,String title,String artist){this.id=id;this.title=title;this.artist=artist;reference=null;}
        Choice(Library.Track track){id=track.id;title=track.title;artist=track.artist;reference=track;}
    }
    static final class Draft {
        final String title,note;
        final List<Choice> choices;
        final int skipped;
        Draft(String title,String note,List<Choice> choices,int skipped){this.title=title;this.note=note;this.choices=choices;this.skipped=skipped;}
    }
    static final class Result {
        final String key;
        final int added;
        Result(String key,int added){this.key=key;this.added=added;}
    }

    static Draft fromPublic(AudiusCatalog.Result result){
        List<Choice> rows=new ArrayList<>();
        for(Library.Track track:result.tracks)if(PlatformCatalog.isReference(track)||"audius".equals(track.kind))rows.add(new Choice(track));
        String note=!rows.isEmpty()&&PlatformCatalog.KG.equals(rows.get(0).reference.kind)?"仅含酷狗官网公开预览的曲目，可能不是完整歌单。":"";
        return new Draft(result.title,note,rows,result.skipped+result.tracks.size()-rows.size());
    }

    static boolean playbackSavable(Library.Track track){return track!=null&&(QueueStore.catalogReference(track)||track.kind.matches("file|media|url|demo"));}
    static Draft fromTracks(String title,List<Library.Track> tracks){
        List<Choice> rows=new ArrayList<>();
        for(Library.Track track:tracks)if(!"script".equals(track.kind))rows.add(PlatformCatalog.isReference(track)||"audius".equals(track.kind)
            ?new Choice(track):new Choice(track.id,track.title,track.artist));
        return new Draft(title,"",rows,tracks.size()-rows.size());
    }

    static Draft fromM3u(String raw,JSONArray catalog) throws IOException {
        String[] lines=(raw.startsWith("\uFEFF")?raw.substring(1):raw).split("\\r\\n|\\r|\\n");
        for(String line:lines)if(line.trim().toUpperCase(Locale.ROOT).startsWith("#EXT-X-"))throw new IOException("这是 HLS 串流清单，不是可导入的 M3U 歌单。");
        Map<String,List<Choice>> local=new HashMap<>();
        for(int i=0;i<catalog.length();i++){
            JSONObject row=catalog.optJSONObject(i);if(row==null||"demo".equals(row.optString("kind")))continue;
            String id=row.optString("id"),name=row.optString("title");
            if(id.matches("[a-z0-9-]{1,48}"))local.computeIfAbsent(PlaylistOrder.fold(name),ignored->new ArrayList<>())
                .add(new Choice(id,name,row.optString("artist")));
        }
        String title="导入歌单",metadata="";
        List<Choice> picks=new ArrayList<>();Set<String> seen=new HashSet<>();int skipped=0;
        for(String rawLine:lines){
            String line=rawLine.trim();
            if(line.regionMatches(true,0,"#PLAYLIST:",0,10)){title=Library.label(line.substring(10),title,32);continue;}
            if(line.regionMatches(true,0,"#EXTINF:",0,8)){
                int comma=line.indexOf(',');metadata=comma<0?"":Library.label(line.substring(comma+1),"",160);continue;
            }
            if(line.isEmpty()||line.startsWith("#"))continue;
            String caption=metadata;metadata="";
            if(picks.size()>=Library.TRACK_LIMIT){skipped++;continue;}
            String filename=filename(line);
            int divider=caption.indexOf(" - ");
            String artist=divider<0?"":Library.label(caption.substring(0,divider),"",160);
            String song=Library.label(divider<0?caption:caption.substring(divider+3),Library.label(filename,"网络音频",160),160);
            Choice choice=null;
            if(line.regionMatches(true,0,"https://",0,8)){
                String url=secureUrl(line);
                if(!url.isEmpty())choice=new Choice(Library.networkTrack("url",url,song,artist.isEmpty()?"自定义音源":artist,0));
            }else if(!SCHEME.matcher(line).find()||line.regionMatches(true,0,"file://",0,7))choice=knownSong(local,song,filename,artist);
            if(choice==null){skipped++;continue;}
            if(seen.add(choice.id))picks.add(choice);
        }
        if(picks.isEmpty())throw new IOException("歌单中没有可加入曲目。先导入本机对应歌曲，或使用有效的 HTTPS 音频直链。");
        return new Draft(title,"",picks,skipped);
    }
    private static Choice knownSong(Map<String,List<Choice>> known,String song,String file,String artist){
        String title=PlaylistOrder.fold(song),alias=PlaylistOrder.fold(file),who=PlaylistOrder.fold(artist);
        Choice match=null;
        String[] keys=title.equals(alias)?new String[]{title}:new String[]{title,alias};
        for(String key:keys)for(Choice row:known.getOrDefault(key,Collections.emptyList())){
            if(!who.isEmpty()&&!PlaylistOrder.fold(row.artist).equals(who))continue;
            if(match!=null)return null;
            match=row;
        }
        return match;
    }
    private static String filename(String value){
        String name=value.substring(Math.max(value.lastIndexOf('/'),value.lastIndexOf('\\'))+1).split("[?#]",2)[0];
        try{name=URLDecoder.decode(name.replace("+","%2B"),"UTF-8");}catch(IllegalArgumentException|java.io.UnsupportedEncodingException ignored){}
        return name.replaceFirst("(?i)\\.[a-z0-9]{2,7}$","");
    }
    private static String secureUrl(String input){
        if(input.length()>2048)return "";
        try{
            URI uri=URI.create(input.replace(" ","%20")).normalize();
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||uri.getRawFragment()!=null||uri.getPort()>65535)return "";
            String path=uri.getRawPath();
            String canonical="https://"+uri.getHost().toLowerCase(Locale.ROOT)+(uri.getPort()<0||uri.getPort()==443?"":":"+uri.getPort())
                +(path==null||path.isEmpty()?"/":path)+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery());
            String url=URI.create(canonical).toASCIIString();return url.length()<=2048?url:"";
        }catch(IllegalArgumentException invalid){return "";}
    }

    static Result commit(Library library,LibraryStateStore state,Draft draft,String target,List<Choice> selected) throws IOException,JSONException {
        if(selected.isEmpty()||selected.size()>Library.TRACK_LIMIT||!draft.choices.containsAll(selected))throw new IOException("请选择有效的曲目。");
        synchronized(state){
            state.checkImportTarget(target);
            List<Library.Track> remote=new ArrayList<>();
            for(Choice row:selected){
                if(row.reference!=null)remote.add(row.reference);
                else if(library.find(row.id)==null)throw new IOException("曲目已不可用，请重新选择。");
            }
            JSONArray saved=remote.isEmpty()?new JSONArray():library.rememberNetwork(remote);
            Set<String> ids=new LinkedHashSet<>();int next=0;
            for(Choice row:selected)ids.add(row.reference==null?row.id:saved.getString(next++));
            try{
                if(target.isEmpty())return new Result(state.createPlaylist(Library.label(draft.title,"导入歌单",32),ids),ids.size());
                return new Result(target,state.changeTracks(target,ids,true));
            }catch(IOException|JSONException failure){
                if(remote.isEmpty())throw failure;
                throw new IOException("曲目引用已保存在本机，目标歌单未更新。原歌单未改动，可重试。",failure);
            }
        }
    }
}
