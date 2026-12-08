package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/**
 * Second verification (error_code 2046) in a window of its own, driven by the platform's own verify page.
 * The page needs the same origin and cookie jar as the sign-in flow, so it is loaded with
 * loadDataWithBaseURL against the Qishui origin and its scripts are served from the bundled assets.
 */
final class QishuiVerify {
    interface Done { void finished(boolean ok,String message,String cookies); }
    private static final String ORIGIN="https://api.qishui.com/";
    private static final String DIR="web/soda/security/";
    private static final String[] ASSETS={"soda_verify.html","security_host.html","sdk-glue.js","bdms.js","react.js","react-dom.js"};
    private QishuiVerify(){}

    static void show(Activity activity,JSONObject decision,JSONObject general,Done done){
        LinearLayout body=new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        float density=activity.getResources().getDisplayMetrics().density;
        WebView page=new WebView(activity);
        WebSettings cfg=page.getSettings();
        cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(true);
        cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);
        cfg.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
        CookieManager.getInstance().setAcceptThirdPartyCookies(page,true);
        final AlertDialog[] holder={null};
        page.addJavascriptInterface(new Object(){
            @JavascriptInterface public void complete(final boolean status,final String message){
                final String jar=harvest();
                page.post(()->{
                    Diagnostics.log("qishui-login","verify done="+status+" "+String.valueOf(message));
                    if(holder[0]!=null){try{holder[0].dismiss();}catch(RuntimeException ignored){}}
                    done.finished(status,message==null?"":message,jar);
                });
            }
        },"__qishuiAndroidVerify");
        final String html=asset(activity,"soda_verify.html");
        page.setWebViewClient(new WebViewClient(){
            @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                return local(activity,request.getUrl().toString());
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return false;}
            @Override public void onPageFinished(WebView view,String url){
                if(!url.startsWith(ORIGIN)&&!url.startsWith("about:"))return;
                String script="(function(){try{"
                    +"if(typeof window.__runSecondVerify!=='function'){return 'no-entry';}"
                    +"window.__runSecondVerify("+decision.toString()+",{generalParams:"+general.toString()+"});"
                    +"return 'started';}catch(e){return 'error:'+e;}})()";
                view.evaluateJavascript(script,value->Diagnostics.log("qishui-login","verify "+String.valueOf(value)));
            }
        });
        body.addView(page,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,(int)(480*density)));
        page.setFocusable(true);page.setFocusableInTouchMode(true);page.requestFocus();
        AlertDialog dialog=new AlertDialog.Builder(activity)
            .setTitle("汽水二次验证")
            .setView(body)
            .setNegativeButton("关闭",null)
            .create();
        holder[0]=dialog;
        dialog.setOnDismissListener(d->{try{page.stopLoading();page.destroy();}catch(RuntimeException ignored){}});
        dialog.show();
        // 没有这行，弹窗里的输入框点了不弹输入法。
        if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        page.setBackgroundColor(Color.TRANSPARENT);
        page.loadDataWithBaseURL(ORIGIN,html,"text/html","utf-8",null);
    }

    /** 验证完成后会话 cookie 在 WebView 的 jar 里，必须取回来并进登录会话。 */
    private static String harvest(){
        try{
            CookieManager manager=CookieManager.getInstance();
            StringBuilder out=new StringBuilder();
            for(String url:new String[]{"https://api.qishui.com/","https://www.qishui.com/","https://qishui.com/"}){
                String value=manager.getCookie(url);
                if(value==null||value.isEmpty())continue;
                if(out.length()>0)out.append("; ");
                out.append(value);
            }
            return out.toString();
        }catch(RuntimeException e){return "";}
    }
    /** The verify page's scripts are served from the bundle even though the page lives on the site origin. */
    private static WebResourceResponse local(Activity activity,String url){
        try{
            String name=URI.create(url).getPath();
            if(name==null)return null;
            name=name.substring(name.lastIndexOf('/')+1);
            boolean ours="bdms.js".equals(name);
            for(String asset:ASSETS)if(asset.equals(name)){ours=true;break;}
            if(!ours)return null;
            if(!"api.qishui.com".equals(URI.create(url).getHost())&&!"bdms.js".equals(name))return null;
            byte[] bytes=assetBytes(activity,name);
            return new WebResourceResponse("text/javascript; charset=utf-8",null,new ByteArrayInputStream(bytes));
        }catch(IOException|RuntimeException e){return null;}
    }
    private static byte[] assetBytes(Activity activity,String name)throws IOException{
        try(InputStream in=activity.getAssets().open(DIR+name)){return LyricsLookup.readBounded(in,512*1024);}
    }
    private static String asset(Activity activity,String name){
        try{return new String(assetBytes(activity,name),StandardCharsets.UTF_8);}
        catch(IOException e){return "<!doctype html><meta charset=utf-8><p>验证页面未打包。</p>";}
    }
}
