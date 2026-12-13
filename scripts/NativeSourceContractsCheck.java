package app.tingyu.music;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

public final class NativeSourceContractsCheck {
    private static void check(boolean value,String why){if(!value)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        JSONArray spec=MusicFreeVariables.describe(new JSONArray()
            .put(new JSONObject().put("key","region").put("name","Region"))
            .put(new JSONObject().put("key","slot").put("hint","Optional fixture setting"))
            .put(new JSONObject().put("key","__proto__")));
        JSONObject original=new JSONObject().put("region","fixture-old").put("slot","fixture-value-not-for-output").put("unlisted","hidden");
        JSONArray form=MusicFreeVariables.form(spec,original);
        check(form.length()==2&&form.getJSONObject(1).getBoolean("configured"),"form exposes the declared fields and configured flag");
        check(!form.toString().contains("fixture-value-not-for-output")&&!form.toString().contains("fixture-old")&&!form.toString().contains("unlisted"),"projection never echoes any stored value");
        JSONObject untouched=MusicFreeVariables.change(spec,original,"{\"region\":\"\"}");
        check("fixture-old".equals(untouched.getString("region"))&&!untouched.has("unlisted"),"blank preserves existing declared value, skips unrelated entries");
        JSONObject altered=MusicFreeVariables.change(spec,original,"{\"region\":\"new-fixture\",\"slot\":null}");
        check("new-fixture".equals(altered.getString("region"))&&!altered.has("slot")&&original.has("slot"),"only explicit null clears a field and source snapshot stays unchanged");
        try{MusicFreeVariables.change(spec,original,"{\"unlisted\":\"no\"}");throw new AssertionError("accepted unknown variable");}catch(IOException expected){}

        String feed="{\"plugins\":[{\"url\":\"./one.js\",\"protocol\":\"lx\",\"name\":\"One\"},\"./one.js\",\"http://publisher.example/two.js\",\"https://publisher.example/four.js?fixture=1\",\"https://publisher.example/three.js\"]}";
        JSONArray scope=SourceSubscriptions.parse(feed,"https://publisher.example/list/feed.json",true);
        check(scope.length()==2&&"https://publisher.example/list/one.js".equals(scope.getJSONObject(0).getString("url"))
            &&"lx".equals(scope.getJSONObject(0).getString("mode")),"native manifest resolves relative entries, skips duplicates, plaintext and parameters");
        check(SourceSubscriptions.parse(feed,"https://publisher.example/list/feed.json").length()==3,"existing classic HTTPS manifest contract retains query parameters");
        try{SourceSubscriptions.parse("[\"relative.js\"]","",true);throw new AssertionError("unbound local URL accepted");}catch(IOException expected){}
        JSONObject tracks=new JSONObject().put("format","tingyu-sources-v1").put("tracks",new JSONArray()
            .put(new JSONObject().put("title","Fixture track").put("artist","Fixture artist").put("url","https://publisher.example/demo.wav"))
            .put(new JSONObject().put("title","Duplicate").put("url","https://publisher.example/demo.wav")));
        JSONArray rows=SourceSubscriptions.audioRows(tracks);
        check(rows.length()==1&&"Fixture track".equals(rows.getJSONObject(0).getString("title")),"audio manifest dedup is separate from plugin manifests");
        tracks.getJSONArray("tracks").getJSONObject(1).put("url","http://publisher.example/demo.wav");
        try{SourceSubscriptions.audioRows(tracks);throw new AssertionError("plaintext audio manifest accepted");}catch(IOException expected){}
        SourceApproval<JSONArray> review=new SourceApproval<>(scope);check(review.confirm()==scope&&review.confirm()==null,"the accepted batch is the reviewed set, not a new manifest");
        SourceApproval<JSONArray> cancel=new SourceApproval<>(scope);cancel.cancel();check(cancel.confirm()==null,"cancelled feed cannot submit its members");
        System.out.println("PASS native source contracts: redacted variable patch, exact and bounded feed review, and playable URL admission.");
    }
}
