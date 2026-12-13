package app.tingyu.music;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Regression: remembered sources reorder only within their quality tier, never across tiers. */
public final class ResolverOrderCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    private static PlaybackOrder.Step step(String provider,StreamQuality tier){return new PlaybackOrder.Step("wy","",provider,tier,"");}
    public static void main(String[] args){
        List<PlaybackOrder.Step> planned=new ArrayList<>(Arrays.asList(
            step("a",StreamQuality.FLAC),step("b",StreamQuality.FLAC),
            step("a",StreamQuality.HIGH),
            step("a",StreamQuality.STANDARD),step("c",StreamQuality.STANDARD)));
        PlaybackResolver.noteGood("native:b");
        PlaybackResolver.noteGood("native:c");
        List<PlaybackOrder.Step> out=PlaybackResolver.preferGood(planned);
        String order="";
        for(PlaybackOrder.Step row:out)order+=row.provider+":"+row.tier.key+" ";
        check(out.size()==5,"rows dropped: "+order);
        check(out.get(0).provider.equals("b")&&out.get(1).provider.equals("a"),"FLAC tier not reordered by good source: "+order);
        check(out.get(2).provider.equals("a")&&out.get(2).tier==StreamQuality.HIGH,"HIGH tier order changed: "+order);
        check(out.get(3).provider.equals("c")&&out.get(3).tier==StreamQuality.STANDARD,"STANDARD tier not reordered: "+order);
        for(int i=1;i<out.size();i++)check(out.get(i-1).tier.ordinal()<=out.get(i).tier.ordinal(),"lower tier jumped ahead: "+order);
        check(!PlaybackResolver.usableMedia(new PlatformCatalog.Media("https://x/a.mp4","","该曲仅提供约 30 秒试听，完整版需要平台会员。",StreamQuality.UNKNOWN)),"preview clip must be skipped");
        check(PlaybackResolver.usableMedia(new PlatformCatalog.Media("https://x/a.flac","","",StreamQuality.FLAC)),"full media stays usable");
        System.out.println("PASS: source memory stays inside its quality tier; preview clips are not used");
    }
}
