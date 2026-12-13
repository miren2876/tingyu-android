package app.tingyu.music;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;

/** First-party playback protocols; the sampler supplies identity and observed timing. */
final class PlatformReportWire {
    private static final String WY_ROUTE="/eapi/feedback/weblog";
    private static final String WY_UA="Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/134.0 Safari/537.36";
    private static final String QQ_UA=QqMusic.BROWSER_UA;
    private static final String BYTE_STATS="https://mcs.zijieapi.com/v1/json";
    private PlatformReportWire(){}

    static String cookie(String session,String field){
        for(String pair:session.split(";")){
            String item=pair.trim();if(item.startsWith(field+"="))return item.substring(field.length()+1);
        }
        return "";
    }
    static String recent(String id){
        if(!PlatformCatalog.songId(id))throw new IllegalArgumentException("Invalid track ID");
        return "{\"media\":[{\"id\":\""+id+"\",\"type\":\"track\"}]}";
    }
    static String sodaCount(String id)throws Exception{
        JSONObject item=new JSONObject().put("action_type","play").put("item_id",id).put("item_type","track")
            .put("queue_type","").put("scene_name","").put("sub_queue_type","").put("is_collected",false).put("need_report_feed",false).put("feed_request_id","").put("is_listen_video",false);
        return new JSONObject().put("actions",new JSONArray().put(item)).toString();
    }

