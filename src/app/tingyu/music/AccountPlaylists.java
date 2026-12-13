package app.tingyu.music;

import java.util.HashSet;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A playlist result belongs to the exact platform authorization that started the read. */
final class AccountPlaylists {
    static final class Scope {
        final String platform,owner;
        private final String key,binding;
        Scope(String platform,String owner,String key,String binding){this.platform=platform;this.owner=owner;this.key=key;this.binding=binding;}
        boolean verified(){return validOwner(owner)&&!binding.isEmpty();}
        boolean same(Scope next){return next!=null&&platform.equals(next.platform)&&owner.equals(next.owner)&&key.equals(next.key)&&binding.equals(next.binding)&&!binding.isEmpty();}
    }
    static final class Request {
        final Scope scope;
        private volatile boolean active=true;
        Request(Scope scope){this.scope=scope;}
        void cancel(){active=false;}
        boolean accepts(Scope current){return active&&scope!=null&&scope.verified()&&scope.same(current);}
    }
    private AccountPlaylists(){}
    static boolean validOwner(String owner){return owner!=null&&owner.matches("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");}
    static JSONArray normalize(JSONArray rows)throws JSONException{
        JSONArray output=new JSONArray();Set<String> ids=new HashSet<>();
        for(int i=0;rows!=null&&i<Math.min(rows.length(),200);i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String id=row.optString("id");if(!PlatformCatalog.songId(id)||!ids.add(id))continue;
            output.put(new JSONObject().put("id",id).put("title",Library.label(row.optString("title"),"未命名歌单",100))
                .put("count",Math.max(0,row.optInt("count",0)))
                .put("cover",PlatformCatalog.artUrl(Library.label(row.optString("cover"),"",300)))
                .put("stamp",Library.label(row.optString("stamp"),"",40)));
        }return output;
    }
    static JSONArray cached(JSONObject app,String platform,String owner)throws JSONException{
        if(!PlatformCatalog.accountPlatform(platform)||!validOwner(owner))return null;
        JSONObject owners=app.optJSONObject("platformPlaylistOwners"),lists=app.optJSONObject("platformLists");
        String fallback=PlatformCatalog.QQ.equals(platform)?app.optString("qqPlaylistOwner"):"";
        String stored=owners==null?fallback:owners.optString(platform,fallback);
        JSONArray rows=lists==null?null:lists.optJSONArray(platform);
        return owner.equals(stored)&&rows!=null?normalize(rows):null;
    }
    static void put(JSONObject app,String platform,String owner,JSONArray rows)throws JSONException{
        if(!PlatformCatalog.accountPlatform(platform)||!validOwner(owner)||rows==null)throw new JSONException("Invalid account playlist scope");
        JSONObject owners=app.optJSONObject("platformPlaylistOwners"),lists=app.optJSONObject("platformLists");
        if(owners==null)owners=new JSONObject();if(lists==null)lists=new JSONObject();
        owners.put(platform,owner);lists.put(platform,normalize(rows));app.put("platformPlaylistOwners",owners).put("platformLists",lists);
    }
}
