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
    private static final ExecutorService WEB=Executors.newFixedThreadPool(6);
    private final Context context;
    private static final java.util.Map<String,LxQuickEngine> LOCAL_ENGINES=new java.util.LinkedHashMap<>();
    private Thread localThread;private String localTag;private Consumer<JSONObject> localDone;
    private final Handler main=new Handler(Looper.getMainLooper());
    private Job active;
    private LxPlaybackClient quick;
    private String quickTag;
    SourceSandbox(Context context) { this.context=context.getApplicationContext(); }
    void run(String tag,JSONObject input,Set<String> allow,Consumer<JSONObject> done) {
        final Set<String> approved=PluginHttp.scope(allow);
        final String jobTag=tag==null?"":tag;
        String mode=input.optString("mode"),op=input.optString("op");
        if("lx".equals(mode)&&("play".equals(op)||"inspect".equals(op)||"lyric".equals(op))){
            final String code=input.optString("code");final JSONObject args=input.optJSONObject("args");
            main.post(()->{
                if(active!=null||localThread!=null){done.accept(error("音源脚本正在处理上一个操作。"));return;}
                final LxQuickEngine engine;
                synchronized(LOCAL_ENGINES){LxQuickEngine found=LOCAL_ENGINES.get(code);LxQuickEngine.Transport transport=(address,options)->LxHttp.http(address,options,approved);if(found==null){found=new LxQuickEngine(context,transport);LOCAL_ENGINES.put(code,found);}else found.setTransport(transport);engine=found;}
                localTag=jobTag;localDone=done;
                localThread=new Thread(()->{
                    JSONObject result;
                    try{JSONObject value="play".equals(op)?engine.play(code,args):"lyric".equals(op)?engine.lyric(args):engine.inspect(code);result=new JSONObject().put("value",value);}
                    catch(Exception failure){String message=failure.getMessage();Diagnostics.log("lx-quick","job_failed="+failure.getClass().getSimpleName());result=error(message==null||message.trim().isEmpty()?"洛雪脚本未完成（"+failure.getClass().getSimpleName()+"）。":message);}
                    final JSONObject reply=result;final Thread completed=Thread.currentThread();
                    main.post(()->{if(localThread!=completed)return;localThread=null;localTag=null;localDone=null;done.accept(reply);});
                },"LX-inprocess");localThread.start();
            });return;
        }
        final boolean musicFree="musicfree".equals(input.optString("mode"));
        JSONObject args=input.optJSONObject("args");
        final int budget=PLAY.equals(jobTag)&&args!=null&&args.optBoolean("exact")?9000
            :musicFree&&"search".equals(input.optString("op"))?12000:30000;
        main.post(()->{
            if(active!=null||quick!=null) { done.accept(error("音源脚本正在处理上一个操作。")); return; }
            JSONObject vars=input.optJSONObject("vars");
            Job job=new Job(jobTag,input.toString(),approved,done,musicFree,budget,musicFree&&vars!=null&&vars.length()>0);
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
            if(localThread!=null&&cancels(localTag,tag)){Thread thread=localThread;Consumer<JSONObject> callback=localDone;localThread=null;localTag=null;localDone=null;thread.interrupt();if(callback!=null)callback.accept(cancelled());return;}
            if(quick!=null&&cancels(quickTag,tag)){quick.cancel();return;}
            Job job=active;
            if(job==null||!cancels(job.tag,tag))return;
            job.finish(cancelled());
        });
    }
    /** 媒体直链只做 HEAD 探测，避免插件把整首歌下载进隔离环境。 */
    private static boolean looksLikeMedia(String url){
        if(url==null)return false;
        String lower=url.toLowerCase(java.util.Locale.ROOT);
        String path=lower;
        int q=lower.indexOf('?');if(q>=0)path=lower.substring(0,q);
        return path.endsWith(".mp3")||path.endsWith(".flac")||path.endsWith(".mflac")||path.endsWith(".mgg")||path.endsWith(".m4a")||path.endsWith(".aac")
            ||path.endsWith(".ogg")||path.endsWith(".wav")||lower.contains("stream.qqmusic")||lower.contains("aqqmusic.tc.qq.com")
            ||lower.contains("/trackmedia/")||lower.contains("music.126.net")||lower.contains("douyinvod.com");
    }
    static JSONObject error(String error) { JSONObject row=new JSONObject();try{row.put("error",error);}catch(org.json.JSONException impossible){}return row; }
    static JSONObject cancelled() { JSONObject row=new JSONObject();try{row.put("cancelled",true).put("error","已取消这个音源操作。");}catch(org.json.JSONException impossible){}return row; }
    private final class Job {
        final String tag,input; final Set<String> allowed; final Consumer<JSONObject> done;
        final boolean musicFree,privateVariables;final int budget;
        final Runnable timeout=()->finish(error("音源脚本超时，请检查网络或脚本兼容性。"));
        final java.util.List<java.util.concurrent.Future<?>> calls=new java.util.ArrayList<>();
        WebView web; WebMessagePort port; int requests;
        Job(String tag,String input,Set<String> allowed,Consumer<JSONObject> done,boolean musicFree,int budget,boolean privateVariables) { this.tag=tag;this.input=input;this.allowed=allowed;this.done=done;this.musicFree=musicFree;this.budget=budget;this.privateVariables=privateVariables; }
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
                        || url.getPort()!=-1 || url.getUserInfo()!=null || url.getQuery()!=null || path==null || !path.matches("/(index\\.html|runner\\.js|worker\\.js|crypto-js\\.js|he\\.js|mf-libs\\.js)"))return denied();
                    Map<String,String> headers=new HashMap<>(); headers.put("X-Content-Type-Options","nosniff");
                    if(path.equals("/worker.js"))headers.put("Content-Security-Policy","default-src 'none'; script-src 'self' 'unsafe-eval'; connect-src 'none'; worker-src 'none'; child-src 'none'");
                    try {return new WebResourceResponse(path.endsWith(".html")?"text/html":"application/javascript","UTF-8",200,"OK",headers,context.getAssets().open("web/sandbox"+path));}
                    catch(IOException e){return denied();}
                }
                @Override public boolean onRenderProcessGone(WebView view,android.webkit.RenderProcessGoneDetail detail){
                    finish(error("音源隔离环境已退出，请重试。"));return true;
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
            main.postDelayed(timeout,budget);
            web.loadUrl(ORIGIN+"/index.html");
        }
        void receive(String data){
            if(active!=this)return;
            if(data==null||data.length()>2*1024*1024){finish(error("脚本返回内容过大。"));return;}
            try{
                JSONObject row=new JSONObject(data);
                if("console".equals(row.optString("type"))){
                    String text=row.optString("text");
                    if(!privateVariables&&!text.isEmpty())Diagnostics.log("script",text.length()>300?text.substring(0,300)+"…":text);
                    return;
                }
                if(!"http".equals(row.optString("type"))){finish(row);return;}
                int key=row.optInt("key",-1);
                if(++requests>120||key<1||key>120){finish(error("脚本含启动探测在内最多可请求 120 次。"));return;}
                String url=row.optString("url"),method=row.optString("method","GET"),body=row.optString("body","");
                Map<String,String> headers=PluginHttp.scriptHeaders(row.optJSONObject("headers"));
                calls.add(WEB.submit(()->{
                    JSONObject response=new JSONObject();
                    final long startedAt=System.currentTimeMillis();
                    try{
                        response.put("type","http-result").put("key",key);
                        if(musicFree){
                            PluginHttp.Reply got=PluginHttp.request(url,method,headers,body,allowed,row.optInt("timeout",20000),4*1024*1024);
                            response.put("status",got.status).put("headers",new JSONObject(got.headers)).put("url",got.url).put("bytes",got.bytes.length);
                            if(row.optBoolean("binary"))response.put("bodyBase64",android.util.Base64.encodeToString(got.bytes,android.util.Base64.NO_WRAP));
                            else response.put("body",new String(got.bytes,java.nio.charset.StandardCharsets.UTF_8));
                            Diagnostics.log("http","→ "+got.status+" "+got.bytes.length+"B "+(System.currentTimeMillis()-startedAt)+"ms");
                        }else{
                        int max=looksLikeMedia(url)?1024*1024:384*1024;
                        PluginHttp.Reply got="GET".equals(method)?PluginHttp.prefix(url,headers,allowed,3200,max)
                            :PluginHttp.request(url,method,headers,body,allowed,"HEAD".equals(method)?8000:3200,max);
                        if(got.status<200||got.status>=300||"POST".equals(method)&&got.status!=200)
                            throw new IOException("音源接口返回 HTTP "+got.status+"。");
                        String peekBody=new String(got.bytes,java.nio.charset.StandardCharsets.UTF_8);
                        response.put("body",peekBody).put("status",got.status).put("contentType",got.headers.get("content-type")).put("bytes",got.bytes.length);
                        Diagnostics.log("http","→ "+got.status+" "+got.bytes.length+"B "+(System.currentTimeMillis()-startedAt)+"ms");
                        if(peekBody.contains("ekey")){
                            try{
                                org.json.JSONObject keyed=new org.json.JSONObject(peekBody);
                                String ekey=keyed.optString("ekey","");
                                String link=keyed.optString("url",keyed.optString("purl",""));
                                if(!ekey.isEmpty()&&!link.isEmpty())Qmc2.rememberEkey(link,ekey);
                            }catch(Exception ignored){}
                        }
                        }
                    }catch(Exception e){
                        if(Thread.currentThread().isInterrupted())return;
                        String message=privateVariables?"插件请求失败。":PublicHttps.message(e,"无法读取音源地址，请检查网络或允许域名。");
                        Diagnostics.log("http","request_failed="+e.getClass().getSimpleName());
                        try{response.put("error",message);}catch(org.json.JSONException ignored){}
                    }
                    main.post(()->{if(active==this&&port!=null)try{port.postMessage(new WebMessage(response.toString()));}catch(RuntimeException ignored){}});
                }));
            }catch(org.json.JSONException e){finish(error("音源返回格式不正确。"));}
        }
        void finish(JSONObject result){
            if(active!=this)return;
            active=null;main.removeCallbacks(timeout);
            for(java.util.concurrent.Future<?> call:calls)call.cancel(true);
            if(port!=null)try{port.close();}catch(RuntimeException ignored){}
            if(web!=null){try{web.destroy();}catch(RuntimeException ignored){}web=null;}
            if(privateVariables&&result!=null&&result.has("error")&&!result.optBoolean("cancelled"))
                result=error("插件执行未完成，请检查变量和网络。");
            if(result!=null)done.accept(result);
        }
    }
    private static WebResourceResponse denied(){return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,new ByteArrayInputStream(new byte[0]));}
}
