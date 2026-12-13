package app.tingyu.music;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URLEncoder;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** Hosts only the bounded network broker; it never creates a VM or evaluates source code. */
final class LxPlaybackClient {
    private static final Semaphore SLOTS=new Semaphore(2);
    private static final ThreadPoolExecutor BROKERS=new ThreadPoolExecutor(2,2,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(2));
    private static final String UA="Mozilla/5.0 (Linux; Android 14) Tingyu/LXDesktop";
    private static final Object SERVICE_LOCK=new Object();
    private static Messenger SERVICE;
    private static boolean CONNECTING;
    private static ServiceConnection CONNECTION;
    private static final java.util.ArrayList<Consumer<Messenger>> WAITING=new java.util.ArrayList<>();
    private final Context context;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final String op,code,args;
    private final Set<String> approved;
    private final Consumer<JSONObject> reply;
    private final Runnable deadline=()->finish(SourceSandbox.error("洛雪取流超时，请重试。"));
    private ParcelFileDescriptor socket;
    private Future<?> broker;
    private boolean admitted;
    private volatile boolean closed;

    LxPlaybackClient(Context context,String op,String code,JSONObject args,Set<String> approved,Consumer<JSONObject> reply){
        this.context=context.getApplicationContext();appContext=this.context;this.op=op;this.code=code;this.args=args==null?"{}":args.toString();
        this.approved=PluginHttp.scope(approved);this.reply=reply;
    }
    void start(){
        if(closed)return;
        admitted=SLOTS.tryAcquire();
        if(!admitted){finish(SourceSandbox.error("洛雪隔离环境正在处理其他任务。"));return;}
        main.postDelayed(deadline,LxWire.DEADLINE_MS+1000);
        ensureService(messenger->{
            if(closed)return;
            if(messenger==null){finish(SourceSandbox.error("无法连接洛雪隔离服务。"));return;}
            try{
                ParcelFileDescriptor[] channels=ParcelFileDescriptor.createSocketPair();socket=channels[0];
                try(ParcelFileDescriptor remote=channels[1]){
                    Message start=Message.obtain(null,LxWire.START);Bundle data=new Bundle();data.putParcelable(LxWire.SOCKET,remote);start.setData(data);
                    messenger.send(start);
                }
                final ParcelFileDescriptor local=socket;
                broker=BROKERS.submit(()->serve(local));
            }catch(Exception failure){finish(SourceSandbox.error("无法启动洛雪隔离任务。"));}
        });
    }
    private static void ensureService(Consumer<Messenger> ready){
        synchronized(SERVICE_LOCK){if(SERVICE!=null){ready.accept(SERVICE);return;}WAITING.add(ready);if(CONNECTING)return;CONNECTING=true;}
        final Context app=appContext;
        if(app==null){deliver(null);return;}
        final ServiceConnection connection=new ServiceConnection(){
            @Override public void onServiceConnected(ComponentName name,IBinder binder){synchronized(SERVICE_LOCK){SERVICE=new Messenger(binder);CONNECTING=false;}deliver(SERVICE);}
            @Override public void onServiceDisconnected(ComponentName name){invalidateService();deliver(null);}
            @Override public void onNullBinding(ComponentName name){invalidateService();deliver(null);}
            @Override public void onBindingDied(ComponentName name){onServiceDisconnected(name);}
        };
        synchronized(SERVICE_LOCK){CONNECTION=connection;}
        try{
            boolean bound=Build.VERSION.SDK_INT>=29
                ?app.bindIsolatedService(new Intent(app,LxIsolateService.class),Context.BIND_AUTO_CREATE,"tingyulx",app.getMainExecutor(),connection)
                :app.bindService(new Intent(app,LxIsolateService.class),connection,Context.BIND_AUTO_CREATE);
            if(!bound){synchronized(SERVICE_LOCK){CONNECTION=null;}deliver(null);}
        }catch(RuntimeException unavailable){synchronized(SERVICE_LOCK){CONNECTION=null;}deliver(null);}
    }
    static void invalidateService(){
        synchronized(SERVICE_LOCK){
            ServiceConnection old=CONNECTION;CONNECTION=null;SERVICE=null;CONNECTING=false;
            if(old!=null&&appContext!=null)try{appContext.unbindService(old);}catch(RuntimeException ignored){}
        }
    }
    private static void deliver(Messenger messenger){
        java.util.List<Consumer<Messenger>> callbacks;
        synchronized(SERVICE_LOCK){CONNECTING=false;callbacks=new java.util.ArrayList<>(WAITING);WAITING.clear();}
        for(Consumer<Messenger> callback:callbacks)callback.accept(messenger);
    }
    private static Context appContext;
    void cancel(){finish(SourceSandbox.cancelled());}

