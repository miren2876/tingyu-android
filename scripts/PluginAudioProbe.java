package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.JSONObject;

/** Opt-in live check: the Android host's Java DTO, probe, downloader and decoder, without MediaPlayer. */
public final class PluginAudioProbe {
    public static void main(String[] args)throws Exception{
        boolean passed=true;
        for(String arg:args)try{check(Paths.get(arg));}catch(Exception e){
            passed=false;System.err.println(Paths.get(arg).getFileName()+": "+e.getClass().getSimpleName()+" "+PublicHttps.message(e,"probe failed"));
        }
        if(!passed)System.exit(1);
    }
    static void check(Path report)throws Exception{
        JSONObject value=new JSONObject(new String(Files.readAllBytes(report),StandardCharsets.UTF_8));
        JSONObject item=value.getJSONObject("item");
        Library.Track track=SourcePlugins.describe("qa-"+value.getString("name"),item);
        if(track.artwork.isEmpty()||!track.coverPath().startsWith("cover/"))throw new IOException("artwork not bound to track");
        if("music".equals(value.getString("type"))){
            JSONObject matched=MusicFreeMatch.best(track.title,track.artist,track.duration/1000,value.getJSONArray("rows"),false);
            if(matched==null||!item.getString("id").equals(matched.optString("id")))throw new IOException("wrong recording match");
        }
        PlaybackResolver.Candidate candidate=PlaybackResolver.inspectResult("mf:qa",value.getJSONObject("media"),track.id);
        if(candidate==null)throw new IOException("Java resolver rejected plugin media");
        Map<String,String> headers=new HashMap<>();
        JSONObject sent=new JSONObject(candidate.headers);
        for(Iterator<String> keys=sent.keys();keys.hasNext();){String name=keys.next();headers.put(name,sent.getString(name));}
        PluginHttp.Reply reply=PluginHttp.request(candidate.url,"GET",headers,"",null,30000,120*1024*1024);
        if(!reply.complete())throw new IOException("incomplete audio response (HTTP "+reply.status+")");
        byte[] audio=candidate.cek==null?reply.bytes:QishuiAudio.decryptInPlace(reply.bytes,candidate.cek);
        String base=report.getFileName().toString().replaceFirst("\\.json$","");
        Files.write(report.resolveSibling(base+".audio"),audio);
        String host=PublicHttps.parse(track.artwork,null).getHost().toLowerCase(Locale.ROOT);
        PublicHttps.Data cover=PublicHttps.get(track.artwork,Collections.singleton(host),3*1024*1024,"image/*");
        if(cover.bytes.length==0||cover.type==null||!cover.type.startsWith("image/"))throw new IOException("cover response was not an image");
        Files.write(report.resolveSibling(base+".img"),cover.bytes);
        JSONObject view=new JSONObject().put("track",track.json(false,false)).put("tier",candidate.tier.key)
            .put("mime",audio.length>8&&audio[4]=='f'&&audio[5]=='t'&&audio[6]=='y'&&audio[7]=='p'?"audio/mp4":String.valueOf(reply.headers.get("content-type")))
            .put("coverMime",cover.type).put("encrypted",candidate.cek!=null);
        Files.write(report.resolveSibling(base+".view.json"),view.toString().getBytes(StandardCharsets.UTF_8));
        System.out.printf("PASS Java %s %s / %s %d ms, tier=%s, decoded CENC=%s, artwork=%d B%n",base,track.title,track.artist,track.duration,candidate.tier.key,candidate.cek!=null,cover.bytes.length);
    }
}
