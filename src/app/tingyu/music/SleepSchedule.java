package app.tingyu.music;

/** Process-local timer driven by PlaybackService's monotonic clock, never by a settings label. */
final class SleepSchedule {
    static final int MAX_MINUTES=120;
    private static final long MINUTE=60_000L;
    private long deadline;
    private int pending;

    synchronized void select(int minutes,boolean playing,long now){
        minutes=Math.max(0,Math.min(MAX_MINUTES,minutes));
        deadline=playing&&minutes>0?now+minutes*MINUTE:0;
        pending=playing?0:minutes;
    }
    synchronized void started(long now){if(pending>0){deadline=now+pending*MINUTE;pending=0;}}
    synchronized boolean expire(long now){if(deadline==0||now<deadline)return false;deadline=0;return true;}
    synchronized void playerStopped(){deadline=0;}
    synchronized long remaining(long now){return deadline==0?0:Math.max(0,deadline-now);}
    synchronized int pending(){return pending;}
    static String label(long remainingMs,int pendingMinutes){
        if(remainingMs>0)return "剩 "+(1+(remainingMs-1)/MINUTE)+" 分钟";
        return pendingMinutes>0?"下次播放 · "+pendingMinutes+" 分钟":"关闭";
    }
}
