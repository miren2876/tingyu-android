package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.WindowManager;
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
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** QR challenge state and cookies never cross the WebView bridge. */
final class NeteaseLogin {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AlertDialog box;
    private final TextView text;
    private final ImageView image;
    private final BiConsumer<String,Consumer<Boolean>> validate;
    private int generation;
    private long expiry;
    private String nonce, challengeCookie="";
    private NeteaseLogin(Activity activity,BiConsumer<String,Consumer<Boolean>> validate,Runnable website){
        this.validate=validate;
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        int pad=(int)(16*activity.getResources().getDisplayMetrics().density);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(activity);help.setText("用另一台已登录的手机打开网易云音乐的「扫一扫」，扫描后在那台手机上确认。只有一台手机可尝试下方的网页登录。");body.addView(help);
        text=new TextView(activity);text.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);image=new ImageView(activity);
        image.setContentDescription("网易云登录二维码");image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        body.addView(image,new LinearLayout.LayoutParams(-1,(int)(232*activity.getResources().getDisplayMetrics().density)));body.addView(text);
        box=new AlertDialog.Builder(activity).setTitle("网易云扫码登录").setView(body).setNegativeButton("关闭",null)
            .setPositiveButton("刷新二维码",null).setNeutralButton("网页登录",(d,n)->website.run()).create();
        box.setOnDismissListener(d->{generation++;nonce=null;challengeCookie="";main.removeCallbacksAndMessages(null);});
        box.show();box.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->start());start();
    }
    static AlertDialog show(Activity activity,BiConsumer<String,Consumer<Boolean>> validate,Runnable website){return new NeteaseLogin(activity,validate,website).box;}
    private boolean current(int run){return box.isShowing()&&generation==run;}
    private void start(){
        int run=++generation;nonce=null;challengeCookie="";main.removeCallbacksAndMessages(null);
        text.setText("正在向网易云申请二维码…");image.setImageDrawable(null);
        IO.execute(()->{
            try{
                Reply r=request(true,"","");String key=r.data.optString("unikey");
                if(!key.matches("[A-Za-z0-9_-]{16,64}"))throw new IOException("bad challenge");
                Bitmap frame=render(QrMatrix.encode(PlatformCatalog.WY_SITE+"/login?codekey="+key));
                main.post(()->{if(current(run)){nonce=key;challengeCookie=r.cookies;expiry=SystemClock.elapsedRealtime()+110000;image.setImageBitmap(frame);text.setText("正在等待网易云接收扫码…");poll(run);}});
            }catch(Exception e){main.post(()->{if(current(run))text.setText("未能获取二维码。请检查网络后刷新，或尝试网页登录。");});}
        });
    }
    private void poll(int run){
        if(!current(run)||nonce==null)return;
        if(SystemClock.elapsedRealtime()>=expiry){text.setText("二维码已过期。请刷新后在网易云 App 中重新扫码。");nonce=null;challengeCookie="";return;}
        final String key=nonce,cookie=challengeCookie;
        IO.execute(()->{
            Reply reply=null;
            try{reply=request(false,key,cookie);}catch(Exception ignored){}
            final Reply result=reply;
            main.post(()->{
                if(!current(run))return;
                int status=result==null?-1:result.data.optInt("code",-1);
                if(result!=null)challengeCookie=mergeCookies(challengeCookie,result.cookies);
                if(status==800){nonce=null;challengeCookie="";text.setText("二维码已过期（800）。请点「刷新二维码」后在网易云 App 里重新扫码。");return;}
                if(status==803){
                    String session="";try{session=PlatformAccounts.filterSession(PlatformCatalog.WY,mergeCookies(challengeCookie,result.data.optString("cookie"),result.cookies));}catch(IOException ignored){}
                    nonce=null;challengeCookie="";
                    if(session.isEmpty()){text.setText("已确认扫码（803），但没有拿到 MUSIC_U 登录会话，无法确认是你本人。请刷新重扫或尝试网页登录。");return;}
                    text.setText("已确认扫码（803），正在核验账号资料…");
                    validate.accept(session,ok->{if(!current(run))return;if(ok)box.dismiss();else text.setText("扫码已确认，但账号资料核验失败（会话可能已失效）。请刷新重扫，或尝试网页登录。");});return;
                }
                long seconds=Math.max(0,(expiry-SystemClock.elapsedRealtime()+999)/1000);
                if(status==802)text.setText("已扫码，待你在手机上确认（802）· 请在网易云 App 里点「确认登录」。剩余 "+seconds+" 秒");
                else if(status==801)text.setText("等待扫码（801）· 请用已登录的网易云 App 扫上面的二维码。剩余 "+seconds+" 秒");
                else text.setText("没有收到有效的扫码状态。正在重试，剩余 "+seconds+" 秒");
                main.postDelayed(()->poll(run),2000);
            });
        });
    }
    private static final class Reply{
        final JSONObject data;final String cookies;
        Reply(JSONObject data,String cookies){this.data=data;this.cookies=cookies;}
    }
    private static Reply request(boolean challenge,String key,String cookies)throws Exception{
        if(!challenge&&!key.matches("[A-Za-z0-9_-]{16,64}"))throw new IOException("invalid QR key");
        String route=challenge?"/api/login/qrcode/unikey":"/api/login/qrcode/client/login";
        HttpsURLConnection c=(HttpsURLConnection)URI.create(PlatformCatalog.WY_SITE+route).toURL().openConnection();
        c.setInstanceFollowRedirects(false);c.setConnectTimeout(5000);c.setReadTimeout(6000);c.setUseCaches(false);
        c.setRequestMethod("POST");c.setDoOutput(true);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
        c.setRequestProperty("Origin",PlatformCatalog.WY_SITE);c.setRequestProperty("Referer",PlatformCatalog.WY_SITE+"/");
        if(!cookies.isEmpty())c.setRequestProperty("Cookie",cookies);
        byte[] form=(challenge?"type=1":"type=1&key="+key).getBytes(StandardCharsets.UTF_8);
        c.setFixedLengthStreamingMode(form.length);
        try{
            try(OutputStream out=c.getOutputStream()){out.write(form);}
            if(c.getResponseCode()!=200)throw new IOException("QR response failed");
            try(InputStream in=c.getInputStream()){
                JSONObject data=new JSONObject(new String(LyricsLookup.readBounded(in,128*1024),StandardCharsets.UTF_8));
                StringBuilder list=new StringBuilder();
                for(Map.Entry<String,List<String>> h:c.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(h.getKey()))for(String v:h.getValue())list.append(v.split(";",2)[0]).append(';');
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
