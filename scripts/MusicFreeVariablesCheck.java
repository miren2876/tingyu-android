package app.tingyu.music;

import java.io.IOException;
import org.json.JSONArray;
import org.json.JSONObject;

/** JVM test with org.json (the SDK contains API stubs; Keystore itself is checked on Android). */
public final class MusicFreeVariablesCheck {
    private static void check(boolean condition,String label){if(!condition)throw new AssertionError(label);}
    public static void main(String[] args)throws Exception {
        JSONArray raw=new JSONArray("[{\"key\":\"same\",\"name\":\"账号变量\",\"hint\":\"可选\"},{\"key\":\"renamed\"},{\"key\":\"same\"},{\"key\":\"__proto__\"},{\"key\":12}]");
        JSONArray schema=MusicFreeVariables.describe(raw);
        check(schema.length()==2&&schema.getJSONObject(0).getString("name").equals("账号变量"),"sanitize schema and keep first declaration");
        JSONObject old=new JSONObject("{\"same\":\"synthetic-a\",\"removed\":\"synthetic-b\"}");
        JSONObject filtered=MusicFreeVariables.select(schema,old);
        check(filtered.length()==1&&filtered.getString("same").equals("synthetic-a"),"update keeps the intersection only");
        JSONArray form=MusicFreeVariables.form(schema,filtered);
        check(form.getJSONObject(0).getBoolean("configured")&&!form.getJSONObject(1).getBoolean("configured")&&!form.toString().contains("synthetic-a"),"UI receives status only");
        JSONObject patch=MusicFreeVariables.change(schema,filtered,"{\"same\":\"\",\"renamed\":\"synthetic-c\"}");
        check(patch.getString("same").equals("synthetic-a")&&patch.getString("renamed").equals("synthetic-c"),"blank retains old value");
        check(!MusicFreeVariables.change(schema,patch,"{\"same\":null}").has("same"),"clear is explicit");
        try{MusicFreeVariables.change(schema,patch,"{\"undeclared\":\"no\"}");throw new AssertionError("undeclared accepted");}catch(IOException expected){}
        try{MusicFreeVariables.change(schema,patch,"{\"same\":12}");throw new AssertionError("non-string accepted");}catch(IOException expected){}
        check(!MusicFreeVariables.slot("plugin-a").equals(MusicFreeVariables.slot("plugin-b")),"same platform has independent storage slots");
        check(!MusicFreeVariables.scope("a","1","origin").equals(MusicFreeVariables.scope("a","2","origin")),"revision is authenticated");
        check(!MusicFreeVariables.scope("a","1","origin").equals(MusicFreeVariables.scope("a","1","different")),"origin is authenticated");
        check(MusicFreeVariables.open(new JSONObject().put("revision","new"),"a","old").length()==0,"stale caller must never decrypt new values");
        System.out.println("PASS MusicFree schema, update retention, write-only form, clear, scope and stale revision");
    }
}
