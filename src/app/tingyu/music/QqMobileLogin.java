package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Official mobile QR, isolated from the normal UI and plugin WebViews. */
final class QqMobileLogin {
    interface Verify { void accept(String session,BooleanSupplier active,Consumer<Boolean> done); }
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String ORIGIN="https://tingyu-qq-auth.invalid/";
    private final Activity activity;
    private final Verify verify;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final LinearLayout body;
    private final TextView status;
    private final ImageView image;
    private final AlertDialog dialog;
    private WebView transport;
    private volatile int generation;
    private long deadline;

    static AlertDialog show(Activity activity,Verify verify){return new QqMobileLogin(activity,verify).dialog;}
    private QqMobileLogin(Activity activity,Verify verify){
        this.activity=activity;this.verify=verify;
        body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        float density=activity.getResources().getDisplayMetrics().density;
        int pad=(int)(16*density);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(activity);help.setText("用另一台设备的 QQ 音乐 App 扫码，并在官方页面确认授权。");body.addView(help);
        image=new ImageView(activity);image.setContentDescription("QQ 音乐手机客户端扫码授权二维码");image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        body.addView(image,new LinearLayout.LayoutParams(-1,(int)(220*density)));
        status=new TextView(activity);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
        dialog=new AlertDialog.Builder(activity).setTitle("QQ 音乐 · 手机扫码登录").setView(body)
            .setPositiveButton("刷新二维码",null).setNegativeButton("关闭",null).create();
        dialog.setOnDismissListener(d->{generation++;main.removeCallbacksAndMessages(null);destroyTransport();});
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->start());start();
    }
    private boolean current(int run){return generation==run&&dialog.isShowing();}
    private void start(){
        int run=++generation;main.removeCallbacksAndMessages(null);destroyTransport();image.setImageDrawable(null);
        status.setText("正在申请手机版二维码…");
        IO.execute(()->{
            try{
                JSONObject reply=QqMusic.mobileQr();String qrId=reply.getString("qrcodeID");
                Bitmap qr=QishuiLogin.decodeQr(reply.optString("qrcode"));if(qr==null)throw new IOException("No QR image");
                long secs=reply.optLong("expiresIn",180);if(secs>15000)secs/=1000;
                long expiry=SystemClock.elapsedRealtime()+Math.min(300,Math.max(15,secs))*1000;
                String js;
                try(InputStream in=activity.getAssets().open("web/sandbox/qq-mobile-qr.js")){
                    js=new String(LyricsLookup.readBounded(in,32768),StandardCharsets.UTF_8);
                }
                main.post(()->{if(current(run)){deadline=expiry;openTransport(run,qrId,qr,js);}});
            }catch(Exception e){main.post(()->{if(current(run))fail("QQ 音乐没有返回可用的手机版二维码。可刷新重试。");});}
        });
    }
    private void openTransport(int run,String qrId,Bitmap qr,String js){
        try{
            WebView web=new WebView(activity);transport=web;
            WebSettings cfg=web.getSettings();cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(false);
            cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);cfg.setSupportMultipleWindows(false);
            cfg.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);cfg.setCacheMode(WebSettings.LOAD_NO_CACHE);
            CookieManager.getInstance().setAcceptThirdPartyCookies(web,false);
            web.setVisibility(View.INVISIBLE);body.addView(web,new LinearLayout.LayoutParams(1,1));
            web.setWebViewClient(new WebViewClient(){
                private boolean started;
                @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return true;}
                @Override public WebResourceResponse shouldInterceptRequest(WebView w,WebResourceRequest r){
                    return ORIGIN.equals(r.getUrl().toString())?null:new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onPageFinished(WebView w,String url){
                    if(started||!current(run)||transport!=w||!ORIGIN.equals(url))return;
                    started=true;
                    String client=UUID.randomUUID().toString().replace("-","");
                    w.evaluateJavascript("window.tingyuQrTransport.start("+JSONObject.quote(qrId)+","+JSONObject.quote(client)+")",ignored->poll(run,qrId,qr));
                }
            });
            status.setText("正在连接 QQ 音乐扫码服务…");
            web.loadDataWithBaseURL(ORIGIN,"<!doctype html><meta charset=utf-8><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; connect-src wss://mu.y.qq.com; script-src 'unsafe-inline'; base-uri 'none'; form-action 'none'\"><script>"+js+"</script>","text/html","UTF-8",ORIGIN);
            main.postDelayed(()->{if(current(run)&&transport==web&&image.getDrawable()==null)fail("扫码连接未建立，请刷新二维码。");},14000);
        }catch(RuntimeException e){fail("无法打开安全扫码连接。可刷新重试。");}
    }
    private void poll(int run,String qrId,Bitmap qr){
        if(!current(run)||transport==null)return;
        if(SystemClock.elapsedRealtime()>=deadline){fail("二维码已过期。请刷新后重扫。");return;}
        transport.evaluateJavascript("window.tingyuQrTransport.drain()",raw->{
            if(!current(run)||transport==null)return;
            try{
                JSONArray batch=new JSONArray(raw);
                for(int i=0;i<batch.length();i++){
                    JSONObject e=batch.getJSONObject(i);
                    switch(e.optString("type")){
                        case "waiting":image.setImageBitmap(qr);status.setText("等待手机 QQ 音乐扫码…");break;
                        case "scanned":status.setText("已扫码，请在手机上确认授权。");break;
                        case "canceled":fail("已取消授权。可刷新重扫。");return;
                        case "timeout":fail("二维码已过期。请刷新后重扫。");return;
                        case "loginFailed":case "error":fail("QQ 音乐扫码连接未完成。可刷新重试。");return;
                        case "cookies":confirm(run,qrId,e.getJSONObject("payload"));return;
                    }
                }
            }catch(Exception e){fail("无法读取 QQ 音乐的扫码状态。可刷新重试。");return;}
            main.postDelayed(()->poll(run,qrId,qr),450);
        });
    }
    private void confirm(int run,String qrId,JSONObject payload){
        destroyTransport();image.setImageDrawable(null);status.setText("已确认扫码，正在核验账号…");
        IO.execute(()->{
            try{
                String session=QqMusic.finishMobileQr(qrId,payload);
                main.post(()->{if(current(run))verify.accept(session,()->generation==run,ok->{if(current(run)){if(ok)dialog.dismiss();else fail("账号未通过核验；原有关联未改动。");}});});
            }catch(Exception e){main.post(()->{if(current(run))fail("QQ 音乐未确认手机客户端会话。请刷新重扫。");});}
        });
    }
    private void fail(String text){main.removeCallbacksAndMessages(null);destroyTransport();image.setImageDrawable(null);status.setText(text);}
    private void destroyTransport(){
        WebView w=transport;transport=null;if(w==null)return;
        body.removeView(w);w.stopLoading();w.destroy();
    }
}
