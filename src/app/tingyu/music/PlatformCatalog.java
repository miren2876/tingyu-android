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
    static final String WY="netease", QS="qishui", WY_SITE="https://music.163.com", QS_SITE="https://api.qishui.com";
    static final int MAX_TRACKS=500;
    private static final Pattern LINK=Pattern.compile("https?://[^\\s，。！）】<>\"']{1,560}",Pattern.CASE_INSENSITIVE);
    private static final Pattern PLAYLIST_ID=Pattern.compile("(?:[?&](?:id|playlist_id)=|/playlist/(?:detail/)?)([0-9]{1,22})(?=[^0-9]|$)",Pattern.CASE_INSENSITIVE);
    private PlatformCatalog(){}
    static boolean valid(String platform){return WY.equals(platform)||QS.equals(platform);}
    static boolean songId(String id){return id!=null&&id.matches("[1-9][0-9]{0,21}");}
    static boolean isReference(Library.Track t){return t!=null&&valid(t.kind);}
    static String name(String platform){return QS.equals(platform)?"汽水音乐":"网易云音乐";}
    static String site(String platform){return QS.equals(platform)?QS_SITE:WY_SITE;}
    static String songPage(Library.Track ref)throws IOException{
        if(!isReference(ref)||!songId(ref.source))throw new IOException("没有可打开的原平台曲目。");
        return QS.equals(ref.kind)?"https://qishui.douyin.com/track/"+ref.source:WY_SITE+"/song?id="+ref.source;
    }
    static String sharePlatform(String host){
        String h=host==null?"":host.toLowerCase(Locale.ROOT);
        if(h.equals("music.163.com")||h.equals("y.music.163.com")||h.equals("163cn.tv")||h.equals("music.163cn.tv"))return WY;
        if(h.equals("qishui.douyin.com")||h.equals("api.qishui.com")||h.equals("www.qishui.com")||h.equals("qishui.com")||h.equals("v.douyin.com"))return QS;
        return "";
    }
    static String idInLink(URI uri){
        String tail=uri.getRawPath()+(uri.getRawQuery()==null?"":"?"+uri.getRawQuery())+(uri.getRawFragment()==null?"":"#"+uri.getRawFragment());
        if(tail==null||!tail.toLowerCase(Locale.ROOT).contains("playlist"))return "";
        Matcher m=PLAYLIST_ID.matcher(tail);
        return m.find()&&songId(m.group(1))?m.group(1):"";
    }
    private static URI shareUri(String raw)throws IOException{
        try{
            URI uri=URI.create(raw);
            if(uri.getUserInfo()!=null||(uri.getPort()!=-1&&uri.getPort()!=443)||sharePlatform(uri.getHost()).isEmpty()||!"https".equalsIgnoreCase(uri.getScheme()))throw new IllegalArgumentException();
            return uri;
        }catch(IllegalArgumentException e){throw new IOException("仅支持网易云、汽水或 Audius 的 HTTPS 歌单分享链接。");}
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
        if(WY.equals(platform)){
            // n 是「返回多少条曲目摘要」，n=1 会让歌单只剩一首；取全量（上限 1000）。
            JSONObject response=get(platform,"/api/v6/playlist/detail?id="+id+"&n=1000&s=0",session,4*1024*1024);
            Diagnostics.log("playlist","请求歌单 id="+id+" n=1000");
            JSONObject list=response.optJSONObject("playlist");
            if(list==null)throw new IOException("网易云没有返回该歌单，可能是私密或已删除。");
            JSONArray summaries=list.optJSONArray("tracks"), all=list.optJSONArray("trackIds");
            LinkedHashMap<String,Library.Track> loaded=new LinkedHashMap<>();
            List<String> order=new ArrayList<>(), missing=new ArrayList<>();
            for(int i=0;summaries!=null&&i<summaries.length();i++){
                Library.Track t=track(platform,summaries.optJSONObject(i));if(t!=null)loaded.put(t.source,t);
            }
            for(int i=0;all!=null&&i<Math.min(limit,all.length());i++){
                JSONObject row=all.optJSONObject(i);String key=row==null?"":row.optString("id");
                if(songId(key))order.add(key);
            }
            int declared=list.optInt("trackCount",0);
            Diagnostics.log("playlist","摘要 "+(summaries==null?0:summaries.length())+" trackIds "+(all==null?0:all.length())+" 声明 "+declared);
            // 有的歌单只回一条摘要、trackIds 也缺：退回官方 track/all 接口把整张歌单拉全。
            // 摘要可能只回 20 条（接口默认），少于歌单声明的总数就用 track/all 补齐。
            // 接口默认只回 20 条摘要；声明数缺失时也按「不超过 20 条」判定为可能被截断。
            if(order.size()>0&&(declared>order.size()||order.size()<=20)){
                try{
                    JSONObject full=get(platform,"/api/v6/playlist/track/all?id="+id+"&limit="+limit+"&offset=0",session,4*1024*1024);
                    JSONArray songs=full.optJSONArray("songs");
                    if(songs!=null&&songs.length()>0){
                        order.clear();
                        for(int i=0;i<songs.length()&&i<limit;i++){
                            JSONObject row=songs.optJSONObject(i);
                            Library.Track t=track(platform,row);
                            if(t!=null&&!order.contains(t.source)){loaded.put(t.source,t);order.add(t.source);}
                        }
                        Diagnostics.log("playlist","track/all 补全 "+order.size()+" 首（声明 "+declared+"）");
                    }
                }catch(Exception e){Diagnostics.log("playlist","track/all 兜底失败: "+e.getMessage());}
            }
            if(order.isEmpty())order.addAll(loaded.keySet());
            for(String key:order)if(!loaded.containsKey(key))missing.add(key);
            Diagnostics.log("playlist","缺详情 "+missing.size()+" / 顺序 "+order.size());
            // 每 40 首一批，串行跑 200 首要往返 6 次；并发 3 路把歌单打开时间压到原来的三分之一。
            java.util.List<java.util.concurrent.Future<JSONArray>> pending=new java.util.ArrayList<>();
            for(int start=0;start<missing.size();start+=40){
                final String ids="["+String.join(",",missing.subList(start,Math.min(missing.size(),start+40)))+"]";
                final String sessionArg=session;
                try{
                    pending.add(DETAIL_POOL.submit(() -> get(platform,"/api/song/detail?ids="+enc(ids),sessionArg,4*1024*1024).optJSONArray("songs")));
                }catch(RuntimeException e){
                    Diagnostics.log("playlist","批次提交失败: "+e);
                }
            }
            Diagnostics.log("playlist","已提交 "+pending.size()+" 批详情请求（缺 "+missing.size()+"）");
            int failedBatches=0;
            for(java.util.concurrent.Future<JSONArray> future:pending){
                JSONArray batch=null;
                // 某一批详情取不到不该让整个歌单失败：先记下来，能读多少显示多少。
                try{batch=future.get();}
                catch(java.util.concurrent.ExecutionException e){failedBatches++;
                    Throwable cause=e.getCause();
                    Diagnostics.log("playlist","详情批失败: "+(cause==null?e.toString():cause.getMessage()));
                }
                catch(InterruptedException e){Thread.currentThread().interrupt();break;}
                if(batch==null)continue;
                int added=0;for(int i=0;i<batch.length();i++){Library.Track t=track(platform,batch.optJSONObject(i));if(t!=null){loaded.put(t.source,t);added++;}}
                Diagnostics.log("playlist","详情批 "+batch.length()+" 条 → 新增 "+added+"（累计 "+loaded.size()+"）");
            }
            if(failedBatches>0)Diagnostics.log("playlist","网易云歌单有 "+failedBatches+" 批详情失败，已用摘要兜底");
            // 并发批失败通常是限流，改成串行补一次，能补多少补多少。
            if(failedBatches>0){
                for(int start=0;start<missing.size();start+=40){
                    List<String> chunk=new ArrayList<>();
                    for(int i=start;i<Math.min(missing.size(),start+40);i++){String key=missing.get(i);if(!loaded.containsKey(key))chunk.add(key);}
                    if(chunk.isEmpty())continue;
                    try{
                        JSONArray batch2=get(platform,"/api/song/detail?ids="+enc("["+String.join(",",chunk)+"]"),session,4*1024*1024).optJSONArray("songs");
                        if(batch2!=null)for(int i=0;i<batch2.length();i++){Library.Track t=track(platform,batch2.optJSONObject(i));if(t!=null)loaded.put(t.source,t);}
                    }catch(Exception e){
                        Diagnostics.log("playlist","详情串行补取失败: "+e.getMessage());
                        break;
                    }
                }
            }
            // 详情补全失败的曲目，退回歌单自带的摘要行（通常也带歌名、歌手、封面）。
            for(int i=0;summaries!=null&&i<summaries.length();i++){
                Library.Track t=track(platform,summaries.optJSONObject(i));
                if(t!=null&&!loaded.containsKey(t.source))loaded.put(t.source,t);
            }
            // 详情补全失败会只剩摘要那几条：用 track/all 再补一次，尽量凑齐。
            if(!order.isEmpty()&&loaded.size()<order.size()){
                try{
                    JSONObject full=get(platform,"/api/v6/playlist/track/all?id="+id+"&limit="+limit+"&offset=0",session,4*1024*1024);
                    JSONArray songs=full.optJSONArray("songs");
                    if(songs!=null)for(int i=0;i<songs.length()&&i<limit;i++){
                        Library.Track t=track(platform,songs.optJSONObject(i));
                        if(t!=null)loaded.put(t.source,t);
                    }
                    Diagnostics.log("playlist","track/all 补齐后 "+loaded.size()+"/"+order.size());
                }catch(Exception e){Diagnostics.log("playlist","track/all 补齐失败: "+e.getMessage());}
            }
            List<Library.Track> rows=new ArrayList<>();for(String key:order)if(loaded.containsKey(key))rows.add(loaded.get(key));
            if(rows.isEmpty())throw new IOException("网易云没有返回可读取的曲目，请稍后重试。");
            int total=Math.max(list.optInt("trackCount",0),all==null?loaded.size():all.length());
            Diagnostics.log("playlist","载入 "+rows.size()+" 首 / 声明 "+total+" (摘要 "+(summaries==null?0:summaries.length())+" trackIds "+(all==null?0:all.length())+")");
            if(rows.size()<=1){
                String raw=response.toString();
                Diagnostics.log("playlist","响应片段 "+(raw.length()>320?raw.substring(0,320)+"…":raw));
            }
            return new AudiusCatalog.Result(Library.label(list.optString("name"),"网易云歌单",100),rows,Math.max(0,total-rows.size())).withCover(list.optString("coverImgUrl"));
        }
        LinkedHashMap<String,Library.Track> rows=new LinkedHashMap<>();
        String cursor="", title="汽水歌单", cover="", sid=String.valueOf(System.currentTimeMillis());int total=0, omitted=0;
        for(int page=0;page<30&&rows.size()<limit;page++){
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
    static String artUrl(String raw){
        try{return PublicHttps.parse(raw==null?"":raw.replaceFirst("^http://","https://"),null).toASCIIString();}catch(IOException e){return "";}
    }
    private static String qsImage(JSONObject image){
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
        if(WY.equals(platform))return detail(WY,daily?"3779629":"3778678","",30);
        if(QS.equals(platform))return detail(QS,"7205556248284053541","",30);
        if("audius".equals(platform))return AudiusCatalog.fetch("trending","");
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
        if(!playableReference(track)||!songId(track.source))throw new IOException("当前没有得到该平台的可播授权。");
        JSONObject result=get(WY,"/api/song/enhance/player/url?ids="+enc("["+track.source+"]")+"&br="+Math.max(128000,br),session,256*1024);
        JSONArray list=result.optJSONArray("data");JSONObject row=list==null?null:list.optJSONObject(0);
        if(row==null||row.optInt("code")!=200||!track.source.equals(row.optString("id"))||!row.isNull("freeTrialInfo"))return "";
        String uri=row.optString("url","").trim();
        return approvedMedia(uri)?uri:"";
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
    static AudiusCatalog.Result search(String kind,String query)throws IOException,JSONException{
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
        JSONObject wrapper=get(WY,"/api/search/get/web?s="+enc(q)+"&type="+type+"&limit=24&offset=0","",1024*1024);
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
        return new AudiusCatalog.Result(q,tracks,0,entities);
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
        if(!isReference(track)||!songId(track.source))return new LyricText("","");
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
        Media(String url,String headers,String note){this.url=url;this.headers=headers;this.note=note;}
    }
    static Media media(Library.Track track,String session)throws IOException,JSONException{return media(track,session,"auto");}
    /** Resolves one playable URL from the owning platform; never bypasses a paid entitlement. */
    static Media media(Library.Track track,String session,String quality)throws IOException,JSONException{
        if(track==null||!songId(track.source))throw new IOException("曲目 ID 无效。");
        if(WY.equals(track.kind)){
            String url=playbackUrl(track,session,"standard".equals(quality)?128000:320000);
            // 320k 没有授权时平台会返回空；退回 128k 往往仍可播（会员/版权差异）。
            if(url.isEmpty()&&!"standard".equals(quality))url=playbackUrl(track,session,128000);
            if(url.isEmpty())throw new IOException("原平台未返回可播放的完整版。可在账号页检查登录，或从曲目菜单打开原平台。");
            return new Media(url,MEDIA_HEADERS_WY,"");
        }
        if(QS.equals(track.kind))return qishuiMedia(track,session,quality);
        throw new IOException("该来源不能由平台接口播放。");
    }
    private static Media qishuiMedia(Library.Track track,String session,String quality)throws IOException,JSONException{
        JSONObject response=get(QS,"/luna/h5/track_v2?track_id="+track.source+"&device_platform=web",session,2*1024*1024);
        JSONObject player=obj(response,"track_player");
        if(player==null)throw new IOException("汽水没有返回播放信息，该曲可能已下架或受地区限制。");
        JSONObject model;
        try{model=new JSONObject(player.optString("video_model","{}"));}catch(JSONException e){throw new IOException("汽水播放信息格式异常。");}
        JSONArray list=model.optJSONArray("video_list");
        if(list==null||list.length()==0)throw new IOException("汽水没有提供可播放的音频地址。");
        JSONObject best=null;int rate=-1;
        boolean smallest="standard".equals(quality);
        for(int i=0;i<list.length();i++){
            JSONObject row=list.optJSONObject(i);if(row==null)continue;
            JSONObject meta=obj(row,"video_meta");
            int bitrate=meta==null?0:meta.optInt("bitrate",0);
            String candidate=row.optString("main_url","");
            if(!publicMedia(candidate))continue;
            boolean better=smallest?(bitrate>0&&(rate<0||bitrate<rate)):(bitrate>rate);
            if(better){rate=bitrate;best=row;}
        }
        if(best==null)throw new IOException("汽水音频地址不在允许的公网范围。");
        double clip=model.optDouble("video_duration",0);
        boolean partial=clip>0&&track.duration>0&&clip*1000<track.duration-2000;
        return new Media(best.optString("main_url"),MEDIA_HEADERS_QS,partial?"该曲仅提供约 "+Math.round(clip)+" 秒试听，完整版需要平台会员。":"");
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
    static JSONObject obj(JSONObject object,String key){return object==null?null:object.optJSONObject(key);}
    private static Library.Track track(String platform,JSONObject row){
        if(row==null||!songId(row.optString("id")))return null;
        String title=Library.label(row.optString("name"),"",160);
        if(title.isEmpty())return null;
        String artist=TrackCredits.names(row,"ar","artists","artist");
        int duration=Math.max(0,row.optInt("duration",row.optInt("dt",0)));
        JSONObject album=obj(row,"album");if(album==null)album=obj(row,"al");
        String art="";
        if(album!=null){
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
    static JSONObject get(String platform,String route,String session,int max)throws IOException,JSONException{
        if(!valid(platform)||route==null||!route.startsWith("/api/")&&!route.startsWith("/luna/"))throw new IOException("平台请求类型无效。");
        URI uri=URI.create(site(platform)+route);
        HttpsURLConnection c=connection(uri,"application/json",session);
        try{
            int code=c.getResponseCode();
            if(code==401||code==403)throw new Rejected("平台拒绝访问，可能需要重新登录或该资源不可读取。");
            if(code!=200)throw new IOException("平台接口返回 HTTP "+code+"。");
            try(InputStream in=c.getInputStream()){return new JSONObject(new String(LyricsLookup.readBounded(in,max),StandardCharsets.UTF_8));}
        }finally{c.disconnect();}
    }
    private static HttpsURLConnection connection(URI uri,String accept,String session)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();
        c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setConnectTimeout(6500);c.setReadTimeout(8500);
        c.setRequestProperty("Accept",accept);c.setRequestProperty("User-Agent","Mozilla/5.0 (Linux; Android 14) Tingyu/0.1.5");
        if(session!=null&&!session.isEmpty())c.setRequestProperty("Cookie",session);
        return c;
    }
}
