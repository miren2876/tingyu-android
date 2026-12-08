package app.tingyu.music;

import android.app.Activity;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Runs the platform's own security host page so its SDK can sign business requests.
 * The page lives at the Qishui origin and performs the request itself (XMLHttpRequest with
 * credentials), which is the only way luna/beta-luna endpoints accept a non-app client.
 */
final class QishuiSigner {
    private static final String ORIGIN="https://api.qishui.com/";
    private static QishuiSigner instance;
    private final Activity activity;
    private final WebView page;
    private final Map<Integer,BiConsumer<Integer,String>> waiting=new ConcurrentHashMap<>();
    private final AtomicInteger ids=new AtomicInteger(1);
    private volatile CountDownLatch loaded;

    /** WebView 只能在有 Looper 的线程上创建，所以统一在主线程建好再交回去。 */
    static QishuiSigner of(Activity activity){
        QishuiSigner ready=instance;
        if(ready!=null&&ready.activity==activity)return ready;
        final QishuiSigner[] holder=new QishuiSigner[1];
        final CountDownLatch latch=new CountDownLatch(1);
        activity.runOnUiThread(()->{
            synchronized(QishuiSigner.class){
                if(instance==null||instance.activity!=activity)instance=new QishuiSigner(activity);
                holder[0]=instance;
            }
            latch.countDown();
        });
        try{latch.await(20,TimeUnit.SECONDS);}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
        if(holder[0]==null)throw new IllegalStateException("签名页初始化超时。");
        return holder[0];
    }
    private QishuiSigner(Activity activity){
        this.activity=activity;
        page=new WebView(activity);
        WebSettings cfg=page.getSettings();
        cfg.setJavaScriptEnabled(true);cfg.setDomStorageEnabled(true);
        cfg.setAllowFileAccess(false);cfg.setAllowContentAccess(false);
        cfg.setUserAgentString("LunaPC/3.3.0(359450208)");
        CookieManager.getInstance().setAcceptThirdPartyCookies(page,true);
        page.addJavascriptInterface(new Object(){
            @JavascriptInterface public void resolved(int id,int status,String body){
                BiConsumer<Integer,String> sink=waiting.remove(id);
                if(sink!=null)sink.accept(status,body);
            }
        },"TingyuSigner");
        final String html=asset("security_host.html");
        page.setWebViewClient(new WebViewClient(){
            @Override public android.webkit.WebResourceResponse shouldInterceptRequest(WebView view,android.webkit.WebResourceRequest request){
                String name=request.getUrl().getLastPathSegment();
                if(name==null)return null;
                if(!("sdk-glue.js".equals(name)||"bdms.js".equals(name)||"react.js".equals(name)
                    ||"react-dom.js".equals(name)||"security_host.html".equals(name)))return null;
                try{
                    java.io.InputStream in=activity.getAssets().open("web/soda/security/"+name);
                    return new android.webkit.WebResourceResponse(name.endsWith(".html")?"text/html; charset=utf-8":"text/javascript; charset=utf-8",
                        null,in);
                }catch(java.io.IOException e){return null;}
            }
            @Override public void onPageFinished(WebView view,String url){loaded.countDown();}
        });
        loaded=new CountDownLatch(1);
        // 必须挂进窗口，否则 WebView 的脚本和网络不会真的跑。
        FrameLayout holder=new FrameLayout(activity);
        holder.addView(page,new FrameLayout.LayoutParams(1,1));
        holder.setVisibility(ViewGroup.GONE);
        activity.addContentView(holder,new ViewGroup.LayoutParams(1,1));
        page.loadDataWithBaseURL(ORIGIN,html,"text/html","utf-8",null);
    }
    /** 让签名页发一个请求；返回它的响应体文本。 */
    JSONObject request(String url,String body,long timeoutMs)throws Exception{
        if(!loaded.await(15,TimeUnit.SECONDS))throw new java.io.IOException("签名页没有加载完成。");
        int id=ids.getAndIncrement();
        CountDownLatch done=new CountDownLatch(1);
        String[] holder=new String[2];
        waiting.put(id,(status,text)->{holder[0]=String.valueOf(status);holder[1]=text;done.countDown();});
        String script="(function(){try{window.__qishuiRequest({method:'POST',url:"+JSONObject.quote(url)
            +",headers:{'Content-Type':'application/json; charset=utf-8'},body:"+JSONObject.quote(body==null?"{}":body)
            +",timeout:20000}).then(function(r){TingyuSigner.resolved("+id+",r&&r.status||0,r&&r.body||'');})"
            +".catch(function(e){TingyuSigner.resolved("+id+",-1,String((e&&e.message)||e));});}catch(e){TingyuSigner.resolved("+id+",-1,String(e));}})();";
        page.post(()->page.evaluateJavascript(script,null));
        if(!done.await(timeoutMs,TimeUnit.MILLISECONDS)){
            waiting.remove(id);
            throw new java.io.IOException("签名请求超时。");
        }
        int status=holder[0]==null?0:Integer.parseInt(holder[0]);
        if(status==-1)throw new java.io.IOException(holder[1]==null?"签名页请求失败。":holder[1]);
        if(status<200||status>=300)throw new java.io.IOException("签名请求返回 HTTP "+status+"。");
        String text=holder[1]==null?"":holder[1];
        try{return new JSONObject(text);}catch(JSONException e){throw new java.io.IOException("签名请求返回的不是 JSON。");}
    }
    /** 把账号会话写进签名页的 cookie jar（luna 网关要看登录态）。 */
    void cookies(String session){
        if(session==null||session.isEmpty())return;
        CookieManager manager=CookieManager.getInstance();
        for(String host:new String[]{"https://api.qishui.com/","https://beta-luna.douyin.com/","https://www.qishui.com/"})
            for(String pair:session.split(";")){
                String text=pair.trim();
                if(text.isEmpty()||text.indexOf('=')<1)continue;
                manager.setCookie(host,text+"; path=/");
            }
        manager.flush();
    }
    private String asset(String name){
        try(java.io.InputStream in=activity.getAssets().open("web/soda/security/"+name)){
            return new String(LyricsLookup.readBounded(in,512*1024),java.nio.charset.StandardCharsets.UTF_8);
        }catch(java.io.IOException e){return "<!doctype html><meta charset=utf-8><p>签名页未打包。</p>";}
    }
}
