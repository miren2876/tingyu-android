package app.tingyu.music;

/** The native account screen never derives an association from opening a platform website. */
final class AccountAuthorizationPolicy {
    private AccountAuthorizationPolicy(){}
    static boolean nativeQr(String platform){return "netease".equals(platform);}
    static String website(String platform){
        if("netease".equals(platform))return "https://music.163.com/";
        if("qq".equals(platform))return "https://y.qq.com/";
        if("qishui".equals(platform))return "https://www.qishui.com/";
        return "";
    }
    static boolean personalTracks(String platform,String kind){return "qishui".equals(platform)&&("liked".equals(kind)||"recent".equals(kind));}
    static String personalTitle(String kind){return "recent".equals(kind)?"汽水 · 最近播放":"汽水 · 我喜欢的";}
}
