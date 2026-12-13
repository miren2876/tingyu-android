package app.tingyu.music;

import android.media.AudioManager;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

public final class PlaybackFocusCheck {
    private static final class Fake implements PlaybackFocus.Request {
        final IntConsumer event;
        int requests, releases;
        boolean permit=true;
        Fake(IntConsumer event){this.event=event;}
        public boolean acquire(){requests++;return permit;}
        public void abandon(){releases++;}
    }

    private static void check(boolean result,String message){if(!result)throw new AssertionError(message);}

    public static void main(String[] args){
        List<Fake> handles=new ArrayList<>();
        List<Integer> changes=new ArrayList<>();
        PlaybackFocus focus=new PlaybackFocus(true,listener->{Fake f=new Fake(listener);handles.add(f);return f;},changes::add);
        check(handles.isEmpty(),"not claiming focus while idle");
        check(focus.acquire()&&focus.acquire()&&handles.size()==1,"enabled mode claims once");
        Fake first=handles.get(0);
        check(first.requests==1,"do not request again while holding focus");
        first.event.accept(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT);
        check(changes.size()==1,"deliver current job's focus loss");
        first.event.accept(AudioManager.AUDIOFOCUS_GAIN);
        check(changes.size()==2&&focus.acquire()&&first.requests==1,"system gain restores the grant");
        check(focus.setExclusive(false)&&!focus.setExclusive(false),"idempotent preference change");
        check(first.releases==1&&focus.acquire()&&handles.size()==1,"mix mode releases focus and never asks for it");
        first.event.accept(AudioManager.AUDIOFOCUS_LOSS);
        check(changes.size()==2,"ignore queued loss after turning off");
        check(focus.setExclusive(true)&&handles.size()==1,"turning on does not start or claim by itself");
        check(focus.acquire()&&handles.size()==2,"next playback obtains a new request");
        first.event.accept(AudioManager.AUDIOFOCUS_GAIN);
        check(changes.size()==2,"ignore an old gain after turning back on");
        Fake second=handles.get(1);
        second.event.accept(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK);
        second.permit=false;
        check(!focus.acquire()&&second.releases==1,"failed reacquisition leaves no request or stale grant");
        second.event.accept(AudioManager.AUDIOFOCUS_GAIN);
        check(changes.size()==3,"no callback after release on failure");
        check(focus.acquire()&&handles.size()==3,"can obtain focus after failure");
        focus.release();
        focus.release();
        check(handles.get(2).releases==1,"pause and teardown can safely release twice");
        System.out.println("PASS audio focus: acquire, immediate opt-out, mixed playback, stale loss/gain, denial and teardown");
    }
}
