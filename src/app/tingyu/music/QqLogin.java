package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** QR authorization uses only the selected provider's official challenge. No UI bridge receives credentials. */
final class QqLogin {
    static final String WX_APP="wx48db31d50e334801";
    private static final String QQ_PAGE="https://xui.ptlogin2.qq.com/cgi-bin/xlogin";
    private static final String QQ_JUMP="https://graph.qq.com/oauth2.0/login_jump";
    private static final String QQ_AUTHORIZE="https://graph.qq.com/oauth2.0/authorize";
    private static final String QQ_SHOW="https://graph.qq.com/oauth2.0/show";
    // The official scan resumes here before Graph receives its newly authorized session.
    private static final String QQ_CHECK_SIG="https://ssl.ptlogin2.graph.qq.com/check_sig";
    private static final String[] QQ_COOKIE_PAGES={QQ_AUTHORIZE,"https://graph.qq.com/",QQ_CHECK_SIG,"https://xui.ptlogin2.qq.com/"};
    private static final String QQ_CALLBACK="https://y.qq.com/portal/wx_redirect.html?login_type=1&surl=https%3A%2F%2Fy.qq.com%2F";
    private static final String WX_PAGE="https://open.weixin.qq.com/connect/qrconnect";
    private static final String WX_CALLBACK="https://y.qq.com/portal/wx_redirect.html?login_type=2&surl=https://y.qq.com/";
    private static final String WX_POLL="https://lp.open.weixin.qq.com/connect/l/qrconnect";
    private static final long LIFETIME=180_000L;
    private static final ExecutorService IO=Executors.newFixedThreadPool(2);
    private static final Pattern[] WX_UUID={Pattern.compile("connect/l/qrconnect\\?uuid=([A-Za-z0-9_-]{6,128})"),
        Pattern.compile("window\\.QRLogin\\.uuid\\s*=\\s*\"([A-Za-z0-9_-]{6,128})\""),Pattern.compile("/connect/qrcode/([A-Za-z0-9_-]{6,128})")};
    private static final Pattern WX_STATUS=Pattern.compile("\\bwx_errcode\\s*=\\s*['\"]?(\\d{3})(?![0-9])");
    private static final Pattern WX_CODE=Pattern.compile("\\bwx_code\\s*=\\s*['\"]([A-Za-z0-9_-]{4,256})['\"]");

    private final Activity activity;
    private final boolean wechat;
    private final QqMobileLogin.Verify verify;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final MiuixSheet dialog;
    private final FrameLayout qr;
    private final TextView status;
    private volatile int generation;
    private long deadline;
    private boolean exchanging;
    private volatile boolean qqOfficialVisible;
    private WebView browser;
    private FrameLayout qqCover;
    private ImageView qrPicture;
    private String qqState="",qqActor="";
    private final Set<String> priorQqKeys=new HashSet<>();