    static JSONObject neteasePayload(PlayReporting.Event event,JSONObject header)throws Exception{
        boolean end=event.phase==PlayReporting.END;
        JSONObject item=new JSONObject().put("id",event.track.id).put("type","song").put("mainsite","1").put("mainsiteWeb","1").put("content","id=");
        if(end)item.put("download",0).put("end",event.completed?"playend":"interrupt").put("sourceId","")
            .put("time",event.playedMs/1000).put("wifi",0).put("source","list");
        JSONObject log=new JSONObject().put("action",end?"play":"startplay").put("json",item);
        return new JSONObject().put("header",header).put("logs",new JSONArray().put(log).toString()).put("e_r",false);
    }
    static boolean netease(PlayReporting.Event event,String session,String installation,BooleanSupplier authorized)throws Exception{
        String music=cookie(session,"MUSIC_U"),csrf=cookie(session,"__csrf");
        if(music.isEmpty())throw new IOException("Missing verified session");
        // This first-party EAPI route uses the desktop playback envelope; keep the install ID stable.
        JSONObject header=new JSONObject().put("os","osx").put("osver","14.5").put("appver","3.1.10.5100")
            .put("versioncode","140").put("deviceId",installation).put("channel","netease").put("__csrf",csrf).put("MUSIC_U",music)
            .put("requestId",System.currentTimeMillis()+String.valueOf(java.util.concurrent.ThreadLocalRandom.current().nextInt(1000,10000)));
        JSONObject payload=neteasePayload(event,header);
        // Mirror the EAPI envelope; unrelated cookie fields are not part of the reporting request.
        StringBuilder reportingCookie=new StringBuilder();
        for(java.util.Iterator<String> keys=header.keys();keys.hasNext();){
            String field=keys.next();
            if(reportingCookie.length()>0)reportingCookie.append("; ");
            reportingCookie.append(PlatformCatalog.enc(field)).append('=').append(PlatformCatalog.enc(JSONObject.quote(header.getString(field))));
        }
        String decoded=exchange("https://clientlog.music.163.com"+WY_ROUTE,"params="+eapi(payload.toString()),
            "application/x-www-form-urlencoded",WY_UA,reportingCookie.toString(),"https://music.163.com/",true,authorized);
        if(decoded==null||decoded.isEmpty())return false;
        int code=new JSONObject(decoded).optInt("code",-1);
        if(code>=0&&code!=0&&code!=200)throw new IOException("Platform refused playback report");
        return code==0||code==200;
    }
    static String eapi(String payload)throws Exception{
        String normalized="/api/feedback/weblog";
        String hash=hex(MessageDigest.getInstance("MD5").digest(("nobody"+normalized+"use"+payload+"md5forencrypt").getBytes(StandardCharsets.UTF_8)));
        String frame=normalized+"-36cd479b6b5-"+payload+"-36cd479b6b5-"+hash;
        Cipher cipher=Cipher.getInstance("AES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE,new SecretKeySpec("e82ckenh8dichen8".getBytes(StandardCharsets.US_ASCII),"AES"));
        return hex(cipher.doFinal(frame.getBytes(StandardCharsets.UTF_8)));
    }
    private static String hex(byte[] bytes){
        StringBuilder out=new StringBuilder(bytes.length*2);for(byte b:bytes)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();
    }

    static String qqSecondsUrl(String account,String songId,String install,PlayReporting.Event event)throws IOException{
        return "https://stat6.y.qq.com/pc/fcgi-bin/cgi_music_webreport.fcg?Count=1&Fqq="+PlatformCatalog.enc(account)
            +"&Fguid="+PlatformCatalog.enc(install)+"&Ffromtag1=10050&Ffromtag2="+songId+"&Fsong_id="+songId
            +"&Fplay_time="+(event.playedMs/1000)+"&Fstart_time="+event.startedAt+"&Ftype=3&Fversion=1&Fid1=0";
    }
    static JSONObject qqStarted(String account,String songId,PlayReporting.Event event)throws Exception{
        JSONObject common=new JSONObject().put("_appid","qqmusic").put("_uid",account).put("_platform",11)
            .put("_os","pc").put("_app","pc").put("_account_source","0").put("_opertime",event.startedAt);
        JSONObject point=new JSONObject().put("cmd","25").put("int1",3).put("int2",Long.parseLong(songId))
            .put("int3",0).put("int4",0).put("str2","PC").put("str3","other")
            .put("str6",System.currentTimeMillis()+String.valueOf(java.util.concurrent.ThreadLocalRandom.current().nextInt(100000000,1000000000)));
        return new JSONObject().put("common",common).put("items",new JSONArray().put(point));
    }
    static void qq(PlayReporting.Event event,String account,String songId,String installation,BooleanSupplier authorized)throws Exception{
        if(!songId.matches("[1-9][0-9]{0,17}")||!account.matches("[1-9][0-9]{0,12}"))throw new IOException("Unverified QQ identifiers");
        if(event.phase==PlayReporting.START)exchange("https://stat6.y.qq.com/sdk/fcgi-bin/sdk.fcg",qqStarted(account,songId,event).toString(),
            "application/json; charset=utf-8",QQ_UA,"","https://y.qq.com/",false,authorized);
        else if(event.phase==PlayReporting.END)exchange(qqSecondsUrl(account,songId,installation,event),null,"",QQ_UA,"","https://y.qq.com/",false,authorized);
    }

    private static JSONObject sodaEvent(String event,JSONObject fields)throws Exception{
        return new JSONObject().put("event",event).put("params",fields.toString()).put("time",System.currentTimeMillis()/1000);
    }
    private static JSONObject sodaMedia(String id)throws Exception{
        return new JSONObject().put("group_type","track").put("group_id",id).put("media_type","track");
    }
    static JSONObject sodaStatistics(PlayReporting.Event event,String account,String device,String osVersion)throws Exception{
        JSONArray events=new JSONArray();String id=event.track.id;
        if(event.phase==PlayReporting.START)events.put(sodaEvent("audio_play",sodaMedia(id)));
        else if(event.phase==PlayReporting.PROGRESS)events.put(sodaEvent("player_metrics",sodaMedia(id).put("type","progressed")
            .put("extra_data",String.format(Locale.ROOT,"%.3f",event.positionMs/1000.0)).put("duration",event.durationMs/1000.0)));
        else{
            String reason=event.completed?"finished":"change_queue";
            double ratio=event.durationMs>0?Math.min(1.0,event.playedMs/(double)event.durationMs):0;
            events.put(sodaEvent("audio_over",sodaMedia(id).put("duration",event.playedMs).put("duration_pct",ratio).put("audio_over_status",reason)));
            events.put(sodaEvent("audio_finish",sodaMedia(id).put("duration",event.playedMs).put("duration_pct",ratio).put("audio_finish_status",reason)));
            events.put(sodaEvent("player_metrics",sodaMedia(id).put("type","finish").put("cost",event.playedMs).put("duration",event.durationMs/1000.0)));
        }
        JSONObject user=new JSONObject().put("user_unique_id",device).put("user_type",12).put("user_id",account)
            .put("user_is_auth",true).put("user_is_login",true).put("device_id",device);
        JSONObject custom=new JSONObject().put("pc_channel","official").put("background_type","foreground").put("is_playing",event.phase==PlayReporting.END?0:1).put("user_login_status",1);
        JSONObject header=new JSONObject().put("app_id","386088").put("app_channel","official").put("channel","official").put("pc_channel","official")
            .put("app_version","3.8.0").put("os_name","android").put("os_version",osVersion).put("custom",custom.toString());
        return new JSONObject().put("caller","luna.desktop.client").put("user",user).put("header",header).put("events",events);
    }
    static void sodaStatistics(PlayReporting.Event event,String account,String device,String osVersion,BooleanSupplier authorized)throws Exception{
        if(!PlatformCatalog.songId(account)||!device.matches("[0-9]{10,20}"))throw new IOException("Unverified Qishui identifiers");
        String body=sodaStatistics(event,account,device,osVersion).toString();
        Map<String,String> headers=new LinkedHashMap<>();headers.put("X-SS-STUB",hex(MessageDigest.getInstance("MD5").digest(body.getBytes(StandardCharsets.UTF_8))).toUpperCase(Locale.ROOT));
        exchange(BYTE_STATS,body,"application/json; charset=utf-8","Tingyu/0.2.5 (Android)","","",false,authorized,headers);
    }

    private static String exchange(String url,String body,String type,String agent,String session,String referer,boolean json,BooleanSupplier authorized)throws Exception{
        return exchange(url,body,type,agent,session,referer,json,authorized,java.util.Collections.emptyMap());
    }
    private static String exchange(String url,String body,String type,String agent,String session,String referer,boolean json,BooleanSupplier authorized,Map<String,String> extra)throws Exception{
        if(!authorized.getAsBoolean())return null;
        URI uri=URI.create(url);String host=uri.getHost();
        if(!"https".equals(uri.getScheme())||uri.getRawUserInfo()!=null||uri.getPort()!=-1||
            !java.util.Arrays.asList("clientlog.music.163.com","stat6.y.qq.com","mcs.zijieapi.com").contains(host))throw new IOException("Invalid reporting endpoint");
        if(!session.isEmpty()&&!"clientlog.music.163.com".equals(host))throw new IOException("Refusing unrelated session data");
        HttpsURLConnection conn=(HttpsURLConnection)uri.toURL().openConnection();
        try{
            conn.setUseCaches(false);conn.setInstanceFollowRedirects(false);conn.setConnectTimeout(5500);conn.setReadTimeout(6500);
            conn.setRequestProperty("User-Agent",agent);
            if(!session.isEmpty())conn.setRequestProperty("Cookie",session);
            if(!referer.isEmpty())conn.setRequestProperty("Referer",referer);
            for(Map.Entry<String,String> h:extra.entrySet())conn.setRequestProperty(h.getKey(),h.getValue());
            if(!authorized.getAsBoolean())return null;
            if(body!=null){
                byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setFixedLengthStreamingMode(bytes.length);conn.setRequestProperty("Content-Type",type);
                try(java.io.OutputStream out=conn.getOutputStream()){out.write(bytes);}
            }
            int status=conn.getResponseCode();
            if(status<200||status>=300)throw new IOException("Reporting status "+status);
            if(!json)return "";
            try(java.io.InputStream in=conn.getInputStream()){return new String(LyricsLookup.readBounded(in,128*1024),StandardCharsets.UTF_8);}
        }finally{conn.disconnect();}
    }
}
