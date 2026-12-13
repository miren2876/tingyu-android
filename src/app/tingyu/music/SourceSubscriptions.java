package app.tingyu.music;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.json.JSONArray;
import org.json.JSONObject;

/** A confirmed subscription imports sequentially; a failed member never replaces installed bytes. */
final class SourceSubscriptions {
    static final int MAX_FEED=1024*1024;
    private static final java.util.regex.Pattern DATA_WRAPPER=java.util.regex.Pattern.compile("^(?:module\\.exports\\s*=\\s*|export\\s+default\\s+)");
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final SourcePlugins plugins;
    private final Library library;
    private final SharedPreferences prefs;
    private final BiConsumer<String,Object> send;
    private Batch active;
    SourceSubscriptions(Context context,SourcePlugins plugins,BiConsumer<String,Object> send){
        this.plugins=plugins;this.send=send;library=Library.get(context);prefs=context.getSharedPreferences("source_subscriptions",Context.MODE_PRIVATE);
    }
    String catalog(){
        JSONArray rows=new JSONArray();
        for(String key:prefs.getAll().keySet())try{rows.put(new JSONObject(prefs.getString(key,"{}")));}catch(Exception ignored){}
        return rows.toString();
    }
    static final class Saved {
        final String host;
        final int count;
        private final String id,raw;
        private Saved(String id,String raw)throws Exception{
            this.id=id;this.raw=raw;JSONObject row=new JSONObject(raw);host=PublicHttps.httpsAddress(row.getString("url")).getHost();count=Math.max(0,row.optInt("count"));
        }
    }
    List<Saved> saved(){
        List<Saved> list=new ArrayList<>();
        for(String id:new java.util.TreeSet<>(prefs.getAll().keySet()))if(id.matches("sub-[a-f0-9]{24}"))try{list.add(new Saved(id,prefs.getString(id,"")));}catch(Exception ignored){}
        return list;
    }
    static final class Batch {
        private final boolean nativeReview;
        private final Consumer<JSONObject> reply;
        private volatile boolean cancelled;
        private Batch(boolean nativeReview,Consumer<JSONObject> reply){this.nativeReview=nativeReview;this.reply=reply;}
        void cancel(){cancelled=true;}
    }
    private static final class Plan {
        final String origin;
        final JSONArray rows;
        final boolean tracks;
        final Saved expected;
        Plan(String origin,JSONArray rows,boolean tracks,Saved expected){this.origin=origin;this.rows=rows;this.tracks=tracks;this.expected=expected;}
    }
    static final class Review {
        final String host;
        final List<String> labels;
        final boolean tracks,subscribe;
        private final SourceApproval<Plan> approval;
        private Review(Plan plan)throws Exception{
            host=plan.origin.isEmpty()?"本地文件":URI.create(plan.origin).getHost();tracks=plan.tracks;subscribe=!tracks&&!plan.origin.isEmpty();
            List<String> summary=new ArrayList<>();for(int i=0;i<plan.rows.length();i++){
                JSONObject row=plan.rows.getJSONObject(i);String member=URI.create(row.getString("url")).getHost();
                summary.add(row.optString(tracks?"title":"name")+" · "+member);
            }labels=java.util.Collections.unmodifiableList(summary);approval=new SourceApproval<>(plan);
        }
        void cancel(){approval.cancel();}
    }
    void previewFile(String text,BiConsumer<Review,String> reply){preview(text,"",null,reply);}
    void previewUrl(String address,BiConsumer<Review,String> reply){preview("",address,null,reply);}
    void previewSaved(Saved selected,BiConsumer<Review,String> reply){preview("","",selected,reply);}
    private void preview(String text,String address,Saved selected,BiConsumer<Review,String> reply){IO.execute(()->{try{
        if(selected!=null&&!current(selected)){reply.accept(null,"订阅已变化，请重新打开。");return;}
        String origin=selected==null?address:new JSONObject(selected.raw).getString("url");
        String body=text;
        if(!origin.isEmpty()){
            PublicHttps.Data got=PublicHttps.getHttps(SourceVersions.url(origin).toASCIIString(),MAX_FEED,"application/json");
            origin=SourceVersions.url(got.uri.toASCIIString()).toASCIIString();body=got.utf8();
            if(selected!=null&&!origin.equals(new JSONObject(selected.raw).getString("url")))throw new IOException("订阅地址已改变。");
        }
        if(selected!=null&&!current(selected)){reply.accept(null,"订阅已变化，请重新打开。");return;}
        String decoded=clean(body);
        JSONObject object=DATA_WRAPPER.matcher(decoded).find()?audioDocument(decoded):decoded.startsWith("{")?new JSONObject(decoded):null;
        boolean tracks=object!=null&&"tingyu-sources-v1".equals(object.optString("format"));
        if(tracks&&selected!=null)throw new IOException("订阅格式已变化。");
        JSONArray rows=tracks?audioRows(object):parse(decoded,origin,true);
        reply.accept(new Review(new Plan(origin,rows,tracks,selected)),null);
    }catch(Exception failure){reply.accept(null,"未能读取清单。请使用 1 MB 内的听屿音源 JSON 或包含公开 HTTPS 插件的订阅。");}});}
    synchronized Batch confirm(Review review,Consumer<JSONObject> reply){
        if(active!=null)return null;
        Plan plan=review.approval.confirm();if(plan==null)return null;
        Batch batch=new Batch(true,reply);active=batch;IO.execute(()->launch(batch,plan,""));return batch;
    }
    private boolean current(Saved selected){return selected.raw.equals(prefs.getString(selected.id,""));}
    synchronized void cancel(){if(active!=null&&!active.nativeReview)active.cancel();}
    synchronized void remove(String id){removeSaved(id,null,null);}
    synchronized void remove(Saved selected,BiConsumer<Boolean,String> reply){removeSaved(selected.id,selected,reply);}
    private void removeSaved(String id,Saved expected,BiConsumer<Boolean,String> reply){
        boolean allowed=id!=null&&id.matches("sub-[a-f0-9]{24}")&&active==null&&(expected==null||current(expected));
        boolean removed=false;
        if(allowed){String before=prefs.getString(id,null);if(before!=null){
            removed=prefs.edit().remove(id).commit();if(!removed)prefs.edit().putString(id,before).apply();
        }}
        String message=removed?"已取消订阅，已导入的插件保留。":"未取消订阅：状态已变化、正在处理或无法保存。";
        send.accept(removed?"source-changed":"source-error",message);if(reply!=null)reply.accept(removed,message);
    }
    void refresh(String id){
        try{JSONObject saved=new JSONObject(prefs.getString(id,"{}"));start("",saved.getString("url"),saved.optString("domains"));}
        catch(Exception e){send.accept("source-error","订阅不存在，请重新导入。");}
    }
    synchronized void start(String text,String address,String domains){
        if(active!=null){send.accept("source-error","订阅正在处理，请等待或取消。");return;}
        Batch batch=new Batch(false,row->send.accept("source-batch",row));active=batch;
        IO.execute(()->{try{
            String origin=address==null?"":address,body=text;
            if(!origin.isEmpty()){
                URI uri=PublicHttps.parse(origin,null);PublicHttps.Data got=PublicHttps.get(uri.toString(),null,MAX_FEED,"application/json");
                origin=got.uri.toASCIIString();body=got.utf8();
            }
            launch(batch,new Plan(origin,parse(body,origin),false,null),domains);
        }catch(Exception failure){stop(batch,"无法读取订阅，旧插件未改动。");}});
    }
    private void launch(Batch batch,Plan plan,String domains){
        try{
            if(plan.expected!=null&&!current(plan.expected)){stop(batch,"订阅已变化，未应用这次确认。");return;}
            if(batch.cancelled){finish(batch,plan.rows.length(),0,0,new JSONArray());return;}
            if(plan.tracks){library.saveUrls(plan.rows);send.accept("library","");finish(batch,plan.rows.length(),plan.rows.length(),plan.rows.length(),new JSONArray());return;}
            if(!plan.origin.isEmpty()){
                String id=plan.expected!=null?plan.expected.id:"sub-"+SourcePlugins.digest(plan.origin.getBytes(StandardCharsets.UTF_8)).substring(0,24);
                String keep=plan.expected==null?(domains==null?"":domains):new JSONObject(plan.expected.raw).optString("domains");
                JSONObject merged=new JSONObject().put("id",id).put("url",plan.origin).put("domains",keep).put("count",plan.rows.length());
                String before=prefs.getString(id,null);if(!prefs.edit().putString(id,merged.toString()).commit()){
                    prefs.edit().putString(id,before).apply();throw new IOException("无法保存订阅地址。");
                }
            }
            next(batch,plan.rows,0,0,new JSONArray(),domains);
        }catch(Exception failed){stop(batch,"未能保存清单，原有数据保留。");}
    }
    private void next(Batch batch,JSONArray rows,int at,int success,JSONArray failures,String domains){
        try{
            if(batch.cancelled||at>=rows.length()){finish(batch,rows.length(),at,success,failures);return;}
            JSONObject row=rows.getJSONObject(at);
            batch.reply.accept(new JSONObject().put("done",false).put("total",rows.length()).put("completed",at).put("name",row.optString("name")).put("success",success));
            plugins.installSubscription(row,domains,batch.nativeReview,problem->IO.execute(()->{
                if(!problem.isEmpty())failures.put(row.optString("name")+"："+problem);
                next(batch,rows,at+1,success+(problem.isEmpty()?1:0),failures,domains);
            }));
        }catch(Exception e){stop(batch,"订阅处理未完成，已完成的插件保留。");}
    }
    private synchronized void release(Batch batch){if(active==batch)active=null;}
    private void stop(Batch batch,String error){
        release(batch);if(!batch.nativeReview)send.accept("source-error",error);
        else try{batch.reply.accept(new JSONObject().put("done",true).put("error",error));}catch(Exception ignored){}
    }
    private void finish(Batch batch,int total,int count,int success,JSONArray failures)throws Exception{
        release(batch);send.accept("source-changed","清单处理结束，已保存内容保留。");
        batch.reply.accept(new JSONObject().put("done",true).put("cancelled",batch.cancelled&&count<total).put("total",total).put("completed",count).put("success",success).put("failures",failures));
    }
    private static String clean(String text)throws IOException{
        if(text==null||text.getBytes(StandardCharsets.UTF_8).length>MAX_FEED)throw new IOException("清单超过 1 MB。");
        return text.replaceFirst("^\uFEFF", "").trim();
    }
    static JSONArray parse(String text,String origin)throws Exception{return parse(text,origin,false);}
    static JSONArray parse(String text,String origin,boolean strict)throws Exception{
        String clean=clean(text);JSONArray input=clean.startsWith("[")?new JSONArray(clean):new JSONObject(clean).optJSONArray("plugins");
        if(input==null||input.length()==0||input.length()>100)throw new IOException("订阅需要含 1–100 个 plugins 条目。");
        JSONArray out=new JSONArray();Set<String> seen=new LinkedHashSet<>();
        for(int i=0;i<input.length();i++){
            Object raw=input.opt(i);JSONObject row=raw instanceof JSONObject?(JSONObject)raw:null;
            String address=row==null?(raw instanceof String?(String)raw:""):row.optString("url",row.optString("srcUrl"));
            try{
                if(address.trim().isEmpty())continue;
                String resolved=origin.isEmpty()?address:URI.create(origin).resolve(address).toASCIIString();
                URI url=strict?SourceVersions.url(resolved):PublicHttps.httpsAddress(resolved);
                if(!seen.add(url.toASCIIString()))continue;
                out.put(new JSONObject().put("url",url.toASCIIString())
                    .put("name",row==null?url.getHost():Library.label(row.optString("name",row.optString("platform")),url.getHost(),80))
                    .put("mode",row!=null&&"lx".equalsIgnoreCase(row.optString("protocol",row.optString("type")))?"lx":"musicfree"));
            }catch(Exception ignored){}
        }
        if(out.length()==0)throw new IOException("订阅里没有有效的 HTTPS 插件地址。");
        return out;
    }
    static JSONObject audioDocument(String text)throws Exception{
        String data=DATA_WRAPPER.matcher(clean(text)).replaceFirst("").replaceFirst(";\\s*$","");
        org.json.JSONTokener parser=new org.json.JSONTokener(data);
        Object root=parser.nextValue();
        if(!(root instanceof JSONObject)||parser.nextClean()!='\0'||!"tingyu-sources-v1".equals(((JSONObject)root).optString("format")))
            throw new IOException("不是听屿静态音源清单。");
        return (JSONObject)root;
    }
    static JSONArray audioRows(JSONObject object)throws Exception{return audioRows(object,null);}
    static JSONArray audioRows(JSONObject object,Set<String> allowed)throws Exception{
        JSONArray rows=object.getJSONArray("tracks"),out=new JSONArray();
        if(rows.length()<1||rows.length()>100)throw new IOException("音源清单需要 1–100 首。");
        Set<String> seen=new LinkedHashSet<>();
        for(int i=0;i<rows.length();i++){
            JSONObject row=rows.getJSONObject(i);String title=Library.label(row.optString("title"),"",160);
            if(title.isEmpty())throw new IOException("音频缺少标题。");
            URI uri=PublicHttps.httpsAddress(row.getString("url"));
            String address=PublicHttps.parse(uri.toASCIIString(),allowed).normalize().toASCIIString();
            if(seen.add(address))out.put(new JSONObject().put("title",title).put("artist",Library.label(row.optString("artist"),"",160)).put("url",address));
        }return out;
    }
}
