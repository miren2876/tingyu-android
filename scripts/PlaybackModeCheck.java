package app.tingyu.music;

import java.util.Random;

class PlaybackModeCheck {
    public static void main(String[] unused) {
        PlaybackMode m = PlaybackMode.fromKey(null);
        for (String key : new String[]{"all", "one", "shuffle", "order", "all"}) {
            check(m.key.equals(key), "mode cycle " + key);
            m = m.next();
        }
        Random r = new Random(42);
        check(PlaybackMode.ORDER.trackIndex(2, 3, 1, true, r) == -1, "sequential playback stops at end");
        check(PlaybackMode.ALL.trackIndex(2, 3, 1, true, r) == 0, "list loop wraps");
        check(PlaybackMode.ONE.trackIndex(1, 3, 1, true, r) == 1, "single repeat retains track");
        check(PlaybackMode.ONE.trackIndex(1, 3, 1, false, r) == 2, "manual skip remains available");
        for (int i = 0; i < 12; i++) check(PlaybackMode.SHUFFLE.trackIndex(1, 3, 1, true, r) != 1, "shuffle picks a different track");
        check(LyricsLookup.localScore("歌手 - 歌名.LRC", "别名", "歌名", "歌手") == 2, "artist and title match");
        check(LyricsLookup.localScore("取自音频名.lrc", "取自音频名", "歌名", "歌手") == 3, "audio basename takes priority");
        check(LyricsLookup.localScore("歌名.txt", "歌名", "歌名", "歌手") == 0, "only lyrics files match");
        check(LyricsLookup.decode("[00:01]歌词".getBytes(java.nio.charset.Charset.forName("GB18030"))).equals("[00:01]歌词"), "legacy lyric encoding");
        check(LyricsLookup.baseTitle("Song (Live).mp3").equals("song"),"candidate lookup strips version, not automatic apply");
        check(!LyricsLookup.automatic("Song (Live)","Artist",190000,"Song","Artist",190),"different versions never auto apply");
        check(!LyricsLookup.automatic("Song","Artist",190000,"Song","Other",190),"different artists never auto apply");
        check(!LyricsLookup.automatic("Song","未知歌手",190000,"Song","Band",190),"unknown artist requires choice");
        check(LyricsLookup.automatic(" Song ","Artist",190000,"Song","artist",192),"same version can auto apply");
        try {
            check(!PublicHttps.publicAddress(java.net.InetAddress.getByName("127.0.0.1")),"loopback blocked");
            check(!PublicHttps.publicAddress(java.net.InetAddress.getByName("100.64.0.1")),"shared LAN blocked");
            check(!PublicHttps.publicAddress(java.net.InetAddress.getByName("fc00::1")),"ULA blocked");
            check(PublicHttps.parse("https://media.example.com/song.mp3",java.util.Collections.singleton("media.example.com")).getPort()==-1,"allowed HTTPS public syntax");
            try {PublicHttps.parse("https://else.othersite.org/x",java.util.Collections.singleton("media.example.com"));throw new AssertionError("unapproved host");}catch(java.io.IOException expected){}
            check(PlatformCatalog.idInLink(java.net.URI.create("https://music.163.com/#/playlist?id=3778678")).equals("3778678"),"网易云分享路由识别");
            check(PlatformCatalog.idInLink(java.net.URI.create("https://qishui.douyin.com/playlist/7205556248284053541")).equals("7205556248284053541"),"汽水 ID 保持精度");
            check(PlatformCatalog.idInLink(java.net.URI.create("https://music.163.com/song?id=99")).isEmpty(),"拒绝把歌曲误当歌单");
            check(PlatformCatalog.sharePlatform("music.163.com.example.org").isEmpty(),"拒绝相似域");
            check(PlatformCatalog.timeLyrics("[1067,430]<0,200,0>測<200,230,0>試").equals("[00:01.067]測試"),"KRC 转标准行字幕");
            check(PlatformAccounts.filterSession("qishui","sessionid=fake-fixture; unrelated=discard").equals("sessionid=fake-fixture"),"会话只按平台白名单转发");
            try {PlatformAccounts.filterSession("netease","sessionid=fake-fixture");throw new AssertionError("跨平台会话未拒绝");}catch(java.io.IOException expected){}
            check(PlatformAccounts.filterSession("qq","uin=o00123; qm_keyst=fixture; sessionid=blocked").equals("uin=o00123; qm_keyst=fixture"),"QQ cookies stay scoped");
            check(QqMusic.userId("uin=o00123").equals("123"),"QQ web user ID normalized");
            check(!PlatformAccounts.hasSession("qq","uin=123; sessionid=other"),"QQ number alone is not login");
            check(PlatformAccounts.loginHost("qq","graph.qq.com")&&!PlatformAccounts.loginHost("qq","graph.qq.com.evil.example"),"official QQ login navigation only");
            check(PlatformCatalog.idInLink(java.net.URI.create("https://y.qq.com/n/ryqq_v2/playlist/7843129912")).equals("7843129912"),"QQ playlist route");
            check(PlatformCatalog.trackId("qq","002aUAVO1yYq5g")&&!PlatformCatalog.trackId("qq","1234"),"QQ native track ID");
        } catch(java.io.IOException e){throw new AssertionError(e);}
        check(SourcePlugins.detectProtocol("const { EVENT_NAMES, request, env } = globalThis.lx;").equals("lx"),"LX global destructuring auto-detected");
        check(SourcePlugins.detectProtocol("module.exports = {search(){}};").equals("musicfree"),"MusicFree remains recognized");
        // A real source declares its own API hosts; without them every request is refused as an unapproved domain.
        String declared = "const URL_CONFIG={domains:{primary:'yy1.zddyr.top',middle:'zrcdy.dpdns.org',backup:'yy.zddyr.top'},"
            + "paths:{gdApi:'/api.php'}};const u=`https://${URL_CONFIG.domains.primary}/lx/api/`;"
            + "request('https://music-api.gdstudio.xyz/api.php?types=url',{});import('./lib/index.js');const a='index.js';";
        java.util.Set<String> found = SourcePlugins.declaredHosts(declared);
        check(found.contains("yy1.zddyr.top"), "quoted API host is declared automatically");
        check(found.contains("music-api.gdstudio.xyz"), "https:// API host is declared automatically");
        check(found.contains("zrcdy.dpdns.org") && found.contains("yy.zddyr.top"), "every configured fallback host is kept");
        check(!found.contains("index.js"), "a script filename is not a domain");
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 30; i++) many.append("'api").append(i).append(".example.com',");
        check(SourcePlugins.declaredHosts(many.toString()).size() == SourcePlugins.MAX_HOSTS, "declared hosts stop at the cap");
        check(SourcePlugins.declaredHosts("https://only.example.com/x").size() == 1, "plain https URL still yields its host");
        check(SourcePlugins.declaredHosts("").isEmpty(), "empty script declares nothing");
        try {
            StringBuilder overflow = new StringBuilder();
            for (int i = 0; i < SourcePlugins.MAX_HOSTS + 1; i++) overflow.append(" h").append(i).append(".example.com");
            PublicHttps.hosts(overflow.toString());
            throw new AssertionError("host list above the cap must be refused");
        } catch (java.io.IOException expected) {}
        try {
            check(PublicHttps.parse("https://media.example.com/a.mp3", SourcePlugins.declaredHosts("'media.example.com'")).getHost().equals("media.example.com"),
                "declared host satisfies the request allow-list");
        } catch (java.io.IOException e) { throw new AssertionError(e); }
        check(TrackCredits.local("Singer - Song.flac","Singer - Song","<unknown>",null)[0].equals("Song"),"separate filename title");
        check(TrackCredits.local("Singer - Song.flac","Tagged song","Tagged artist","Other album artist")[1].equals("Tagged artist"),"tagged artist beats filename");
        check(PlatformCatalog.approvedMedia("https://m123.music.126.net/song.mp3?opaque=fixture"),"approved CDN HTTPS");
        check(!PlatformCatalog.approvedMedia("https://m123.music.126.net.example.org/song.mp3"),"reject deceptive CDN suffix");
        check(QrMatrix.encode("https://music.163.com/login?codekey=01234567-89ab-cdef-0123-456789abcdef").length==37,"v5 QR dimensions");
        check("wy".equals(SourcePlugins.lxPlatform("netease"))&&"qs".equals(SourcePlugins.lxPlatform("qishui"))&&SourcePlugins.lxPlatform("file").isEmpty(),"only compatible platform tracks get sent to LX");
        String merged=NeteaseLogin.mergeCookies("NMTID=challenge; unknown=skip","MUSIC_U=body; __csrf=fixture","NMTID=newer; expires=never");
        check(merged.equals("NMTID=newer; MUSIC_U=body; __csrf=fixture"),"QR carries first-party challenge cookie and keeps body session");
        check(NeteaseLogin.mergeCookies("NMTID=abc\r\nCookie: MUSIC_U=bad").isEmpty(),"no injected headers");
        check(PlatformCatalog.publicMedia("https://media.example.com/a.mp3"),"CDN domain accepted without DNS lookup");
        check(!PlatformCatalog.publicMedia("https://127.0.0.1/a.mp3"),"loopback literal rejected");
        check(PlatformCatalog.publicMedia("http://media.example.com/a.mp3"),"cleartext CDN media accepted (Android blocks it otherwise)");
        check(PlatformCatalog.approvedMedia("http://m701.music.126.net/x.mp3"),"NetEase CDN http URL accepted");
        check(!PlatformCatalog.approvedMedia("http://evil.example.org/x.mp3"),"non-NetEase media host rejected");
        java.util.Set<String> sibling=new java.util.HashSet<>();sibling.add("music-api.gdstudio.xyz");
        check(PublicHttps.allowedHost("music.gdstudio.xyz",sibling),"sibling CDN subdomain allowed when the API host is declared");
        check(!PublicHttps.allowedHost("evil-gdstudio.xyz",sibling),"look-alike domain still rejected");
        check(!PublicHttps.allowedHost("music.othersite.xyz",sibling),"unrelated domain still rejected");
        try{check(PublicHttps.parse("http://music-api.example.com/api.php",null)!=null,"script API accepts plain http on an allowlisted host");}catch(java.io.IOException e){throw new AssertionError("plain http API rejected: "+e.getMessage());}
        try{PublicHttps.parse("http://user:pass@music-api.example.com/a.mp3",null);throw new AssertionError("credentials in a script URL must be rejected");}catch(java.io.IOException expected){}
        java.util.Set<String> onlyMedia=new java.util.HashSet<>();onlyMedia.add("media.example.com");
        try{PublicHttps.parse("http://music-api.othersite.org/a.mp3",onlyMedia);throw new AssertionError("host outside the allowlist must be rejected");}catch(java.io.IOException expected){}
        check(SourceSandbox.cancels(SourceSandbox.PLAY,SourceSandbox.PLAY),"a play cancel hits the play job");
        check(!SourceSandbox.cancels(SourceSandbox.SEARCH,SourceSandbox.PLAY),"stopping playback must not cancel a running search");
        check(!SourceSandbox.cancels(SourceSandbox.INSPECT,SourceSandbox.PLAY),"import inspection is not a play job");
        check(!SourceSandbox.cancels(SourceSandbox.LYRIC,SourceSandbox.PLAY),"a script lyric fetch survives the track change");
        check(!SourceSandbox.cancels(null,SourceSandbox.PLAY)&&!SourceSandbox.cancels(SourceSandbox.PLAY,""),"nothing to cancel when no tag matches");
        check(PlatformAccounts.sessionGone(new PlatformCatalog.Rejected("refused")),"a 401/403 drops the verified state");
        check(!PlatformAccounts.sessionGone(new java.io.IOException("平台接口返回 HTTP 502。")),"a gateway error keeps the last login");
        check(!PlatformAccounts.sessionGone(new java.net.SocketTimeoutException("timeout")),"a timeout keeps the last login");
        System.out.println("PASS: playback, provider URL policy, LX routing, metadata and QR session handling.");
    }
    private static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }
}