    static MiuixSheet show(Activity activity,boolean wechat,QqMobileLogin.Verify verify){return new QqLogin(activity,wechat,verify).dialog;}
    private QqLogin(Activity activity,boolean wechat,QqMobileLogin.Verify verify){
        this.activity=activity;this.wechat=wechat;this.verify=verify;
        int pad=dp(16);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(activity);help.setText(wechat?"用微信「扫一扫」后确认授权。二维码可以截图，请勿转发。":"用 QQ 扫码并确认授权。二维码可以截图，请勿转发。");body.addView(help);
        qr=new FrameLayout(activity);body.addView(qr,new LinearLayout.LayoutParams(-1,dp(wechat?220:260)));
        status=new TextView(activity);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
        MiuixSheet.Builder builder=new MiuixSheet.Builder(activity).setTitle(wechat?"QQ 音乐 · 微信扫码":"QQ 音乐 · QQ 扫码").setView(body)
            .setPositiveButton("刷新二维码",null).setNegativeButton("关闭",null);
        if(!wechat)builder.setNeutralButton("官方页面",null);
        dialog=builder.create();
        dialog.setOnDismissListener(d->closeAttempt());dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->start());
        if(!wechat)dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->showOfficialQq());
        start();
    }
    private int dp(int value){return (int)(value*activity.getResources().getDisplayMetrics().density+.5f);}
    private void closeAttempt(){generation++;main.removeCallbacksAndMessages(null);protectQr();destroyBrowser();qr.removeAllViews();qrPicture=null;qqCover=null;qqState=qqActor="";priorQqKeys.clear();}
    private void protectQr(){
        dialog.setQrCapture(false);
        if(qrPicture!=null)qrPicture.setImageDrawable(null);
    }
    private void destroyBrowser(){WebView old=browser;browser=null;if(old!=null){qr.removeView(old);old.stopLoading();old.destroy();}}
    private boolean active(int run){return run==generation;}
    private void start(){
        closeAttempt();int run=generation;qqOfficialVisible=false;exchanging=false;deadline=SystemClock.elapsedRealtime()+LIFETIME;
        qr.getLayoutParams().height=dp(wechat?220:380);qr.requestLayout();
        status.setText("正在获取二维码…");
        main.postDelayed(()->{if(active(run)&&!exchanging)fail("二维码已过期，请刷新后重扫。");},LIFETIME);
        if(wechat)loadWechat(run);else try{loadQq(run);}catch(IOException|RuntimeException e){fail("无法打开 QQ 扫码页，可刷新重试。");}
    }
    private void fail(String message){closeAttempt();status.setText(message);}
    private void loadQq(int run)throws IOException{
        CookieManager jar=CookieManager.getInstance();rememberQqCookies(jar);
        WebView view=new WebView(activity);browser=view;
        view.setFocusable(false);view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
        settings.setUserAgentString(QqMusic.BROWSER_UA);settings.setUseWideViewPort(true);settings.setLoadWithOverviewMode(true);
        jar.setAcceptThirdPartyCookies(view,true);
        view.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                if(!active(run)||qqOfficialVisible||!"GET".equals(r.getMethod())||!qqQrResource(r.getUrl().toString()))return null;
                WebResourceResponse response=qqImage(run,w,r.getUrl().toString(),jar);
                if(response==null)main.post(()->{if(active(run)&&browser==w&&qqCover!=null)showOfficialQq();});
                return response;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){
                if(!active(run)||browser!=w)return true;
                String url=r.getUrl().toString();
                if(qqState.isEmpty())return !browserNavigation(url);
                if(sameEndpoint(url,QQ_CALLBACK)){
                    if(r.isForMainFrame())main.post(()->finishQqAuthorization(run,url,jar));
                    return true;
                }
                return !qqAuthorizationPage(url)&&(r.isForMainFrame()||!browserNavigation(url));
            }
            @Override public void onPageCommitVisible(WebView w,String url){
                if(active(run)&&browser==w&&sameEndpoint(url,QQ_SHOW))status.setText("用 QQ 扫码；如果官方页面要求确认，请在页面内完成。");
            }
            @Override public void onReceivedError(WebView w,WebResourceRequest request,WebResourceError error){
                if(active(run)&&browser==w&&!qqState.isEmpty()&&request.isForMainFrame())
                    main.post(()->{if(active(run)&&browser==w&&!qqState.isEmpty())fail("无法打开 QQ 官方授权页，可刷新重试。");});
            }
        });
        qr.addView(view,new FrameLayout.LayoutParams(-1,-1));
        view.setFocusableInTouchMode(true);view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
        qqState=UUID.randomUUID().toString();view.loadUrl(qqAuthorizationUrl(qqState));
        watchQq(run,view,jar);
    }
    private void rememberQqCookies(CookieManager jar){
        for(String url:QQ_COOKIE_PAGES){
            String key=QqMusic.cookie(jar.getCookie(url),"p_skey");if(!key.isEmpty())priorQqKeys.add(key);
        }
    }
    private void watchQq(int run,WebView view,CookieManager jar){
        if(!active(run)||browser!=view||exchanging||SystemClock.elapsedRealtime()>=deadline)return;
        String actor=QqMusic.userId(freshQqPassport(jar.getCookie(QQ_AUTHORIZE),priorQqKeys));
        if(qqActor.isEmpty()&&!actor.isEmpty()){
            qqActor=actor;showOfficialQq();status.setText("已收到本次扫码，等待 QQ 官方页面完成授权…");
        }
        main.postDelayed(()->watchQq(run,view,jar),600);
    }
    private void showOfficialQq(){
        qqOfficialVisible=true;protectQr();
        if(qqCover!=null){qr.removeView(qqCover);qqCover=null;qrPicture=null;}
        qr.getLayoutParams().height=dp(380);qr.requestLayout();
    }
    static boolean qqQrResource(String address){
        return sameEndpoint(address,"https://xui.ptlogin2.qq.com/ssl/ptqrshow")||sameEndpoint(address,"https://ssl.ptlogin2.qq.com/ptqrshow");
    }
    private WebResourceResponse qqImage(int run,WebView view,String address,CookieManager jar){
        HttpsURLConnection request=null;
        try{
            android.net.Uri image=android.net.Uri.parse(address);
            if(!"716027609".equals(image.getQueryParameter("appid")))return null;
            request=(HttpsURLConnection)URI.create(address).toURL().openConnection();
            request.setInstanceFollowRedirects(false);request.setConnectTimeout(5000);request.setReadTimeout(5000);request.setUseCaches(false);
            request.setRequestProperty("Referer",QQ_PAGE);request.setRequestProperty("User-Agent",QqMusic.BROWSER_UA);
            String cookie=jar.getCookie(address);if(cookie!=null&&!cookie.isEmpty())request.setRequestProperty("Cookie",cookie);
            if(request.getResponseCode()!=200)return null;
            byte[] bytes;try(InputStream in=request.getInputStream()){bytes=LyricsLookup.readBounded(in,128*1024);}
            BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;BitmapFactory.decodeByteArray(bytes,0,bytes.length,bounds);
            String type=bounds.outMimeType;
            if(type==null||!type.matches("image/(png|jpeg|gif|webp)")||bounds.outWidth<32||bounds.outWidth>1024||bounds.outWidth!=bounds.outHeight||!active(run))return null;
            Bitmap bitmap=BitmapFactory.decodeByteArray(bytes,0,bytes.length);if(bitmap==null)return null;
            String signature="";
            for(java.util.Map.Entry<String,java.util.List<String>> header:request.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(header.getKey())&&header.getValue()!=null)
                for(String line:header.getValue())if(line.startsWith("qrsig=")&&line.length()<4096){signature=line;break;}
            String installed=QqMusic.cookie(signature,"qrsig");
            if(!installed.matches("[!-~]{8,512}")||!active(run))return null;
            // Return the identical response to Chromium so its polling and the visible code have one challenge.
            jar.setCookie(address,signature);
            if(!installed.equals(QqMusic.cookie(jar.getCookie(address),"qrsig")))return null;
            main.post(()->{if(active(run)&&installed.equals(QqMusic.cookie(jar.getCookie(address),"qrsig")))showQqCode(run,view,bitmap);});
            return new WebResourceResponse(type,null,200,"OK",java.util.Collections.singletonMap("Cache-Control","no-store"),new ByteArrayInputStream(bytes));
        }catch(IOException|RuntimeException ignored){return null;}
        finally{if(request!=null)request.disconnect();}
    }
    private void showQqCode(int run,WebView view,Bitmap bitmap){
        if(!active(run)||view!=browser||exchanging||qqOfficialVisible||qqState.isEmpty())return;
        if(qqCover==null){
            qqCover=new FrameLayout(activity);qqCover.setBackgroundColor(android.graphics.Color.WHITE);qqCover.setClickable(true);
            qr.addView(qqCover,new FrameLayout.LayoutParams(-1,-1));
            qrPicture=new ImageView(activity);qrPicture.setContentDescription("腾讯官方 QQ 授权二维码");qrPicture.setScaleType(ImageView.ScaleType.FIT_CENTER);
            int edge=dp(10);qrPicture.setPadding(edge,edge,edge,edge);
            qqCover.addView(qrPicture,new FrameLayout.LayoutParams(dp(252),dp(252),android.view.Gravity.CENTER));
        }
        qr.getLayoutParams().height=dp(260);qr.requestLayout();qrPicture.setImageBitmap(bitmap);
        status.setText("请扫这张 QQ 官方授权码。仅展示二维码时可以截图。");dialog.setQrCapture(true);
    }
    private void finishQqAuthorization(int run,String url,CookieManager jar){
        if(!active(run)||qqState.isEmpty())return;
        final String code;
        try{
            String actor=QqMusic.userId(freshQqPassport(jar.getCookie(QQ_AUTHORIZE),priorQqKeys));
            code=confirmedQqCode(url,qqState,qqActor.isEmpty()?actor:qqActor,actor);
            qqActor=actor;
        }catch(IOException|IllegalArgumentException invalid){fail("QQ 回跳未匹配本次扫码，请刷新重试。");return;}
        String confirmedActor=qqActor;exchanging=true;qqState=qqActor="";protectQr();destroyBrowser();
        status.setText("QQ 已授权，正在建立 QQ 音乐会话…");
        IO.execute(()->{
            if(!active(run))return;
            try{complete(run,QqMusic.exchangeWebQr(false,code,"p_uin="+confirmedActor));}
            catch(Exception ignored){main.post(()->{if(active(run))fail("QQ 已授权，但 QQ 音乐未建立登录会话，请刷新重扫。");});}
        });
    }
    static String freshQqPassport(String raw,Set<String> existing){
        String key=QqMusic.cookie(raw,"p_skey");
        if(!key.matches("[!-~]{8,4096}")||existing.contains(key))return "";
        String owner=QqMusic.cookie(raw,"p_uin");
        if(owner.matches("o?0*[1-9][0-9]{0,18}")){
            String uin=QqMusic.cookie(raw,"uin");
            String extra=owner.replaceFirst("^o?0*","").equals(uin.replaceFirst("^o?0*",""))?"; uin="+uin:"";
            return "p_skey="+key+"; p_uin="+owner+extra;
        }
        owner=QqMusic.cookie(raw,"uin");
        return owner.matches("o?0*[1-9][0-9]{0,18}")?"p_skey="+key+"; uin="+owner:"";
    }
    private void loadWechat(int run){
        IO.execute(()->{
            if(!active(run))return;
            try{
                String state=UUID.randomUUID().toString();
                String page=text(WX_PAGE+"?"+form("appid",WX_APP,"redirect_uri",WX_CALLBACK,"response_type","code","scope","snsapi_login","state",state,
                    "href","https://y.qq.com/mediastyle/music_v17/src/css/popup_wechat.css#wechat_redirect"),"https://y.qq.com/",8000,192*1024);
                if(!active(run))return;
                String uuid=wxUuid(page);if(uuid.isEmpty())throw new IOException("No official QR identifier");
                byte[] bytes=read("https://open.weixin.qq.com/connect/qrcode/"+uuid,WX_PAGE,8000,128*1024);
                Bitmap image=BitmapFactory.decodeByteArray(bytes,0,bytes.length);if(image==null)throw new IOException("No QR image");
                main.post(()->{
                    if(!active(run))return;
                    qrPicture=new ImageView(activity);qrPicture.setScaleType(ImageView.ScaleType.FIT_CENTER);
                    qrPicture.setContentDescription("微信授权 QQ 音乐二维码");qrPicture.setImageBitmap(image);qr.addView(qrPicture,new FrameLayout.LayoutParams(-1,-1));
                    dialog.setQrCapture(true);status.setText("等待微信扫码…");pollWechat(run,uuid);
                });
            }catch(Exception ignored){main.post(()->{if(active(run))fail("未取得微信二维码，请刷新重试。");});}
        });
    }
    private void pollWechat(int run,String uuid){
        if(!active(run)||exchanging)return;
        if(SystemClock.elapsedRealtime()>=deadline){fail("二维码已过期，请刷新后重扫。");return;}
        IO.execute(()->{
            if(!active(run))return;
            try{
                String reply=text(WX_POLL+"?"+form("uuid",uuid,"_",String.valueOf(System.currentTimeMillis())),WX_PAGE,35000,24*1024);
                int result=wxStatus(reply);String code=wxCode(reply);
                main.post(()->{
                    if(!active(run))return;
                    if(result==408||result==404){
                        status.setText(result==404?"已扫码，请在微信中确认。":"等待微信扫码…");
                        main.postDelayed(()->pollWechat(run,uuid),800);return;
                    }
                    if(result==405&&!code.isEmpty()){
                        exchanging=true;protectQr();status.setText("微信已确认，正在核验 QQ 音乐账号…");
                        IO.execute(()->{
                            if(!active(run))return;
                            try{complete(run,QqMusic.exchangeWebQr(true,code));}
                            catch(Exception ignored){main.post(()->{if(active(run))fail("微信授权未通过 QQ 音乐核验，请刷新重扫。");});}
                        });return;
                    }
                    fail(result==402?"二维码已过期，请刷新后重扫。":result==403?"已取消微信授权，可刷新重试。":"微信未返回有效授权，请刷新重试。");
                });
            }catch(Exception ignored){main.post(()->{if(active(run))fail("微信扫码连接未完成，请刷新重试。");});}
        });
    }
    private void complete(int run,String session){main.post(()->{
        if(active(run))verify.accept(session,()->active(run),ok->{
            if(active(run)){if(ok)dialog.dismiss();else fail("平台未确认登录，原账号未改动。");}
        });
    });}

    static boolean validCode(String code){return code!=null&&code.matches("[A-Za-z0-9_-]{4,256}");}
    static String wxUuid(String page){for(Pattern p:WX_UUID){Matcher m=p.matcher(page);if(m.find())return m.group(1);}return "";}
    static int wxStatus(String reply){Matcher found=WX_STATUS.matcher(reply);return found.find()?Integer.parseInt(found.group(1)):-1;}
    static String wxCode(String reply){Matcher found=WX_CODE.matcher(reply);return wxStatus(reply)==405&&found.find()?found.group(1):"";}
    static boolean browserNavigation(String address){
        try{
            URI u=URI.create(address);if(!secure(u))return false;String host=u.getHost();
            return "xui.ptlogin2.qq.com".equals(host)||"ssl.ptlogin2.qq.com".equals(host)||"ptlogin2.qq.com".equals(host)
                ||sameEndpoint(address,QQ_CHECK_SIG)||sameEndpoint(address,QQ_JUMP);
        }catch(IllegalArgumentException e){return false;}
    }
    private static boolean secure(URI u){return "https".equals(u.getScheme())&&u.getHost()!=null&&u.getRawUserInfo()==null&&(u.getPort()<0||u.getPort()==443);}
    private static boolean sameEndpoint(String actual,String expected){
        if(actual==null)return false;
        try{URI a=URI.create(actual),b=URI.create(expected);return secure(a)&&b.getHost().equals(a.getHost())&&b.getPath().equals(a.getPath());}
        catch(IllegalArgumentException e){return false;}
    }
    static String callbackCode(String location,String state)throws IOException{
        if(location==null||!sameEndpoint(location,QQ_CALLBACK))throw new IOException("Incorrect QQ OAuth callback");
        String query=URI.create(location).getRawQuery();String code=null,returned=null;
        for(String pair:query==null?new String[0]:query.split("&")){
            String[] kv=pair.split("=",2);if(kv.length!=2)continue;
            if("code".equals(kv[0])){if(code!=null)throw new IOException("Duplicate code");code=URLDecoder.decode(kv[1],"UTF-8");}
            if("state".equals(kv[0])){if(returned!=null)throw new IOException("Duplicate state");returned=URLDecoder.decode(kv[1],"UTF-8");}
        }
        if(state.isEmpty()||!state.equals(returned)||!validCode(code))throw new IOException("QQ OAuth authorization did not match this attempt");
        return code;
    }
    static boolean qqAuthorizationPage(String url){return sameEndpoint(url,QQ_AUTHORIZE)||sameEndpoint(url,QQ_SHOW)||sameEndpoint(url,QQ_JUMP);}
    static String qqAuthorizationUrl(String state)throws IOException{
        return QQ_SHOW+"?"+form("which","Login","display","pc","response_type","code","client_id","100497308","redirect_uri",QQ_CALLBACK,
            "scope","get_user_info","state",state);
    }
    static String confirmedQqCode(String url,String state,String scannedActor,String currentActor)throws IOException{
        if(scannedActor.isEmpty()||!scannedActor.equals(currentActor))throw new IOException("QQ authorization account changed");
        return callbackCode(url,state);
    }
    private static String form(String... parts)throws IOException{
        StringBuilder result=new StringBuilder();
        for(int i=0;i<parts.length;i+=2){if(i>0)result.append('&');result.append(PlatformCatalog.enc(parts[i])).append('=').append(PlatformCatalog.enc(parts[i+1]));}
        return result.toString();
    }
    private static HttpsURLConnection open(String url,String referer,int timeout)throws IOException{
        URI target=URI.create(url);String host=target.getHost(),path=target.getPath();
        if(!secure(target)||!("open.weixin.qq.com".equals(host)&&(path.equals("/connect/qrconnect")||path.matches("/connect/qrcode/[A-Za-z0-9_-]{6,128}"))
            ||"lp.open.weixin.qq.com".equals(host)&&path.equals("/connect/l/qrconnect")))throw new IOException("Unexpected login destination");
        HttpsURLConnection conn=(HttpsURLConnection)target.toURL().openConnection();conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(6500);conn.setReadTimeout(timeout);conn.setRequestProperty("Referer",referer);conn.setRequestProperty("User-Agent",QqMusic.BROWSER_UA);return conn;
    }
    private static byte[] read(String url,String referer,int timeout,int limit)throws IOException{
        HttpsURLConnection conn=open(url,referer,timeout);
        try{
            if(conn.getResponseCode()!=200)throw new IOException("Official QR endpoint returned an error");
            try(InputStream in=conn.getInputStream()){return LyricsLookup.readBounded(in,limit);}
        }finally{conn.disconnect();}
    }
    private static String text(String url,String referer,int timeout,int limit)throws IOException{return new String(read(url,referer,timeout,limit),StandardCharsets.UTF_8);}
}
