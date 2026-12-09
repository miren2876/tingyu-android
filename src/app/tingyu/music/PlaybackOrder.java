package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** The enabled order displayed in Music Sources is also the recipe for each quality tier. */
final class PlaybackOrder {
    static final String LX="lx", MF="mf";
    static final List<String> GROUPS=Collections.unmodifiableList(Arrays.asList("wy","tx","qs",LX,MF));
    private PlaybackOrder(){}

    static List<String> groups(String saved,String legacy,boolean officialFirst){
        if(saved!=null&&!saved.isEmpty())return ordered(saved,GROUPS);
        List<String> initial=new ArrayList<>();
        if(officialFirst)initial.add("qs");
        initial.add(LX);
        for(String key:StreamQuality.normalizePriority(legacy).split(","))if("wy".equals(key)||"tx".equals(key))initial.add(key);
        initial.add(MF);
        if(!officialFirst)initial.add("qs");
        return initial;
    }
    static List<String> ordered(String saved,Collection<String> installed){
        LinkedHashSet<String> out=new LinkedHashSet<>();
        if(saved!=null)for(String key:saved.split(","))if(installed.contains(key))out.add(key);
        out.addAll(installed);
        return new ArrayList<>(out);
    }
    static List<String> move(List<String> order,Predicate<String> enabled,String id,int delta){
        if(delta!=-1&&delta!=1||!order.contains(id)||!enabled.test(id))return null;
        List<String> next=new ArrayList<>(order);int at=order.indexOf(id);
        for(int to=at+delta;to>=0&&to<order.size();to+=delta)if(enabled.test(order.get(to))){Collections.swap(next,at,to);return next;}
        return null;
    }
    static boolean scriptEnabled(String id,String legacy,Boolean saved){return saved!=null?saved:id.equals(legacy);}

    static final class Step {
        final String group, plugin, provider, type;
        final StreamQuality tier;
        Step(String group,String plugin,String provider,StreamQuality tier,String type){
            this.group=group;this.plugin=plugin;this.provider=provider;this.tier=tier;this.type=type;
        }
        String source(){return LX.equals(group)?LX+":"+plugin+":"+provider:MF.equals(group)?MF+":"+plugin:"native:"+provider;}
        String key(StreamQuality grade){return source()+":"+grade.key;}
    }
    static List<Step> plan(String mode,String origin,boolean cross,List<String> groups,String legacy,
            Map<String,Map<String,List<String>>> lx,Map<String,String> mf){
        List<Step> rows=new ArrayList<>();
        for(StreamQuality tier:StreamQuality.tiers(mode))for(String group:groups){
            if(LX.equals(group)){
                for(Map.Entry<String,Map<String,List<String>>> script:lx.entrySet()){
                    Map<String,List<String>> providers=script.getValue();
                    for(String provider:StreamQuality.platforms(origin,legacy,cross,providers.keySet())){
                        List<String> declared=providers.get(provider);
                        if(declared==null)continue;
                        String type=tier.scriptType(declared);
                        // Old installs truncated declarations to six entries. Keep strict single-tier requests.
                        if(type.isEmpty()&&declared.size()==6)type=tier.scriptTypes[0];
                        rows.add(new Step(group,script.getKey(),provider,tier,type));
                    }
                }
            }else if(MF.equals(group)){
                String type=MusicFreeMatch.quality(tier);
                for(Map.Entry<String,String> script:mf.entrySet())if(!type.isEmpty()&&(cross||!origin.isEmpty()&&origin.equals(script.getValue())))
                    rows.add(new Step(group,script.getKey(),script.getValue(),tier,type));
            }else if((cross||group.equals(origin))&&("wy".equals(group)||"qs".equals(group)||"tx".equals(group)&&tier==StreamQuality.STANDARD)){
                rows.add(new Step(group,"",group,tier,""));
            }
        }
        return rows;
    }
}
