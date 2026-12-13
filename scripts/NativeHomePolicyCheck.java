package app.tingyu.music;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public final class NativeHomePolicyCheck {
    private static void ok(boolean yes,String reason){if(!yes)throw new AssertionError(reason);}
    public static void main(String[] args){
        ok(NativeHomePolicy.launch(false,true,false)==NativeHomePolicy.Launch.READ_LEGACY,"missing native state opens only the isolated reader");
        ok(NativeHomePolicy.launch(false,true,true)==NativeHomePolicy.Launch.NATIVE,"existing state opens native directly");
        ok(NativeHomePolicy.launch(true,true,true)==NativeHomePolicy.Launch.CLASSIC,"a deliberate classic screen can restore");
        ok(NativeHomePolicy.launch(true,true,false)==NativeHomePolicy.Launch.READ_LEGACY,"classic restoration never seeds a missing library");
        ok(NativeHomePolicy.launch(true,false,true)==NativeHomePolicy.Launch.RECOVER,"unreadable state is never a blank library");
        Set<String> fragments=new HashSet<>();
        for(NativeHomePolicy.Route route:NativeHomePolicy.Route.values())ok(fragments.add(route.fragment),"duplicate compatibility route");
        ok(fragments.equals(new HashSet<>(Arrays.asList("home","search","playlist/daily","discover","library","sync","playlist/recent","playlist/likes","charts","discover/roam","player","player/queue","settings","storage","accounts","sources","play-reporting","webdav","downloads","backup-scope/webdav","scan","backup/local","backup-scope/local","playlist/local","playlist/owned","playlist/browse"))),"preserved destination routes");
        ok("0:00".equals(NativeHomeView.clock(-1))&&"3:07".equals(NativeHomeView.clock(187000)),"native dock time formatting");
        System.out.println("PASS: native-by-default startup, classic restoration and routes");
    }
}
