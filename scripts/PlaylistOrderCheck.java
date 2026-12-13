package app.tingyu.music;

import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;

public final class PlaylistOrderCheck {
    private static void check(boolean yes,String hint){if(!yes)throw new AssertionError(hint);}
    public static void main(String[] args){
        Library.Track first=new Library.Track("one","Z","B","media","content://fixture/audio/1",5000,"");
        Library.Track second=new Library.Track("two","A","C","url","https://fixture.invalid/song.wav",8000,"");
        Library.Track third=new Library.Track("three","B","A","netease","1234",10000,"");
        List<Library.Track> tracks=Arrays.asList(first,second,third);
        List<String> order=Arrays.asList("three","one");
        check(PlaylistOrder.ids(PlaylistOrder.sorted(tracks,order,0)).equals(Arrays.asList("three","one","two")),"manual order includes new tracks");
        check(PlaylistOrder.ids(PlaylistOrder.sorted(tracks,order,3)).equals(Arrays.asList("two","one","three")),"reverse from manual order");
        check(PlaylistOrder.ids(PlaylistOrder.sorted(tracks,order,1)).equals(Arrays.asList("two","three","one")),"sort by title");
        check(PlaylistOrder.ids(PlaylistOrder.sorted(tracks,order,2)).equals(Arrays.asList("three","one","two")),"sort by artist");
        check(PlaylistOrder.matches("海洋 Ａ","歌手Ｂ",PlaylistOrder.fold("a 歌手b")),"NFKC search combines title and artist");
        check(!PlaylistOrder.matches("海洋 Ａ","歌手Ｂ",PlaylistOrder.fold("Z 歌手b")),"all search terms required");
        check(PlaylistOrder.local("media",false)&&PlaylistOrder.local("file",false)&&PlaylistOrder.local("url",false),"scan, audio and links appear in local music");
        check(PlaylistOrder.local("netease",true)&&!PlaylistOrder.local("netease",false)&&!PlaylistOrder.local("demo",true),"only saved external tracks, never samples");
        List<String> queue=PlaylistOrder.ids(tracks);
        check(PlaylistOrder.move(queue,0,2).equals(Arrays.asList("two","three","one")),"drop to a lower index");
        check(PlaylistOrder.move(queue,2,0).equals(Arrays.asList("three","one","two")),"drop to a higher index");
        check(queue.equals(Arrays.asList("one","two","three"))&&PlaylistOrder.move(queue,0,-1)==queue,"invalid drop doesn't change queue");
        List<String> full=new ArrayList<>();for(int i=0;i<500;i++)full.add("t"+i);
        List<String> request=PlaylistOrder.queueRequest(full,"t450");
        check(request.get(0).equals("t450")&&request.get(1).equals("t430")&&request.subList(1,request.size()).contains("t450"),"long list starts at the clicked song without dropping it");
        check(PlaylistOrder.queueRequest(full,"t0").size()==401&&PlaylistOrder.queueRequest(full,"missing").isEmpty(),"play all caps queue, unknown song cannot play");
        System.out.println("PASS playlist model: local scope, sort, search, drag and ordered playback windows.");
    }
}
