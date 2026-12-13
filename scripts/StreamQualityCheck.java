package app.tingyu.music;

import java.util.Arrays;
import java.util.List;

public final class StreamQualityCheck {
    public static void main(String[] args)throws Exception{
        List<String> declared=Arrays.asList("kw","tx","bad");
        String saved="tx,kw,origin,tx,bad";
        check(StreamQuality.availablePriority(saved,declared).equals(Arrays.asList("tx","kw","origin")),"only show recognized platforms of the active source");
        List<String> platforms=StreamQuality.platforms("wy",saved,true,declared);
        check(platforms.equals(Arrays.asList("tx","kw","wy")),"playback uses the same filter and still tries the original platform");
        check(StreamQuality.platforms("qs","mg,qs,origin,tx",true,Arrays.asList("mg","qs","tx")).equals(Arrays.asList("mg","qs","tx")),"origin is not duplicated");
        check(StreamQuality.availablePriority(saved,java.util.Collections.emptyList()).equals(Arrays.asList("origin")),"disabled source has no alternate candidates");
        check(StreamQuality.platforms("wy",saved,true,java.util.Collections.emptyList()).equals(Arrays.asList("wy")),"no undeclared cross-platform routing without an active source");
        String old="mg,tx,kg,origin,qs,wy,kw";
        String merged=StreamQuality.reorderPriority(old,"kw,origin,tx",declared);
        check("mg,kw,kg,origin,qs,wy,tx".equals(merged),"reorder active slots without losing hidden preferences");
        check(StreamQuality.availablePriority(merged,Arrays.asList("qs","mg")).equals(Arrays.asList("mg","origin","qs")),"switching sources restores existing order");
        check(StreamQuality.reorderPriority(old,"mg,origin,tx",declared)==null,"reject a stale candidate list");
        check(StreamQuality.reorderPriority(old,"kw,origin,origin",declared)==null,"reject duplicate order entries");
        Library.Track original=Library.networkTrack("netease","12345678","同曲","歌手",180000);
        Library.Track qishui=Library.networkTrack("qishui","1234567890123456789","同曲","歌手",180000);
        Library.Track migu=Library.networkTrack("migu","6005660AFXJ","同曲","歌手",180000);
        check(TrackMatcher.known("qishui",original,Arrays.asList(migu,qishui)).id.equals(qishui.source),"QiShui uses real catalog ID");
        check(TrackMatcher.known("migu",original,Arrays.asList(migu,qishui)).id.equals(migu.source),"Migu uses its own copyright ID");
        check(TrackMatcher.known("migu",original,Arrays.asList(qishui))==null,"do not reuse another platform ID");
        Library.Track other=Library.networkTrack("migu","6005660AFXK","同曲","歌手",180000);
        check(TrackMatcher.known("migu",original,Arrays.asList(migu,other))==null,"do not guess when two recordings are equally plausible");
        check(StreamQuality.platforms("qs","tx,kw,origin",false,declared).equals(Arrays.asList("qs")),"disabled cross-platform is origin only");
        List<StreamQuality.Slot> first=StreamQuality.plan("flac",platforms);
        check(first.get(0).tier==StreamQuality.FLAC&&first.get(0).platform.equals("tx"),"preferred provider first");
        for(int i=0;i<platforms.size();i++)check(first.get(i).tier==StreamQuality.FLAC,"all FLAC providers before a lower tier");
        check(first.get(platforms.size()).tier==StreamQuality.HIGH&&first.get(platforms.size()).platform.equals("tx"),"degrade restarts provider priority");
        StreamQuality picked=null;String source="";
        for(StreamQuality.Slot slot:first){
            StreamQuality offered=slot.platform.equals("tx")?StreamQuality.STANDARD:slot.platform.equals("kw")?StreamQuality.FLAC:StreamQuality.UNKNOWN;
            if(offered==slot.tier){picked=offered;source=slot.platform;break;}
        }
        check(picked==StreamQuality.FLAC&&source.equals("kw"),"later FLAC beats earlier lower-quality response");
        check(StreamQuality.plan("flac",platforms).get(0).tier==StreamQuality.FLAC,"new track starts at full preference after previous fallback");
        check(StreamQuality.plan("medium",platforms).get(0).tier==StreamQuality.MEDIUM&&StreamQuality.validMode("medium"),"manual 192k is a supported preference");
        check(StreamQuality.validMode("flac")&&!StreamQuality.validMode("320k"),"native mode differs from provider tier");
        check(StreamQuality.FLAC.scriptType(Arrays.asList("flac24bit","128k")).equals("flac24bit"),"lossless variant from provider declarations");
        check(StreamQuality.HIGH.scriptType(Arrays.asList("flac","128k")).isEmpty(),"do not try another tier inside a script attempt");
        check(!StreamQuality.HIGH.withinPreference("standard"),"do not silently raise a manual data-saving tier");
        check(new PlaybackCache.Entry(new java.io.File("sample.audio"),StreamQuality.STANDARD,"wy").matches(StreamQuality.STANDARD,"wy"),"exact cache tier and platform");
        check(!new PlaybackCache.Entry(new java.io.File("sample.audio"),StreamQuality.STANDARD,"wy").matches(StreamQuality.FLAC,"wy"),"low cache cannot satisfy FLAC");
        check(StreamQuality.inspect("fLaC".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0)==StreamQuality.FLAC,"FLAC signature");
        check(StreamQuality.inspect(mp3(128,9),0)==StreamQuality.STANDARD,"detect actual 128k despite a higher request");
        check(StreamQuality.inspect(mp3(192,11),0)==StreamQuality.MEDIUM,"detect 192k");
        check(StreamQuality.inspect(mp3(320,14),0)==StreamQuality.HIGH,"detect 320k");
        check(StreamQuality.inspect(new byte[100],0)==StreamQuality.UNKNOWN,"unknown data is not an advertised tier");
        check(StreamQuality.inspect(mp4("mp4a",box("btrt",ints(0,270000,256025))),0)==StreamQuality.AAC256,"MP4 AAC bitrate is read from the sample entry");
        check(StreamQuality.inspect(mp4("enca",box("dfLa",new byte[16])),0)==StreamQuality.FLAC,"CENC FLAC preserves actual lossless quality");
        check(StreamQuality.inspect(mp4("avc1",box("btrt",ints(0,270000,256025))),0)==StreamQuality.UNKNOWN,"video bitrate is not used as audio");
        check(TrackMatcher.score("阿牛 (Live)","陈奕迅",240,"阿牛（现场）","陈奕迅",239)>0,"equivalent live labels match");
        check(TrackMatcher.score("阿牛", "陈奕迅",240,"阿牛 (Live)","陈奕迅",240)<0,"studio does not match live");
        check(TrackMatcher.score("海屿你", "马也_Crabbit / Big Cole",214,"海屿你（伴奏）","马也_Crabbit",214)<0,"reject instrumental versions");
        check(TrackMatcher.score("海屿你", "马也_Crabbit / Big Cole",214,"海屿你","马也_Crabbit / Big Cole",155)<0,"reject substantially shorter versions");
        check(TrackMatcher.score("同名", "华晨宇",212,"同名","华晨",212)<0,"no substring artist substitution");
        System.out.println("PASS: per-track tiers, platform priority, lower response rejection, cache identity, media signatures and recording versions");
    }
    private static byte[] mp4(String entry,byte[] metadata)throws Exception{
        return QishuiAudioCheck.join(box("ftyp",ints(0)),box("moov",box("trak",box("mdia",box("minf",box("stbl",box("stsd",ints(0,1),box(entry,new byte[28],metadata))))))));
    }
    private static byte[] box(String type,byte[]... data)throws Exception{return QishuiAudioCheck.box(type,data);}
    private static byte[] ints(int... values){return QishuiAudioCheck.ints(values);}
    private static byte[] mp3(int kbps,int index){
        byte[] data=new byte[2000];int length=144000*kbps/44100;
        for(int at:new int[]{0,length}){data[at]=(byte)255;data[at+1]=(byte)0xfb;data[at+2]=(byte)(index<<4);}
        return data;
    }
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
}
