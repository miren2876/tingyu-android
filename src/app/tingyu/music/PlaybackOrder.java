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
    static final String OFFICIAL="official", LX="lx", MF="mf";
    static final List<String> OFFICIAL_PROVIDERS=Collections.unmodifiableList(Arrays.asList("wy","tx","qs"));
    static final List<String> GROUPS=Collections.unmodifiableList(Arrays.asList(OFFICIAL,LX,MF));
    static final List<String> SOURCES=Collections.unmodifiableList(Arrays.asList("wy","tx","qs",LX,MF));
    private PlaybackOrder(){}

    static List<String> legacySources(String saved,String legacy,boolean officialFirst){
        if(saved!=null&&!saved.isEmpty())return ordered(saved,SOURCES);
        List<String> initial=new ArrayList<>();
        if(officialFirst)initial.add("qs");
        initial.add(LX);
        for(String key:StreamQuality.normalizePriority(legacy).split(","))if("wy".equals(key)||"tx".equals(key))initial.add(key);
        initial.add(MF);
        if(!officialFirst)initial.add("qs");
        return initial;
    }
    static List<String> migrateGroups(List<String> sources,Predicate<String> enabled){
        String first=sources.stream().filter(OFFICIAL_PROVIDERS::contains).filter(enabled).findFirst().orElse(null);
        LinkedHashSet<String> order=new LinkedHashSet<>();
        for(String source:sources){
            if(!OFFICIAL_PROVIDERS.contains(source))order.add(source);
            else if(first==null||first.equals(source))order.add(OFFICIAL);
        }
        order.addAll(GROUPS);
        return new ArrayList<>(order);
    }
    static List<String> rankedSources(String saved,String grouped,List<String> legacy,Predicate<String> legacyOn){
        if(saved!=null&&!saved.isEmpty())return ordered(saved,SOURCES);
        return grouped==null||grouped.isEmpty()?migrateGroups(legacy,legacyOn):ordered(grouped,GROUPS);
    }
    static boolean sourceEnabled(String key,Boolean saved,Predicate<String> legacyOn){
        return saved!=null?saved:legacyOn.test(key)&&(!OFFICIAL_PROVIDERS.contains(key)||legacyOn.test(OFFICIAL));
    }
    static List<String> activeSources(List<String> ranked,List<String> legacy,Predicate<String> enabled,String origin){
        List<String> result=new ArrayList<>();
        for(String source:ranked){
            if(!OFFICIAL.equals(source)){if(enabled.test(source))result.add(source);continue;}
            // Only the legacy group marker retains its original-platform preference.
            if(OFFICIAL_PROVIDERS.contains(origin)&&enabled.test(origin))result.add(origin);
            for(String provider:legacy)if(OFFICIAL_PROVIDERS.contains(provider)&&!provider.equals(origin)&&enabled.test(provider))result.add(provider);
        }
        return result;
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
        String choice(){return LX.equals(group)?LX:source();}
        boolean offered(){return !LX.equals(group)||!type.isEmpty();}
    }
    static List<Step> prefer(List<Step> original,String choice){
        List<Step> first=new ArrayList<>(),rest=new ArrayList<>();
        for(Step step:original)(step.offered()&&sameChoice(step.choice(),choice)?first:rest).add(step);
        if(first.isEmpty())return original;
        first.addAll(rest);return first;
    }
    static boolean sameChoice(String left,String right){
        if(left==null||right==null)return false;
        if(left.equals(right))return true;
        return left.startsWith(right+":")||right.startsWith(left+":");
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
                        // Each LX script declares its own quality names; fall back to the best declared one instead of dropping the provider.
                        if(type.isEmpty()){List<String> fallback=LxRuntime.qualities(declared,tier.scriptTypes.length>0?tier.scriptTypes[0]:"",false);if(!fallback.isEmpty())type=fallback.get(0);}
                        rows.add(new Step(group,script.getKey(),provider,tier,type));
                    }
                }
            }else if(MF.equals(group)){
                // 严格按用户启用的音源顺序；不再插入同平台优先、QQ 兜底或其它重排。
                // 保留所有真实档位的顺序位置；解析器按 canonical 参数去重插件调用。
                String type=MusicFreeMatch.quality(tier);
                if(type.isEmpty())continue;
                for(Map.Entry<String,String> script:mf.entrySet())if(cross||(!origin.isEmpty()&&origin.equals(script.getValue())))
                    rows.add(new Step(group,script.getKey(),script.getValue(),tier,type));
            }else if((cross||group.equals(origin))&&("wy".equals(group)||"qs".equals(group)||"tx".equals(group)&&tier==StreamQuality.STANDARD)){
                rows.add(new Step(group,"",group,tier,""));
            }
        }
        return rows;
    }
}
