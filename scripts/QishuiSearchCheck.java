package app.tingyu.music;

import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONObject;

/** Run manually with a real org.json JAR and a captured open-search response. */
public final class QishuiSearchCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        if(args.length!=1)throw new IllegalArgumentException("pass a captured qishui search JSON");
        JSONObject root=new JSONObject(new String(Files.readAllBytes(Paths.get(args[0])),"UTF-8"));
        JSONArray groups=root.getJSONObject("data").getJSONArray("result_groups");
        int parsed=0;String firstTitle="";
        for(int g=0;g<groups.length();g++){
            JSONArray items=groups.getJSONObject(g).optJSONArray("data");
            for(int i=0;items!=null&&i<items.length();i++){
                Library.Track track=QishuiCar.searchTrack(items.getJSONObject(i));
                if(track==null)continue;
                if(parsed==0){firstTitle=track.title;check(track.kind.equals(PlatformCatalog.QS)&&PlatformCatalog.songId(track.source),"first row identity");}
                parsed++;
            }
        }
        check(parsed>0,"no tracks parsed");
        System.out.println("PASS: qishui search parsed "+parsed+" tracks; first="+firstTitle);
    }
}