    private void serve(ParcelFileDescriptor local){
        try{
            if(closed)return;
            LxWire wire=new LxWire(new FileInputStream(local.getFileDescriptor()),new FileOutputStream(local.getFileDescriptor()));
            wire.writeText(op,16);wire.writeText(code,LxWire.SCRIPT_MAX);wire.writeText(args,LxWire.MESSAGE_MAX);
            int requested=0;
            while(!closed){
                int kind=wire.in.readUnsignedByte();
                if(kind==LxWire.RESULT){
                    JSONObject received=new JSONObject(wire.readText(LxWire.MESSAGE_MAX)),value=received.optJSONObject("value");
                    JSONObject result=value==null?SourceSandbox.error(received.optString("error","洛雪脚本未返回结果，请检查脚本或网络。")):cleanResult(op,value);
                    main.post(()->finish(result));return;
                }
                if(kind!=LxWire.HTTP||++requested>LxWire.MAX_REQUESTS)throw new IOException("洛雪请求超出范围。");
                String address=wire.readText(4096);
                JSONObject options=new JSONObject(wire.readText(LxWire.MESSAGE_MAX));
                if(closed||Thread.currentThread().isInterrupted())return;
                PluginHttp.Reply response;
                try{response=http(address,options,approved);}
                catch(Exception denied){
                    if(closed||Thread.currentThread().isInterrupted())return;
                    wire.writeText(SourceSandbox.error("洛雪请求失败，请检查网络或已批准域名。").toString(),LxWire.MESSAGE_MAX);continue;
                }
                if(closed)return;
                JSONObject summary=new JSONObject().put("url",response.url).put("status",response.status)
                    .put("statusMessage",response.statusMessage).put("headers",new JSONObject(response.headers));
                wire.writeText(summary.toString(),LxWire.MESSAGE_MAX);wire.writeBytes(response.bytes,LxWire.RESPONSE_MAX);
            }
        }catch(Exception failure){main.post(()->finish(SourceSandbox.error(PublicHttps.message(failure,"洛雪隔离任务未完成，请重试。"))));}
    }
    static JSONObject cleanResult(String op,JSONObject value)throws Exception{
        if(value==null)return SourceSandbox.error("洛雪脚本未返回结果，请检查脚本或网络。");
        if("play".equals(op)){
            String url=PublicHttps.media(value.getString("url"),null).toASCIIString(),type=value.optString("type");
            if(type.length()>32)throw new IOException("无效的音质字段。");
            return new JSONObject().put("value",new JSONObject().put("url",url).put("type",type).put("provider",value.optString("provider")));
        }
        if("lyric".equals(op)){
            String text=value.optString("text"),translation=value.optString("translation");
            if(text.trim().isEmpty()||text.length()>90000||translation.length()>90000)throw new IOException("歌词格式无效。");
            return new JSONObject().put("value",new JSONObject().put("text",text).put("translation",translation));
        }
        if("inspect".equals(op)){
            JSONArray providers=value.optJSONArray("providers");if(providers==null)throw new IOException("音源声明缺失。");
            JSONArray safe=new JSONArray();
            for(int i=0;i<Math.min(12,providers.length());i++){
                JSONObject row=providers.optJSONObject(i);if(row==null)continue;
                String key=row.optString("key");if(!key.matches("[a-z\\d_-]{1,24}"))continue;
                safe.put(new JSONObject().put("key",key).put("name",Library.label(row.optString("name"),key,40))
                    .put("quality",Library.label(row.optString("quality"),"auto",32))
                    .put("qualitys",row.optJSONArray("qualitys")==null?new JSONArray():row.optJSONArray("qualitys"))
                    .put("lyric",row.optBoolean("lyric")));
            }
            if(safe.length()==0)throw new IOException("音源没有可用平台。");
            return new JSONObject().put("value",new JSONObject().put("name",Library.label(value.optString("name"),"LX 自定义源",80))
                .put("version",Library.label(value.optString("version"),"",32)).put("providers",safe));
        }
        throw new IOException("不支持的洛雪操作。");
    }
    static PluginHttp.Reply http(String address,JSONObject options,Set<String> approved)throws Exception{
        String method=options.optString("method","GET").toUpperCase(Locale.ROOT);
        Map<String,String> headers=PluginHttp.scriptHeaders(options.optJSONObject("headers"));headers.putIfAbsent("user-agent",UA);
        Object raw=options.opt("body");String body=raw instanceof JSONObject||raw instanceof JSONArray||raw instanceof String?raw.toString():"";
        JSONObject form=options.optJSONObject("form");
        if(form!=null){
            StringBuilder result=new StringBuilder();
            for(Iterator<String> keys=form.keys();keys.hasNext();){
                String key=keys.next();if(result.length()>0)result.append('&');
                result.append(URLEncoder.encode(key,"UTF-8")).append('=').append(URLEncoder.encode(form.optString(key),"UTF-8"));
                if(result.length()>65536)throw new IOException("洛雪请求体过大。");
            }
            body=result.toString();
        }
        return PluginHttp.request(address,method,headers,body,approved,4000,LxWire.RESPONSE_MAX);
    }
    private void finish(JSONObject result){
        if(closed)return;
        closed=true;
        String error=result==null?"":result.optString("error","");
        if(error.contains("EPIPE")||error.contains("隔离任务未完成")||error.contains("无法连接")||error.contains("取流超时"))invalidateService();main.removeCallbacks(deadline);
        close(socket);socket=null;
        if(broker!=null){broker.cancel(true);BROKERS.purge();}
        if(admitted){SLOTS.release();admitted=false;}
        reply.accept(result);
    }
    static void close(ParcelFileDescriptor socket){
        if(socket==null)return;
        try{Os.shutdown(socket.getFileDescriptor(),OsConstants.SHUT_RDWR);}catch(Exception ignored){}
        try{socket.close();}catch(IOException ignored){}
    }
}
