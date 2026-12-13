package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** The preference is only a starting tier; all fallback state belongs to one playback request. */
enum StreamQuality {
    FLAC("flac","无损",999,"flac","flac24bit","24bit","hires","lossless","master"),
    HIGH("320k","320k",320,"320k"), AAC256("256k","256k",256,"256k","aac256"), MEDIUM("192k","192k",192,"192k"),
    STANDARD("128k","128k",128,"128k"), LOW("low","低于 128k",64,"96k","64k"), UNKNOWN("unknown","未识别",0);

    static final String DEFAULT_PRIORITY="origin,kg,kw,tx,wy,mg,qs";
    final String key, label;
    final int kbps;
    final String[] scriptTypes;
    StreamQuality(String key,String label,int kbps,String... scriptTypes){
        this.key=key;this.label=label;this.kbps=kbps;this.scriptTypes=scriptTypes;
    }
    static boolean validMode(String value){return "auto".equals(value)||"flac".equals(value)||"high".equals(value)||"medium".equals(value)||"standard".equals(value);}
    static String preferenceMode(String value){return "lossless".equals(value)?"flac":validMode(value)?value:"auto";}
    static StreamQuality target(String mode){
        if("high".equals(mode))return HIGH;
        if("medium".equals(mode))return MEDIUM;
        if("standard".equals(mode))return STANDARD;
        return FLAC;
    }
    static StreamQuality fromKey(String key){for(StreamQuality t:values())if(t.key.equals(key))return t;return UNKNOWN;}
    static StreamQuality fromBitrate(int value){
        int kb=value>1000?value/1000:value;
        return kb>=320?HIGH:kb>=256?AAC256:kb>=192?MEDIUM:kb>=128?STANDARD:kb>0?LOW:UNKNOWN;
    }
    static List<StreamQuality> tiers(String mode){return Arrays.asList(values()).subList(target(mode).ordinal(),UNKNOWN.ordinal());}
    static String normalizePriority(String value){
        List<String> allowed=Arrays.asList(DEFAULT_PRIORITY.split(","));
        LinkedHashSet<String> order=new LinkedHashSet<>();
        if(value!=null&&value.length()<=100)for(String item:value.split(","))if(allowed.contains(item.trim()))order.add(item.trim());
        order.addAll(allowed);
        return String.join(",",order);
    }
    static List<String> availablePriority(String priority,java.util.Collection<String> providers){
        List<String> visible=new ArrayList<>();
        for(String key:normalizePriority(priority).split(","))if("origin".equals(key)||providers.contains(key))visible.add(key);
        return visible;
    }
    static String reorderPriority(String saved,String submitted,java.util.Collection<String> providers){
        if(submitted==null||submitted.length()>100)return null;
        List<String> visible=availablePriority(saved,providers);
        List<String> next=Arrays.asList(submitted.split(",",-1));
        if(next.size()!=visible.size()||!next.containsAll(visible))return null;
        // Reorder only visible slots so switching or disabling a script does not erase preferences.
        String[] all=normalizePriority(saved).split(",");
        for(int i=0,j=0;i<all.length;i++)if(visible.contains(all[i]))all[i]=next.get(j++);
        return String.join(",",all);
    }
    static List<String> platforms(String origin,String priority,boolean cross,java.util.Collection<String> providers){
        if(!cross)return java.util.Collections.singletonList(origin);
        LinkedHashSet<String> order=new LinkedHashSet<>();
        for(String key:availablePriority(priority,providers))order.add("origin".equals(key)?origin:key);
        return new ArrayList<>(order);
    }
    String scriptType(List<String> declared){
        if(declared.isEmpty())return scriptTypes.length==0?"":scriptTypes[0];
        for(String wanted:scriptTypes)for(String item:declared)if(wanted.equals(item.toLowerCase(Locale.ROOT)))return item;
        return "";
    }
    boolean withinPreference(String mode){return this==UNKNOWN||ordinal()>=target(mode).ordinal();}

    static final class Slot {
        final String platform;
        final StreamQuality tier;
        Slot(String platform,StreamQuality tier){this.platform=platform;this.tier=tier;}
    }
    static List<Slot> plan(String mode,List<String> platforms){
        List<Slot> rows=new ArrayList<>();
        for(StreamQuality tier:tiers(mode))for(String platform:platforms)rows.add(new Slot(platform,tier));
        return rows;
    }

