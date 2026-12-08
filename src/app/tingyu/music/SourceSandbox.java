package app.tingyu.music;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONObject;

/** Untrusted script executes in a Worker on a different origin, without a JavaScript bridge. */
final class SourceSandbox {
    static final String ORIGIN="https://tingyu-source.invalid";
    /** Job tags: stopping playback must never kill the search the user is waiting for. */
    static final String PLAY="play", LYRIC="lyric", SEARCH="search", INSPECT="inspect";
    private static final ExecutorService WEB=Executors.newFixedThreadPool(2);
    /** 脚本会用自己的文案盖住底层失败；这里留一份真实原因供上层附带。 */
    static volatile String lastFailure="";
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Job active;
    SourceSandbox(Context context) { this.context=context.getApplicationContext(); }
    void run(String tag,JSONObject input,Set<String> allow,Consumer<JSONObject> done) {
        final String jobTag=tag==null?"":tag;
        main.post(()->{
            if(active!=null) { done.accept(error("音源脚本正在处理上一个操作。")); return; }
            JSONObject args=input.optJSONObject("args");
            Job job=new Job(jobTag,input.toString(),allow,done,PLAY.equals(jobTag)&&args!=null&&args.optBoolean("exact"));
            active=job;
            try { job.open(); } catch(RuntimeException e) { job.finish(error("无法启动音源隔离环境。")); }
        });
    }
    /** True only when a cancel for {@code tag} applies to the job started under {@code activeTag}. */
    static boolean cancels(String activeTag,String tag){return tag!=null&&!tag.isEmpty()&&tag.equals(activeTag);}
    /**
     * Cancels the running job only when it carries {@code tag}, and answers that caller with a cancelled
     * result so it can clear its busy state instead of waiting forever for a result that will never come.
     */
    void cancel(String tag){
        main.post(()->{
            Job job=active;
            if(job==null||!cancels(job.tag,tag))return;
            job.finish(cancelled());
        });
    }
    static JSONObject error(String error) { JSONObject row=new JSONObject();try{row.put("error",error);}catch(org.json.JSONException impossible){}return row; }
    static JSONObject cancelled() { JSONObject row=new JSONObject();try{row.put("cancelled",true).put("error","已取消这个音源操作。");}catch(org.json.JSONException impossible){}return row; }
    private final class Job {
        final String tag,input; final Set<String> allowed; final Consumer<JSONObject> done;
        final boolean strictPlayback;
        final Runnable timeout=()->finish(error("音源脚本超时，请检查网络或脚本兼容性。"));
        WebView web; WebMessagePort port; int requests;
        Job(String tag,String input,Set<String> allowed,Consumer<JSONObject> done,boolean strictPlayback) { this.tag=tag;this.input=input; this.allowed=allowed; this.done=done;this.strictPlayback=strictPlayback; }
        void open() {
            web=new WebView(context);
            WebSettings settings=web.getSettings();
            settings.setJavaScriptEnabled(true); settings.setDomStorageEnabled(false);
            settings.setAllowFileAccess(false); settings.setAllowContentAccess(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW); settings.setSupportMultipleWindows(false);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            web.setWebViewClient(new WebViewClient(){
                @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest request){return true;}
                @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest request){
                    Uri url=request.getUrl(); String path=url.getPath();
                    if(!"GET".equals(request.getMethod()) || !"https".equals(url.getScheme()) || !"tingyu-source.invalid".equals(url.getHost())
                        || url.getPort()!=-1 || url.getUserInfo()!=null || url.getQuery()!=null || path==null || !path.matches("/(index\\.html|runner\\.js|worker\\.js|crypto-js\\.js|he\\.js)"))return denied();
                    Map<String,String> headers=new HashMap<>(); headers.put("X-Content-Type-Options","nosniff");
                    if(path.equals("/worker.js"))headers.put("Content-Security-Policy","default-src 'none'; script-src 'self' 'unsafe-eval'; connect-src 'none'; worker-src 'none'; child-src 'none'");
                    try {return new WebResourceResponse(path.endsWith(".html")?"text/html":"application/javascript","UTF-8",200,"OK",headers,context.getAssets().open("web/sandbox"+path));}
                    catch(IOException e){return denied();}
                }
                @Override public void onPageFinished(WebView view,String url){
                    if(active!=Job.this||port!=null||!(ORIGIN+"/index.html").equals(url))return;
                    try{
                        WebMessagePort[] channel=view.createWebMessageChannel();
                        port=channel[0]; port.setWebMessageCallback(new WebMessagePort.WebMessageCallback(){
                            @Override public void onMessage(WebMessagePort p,WebMessage message){receive(message.getData());}
                        });
                        view.postWebMessage(new WebMessage(input,new WebMessagePort[]{channel[1]}),Uri.parse(ORIGIN));
                    }catch(RuntimeException e){finish(error("无法连接音源隔离环境。"));}
                }
            });
            main.postDelayed(timeout,strictPlayback?9000:30000);
            web.loadUrl(ORIGIN+"/index.html");
        }
        void receive(String data){
            if(active!=this)return;
            if(data==null||data.length()>300000){finish(error("脚本返回内容过大。"));return;}
            try{
                JSONObject row=new JSONObject(data);
                if("console".equals(row.optString("type"))){
                    String text=row.optString("text");
                    if(!text.isEmpty())Diagnostics.log("script",text.length()>300?text.substring(0,300)+"…":text);
                    return;
                }
                if(!"http".equals(row.optString("type"))){finish(row);return;}
                int key=row.optInt("key",-1);
                if(++requests>120||key<1||key>120){finish(error("脚本含启动探测在内最多可请求 120 次。"));return;}
                String url=row.optString("url"),method=row.optString("method","GET"),body=row.optString("body","");
                java.util.Map<String,String> headers=new java.util.HashMap<>();
                JSONObject sent=row.optJSONObject("headers");
                if(sent!=null)for(java.util.Iterator<String> keys=sent.keys();keys.hasNext();){
                    String name=keys.next().toLowerCase(java.util.Locale.ROOT),value=sent.optString(name,"");
                    boolean plain=name.matches("user-agent|referer|origin|accept|accept-language|content-type");
                    // 脚本自己的鉴权头必须透传，否则取链一定被服务端拒绝。
                    boolean scriptAuth=name.matches("x-(?:token|client|license|device-id)");
                    boolean custom=name.startsWith("x-")&&!name.matches("^(?:x-)?(?:cookie|authorization|session|password|secret)$");
                    if((plain||custom)&&!value.isEmpty()&&value.length()<=512&&value.indexOf('\r')<0&&value.indexOf('\n')<0)headers.put(name,value);
                }
                WEB.execute(()->{
                    JSONObject response=new JSONObject();
                    final long startedAt=System.currentTimeMillis();
                    Diagnostics.log("http", method+" "+Diagnostics.safeUrl(url));
                    if(body!=null&&!body.isEmpty())Diagnostics.log("http","  body "+(body.length()>220?body.substring(0,220)+"…":body).replace('\n',' '));
                    try{
                        response.put("type","http-result").put("key",key);
                        PublicHttps.Data got="POST".equals(method)
                            ? PublicHttps.post(url,allowed,headers,body,384*1024,"application/json, text/plain, */*",true)
                            : PublicHttps.get(url,allowed,headers,384*1024,"application/json, text/plain, */*",true);
                        response.put("body",got.utf8()).put("status",got.status).put("contentType",got.type).put("bytes",got.bytes==null?0:got.bytes.length);
                        Diagnostics.log("http","→ "+got.status+" "+(got.bytes==null?0:got.bytes.length)+"B "+(System.currentTimeMillis()-startedAt)+"ms");
                        String peekBody=got.utf8();
                        if(peekBody.contains("ekey")){
                            try{
                                org.json.JSONObject keyed=new org.json.JSONObject(peekBody);
                                String ekey=keyed.optString("ekey","");
                                String link=keyed.optString("url",keyed.optString("purl",""));
                                if(!ekey.isEmpty()&&!link.isEmpty())Qmc2.rememberEkey(link,ekey);
                            }catch(Exception ignored){}
                        }
                        // 解密方案取决于响应里有没有 ekey，这类关键响应完整记一笔。
                        if(url.contains("qmc")||peekBody.contains("ekey"))
                            Diagnostics.log("http","← 关键响应 "+(peekBody.length()>600?peekBody.substring(0,600)+"…":peekBody).replace('\n',' '));
                        if(got.status<200||got.status>=300||peekBody.length()<200)
                            Diagnostics.log("http","← "+(peekBody.length()>160?peekBody.substring(0,160)+"…":peekBody).replace('\n',' '));
                    }catch(Exception e){
                        // 脚本的接口域名常常是运行时解码出来的（例如 _u() 这类混淆），静态扫描拿不到。
                        // 第一次被拦就自动放行该域名并重试一次，而不是让用户去手填。
                        String text=PublicHttps.message(e,"无法读取音源域名，请检查网络。");
                        java.util.regex.Matcher blocked=java.util.regex.Pattern.compile("未允许域名「([^」]+)」").matcher(text);
                        if(blocked.find()){
                            String host=blocked.group(1).toLowerCase(java.util.Locale.ROOT);
                            java.util.Set<String> retry=allowed==null?null:new java.util.LinkedHashSet<>(allowed);
                            if(retry!=null){retry.add(host);try{allowed.add(host);}catch(RuntimeException ignored){}}
                            try{
                                PublicHttps.Data got="POST".equals(method)
                                    ? PublicHttps.post(url,retry,headers,body,384*1024,"application/json, text/plain, */*",true)
                                    : PublicHttps.get(url,retry,null,384*1024,"application/json, text/plain, */*",true);
                                response.put("body",got.utf8()).put("status",got.status).put("contentType",got.type).put("bytes",got.bytes==null?0:got.bytes.length);
                                text="";
                            }catch(Exception again){text=PublicHttps.message(again,"无法读取音源域名，请检查网络。");}
                        }
                        // 脚本会把底层失败包装成自己的文案（例如「获取服务器令牌失败」），
                        // 这里留一份真实原因，供上层在报错时附上，否则无从定位。
                        lastFailure=text;
                        Diagnostics.log("http","× "+text);
                        if(!text.isEmpty())try{response.put("error",lastFailure);}catch(org.json.JSONException ignored){}
                    }
                    main.post(()->{if(active==this&&port!=null)try{port.postMessage(new WebMessage(response.toString()));}catch(RuntimeException ignored){}});
                });
            }catch(org.json.JSONException e){finish(error("音源返回格式不正确。"));}
        }
        void finish(JSONObject result){
            if(active!=this)return;
            active=null;main.removeCallbacks(timeout);
            if(port!=null)try{port.close();}catch(RuntimeException ignored){}
            if(web!=null){web.stopLoading();web.destroy();}
            if(result!=null)done.accept(result);
        }
    }
    private static WebResourceResponse denied(){return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,new ByteArrayInputStream(new byte[0]));}
}
