package app.tingyu.music;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** LRC timestamps are integer milliseconds, the same clock as the playback service. */
final class LyricTimeline {
    private static final Pattern TIME=Pattern.compile("\\[(\\d{1,3}):([0-5]\\d)(?:[.:](\\d{1,3}))?\\]");
    private static final Pattern OFFSET=Pattern.compile("\\[offset:([+-]?\\d+)\\]",Pattern.CASE_INSENSITIVE);
    private static final Pattern TAGS=Pattern.compile("^(?:\\[[^\\]]+\\])+");
    static final class Line {
        final int time;
        final String text,translation;
        Line(int time,String text,String translation){this.time=time;this.text=text;this.translation=translation;}
    }
    static List<Line> lines(String original,String translation){
        List<Line> rows=parse(original),translated=parse(translation);
        int from=0;
        for(int i=0;i<rows.size();i++){
            Line line=rows.get(i);
            while(from<translated.size()&&(long)translated.get(from).time<line.time-450L)from++;
            if(from<translated.size()&&(long)translated.get(from).time<=line.time+450L){
                rows.set(i,new Line(line.time,line.text,translated.get(from++).text));
            }
        }
        return rows;
    }
    static List<Line> fallback(String text,String translation,long duration){
        List<String> lines=new ArrayList<>(),translated=new ArrayList<>();for(String row:text==null?new String[0]:text.split("\\r?\\n")){String value=TAGS.matcher(row.trim()).replaceFirst("").trim();if(!value.isEmpty())lines.add(value);}for(String row:translation==null?new String[0]:translation.split("\\r?\\n")){String value=TAGS.matcher(row.trim()).replaceFirst("").trim();if(!value.isEmpty())translated.add(value);}
        List<Line> answer=new ArrayList<>();int n=lines.size();long total=Math.max(1,duration);for(int i=0;i<n;i++){int time=(int)Math.min(Integer.MAX_VALUE,total*i/Math.max(1,n));answer.add(new Line(time,lines.get(i),i<translated.size()?translated.get(i):""));}return answer;
    }
    private static List<Line> parse(String raw){
        List<Line> answer=new ArrayList<>();if(raw==null||raw.isEmpty())return answer;
        if(raw.charAt(0)=='\ufeff')raw=raw.substring(1);
        long offset=0;Matcher setting=OFFSET.matcher(raw);
        if(setting.find())try{offset=Math.max(-Integer.MAX_VALUE,Math.min(Integer.MAX_VALUE,Long.parseLong(setting.group(1))));}catch(NumberFormatException ignored){}
        for(String row:raw.split("\\r?\\n")){
            String body=TAGS.matcher(row.trim()).replaceFirst("").trim();if(body.isEmpty())continue;
            Matcher time=TIME.matcher(row);
            while(time.find()){
                String fraction=time.group(3);
                int ms=fraction==null?0:Integer.parseInt(fraction)*(fraction.length()==1?100:fraction.length()==2?10:1);
                long total=Integer.parseInt(time.group(1))*60000L+Integer.parseInt(time.group(2))*1000L+ms+offset;
                answer.add(new Line((int)Math.max(0,Math.min(Integer.MAX_VALUE,total)),body,""));
            }
        }
        answer.sort(Comparator.comparingInt(line->line.time));return answer;
    }
    static int active(List<Line> rows,long position){
        int low=0,high=rows.size();
        while(low<high){int middle=(low+high)/2;if(rows.get(middle).time<=position)low=middle+1;else high=middle;}
        return low-1;
    }

    static final class Ticket {
        final String id;
        private Ticket(String id){this.id=id;}
    }
    static final class Requests {
        private String id="";
        private Ticket pending;
        synchronized void bind(String next){if(!id.equals(next)){id=next;pending=null;}}
        synchronized Ticket begin(){return id.isEmpty()?null:(pending=new Ticket(id));}
        synchronized boolean active(Ticket ticket){return ticket!=null&&pending==ticket;}
        synchronized boolean busy(){return pending!=null;}
        synchronized boolean finish(Ticket ticket){if(!active(ticket))return false;pending=null;return true;}
        synchronized void clear(){pending=null;}
    }
}
