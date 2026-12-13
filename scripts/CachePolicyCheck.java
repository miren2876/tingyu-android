package app.tingyu.music;

/** Regression: temporary LX/MusicFree stream URLs must not be persisted as offline cache. */
public final class CachePolicyCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        check(!PlaybackService.cacheableSource("mf:js-0aaa"),"MusicFree stream must not be cached");
        check(!PlaybackService.cacheableSource("lx:js-123:wy"),"LX stream must not be cached");
        check(PlaybackService.cacheableSource("native:wy"),"native NetEase stays cacheable");
        check(PlaybackService.cacheableSource("native:qs"),"native Qishui stays cacheable");
        check(!PlaybackService.cacheableSource(null),"null source not cacheable");
        System.out.println("PASS: temporary plugin streams are not cached");
    }
}
