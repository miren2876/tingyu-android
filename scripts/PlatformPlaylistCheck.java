package app.tingyu.music;

import java.util.HashSet;
import java.util.Set;

/** Optional integration check: supply public playlist IDs and expected minimum sizes as id:count. */
public final class PlatformPlaylistCheck {
    public static void main(String[] args) {
        int code=0;
        try {
            if(args.length==0)throw new AssertionError("Supply public playlist cases: id:minimum");
            for(String entry:args){
                String[] spec=entry.split(":");
                AudiusCatalog.Result list=PlatformCatalog.detail(PlatformCatalog.WY,spec[0],"",PlatformCatalog.MAX_BROWSE_TRACKS);
                Set<String> ids=new HashSet<>();
                for(Library.Track row:list.tracks){
                    if(row.title.isEmpty()||!ids.add(row.source))throw new AssertionError("Missing title or duplicate song ID");
                }
                System.out.printf("playlist %s: loaded %d, skipped %d%n",spec[0],ids.size(),list.skipped);
                if(ids.size()<Integer.parseInt(spec[1]))throw new AssertionError("Insufficient songs in playlist "+spec[0]);
            }
        }catch(Throwable failure){code=1;failure.printStackTrace();}
        System.exit(code); // The production detail pool is owned by the application, not this process.
    }
}
