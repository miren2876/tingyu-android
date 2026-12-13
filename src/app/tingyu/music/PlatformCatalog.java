package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** First-party read-only metadata endpoints. No playback keys or access-control fallback. */
final class PlatformCatalog {
    static final String WY="netease", QQ="qq", QS="qishui", KW="kuwo", KG="kugou", MG="migu", WY_SITE="https://music.163.com", QS_SITE="https://api.qishui.com";
    static final int MAX_TRACKS=Library.TRACK_LIMIT, MAX_BROWSE_TRACKS=1000;
    static int playlistPages(int limit,int pageSize){return (Math.min(MAX_TRACKS,Math.max(1,limit))+pageSize-1)/pageSize+2;}
    private static final Pattern LINK=Pattern.compile("https?://[^\\s，。！）】<>\"']{1,560}",Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAYLIST_ID=Pattern.compile("(?:[?&](?:id|playlist_id|disstid)=|/(?:playlist|playsquare)/(?:detail/)?)([0-9]{1,22})(?=[^0-9]|$)",Pattern.CASE_INSENSITIVE);
    private PlatformCatalog(){}
    static boolean accountPlatform(String p){return WY.equals(p)||QQ.equals(p)||QS.equals(p);}
    static boolean valid(String p){return accountPlatform(p)||KW.equals(p)||KG.equals(p)||MG.equals(p);}
    static boolean songId(String id){return id!=null&&id.matches("[1-9][0-9]{0,21}");}
    static boolean trackId(String platform,String id){
        if(id==null||!valid(platform))return false;
        if(QQ.equals(platform))return QqMusic.mid(id);
        if(KG.equals(platform))return id.matches("[0-9a-fA-F]{32}");
        if(MG.equals(platform))return id.matches("[A-Za-z0-9]{6,24}");
        return songId(id);
    }
    static boolean isReference(Library.Track t){return t!=null&&valid(t.kind);}
    static String name(String platform){return QQ.equals(platform)?"QQ 音乐":QS.equals(platform)?"汽水音乐":KW.equals(platform)?"酷我音乐":KG.equals(platform)?"酷狗音乐":MG.equals(platform)?"咪咕音乐":"网易云音乐";}
    static String site(String platform){return QQ.equals(platform)?QqMusic.WEB:QS.equals(platform)?QS_SITE:WY_SITE;}
    static String songPage(Library.Track ref)throws IOException{
        if(!isReference(ref)||!trackId(ref.kind,ref.source))throw new IOException("没有可打开的原平台曲目。");
        if(QQ.equals(ref.kind))return QqMusic.WEB+"/n/ryqq_v2/songDetail/"+ref.source;
        if(KW.equals(ref.kind))return "https://www.kuwo.cn/play_detail/"+ref.source;
        if(KG.equals(ref.kind))return "https://www.kugou.com/song/#hash="+ref.source;
        if(MG.equals(ref.kind))throw new IOException("暂无可确认的咪咕单曲网页，可在官方应用内搜索。");
        return QS.equals(ref.kind)?"https://qishui.douyin.com/track/"+ref.source:WY_SITE+"/song?id="+ref.source;
    }
    static String sharePlatform(String host){
        String h=host==null?"":host.toLowerCase(Locale.ROOT);
        if(h.equals("music.163.com")||h.equals("y.music.163.com")||h.equals("163cn.tv")||h.equals("music.163cn.tv"))return WY;
        if(h.equals("y.qq.com")||h.equals("i.y.qq.com")||h.equals("c.y.qq.com")||h.equals("c6.y.qq.com"))return QQ;
        if(h.equals("kuwo.cn")||h.equals("www.kuwo.cn")||h.equals("m.kuwo.cn")||h.equals("nplserver.kuwo.cn"))return KW;
        if(KugouPlaylists.shareHost(h))return KG;
        if(h.equals("qishui.douyin.com")||h.equals("api.qishui.com")||h.equals("www.qishui.com")||h.equals("qishui.com")||h.equals("v.douyin.com"))return QS;
        return "";
    }
    static String idInLink(URI uri){
        if(KG.equals(sharePlatform(uri.getHost())))return KugouPlaylists.idInLink(uri);
        String tail=uri.getRawPath()+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery())+(uri.getRawFragment()==null?"":"#"+uri.getRawFragment());
        String lower=tail.toLowerCase(Locale.ROOT);
        if(!lower.contains("playlist")&&!lower.contains("playsquare")){
            if(KW.equals(sharePlatform(uri.getHost()))){Matcher kuwo=Pattern.compile("/playlist_detail/([0-9]{1,22})(?=[^0-9]|$)").matcher(uri.getPath());if(kuwo.find()&&songId(kuwo.group(1)))return kuwo.group(1);}
            return "";
        }
        if(KW.equals(sharePlatform(uri.getHost()))&&lower.contains("/playlist_detail/")){Matcher kuwo=Pattern.compile("/playlist_detail/([0-9]{1,22})(?=[^0-9]|$)").matcher(uri.getPath());if(kuwo.find()&&songId(kuwo.group(1)))return kuwo.group(1);}
        Matcher m=PLAYLIST_ID.matcher(tail);
        return m.find()&&songId(m.group(1))?m.group(1):"";
    }
    private static URI shareUri(String raw)throws IOException{
        try{
            URI uri=URI.create(raw);
            if(uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443)||sharePlatform(uri.getHost()).isEmpty()||!"https".equalsIgnoreCase(uri.getScheme()))throw new IllegalArgumentException();
            return uri;
        }catch(IllegalArgumentException e){throw new IOException("仅支持网易云、QQ 音乐、酷我、酷狗、汽水或 Audius 的 HTTPS 歌单分享链接。");}
    }
    static AudiusCatalog.Result importPlaylist(String value,String requested)throws IOException,JSONException{
        String text=value==null?"":value.trim();
        if(text.isEmpty()||text.length()>850)throw new IOException("请粘贴歌单分享链接或填写歌单 ID。");
        if(songId(text))return detail(valid(requested)?requested:text.length()>=18?QS:WY,text,"");
        Matcher match=LINK.matcher(text);
        if(!match.find())throw new IOException("分享内容里没有可识别的歌单链接。");
        String url=match.group().replaceFirst("[)\\]，。！]+$", "");
        if(url.startsWith("http://"))url="https://"+url.substring(7);
        URI first;
        try{first=URI.create(url);}catch(IllegalArgumentException e){throw new IOException("无效的歌单链接。");}
        if("audius.co".equalsIgnoreCase(first.getHost()) && ("auto".equals(requested)||"audius".equals(requested)))return AudiusCatalog.fetch("playlist",url);
        URI uri=shareUri(url);String platform=sharePlatform(uri.getHost());
        if(!"auto".equals(requested)&&!platform.equals(requested))throw new IOException("链接与选中的平台不一致。");
        for(int hop=0;hop<4;hop++){
            String id=idInLink(uri);
            if(songId(id))return detail(platform,id,"");
            HttpsURLConnection c=connection(uri,"text/html","");
            try{
                int status=c.getResponseCode(); String location=c.getHeaderField("Location");
                if(status<300||status>=400||location==null)break;
                URI next=shareUri(uri.resolve(location).toString());
                if(!platform.equals(sharePlatform(next.getHost())))throw new IOException("不跟随跳转到其他平台的歌单链接。");
                uri=next;
            }finally{c.disconnect();}
        }
        throw new IOException("短链接未指向可公开读取的歌单。可粘贴完整歌单地址或歌单 ID。");
    }
    static AudiusCatalog.Result detail(String platform,String id,String session)throws IOException,JSONException{return detail(platform,id,session,MAX_TRACKS);}
    static AudiusCatalog.Result detail(String platform,String id,String session,int requested)throws IOException,JSONException{
        if(!valid(platform)||!songId(id))throw new IOException("歌单 ID 无效。");
        int limit=Math.max(1,Math.min(requested,MAX_TRACKS));
        if(WY.equals(platform))return wyPlaylist(id,session,limit);
        if(QQ.equals(platform))return QqMusic.detail(id,session,"",limit);
        if(KW.equals(platform))return PlatformBrowse.kuwoPlaylist(id,limit);
        if(KG.equals(platform))return KugouPlaylists.detail(id,limit);
        if(MG.equals(platform))return PlatformBrowse.miguPlaylist(id,limit);
        if(!QS.equals(platform))throw new IOException("这个平台暂无可读取的公开歌单。");
        LinkedHashMap<String,Library.Track> rows=new LinkedHashMap<>();
        String cursor="", title="汽水歌单", cover="", sid=String.valueOf(System.currentTimeMillis());int total=0, omitted=0;
        for(int page=0;page<playlistPages(limit,20)&&rows.size()<limit;page++){
            String path="/luna/pc/playlist/detail?playlist_id="+id+"&count=20&session_id="+sid+(cursor.isEmpty()?"":"&cursor="+enc(cursor));
            JSONObject r;
            try{r=get(platform,path,session,2*1024*1024);}catch(IOException|JSONException e){if(rows.isEmpty())throw e;omitted=1;break;}
            JSONObject meta=r.optJSONObject("playlist");
            if(page==0&&meta==null)throw new IOException("汽水没有返回该歌单，可能是私密或链接已失效。");
            if(meta!=null){title=Library.label(meta.optString("title"),title,100);cover=qsImage(obj(meta,"url_cover"));total=Math.max(total,meta.optInt("count_tracks",0));}
            JSONArray media=r.optJSONArray("media_resources");if(media==null||media.length()==0)break;
            for(int i=0;i<media.length()&&rows.size()<limit;i++){
                JSONObject entity=obj(media.optJSONObject(i),"entity");
                Library.Track track=track(platform,obj(obj(entity,"track_wrapper"),"track"));
                if(track!=null)rows.putIfAbsent(track.source,track);
            }
            String next=r.optString("next_cursor","");
            if(!r.optBoolean("has_more",true)||next.isEmpty()||next.equals(cursor)||next.length()>160)break;
            cursor=next;
        }
        return new AudiusCatalog.Result(title,new ArrayList<>(rows.values()),Math.max(omitted,total-rows.size())).withCover(cover);
    }
    private static AudiusCatalog.Result wyPlaylist(String id,String session,int limit)throws IOException,JSONException{
        JSONObject list=get(WY,"/api/v6/playlist/detail?id="+id+"&n=1000&s=0",session,4*1024*1024).optJSONObject("playlist");
        if(list==null)throw new IOException("网易云没有返回该歌单，可能是私密或已删除。");
        JSONArray summaries=list.optJSONArray("tracks"), ids=list.optJSONArray("trackIds");
        LinkedHashMap<String,Library.Track> loaded=new LinkedHashMap<>();
        for(int i=0;summaries!=null&&i<summaries.length();i++){
            Library.Track song=track(WY,summaries.optJSONObject(i));if(song!=null)loaded.put(song.source,song);
        }
        java.util.LinkedHashSet<String> order=new java.util.LinkedHashSet<>();
        for(int i=0;ids!=null&&i<ids.length();i++){
            JSONObject row=ids.optJSONObject(i);
            String key=row==null?ids.optString(i):row.optString("id");
            if(songId(key))order.add(key);
        }
        if(order.isEmpty())order.addAll(loaded.keySet());
        int total=Math.max(list.optInt("trackCount",0),order.size());
        List<String> requested=new ArrayList<>(order).subList(0,Math.min(limit,order.size()));
        List<String> missing=new ArrayList<>();
        for(String key:requested)if(!loaded.containsKey(key))missing.add(key);
        List<java.util.concurrent.Future<LinkedHashMap<String,Library.Track>>> pending=new ArrayList<>();
        for(int start=0;start<missing.size();start+=40){
            List<String> batch=missing.subList(start,Math.min(missing.size(),start+40));
            pending.add(DETAIL_POOL.submit(()->wySongBatch(batch,session)));
        }
        for(java.util.concurrent.Future<LinkedHashMap<String,Library.Track>> batch:pending){
            try{loaded.putAll(batch.get());}
            catch(java.util.concurrent.ExecutionException e){Diagnostics.log("playlist","曲目详情批次失败："+e.getCause().getClass().getSimpleName());}
            catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("读取歌单已中断。",e);}
        }
        List<Library.Track> rows=new ArrayList<>();
        for(String key:requested){Library.Track song=loaded.get(key);if(song!=null)rows.add(song);}
        if(rows.isEmpty()&&total>0)throw new IOException("网易云没有返回可读取的曲目，请稍后重试。");
        Diagnostics.log("playlist","网易云歌单 "+id+"：读取 "+rows.size()+" / "+total+" 首，补详情 "+missing.size()+" 首");
        return new AudiusCatalog.Result(Library.label(list.optString("name"),"网易云歌单",100),rows,total-rows.size()).withCover(list.optString("coverImgUrl"));
    }

    private static LinkedHashMap<String,Library.Track> wySongBatch(List<String> ids,String session)throws JSONException{
        LinkedHashMap<String,Library.Track> rows=new LinkedHashMap<>();
        JSONArray request=new JSONArray();
        for(String id:ids)request.put(new JSONObject().put("id",id));
        try{
            addWySongs(rows,ids,"/api/v3/song/detail?c="+enc(request.toString()),session);
        }catch(Rejected denied){
            Diagnostics.log("playlist","网易云拒绝读取这批曲目详情");return rows;
        }catch(IOException | JSONException e){Diagnostics.log("playlist","曲目详情："+PublicHttps.message(e,"请求失败"));}
        List<String> missing=new ArrayList<>();
        for(String id:ids)if(!rows.containsKey(id))missing.add(id);
        if(!missing.isEmpty())try{
            // 只补已由歌单返回的 ID 的公开元数据；不向公开详情接口发送账号会话。
            addWySongs(rows,missing,"/api/song/detail?ids="+enc("["+String.join(",",missing)+"]"),"");
        }catch(IOException | JSONException e){Diagnostics.log("playlist","公开曲目详情："+PublicHttps.message(e,"请求失败"));}
        return rows;
    }

    private static void addWySongs(LinkedHashMap<String,Library.Track> rows,List<String> ids,String route,String session)throws IOException,JSONException{
        JSONObject response=get(WY,route,session,4*1024*1024);
        int code=response.optInt("code",200);
        if(code==301||code==401||code==403)throw new Rejected("平台拒绝读取曲目详情。");
        JSONArray songs=response.optJSONArray("songs");
        if(code!=200||songs==null)throw new IOException("网易云未返回曲目详情（业务码 "+code+"）。");
        for(int i=0;i<songs.length();i++){
            Library.Track song=track(WY,songs.optJSONObject(i));
            if(song!=null&&ids.contains(song.source))rows.put(song.source,song);
        }
    }

    static String artUrl(String raw){
        try{return PublicHttps.parse(raw==null?"":raw.replaceFirst("^http://","https://"),null).toASCIIString();}catch(IOException e){return "";}
    }
    /** Provider cover templates carry a {size} placeholder; lists only need a small square. */
    static String templateArt(String raw,int size){
        return raw==null||raw.isEmpty()?"":artUrl(raw.replace("{size}",String.valueOf(size)));
    }
    /** Kugou puts the album cover inside each row's trans_param, not in a top-level field. */
    static String unionArt(JSONObject row){
        JSONObject trans=row==null?null:row.optJSONObject("trans_param");
        return trans==null?"":trans.optString("union_cover",trans.optString("album_cover",""));
    }
    static String qsImage(JSONObject image){
        JSONArray urls=image==null?null:image.optJSONArray("urls");if(urls==null||urls.length()==0)return "";
        String base=urls.optString(0),uri=image.optString("uri"),prefix=image.optString("template_prefix");
        if(base.endsWith("/")&&!uri.isEmpty()&&!prefix.isEmpty())return artUrl(base+uri+"~"+prefix+"-image.webp");
        return artUrl(base);
    }
    /** NetEase daily recommendation. With a session it is account-personalised; without one it is the generic 30. */
    static AudiusCatalog.Result dailySongs(String session)throws IOException,JSONException{
        JSONObject response=get(WY,"/api/v3/discovery/recommend/songs",session,4*1024*1024);
        JSONObject data=obj(response,"data");
        JSONArray songs=data==null?null:data.optJSONArray("dailySongs");
        if(songs==null)songs=data==null?null:data.optJSONArray("recommend");
        if(songs==null)throw new IOException("网易云没有返回每日推荐，请稍后重试。");
        List<Library.Track> rows=new ArrayList<>();
        for(int i=0;i<Math.min(songs.length(),60);i++){Library.Track t=track(WY,songs.optJSONObject(i));if(t!=null)rows.add(t);}
        return new AudiusCatalog.Result("每日推荐",rows,0);
    }
    private static final java.util.concurrent.ExecutorService DETAIL_POOL=java.util.concurrent.Executors.newFixedThreadPool(3);
    static AudiusCatalog.Result recommended(String platform,boolean daily)throws IOException,JSONException{
        if(WY.equals(platform)&&daily)return detail(WY,"3779629","",30);
        if(PlatformBrowse.hasDiscovery(platform))return PlatformBrowse.recommend(platform);
        throw new IOException("不是在线推荐来源。");
    }
    static String findArtwork(String id)throws IOException,JSONException{
        if(!songId(id))return "";
        JSONArray songs=get(WY,"/api/song/detail?ids="+enc("["+id+"]"),"",512*1024).optJSONArray("songs");
        Library.Track t=songs==null?null:track(WY,songs.optJSONObject(0));return t==null?"":t.artwork;
    }
    static boolean playableReference(Library.Track track){return track!=null&&WY.equals(track.kind);}
    static String playbackUrl(Library.Track track,String session)throws IOException,JSONException{return playbackUrl(track,session,320000);}
    static String playbackUrl(Library.Track track,String session,int br)throws IOException,JSONException{
        Media media=wyMedia(track,session,br);
        return media==null?"":media.url;
    }
    private static Media wyMedia(Library.Track track,String session,int br)throws IOException,JSONException{
        JSONObject row=wyPlayerRow(track,session,br);
        if(row==null||row.optInt("code")!=200||!track.source.equals(row.optString("id"))||!row.isNull("freeTrialInfo"))return null;
        String uri=row.optString("url","").trim();
        StreamQuality tier="flac".equalsIgnoreCase(row.optString("type"))?StreamQuality.FLAC:StreamQuality.fromBitrate(row.optInt("br"));
        return approvedMedia(uri)?new Media(uri,MEDIA_HEADERS_WY,"",tier):null;
    }
    static JSONObject wyPlayerRow(Library.Track track,String session,int br)throws IOException,JSONException{
        if(!playableReference(track)||!songId(track.source))throw new IOException("当前没有得到该平台的可播授权。");
        JSONObject result=get(WY,"/api/song/enhance/player/url?ids="+enc("["+track.source+"]")+"&br="+br,session,256*1024);
        JSONArray list=result.optJSONArray("data");return list==null?null:list.optJSONObject(0);
    }
    static boolean approvedMedia(String value){
        try{
            URI u=URI.create(value==null?"":value);
            String scheme=u.getScheme()==null?"":u.getScheme().toLowerCase(Locale.ROOT),host=u.getHost();
            // Platform CDNs hand out http URLs; cleartext is allowed for media only, never for API calls.
            return ("https".equals(scheme)||"http".equals(scheme))&&u.getUserInfo()==null&&u.getFragment()==null
                &&(u.getPort()==-1||u.getPort()==443||u.getPort()==80)&&host!=null&&host.toLowerCase(Locale.ROOT).endsWith(".music.126.net");
        }catch(Exception e){return false;}
    }
    static AudiusCatalog.Result search(String kind,String query)throws IOException,JSONException{return search(kind,query,1);}
    static AudiusCatalog.Result search(String kind,String query,int page)throws IOException,JSONException{
        if("wy-artist-tracks".equals(kind)){
            if(!songId(query))throw new IOException("歌手 ID 无效。");
            JSONObject r=get(WY,"/api/artist/"+query,"",4*1024*1024),info=r.optJSONObject("artist");
            if(info==null)throw new IOException("网易云没有返回歌手资料。");
            JSONArray songs=r.optJSONArray("hotSongs");List<Library.Track> works=new ArrayList<>();
            for(int i=0;songs!=null&&i<songs.length();i++){Library.Track t=track(WY,songs.optJSONObject(i));if(t!=null)works.add(t);}
            return new AudiusCatalog.Result(Library.label(info.optString("name"),"歌手",100),works,0).withCover(info.optString("picUrl",info.optString("img1v1Url")));
        }
        int type=kind.equals("wy-artists")?100:kind.equals("wy-lists")?1000:1;
        String q=Library.label(query,"",100);
        if(q.isEmpty())throw new IOException("请输入搜索关键词。");
        JSONObject wrapper=get(WY,"/api/search/get/web?s="+enc(q)+"&type="+type+"&limit=24&offset="+((page-1)*24),"",1024*1024);
        JSONObject data=wrapper.optJSONObject("result");
        if(data==null){if(wrapper.optInt("code")==200)data=new JSONObject();else throw new IOException("网易云搜索暂不可用。");}
        JSONArray array=data.optJSONArray(type==100?"artists":type==1000?"playlists":"songs");
        List<Library.Track> tracks=new ArrayList<>();JSONArray entities=new JSONArray();
        for(int i=0;array!=null&&i<Math.min(array.length(),24);i++){
            JSONObject row=array.optJSONObject(i);if(row==null||!songId(row.optString("id")))continue;
            if(type==1){Library.Track t=track(WY,row);if(t!=null)tracks.add(t);}
            else entities.put(new JSONObject().put("id",row.optString("id")).put("title",Library.label(row.optString("name"),"未命名",100)).put("platform",WY).put("kind",type==100?"artist":"playlist")
                .put("artwork",artUrl(row.optString(type==100?"picUrl":"coverImgUrl"))).put("subtitle",type==100?"网易云歌手":"网易云 · "+row.optInt("trackCount",0)+" 首"));
        }
        if(type==1&&!tracks.isEmpty())enrichSongs(tracks);
        int total=data.optInt(type==100?"artistCount":type==1000?"playlistCount":"songCount",0);
        boolean more=(array!=null&&array.length()>0)&&page<30&&data.optBoolean("hasMore",total>page*24);
        return new AudiusCatalog.Result(q,tracks,0,entities).withNext(more?page+1:0);
    }
    /** Search rows often carry no album art; one batched detail call fills artists, cover and duration. */
    private static void enrichSongs(List<Library.Track> tracks){
        StringBuilder ids=new StringBuilder();
        for(int i=0;i<Math.min(tracks.size(),24);i++){
            if(ids.length()>0)ids.append(',');
            ids.append(tracks.get(i).source);
        }
        if(ids.length()==0)return;
        try{
            JSONArray songs=get(WY,"/api/song/detail?ids="+enc("["+ids+"]"),"",1024*1024).optJSONArray("songs");
            if(songs==null)return;
            java.util.Map<String,Library.Track> full=new java.util.HashMap<>();
            for(int i=0;i<songs.length();i++){Library.Track row=track(WY,songs.optJSONObject(i));if(row!=null)full.put(row.source,row);}
            for(int i=0;i<tracks.size();i++){Library.Track row=full.get(tracks.get(i).source);if(row!=null)tracks.set(i,row);}
        }catch(Exception ignored){}
    }
    static final class LyricText {
        final String original,translation;
        LyricText(String original,String translation){this.original=original;this.translation=translation;}
    }
    static LyricText lyrics(Library.Track track,String session)throws IOException,JSONException{
        if(track==null||!WY.equals(track.kind)&&!QS.equals(track.kind)||!songId(track.source))return new LyricText("","");
        boolean wy=WY.equals(track.kind);
        JSONObject r=get(track.kind,wy?"/api/song/lyric?id="+track.source+"&lv=1&kv=1&tv=-1":"/luna/h5/track_v2?track_id="+track.source+"&device_platform=web",session,2*1024*1024);
        JSONObject lyrics=r.optJSONObject(wy?"lrc":"lyric");
        if(lyrics==null)return new LyricText("","");
        JSONObject translated=r.optJSONObject("tlyric");
        if(!wy){
            JSONObject languages=lyrics.optJSONObject("translations");
            if(languages!=null)for(String code:new String[]{"cn","zh","zh-CN","en"})if(!languages.optString(code,"").isEmpty()){translated=languages;break;}
        }
        String original=timeLyrics(lyrics.optString(wy?"lyric":"content","").trim());
        String extra=translated==null?"":timeLyrics(translated.optString(wy?"lyric":"cn",translated.optString("zh","")).trim());
        return new LyricText(original,extra);
    }
    // CDN 只认带 UA/Referer 的请求；缺了它 MediaPlayer 会停在缓冲不回调。
    private static final String MEDIA_UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";
    static final String MEDIA_HEADERS_WY="{\"user-agent\":\""+MEDIA_UA+"\",\"referer\":\"https://music.163.com/\"}";
    static final String MEDIA_HEADERS_QS="{\"user-agent\":\""+MEDIA_UA+"\",\"referer\":\"https://music.douyin.com/\"}";
    static final class Media{
        final String url,headers,note;
        final StreamQuality tier;
        Media(String url,String headers,String note,StreamQuality tier){this.url=url;this.headers=headers;this.note=note;this.tier=tier;}
    }
    static Media mediaForTier(Library.Track track,String session,StreamQuality tier)throws IOException,JSONException{
        if(WY.equals(track.kind))return wyMedia(track,session,tier.kbps*1000);
        if(QQ.equals(track.kind)&&tier==StreamQuality.STANDARD)return QqMusic.media(track.source,session);
        return null;
    }
    static Media media(Library.Track track,String session)throws IOException,JSONException{return media(track,session,"auto");}
    /** Resolves one playable URL from the owning platform; never bypasses a paid entitlement. */
    static Media media(Library.Track track,String session,String quality)throws IOException,JSONException{
        if(track==null||!trackId(track.kind,track.source))throw new IOException("曲目 ID 无效。");
        if(QQ.equals(track.kind))return QqMusic.media(track.source,session);
        if(WY.equals(track.kind)){
            StreamQuality target=StreamQuality.target(quality);
            Media found=wyMedia(track,session,target.kbps*1000);
            if(found==null&&target!=StreamQuality.STANDARD)found=wyMedia(track,session,128000);
            if(found==null)throw new IOException("原平台未返回可播放的完整版。可在账号页检查登录，或从曲目菜单打开原平台。");
            return found;
        }
        if(QS.equals(track.kind)){
            List<Media> choices=qishuiChoices(track,session);
            for(StreamQuality tier:StreamQuality.tiers(quality))for(Media media:choices)if(media.tier==tier)return media;
            if(!choices.isEmpty())return choices.get(0);
        }
        throw new IOException("该来源不能由平台接口播放。");
    }
    static List<Media> qishuiChoices(Library.Track track,String session)throws IOException,JSONException{
        JSONObject response=get(QS,"/luna/h5/track_v2?track_id="+track.source+"&device_platform=web",session,2*1024*1024);
        JSONObject player=obj(response,"track_player");
        if(player==null)throw new IOException("汽水没有返回播放信息，该曲可能已下架或受地区限制。");
        JSONObject model;
        try{model=new JSONObject(player.optString("video_model","{}"));}catch(JSONException e){throw new IOException("汽水播放信息格式异常。");}
        JSONArray list=model.optJSONArray("video_list");
        if(list==null||list.length()==0)throw new IOException("汽水没有提供可播放的音频地址。");
        List<Media> choices=new ArrayList<>();
        double clip=model.optDouble("video_duration",0);
        boolean partial=clip>0&&track.duration>0&&clip*1000<track.duration-2000;
        // A preview clip is never a substitute for the full song; skip it rather than quietly playing 试听.
        if(partial)throw new IOException("汽水只提供约 "+Math.round(clip)+" 秒试听，已跳过。");
        for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);if(row==null)continue;
            JSONObject meta=obj(row,"video_meta");
            String codec=meta==null?"":meta.optString("format",meta.optString("codec"));
            int bitrate=meta==null?0:meta.optInt("bitrate",0);
            String candidate=row.optString("main_url","");
            if(publicMedia(candidate))choices.add(new Media(candidate,MEDIA_HEADERS_QS,"",
                "flac".equalsIgnoreCase(codec)?StreamQuality.FLAC:StreamQuality.fromBitrate(bitrate)));
        }
        if(choices.isEmpty())throw new IOException("汽水音频地址不在允许的公网范围。");
        return choices;
    }
    /** Domain names are left to the player: a proxy/fake-IP resolver would otherwise look private. */
    static boolean publicMedia(String value){
        try{
            URI uri=URI.create(value==null?"":value);
            String host=uri.getHost(),scheme=uri.getScheme()==null?"":uri.getScheme().toLowerCase(java.util.Locale.ROOT);
            if(!("https".equals(scheme)||"http".equals(scheme))||uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443&&uri.getPort()!=80)||host==null||uri.getFragment()!=null)return false;
            if(host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}|\\[.*\\]")){
                for(java.net.InetAddress ip:java.net.InetAddress.getAllByName(host))if(!PublicHttps.publicAddress(ip))return false;
            }
            return true;
        }catch(Exception e){return false;}
    }
    static String lyric(Library.Track track)throws IOException,JSONException{return lyrics(track,"").original;}
    static String timeLyrics(String value){
        if(value.isEmpty()||value.length()>90000)return "";
        if(Pattern.compile("(?m)^\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]").matcher(value).find())return value;
        Pattern timed=Pattern.compile("^\\[(\\d{1,8}),\\d{1,8}\\](.*)$");
        StringBuilder result=new StringBuilder();
        for(String line:value.split("\\r?\\n")){
            Matcher m=timed.matcher(line);if(!m.matches())continue;
            long ms=Long.parseLong(m.group(1));
            String body=m.group(2).replaceAll("<\\d+,\\d+,\\d+>","").trim();if(body.isEmpty())continue;
            result.append(String.format(Locale.ROOT,"[%02d:%02d.%03d]",ms/60000,(ms/1000)%60,ms%1000)).append(body).append('\n');
        }
        return result.toString().trim();
    }
    /** 汽水曲目常把合作歌手放在 related_info.artist_links，base_info 里没有 singer_list。 */
    static String qsArtists(JSONObject row){
        String direct=TrackCredits.names(row,"singer_list","singers","singer","artists","ar","artist");
        if(!direct.isEmpty())return direct;
        JSONObject related=obj(row,"related_info");
        JSONArray links=related==null?null:related.optJSONArray("artist_links");
        StringBuilder out=new StringBuilder();
        for(int i=0;links!=null&&i<links.length()&&out.length()<100;i++){
            JSONObject item=links.optJSONObject(i);if(item==null)continue;
            String name=Library.label(item.optString("name",item.optString("simple_display_name")),"",40);
            if(name.isEmpty())continue;
            if(out.length()>0)out.append(" / ");
            out.append(name);
        }
        return out.toString();
    }
    /** 汽水歌单封面可能在 display_info.cover_url、专辑 url_cover 或 related_info.album_link。 */
    static String qsCover(JSONObject row){
        if(row==null)return "";
        JSONObject display=obj(row,"display_info");if(display==null)display=obj(row,"displayInfo");
        JSONObject cover=display==null?null:obj(display,"cover_url");
        if(cover==null)cover=obj(row,"url_cover");
        if(cover==null){JSONObject album=obj(row,"album");if(album!=null)cover=obj(album,"url_cover");}
        if(cover==null){JSONObject related=obj(row,"related_info");JSONObject album=related==null?null:obj(related,"album_link");if(album!=null)cover=obj(album,"url_cover");}
        return qsImage(cover);
    }
    static JSONObject obj(JSONObject object,String key){return object==null?null:object.optJSONObject(key);}
    static Library.Track track(String platform,JSONObject row){
        if(row==null||!songId(row.optString("id")))return null;
        String title=Library.label(row.optString("name"),"",160);
        if(title.isEmpty())return null;
        String artist=QS.equals(platform)?qsArtists(row):TrackCredits.names(row,"ar","artists","artist");
        int duration=Math.max(0,row.optInt("duration",row.optInt("dt",0)));
        JSONObject album=obj(row,"album");if(album==null)album=obj(row,"al");
        String art=QS.equals(platform)?qsCover(row):"";
        if(art.isEmpty()&&album!=null){
            if(WY.equals(platform))art=album.optString("picUrl","").replaceFirst("^http://","https://");
            else{
                JSONObject cover=obj(album,"url_cover");
                JSONArray urls=cover==null?null:cover.optJSONArray("urls");
                if(urls!=null&&urls.length()>0){String base=urls.optString(0),uri=cover.optString("uri"),prefix=cover.optString("template_prefix");
                    if(base.endsWith("/")&&!uri.isEmpty()&&!prefix.isEmpty())art=base+uri+"~"+prefix+"-image.webp";else art=base;}
            }
        }
        try{art=PublicHttps.parse(art,null).toASCIIString();}catch(IOException e){art="";}
        return Library.networkTrack(platform,row.optString("id"),title,artist.isEmpty()?"未知歌手":artist,duration).withArtwork(art);
    }
    /** A 401/403 from the platform: the difference between "session is gone" and "network is down". */
    static final class Rejected extends IOException{Rejected(String message){super(message);}}
    static String enc(String text)throws IOException{return URLEncoder.encode(text,"UTF-8");}
    static JSONObject postWithHeaders(String platform,String route,String session,String body,int max,String userAgent,java.util.Map<String,String> headers)throws IOException,JSONException{
        return postWithHeaders(platform,route,session,body,max,userAgent,headers,()->true);
    }
    static JSONObject postWithHeaders(String platform,String route,String session,String body,int max,String userAgent,java.util.Map<String,String> headers,java.util.function.BooleanSupplier permitted)throws IOException,JSONException{
        if(!accountPlatform(platform)||route==null||!route.startsWith("/luna/"))throw new IOException("平台请求类型无效。");
        if(!permitted.getAsBoolean())throw new IOException("请求授权已变更。");
        HttpsURLConnection c=connection(URI.create(site(platform)+route),"application/json",session,userAgent);
        if(headers!=null)for(java.util.Map.Entry<String,String> e:headers.entrySet()){
            if(e.getKey()!=null&&e.getValue()!=null&&!e.getValue().isEmpty())c.setRequestProperty(e.getKey(),e.getValue());
        }
        try{
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            byte[] payload=body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(payload.length);
            if(!permitted.getAsBoolean())throw new IOException("请求授权已变更。");
            try(java.io.OutputStream out=c.getOutputStream()){
                if(!permitted.getAsBoolean())throw new IOException("请求授权已变更。");
                out.write(payload);
            }
            int code=c.getResponseCode();
            if(code==401||code==403)throw new Rejected("平台拒绝访问，可能需要重新登录或该资源不可读取。");
            if(code!=200)throw new IOException("平台接口返回 HTTP "+code+"。");
            try(InputStream in=c.getInputStream()){return new JSONObject(new String(LyricsLookup.readBounded(in,max),StandardCharsets.UTF_8));}
        }finally{c.disconnect();}
    }
    static JSONObject post(String platform,String route,String session,String body,int max)throws IOException,JSONException{
        return post(platform,route,session,body,max,null);
    }
    static JSONObject post(String platform,String route,String session,String body,int max,String userAgent)throws IOException,JSONException{
        if(!accountPlatform(platform)||route==null||!route.startsWith("/luna/"))throw new IOException("平台请求类型无效。");
        HttpsURLConnection c=connection(URI.create(site(platform)+route),"application/json",session,userAgent);
        try{
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            byte[] payload=body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(payload.length);
            try(java.io.OutputStream out=c.getOutputStream()){out.write(payload);}
            int code=c.getResponseCode();
            if(code==401||code==403)throw new Rejected("平台拒绝访问，可能需要重新登录或该资源不可读取。");
            if(code!=200)throw new IOException("平台接口返回 HTTP "+code+"。");
            try(InputStream in=c.getInputStream()){return new JSONObject(new String(LyricsLookup.readBounded(in,max),StandardCharsets.UTF_8));}
        }finally{c.disconnect();}
    }
    static JSONObject get(String platform,String route,String session,int max)throws IOException,JSONException{
        return get(platform,route,session,max,null);
    }
    static JSONObject get(String platform,String route,String session,int max,String userAgent)throws IOException,JSONException{
        if(!accountPlatform(platform)||route==null||!route.startsWith("/api/")&&!route.startsWith("/luna/"))throw new IOException("平台请求类型无效。");
        URI uri=URI.create(site(platform)+route);
        HttpsURLConnection c=connection(uri,"application/json",session,userAgent);
        try{
            int code=c.getResponseCode();
            if(code==401||code==403)throw new Rejected("平台拒绝访问，可能需要重新登录或该资源不可读取。");
            if(code!=200)throw new IOException("平台接口返回 HTTP "+code+"。");
            try(InputStream in=c.getInputStream()){return new JSONObject(new String(LyricsLookup.readBounded(in,max),StandardCharsets.UTF_8));}
        }finally{c.disconnect();}
    }
    private static HttpsURLConnection connection(URI uri,String accept,String session)throws IOException{
        return connection(uri,accept,session,null);
    }
    private static HttpsURLConnection connection(URI uri,String accept,String session,String userAgent)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
        c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setConnectTimeout(6500);c.setReadTimeout(8500);
        String ua=userAgent==null||userAgent.isEmpty()?"Mozilla/5.0 (Linux; Android 14) Tingyu/0.1.5":userAgent;
        c.setRequestProperty("Accept",accept);c.setRequestProperty("User-Agent",ua);
        if(session!=null&&!session.isEmpty())c.setRequestProperty("Cookie",session);
        return c;
    }
}
