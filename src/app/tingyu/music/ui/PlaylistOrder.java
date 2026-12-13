package app.tingyu.music;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class PlaylistOrder {
    private PlaylistOrder() {}

    static String fold(String value){return Normalizer.normalize(value,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).trim();}
    static boolean local(String kind,boolean offline){return !"demo".equals(kind)&&(offline||kind.matches("media|file|url"));}
    static boolean matches(String title,String artist,String query){
        if(query.isEmpty())return true;
        String text=fold(title+" "+artist);
        for(String word:query.split("\\s+"))if(!text.contains(word))return false;
        return true;
    }
    static List<Library.Track> sorted(List<Library.Track> tracks,List<String> manual,int order){
        List<Library.Track> sorted=new ArrayList<>(tracks);
        if(!manual.isEmpty()){
            Map<String,Integer> rank=new HashMap<>();for(int i=0;i<manual.size();i++)rank.put(manual.get(i),i);
            sorted.sort((a,b)->Integer.compare(rank.getOrDefault(a.id,manual.size()),rank.getOrDefault(b.id,manual.size())));
        }
        if(order==3)Collections.reverse(sorted);
        else if(order==1||order==2){
            Collator collator=Collator.getInstance(Locale.SIMPLIFIED_CHINESE);collator.setStrength(Collator.PRIMARY);
            sorted.sort((a,b)->collator.compare(order==1?a.title:a.artist,order==1?b.title:b.artist));
        }
        return sorted;
    }
    static List<String> ids(List<Library.Track> tracks){
        List<String> ids=new ArrayList<>(tracks.size());for(Library.Track track:tracks)ids.add(track.id);return ids;
    }
    // First value is the selected song; the remainder is the ordered queue.
    static List<String> queueRequest(List<String> ids,String first){
        int index=ids.indexOf(first);
        if(index<0)return Collections.emptyList();
        int start=ids.size()>400?Math.max(0,index-20):0;
        List<String> request=new ArrayList<>();request.add(first);request.addAll(ids.subList(start,Math.min(start+400,ids.size())));
        return request;
    }
    static List<String> move(List<String> source,int from,int to){
        if(from<0||to<0||from>=source.size()||to>=source.size()||from==to)return source;
        List<String> moved=new ArrayList<>(source);moved.add(to,moved.remove(from));return moved;
    }
}