    // A returned URL or an echoed request type is not evidence of its audio format.
    static int audioOffset(byte[] data){
        if(data.length<10||data[0]!='I'||data[1]!='D'||data[2]!='3')return 0;
        int size=0;
        for(int i=6;i<10;i++){
            int b=data[i]&255;if(b>=128)return 0;
            size=(size<<7)|b;
        }
        return size+10+((data[5]&16)!=0?10:0);
    }
    static StreamQuality inspect(byte[] data,int start){
        if(start<0||start+4>data.length)return UNKNOWN;
        if(data[start]=='f'&&data[start+1]=='L'&&data[start+2]=='a'&&data[start+3]=='C')return FLAC;
        if(start+12<=data.length&&"ftyp".equals(fourcc(data,start+4)))return mp4(data,start,data.length,0,false);
        int max=Math.min(data.length-4,start+256);
        for(int i=start;i<=max;i++){
            int kb=mp3Rate(data,i);if(kb==0)continue;
            int version=(data[i+1]>>3)&3, sr=(data[i+2]>>2)&3;
            int rate=new int[]{44100,48000,32000}[sr]/(version==3?1:version==2?2:4);
            int length=(version==3?144000:72000)*kb/rate+((data[i+2]>>1)&1);
            int second=mp3Rate(data,i+length);
            // Two adjacent, consistent frames avoid classifying cover art and VBR preambles as 320k.
            if(second==kb)return fromBitrate(kb);
        }
        return UNKNOWN;
    }
    private static String fourcc(byte[] b,int at){return new String(b,at,4,java.nio.charset.StandardCharsets.US_ASCII);}
    private static long u32(byte[] b,int at){return ((long)(b[at]&255)<<24)|((long)(b[at+1]&255)<<16)|((long)(b[at+2]&255)<<8)|(b[at+3]&255);}
    /** 只读有边界的音轨 box；请求的档位和 URL 扩展名不作为真实音质证据。 */
    private static StreamQuality mp4(byte[] b,int begin,int end,int depth,boolean audio){
        if(depth>10)return UNKNOWN;
        StreamQuality result=UNKNOWN;
        for(int at=begin;at+8<=end;){
            long size=u32(b,at);if(size==0)size=end-at;
            if(size<8||size>Integer.MAX_VALUE)return result;
            int stop=(int)Math.min((long)end,at+size),payload=at+8;String type=fourcc(b,at+4);
            StreamQuality found=UNKNOWN;
            if(type.matches("moov|trak|mdia|minf|stbl"))found=mp4(b,payload,stop,depth+1,false);
            else if("stsd".equals(type)&&payload+8<=stop)found=mp4(b,payload+8,stop,depth+1,false);
            else if(type.matches("mp4a|enca|fLaC|alac")&&payload+28<=stop){
                found="fLaC".equals(type)||"alac".equals(type)?FLAC:mp4(b,payload+28,stop,depth+1,true);
            }else if(audio&&"dfLa".equals(type))found=FLAC;
            else if(audio&&"btrt".equals(type)&&payload+12<=stop)found=fromBitrate((int)Math.min(Integer.MAX_VALUE,u32(b,payload+8)));
            else if(audio&&"esds".equals(type)){
                // MPEG-4 DecoderConfigDescriptor：tag + 1–4 字节长度 + 13 字节固定字段。
                for(int p=payload+4;p+2<stop;p++)if(b[p]==4){
                    int q=p+1,length=0,count=0,v;
                    do{if(q>=stop||++count>4){count=5;break;}v=b[q++]&255;length=(length<<7)|(v&127);if((v&128)==0)break;}while(true);
                    if(count<=4&&length>=13&&length<=stop-q&&(b[q]&255)==0x40&&(b[q+1]&0xfc)==0x14){found=fromBitrate((int)Math.min(Integer.MAX_VALUE,u32(b,q+9)));break;}
                }
            }
            if(found.ordinal()<result.ordinal())result=found;
            if(at+size>end)break;
            at+=(int)size;
        }
        return result;
    }
    private static final int[] MPEG1={0,32,40,48,56,64,80,96,112,128,160,192,224,256,320,0};
    private static final int[] MPEG2={0,8,16,24,32,40,48,56,64,80,96,112,128,144,160,0};
    private static int mp3Rate(byte[] data,int i){
        if(i<0||i+4>data.length||(data[i]&255)!=255||(data[i+1]&224)!=224||((data[i+1]>>1)&3)!=1)return 0;
        int version=(data[i+1]>>3)&3;
        if(version==1||((data[i+2]>>2)&3)==3)return 0;
        return (version==3?MPEG1:MPEG2)[(data[i+2]>>4)&15];
    }
}
