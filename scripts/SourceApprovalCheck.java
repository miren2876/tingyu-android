package app.tingyu.music;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

public final class SourceApprovalCheck {
    private static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        String fixture="module.exports = { platform: 'offline fixture' };";
        SourceApproval<String> cancelled=new SourceApproval<>(fixture);
        cancelled.cancel();check(cancelled.confirm()==null,"closing the review before consent discards its exact draft");
        SourceApproval<String> newer=new SourceApproval<>(fixture+"\n// next review");
        cancelled.cancel();check(newer.confirm().endsWith("next review")&&newer.confirm()==null,"closing an old review does not confirm or cancel a new one");
        SourceApproval<String> one=new SourceApproval<>(fixture);CountDownLatch start=new CountDownLatch(1);AtomicInteger approved=new AtomicInteger();
        Runnable press=()->{try{start.await();if(fixture.equals(one.confirm()))approved.incrementAndGet();}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();}};
        Thread first=new Thread(press),second=new Thread(press);first.start();second.start();start.countDown();first.join();second.join();
        check(approved.get()==1&&one.confirm()==null,"repeat confirmation can invoke only one inspection");
        check(!PublicHttps.allowedHost("unrelated.invalid",Collections.singleton("publisher.example"))
            &&!PublicHttps.allowedHost("unrelated.invalid",Collections.emptySet()),"empty or unrelated domain scope is not unrestricted");
        java.net.URI base=PublicHttps.httpsAddress("https://publisher.example/source.js");
        check("https".equals(PublicHttps.httpsAddress(base.resolve("/releases/new.js").toString()).getScheme()),"relative redirect stays HTTPS");
        try{PublicHttps.httpsAddress(base.resolve("http://publisher.example/plain.js").toString());throw new AssertionError("plaintext redirect accepted");}
        catch(java.io.IOException expected){}
        check(!PlaybackOrder.scriptEnabled("old-reference","old-reference",Boolean.FALSE),"explicit disabled state wins over old active marker");
        check(SourcePlugins.detectProtocol(fixture).equals("musicfree")&&SourcePlugins.detectProtocol("/* fixture */ globalThis.lx.on();").equals("lx"),"protocol selection is just static analysis");
        List<String> order=Arrays.asList("wy","lx","tx","mf","qs");
        check(PlaybackOrder.move(order,id->!id.equals("lx"),"tx",-1).equals(Arrays.asList("tx","lx","wy","mf","qs")),"reorder only among currently enabled entries");
        check(PlaybackOrder.move(order,id->!id.equals("lx"),"lx",-1)==null
            &&PlaybackOrder.move(order,id->true,"wy",-1)==null,"disabled item and edge cannot overwrite source order");
        System.out.println("PASS native source approval: static protocol, one-shot consent, abandoned review, limited hosts and actual enabled order.");
    }
}
