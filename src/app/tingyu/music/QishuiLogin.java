package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** First-party QR authorization. No signing proxy; verification challenges remain with the platform. */
final class QishuiLogin {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String SITE=PlatformCatalog.QS_SITE;
    private static final SecureRandom RANDOM=new SecureRandom();
    static SharedPreferences devicePreferences(Context context){
        return context.getSharedPreferences("qishui_login_device",Context.MODE_PRIVATE);
    }
    static synchronized String installNumber(SharedPreferences prefs,String key,int length){
        String value=prefs.getString(key,"");
        if(value.matches("[1-9][0-9]{"+(length-1)+"}"))return value;
        StringBuilder id=new StringBuilder().append(1+RANDOM.nextInt(9));
        while(id.length()<length)id.append(RANDOM.nextInt(10));
        value=id.toString();prefs.edit().putString(key,value).apply();return value;
    }
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Activity activity;
    private final SharedPreferences device;
    private final BiConsumer<String,Consumer<Boolean>> validate;
    private final MiuixSheet dialog;
    private final TextView status;
    private final ImageView image;
    private int generation;
    private long expireAt;

    static MiuixSheet show(Activity activity,BiConsumer<String,Consumer<Boolean>> validate,Runnable fallback){
        return new QishuiLogin(activity,validate,fallback).dialog;
    }
    private QishuiLogin(Activity activity,BiConsumer<String,Consumer<Boolean>> validate,Runnable fallback){
        this.validate=validate;this.activity=activity;device=devicePreferences(activity);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);
        float density=activity.getResources().getDisplayMetrics().density;
        int pad=(int)(16*density);body.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(activity);help.setText("用另一台已登录的设备打开汽水音乐「扫一扫」，扫码后在那台设备上确认。");body.addView(help);
        image=new ImageView(activity);image.setContentDescription("汽水音乐授权二维码");image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        status=new TextView(activity);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(image,new LinearLayout.LayoutParams(-1,(int)(224*density)));body.addView(status);
        dialog=new MiuixSheet.Builder(activity).setTitle("汽水音乐扫码登录").setView(body).setNegativeButton("关闭",null)
            .setPositiveButton("刷新二维码",null).setNeutralButton("Cookie 登录",null).create();
        dialog.setOnDismissListener(d->{generation++;main.removeCallbacksAndMessages(null);});
        dialog.show();dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{dialog.dismiss();fallback.run();});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->start());start();
    }
    private boolean current(int run){return dialog.isShowing()&&run==generation;}
    private void start(){
        int run=++generation;main.removeCallbacksAndMessages(null);image.setImageDrawable(null);status.setText("正在向汽水音乐申请二维码…");
        IO.execute(()->{
            try{
                Passport attempt=new Passport(device);JSONObject reply=attempt.create();
                Bitmap qr=decodeQr(reply.optString("qrcode"));
                if(qr==null)throw new IOException("Missing supported QR image");
                main.post(()->{if(current(run)){image.setImageBitmap(qr);status.setText("等待扫码确认…");expireAt=SystemClock.elapsedRealtime()+120000;poll(run,attempt);}});
            }catch(Exception e){main.post(()->{if(current(run))status.setText("汽水未返回可用二维码。请检查网络后刷新。");});}
        });
    }
    private void poll(int run,Passport attempt){
        if(!current(run))return;
        if(SystemClock.elapsedRealtime()>=expireAt){image.setImageDrawable(null);status.setText("二维码已过期，请刷新后重扫。");return;}
        IO.execute(()->{
            try{
                JSONObject result=attempt.check();String state=stage(result);
                if("confirmed".equals(state)){
                    String session=attempt.confirmedSession(result);
                    main.post(()->{
                        if(!current(run))return;
                        image.setImageDrawable(null);status.setText("扫码已确认，正在验证本人资料…");
                        validate.accept(session,ok->{if(current(run)){if(ok)dialog.dismiss();else status.setText("扫码已确认，但账号核验失败。请刷新重扫。");}});
                    });return;
                }
                main.post(()->{
                    if(!current(run))return;
                    switch(state){
                        case "expired": image.setImageDrawable(null);status.setText("二维码已过期，请刷新后重扫。");return;
                        case "verify": {
                            image.setImageDrawable(null);
                            // 参考实现（myMusic SodaQrLogin）：二次验证把「整个校验响应」当决策，
                            // 通用参数用客户端自己的参数表，然后开着窗口跑官方验证组件。
                            JSONObject decision=null,general=attempt.clientParams();
                            try{
                                decision=new JSONObject(result.toString());
                                if(!decision.has("verify_from"))decision.put("verify_from","verify");
                            }catch(org.json.JSONException e){decision=null;}
                            if(decision!=null){
                                status.setText("汽水要求二次验证，请在下面的窗口里完成。");
                                final JSONObject sent=decision;
                            QishuiVerify.show(activity,decision,general,(ok,message,cookies)->{
                                if(!ok){
                                    main.post(()->{if(current(run))status.setText(message.isEmpty()?"二次验证未通过，请刷新二维码重试。":"二次验证未通过："+message);});
                                    return;
                                }
                                if(cookies!=null&&!cookies.isEmpty())attempt.addCookieList(cookies);
                                status.setText("验证已提交，等待汽水确认…");
                                IO.execute(()->{
                                    try{
                                        JSONObject reply=attempt.confirmAfterVerify(sent);
                                        String settled=stage(reply);
                                        if("confirmed".equals(settled)){
                                            String session=attempt.confirmedSession(reply);
                                            main.post(()->{if(current(run)){image.setImageDrawable(null);status.setText("验证完成，正在核验本人资料…");validate.accept(session,done->{if(current(run)){if(done)dialog.dismiss();else status.setText("验证完成，但账号核验失败。请在账号页重新验证。");}});}});
                                        }else{
                                            main.post(()->{if(current(run)){status.setText("验证已提交，等待汽水确认…");poll(run,attempt);}});
                                        }
                                    }catch(Exception e){
                                        main.post(()->{if(current(run))poll(run,attempt);});
                                    }
                                });
                            });
                                promptVerify(result,()->poll(run,attempt));
                            }
                            return;
                        }
                        case "failed": image.setImageDrawable(null);status.setText("扫码授权未完成，请刷新二维码再试。");return;
                        case "scanned": status.setText("已扫码，请在汽水音乐中确认登录。");break;
                        case "limited": status.setText("平台暂时限流，稍后再检查确认状态。");break;
                        default: status.setText("等待扫码确认…");
                    }
                    main.postDelayed(()->poll(run,attempt),"limited".equals(state)?5500:3000);
                });
            }catch(MissingSession e){main.post(()->{if(current(run)){image.setImageDrawable(null);status.setText("汽水已确认扫码，但没有返回可验证的登录会话。请刷新重扫。");}});}
            catch(Exception e){main.post(()->{if(current(run)){status.setText("暂时无法读取扫码状态，稍后重试…");main.postDelayed(()->poll(run,attempt),6000);}});}
        });
    }
    /** 2046: the platform wants the second verification step. Show it in a window and retry after. */
    private void promptVerify(JSONObject data,Runnable retry){
        String url=firstUrl(data);
        try{String raw=data.toString();Diagnostics.log("qishui-login","verify "+raw.substring(0,Math.min(2000,raw.length())));}
        catch(RuntimeException ignored){}
        main.post(()->{
            if(activity.isFinishing())return;
            LinearLayout body=new LinearLayout(activity);
            body.setOrientation(LinearLayout.VERTICAL);
            float density=activity.getResources().getDisplayMetrics().density;
            int pad=(int)(16*density);
            body.setPadding(pad,pad,pad,pad);
            TextView help=new TextView(activity);
            help.setText(url.isEmpty()
                ?"汽水要求二次验证。请在官方汽水音乐里完成验证（例如在手机上确认登录），完成后点「已完成，重新检查」。"
                :"汽水要求二次验证，请在下面的页面里完成，然后点「已完成，重新检查」。");
            body.addView(help);
            if(!url.isEmpty()){
                android.webkit.WebView page=new android.webkit.WebView(activity);
                page.getSettings().setJavaScriptEnabled(true);
                page.getSettings().setDomStorageEnabled(true);
                page.getSettings().setUserAgentString("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(page,true);
                page.loadUrl(url);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,(int)(380*density));
                params.topMargin=(int)(10*density);
                body.addView(page,params);
            }
            new MiuixSheet.Builder(activity)
                .setTitle("需要二次验证")
                .setView(body)
                .setPositiveButton("已完成，重新检查",(d,w)->retry.run())
                .setNegativeButton("关闭",null)
                .create().show();
        });
    }
    private static JSONObject findObject(JSONObject data,String... keys){
        if(data==null)return null;
        for(String key:keys){
            Object direct=data.opt(key);
            if(direct instanceof JSONObject)return (JSONObject)direct;
        }
        Object inner=data.opt("data");
        if(inner instanceof JSONObject)return findObject((JSONObject)inner,keys);
        return null;
    }
    private static String firstUrl(JSONObject data){
        if(data==null)return "";
        java.util.Iterator<String> keys=data.keys();
        while(keys.hasNext()){
            Object value=data.opt(keys.next());
            if(value instanceof String){
                String text=(String)value;
                int at=text.indexOf("http");
                if(at==0||text.contains("://"))return text.startsWith("http")?text:"";
            }else if(value instanceof JSONObject){
                String inner=firstUrl((JSONObject)value);
                if(!inner.isEmpty())return inner;
            }
        }
        return "";
    }
    static String stage(JSONObject data){
        int code=data.optInt("error_code",data.has("status")?0:-1);String raw=data.optString("status").toLowerCase(Locale.ROOT);
        if(code==2046)return "verify";
        if(code==7)return "limited";
        if(code==2||raw.matches("expired|expire|timeout"))return "expired";
        if(code!=0)return "failed";
        if(raw.matches("3|confirmed|success")||data.optBoolean("logged_in"))return "confirmed";
        if(raw.matches("2|scanned"))return "scanned";
        return "waiting";
    }
    static Bitmap decodeQr(String raw){
        String prefix="data:image/png;base64,";
        if(!raw.startsWith(prefix)||raw.length()>160000)return null;
        byte[] bytes=android.util.Base64.decode(raw.substring(prefix.length()),android.util.Base64.DEFAULT);
        BitmapFactory.Options options=new BitmapFactory.Options();options.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
        if(options.outWidth<1||options.outWidth>1024||options.outHeight!=options.outWidth)return null;
        options.inJustDecodeBounds=false;return BitmapFactory.decodeByteArray(bytes,0,bytes.length,options);
    }
    private static final class MissingSession extends IOException{}
    private static final class Passport{
        private final Map<String,String> cookies=new LinkedHashMap<>();
        private final String deviceId,installId,portrait=UUID.randomUUID()+".login";
        private final String correlator;
        private String token="";private boolean frontier;
        /** 客户端参数表：验证组件会把它与决策一起发给打包接口。 */
        JSONObject clientParams(){
            JSONObject out=new JSONObject();
            try{
                out.put("aid","386088");out.put("app_name","luna_pc");out.put("device_platform","windows");
                out.put("version_code","30000000");out.put("version_name","3.0.0");out.put("channel","official");
                out.put("region","cn");out.put("geo_region","cn");out.put("os_region","cn");
                out.put("device_id",deviceId);out.put("did",deviceId);out.put("iid",installId);
                out.put("msToken",correlator);
            }catch(org.json.JSONException ignored){}
            return out;
        }
        Passport(SharedPreferences device){
            deviceId=installNumber(device,"device",16);installId=installNumber(device,"install",15);
            String saved=device.getString("msToken","");
        if(saved.length()<80||!saved.matches("[A-Za-z0-9_-]+")){
            byte[] key=new byte[88];RANDOM.nextBytes(key);
            saved=java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(key);
            device.edit().putString("msToken",saved).apply();
        }
        correlator=saved;
        }
        JSONObject create()throws Exception{
            JSONObject reply=call("/passport/web/get_qrcode/","&next="+PlatformCatalog.enc(SITE)+"&need_logo=false&need_short_url=false",null);
            token=reply.optString("token");frontier=reply.optBoolean("is_frontier");
            if(reply.optInt("error_code",-1)!=0||!token.matches("[A-Za-z0-9_-]{8,160}"))throw new IOException("Invalid authorization challenge");
            return reply;
        }
        JSONObject check()throws Exception{
            return call("/passport/web/check_qrconnect/","",form(""));
        }
        /** 二次验证完成后要带着 biz_params 重发一次，否则服务端不会把会话发下来。 */
        JSONObject confirmAfterVerify(JSONObject decision)throws Exception{
            StringBuilder extra=new StringBuilder();
            JSONObject biz=decision==null?null:decision.optJSONObject("biz_params");
            if(biz!=null){
                java.util.Iterator<String> keys=biz.keys();
                while(keys.hasNext()){
                    String key=keys.next();
                    Object value=biz.opt(key);
                    if(value==null||value==JSONObject.NULL)continue;
                    extra.append('&').append(PlatformCatalog.enc(key)).append('=').append(PlatformCatalog.enc(String.valueOf(value)));
                }
            }
            return call("/passport/web/check_qrconnect/","&isResend=true",form(extra.toString()));
        }
        private String form(String extra)throws IOException{
            return "need_logo=false&need_short_url=false&is_frontier="+frontier+"&token="+PlatformCatalog.enc(token)
                +"&is_new_login=1&next="+PlatformCatalog.enc(SITE)+extra;
        }
        private JSONObject call(String path,String extra,String form)throws Exception{
            String trace=UUID.randomUUID().toString().replace("-","");
            // The first-party passport endpoint accepts an anonymous per-install identity, without an external signer.
            String url=SITE+path+"?passport_jssdk_version=2.4.13&passport_jssdk_type=normal&is_from_ttaccountsdk=1&aid=386088&language=zh&account_sdk_source=web&p_js_v=2.4.13&p_js_t=pro&p_zt=3.3.5&p_ver=1.0.29&request_host=app%253A%252F%252Fresources&p_bd=1.0.0.41&is_new_login=1&is_from_iesaccountsaas=1&device_platform=PC&version_code=3.5.2&account_sdk_source_info=00&biz_trace_id="+trace
                +"&device_id="+deviceId+"&install_id="+installId+"&did="+deviceId+"&iid="+installId+"&msToken="+PlatformCatalog.enc(correlator)+extra;
            HttpsURLConnection conn=connection(URI.create(url),true);
            conn.setRequestProperty("x-tt-passport-verify-portrait",portrait);conn.setRequestProperty("x-tt-passport-trace-id",trace);
            try{
                if(form!=null){
                    byte[] bytes=form.getBytes(StandardCharsets.UTF_8);
                    conn.setRequestMethod("POST");conn.setDoOutput(true);conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
                    StringBuilder checksum=new StringBuilder(32);
                    for(byte b:MessageDigest.getInstance("MD5").digest(bytes))checksum.append(String.format(Locale.ROOT,"%02X",b&255));
                    conn.setRequestProperty("x-ss-stub",checksum.toString());conn.setFixedLengthStreamingMode(bytes.length);
                    try(OutputStream out=conn.getOutputStream()){out.write(bytes);}
                }
                if(conn.getResponseCode()!=200)throw new IOException("Passport request failed");
                harvest(conn);
                try(InputStream in=conn.getInputStream()){
                    JSONObject data=new JSONObject(new String(LyricsLookup.readBounded(in,256*1024),StandardCharsets.UTF_8)).optJSONObject("data");
                    if(data==null)throw new IOException("Passport reply is missing data");return data;
                }
            }finally{conn.disconnect();}
        }
        String confirmedSession(JSONObject reply)throws Exception{
            addCookieList(reply.optString("session_cookie"));addCookieList(reply.optString("cookie"));
            for(String name:new String[]{"sessionid","session_id"}){
                String value=reply.optString(name);
                JSONObject auth=reply.optJSONObject("auth");if(value.isEmpty()&&auth!=null)value=auth.optString(name);
                if(!value.isEmpty())addPair("sessionid="+value);
            }
            if(!PlatformAccounts.hasSession(PlatformCatalog.QS,cookieHeader())){
                String link=reply.optString("redirect_url");
                if(!link.isEmpty())try{
                    URI next=URI.create(SITE).resolve(link);String host=next.getHost();
                    if("https".equals(next.getScheme())&&next.getRawUserInfo()==null&&(next.getPort()==-1||next.getPort()==443)
                        &&("api.qishui.com".equals(host)||"bff-pc.qishui.com".equals(host))){
                        HttpsURLConnection conn=connection(next,"api.qishui.com".equals(host));
                        try{conn.getResponseCode();harvest(conn);}finally{conn.disconnect();}
                    }
                }catch(IllegalArgumentException ignored){}
            }
            // 护照页在 WebView 里留下的 cookie（例如二次验证后）也要算进会话，否则只有半份。
            try{
                android.webkit.CookieManager manager=android.webkit.CookieManager.getInstance();
                for(String url:new String[]{"https://api.qishui.com/","https://www.qishui.com/","https://qishui.com/"}){
                    String jar=manager.getCookie(url);
                    if(jar!=null&&!jar.isEmpty())addCookieList(jar);
                }
            }catch(RuntimeException ignored){}
            try{
                String session=PlatformAccounts.filterSession(PlatformCatalog.QS,cookieHeader());
                Diagnostics.log("qishui-login","session cookies="+session.replaceAll("=[^;]*",""));
                return session;
            }catch(IOException e){
                Diagnostics.log("qishui-login","session incomplete raw="+cookieHeader().replaceAll("=[^;]*",""));
                throw new MissingSession();
            }
        }
        private HttpsURLConnection connection(URI url,boolean sendCookies)throws IOException{
            HttpsURLConnection conn=(HttpsURLConnection)url.toURL().openConnection();conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);
            conn.setConnectTimeout(5500);conn.setReadTimeout(6500);conn.setRequestProperty("Accept","application/json, text/javascript");
            conn.setRequestProperty("User-Agent","LunaPC/3.0.0(290101097)");
            if(sendCookies&&!cookies.isEmpty())conn.setRequestProperty("Cookie",cookieHeader());return conn;
        }
        private void harvest(HttpsURLConnection conn){
            for(Map.Entry<String,List<String>> entry:conn.getHeaderFields().entrySet())if("Set-Cookie".equalsIgnoreCase(entry.getKey()))
                for(String value:entry.getValue())addPair(value.split(";",2)[0]);
        }
        private void addCookieList(String raw){for(String value:raw.split(";"))addPair(value.trim());}
        private void addPair(String pair){
            int eq=pair.indexOf('=');if(eq<1||pair.length()>4100||cookies.size()>=40)return;
            String name=pair.substring(0,eq),value=pair.substring(eq+1);
            if(!name.matches("[A-Za-z0-9_-]{1,50}")||!value.matches("[!-~]{1,4096}")||value.indexOf(';')>=0)return;
            cookies.put(name,value);
        }
        private String cookieHeader(){
            StringBuilder out=new StringBuilder();
            for(Map.Entry<String,String> kv:cookies.entrySet()){if(out.length()>0)out.append("; ");out.append(kv.getKey()).append('=').append(kv.getValue());}
            return out.toString();
        }
    }
}
