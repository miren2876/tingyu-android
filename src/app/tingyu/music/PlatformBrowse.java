package app.tingyu.music;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Anonymous discovery. Provider credentials are never consulted here. */
final class PlatformBrowse {
    private static final int PAGE=20;
    private PlatformBrowse(){}

    static String kind(String code){
        if(code==null)return "";
        switch(code){case "wy":return PlatformCatalog.WY;case "tx":return PlatformCatalog.QQ;case "kw":return PlatformCatalog.KW;case "kg":return PlatformCatalog.KG;case "mg":return PlatformCatalog.MG;case "qs":return PlatformCatalog.QS;default:return "";}
    }
    static String code(String kind){
        if(PlatformCatalog.WY.equals(kind))return "wy";if(PlatformCatalog.QQ.equals(kind))return "tx";
        if(PlatformCatalog.KW.equals(kind))return "kw";if(PlatformCatalog.KG.equals(kind))return "kg";
        if(PlatformCatalog.MG.equals(kind))return "mg";return PlatformCatalog.QS.equals(kind)?"qs":"";
    }
    static boolean hasSongs(String code){return "wy".equals(code)||"tx".equals(code)||"kw".equals(code)||"kg".equals(code)||"mg".equals(code)||"qs".equals(code);}
    static boolean hasDiscovery(String kind){return PlatformCatalog.WY.equals(kind)||PlatformCatalog.QQ.equals(kind)||PlatformCatalog.KW.equals(kind)||PlatformCatalog.KG.equals(kind)||PlatformCatalog.QS.equals(kind);}
    static final class Hit {
        final Library.Track track;final String mediaMid;
        Hit(Library.Track track,String mediaMid){this.track=track;this.mediaMid=mediaMid;}
    }
    static final class Page {
        final List<Hit> hits;final int next;
        Page(List<Hit> hits,int next){this.hits=hits;this.next=next;}
    }
    static AudiusCatalog.Result search(String code,String type,String query,int page)throws IOException,JSONException{
        String q=Library.label(query,"",100);
        if(q.isEmpty()||page<1||page>30)throw new IOException("搜索参数无效。");
        boolean artists="artists".equals(type),lists="lists".equals(type);
        if(artists||lists){
            if("wy".equals(code))return PlatformCatalog.search("wy-"+type,q,page);
            return entityPage(code,type,q,page);
        }
        if(!"songs".equals(type)||!hasSongs(code))throw new IOException("当前未验证此平台的公开搜索能力。");
        if("wy".equals(code))return PlatformCatalog.search("wy-songs",q,page);
        Page rows=songPage(code,q,page,PAGE);List<Library.Track> songs=new ArrayList<>();
        for(Hit hit:rows.hits)songs.add(hit.track);
        return new AudiusCatalog.Result(q,songs,0).withNext(rows.next);
    }
    /** Artist and playlist search. Only the platforms with a verified anonymous endpoint are listed. */
    static AudiusCatalog.Result entityPage(String code,String type,String query,int page)throws IOException,JSONException{
        boolean artists="artists".equals(type);String q=PlatformCatalog.enc(query);
        JSONArray entities=new JSONArray();boolean more=false;
        if("kw".equals(code)){
            String text=get("https://search.kuwo.cn/r.s?all="+q+"&ft="+(artists?"artist":"playlist")+"&itemset=web_2013&client=kt&pn="+(page-1)+"&rn="+ENTITY+"&rformat=json&encoding=utf8",null,1024*1024);
            int start=text.indexOf("'abslist'");LinkedHashMap<String,JSONObject> out=new LinkedHashMap<>();
            for(String row:(start<0?new String[0]:text.substring(start).split("\\}\\s*,\\s*\\{"))){
                if(out.size()>=ENTITY)break;
                JSONObject row2=kwEntity(row,artists);
                if(row2!=null)out.putIfAbsent(row2.optString("id"),row2);
            }
            entities=new JSONArray(out.values());
            long total=number(field(text,"TOTAL"));more=total>(long)page*ENTITY;
        }else if("kg".equals(code)){
            JSONObject body=new JSONObject(get("https://mobiles.kugou.com/api/v3/search/"+(artists?"singer":"special")+"?format=json&keyword="+q+"&page="+page+"&pagesize="+ENTITY,null,1024*1024));
            // Singer search answers a bare array; playlist search wraps the rows in data.info.
            JSONObject data=body.optJSONObject("data");JSONArray rows=body.optJSONArray("data");
            if(rows==null&&data!=null)rows=data.optJSONArray("info");
            for(int i=0;i<count(rows);i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                String id=row.optString(artists?"singerid":"specialid"),title=row.optString(artists?"singername":"specialname");
                if(!PlatformCatalog.songId(id)||title.isEmpty())continue;
                String cover=PlatformCatalog.templateArt(row.optString("imgurl"),240);
                entities.put(entity(id,title,artists,PlatformCatalog.KG,cover,"酷狗 · "+row.optInt("songcount",row.optInt("songnum",0))+" 首"));
            }
            more=data!=null&&data.optInt("total")>page*ENTITY;
        }else if("mg".equals(code)&&!artists){
            entities=MgSignedSearch.playlists(query,page,ENTITY);
            // The signed endpoint reports its own totals; keep paging while rows keep coming.
            more=entities.length()>=ENTITY;
        }else if("mg".equals(code)&&artists){
            JSONObject body=new JSONObject(PublicHttps.get("https://app.u.nf.migu.cn/pc/resource/search/singer/v1.0?text="+q,Collections.singleton("app.u.nf.migu.cn"),1024*1024,"application/json").utf8());
            JSONArray rows=body.optJSONArray("data");
            for(int i=0;i<count(rows);i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                String id=row.optString("singerId"),title=row.optString("singer");
                if(!PlatformCatalog.songId(id)||title.isEmpty())continue;
                entities.put(entity(id,title,true,PlatformCatalog.MG,miguImage(row),"咪咕 · "+row.optInt("followNums",0)+" 关注"));
            }
        }else if("qs".equals(code)){
            JSONObject data=QishuiCar.search(query,artists?"artist":"playlist",String.valueOf((page-1)*ENTITY),ENTITY);
            JSONArray rows=data.optJSONArray("rows");
            for(int i=0;count(rows)>0&&i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);
                JSONObject entity=artists?QishuiCar.searchArtist(row):QishuiCar.searchPlaylist(row);
                if(entity!=null)entities.put(entity);
            }
            more=data.optBoolean("more");
        }else if("tx".equals(code)&&artists){
            entities=QqSignedSearch.artists(query,ENTITY);
        }else if("tx".equals(code)&&!artists){
            JSONObject body=new JSONObject(get("https://c.y.qq.com/soso/fcgi-bin/client_music_search_songlist?page_no="+(page-1)+"&num_per_page="+ENTITY+"&format=json&query="+q+"&remoteplace=txt.yqq.playlist&inCharset=utf8&outCharset=utf-8","https://y.qq.com/portal/search.html",1024*1024));
            JSONObject data=PlatformCatalog.obj(body,"data");JSONArray rows=data==null?null:data.optJSONArray("list");
            for(int i=0;i<count(rows);i++){
                JSONObject row=qqListEntity(rows.optJSONObject(i));
                if(row!=null)entities.put(row);
            }
            more=data!=null&&data.optInt("sum")>page*ENTITY;
        }else throw new IOException(PlatformCatalog.name(kind(code))+"暂未提供公开的"+(artists?"歌手":"歌单")+"搜索。");
        return new AudiusCatalog.Result(Library.label(query,"",100),Collections.emptyList(),0,entities).withNext(more&&entities.length()>0?page+1:0);
    }
    private static final int ENTITY=24;
    /** QQ's public songlist search returns the playlist id, cover and track count directly. */
    static JSONObject qqListEntity(JSONObject row)throws JSONException{
        if(row==null)return null;
        String id=row.optString("dissid"),name=row.optString("dissname");
        if(!QqMusic.playlistId(id)||name.trim().isEmpty())return null;
        JSONObject creator=PlatformCatalog.obj(row,"creator");
        String author=creator==null?"":creator.optString("name");
        String subtitle="QQ 音乐 · "+row.optInt("song_count",0)+" 首"+(author.isEmpty()?"":" · "+Library.label(author,"",40));
        return entity(id,name,false,PlatformCatalog.QQ,row.optString("imgurl"),subtitle);
    }
    static JSONObject kwEntity(String row,boolean artist)throws JSONException{
        String id=field(row,"DC_TARGETID"),title=field(row,artist?"ARTIST":"name");
        if(!PlatformCatalog.songId(id)||title.isEmpty())return null;
        String count=field(row,artist?"SONGNUM":"songnum");
        return entity(id,title,artist,PlatformCatalog.KW,field(row,artist?"hts_PICPATH":"hts_pic"),
            "酷我 · "+(count.isEmpty()?"":count+" 首"));
    }
    private static JSONObject entity(String id,String title,boolean artist,String platform,String cover,String subtitle)throws JSONException{
        return new JSONObject().put("id",id).put("title",Library.label(title,"未命名",100)).put("platform",platform)
            .put("kind",artist?"artist":"playlist").put("artwork",PlatformCatalog.artUrl(cover)).put("subtitle",subtitle);
    }
    private static String miguImage(JSONObject row){
        JSONArray images=row.optJSONArray("imgs");String fallback="";
        for(int i=0;i<count(images);i++){
            JSONObject item=images.optJSONObject(i);if(item==null)continue;
            String url=item.optString("img",item.optString("imgOri"));
            if(url.isEmpty())continue;
            if("02".equals(item.optString("imgSizeType")))return url;
            if(fallback.isEmpty())fallback=url;
        }
        return fallback;
    }
    static AudiusCatalog.Result artistSongs(String code,String id,String name,int limit)throws IOException,JSONException{
        if("kg".equals(code)){
            if(!PlatformCatalog.songId(id))throw new IOException("歌手 ID 无效。");
            JSONObject body=new JSONObject(get("https://mobiles.kugou.com/api/v3/singer/song?singerid="+id+"&page=1&pagesize="+Math.min(60,Math.max(1,limit))+"&format=json",null,2*1024*1024));
            JSONObject data=body.optJSONObject("data");JSONArray rows=data==null?null:data.optJSONArray("info");
            LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
            for(int i=0;i<count(rows);i++){
                JSONObject row=rows.optJSONObject(i);if(row==null)continue;
                String file=row.optString("filename");int cut=file.indexOf(" - ");
                Library.Track t=song(PlatformCatalog.KG,row.optString("hash").toLowerCase(Locale.ROOT),
                    cut>1?file.substring(cut+3):file,cut>1?file.substring(0,cut):"",millis(row.optLong("duration")));
                if(t==null)continue;
                String art=PlatformCatalog.templateArt(PlatformCatalog.unionArt(row),240);
                out.putIfAbsent(t.source,art.isEmpty()?t:t.withArtwork(art));
            }
            return new AudiusCatalog.Result(Library.label(name,"酷狗歌手",100),new ArrayList<>(out.values()),0);
        }
        // shortcut: 这些平台没有公开歌手作品端点，按歌手名搜索曲目，同一歌手名下可能混入同名翻唱
        String q=Library.label(name,"",100);
        if(q.isEmpty())throw new IOException("歌手信息不完整。");
        return songResult(code,q,limit);
    }
    private static AudiusCatalog.Result songResult(String code,String q,int limit)throws IOException,JSONException{
        Page rows=songPage(code,q,1,limit);List<Library.Track> songs=new ArrayList<>();
        for(Hit hit:rows.hits)songs.add(hit.track);
        return new AudiusCatalog.Result(q,songs,0).withNext(rows.next);
    }
    static Page songPage(String code,String query,int page,int limit)throws IOException,JSONException{
        String q=PlatformCatalog.enc(query);limit=Math.min(PAGE,Math.max(1,limit));
        if("qs".equals(code)){
            JSONObject data=QishuiCar.search(query,"track",String.valueOf((page-1)*limit),limit);
            JSONArray rows=data.optJSONArray("rows");
            LinkedHashMap<String,Hit> found=new LinkedHashMap<>();
            for(int i=0;rows!=null&&i<rows.length();i++){
                Library.Track track=QishuiCar.searchTrack(rows.optJSONObject(i));
                if(track!=null)found.putIfAbsent(track.source,new Hit(track,track.source));
            }
            return new Page(new ArrayList<>(found.values()),data.optBoolean("more")&&!found.isEmpty()?page+1:0);
        }
        if("tx".equals(code)){
            try{
                JSONObject signed=QqSignedSearch.songs(query,page,limit);
                JSONArray signedRows=signed.optJSONArray("rows");int total=signed.optInt("total",-1);
                LinkedHashMap<String,Hit> found=new LinkedHashMap<>();
                for(int i=0;signedRows!=null&&i<signedRows.length()&&i<limit;i++){
                    Hit hit=searchHit("tx",signedRows.optJSONObject(i));
                    if(hit!=null)found.putIfAbsent(hit.track.source,hit);
                }
                if(!found.isEmpty())return new Page(new ArrayList<>(found.values()),total<0?(found.size()>=limit&&page<30?page+1:0):(total>page*limit?page+1:0));
            }catch(Exception signedFailure){
                Diagnostics.log("search","QQ signed search fallback "+PublicHttps.message(signedFailure,""));
            }
        }
        if("kw".equals(code)){
            String text=get("https://search.kuwo.cn/r.s?all="+q+"&ft=music&itemset=web_2013&client=kt&pn="+(page-1)+"&rn="+limit+"&rformat=json&encoding=utf8",null,1024*1024);
            if(!text.contains("'abslist'"))throw new IOException("酷我没有返回可识别的搜索结果。");
            return kuwoSearch(text,page,limit);
        }
        JSONObject body;JSONArray rows;int total;boolean more;
        if("mg".equals(code)){
            // The public site returns a fixed number of rows per page, even for smaller requests.
            String url="https://app.u.nf.migu.cn/pc/resource/song/item/search/v1.0?text="+q+"&pageNo="+page+"&pageSize="+PAGE;
            rows=new JSONArray(PublicHttps.get(url,Collections.singleton("app.u.nf.migu.cn"),2*1024*1024,"application/json").utf8());
            more=rows.length()>=PAGE;
        }else if("tx".equals(code)){
            body=new JSONObject(get("https://c.y.qq.com/soso/fcgi-bin/client_search_cp?p="+page+"&n="+limit+"&format=json&cr=1&new_json=1&w="+q,"https://y.qq.com/",1024*1024));
            JSONObject data=PlatformCatalog.obj(PlatformCatalog.obj(body,"data"),"song");
            if(body.optInt("code",-1)!=0||data==null)throw new IOException("QQ 音乐搜索暂不可用。");
            rows=data.optJSONArray("list");total=data.optInt("totalnum",-1);more=total<0?count(rows)>=limit:total>page*limit;
        }else if("kg".equals(code)){
            body=new JSONObject(get("https://songsearch.kugou.com/song_search_v2?keyword="+q+"&page="+page+"&pagesize="+limit,null,1024*1024));
            JSONObject data=body.optJSONObject("data");
            if(body.optInt("status")!=1||data==null)throw new IOException("酷狗搜索暂不可用。");
            rows=data.optJSONArray("lists");total=data.optInt("total",-1);more=total<0?count(rows)>=limit:total>page*limit;
        }else if("wy".equals(code)){
            body=new JSONObject(get("https://music.163.com/api/search/get?s="+q+"&type=1&limit="+limit+"&offset="+((page-1)*limit),"https://music.163.com/",1024*1024));
            if(body.optInt("code")!=200)throw new IOException("网易云搜索暂不可用。");
            JSONObject data=body.optJSONObject("result");if(data==null)return new Page(Collections.emptyList(),0);
            rows=data.optJSONArray("songs");more=data.optBoolean("hasMore",data.optInt("songCount",0)>page*limit);
        }else throw new IOException("未知公开搜索来源。");
        LinkedHashMap<String,Hit> out=new LinkedHashMap<>();
        for(int i=0;i<count(rows)&&i<limit;i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            Hit hit=searchHit(code,row);
            if(hit!=null)out.putIfAbsent(hit.track.source,hit);
        }
        return new Page(new ArrayList<>(out.values()),more&&!out.isEmpty()&&page<30?page+1:0);
    }
    static Hit searchHit(String code,JSONObject row){
        if("tx".equals(code)){
            Library.Track t=QqMusic.track(row);JSONObject file=row.optJSONObject("file");
            String mid=file==null?"":file.optString("media_mid");
            return t==null?null:new Hit(t,QqMusic.mid(mid)?mid:t.source);
        }
        if("wy".equals(code)){
            Library.Track t=PlatformCatalog.track(PlatformCatalog.WY,row);return t==null?null:new Hit(t,t.source);
        }
        if("mg".equals(code)){
            Library.Track t=song(PlatformCatalog.MG,row.optString("copyrightId"),row.optString("songName"),TrackCredits.names(row,"singerList"),millis(row.optLong("duration")));
            if(t==null)return null;
            String art=row.optString("img2",row.optString("img1"));
            if(art.startsWith("/data/oss/resource/"))art="https://d.musicapp.migu.cn"+art;
            return new Hit(t.withArtwork(PlatformCatalog.artUrl(art)),t.source);
        }
        if(!"kg".equals(code))return null;
        String hash=row.optString("FileHash").toLowerCase(Locale.ROOT);
        Library.Track track=song(PlatformCatalog.KG,hash,row.optString("SongName"),row.optString("SingerName"),millis(row.optLong("Duration")));
        if(track==null)return null;
        String art=PlatformCatalog.templateArt(row.optString("Image",row.optString("AlbumImage")),240);
        return new Hit(art.isEmpty()?track:track.withArtwork(PlatformCatalog.artUrl(art)),track.source);
    }
    static Page kuwoSearch(String text,int page,int limit){
        int start=text.indexOf("'abslist'");if(start<0)return new Page(Collections.emptyList(),0);
        LinkedHashMap<String,Hit> out=new LinkedHashMap<>();
        for(String row:text.substring(start).split("\\}\\s*,\\s*\\{")){
            if(out.size()>=limit)break;
            String id=field(row,"DC_TARGETID");Library.Track t=song(PlatformCatalog.KW,id,field(row,"NAME"),field(row,"ARTIST"),millis(number(field(row,"DURATION"))));
            if(t==null)continue;
            // Kuwo's public search only ships a relative album path, and often none at all.
            String art=field(row,"web_albumpic_short");
            if(!art.isEmpty())t=t.withArtwork(PlatformCatalog.artUrl("https://img1.kuwo.cn/star/albumcover/"+art));
            out.putIfAbsent(id,new Hit(t,id));
        }
        long total=number(field(text,"TOTAL"));boolean more=total>0?total>(long)page*limit:out.size()>=limit;
        return new Page(new ArrayList<>(out.values()),more&&!out.isEmpty()&&page<30?page+1:0);
    }
    private static String field(String row,String name){Matcher m=Pattern.compile("'"+name+"'\\s*:\\s*'((?:\\\\.|[^'\\\\])*)'").matcher(row);return m.find()?m.group(1).replace("\\'","'"):"";}
    private static int millis(long secs){return secs>0&&secs<=86400?(int)secs*1000:0;}
    private static long number(String s){try{return Long.parseLong(s);}catch(NumberFormatException e){return 0;}}
    private static int count(JSONArray a){return a==null?0:a.length();}
    private static String label(String s,String fallback,int size){return Library.label(s.replace("&nbsp;"," ").replace("&amp;","&"),fallback,size);}
    private static Library.Track song(String key,String id,String name,String artist,int duration){
        String title=label(name,"",160);return !PlatformCatalog.trackId(key,id)||title.isEmpty()?null:Library.networkTrack(key,id,title,label(artist,"未知歌手",160),duration);
    }
    static AudiusCatalog.Result kuwoPlaylist(String id,int limit)throws IOException,JSONException{
        if(!PlatformCatalog.songId(id))throw new IOException("无效的酷我歌单 ID。");
        LinkedHashMap<String,Library.Track> tracks=new LinkedHashMap<>();int total=0,omitted=0;String title="酷我歌单",cover="";
        for(int page=0;page<PlatformCatalog.playlistPages(limit,50)&&tracks.size()<limit;page++){
            JSONObject body;
            try{
                body=new JSONObject(get("https://nplserver.kuwo.cn/pl.svc?op=getlistinfo&pid="+id+"&pn="+page+"&rn=50&encode=utf8&keyset=pl2012&identity=kuwo&pcmp4=1&vipver=MUSIC_9.0.5.0_W1&newver=1",null,2*1024*1024));
                if(!"ok".equals(body.optString("result")))throw new IOException("酷我没有返回该公开歌单。");
            }catch(IOException|JSONException e){if(tracks.isEmpty())throw e;omitted=1;break;}
            title=label(body.optString("title"),title,100);cover=body.optString("pic",cover);total=Math.max(total,body.optInt("total"));
            JSONArray rows=body.optJSONArray("musiclist");if(count(rows)==0)break;
            int before=tracks.size();
            for(int i=0;i<rows.length()&&tracks.size()<limit;i++){
                JSONObject r=rows.optJSONObject(i);if(r==null)continue;
                Library.Track t=song(PlatformCatalog.KW,r.optString("id"),r.optString("name"),r.optString("artist"),millis(r.optLong("duration")));
                if(t==null)continue;
                // Playlist rows carry a full album-art URL, unlike the search endpoint.
                String art=PlatformCatalog.artUrl(r.optString("albumpic"));
                tracks.putIfAbsent(t.source,art.isEmpty()?t:t.withArtwork(art));
            }
            if(tracks.size()==before||tracks.size()>=total&&total>0||rows.length()<50)break;
        }
        return new AudiusCatalog.Result(title,new ArrayList<>(tracks.values()),Math.max(omitted,total-tracks.size())).withCover(cover);
    }
    static AudiusCatalog.Result miguPlaylist(String id,int limit)throws IOException,JSONException{
        if(!PlatformCatalog.trackId(PlatformCatalog.MG,id))throw new IOException("咪咕歌单 ID 无效。");
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        String title="咪咕歌单",cover="";int total=0;
        try{
            JSONObject info=new JSONObject(get("https://c.musicapp.migu.cn/MIGUM3.0/resource/playlist/v2.0?playlistId="+id,"https://m.music.migu.cn/",512*1024));
            JSONObject data=info.optJSONObject("data");
            if(data!=null){
                title=Library.label(data.optString("title"),title,100);
                JSONObject img=data.optJSONObject("imgItem");if(img!=null)cover=img.optString("img","");
                total=data.optInt("musicNum",0);
            }
        }catch(IOException|JSONException ignored){}
        for(int page=1;page<=PlatformCatalog.playlistPages(limit,30)&&out.size()<limit;page++){
            JSONObject body=new JSONObject(get("https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0?pageNo="+page
                +"&pageSize=30&playlistId="+id,"https://m.music.migu.cn/",2*1024*1024));
            JSONObject data=body.optJSONObject("data");JSONArray rows=data==null?null:data.optJSONArray("songList");
            if(rows==null||rows.length()==0)break;
            total=Math.max(total,data.optInt("totalCount",0));
            int before=out.size();
            for(int i=0;i<rows.length()&&out.size()<limit;i++){
                Hit hit=searchHit("mg",rows.optJSONObject(i));
                if(hit!=null)out.putIfAbsent(hit.track.source,hit.track);
            }
            if(out.size()==before||rows.length()<30||(total>0&&out.size()>=total))break;
        }
        if(out.isEmpty())throw new IOException("咪咕没有返回该公开歌单的曲目。");
        return new AudiusCatalog.Result(title,new ArrayList<>(out.values()),Math.max(0,total-out.size())).withCover(cover);
    }
    static AudiusCatalog.Result recommend(String kind)throws IOException,JSONException{
        LinkedHashMap<String,JSONObject> lists=new LinkedHashMap<>();
        if(PlatformCatalog.WY.equals(kind)){
            JSONObject root=PlatformCatalog.get(kind,"/api/toplist","",1024*1024);
            JSONArray entries=root.optJSONArray("list");
            if(root.optInt("code",-1)!=200||entries==null)throw new IOException("网易云未返回公开榜单。");
            for(int i=0;i<Math.min(18,entries.length());i++){
                JSONObject row=entries.optJSONObject(i);if(row!=null)playlist(lists,kind,row.optString("id"),row.optString("name"),row.optString("coverImgUrl"));
            }
        }else if(PlatformCatalog.QQ.equals(kind)){
            JSONObject request=new JSONObject().put("comm",new JSONObject().put("ct",24).put("cv",0))
                .put("req",new JSONObject().put("module","playlist.PlayListPlazaServer").put("method","get_playlist_by_tag")
                    .put("param",new JSONObject().put("id",10000000).put("sin",0).put("size",10).put("order",5).put("cur_page",1)));
            JSONObject root=post("https://u.y.qq.com/cgi-bin/musicu.fcg",request,"https://y.qq.com/");
            JSONObject reply=root.optJSONObject("req");if(reply==null||reply.optInt("code",-1)!=0)throw new IOException("QQ 音乐未返回公开推荐。");
            JSONArray a=PlatformCatalog.obj(reply,"data")==null?null:reply.optJSONObject("data").optJSONArray("v_playlist");
            for(int i=0;i<count(a);i++){JSONObject r=a.optJSONObject(i);if(r!=null)playlist(lists,kind,r.optString("tid",r.optString("dissid")),r.optString("title",r.optString("name")),r.optString("cover_url_medium"));}
        }else if(PlatformCatalog.KW.equals(kind)){
            JSONObject r=new JSONObject(get("https://wapi.kuwo.cn/api/pc/classify/playlist/getRcmPlayList?pn=1&rn=10&order=hot",null,512*1024));
            JSONObject d=r.optJSONObject("data");JSONArray a=d==null?null:d.optJSONArray("data");
            for(int i=0;i<count(a);i++){JSONObject row=a.optJSONObject(i);if(row!=null)playlist(lists,kind,row.optString("id"),row.optString("name"),row.optString("img"));}
        }else if(PlatformCatalog.KG.equals(kind)){
            JSONArray a=KugouPlaylists.directory();
            for(int i=0;i<Math.min(a.length(),12);i++){
                JSONObject row=a.optJSONObject(i);if(row!=null)playlist(lists,kind,row.optString("specialid"),row.optString("specialname"),row.optString("imgurl"));
            }
        }else if(PlatformCatalog.QS.equals(kind)){
            JSONObject r=post(PlatformCatalog.QS_SITE+"/luna/discover/mix",new JSONObject().put("count",8),null);
            JSONArray blocks=r.optJSONArray("inner_block");
            for(int i=0;i<count(blocks);i++){
                JSONObject block=blocks.optJSONObject(i);JSONArray resources=block==null?null:block.optJSONArray("resources");
                for(int n=0;n<count(resources);n++){
                    JSONObject row=resources.optJSONObject(n);JSONObject item=PlatformCatalog.obj(PlatformCatalog.obj(row,"entity"),"playlist");
                    if(item==null)item=PlatformCatalog.obj(row,"playlist");
                    if(item!=null)playlist(lists,kind,item.optString("id",item.optString("playlist_id")),item.optString("title",item.optString("name")),PlatformCatalog.qsImage(item.optJSONObject("url_cover")));
                }
            }
        }
        if(lists.isEmpty())throw new IOException(PlatformCatalog.name(kind)+"未返回可浏览的公开精选歌单。");
        JSONArray entries=new JSONArray(lists.values());int tries=0;
        ArrayList<String> ordered=new ArrayList<>(lists.keySet());
        if(PlatformCatalog.WY.equals(kind)&&ordered.remove("3778678"))ordered.add(0,"3778678");
        for(String id:ordered){
            if(tries++==2)break;
            try{AudiusCatalog.Result d=PlatformCatalog.detail(kind,id,"",24);if(!d.tracks.isEmpty())return new AudiusCatalog.Result(d.title,d.tracks,d.skipped,entries).withCover(d.cover);}
            catch(IOException|JSONException ignored){}
        }
        return new AudiusCatalog.Result(PlatformCatalog.name(kind)+" · 公开精选",Collections.emptyList(),0,entries);
    }
    private static void playlist(Map<String,JSONObject> out,String kind,String id,String name,String art)throws JSONException{
        if(!PlatformCatalog.songId(id)||name.trim().isEmpty()||out.size()>=32)return;
        out.putIfAbsent(id,new JSONObject().put("id",id).put("title",label(name,"公开歌单",100)).put("platform",kind).put("kind","playlist")
            .put("subtitle",PlatformCatalog.name(kind)+" · 公开精选").put("artwork",PlatformCatalog.templateArt(art,240)));
    }
    private static Map<String,String> headers(String referer){
        Map<String,String> h=new LinkedHashMap<>();h.put("User-Agent",QqMusic.BROWSER_UA);if(referer!=null)h.put("Referer",referer);return h;
    }
    private static String get(String url,String referer,int max)throws IOException{return PublicHttps.quickGet(url,headers(referer),max).utf8();}
    private static JSONObject post(String url,JSONObject body,String referer)throws IOException,JSONException{
        return new JSONObject(PublicHttps.post(url,null,headers(referer),body.toString(),2*1024*1024,"application/json",false).utf8());
    }
}
