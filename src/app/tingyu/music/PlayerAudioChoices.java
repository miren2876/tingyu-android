package app.tingyu.music;

import org.json.JSONObject;

/** Media outcomes are distinct from the preference or source that was requested. */
final class PlayerAudioChoices {
    static final class Frame {
        final String id,run,status,source,tier,message,artwork;
        final long duration;
        Frame(JSONObject value){
            id=value.optString("id");run=value.optString("playbackRun");status=value.optString("status");
            source=value.optString("audioSource");tier=value.optString("quality");artwork=value.optString("sourceCover");
            message=value.optString("error");duration=value.optLong("duration",0);
        }
        boolean same(Frame next){return matches(id,run,next.id,next.run);}
    }
    static boolean matches(String id,String run,String latestId,String latestRun){return !id.isEmpty()&&id.equals(latestId)&&run.equals(latestRun);}
    static boolean online(Library.Track track){return track!=null&&(PlatformCatalog.isReference(track)||"script".equals(track.kind));}
    static String optionKey(String actual){return actual.startsWith("lx:")?"lx":actual;}
    static boolean preparedChoice(String requested,String actual){return !requested.isEmpty()&&requested.equals(optionKey(actual));}
    static String pluginId(String key){
        String[] parts=key.split(":",3);return parts.length>1&&(parts[0].equals("mf")||parts[0].equals("lx"))&&SourcePlugins.scriptId(parts[1])?parts[1]:"";
    }
    private static String provider(String code){String kind=PlatformBrowse.kind(code);return PlatformCatalog.valid(kind)?PlatformCatalog.name(kind):"";}
    static String sourceName(String key,String plugin){
        if(key.equals("local"))return "本地音频";
        if(key.equals("direct")||key.equals("url"))return "导入音源";
        if(key.equals("audius"))return "Audius";
        if(key.equals("lx")||key.startsWith("lx:")){
            String[] parts=key.split(":",3);String platform=parts.length==3?provider(parts[2]):"";
            if(!plugin.isEmpty())return "落雪 · "+plugin;String name=platform.isEmpty()?"洛雪":platform;return name;
        }
        if(key.startsWith("mf:"))return plugin.isEmpty()?"MusicFree":plugin;
        return key.startsWith("native:")?provider(key.substring(7)):"";
    }
    static String sourceLabel(Frame frame,Library.Track track,String plugin){
        String name=sourceName(frame.source,plugin);if(!name.isEmpty())return name;
        if(track==null)return "选择音源";
        if("loading".equals(frame.status))return "正在解析音源";
        if(online(track)||"cached".equals(track.kind))return "音源未确认";
        if("demo".equals(track.kind))return "内置试听";
        if("audius".equals(track.kind))return "Audius";
        return "url".equals(track.kind)?"导入音源":"本地音频";
    }
    static String qualityLabel(String tier){if(tier!=null&&tier.matches("[0-9]{1,4}k"))return tier;StreamQuality actual=StreamQuality.fromKey(tier);return actual==StreamQuality.UNKNOWN?"待识别":actual.label;}
    static String preferenceLabel(String mode){return "auto".equals(mode)?"自动优先较高音质":StreamQuality.target(mode).label;}
}
