package app.tingyu.music;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Static manifests are data; reviewed request scope stays fixed for both engines. */
public final class StaticSourceFeedCheck {
    private interface Call {void run()throws Exception;}
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    private static void reject(Call call,String why)throws Exception{
        try{call.run();throw new AssertionError(why);}catch(IOException|JSONException expected){}
    }
    public static void main(String[] args)throws Exception{
        JSONObject doc=new JSONObject().put("format","tingyu-sources-v1").put("tracks",new JSONArray()
            .put(new JSONObject().put("title","示例").put("url","https://publisher.example/demo.wav").put("ignored","not a library field")));
        String json=doc.toString();
        for(String text:new String[]{json,"\uFEFFmodule.exports = "+json+";", "export default "+json+";"}){
            JSONArray rows=SourceSubscriptions.audioRows(SourceSubscriptions.audioDocument(text),Collections.singleton("publisher.example"));
            check(rows.length()==1&&"示例".equals(rows.getJSONObject(0).getString("title"))&&!rows.getJSONObject(0).has("ignored"),"static data round trip");
        }
        reject(()->SourceSubscriptions.audioDocument("module.exports = "+json+"; after();"),"trailing code is not a data manifest");
        reject(()->SourceSubscriptions.audioDocument("export default []"),"wrong data type");
        reject(()->SourceSubscriptions.audioRows(doc,Collections.emptySet()),"empty scope cannot accept media");
        reject(()->SourceSubscriptions.audioRows(doc,Collections.singleton("other.example")),"manifest stays within the selected scope");
        JSONObject oversized=new JSONObject().put("format","tingyu-sources-v1");JSONArray tooMany=new JSONArray();
        for(int i=0;i<101;i++)tooMany.put(new JSONObject());oversized.put("tracks",tooMany);
        reject(()->SourceSubscriptions.audioRows(oversized),"over the number of tracks");
        Set<String> mutable=new LinkedHashSet<>(Arrays.asList("publisher.example","assets.example"));
        Set<String> frozen=PluginHttp.scope(mutable);mutable.clear();
        check(frozen.size()==2&&frozen.equals(PluginHttp.scope(new LinkedHashSet<>(Arrays.asList("assets.example","publisher.example")))),"scope copied and independent of ordering");
        check(PluginHttp.scope(null)==null&&!frozen.equals(PluginHttp.scope(mutable)),"explicit zero scope is distinct from an unrestricted legacy scope");
        Map<String,String> headers=PluginHttp.scriptHeaders(new JSONObject().put("User-Agent","fixture").put("X-Session","fixture")
            .put("Authorization","fixture").put("Accept","bad\nline"));
        check(headers.equals(Collections.singletonMap("user-agent","fixture")),"two engines share the same supported script headers");
        System.out.println("PASS static source feed: Java data only, reviewed hosts, bounded rows and engine scope identity.");
    }
}
