package app.tingyu.music;

import java.util.HashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** Local explanation of the most recent attempt, never a claim of platform credit. */
final class PlayReportResult {
    static final String QISHUI_HISTORY="qishui-history";
    private static final Map<String,Row> rows=new HashMap<>();
    private static final class Row {
        final String binding,state,note;
        final long time;
        Row(String binding,String state,String note){this.binding=binding;this.state=state;this.note=note;time=System.currentTimeMillis();}
    }
    static synchronized void put(String key,String binding,String state,String note){
        if(PlatformCatalog.accountPlatform(key)||QISHUI_HISTORY.equals(key))rows.put(key,new Row(binding,state,note));
    }
    static synchronized void clear(){rows.clear();}
    static synchronized JSONObject view(String key,String binding)throws JSONException{
        Row row=rows.get(key);
        return row==null||!row.binding.equals(binding)?null:new JSONObject().put("state",row.state).put("note",row.note).put("time",row.time);
    }
}
