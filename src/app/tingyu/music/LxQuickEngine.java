package app.tingyu.music;

import android.content.Context;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Base64;
import com.whl.quickjs.android.QuickJSLoader;
import com.whl.quickjs.wrapper.JSCallFunction;
import com.whl.quickjs.wrapper.JSFunction;
import com.whl.quickjs.wrapper.JSObject;
import com.whl.quickjs.wrapper.QuickJSContext;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * LX custom-source host, ported from mytv-android/myMusic's LxScriptEngine:
 * one QuickJS context, the official user-api-preload.js, and native hooks for
 * request/init/response and the crypto helpers the preload exposes to scripts.
 */
final class LxQuickEngine {
    interface Transport {PluginHttp.Reply request(String address,JSONObject options)throws Exception;}
    private Transport transport;
    private final java.util.concurrent.ExecutorService network=java.util.concurrent.Executors.newFixedThreadPool(2);
    private int requests,timers;
    private final Context context;
    private final String key=UUID.randomUUID().toString();
    private final HandlerThread thread=new HandlerThread("LX-QuickJS");
    private final Handler handler;
    private QuickJSContext js;
    private volatile JSONObject capabilities;
    private volatile String initError;
    private final CountDownLatch initLatch=new CountDownLatch(1);
    private final Map<String,CountDownLatch> pending=new LinkedHashMap<>();
    private final Map<String,JSONObject> responses=new LinkedHashMap<>();
    private volatile boolean closed,started;

