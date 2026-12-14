package app.tingyu.music;

import java.util.*;
import java.util.stream.Collectors;

public final class PlaybackOrderCheck {
    private static List<String> ids(List<PlaybackOrder.Step> plan, StreamQuality tier){
        return plan.stream().filter(step->step.tier==tier&&(!step.group.equals("lx")||!step.type.isEmpty()))
            .map(PlaybackOrder.Step::source).collect(Collectors.toList());
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        check(PlaybackOrder.scriptEnabled("a","a",null),"keep legacy LX active on upgrade");
        check(!PlaybackOrder.scriptEnabled("b","a",null)&&!PlaybackOrder.scriptEnabled("a","a",false),"no auto-enabling and explicit off wins");
        check(PlaybackOrder.scriptEnabled("b","a",true),"second LX enabled without replacing first");
        List<String> initial=PlaybackOrder.legacySources("","origin,tx,wy",false);
        check(initial.equals(Arrays.asList("lx","tx","wy","mf","qs")),"migrate official-last and legacy native order");
        check(PlaybackOrder.legacySources("","",true).get(0).equals("qs"),"migrate official-first");
        check(PlaybackOrder.legacySources("mf,qs,mf,invalid",null,false).equals(Arrays.asList("mf","qs","wy","tx","lx")),"validate stored groups, dedupe and restore missing choices");
        List<String> order=Arrays.asList("qs","wy","lx","tx","mf");
        List<String> moved=PlaybackOrder.move(order,key->!key.equals("wy"),"lx",-1);
        check(moved.equals(Arrays.asList("lx","wy","qs","tx","mf")),"move between enabled slots while disabled slot stays put");
        check(PlaybackOrder.move(order,key->!key.equals("wy"),"wy",1)==null&&PlaybackOrder.move(order,key->true,"qs",-1)==null,"cannot move disabled or outside list");
        check(PlaybackOrder.ordered("b,a,b,removed",Arrays.asList("a","b","new")).equals(Arrays.asList("b","a","new")),"script settings keep order after update and install");
        String official=PlaybackOrder.OFFICIAL;
        List<String> before=PlaybackOrder.legacySources("wy,lx,tx,mf,qs","",false);
        List<String> grouped=PlaybackOrder.migrateGroups(before,key->!key.equals("wy"));
        check(grouped.equals(Arrays.asList("lx",official,"mf")),"migrate at the first enabled official slot; do not promote disabled sources");
        check(PlaybackOrder.migrateGroups(before,key->false).equals(Arrays.asList(official,"lx","mf")),"keep an accessible group when every provider is off");
        List<String> first=PlaybackOrder.rankedSources("","official,lx,mf",before,key->true);
        check(first.equals(Arrays.asList(official,"lx","mf")),"keep the previous group's saved slot");
        check(PlaybackOrder.activeSources(first,before,key->!key.equals("tx"),"qs").equals(Arrays.asList("qs","wy","lx","mf")),"unchanged settings keep the original platform preference");
        java.util.function.Predicate<String> oldOff=key->!key.equals(official);
        check(PlaybackOrder.activeSources(first,before,key->PlaybackOrder.sourceEnabled(key,null,oldOff),"qs").equals(Arrays.asList("lx","mf")),"the old off switch remains effective for each official provider");
        check(PlaybackOrder.activeSources(first,before,key->PlaybackOrder.sourceEnabled(key,key.equals("qs")?Boolean.TRUE:null,oldOff),"qs").equals(Arrays.asList("qs","lx","mf")),"enabling only Qishui does not turn on the other two");
        check(PlaybackOrder.activeSources(first,before,key->PlaybackOrder.sourceEnabled(key,key.equals("qs")?Boolean.FALSE:null,id->true),"qs").equals(Arrays.asList("wy","tx","lx","mf")),"an explicit off still excludes the song's original platform");
        List<String> visible=PlaybackOrder.activeSources(first,before,key->true,"");
        check(visible.equals(Arrays.asList("wy","tx","qs","lx","mf")),"expand old group in place with legacy provider order");
        List<String> movedSource=PlaybackOrder.move(visible,key->true,"lx",-1);
        List<String> strict=PlaybackOrder.rankedSources(String.join(",",movedSource),"official,lx,mf",before,key->true);
        check(PlaybackOrder.activeSources(strict,before,key->true,"qs").equals(Arrays.asList("wy","tx","lx","qs","mf")),"after a move honor the independent row order even for an original Qishui track");
        Map<String,Map<String,List<String>>> lx=new LinkedHashMap<>();
        Map<String,List<String>> both=new LinkedHashMap<>();both.put("qs",Arrays.asList("flac","128k"));both.put("kw",Collections.singletonList("128k"));
        lx.put("b",both);lx.put("a",both);
        Map<String,String> mf=new LinkedHashMap<>();mf.put("qq-plugin","tx");mf.put("qs-plugin","qs");
        List<String> selected=PlaybackOrder.activeSources(strict,before,key->!key.equals("tx"),"qs");
        List<PlaybackOrder.Step> selectedPlan=PlaybackOrder.plan("standard","qs",true,selected,"origin,kw",lx,mf);
        check(ids(selectedPlan,StreamQuality.STANDARD).equals(Arrays.asList("native:wy","lx:b:qs","lx:b:kw","lx:a:qs","lx:a:kw","native:qs","mf:qq-plugin","mf:qs-plugin")),"native row off and cross-group rank affect actual same-tier steps");
        List<PlaybackOrder.Step> plan=PlaybackOrder.plan("auto","qs",true,Arrays.asList("lx","qs","mf"),"origin,kw",lx,mf);
        check(ids(plan,StreamQuality.STANDARD).equals(Arrays.asList("lx:b:qs","lx:b:kw","lx:a:qs","lx:a:kw","native:qs","mf:qq-plugin","mf:qs-plugin")),"same quality: exhaust ordered LX scripts before next group");
        check(ids(plan,StreamQuality.FLAC).equals(Arrays.asList("lx:b:qs","lx:a:qs","native:qs","mf:qq-plugin","mf:qs-plugin")),"FLAC never requests a lower-only provider before other lossless sources");
        check(plan.stream().filter(s->s.group.equals("lx")&&s.provider.equals("kw")).allMatch(s->s.tier==StreamQuality.STANDARD&&s.type.equals("128k")),"128k-only script participates only at its declared tier");
        for(int i=1;i<plan.size();i++)check(plan.get(i-1).tier.ordinal()<=plan.get(i).tier.ordinal(),"lower tier follows every higher-tier candidate");
        check(!plan.get(0).key(StreamQuality.FLAC).equals(plan.get(2).key(StreamQuality.FLAC)),"deferred/cache identity includes the actual source");
        plan=PlaybackOrder.plan("standard","qs",false,Arrays.asList("mf","qs","lx"),"origin",lx,mf);
        check(ids(plan,StreamQuality.STANDARD).equals(Arrays.asList("mf:qs-plugin","native:qs","lx:b:qs","lx:a:qs")),"order applied to actual candidates, cross off skips alternate providers");
        plan=PlaybackOrder.plan("standard","qs",true,Arrays.asList("qs","mf"),"origin",lx,mf);
        check(ids(plan,StreamQuality.STANDARD).equals(Arrays.asList("native:qs","mf:qq-plugin","mf:qs-plugin")),"disabled LX group contributes no candidates");
        lx.remove("b");
        plan=PlaybackOrder.plan("standard","qs",false,Arrays.asList("lx","qs"),"origin",lx,mf);
        check(ids(plan,StreamQuality.STANDARD).equals(Arrays.asList("lx:a:qs","native:qs")),"disabled LX script leaves the other LX and official mode available");
        check(PlaybackOrder.plan("auto","qs",true,Collections.emptyList(),"origin",lx,mf).isEmpty(),"all sources off means no online fallback");
        check(PlaybackOrder.plan("auto","qs",false,Collections.singletonList("lx"),"origin",lx,Collections.emptyMap()).stream()
            .allMatch(s->s.plugin.equals("a")&&s.provider.equals("qs")),"probe plan only uses one script and exact platform, with no native fallback");
        System.out.println("PASS: group and LX/MF order, quality-first fallback, per-script cache identity, legacy migration, scope of source tests");
    }
}
