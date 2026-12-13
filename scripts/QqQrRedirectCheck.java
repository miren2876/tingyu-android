package app.tingyu.music;

import java.util.Arrays;

/** Exercises the WebView navigation rule on the QQ Music confirmation route. No account, QR or network I/O. */
public final class QqQrRedirectCheck {
    private static final String CHECK="https://ssl.ptlogin2.graph.qq.com/check_sig";
    private static final String JUMP="https://graph.qq.com/oauth2.0/login_jump";
    private static void require(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] args)throws Exception{
        String callback=CHECK+"?service=ptqrlogin&s_url=https%3A%2F%2Fgraph.qq.com%2Foauth2.0%2Flogin_jump";
        require(QqLogin.browserNavigation(JUMP),"original OAuth jump kept");
        if(args.length==1&&args[0].equals("baseline")){
            require(!QqLogin.browserNavigation(callback),"96 must reproduce the blocked confirmation callback");
            System.out.println("REPRODUCED: 96 accepts the final jump but refuses the preceding QQ Music confirmation endpoint");
            return;
        }
        require(QqLogin.browserNavigation(callback),"allow the official intermediate callback even before Graph publishes a new session");
        require(!QqLogin.browserNavigation(CHECK.replace("https:","http:")),"no plaintext callback");
        require(!QqLogin.browserNavigation(CHECK.replace("/check_sig",":444/check_sig")),"no arbitrary port");
        require(!QqLogin.browserNavigation(CHECK.replace("https://","https://other@")),"no userinfo");
        require(!QqLogin.browserNavigation(CHECK.replace("graph.qq.com","graph.qq.com.invalid")),"no untrusted host");
        require(!QqLogin.browserNavigation(CHECK.replace("/check_sig","/some-other-path")),"no broad expansion on callback host");
        require(!QqLogin.browserNavigation("https://graph.qq.com/oauth2.0/authorize"),"browser still cannot consume a different authorization path");
        var origins=QqLogin.class.getDeclaredField("QQ_COOKIE_PAGES");origins.setAccessible(true);
        require(Arrays.asList((String[])origins.get(null)).contains(CHECK),"same originating path can supply path-scoped official cookies after the scan");
        System.out.println("PASS: exact HTTPS QQ Music callback, unchanged trust boundaries and same-source cookie lookup");
    }
}
