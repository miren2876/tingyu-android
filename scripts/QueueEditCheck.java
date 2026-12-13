package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class QueueEditCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        List<String> rows=new ArrayList<>(Arrays.asList("hidden","a","b","c"));
        int current=PlaybackService.mutateQueue(rows,2,"move","c","a");
        check(rows.equals(Arrays.asList("hidden","c","a","b"))&&current==3,"move by identity and keep the active song even with a hidden row");
        current=PlaybackService.mutateQueue(rows,current,"move","b","hidden");
        check(rows.equals(Arrays.asList("b","hidden","c","a"))&&current==0,"moving the active row keeps it active");
        check(PlaybackService.mutateQueue(rows,current,"remove","b",null)==-1,"refuse removing active row");
        check(PlaybackService.mutateQueue(rows,current,"remove","stale",null)==-1,"refuse stale row");
        check(PlaybackService.mutateQueue(rows,current,"clear","c",null)==-1&&rows.size()==4,"a stale clear confirmation must do nothing");
        current=PlaybackService.mutateQueue(rows,current,"remove","c",null);
        check(current==0&&rows.equals(Arrays.asList("b","hidden","a")),"remove only the chosen row");
        current=PlaybackService.mutateQueue(rows,current,"clear","b",null);
        check(current==0&&rows.equals(Arrays.asList("b")),"clear retains the active row");
        System.out.println("PASS: queue identity, reorder/current preservation, stale edits, guarded clear");
    }
}
