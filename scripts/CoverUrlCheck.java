package app.tingyu.music;

import java.util.Collections;

/** Regression: plugin cover hosts (gtimg/douyinpic) must not be filtered by the plugin's API host list. */
public final class CoverUrlCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        String gtimg="https://y.gtimg.cn/music/photo_new/T002R800x800M000001uaPM93kxk1R.jpg";
        String douyin="https://p3-luna.douyinpic.com/img/tos-cn-v-2774c002/abc~noop.image";
        check(PublicHttps.parse(gtimg,null)!=null,"QQ cover host rejected");
        check(PublicHttps.parse(douyin,null)!=null,"Qishui cover host rejected");
        try{PublicHttps.parse(gtimg,Collections.singleton("media.example.com"));throw new AssertionError("plugin host list should not accept a cover host");}
        catch(java.io.IOException expected){}
        System.out.println("PASS: plugin covers parse outside the API host allowlist");
    }
}
