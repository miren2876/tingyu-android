package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** QR challenge state and cookies never cross the WebView bridge. */
final class NeteaseLogin {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String QR_HOST="https://interface.music.163.com";
    private static final String QR_UA="Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/3.0.18.203152";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final MiuixSheet box;
    private final TextView text;
    private final ImageView image;
    private final QqMobileLogin.Verify validate;
    private final boolean allowWebsite;
    private volatile int generation;
    private int consecutiveErrors;
    private long expiry;
    private String nonce, challengeCookie="";
    private NeteaseLogin(Activity activity,QqMobileLogin.Verify validate,Runnable website){
        this.validate=validate;allowWebsite=website!=null;
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*activity.getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(activity);help.setText(allowWebsite?"用网易云音乐扫一扫并确认。二维码请勿转发，也可使用网页登录。":
            "用另一台设备的网易云音乐扫一扫，并在那台设备上确认。关闭此弹层可终止本次尝试。");body.addView(help);
        text=new TextView(activity);text.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);image=new ImageView(activity);
        image.setContentDescription("网易云登录二维码");image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        body.addView(image,new LinearLayout.LayoutParams(-1,(int)(232*activity.getResources().getDisplayMetrics().density)));body.addView(text);
        MiuixSheet.Builder sheet=new MiuixSheet.Builder(activity).setTitle("网易云扫码登录").setView(body).setNegativeButton("关闭",null)
            .setPositiveButton("刷新二维码",null);
        if(allowWebsite)sheet.setNeutralButton("网页登录",(d,n)->website.run());
        box=sheet.create();
        box.setOnDismissListener(d->{generation++;nonce=null;challengeCookie="";box.setQrCapture(false);main.removeCallbacksAndMessages(null);});
        box.show();
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->start());start();
    }
    static MiuixSheet show(Activity activity,QqMobileLogin.Verify validate,Runnable website){return new NeteaseLogin(activity,validate,website).box;}
    private boolean current(int run){return box.isShowing()&&generation==run;}
    private void start(){
        int run=++generation;nonce=null;challengeCookie="";consecutiveErrors=0;main.removeCallbacksAndMessages(null);
        box.setQrCapture(false);text.setText("正在向网易云申请二维码…");image.setImageDrawable(null);
        IO.execute(()->{
            try{
                Reply r=request(true,"","");String key=r.data.optString("unikey");
                if(r.data.optInt("code",-1)!=200||!validKey(key))throw new IOException("Invalid QR challenge");
                Bitmap frame=render(QrMatrix.encode(PlatformCatalog.WY_SITE+"/login?codekey="+key));
                main.post(()->{if(current(run)){nonce=key;challengeCookie=r.cookies;expiry=SystemClock.elapsedRealtime()+110000;image.setImageBitmap(frame);box.setQrCapture(allowWebsite);text.setText("正在等待网易云接收扫码…");poll(run);}});
            }catch(Exception e){main.post(()->{if(current(run))text.setText("未能获取二维码。请检查网络后刷新。"+(allowWebsite?"也可尝试网页登录。":""));});}
        });
    }
    private void poll(int run){
        if(!current(run)||nonce==null)return;
        if(SystemClock.elapsedRealtime()>=expiry){stop("二维码已过期，请刷新后重扫。");return;}
        final String key=nonce,cookie=challengeCookie;
        IO.execute(()->{
            try{
                Reply reply=request(false,key,cookie);main.post(()->handle(run,reply));
            }catch(QrResponseError e){main.post(()->retry(run,e.getMessage(),e.retryable));}
            catch(Exception e){main.post(()->retry(run,"网络连接或扫码接口暂不可用",true));}
        });
    }
    private void handle(int run,Reply reply){
        if(!current(run))return;
        int status=qrStatus(reply.data);
        if(status<0){
            int reported=reply.data.optInt("code",-1);
            retry(run,reported<0?"网易云返回了无效的扫码状态":"网易云没有确认扫码状态（"+reported+"）",true);return;
        }
        consecutiveErrors=0;challengeCookie=mergeCookies(challengeCookie,reply.cookies);
        if(status==800){stop("二维码已过期，请刷新后重扫。");return;}
        if(status==803){
            String session="";try{session=confirmedSession(reply,challengeCookie);}catch(IOException ignored){}
            box.setQrCapture(false);nonce=null;challengeCookie="";image.setImageDrawable(null);
            if(session.isEmpty()){text.setText("已确认扫码，但平台没有返回可核验的关联结果。请刷新后重扫。"+(allowWebsite?"也可尝试网页登录。":""));return;}
            text.setText("已确认扫码，正在核验账号…");
            validate.accept(session,()->current(run),ok->{if(!current(run))return;if(ok)box.dismiss();else text.setText("已确认扫码，但账号核验未通过。原有关联未改动。");});return;
        }
        long seconds=Math.max(0,(expiry-SystemClock.elapsedRealtime()+999)/1000);
        text.setText((status==802?"已扫码，请在网易云 App 中确认。":"等待使用网易云 App 扫码。")+" 剩余 "+seconds+" 秒");
        main.postDelayed(()->poll(run),2000);
    }
    private void stop(String message){box.setQrCapture(false);nonce=null;challengeCookie="";image.setImageDrawable(null);text.setText(message);}
    private void retry(int run,String reason,boolean retryable){
        if(!current(run))return;
        Diagnostics.log("netease-qr",reason);
        if(!retryable||++consecutiveErrors>=3){stop(reason+"。请刷新二维码重试。"+(allowWebsite?"也可使用网页登录。":""));return;}
        text.setText(reason+"，正在重试（"+consecutiveErrors+"/3）。");main.postDelayed(()->poll(run),2000);
    }
    private static boolean validKey(String token){return token!=null&&token.matches("[A-Za-z0-9_-]{16,128}");}
    private static int knownStatus(int code){return code>=800&&code<=803?code:-1;}
    static int qrStatus(JSONObject root){
        int rootCode=root.optInt("code",-1);
        if(knownStatus(rootCode)>=0)return rootCode;
        JSONObject nested=root.optJSONObject("data");
        return (rootCode==-1||rootCode==200)&&nested!=null?knownStatus(nested.optInt("code",-1)):-1;
    }
    static String confirmedSession(Reply reply,String prior)throws IOException{
        if(qrStatus(reply.data)!=803)throw new IOException("QR not confirmed");
        JSONObject nested=reply.data.optJSONObject("data");
        return PlatformAccounts.filterSession(PlatformCatalog.WY,mergeCookies(prior,
            nested==null?"":nested.optString("cookie"),reply.data.optString("cookie"),reply.cookies));
    }
    static final class Reply{
        final JSONObject data;final String cookies;
        Reply(JSONObject data,String cookies){this.data=data;this.cookies=cookies;}
    }
    static final class QrResponseError extends IOException {
        final boolean retryable;
        QrResponseError(String description,boolean retryable){super(description);this.retryable=retryable;}
    }
    static Reply request(boolean challenge,String key,String cookies)throws Exception{
        if(!challenge&&!validKey(key))throw new IOException("Invalid QR key");
        String route=challenge?"/api/login/qrcode/unikey":"/api/login/qrcode/client/login";
        HttpsURLConnection c=(HttpsURLConnection)URI.create(QR_HOST+route).toURL().openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(7000);c.setUseCaches(false);
        c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        c.setRequestProperty("Referer","http://music.163.com/");c.setRequestProperty("User-Agent",QR_UA);
        String safeCookies=mergeCookies(cookies);if(!safeCookies.isEmpty())c.setRequestProperty("Cookie",safeCookies);
        byte[] form=(challenge?"type=3":"type=3&key="+key).getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(form.length);
        try{
            try(OutputStream out=c.getOutputStream()){out.write(form);}
            int status=c.getResponseCode();if(status!=200)throw new QrResponseError("网易云扫码接口返回 HTTP "+status,status>=500);
            try(InputStream in=c.getInputStream()){
                JSONObject data;
                try{data=new JSONObject(new String(LyricsLookup.readBounded(in,128*1024),StandardCharsets.UTF_8));}
                catch(org.json.JSONException invalid){throw new QrResponseError("网易云返回了不可识别的扫码结果",true);}
                StringBuilder list=new StringBuilder();
                for(Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(h.getKey()))for(String entry:h.getValue())list.append(entry.split(";",2)[0]).append(';');
                return new Reply(data,mergeCookies(list.toString()));
            }
        }finally{c.disconnect();}
    }
    static String mergeCookies(String... candidates){
        Map<String,String> merged=new LinkedHashMap<>();
        for(String input:candidates){
            if(input==null||input.length()>30000||input.indexOf('\r')>=0||input.indexOf('\n')>=0)continue;
            for(String cookie:input.split(";")){
                int eq=cookie.indexOf('=');if(eq<1)continue;
                String name=cookie.substring(0,eq).trim(),val=cookie.substring(eq+1).trim();
                if(name.matches("MUSIC_U|MUSIC_A|NMTID|__csrf")&&val.matches("[!-~]{1,4096}"))merged.put(name,val);
            }
        }
        StringBuilder out=new StringBuilder();merged.forEach((k,v)->{if(out.length()>0)out.append("; ");out.append(k).append('=').append(v);});return out.toString();
    }
    private static Bitmap render(boolean[][] grid){
        int factor=8,width=(grid.length+8)*factor;
        int[] argb=new int[width*width];java.util.Arrays.fill(argb,-1);
        for(int y=0;y<grid.length;y++)for(int x=0;x<grid.length;x++)if(grid[y][x])for(int r=0;r<factor;r++){
            int i=((y+4)*factor+r)*width+(x+4)*factor;java.util.Arrays.fill(argb,i,i+factor,0xff000000);
        }
        return Bitmap.createBitmap(argb,width,width,Bitmap.Config.ARGB_8888);
    }
}
