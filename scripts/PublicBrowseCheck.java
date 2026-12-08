package app.tingyu.music;

import java.net.URI;
import java.util.HashSet;
import org.json.JSONObject;

/** Parser checks and an optional read-only native HTTPS smoke test. */
public final class PublicBrowseCheck {
    public static void main(String[] args)throws Exception {
        for(String code:new String[]{"wy","tx","kw","kg","mg","qs"})check(code.equals(PlatformBrowse.code(PlatformBrowse.kind(code))),"provider key round-trip: "+code);
        check(!PlatformCatalog.accountPlatform(PlatformCatalog.KW)&&!PlatformCatalog.accountPlatform(PlatformCatalog.KG),"public metadata does not add an account surface");
        check(PlatformBrowse.hasSongs("mg"),"MiGu public search is supported");
        PlatformBrowse.Hit mg=PlatformBrowse.searchHit("mg",new JSONObject("{\"songId\":\"1106865605\",\"copyrightId\":\"69910410981\",\"songName\":\"K歌之王\",\"duration\":222,\"singerList\":[{\"name\":\"陈奕迅\"}],\"img2\":\"/data/oss/resource/example.webp\"}"));
        check(mg!=null&&mg.track.source.equals("69910410981")&&mg.track.artist.equals("陈奕迅")&&mg.track.duration==222000,"MiGu keeps the copyright identity, performer and seconds");
        check("3704399205".equals(PlatformCatalog.idInLink(URI.create("https://www.kuwo.cn/playlist_detail/3704399205"))),"share route stays with Kuwo");
        check(PlatformCatalog.sharePlatform("kuwo.cn.not-owned.example").isEmpty(),"reject namespace lookalikes");
        PlatformBrowse.Page kw=PlatformBrowse.kuwoSearch("{'TOTAL':'41','abslist':[{'DC_TARGETID':'9876543210','NAME':'Track &amp; Title','ARTIST':'Singer','DURATION':'210'}]}",1,20);
        check(kw.next==2&&kw.hits.size()==1&&kw.hits.get(0).track.source.equals("9876543210")&&kw.hits.get(0).track.duration==210000,"Kuwo parser and next page");
        String hash="0123456789abcdef0123456789abcdef";
        PlatformBrowse.Hit kg=PlatformBrowse.searchHit("kg",new JSONObject().put("FileHash",hash).put("SongName","Track").put("SingerName","Singer").put("Duration",210));
        check(kg!=null&&kg.track.source.equals(hash)&&kg.track.kind.equals(PlatformCatalog.KG),"use KuGou hash, not synthetic ID");
        check(PlatformBrowse.searchHit("kg",new JSONObject().put("FileHash","12345").put("SongName","Track"))==null,"reject non-hash recording identity");
        check(!PlatformCatalog.trackId(PlatformCatalog.QQ,"12345678"),"do not reinterpret numeric track ID as a QQ MID");
        PlatformBrowse.Hit kgCover=PlatformBrowse.searchHit("kg",new JSONObject().put("FileHash",hash).put("SongName","Track").put("SingerName","Singer").put("Duration",210).put("Image","http://imge.kugou.com/stdmusic/{size}/cover.jpg"));
        check(kgCover!=null&&kgCover.track.json(false,false).optString("cover").startsWith("cover/"),"KuGou search row keeps its cover template");
        check(QqSignedSearch.sign("{\"a\":1}").equals("zzc7746109xq501htmv4ipz7c8owlxfpihjm1fd695c7"),"QQ request signature matches the desktop client");
        check(QqSignedSearch.sign("{\"comm\":{\"ct\":\"19\"},\"music.search.SearchCgiService\":{\"method\":\"DoSearchForQQMusicDesktop\"}}").equals("zzcbd62b5d4wji8ggkscniv3qzii6l3mlwxeb8f1d221"),"QQ signature over a realistic body");
        check(MgSignedSearch.sign("陈奕迅","1700000000000").matches("[0-9a-f]{32}"),"MiGu signature is a lowercase md5");
        check(!MgSignedSearch.sign("陈奕迅","1700000000000").equals(MgSignedSearch.sign("陈奕迅","1700000000001")),"MiGu signature binds the timestamp");
        JSONObject qqListRow=PlatformBrowse.qqListEntity(new JSONObject("{\"dissid\":\"2347518021\",\"dissname\":\"陈奕迅歌单\",\"song_count\":34,\"imgurl\":\"http://p.qpic.cn/music_cover/x/600\",\"creator\":{\"name\":\"龍十七\"}}"));
        check(qqListRow!=null&&qqListRow.optString("id").equals("2347518021")&&qqListRow.optString("kind").equals("playlist")&&qqListRow.optString("platform").equals("qq")&&qqListRow.optString("subtitle").contains("34 首"),"QQ playlist search row keeps id, cover and track count");
        check(PlatformBrowse.qqListEntity(new JSONObject("{\"dissid\":\"abc\",\"dissname\":\"x\"}"))==null,"reject a non-numeric QQ playlist id");
        JSONObject kwArtist=PlatformBrowse.kwEntity("{'DC_TARGETID':'47','ARTIST':'陈奕迅','hts_PICPATH':'https://img2.kuwo.cn/star/starheads/240/a.jpg','SONGNUM':'1842'}",true);
        check(kwArtist!=null&&kwArtist.optString("id").equals("47")&&kwArtist.optString("kind").equals("artist")&&kwArtist.optString("artwork").startsWith("https://img2.kuwo.cn"),"Kuwo artist row keeps id, kind and cover");
        JSONObject kwListRow=PlatformBrowse.kwEntity("{'DC_TARGETID':'2849868382','name':'陈奕迅','hts_pic':'https://img1.kuwo.cn/star/a.jpg','songnum':'18'}",false);
        check(kwListRow!=null&&kwListRow.optString("platform").equals("kuwo")&&kwListRow.optString("subtitle").endsWith("18 首"),"Kuwo playlist row keeps kind and song count");
        check(PlatformBrowse.kwEntity("{'DC_TARGETID':'abc','name':'x'}",false)==null,"reject a non-numeric Kuwo entity id");
        URI kgWeb=URI.create("https://www.kugou.com/yy/special/single/9277467.html");
        check(PlatformCatalog.idInLink(kgWeb).equals("9277467")&&PlatformCatalog.sharePlatform(kgWeb.getHost()).equals(PlatformCatalog.KG),"accept the official Kugou web playlist link");
        check(PlatformCatalog.idInLink(URI.create("https://m.kugou.com/plist/list/9277467/")).equals("9277467"),"accept the observed Kugou mobile share link");
        check(KugouPlaylists.idInLink(URI.create("https://m.kugou.com.example.com/plist/list/9277467/")).isEmpty(),"reject same-looking page on unrelated host");
        String html="<script>var data=[{\"hash\":\""+hash.toUpperCase(java.util.Locale.ROOT)+"\",\"audio_name\":\"Song\",\"author_name\":\"Artist\",\"duration\":192000,\"trans_param\":{\"union_cover\":\"http://imge.kugou.com/stdmusic/{size}/cover.jpg\"}},{\"hash\":\"invalid\"}],\n specialData = {\n specialId :\"9277467\",\n specialName :\"公开试听\",\n specialImg :\"http://imge.kugou.com/cover.jpg\"\n}</script>";
        AudiusCatalog.Result kgList=KugouPlaylists.parse(html,"9277467",1000);
        check(kgList.title.equals("公开试听")&&kgList.tracks.size()==1&&kgList.skipped==1,"Kugou playlist static data and malformed-row accounting");
        Library.Track row=kgList.tracks.get(0);
        check(row.source.equals(hash)&&row.kind.equals(PlatformCatalog.KG)&&row.artist.equals("Artist")&&row.duration==192000,"preserve actual hash and millisecond duration");
        check(row.json(false,false).optString("cover").startsWith("cover/"),"Kugou playlist row keeps the album cover from trans_param");
        try{KugouPlaylists.parse(html,"1234567",1000);throw new AssertionError("accepted different playlist");}catch(java.io.IOException expected){}
        System.out.println("PASS: public/authorized separation, native IDs, share domains, Kugou preview and paging");
        if(args.length!=0&&args[0].equals("--live")){
            for(String code:new String[]{"wy","tx","kw","kg","mg"}){
                AudiusCatalog.Result a=PlatformBrowse.search(code,"songs","陈奕迅",1);
                AudiusCatalog.Result b=PlatformBrowse.search(code,"songs","陈奕迅",2);
                check(!a.tracks.isEmpty()&&!b.tracks.isEmpty()&&a.nextPage==2,"live paginated search: "+code);
                HashSet<String> ids=new HashSet<>();for(Library.Track t:a.tracks){check(t.kind.equals(PlatformBrowse.kind(code))&&PlatformCatalog.trackId(t.kind,t.source),"live track identity: "+code);ids.add(t.id);}
                check(b.tracks.stream().anyMatch(t->!ids.contains(t.id)),"second page contains a new song: "+code);
                System.out.println("LIVE search "+code+": "+a.tracks.size()+" + "+b.tracks.size());
            }
            for(String[] pair:new String[][]{{"kw","artists"},{"kw","lists"},{"kg","artists"},{"kg","lists"},{"mg","artists"},{"mg","lists"},{"tx","artists"},{"tx","lists"}}){
                AudiusCatalog.Result r=PlatformBrowse.search(pair[0],pair[1],"陈奕迅",1);
                check(r.entities.length()>0,"live "+pair[0]+" "+pair[1]+" search");
                JSONObject first=r.entities.getJSONObject(0);
                check(first.optString("platform").equals(PlatformBrowse.kind(pair[0]))&&first.optString("kind").equals(pair[1].equals("artists")?"artist":"playlist"),"live entity type: "+pair[0]+" "+pair[1]);
                check(first.optString("id").matches("[A-Za-z0-9_-]{1,64}"),"live entity id: "+pair[0]+" "+pair[1]);
                System.out.println("LIVE "+pair[0]+" "+pair[1]+": "+r.entities.length()+" rows, cover="+!first.optString("artwork").isEmpty());
            }
            org.json.JSONArray carScenes=app.tingyu.music.QishuiCar.scenes();
            check(carScenes.length()>10,"Qishui car feed exposes its scene list");
            java.util.List<app.tingyu.music.Library.Track> carSongs=app.tingyu.music.QishuiCar.songs("",6);
            check(carSongs.size()>=4,"Qishui default feed returns playable tracks");
            app.tingyu.music.Library.Track carFirst=carSongs.get(0);
            check(carFirst.source.startsWith("https://"),"Qishui feed track carries a direct audio url");
            check(carFirst.duration>90000,"Qishui feed audio is a full track, not a preview");
            check(!carFirst.artist.contains("未知歌手"),"Qishui car feed maps performers from artist_links");
            check(carFirst.cover.startsWith("https://"),"Qishui car feed maps the cover template url");
            System.out.println("LIVE Qishui car feed: "+carScenes.length()+" scenes, "+carSongs.size()+" tracks, first "+carFirst.duration/1000+"s "+carFirst.source.substring(0,40));
            java.util.List<app.tingyu.music.Library.Track> pcFeed=app.tingyu.music.QishuiCar.pcSongs("",5);
            check(pcFeed.size()>=3,"Qishui PC feed parses its track_wrapper rows");
            check(!pcFeed.get(0).artist.isEmpty(),"Qishui PC feed keeps performers");
            System.out.println("LIVE Qishui PC feed: "+pcFeed.size()+" tracks, first "+pcFeed.get(0).title);
            String mgFound=PlatformBrowse.search("mg","lists","陈奕迅",1).entities.getJSONObject(0).optString("id");
            AudiusCatalog.Result mgList=PlatformCatalog.detail(PlatformCatalog.MG,mgFound,"",60);
            check(!mgList.tracks.isEmpty(),"open a playlist found through MiGu search");
            check(mgList.tracks.get(0).json(false,false).optString("cover").startsWith("cover/"),"MiGu playlist tracks keep covers");
            System.out.println("LIVE MiGu playlist: "+mgList.tracks.size()+" tracks, "+mgList.title);
            String qqFound=PlatformBrowse.search("tx","lists","陈奕迅",1).entities.getJSONObject(0).optString("id");
            check(!PlatformCatalog.detail(PlatformCatalog.QQ,qqFound,"",20).tracks.isEmpty(),"open a playlist found through QQ search");
            AudiusCatalog.Result kwList=PlatformCatalog.detail(PlatformCatalog.KW,"3704399205","",350);
            check(kwList.tracks.size()>50,"read beyond one Kuwo page");
            long kwCovers=kwList.tracks.stream().filter(t->t.json(false,false).optString("cover").startsWith("cover/")).count();
            check(kwCovers*2>kwList.tracks.size(),"Kuwo playlist tracks keep album covers: "+kwCovers+"/"+kwList.tracks.size());
            System.out.println("LIVE Kuwo playlist: "+kwList.tracks.size()+", omitted="+kwList.skipped);
            AudiusCatalog.Result kgLive=PlatformCatalog.importPlaylist("https://m.kugou.com/plist/list/9277467/","auto");
            check(kgLive.tracks.size()>0&&kgLive.tracks.stream().allMatch(t->t.kind.equals(PlatformCatalog.KG)&&PlatformCatalog.trackId(t.kind,t.source)),"live KuGou open preview preserves provider-native IDs");
            long kgCovers=kgLive.tracks.stream().filter(t->t.json(false,false).optString("cover").startsWith("cover/")).count();
            check(kgCovers*2>kgLive.tracks.size(),"Kugou playlist tracks keep album covers: "+kgCovers+"/"+kgLive.tracks.size());
            System.out.println("LIVE Kugou playlist preview: "+kgLive.tracks.size()+", covers="+kgCovers);
            for(String provider:new String[]{PlatformCatalog.QQ,PlatformCatalog.KW,PlatformCatalog.KG,PlatformCatalog.QS}){
                AudiusCatalog.Result r=PlatformBrowse.recommend(provider);
                check(r.entities.length()>0,"live public recommendation: "+provider);
                check(r.entities.getJSONObject(0).optString("platform").equals(provider),"recommendation source stays typed");
                System.out.println("LIVE public recommendation "+provider+": "+r.entities.length()+" playlists, "+r.tracks.size()+" tracks");
            }
        }
    }
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
