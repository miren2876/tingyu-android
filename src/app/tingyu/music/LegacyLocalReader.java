package app.tingyu.music;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.ByteArrayInputStream;
import java.util.function.Consumer;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Temporary read-only carrier for the original app origin, with no bridge, assets or network. */
final class LegacyLocalReader {
    static final String HOST="tingyu.app.invalid", ORIGIN="https://"+HOST, HOME=ORIGIN+"/index.html";
    static final int LIBRARY=1, BACKUP=2, GROUPS=4, DOWNLOADS=8, STARTUP=LIBRARY|BACKUP|GROUPS|DOWNLOADS;
    private static final int LIBRARY_LIMIT=5*1024*1024, MASK_LIMIT=32;
    private static final String READER=ORIGIN+"/reader.html";
    private final Handler ui=new Handler(Looper.getMainLooper());
    private WebView page;
    private Runnable timeout;

    static final class Value {
        final String text;
        final boolean missing;
        private Value(String text,boolean missing){this.text=text;this.missing=missing;}
        String array(){return missing?"[]":text;}
    }
    static final class Result {
        final Value library,backup,groups,downloads;
        private Result(Value library,Value backup,Value groups,Value downloads){
            this.library=library;this.backup=backup;this.groups=groups;this.downloads=downloads;
        }
    }
    private static final Result UNAVAILABLE=new Result(null,null,null,null);

    void read(Context context,int requested,Consumer<Result> done){
        if(page!=null){done.accept(UNAVAILABLE);return;}
        try{
            WebView view=new WebView(context);page=view;
            WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
            settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setSupportMultipleWindows(false);settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);settings.setJavaScriptCanOpenWindowsAutomatically(false);
            view.setWebViewClient(new WebViewClient(){
                private boolean started;
                @Override public boolean shouldOverrideUrlLoading(WebView ignored,WebResourceRequest request){return true;}
                @Override public WebResourceResponse shouldInterceptRequest(WebView ignored,WebResourceRequest request){
                    android.net.Uri target=request.getUrl();
                    if(("https".equals(target.getScheme())&&HOST.equals(target.getHost())&&"/reader.html".equals(target.getPath())))try{
                        return new WebResourceResponse("text/html","UTF-8",200,"OK",java.util.Collections.singletonMap("Cache-Control","no-store"),context.getAssets().open("web/reader.html"));
                    }catch(java.io.IOException unavailable){/* falls through to deny */}
                    return new WebResourceResponse("text/plain","UTF-8",403,"Forbidden",java.util.Collections.emptyMap(),new ByteArrayInputStream(new byte[0]));
                }
                @Override public void onPageFinished(WebView ignored,String url){
                    if(page!=view||started||!READER.equals(url))return;started=true;
                    try{view.evaluateJavascript(script(requested),answer->finish(view,answer,requested,done));}
                    catch(RuntimeException unavailable){finish(view,null,requested,done);}
                }
                @Override public void onReceivedError(WebView ignored,WebResourceRequest request,WebResourceError error){
                    if(request.isForMainFrame())finish(view,null,requested,done);
                }
                @Override public boolean onRenderProcessGone(WebView ignored,android.webkit.RenderProcessGoneDetail detail){
                    finish(view,null,requested,done);return true;
                }
            });
            timeout=()->finish(view,null,requested,done);ui.postDelayed(timeout,6500);
            view.loadUrl(READER);
        }catch(RuntimeException unavailable){close();done.accept(UNAVAILABLE);}
    }
    static String script(int requested){
        return "(function(){if(location.origin!=="+JSONObject.quote(ORIGIN)+")return null;"
            +"function read(k,n){try{var v=localStorage.getItem(k);return v===null?{missing:true}:v.length<=n?{value:v}:null;}catch(e){return null;}}return {"
            +"library:"+readKey(requested,LIBRARY,"tingyu:library:v1",LIBRARY_LIMIT)
            +",backup:"+readKey(requested,BACKUP,"tingyu:local-backup-mask:v1",MASK_LIMIT)
            +",groups:"+readKey(requested,GROUPS,TrackSourceGroups.LEGACY_KEY,TrackSourceGroups.MAX_JSON)
            +",downloads:"+readKey(requested,DOWNLOADS,DownloadRecords.LEGACY_KEY,DownloadRecords.MAX_JSON)+"};})()";
    }
    private static String readKey(int requested,int bit,String key,int limit){return (requested&bit)==0?"null":"read("+JSONObject.quote(key)+","+limit+")";}
    static Result decode(String answer,int requested){
        int limit=192+6*((requested&LIBRARY)==0?0:LIBRARY_LIMIT)+6*((requested&BACKUP)==0?0:MASK_LIMIT)
            +6*((requested&GROUPS)==0?0:TrackSourceGroups.MAX_JSON)+6*((requested&DOWNLOADS)==0?0:DownloadRecords.MAX_JSON);
        if(answer==null||answer.length()>limit)return UNAVAILABLE;
        try{
            JSONTokener input=new JSONTokener(answer);Object root=input.nextValue();
            if(!(root instanceof JSONObject)||input.nextClean()!='\0')return UNAVAILABLE;
            JSONObject parts=(JSONObject)root;
            if(parts.length()!=4||!parts.has("library")||!parts.has("backup")||!parts.has("groups")||!parts.has("downloads"))return UNAVAILABLE;
            return new Result(value(parts,"library",requested,LIBRARY,LIBRARY_LIMIT),value(parts,"backup",requested,BACKUP,MASK_LIMIT),
                value(parts,"groups",requested,GROUPS,TrackSourceGroups.MAX_JSON),value(parts,"downloads",requested,DOWNLOADS,DownloadRecords.MAX_JSON));
        }catch(Exception malformed){return UNAVAILABLE;}
    }
    private static Value value(JSONObject parts,String name,int requested,int bit,int limit){
        JSONObject result=parts.optJSONObject(name);if((requested&bit)==0||result==null||result.length()!=1)return null;
        Object raw=result.opt("value");if(raw instanceof String&&((String)raw).length()<=limit)return new Value((String)raw,false);
        return Boolean.TRUE.equals(result.opt("missing"))?new Value(null,true):null;
    }
    private void finish(WebView view,String answer,int requested,Consumer<Result> done){
        if(page!=view)return;close();done.accept(decode(answer,requested));
    }
    void close(){
        if(timeout!=null){ui.removeCallbacks(timeout);timeout=null;}
        if(page!=null){WebView old=page;page=null;try{old.stopLoading();}catch(RuntimeException ignored){}try{old.destroy();}catch(RuntimeException ignored){}}
    }
}
