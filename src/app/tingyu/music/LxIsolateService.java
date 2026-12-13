package app.tingyu.music;

import android.app.Service;
import android.content.Intent;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Messenger;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import org.json.JSONObject;

/** Runs the existing LX playback engine with an isolated UID and no application permissions. */
public final class LxIsolateService extends Service {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Messenger receiver=new Messenger(new Handler(Looper.getMainLooper(),message->{
        if(message.what!=LxWire.START)return false;
        ParcelFileDescriptor socket=message.getData().getParcelable(LxWire.SOCKET);
        if(socket!=null)begin(socket);
        return true;
    }));
    private volatile Run active;
    private LxQuickEngine cachedEngine;
    private String cachedCode="";

    @Override public IBinder onBind(Intent intent){return Process.isIsolated()?receiver.getBinder():null;}
    private void begin(ParcelFileDescriptor socket){
        if(!Process.isIsolated()||active!=null){LxPlaybackClient.close(socket);return;}
        Run run=new Run(socket);active=run;main.postDelayed(run.deadline,LxWire.DEADLINE_MS);
        new Thread(run::run,"LX-isolated-job").start();
    }
    @Override public boolean onUnbind(Intent intent){if(active!=null){terminate();return false;}return cachedEngine!=null;}
    @Override public void onRebind(Intent intent){}
    @Override public void onDestroy(){if(active!=null)terminate();if(cachedEngine!=null){cachedEngine.finish();cachedEngine=null;}super.onDestroy();}
    private synchronized LxQuickEngine engineFor(String code,LxQuickEngine.Transport transport){
        if(cachedEngine!=null&&cachedCode.equals(code)){cachedEngine.setTransport(transport);return cachedEngine;}
        if(cachedEngine!=null)cachedEngine.finish();
        cachedEngine=new LxQuickEngine(this,transport);cachedCode=code;return cachedEngine;
    }
    private void terminate(){
        if(Process.isIsolated())Process.killProcess(Process.myPid());
    }
    private final class Run {
        final ParcelFileDescriptor socket;
        private volatile boolean ending;
        final Runnable deadline=()->{if(active==this)terminate();};
        Run(ParcelFileDescriptor socket){this.socket=socket;}
        void run(){
            LxWire wire=new LxWire(new FileInputStream(socket.getFileDescriptor()),new FileOutputStream(socket.getFileDescriptor()));
            LxQuickEngine engine=null;
            JSONObject result;
            try{
                String op=wire.readText(16),code=wire.readText(LxWire.SCRIPT_MAX);
                JSONObject args=new JSONObject(wire.readText(LxWire.MESSAGE_MAX));
                engine=engineFor(code,(address,options)->request(wire,address,options));
                JSONObject value="play".equals(op)?engine.play(code,args):"lyric".equals(op)?engine.lyric(args):engine.inspect(code);
                result=new JSONObject().put("value",value);
            }catch(Exception | LinkageError failure){
                String reason=failure.getMessage();result=SourceSandbox.error(reason==null||reason.trim().isEmpty()?"洛雪脚本未在隔离环境中完成，请检查脚本或网络。":reason);
            }
            ending=true;
            synchronized(this){
                // Only the last bounded HTTP exchange can still own the socket.
                active=null;main.removeCallbacks(deadline);
                try{wire.out.writeByte(LxWire.RESULT);wire.writeText(result.toString(),LxWire.MESSAGE_MAX);}
                catch(Exception ignored){}
                finally{LxPlaybackClient.close(socket);}
            }
        }
        private synchronized PluginHttp.Reply request(LxWire wire,String address,JSONObject options)throws Exception{
            if(ending||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
            byte[] destination=LxWire.text(address,4096),request=LxWire.text(options==null?"{}":options.toString(),LxWire.MESSAGE_MAX);
            wire.out.writeByte(LxWire.HTTP);wire.writeBytes(destination,4096);wire.writeBytes(request,LxWire.MESSAGE_MAX);
            JSONObject reply=new JSONObject(wire.readText(LxWire.MESSAGE_MAX));
            if(reply.has("error"))throw new java.io.IOException(reply.getString("error"));
            return new PluginHttp.Reply(reply.getString("url"),reply.getInt("status"),wire.readBytes(LxWire.RESPONSE_MAX),
                PluginHttp.responseHeaders(reply.getJSONObject("headers")),reply.optString("statusMessage"));
        }
    }
}
