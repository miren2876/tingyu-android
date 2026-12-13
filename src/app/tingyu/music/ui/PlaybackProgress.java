package app.tingyu.music;

/** PlaybackService and Library.Track both report milliseconds. */
final class PlaybackProgress {
    private PlaybackProgress() {}
    static long duration(long playerMillis,long catalogMillis){return playerMillis>0?playerMillis:Math.max(0,catalogMillis);}
    static int pixels(int width,long position,long duration){
        if(width<=0||position<=0||duration<=0)return 0;
        return position>=duration?width:(int)(width*((double)position/duration));
    }
}
