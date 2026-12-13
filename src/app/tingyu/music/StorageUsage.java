package app.tingyu.music;

import android.content.Context;
import java.io.File;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class StorageUsage {
    final long audio,covers,offline;
    final int audioCount,unknownOffline,lyrics,limit;
    StorageUsage(long audio,int audioCount,long covers,long offline,int unknownOffline,int lyrics,int limit){
        this.audio=audio;this.audioCount=audioCount;this.covers=covers;this.offline=offline;
        this.unknownOffline=unknownOffline;this.lyrics=lyrics;this.limit=limit;
    }
    long total(){return audio+covers+offline;}
    static StorageUsage read(Context context,Library library,LibraryStateStore state){
        PlaybackCache cache=PlaybackCache.get(context);File[] audio=cache.committed();
        long offline=0;int missing=0,lyrics=-1;
        for(Library.DownloadCopy copy:library.savedCopies())if(copy.bytes>=0)offline+=copy.bytes;else missing++;
        try{lyrics=state.lyricCount();}catch(Exception unavailable){}
        return new StorageUsage(CacheFiles.bytes(audio),audio.length,ArtworkCache.get(context).diskBytes(),offline,missing,lyrics,cache.limitMb());
    }
    JSONObject json()throws JSONException{return new JSONObject().put("audio",audio).put("audioCount",audioCount).put("limitMb",limit)
        .put("covers",covers).put("offline",offline).put("unknownOffline",unknownOffline);}
    static Set<String> protectedLyrics(Context context,Library library)throws JSONException{
        Set<String> keep=new LinkedHashSet<>();JSONObject player=new JSONObject(PlaybackService.state(context));
        String active=player.optString("id");if(!active.isEmpty())keep.add(active);
        JSONArray recent=new JSONArray(library.playedJson());for(int i=0;i<recent.length();i++){
            JSONObject row=recent.optJSONObject(i);if(row!=null)keep.add(row.optString("id"));
        }return keep;
    }
    static int parseLimit(String value,int max){
        if(value==null||!value.trim().matches("[0-9]{1,10}"))return -1;
        long v=Long.parseLong(value.trim());return v<=max?(int)v:-1;
    }
    static String size(long bytes){
        if(bytes>=1073741824L)return String.format(Locale.ROOT,"%.2f GB",bytes/1073741824d);
        if(bytes>=1048576L)return String.format(Locale.ROOT,"%.1f MB",bytes/1048576d);
        if(bytes>=1024L)return String.format(Locale.ROOT,"%.1f KB",bytes/1024d);
        return Math.max(0,bytes)+" B";
    }
}
