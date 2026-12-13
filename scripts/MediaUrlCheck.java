package app.tingyu.music;

import java.net.URI;

/** Regression: Qishui MP4 music-video URLs carry an mp4a audio track and must stay playable. */
public final class MediaUrlCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        check(PlaybackResolver.playableMediaUrl(URI.create("https://v95-se-zjwztc-luna.douyinvod.com/63446/video/tos/cn/tos-cn-ve-2774/abc/")),"MP4 music-video URL must be allowed");
        check(PlaybackResolver.playableMediaUrl(URI.create("https://m801.music.126.net/2026/abc.flac")),"ordinary audio kept");
        check(!PlaybackResolver.playableMediaUrl(URI.create("file:///etc/passwd")),"non-http scheme rejected");
        check(!PlaybackResolver.playableMediaUrl(null),"null rejected");
        System.out.println("PASS: MP4 music-video and audio URLs accepted; unsafe schemes rejected");
    }
}
