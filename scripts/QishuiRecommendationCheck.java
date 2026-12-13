package app.tingyu.music;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;

public final class QishuiRecommendationCheck {
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args){
        SocketTimeoutException timeout=new SocketTimeoutException("synthetic technical detail");
        IOException connect=QishuiCar.recommendationFailure("准备汽水推荐连接",timeout);
        IOException scenes=QishuiCar.recommendationFailure("读取汽水场景",timeout);
        IOException tracks=QishuiCar.recommendationFailure("读取汽水推荐曲目",timeout);
        check(connect.getCause()==timeout,"retain typed failure cause");
        check("准备汽水推荐连接超时。".equals(PublicHttps.message(connect,"fallback")),"connection preparation stage");
        check("读取汽水场景超时。".equals(scenes.getMessage()),"scene timeout stage");
        check("读取汽水推荐曲目超时。".equals(tracks.getMessage()),"recommendation timeout stage");
        check(QishuiCar.recommendationFailure("读取汽水场景",new UnknownHostException()).getMessage().contains("域名"),"DNS distinct from timeout");
        check(QishuiCar.recommendationFailure("读取汽水场景",new SSLException("synthetic")).getMessage().contains("安全连接"),"TLS distinct from timeout");
        check(!QishuiCar.recommendationFailure("读取汽水场景",new ConnectException()).getMessage().contains("超时"),"refused connection distinct from timeout");
        check(!QishuiCar.recommendationFailure("读取汽水场景",new IOException("synthetic response text")).getMessage().contains("synthetic"),"do not reveal response or exception text");
        check(PlaybackService.acceptsQueueFeed("old-queue","old-queue")&&!PlaybackService.acceptsQueueFeed("new-queue","old-queue")&&!PlaybackService.acceptsQueueFeed("",""),"only the current feed queue accepts continuation");
        System.out.println("PASS: Qishui recommendation stages, stable failure labels, scoped continuation");
    }
}
