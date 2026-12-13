package app.tingyu.music;

public final class PlaybackProgressCheck {
    private static void equal(long actual,long expected){if(actual!=expected)throw new AssertionError(actual+" != "+expected);}
    public static void main(String[] args){
        equal(PlaybackProgress.duration(5000,200000),5000);
        equal(PlaybackProgress.duration(0,5000),5000);
        equal(PlaybackProgress.pixels(320,0,5000),0);
        equal(PlaybackProgress.pixels(320,1250,5000),80);
        equal(PlaybackProgress.pixels(320,2500,5000),160);
        equal(PlaybackProgress.pixels(320,9000,5000),320);
        equal(PlaybackProgress.pixels(320,2000,0),0);
        equal(PlaybackProgress.pixels(320,-1,5000),0);
        System.out.println("PASS: media milliseconds, short tracks, advancing progress and bounds.");
    }
}
