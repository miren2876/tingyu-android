package app.tingyu.music;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** A confirmed subscription imports sequentially; a failed member never replaces its installed bytes. */
final class SourceSubscriptions {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final SourcePlugins plugins;
    private final SharedPreferences prefs;
    private final BiConsumer<String,Object> send;
    private final AtomicBoolean busy=new AtomicBoolean();
    private volatile boolean cancelled;
    SourceSubscriptions(Context context,SourcePlugins plugins,BiConsumer<String,Object> send){
        this.plugins=plugins;this.send=send;prefs=context.getSharedPreferences("source_subscriptions",Context.MODE_PRIVATE);
    }
    String catalog(){
        JSONArray rows=new JSONArray();
        for(String key:prefs.getAll().keySet())try{rows.put(new JSONObject(prefs.getString(key,"{}")));}catch(Exception ignored){}
        return rows.toString();
    }
    void cancel(){cancelled=true;}
    void remove(String id){prefs.edit().remove(id).apply();send.accept("source-changed","已取消订阅，已导入插件保留。");}
    void refresh(String id){
        try{JSONObject saved=new JSONObject(prefs.getString(id,"{}"));start("",saved.getString("url"),saved.optString("domains"));}
        catch(Exception e){send.accept("source-error","订阅不存在，请重新导入。");}
    }
    void start(String text,String address,String domains){
        if(!busy.compareAndSet(false,true)){send.accept("source-error","订阅正在处理，请等待或取消。");return;}
        cancelled=false;
        IO.execute(()->{
            try{
                String origin=address==null?"":address;
                if(!origin.isEmpty()){
                    URI uri=PublicHttps.parse(origin,null);
                    PublicHttps.Data got=PublicHttps.get(uri.toString(),null,1024*1024,"application/json");
                    origin=got.uri.toASCIIString();textStart(got.utf8(),origin,domains);
                }else textStart(text,"",domains);
            }catch(Exception e){busy.set(false);send.accept("source-error",PublicHttps.message(e,"无法读取订阅，旧插件未改动。"));}
        });
    }
    private void textStart(String text,String origin,String domains)throws Exception{
        JSONArray rows=parse(text,origin);
        String id=origin.isEmpty()?"":"sub-"+SourcePlugins.digest(origin.getBytes(java.nio.charset.StandardCharsets.UTF_8)).substring(0,24);
        if(!id.isEmpty()){
            JSONObject record=new JSONObject().put("id",id).put("url",origin).put("domains",domains==null?"":domains).put("count",rows.length());
            if(!prefs.edit().putString(id,record.toString()).commit())throw new IOException("无法保存订阅地址。");
        }
        next(rows,0,0,new JSONArray(),origin,domains);
    }
    private void next(JSONArray rows,int at,int success,JSONArray failures,String origin,String domains){
        try{
            if(cancelled||at>=rows.length()){
                busy.set(false);
                send.accept("source-batch",new JSONObject().put("done",true).put("cancelled",cancelled).put("total",rows.length()).put("completed",at).put("success",success).put("failures",failures));return;
            }
            JSONObject row=rows.getJSONObject(at);
            send.accept("source-batch",new JSONObject().put("done",false).put("total",rows.length()).put("completed",at).put("name",row.optString("name")).put("success",success));
            plugins.installSubscription(row,domains,problem->IO.execute(()->{
                if(!problem.isEmpty())failures.put(row.optString("name")+"："+problem);
                next(rows,at+1,success+(problem.isEmpty()?1:0),failures,origin,domains);
            }));
        }catch(Exception e){busy.set(false);send.accept("source-error",PublicHttps.message(e,"订阅处理失败，已完成的插件保留。"));}
    }
    static JSONArray parse(String text,String origin)throws Exception{
        if(text==null||text.length()>1024*1024)throw new IOException("订阅清单超过 1MB。");
        String clean=text.replaceFirst("^\uFEFF","").trim();
        JSONArray input=clean.startsWith("[")?new JSONArray(clean):new JSONObject(clean).optJSONArray("plugins");
        if(input==null||input.length()==0||input.length()>100)throw new IOException("订阅需要含 1–100 个 plugins 条目。");
        JSONArray out=new JSONArray();Set<String> seen=new LinkedHashSet<>();
        for(int i=0;i<input.length();i++){
            Object raw=input.opt(i);JSONObject row=raw instanceof JSONObject?(JSONObject)raw:null;
            String address=row==null?String.valueOf(raw):row.optString("url",row.optString("srcUrl"));
            try{
                URI url=PublicHttps.parse(origin.isEmpty()?address:URI.create(origin).resolve(address).toASCIIString(),null);
                if(!"https".equalsIgnoreCase(url.getScheme()))continue;
                if(!seen.add(url.toASCIIString()))continue;
                out.put(new JSONObject().put("url",url.toASCIIString()).put("name",row==null?url.getHost():row.optString("name",row.optString("platform",url.getHost()))).put("mode",row!=null&&"lx".equalsIgnoreCase(row.optString("protocol",row.optString("type")))?"lx":"musicfree"));
            }catch(Exception ignored){}
        }
        if(out.length()==0)throw new IOException("订阅里没有有效的 HTTPS 插件地址。");
        return out;
    }
}
