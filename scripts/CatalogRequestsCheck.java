package app.tingyu.music;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URL;
import java.net.URLConnection;
import java.net.URLStreamHandler;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** Deterministic responses exercise both presentations of the real anonymous catalog reader. */
public final class CatalogRequestsCheck {
    private static final String SONG="{\"id\":42,\"name\":\"目录样例\",\"ar\":[{\"name\":\"样例歌手\"}],\"dt\":120000}";
    private static int requests;
    private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    private static final class Response extends HttpsURLConnection {
        Response(URL url){super(url);}
        @Override public InputStream getInputStream(){
            check(getRequestProperty("Cookie")==null&&getRequestProperty("Authorization")==null,"public requests must not attach account headers");
            check(!getInstanceFollowRedirects(),"retain redirect boundary");
            final String body;
            switch(url.getPath()){
                case "/api/search/get/web":
                    check(url.getQuery().contains("type=1000")&&url.getQuery().contains("offset=24"),"bridge and native keep list category/page");
                    body="{\"code\":200,\"result\":{\"playlistCount\":90,\"playlists\":[{\"id\":55,\"name\":\"公开歌单\",\"trackCount\":1}]}}";break;
                case "/api/artist/55":body="{\"artist\":{\"name\":\"样例歌手\"},\"hotSongs\":["+SONG+"]}";break;
                case "/api/toplist":body="{\"code\":200,\"list\":[{\"id\":3778678,\"name\":\"热歌榜样例\"}]}";break;
                case "/api/v6/playlist/detail":
                    check(url.getQuery().matches("id=(55|3779629|3778678)&.*"),"real playlist IDs reach the original provider");
                    body="{\"playlist\":{\"name\":\"公开歌单\",\"trackCount\":1,\"trackIds\":[{\"id\":42}],\"tracks\":["+SONG+"]}}";break;
                default:throw new AssertionError("unexpected directory path");
            }
            return new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8));
        }
        @Override public int getResponseCode(){return HTTP_OK;}
        @Override public void connect(){}
        @Override public void disconnect(){}
        @Override public boolean usingProxy(){return false;}
        @Override public String getCipherSuite(){return "fixture";}
        @Override public Certificate[] getLocalCertificates(){return null;}
        @Override public Certificate[] getServerCertificates(){return null;}
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(p->!"https".equals(p)?null:new URLStreamHandler(){
            @Override protected URLConnection openConnection(URL url){
                check("music.163.com".equals(url.getHost()),"fixture only knows the original public directory host");
                requests++;return new Response(url);
            }
        });
        AudiusCatalog.Result a=CatalogRequests.search("wy","lists","fixture",2);
        AudiusCatalog.Result b=CatalogRequests.readBridge(null,null,"platform-search",new JSONObject().put("source","wy").put("query","fixture").put("type","lists").put("page",2).toString()).result;
        check(a.nextPage==3&&b.nextPage==3&&"55".equals(a.entities.getJSONObject(0).getString("id"))&&a.entities.toString().equals(b.entities.toString()),"shared native/classic lookup response");
        AudiusCatalog.Result artist=CatalogRequests.publicDetail("netease","55","样例歌手",true);
        AudiusCatalog.Result list=CatalogRequests.publicDetail("netease","55","",false);
        check(artist.tracks.size()==1&&list.tracks.size()==1&&artist.tracks.get(0).id.equals(list.tracks.get(0).id),"actual catalog track identity in artist and playlist detail");
        check("公开歌单".equals(list.title)&&requests==4,"read known public routes without external traffic");
        try{CatalogRequests.publicDetail("netease","wrong-id","",false);throw new AssertionError("bad ID accepted");}
        catch(java.io.IOException expected){check(requests==4,"reject before opening a connection");}
        CatalogRequests.Reply daily=CatalogRequests.recommendations("netease",true,"");
        check(!daily.personal&&daily.note.contains("公开精选")&&daily.result.tracks.size()==1&&requests==5,"anonymous daily recommendation uses the public playlist, not the account endpoint");
        CatalogRequests.Reply charts=CatalogRequests.recommendations("netease",false,"");
        check(!charts.personal&&charts.result.tracks.size()==1&&"3778678".equals(charts.result.entities.getJSONObject(0).getString("id"))&&requests==7,"shared chart feed reads the actual directory and hot playlist");
        System.out.println("PASS anonymous catalog fixtures: category/pagination, artist and playlist detail, daily fallback, charts and no account headers.");
    }
}
