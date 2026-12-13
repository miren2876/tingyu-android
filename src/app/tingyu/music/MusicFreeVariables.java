package app.tingyu.music;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Installed-plugin declarations are separate from the encrypted, opt-in values. */
final class MusicFreeVariables {
    private static final String ALIAS="tingyu-musicfree-variables-v1";
    private static final int MAX_FIELDS=24, MAX_VALUE=8192, MAX_PATCH=224*1024;
    private MusicFreeVariables() {}

    static String slot(String id) { return "mf-variables-"+id; }
    static String scope(String id,String revision,String origin) { return id+":"+revision+":"+origin; }
    private static String text(Object value,int limit) { return value instanceof String?Library.label((String)value,"",limit):""; }

    static JSONArray describe(JSONArray declared)throws JSONException {
        JSONArray out=new JSONArray();
        Set<String> seen=new HashSet<>();
        for(int i=0;declared!=null&&i<declared.length()&&out.length()<MAX_FIELDS;i++){
            JSONObject row=declared.optJSONObject(i);
            Object key=row==null?null:row.opt("key");
            if(!(key instanceof String))continue;
            String name=(String)key;
            if(name.trim().isEmpty()||name.length()>80||name.matches("__proto__|constructor|prototype")||name.matches("(?s).*\\p{Cntrl}.*")||!seen.add(name))continue;
            out.put(new JSONObject().put("key",name).put("name",text(row.opt("name"),80)).put("hint",text(row.opt("hint"),300)));
        }
        return out;
    }

    static JSONObject select(JSONArray fields,JSONObject values)throws JSONException {
        JSONObject result=new JSONObject();
        for(int i=0;fields!=null&&i<fields.length();i++){
            String key=fields.getJSONObject(i).getString("key");
            Object value=values.opt(key);
            if(value instanceof String&&!((String)value).isEmpty()&&((String)value).length()<=MAX_VALUE)result.put(key,value);
        }
        return result;
    }

    static JSONObject change(JSONArray fields,JSONObject stored,String patch)throws Exception {
        if(patch==null||patch.length()>MAX_PATCH)throw new IOException("插件变量内容过大。");
        JSONObject next=select(fields,stored), updates=new JSONObject(patch);
        Set<String> allowed=new HashSet<>();
        for(int i=0;i<fields.length();i++)allowed.add(fields.getJSONObject(i).getString("key"));
        for(Iterator<String> keys=updates.keys();keys.hasNext();){
            String key=keys.next();Object value=updates.get(key);
            if(!allowed.contains(key)||(!JSONObject.NULL.equals(value)&&(!(value instanceof String)||((String)value).length()>MAX_VALUE)))
                throw new IOException("只能设置此脚本声明的变量。");
            if(JSONObject.NULL.equals(value))next.remove(key);
            else if(!((String)value).isEmpty())next.put(key,value);
        }
        return next;
    }

    static JSONArray form(JSONArray fields,JSONObject values)throws JSONException {
        JSONArray out=new JSONArray();
        for(int i=0;i<fields.length();i++){
            JSONObject row=fields.getJSONObject(i);
            String key=row.getString("key");
            out.put(new JSONObject().put("key",key).put("name",row.optString("name","")).put("hint",row.optString("hint",""))
                .put("configured",values.has(key)));
        }
        return out;
    }

    static JSONObject envelope(SharedPreferences prefs,String id)throws JSONException {
        String saved=prefs.getString(slot(id),"");
        return saved.isEmpty()?new JSONObject():new JSONObject(saved);
    }

    static JSONObject open(JSONObject envelope,String id,String revision)throws Exception {
        if(!revision.equals(envelope.optString("revision")))return new JSONObject();
        String origin=envelope.getString("origin");
        return new JSONObject(LocalSecretBox.open(ALIAS,scope(id,revision,origin),envelope.getString("sealed")));
    }

    static void store(SharedPreferences.Editor edit,String id,String revision,String origin,JSONObject values)throws Exception {
        if(values.length()==0){edit.remove(slot(id));return;}
        String sealed=LocalSecretBox.seal(ALIAS,scope(id,revision,origin),values.toString());
        edit.putString(slot(id),new JSONObject().put("revision",revision).put("origin",origin).put("sealed",sealed).toString());
    }
}
