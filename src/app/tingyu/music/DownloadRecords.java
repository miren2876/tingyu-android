package app.tingyu.music;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONTokener;
import java.io.IOException;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Pattern;

/** List visibility is independent of the downloaded audio and task history. */
final class DownloadRecords {
    static final String FIELD="clearedDownloads",LEGACY_KEY="tingyu:downloads:cleared:v1";
    static final int LIMIT=4000,MAX_JSON=LIMIT*52+2;
    private static final Pattern ID=Pattern.compile("[a-z0-9-]{1,48}");
    private DownloadRecords(){}
    static Set<String> parse(String raw)throws IOException,JSONException{
        if(raw==null||raw.length()>MAX_JSON)throw new IOException("下载列表记录不可读或超出上限。");
        JSONTokener reader=new JSONTokener(raw);Object value=reader.nextValue();
        if(!(value instanceof JSONArray)||reader.nextClean()!='\0')throw new IOException("原下载记录格式无效，未改动文件。");
        JSONArray rows=(JSONArray)value;if(rows.length()>LIMIT)throw new IOException("原下载记录超过上限。");
        Set<String> ids=new LinkedHashSet<>();
        for(int i=0;i<rows.length();i++){
            Object id=rows.opt(i);if(!valid(id))throw new IOException("下载记录含无效曲目，原记录已保留。");
            ids.add((String)id);
        }
        return ids;
    }
    static boolean valid(Object id){return id instanceof String&&ID.matcher((String)id).matches();}
    static Set<String> eligible(Collection<String> selected,Collection<String> known){
        Set<String> result=new LinkedHashSet<>();for(String id:selected)if(valid(id)&&known.contains(id))result.add(id);
        return result;
    }
    static boolean sameCopy(String expected,String current){return expected!=null&&!expected.isEmpty()&&expected.equals(current);}
}
