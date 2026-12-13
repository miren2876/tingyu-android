package app.tingyu.music;

import android.media.AudioManager;
import java.util.function.Function;
import java.util.function.IntConsumer;

/** Request lifetime is separate from the player, so toggling focus never reloads its media. */
final class PlaybackFocus {
    interface Request {
        boolean acquire();
        void abandon();
    }

    private final Function<IntConsumer,Request> newRequest;
    private final IntConsumer onChange;
    private Request request;
    private boolean exclusive, granted;
    private long generation;

    PlaybackFocus(boolean exclusive,Function<IntConsumer,Request> newRequest,IntConsumer onChange){
        this.exclusive=exclusive;
        this.newRequest=newRequest;
        this.onChange=onChange;
    }

    boolean setExclusive(boolean enabled){
        if(exclusive==enabled)return false;
        exclusive=enabled;
        if(!enabled)release();
        return true;
    }

    boolean acquire(){
        if(!exclusive||granted)return true;
        if(request==null){
            long current=++generation;
            request=newRequest.apply(change->{
                if(current!=generation)return;
                granted=change==AudioManager.AUDIOFOCUS_GAIN;
                onChange.accept(change);
            });
        }
        if(request.acquire())return granted=true;
        release();
        return false;
    }

    void release(){
        // Android can already have queued a callback for the abandoned request.
        generation++;
        Request old=request;
        request=null;
        granted=false;
        if(old!=null)old.abandon();
    }
}
