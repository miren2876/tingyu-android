package app.tingyu.music;

import java.util.LinkedHashSet;
import org.json.JSONArray;
import org.json.JSONObject;

/** Normalize credited performers at the provider boundary, not in the player UI. */
final class TrackCredits {
    private TrackCredits() {}
    static String names(JSONObject row,String... keys){
        if(row==null)return "";
        for(String key:keys){
            LinkedHashSet<String> names=new LinkedHashSet<>();
            Object src=row.opt(key);
            if(src instanceof JSONArray){
                JSONArray array=(JSONArray)src;
                for(int i=0;i<Math.min(array.length(),12);i++)add(names,array.opt(i));
            }else add(names,src);
            if(!names.isEmpty())return Library.label(String.join(" / ",names),"",160);
        }
        return "";
    }
    static String clean(String value){
        String text=Library.label(value,"",160);
        return text.matches("(?i)^(<unknown>|unknown|null|未知|未知歌手|未知歌曲|<未知>|-)$")?"":text;
    }
    static String[] local(String file,String title,String artist,String albumArtist){
        String stem=Library.label(file,"",160).replaceFirst("(?i)\\.(mp3|flac|wav|m4a|aac|ogg|opus|wma|mp4|amr|aiff)$","");
        String song=clean(title), performer=clean(artist);
        if(performer.isEmpty())performer=clean(albumArtist);
        int split=stem.indexOf(" - ");
        if(split>1&&split<stem.length()-3){
            if(performer.isEmpty())performer=clean(stem.substring(0,split));
            if(song.isEmpty()||song.equals(stem))song=clean(stem.substring(split+3));
        }
        return new String[]{song.isEmpty()?Library.label(stem,"本机音乐",160):song,performer.isEmpty()?"未知歌手":performer};
    }
    private static void add(LinkedHashSet<String> names,Object x){
        if(x instanceof JSONObject){
            JSONObject person=(JSONObject)x;
            x=person.optString("name",person.optString("artist_name",person.optString("artistName",person.optString("simple_display_name",""))));
        }
        if(x instanceof String){
            String name=Library.label((String)x,"",100);
            if(!name.isEmpty()&&!name.equals("null")&&!name.startsWith("[")&&!name.startsWith("{"))names.add(name);
        }
    }
}