    LxQuickEngine(Context context,Transport transport){
        if(!android.os.Process.isIsolated())throw new IllegalStateException("LX engine must use the isolated service");
        this.context=context;this.transport=transport;
        thread.start();handler=new Handler(thread.getLooper());
    }
    void setTransport(Transport next){if(next!=null)transport=next;}
    JSONObject play(String code,JSONObject args)throws Exception{
        ensureStarted(code,15000);
        JSONArray providers=args.optJSONArray("providers");
        if(providers!=null&&providers.length()>1)return raceProviders(providers);
        return musicUrl(args,10000);
    }
    private JSONObject raceProviders(JSONArray providers)throws Exception{
        final Object lock=new Object();final JSONObject[] winner=new JSONObject[1];final String[] last=new String[1];
        final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger remaining=new java.util.concurrent.atomic.AtomicInteger(providers.length());
        for(int i=0;i<providers.length();i++){
            final JSONObject args=providers.optJSONObject(i);if(args==null){if(remaining.decrementAndGet()==0)done.countDown();continue;}
            new Thread(()->{try{
                JSONObject value=musicUrl(args,16000);
                if(value!=null&&!value.optString("url").isEmpty()){value.put("provider",args.optString("provider"));synchronized(lock){if(winner[0]==null){winner[0]=value;done.countDown();}}}
            }catch(Exception e){synchronized(lock){last[0]=PublicHttps.message(e,"取流失败");}}
            finally{if(remaining.decrementAndGet()==0)done.countDown();}},"LX-Provider-Race").start();
        }
        done.await(18000,TimeUnit.MILLISECONDS);synchronized(lock){if(winner[0]!=null)return winner[0];}
        throw new IOException(last[0]==null||last[0].isEmpty()?"音源没有返回可用地址":last[0]);
    }
    JSONObject inspect(String code)throws Exception{
        ensureStarted(code,15000);
        JSONObject caps=capabilities;
        if(caps==null||caps.length()==0)throw new IOException("音源脚本没有声明可用平台。");
        JSONArray providers=new JSONArray();String name="LX 自定义源",version="";
        java.util.regex.Matcher named=java.util.regex.Pattern.compile("(?m)^\\s*(?:\\*|/\\*)?\\s*@name\\s+([^\\r\\n*]+)").matcher(code);
        if(named.find())name=Library.label(named.group(1),"LX 自定义源",80);
        java.util.regex.Matcher versioned=java.util.regex.Pattern.compile("(?m)^\\s*(?:\\*|/\\*)?\\s*@version\\s+([^\\r\\n*]+)").matcher(code);
        if(versioned.find())version=Library.label(versioned.group(1),"",32);
        for(Iterator<String> keys=caps.keys();keys.hasNext();){
            String key=keys.next();JSONObject cap=caps.optJSONObject(key);if(cap==null)continue;
            JSONArray qualitys=cap.optJSONArray("qualitys");if(qualitys==null)qualitys=new JSONArray();
            providers.put(new JSONObject().put("key",key).put("name",Library.label(cap.optString("name"),key,40))
                .put("quality",qualitys.length()>0?qualitys.optString(0):"auto").put("qualitys",qualitys)
                .put("lyric",cap.optBoolean("lyric")));
        }
        JSONObject root=new JSONObject().put("providers",providers);
        return root.put("name",name).put("version",version);
    }
    JSONObject lyric(JSONObject args)throws Exception{
        JSONObject caps=capabilities;String source=args.optString("provider");
        JSONObject cap=caps==null?null:caps.optJSONObject(source);
        if(cap==null)throw new IOException("此音源不支持所选平台。");
        if(!cap.optBoolean("lyric"))throw new IOException("此音源未声明歌词能力。");
        JSONObject data=request(source,"lyric","128k",args.optJSONObject("item"),18000);
        String text=data.optString("lyric",""),translation=data.optString("tlyric",data.optString("translation",""));
        if(text.trim().isEmpty())throw new IOException("音源没有返回歌词。");
        return new JSONObject().put("text",text.length()>90000?text.substring(0,90000):text)
            .put("translation",translation.length()>90000?translation.substring(0,90000):translation);
    }
    private synchronized void ensureStarted(String code,long timeoutMs)throws Exception{
        if(closed)throw new IOException("音源范围已变化，请重新取流。");
        if(started)return;
        final Exception[] failure=new Exception[1];
        handler.post(()->{try{create(code);}catch(Exception e){failure[0]=e;initLatch.countDown();}});
        if(!initLatch.await(Math.min(15000,timeoutMs),TimeUnit.MILLISECONDS))throw new IOException("音源脚本初始化超时。");
        if(closed)throw new IOException("音源范围已变化，请重新取流。");
        if(failure[0]!=null){String detail=failure[0].getClass().getSimpleName();String message=failure[0].getMessage();if(message!=null&&!message.trim().isEmpty())detail+=": "+message.trim();if(detail.length()>300)detail=detail.substring(0,300);throw new IOException("音源脚本初始化失败："+detail);}
        if(initError!=null)throw new IOException(initError);
        started=true;
    }
    private JSONObject musicUrl(JSONObject args,long timeoutMs)throws Exception{
        JSONObject caps=capabilities;
        if(caps==null||caps.length()==0)throw new IOException("音源脚本没有声明可用平台。");
        String source=args.optString("provider");
        JSONObject cap=caps.optJSONObject(source);
        if(cap==null)throw new IOException("此音源不支持所选平台。");
        List<String> types=qualities(cap,args.optString("quality"),args.optBoolean("exact"));
        if(types.isEmpty())throw new IOException("音源没有声明可用音质。");
        // 无损链经常整条失败才肯降 320；两档并发，先成功者胜，和 myMusic 的抢跑策略一致。
        int race=Math.min(4,types.size());
        final Object lock=new Object();final JSONObject[] winner=new JSONObject[1];final String[] last=new String[1];
        final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.atomic.AtomicInteger remaining=new java.util.concurrent.atomic.AtomicInteger(race);
        for(int i=0;i<race;i++){
            final String type=types.get(i);
            new Thread(()->{try{
                JSONObject value=request(source,"musicUrl",type,args.getJSONObject("item"),Math.min(8000,timeoutMs));
                String url=value.optString("url");
                if(url.length()<=4096&&type.length()<=32&&(url.startsWith("https://")||url.startsWith("http://"))){
                    synchronized(lock){if(winner[0]==null){winner[0]=new JSONObject().put("url",url).put("type",type);done.countDown();}}
                }
            }catch(Exception e){synchronized(lock){last[0]=PublicHttps.message(e,"取流失败");}}
            finally{if(remaining.decrementAndGet()==0)done.countDown();}},"LX-Race").start();
        }
        done.await(Math.min(10000,timeoutMs),TimeUnit.MILLISECONDS);
        synchronized(lock){if(winner[0]!=null)return winner[0];}
        throw new IOException(last[0]==null||last[0].isEmpty()?"音源没有返回可用地址":last[0]);
    }
    private JSONObject request(String source,String action,String type,JSONObject item,long timeout)throws Exception{
        String requestKey="my_"+UUID.randomUUID();
        CountDownLatch latch=new CountDownLatch(1);
        synchronized(pending){if(closed)throw new IOException("音源范围已变化，请重新取流。");pending.put(requestKey,latch);}
        JSONObject info=new JSONObject().put("type",type).put("musicInfo",item);
        JSONObject data=new JSONObject().put("source",source).put("action",action).put("info",info);
        JSONObject payload=new JSONObject().put("requestKey",requestKey).put("data",data);
        handler.post(()->callJs("request",payload.toString()));
        boolean received=false;
        try{received=latch.await(timeout,TimeUnit.MILLISECONDS);if(!received)throw new IOException("音源取流超时。");}
        finally{synchronized(pending){pending.remove(requestKey);if(!received)responses.remove(requestKey);}}
        synchronized(pending){
            JSONObject result=responses.remove(requestKey);
            if(result==null)throw new IOException("音源没有返回结果。");
            if(!result.optBoolean("status",false))throw new IOException(result.optString("errorMessage","音源取流失败。"));
            JSONObject res=result.optJSONObject("result");
            JSONObject d=res==null?null:res.optJSONObject("data");
            if(d==null)throw new IOException("音源没有返回数据。");
            if("musicUrl".equals(action)){
                String url=d.optString("url");
                if(url.isEmpty())throw new IOException("音源没有返回播放地址。");
                return new JSONObject().put("url",url);
            }
            return d;
        }
    }
    private void create(String code)throws Exception{
        QuickJSLoader.init();
        js=QuickJSContext.create();
        js.setConsole(new QuickJSContext.Console(){
            public void log(String message){}
            public void info(String message){}
            public void warn(String message){}
            public void error(String message){}
        });
        js.setMemoryLimit(32*1024*1024);js.setMaxStackSize(512*1024);
        JSObject global=js.getGlobalObject();
        global.setProperty("__lx_native_call__",(JSCallFunction)(args)->{nativeCall(args);return null;});
        global.setProperty("__lx_native_call__set_timeout",(JSCallFunction)(args)->{
            int id=((Number)args[0]).intValue();long delay=((Number)args[1]).longValue();
            if(!closed&&++timers<=LxWire.MAX_REQUESTS)handler.postDelayed(()->callJs("__set_timeout__",String.valueOf(id)),Math.min(LxWire.DEADLINE_MS,Math.max(0,delay)));return null;});
        global.setProperty("__lx_native_call__utils_str2b64",(JSCallFunction)(args)->Base64.encodeToString(String.valueOf(args[0]).getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP));
        global.setProperty("__lx_native_call__utils_b642buf",(JSCallFunction)(args)->{
            byte[] bytes=Base64.decode(String.valueOf(args[0]),Base64.DEFAULT);JSONArray out=new JSONArray();for(byte b:bytes)out.put(b);return out.toString();});
        global.setProperty("__lx_native_call__utils_str2md5",(JSCallFunction)(args)->{
            try{MessageDigest md=MessageDigest.getInstance("MD5");byte[] h=md.digest(java.net.URLDecoder.decode(String.valueOf(args[0]),"UTF-8").getBytes(StandardCharsets.UTF_8));
                StringBuilder sb=new StringBuilder();for(byte b:h)sb.append(String.format(Locale.ROOT,"%02x",b&255));return sb.toString();}catch(Exception e){return "";}});
        global.setProperty("__lx_native_call__utils_aes_encrypt",(JSCallFunction)(args)->{try{return aes(String.valueOf(args[0]),String.valueOf(args[1]),String.valueOf(args[2]),String.valueOf(args[3]));}catch(Exception e){return "";}});
        global.setProperty("__lx_native_call__utils_rsa_encrypt",(JSCallFunction)(args)->{try{return rsa(String.valueOf(args[0]),String.valueOf(args[1]),String.valueOf(args[2]));}catch(Exception e){return "";}});
        global.setProperty("__lx_native_call__utils_zlib",(JSCallFunction)LxQuickEngine::zlib);
        String preload=readAsset("web/sandbox/lx/user-api-preload.js");
        Diagnostics.log("lx-quick","preload "+preload.length()+"B");
        js.evaluate(preload,"user-api-preload.js");
        Diagnostics.log("lx-quick","preload ok");
        JSFunction setup=global.getJSFunction("lx_setup");
        setup.call(key,"lx","LX","","","","",code);setup.release();
        Diagnostics.log("lx-quick","setup ok, eval script "+code.length()+"B");
        js.evaluate(code,"plugin.js");
        Diagnostics.log("lx-quick","script ok");
    }
    private void nativeCall(Object[] args){
        try{
            if(closed||args.length<3||!key.equals(String.valueOf(args[0])))return;
            String action=String.valueOf(args[1]),data=String.valueOf(args[2]);
            if("init".equals(action)){
                JSONObject root=new JSONObject(data);
                if(!root.optBoolean("status",false)){initError=root.optString("errorMessage","音源初始化失败");}
                else{
                    JSONObject info=root.optJSONObject("info"),sources=info==null?null:info.optJSONObject("sources");
                    JSONObject out=new JSONObject();
                    if(sources!=null)for(Iterator<String> it=sources.keys();it.hasNext();){
                        String k=it.next();JSONObject row=sources.optJSONObject(k);if(row==null)continue;
                        if(!"music".equals(row.optString("type","music")))continue;
                        if(!"musicUrl".equals(row.optJSONArray("actions")==null?"":row.optJSONArray("actions").optString(0)))continue;
                        JSONArray actions=row.optJSONArray("actions");boolean lyric=false;
                        for(int i=0;actions!=null&&i<actions.length();i++)if("lyric".equals(actions.optString(i)))lyric=true;
                        out.put(k,new JSONObject().put("qualitys",row.optJSONArray("qualitys")==null?new JSONArray():row.optJSONArray("qualitys"))
                            .put("name",row.optString("name")).put("lyric",lyric));
                    }
                    capabilities=out;
                }
                initLatch.countDown();
            }else if("request".equals(action)){
                JSONObject root=new JSONObject(data);
                String requestKey=root.optString("requestKey");
                String url=root.optString("url");JSONObject options=root.optJSONObject("options");
                if(++requests>LxWire.MAX_REQUESTS)return;
                network.execute(()->{
                    String payload;
                    try{JSONObject response=http(url,options);payload=new JSONObject().put("requestKey",requestKey).put("error",JSONObject.NULL).put("response",response).toString();}
                    catch(Exception e){String msg=PublicHttps.message(e,"网络请求失败");Diagnostics.log("lx-quick","request_failed="+e.getClass().getSimpleName());try{payload=new JSONObject().put("requestKey",requestKey).put("error",msg).put("response",JSONObject.NULL).toString();}catch(Exception impossible){return;}}
                    final String out=payload;handler.post(()->callJs("response",out));
                });
            }else if("response".equals(action)){
                JSONObject root=new JSONObject(data);String requestKey=root.optString("requestKey");
                synchronized(pending){CountDownLatch latch=pending.remove(requestKey);if(latch!=null){responses.put(requestKey,root);latch.countDown();}}
            }
        }catch(Exception e){Diagnostics.log("lx-quick","callback_failed="+e.getClass().getSimpleName());}
    }
    private JSONObject http(String address,JSONObject options)throws Exception{
        if(closed)throw new IOException("音源范围已变化，请重新取流。");
        PluginHttp.Reply reply=transport.request(address,options);
        JSONObject response=new JSONObject().put("statusCode",reply.status).put("statusMessage",reply.statusMessage).put("url",reply.url)
            .put("headers",new JSONObject(reply.headers));
        boolean binary=options!=null&&options.optBoolean("binary",false);
        if(binary){JSONArray arr=new JSONArray();for(byte b:reply.bytes)arr.put(b);response.put("body",arr);}
        else{String text=new String(reply.bytes,StandardCharsets.UTF_8);try{response.put("body",new JSONObject(text));}
            catch(Exception e){try{response.put("body",new JSONArray(text));}catch(Exception notJson){response.put("body",text);}}}
        return response;
    }
    private void callJs(String action,String data){
        if(js==null||closed)return;
        try{JSObject global=js.getGlobalObject();JSFunction fn=global.getJSFunction("__lx_native__");fn.call(key,action,data);fn.release();}catch(Exception ignored){}
    }
    private static List<String> qualities(JSONObject cap,String want,boolean exact){
        List<String> declared=new ArrayList<>();JSONArray arr=cap.optJSONArray("qualitys");
        for(int i=0;arr!=null&&i<arr.length();i++){
            Object q=arr.opt(i);if(q instanceof String&&!((String)q).isEmpty())declared.add((String)q);
        }
        List<String> rows=LxRuntime.qualities(declared,want,exact);
        rows.removeIf(q->q!=null&&(q.equalsIgnoreCase("32k")||q.equalsIgnoreCase("64k")||q.equalsIgnoreCase("96k")||q.equalsIgnoreCase("low")));
        return rows;
    }
    private static String zlib(Object[] args){
        try{
            if(args.length!=2||!(args[0] instanceof String)||!(args[1] instanceof String))return "null";
            String input=(String)args[1];if(input.length()>4*LxRuntime.ZLIB_INPUT+2)return "null";
            JSONArray values=new JSONArray(input);if(values.length()>LxRuntime.ZLIB_INPUT)return "null";
            byte[] bytes=new byte[values.length()];
            for(int i=0;i<bytes.length;i++){
                Object v=values.get(i);if(!(v instanceof Number))return "null";
                double n=((Number)v).doubleValue();if(n<0||n>255||n!=(int)n)return "null";bytes[i]=(byte)n;
            }
            byte[] result=LxRuntime.zlib((String)args[0],bytes);
            StringBuilder out=new StringBuilder(result.length*3+2).append('[');
            for(int i=0;i<result.length;i++){if(i>0)out.append(',');out.append(result[i]&255);}
            return out.append(']').toString();
        }catch(Exception invalid){return "null";}
    }
    private static String aes(String data,String key,String iv,String mode)throws Exception{
        Cipher cipher=Cipher.getInstance(mode);SecretKeySpec secret=new SecretKeySpec(Base64.decode(key,Base64.DEFAULT),"AES");
        if(iv==null||iv.isEmpty())cipher.init(Cipher.ENCRYPT_MODE,secret);else{byte[] ivb=new byte[16];byte[] src=Base64.decode(iv,Base64.DEFAULT);System.arraycopy(src,0,ivb,0,Math.min(src.length,16));cipher.init(Cipher.ENCRYPT_MODE,secret,new IvParameterSpec(ivb));}
        return Base64.encodeToString(cipher.doFinal(Base64.decode(data,Base64.DEFAULT)),Base64.NO_WRAP);
    }
    private static String rsa(String data,String publicKey,String padding)throws Exception{
        X509EncodedKeySpec spec=new X509EncodedKeySpec(Base64.decode(publicKey.trim(),Base64.DEFAULT));
        Cipher cipher=Cipher.getInstance(padding);cipher.init(Cipher.ENCRYPT_MODE,KeyFactory.getInstance("RSA").generatePublic(spec));
        return Base64.encodeToString(cipher.doFinal(Base64.decode(data,Base64.DEFAULT)),Base64.NO_WRAP);
    }
    private String readAsset(String path)throws IOException{
        try(InputStream in=context.getAssets().open(path)){ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] b=new byte[8192];int n;while((n=in.read(b))>0)out.write(b,0,n);return out.toString("UTF-8");}
    }
    boolean finish(){
        closed=true;initLatch.countDown();network.shutdownNow();handler.removeCallbacksAndMessages(null);
        synchronized(pending){pending.values().forEach(CountDownLatch::countDown);pending.clear();responses.clear();}
        handler.post(()->{try{if(js!=null){js.destroy();js=null;}}catch(Exception ignored){}finally{thread.quit();}});
        try{thread.join(500);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
        return !thread.isAlive();
    }
}
