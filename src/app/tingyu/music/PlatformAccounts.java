package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.text.InputType;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/** Account credentials stay outside the UI JavaScript bridge and are sent only to their first-party host. */
final class PlatformAccounts {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String ALIAS="tingyu-platform-sessions-v1";
    private final Activity activity;
    private final SharedPreferences prefs;
    private final BiConsumer<String,String> event;
    private final Map<String,JSONObject> verified=new LinkedHashMap<>();
    private volatile boolean closed;
    private Dialog nativeDialog;
    PlatformAccounts(Activity activity,BiConsumer<String,String> event){
        this.activity=activity;this.event=event;prefs=activity.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE);
    }
    void close(){closed=true;if(nativeDialog!=null)nativeDialog.dismiss();}
    private void send(String key,Object data){if(!closed)event.accept(key,String.valueOf(data));}
    private static String empty(String s){return s==null?"":s;}
    static String filterSession(String platform,String value)throws IOException{
        if(!PlatformCatalog.accountPlatform(platform)||value==null||value.length()>16000||value.indexOf('\r')>=0||value.indexOf('\n')>=0)throw new IOException("不是有效的平台会话格式。");
        String allow=PlatformCatalog.WY.equals(platform)?"MUSIC_U|__csrf|NMTID":PlatformCatalog.QQ.equals(platform)?"uin|qqmusic_uin|qm_keyst|qqmusic_key|tmeLoginType":"sessionid|sessionid_ss|sid_tt|sid_guard|uid_tt|uid_tt_ss|passport_csrf_token|passport_csrf_token_default|ttwid|odin_tt|ssid_ucp_v1|session_tlb_tag";
        Map<String,String> kept=new LinkedHashMap<>();
        for(String pair:value.trim().replaceFirst("(?i)^Cookie:\\s*","").split(";")){
            int eq=pair.indexOf('=');if(eq<1)continue;
            String key=pair.substring(0,eq).trim(), val=pair.substring(eq+1).trim();
            if(key.matches(allow)&&val.matches("[!-~]{1,4096}"))kept.put(key,val);
        }
        boolean present=platform.equals(PlatformCatalog.WY)?kept.containsKey("MUSIC_U"):kept.containsKey("sessionid")||kept.containsKey("sessionid_ss")||kept.containsKey("sid_tt");
        StringBuilder out=new StringBuilder();
        for(Map.Entry<String,String> kv:kept.entrySet()){
            if(out.length()>0)out.append("; ");out.append(kv.getKey()).append('=').append(kv.getValue());
        }
        String filtered=out.toString();
        if(PlatformCatalog.QQ.equals(platform)?!QqMusic.hasSession(filtered):!present)throw new IOException("没有找到此平台的已登录会话。请先在平台登录。");
        return filtered;
    }
    private static SecretKey key(boolean create)throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);
        java.security.Key existing=store.getKey(ALIAS,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        if(!create)throw new IOException("无法读取本机会话密钥。");
        KeyGenerator maker=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        maker.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return maker.generateKey();
    }
    private void store(String platform,String cookie)throws Exception{
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");aes.init(Cipher.ENCRYPT_MODE,key(true));
        aes.updateAAD(platform.getBytes(StandardCharsets.UTF_8));
        String record=Base64.encodeToString(aes.getIV(),Base64.NO_WRAP)+":"+Base64.encodeToString(aes.doFinal(cookie.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
        if(!prefs.edit().putString(platform,record).commit())throw new IOException("保存平台会话失败。");
    }
    private static final String QQ_MOBILE="qq:mobile";
    private static String storageKey(SharedPreferences prefs,String platform){
        return PlatformCatalog.QQ.equals(platform)&&prefs.contains(QQ_MOBILE)?QQ_MOBILE:platform;
    }
    private String session(String platform)throws Exception{return decodeSession(prefs,storageKey(prefs,platform));}
    static String availableSession(Context context,String platform){
        SharedPreferences prefs=context.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE);
        try{return decodeSession(prefs,storageKey(prefs,platform));}catch(Exception e){return "";}
    }
    /** The stored session is missing, unreadable or refused: the only ground for dropping verified state. */
    private static final class SessionGone extends IOException{SessionGone(String message){super(message);}}
    /** A timeout or a 5xx says nothing about the session, so the last verified state is kept. */
    static boolean sessionGone(Exception e){
        return e instanceof SessionGone||e instanceof PlatformCatalog.Rejected;
    }
    private static String decodeSession(SharedPreferences prefs,String platform)throws Exception{
        if(!PlatformCatalog.accountPlatform(platform)&&!QQ_MOBILE.equals(platform))throw new IOException("无效平台。");
        String encrypted=prefs.getString(platform,"");
        if(encrypted.isEmpty())throw new SessionGone("请先验证这个平台的账号。");
        String[] parts=encrypted.split(":",2);
        if(parts.length!=2)throw new SessionGone("本机会话不可读。");
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        aes.updateAAD(platform.getBytes(StandardCharsets.UTF_8));
        return new String(aes.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
    private static final String[] PLATFORMS={PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS};
    private boolean restored;
    String state(){
        JSONObject result=new JSONObject();
        for(String platform:PLATFORMS)try{
            JSONObject active;synchronized(verified){active=verified.get(platform);}
            String key=storageKey(prefs,platform);
            JSONObject row=new JSONObject().put("stored",prefs.contains(key)).put("connected",active!=null)
                .put("audience",QQ_MOBILE.equals(key)?"mobile":PlatformCatalog.QQ.equals(platform)?"web":PlatformCatalog.QS.equals(platform)?"desktop":"netease");
            if(active!=null){
                row.put("nickname",active.optString("nickname"));
                if(PlatformCatalog.QQ.equals(platform))row.put("accountKey",java.util.UUID.nameUUIDFromBytes((platform+":"+active.optString("id")).getBytes(StandardCharsets.UTF_8)).toString());
            }
            result.put(platform,row);
        }catch(Exception ignored){}
        return result.toString();
    }
    void restore(){
        IO.execute(()->{
            if(closed||restored)return;
            restored=true;
            for(String platform:PLATFORMS)if(prefs.contains(storageKey(prefs,platform)))try{verifiedNow(platform,validate(platform,session(platform)));}
            catch(Exception e){if(sessionGone(e))invalidate(platform);}
        });
    }
    /**
     * 汽水核验：同一个会话在 /luna/pc/* 上是否被接受取决于客户端标识与请求方式，
     * 一次把组合试完（UA × GET/POST），取第一个真的返回 my_info 的，其余记进日志。
     */
    private JSONObject validateQishui(String value)throws Exception{
        String route="/luna/pc/me?aid=386088";
        String[] agents={"LunaPC/3.0.0(290101097)","Luna/19.1.0 Android",null};
        for(String agent:agents){
            for(int verb=0;verb<2;verb++){
                String label=(verb==0?"get":"post")+" ua="+(agent==null?"default":agent.split("[/(]")[0]);
                try{
                    JSONObject reply=verb==0
                        ?PlatformCatalog.get(PlatformCatalog.QS,route,value,512*1024,agent)
                        :PlatformCatalog.post(PlatformCatalog.QS,route,value,"{}",512*1024,agent);
                    JSONObject profile=reply.optJSONObject("my_info");
                    if(profile==null)profile=PlatformCatalog.obj(reply.optJSONObject("data"),"my_info");
                    Diagnostics.log("qishui-login","me "+label+" status="+reply.optString("status_code")+" profile="+(profile!=null));
                    if(profile!=null)return profileOf(profile);
                }catch(Exception e){
                    Diagnostics.log("qishui-login","me "+label+" fail "+PublicHttps.message(e,""));
                }
            }
        }
        throw new SessionGone("平台未确认登录，会话可能已失效。");
    }
    private JSONObject profileOf(JSONObject profile)throws Exception{
        String id=profile.optString("uid",profile.optString("id"));
        if(!PlatformCatalog.songId(id))throw new SessionGone("平台未确认登录，会话可能已失效。");
        return new JSONObject().put("id",id)
            .put("nickname",Library.label(profile.optString("nickname"),PlatformCatalog.name(PlatformCatalog.QS)+"用户",40));
    }
    private JSONObject validate(String platform,String value)throws Exception{
        if(PlatformCatalog.QQ.equals(platform))return QqMusic.profile(value);
        if(PlatformCatalog.QS.equals(platform))return validateQishui(value);
        String path=platform.equals(PlatformCatalog.WY)?"/api/nuser/account/get":"/luna/pc/me";
        JSONObject data=PlatformCatalog.get(platform,path,value,512*1024);
        JSONObject profile=data.optJSONObject(platform.equals(PlatformCatalog.WY)?"profile":"my_info");
        if(profile==null&&platform.equals(PlatformCatalog.QS))profile=PlatformCatalog.obj(data.optJSONObject("data"),"my_info");
        String id=profile==null?"":profile.optString(platform.equals(PlatformCatalog.WY)?"userId":"uid",profile.optString("id"));
        if(!PlatformCatalog.songId(id))throw new SessionGone("平台未确认登录，会话可能已失效。");
        return new JSONObject().put("id",id).put("nickname",Library.label(profile.optString("nickname"),PlatformCatalog.name(platform)+"用户",50));
    }
    private void verifiedNow(String platform,JSONObject profile){synchronized(verified){verified.put(platform,profile);}send("account-state",state());}
    private void invalidate(String platform){synchronized(verified){verified.remove(platform);}send("account-state",state());}
    void refresh(String platform){
        if(!PlatformCatalog.accountPlatform(platform))return;
        IO.execute(()->{
            if(closed)return;
            try{verifiedNow(platform,validate(platform,session(platform)));}
            catch(Exception e){
                // Losing the network must not look like losing the account.
                if(sessionGone(e)){
                    invalidate(platform);
                    send("account-error","未能验证 "+PlatformCatalog.name(platform)+" 的登录。会话可能已失效，请重新关联账号。");
                }else send("account-error","网络不可用，已保留上次的登录状态（"+PlatformCatalog.name(platform)+"）。");
            }
        });
    }
    void disconnect(String platform){
        if(!PlatformCatalog.accountPlatform(platform))return;
        IO.execute(()->{SharedPreferences.Editor change=prefs.edit().remove(platform);if(PlatformCatalog.QQ.equals(platform))change.remove(QQ_MOBILE);
            if(change.commit()){invalidate(platform);send("account-notice","已断开听屿与该账号的关联。");}
            else send("account-error","无法保存断开状态。");});
    }
    private void associate(String platform,String raw,Runnable success){associateResult(platform,raw,ok->{if(ok)success.run();});}
    private void associateResult(String platform,String raw,java.util.function.Consumer<Boolean> done){associateResult(platform,platform,raw,()->true,done);}
    private void associateResult(String platform,String key,String raw,java.util.function.BooleanSupplier active,java.util.function.Consumer<Boolean> done){
        IO.execute(()->{
            if(closed||!active.getAsBoolean())return;
            try{
                String value=filterSession(platform,raw);JSONObject profile=validate(platform,value);
                if(closed||!active.getAsBoolean())return;
                store(key,value);verifiedNow(platform,profile);
                activity.runOnUiThread(()->{if(!closed){done.accept(true);Toast.makeText(activity,"平台已确认登录",Toast.LENGTH_SHORT).show();}});
            }catch(Exception e){
                if(closed||!active.getAsBoolean())return;
                // A timeout never proves the pasted/QR session is bad, so the wording says which it was.
                final boolean gone=sessionGone(e);
                activity.runOnUiThread(()->{if(!closed){done.accept(false);Toast.makeText(activity,
                    gone?"未能确认平台登录，会话可能已失效。可在账号页重新验证。":"网络不可用，未能确认登录；原有关联未改动。",Toast.LENGTH_LONG).show();}});
                send("account-error",(gone?"未能确认 ":"网络不可用，未能确认 ")+PlatformCatalog.name(platform)+" 登录，原有关联未被覆盖。");
            }
        });
    }
    void begin(String platform,boolean website){
        if(!PlatformCatalog.accountPlatform(platform))return;
        activity.runOnUiThread(()->{
            if(closed||activity.isFinishing()||nativeDialog!=null&&nativeDialog.isShowing())return;
            if(PlatformCatalog.QS.equals(platform)){
                // 网页登录：在 WebView 里走一遍官方网页（含验证），再从 cookie jar 取会话。
                if(website){openWebsite(platform);return;}
                nativeDialog=QishuiLogin.show(activity,(cookie,done)->associateResult(platform,cookie,done),()->importLocal(PlatformCatalog.QS));
                return;
            }
            if(PlatformCatalog.QQ.equals(platform)){
                if(website)nativeDialog=QqMobileLogin.show(activity,(cookie,active,done)->associateResult(platform,QQ_MOBILE,cookie,active,done));
                return;
            }
            if(!website){importLocal(platform);return;}
            BiConsumer<String,java.util.function.Consumer<Boolean>> confirm=(cookie,done)->associateResult(platform,cookie,done);
            nativeDialog=NeteaseLogin.show(activity,confirm,()->openWebsite(platform));
        });
    }
    private void importLocal(String platform){
        EditText field=new EditText(activity);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine(true);field.setHint("仅在此处粘贴自己的平台会话");field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);int padding=(int)(18*activity.getResources().getDisplayMetrics().density);body.setPadding(padding,0,padding,0);
        TextView desc=new TextView(activity);desc.setText("在你自己的浏览器里登录该平台后复制会话，粘到下面。会话只在本机加密保存，只发给对应平台核验，不经其他服务器；不要发给别人。");
        Button paste=new Button(activity);paste.setText("从剪贴板粘贴");
        paste.setOnClickListener(v->{
            android.content.ClipboardManager clips=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence text=clips!=null&&clips.hasPrimaryClip()&&clips.getPrimaryClip()!=null&&clips.getPrimaryClip().getItemCount()>0?clips.getPrimaryClip().getItemAt(0).coerceToText(activity):null;
            if(text==null||text.length()==0)Toast.makeText(activity,"剪贴板里没有可粘贴的会话。",Toast.LENGTH_SHORT).show();
            else field.setText(text.toString());
        });
        body.addView(desc);body.addView(paste);body.addView(field);
        AlertDialog box=new AlertDialog.Builder(activity).setTitle("关联 "+PlatformCatalog.name(platform)).setView(body).setNegativeButton("取消",null).setPositiveButton("验证并关联",null).create();
        nativeDialog=box;box.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);box.show();
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String raw=field.getText().toString();field.setText("");associate(platform,raw,box::dismiss);});
        box.setOnDismissListener(d->{field.setText("");nativeDialog=null;});
    }
    static boolean loginHost(String platform,String host){
        if(host==null)return false;
        if(PlatformCatalog.QQ.equals(platform))return host.matches("(?i)y\\.qq\\.com|graph\\.qq\\.com|open\\.weixin\\.qq\\.com|(?:[a-z0-9-]+\\.)*ptlogin2?\\.qq\\.com");
        if(PlatformCatalog.QS.equals(platform))return host.matches("(?i)(?:[a-z0-9-]+\\.)*(?:qishui|douyin|iesdouyin|snssdk|amemv)\\.com");
        return PlatformCatalog.WY.equals(platform)&&host.matches("(?i)(?:[a-z0-9-]+\\.)*(?:163|126|127)\\.(?:com|net)");
    }
    private void openWebsite(String platform){
        boolean qq=PlatformCatalog.QQ.equals(platform);
        boolean qs=PlatformCatalog.QS.equals(platform);
        String address=qq?QqMusic.LOGIN:qs?"https://music.douyin.com/":PlatformCatalog.WY_SITE+"/login";
        Dialog box=new Dialog(activity,android.R.style.Theme_Material_Light_NoActionBar);nativeDialog=box;
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);layout.setBackgroundColor(Color.WHITE);
        LinearLayout bar=new LinearLayout(activity);Button close=new Button(activity),verify=new Button(activity);close.setText("返回");verify.setText("验证登录");bar.addView(close);bar.addView(verify);layout.addView(bar);
        WebView login=new WebView(activity);WebSettings s=login.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setSupportMultipleWindows(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        if(qq){s.setUserAgentString(QqMusic.BROWSER_UA);s.setUseWideViewPort(true);s.setLoadWithOverviewMode(true);s.setSupportZoom(true);s.setBuiltInZoomControls(true);}
        else if(qs){
            // 抖音音乐网页是桌面排版，手机 UA + 概览模式才能看到登录入口。
            s.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
            s.setUseWideViewPort(false);
            s.setLoadWithOverviewMode(true);
            s.setSupportZoom(true);
            s.setBuiltInZoomControls(true);
            s.setTextZoom(100);
        }
        else s.setSupportZoom(false);
        s.setDisplayZoomControls(false);
        CookieManager webCookies=CookieManager.getInstance();webCookies.setAcceptThirdPartyCookies(login,true);
        login.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest request){
                android.net.Uri u=request.getUrl();
                return !"https".equals(u.getScheme())||u.getUserInfo()!=null||(u.getPort()!=-1&&u.getPort()!=443)
                    ||(request.isForMainFrame()&&!loginHost(platform,u.getHost()));
            }
        });
        // No JavaScript interface is installed on a third-party login page.
        layout.addView(login,new LinearLayout.LayoutParams(-1,0,1));box.setContentView(layout);box.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        box.setOnDismissListener(d->{login.stopLoading();login.destroy();if(nativeDialog==box)nativeDialog=null;});
        close.setOnClickListener(v->box.dismiss());
        verify.setOnClickListener(v->{
            String cookie=empty(webCookies.getCookie(address));
            if(qs){
                // 会话可能落在任一个域上，把几个都拼起来再交给平台判断。
                StringBuilder all=new StringBuilder(cookie);
                for(String url:new String[]{"https://api.qishui.com/","https://www.qishui.com/","https://qishui.com/","https://www.douyin.com/"}){
                    String more=webCookies.getCookie(url);
                    if(more==null||more.isEmpty()||all.indexOf(more)>=0)continue;
                    if(all.length()>0)all.append("; ");
                    all.append(more);
                }
                cookie=all.toString();
            }
            if(!hasSession(platform,cookie)){
                Toast.makeText(activity,"请先在平台网页完成登录，再点「验证登录」。",Toast.LENGTH_LONG).show();return;
            }
            verify.setEnabled(false);
            associateResult(platform,cookie,ok->{if(ok)box.dismiss();else if(box.isShowing())verify.setEnabled(true);});
        });
        box.show();login.loadUrl(address);
    }
    /** True only when the platform's own allow-list finds its session cookie (网易云: MUSIC_U). */
    static boolean hasSession(String platform,String cookies){
        try{filterSession(platform,cookies);return true;}catch(IOException e){return false;}
    }
    /** /luna/pc/* 只认 PC 客户端标识；用浏览器 UA 会被当成非客户端。 */
    private static final String QS_PC_UA="LunaPC/3.3.0(359450208)";
    /** myMusic 的 pcAppParams：设备身份要跨请求稳定，否则服务端把每次请求都当成新设备。 */
    private String qsPcQuery(){
        String dev=activity.getSharedPreferences("qishui_login_device",Context.MODE_PRIVATE).getString("device","");
        if(dev.isEmpty()||!dev.matches("[0-9]{10,20}"))dev="7398712345678901";
        return "aid=386088&app_name=luna_pc&region=cn&geo_region=cn&os_region=cn&sim_region="
            +"&device_id="+dev+"&cdid=&iid="+dev+"&fp="+dev
            +"&version_name=3.3.0&version_code=30030000&channel=official&build_mode=master"
            +"&network_carrier=&ac=wifi&tz_name=Asia%2FShanghai&resolution="
            +"&device_platform=windows&device_type=Windows&os_version=Windows%2011";
    }
    void playlists(String platform,int request){
        if(!PlatformCatalog.accountPlatform(platform))return;
        IO.execute(()->{
            if(closed)return;
            try{
                String value=session(platform);JSONObject profile=validate(platform,value);verifiedNow(platform,profile);
                if(PlatformCatalog.QQ.equals(platform)){
                    JSONArray output=QqMusic.playlists(value,profile);
                    send("account-playlists",new JSONObject().put("request",request).put("platform",platform).put("rows",output));return;
                }
                boolean wy=platform.equals(PlatformCatalog.WY);
                JSONObject response=null;
                JSONArray entries=null;
                if(wy){
                    response=PlatformCatalog.get(platform,"/api/user/playlist?uid="+profile.optString("id")+"&limit=100&offset=0",value,2*1024*1024);
                    entries=response.optJSONArray("playlist");
                }else{
                    // 参考实现只用 aid + version_code；带不认识的 cursor/count 会被网关直接拒。
                    String pc=qsPcQuery();
                    for(String query:new String[]{"/luna/pc/me/playlist?aid=386088&version_code=30000000","/luna/pc/me/playlist?"+pc,"/luna/pc/me/playlist?"+pc+"&cursor=0&count=50"}){
                        try{
                            JSONObject reply=PlatformCatalog.get(platform,query,value,2*1024*1024,QS_PC_UA);
                            JSONArray found=reply.optJSONArray("playlists");
                            if(found==null)found=reply.optJSONArray("my_playlists");
                            JSONObject inner=reply.optJSONObject("data");
                            if(found==null&&inner!=null){found=inner.optJSONArray("playlists");if(found==null)found=inner.optJSONArray("my_playlists");}
                            Diagnostics.log("qishui-account","playlist "+query+" status="+reply.optString("status_code")+" rows="+(found==null?-1:found.length()));
                            response=reply;
                            if(found!=null){entries=found;break;}
                        }catch(Exception e){
                            Diagnostics.log("qishui-account","playlist "+query+" fail "+PublicHttps.message(e,""));
                        }
                    }
                    if(entries==null&&response!=null)Diagnostics.log("qishui-account","playlist body="+shape(response,2));
                }
                if(entries==null)throw new IOException("平台未返回可读取的个人歌单。");
                JSONArray output=new JSONArray();
                for(int i=0;entries!=null&&i<Math.min(100,entries.length());i++){
                    JSONObject item=entries.optJSONObject(i);if(item==null)continue;
                    JSONObject row=item.optJSONObject("playlist");if(row==null)row=item;
                    String id=row.optString("id",row.optString("playlist_id",row.optString("group_id")));
                    if(PlatformCatalog.songId(id))output.put(new JSONObject().put("id",id).put("title",Library.label(row.optString("title",row.optString("name")),"未命名歌单",100)).put("count",row.optInt("count_tracks",row.optInt("trackCount",0))).put("cover",PlatformCatalog.QS.equals(platform)?PlatformCatalog.qsImage(row.optJSONObject("url_cover")):Library.label(row.optString("coverImgUrl",row.optString("cover_url","")),"",300)).put("stamp",Library.label(row.optString("updateTime",row.optString("update_time",String.valueOf(row.optInt("count_tracks",row.optInt("trackCount",0))))),"",40)));
                }
                send("account-playlists",new JSONObject().put("request",request).put("platform",platform).put("rows",output));
            }catch(Exception e){
                Diagnostics.log("qishui-account","playlist fail "+PublicHttps.message(e,""));
                final boolean gone=sessionGone(e);
                if(gone)invalidate(platform);
                try{send("account-playlists",new JSONObject().put("request",request).put("platform",platform)
                    .put("error",gone?"未能读取个人歌单，请验证账号后重试。":"网络不可用，未能读取个人歌单；已保留上次的登录状态。"));}catch(Exception ignored){}
            }
        });
    }
    /** Liked songs and recently played. Both are cookie-only endpoints, no request signing needed. */
    /** Account-personalised Qishui feed; needs the session cookie and returns no play urls by itself. */
    AudiusCatalog.Result qishuiFeed(int limit)throws Exception{
        String value=session(PlatformCatalog.QS);
        JSONObject profile=validate(PlatformCatalog.QS,value);verifiedNow(PlatformCatalog.QS,profile);
        return new AudiusCatalog.Result("汽水 · 个性化推荐",QishuiCar.pcSongs(value,limit),0);
    }
    AudiusCatalog.Result accountTracks(String platform,String kind,int limit)throws Exception{
        if(!PlatformCatalog.QS.equals(platform))throw new IOException("这个平台暂不支持读取收藏或最近播放。");
        String value=session(platform);JSONObject profile=validate(platform,value);verifiedNow(platform,profile);
        boolean recent="recent".equals(kind);
        String path=(recent?"/luna/pc/me/recently-played-media":"/luna/pc/me/collection/mixed")
            +"?"+qsPcQuery()+(recent?"&cursor=0&count="+Math.max(1,Math.min(100,limit)):"");
        JSONObject body=PlatformCatalog.get(platform,path,value,2*1024*1024,QS_PC_UA);
        if(!recent&&body.optJSONArray("mixed_collections")==null){
            try{body=PlatformCatalog.post(platform,path,value,"{}",2*1024*1024,QS_PC_UA);}
            catch(Exception e){Diagnostics.log("qishui-account","liked post fail "+PublicHttps.message(e,""));}
        }
        Diagnostics.log("qishui-account","kind="+kind+" keys="+body.names());
        // 最近播放回包里列表叫 media；收藏混排叫 mixed_collections；其余是历史写法的兼容。
        JSONArray rows=body.optJSONArray(recent?"media":"mixed_collections");
        if(rows==null&&recent)rows=body.optJSONArray("items");
        if(rows==null)rows=body.optJSONArray("media_entities");
        if(rows==null&&!recent)rows=body.optJSONArray("media");
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        if(rows!=null&&rows.length()>0)Diagnostics.log("qishui-account","row0="+shape(rows.opt(0),2));
        if(rows==null)Diagnostics.log("qishui-account","body="+shape(body,2));
        for(int i=0;i<(rows==null?0:rows.length())&&out.size()<limit;i++){
            Library.Track track=sodaTrack(rows.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        if(!recent&&out.isEmpty()){
            // 「我喜欢的」在汽水里就是一个歌单，收藏混排读不到时直接打开那个歌单。
            String likedId=likedPlaylistId(value);
            if(!likedId.isEmpty()){
                AudiusCatalog.Result detail=qishuiDetail(likedId,value,limit);
                Diagnostics.log("qishui-account","liked via playlist "+likedId+" rows="+detail.tracks.size());
                return detail;
            }
        }
        return new AudiusCatalog.Result(recent?"汽水 · 最近播放":"汽水 · 我喜欢的",new java.util.ArrayList<>(out.values()),0);
    }
    /**
     * 汽水歌单详情：GET /luna/pc/playlist/detail?playlist_id=…&cursor=0&count=N（带 PC 客户端参数）。
     * 参考实现用 POST /luna/playlist/detail，但客户端实际用的是 PC 网关这一条，两条都试。
     */
    private AudiusCatalog.Result qishuiDetail(String id,String value,int limit)throws Exception{
        int count=Math.max(1,Math.min(100,limit));
        String query="/luna/pc/playlist/detail?playlist_id="+PlatformCatalog.enc(id)
            +"&cursor=0&count="+count+"&aid=386088&version_code=30000000";
        String richQuery="/luna/pc/playlist/detail?playlist_id="+PlatformCatalog.enc(id)
            +"&cursor=0&count="+count+"&"+qsPcQuery();
        JSONObject reply=null;
        String title="汽水歌单";
        for(int attempt=0;attempt<3;attempt++){
            try{
                if(attempt==0)reply=PlatformCatalog.get(PlatformCatalog.QS,query,value,2*1024*1024,QS_PC_UA);
                else if(attempt==1)reply=PlatformCatalog.get(PlatformCatalog.QS,richQuery,value,2*1024*1024,QS_PC_UA);
                else{
                    JSONObject payload=new JSONObject().put("playlist_id",id).put("cursor",0).put("count",count);
                    reply=PlatformCatalog.post(PlatformCatalog.QS,"/luna/playlist/detail",value,payload.toString(),2*1024*1024,QS_PC_UA);
                }
            }catch(Exception e){
                Diagnostics.log("qishui-account","detail attempt"+attempt+" fail "+PublicHttps.message(e,""));
                continue;
            }
            Diagnostics.log("qishui-account","detail attempt"+attempt+" status="+reply.optString("status_code")+" keys="+reply.names());
            JSONArray rows=detailRows(reply);
            if(rows!=null&&rows.length()>0){
                title=detailTitle(reply,title);
                return new AudiusCatalog.Result(title,detailTracks(rows,limit),0);
            }
        }
        if(reply!=null)Diagnostics.log("qishui-account","detail body="+shape(reply,2));
        return new AudiusCatalog.Result(detailTitle(reply,title),new java.util.ArrayList<>(),0);
    }
    /** 在个人歌单里找「我喜欢的」那个歌单（名字带“喜欢”，或平台的固定 id）。 */
    private String likedPlaylistId(String value){
        try{
            String pc=qsPcQuery();
            JSONArray rows=null;
            for(String query:new String[]{"/luna/pc/me/playlist?"+pc,"/luna/pc/me/playlist?"+pc+"&cursor=0&count=50"}){
                JSONObject reply=PlatformCatalog.get(PlatformCatalog.QS,query,value,2*1024*1024,QS_PC_UA);
                rows=reply.optJSONArray("playlists");
                if(rows==null)rows=reply.optJSONArray("my_playlists");
                JSONObject inner=reply.optJSONObject("data");
                if(rows==null&&inner!=null)rows=inner.optJSONArray("playlists");
                if(rows!=null&&rows.length()>0)break;
            }
            if(rows==null)return "";
            String first="";
            for(int i=0;i<rows.length();i++){
                JSONObject row=rows.optJSONObject(i);
                if(row==null)continue;
                String id=row.optString("id",row.optString("playlist_id"));
                if(!PlatformCatalog.songId(id))continue;
                if(first.isEmpty())first=id;
                String name=row.optString("title",row.optString("name"));
                if(name.contains("喜欢")){
                    Diagnostics.log("qishui-account","liked playlist \""+name+"\" id="+id);
                    return id;
                }
            }
            return first;
        }catch(Exception e){
            Diagnostics.log("qishui-account","liked lookup fail "+PublicHttps.message(e,""));
            return "";
        }
    }
    private static JSONArray detailRows(JSONObject reply){
        if(reply==null)return null;
        for(String key:new String[]{"media_list","media_resources","media","tracks","items","medias"}){
            JSONArray rows=reply.optJSONArray(key);
            if(rows!=null)return rows;
        }
        JSONObject playlist=reply.optJSONObject("playlist");
        if(playlist!=null)for(String key:new String[]{"media_list","media_resources","media","tracks","items"}){
            JSONArray rows=playlist.optJSONArray(key);
            if(rows!=null)return rows;
        }
        return null;
    }
    private static String detailTitle(JSONObject reply,String fallback){
        if(reply==null)return fallback;
        JSONObject playlist=reply.optJSONObject("playlist");
        String name=(playlist==null?reply:playlist).optString("title",(playlist==null?reply:playlist).optString("name"));
        return Library.label(name,fallback,100);
    }
    private static java.util.ArrayList<Library.Track> detailTracks(JSONArray rows,int limit){
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<rows.length()&&out.size()<limit;i++){
            Library.Track track=sodaTrack(rows.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        return new java.util.ArrayList<>(out.values());
    }
    private static JSONObject firstObj(JSONObject node,String... keys){
        for(String key:keys){
            Object value=node.opt(key);
            JSONObject direct=asObject(value);
            if(direct!=null)return direct;
            if(value instanceof JSONArray){JSONObject row=((JSONArray)value).optJSONObject(0);if(row!=null)return row;}
        }
        return null;
    }
    /** 找一个带 id、带标题的对象（限深，避免在回包上乱走）。 */
    /** 回包里常见「字段值是 JSON 字符串」，这里统一拆成对象。 */
    private static JSONObject asObject(Object value){
        if(value instanceof JSONObject)return (JSONObject)value;
        if(value instanceof String){
            String text=((String)value).trim();
            if(text.startsWith("{"))try{return new JSONObject(text);}catch(org.json.JSONException ignored){return null;}
        }
        return null;
    }
    private static JSONObject deepTrack(Object value,int depth){
        if(value==null||depth<=0)return null;
        if(value instanceof JSONArray){
            JSONArray array=(JSONArray)value;
            for(int i=0;i<Math.min(4,array.length());i++){
                JSONObject hit=deepTrack(array.opt(i),depth-1);
                if(hit!=null)return hit;
            }
            return null;
        }
        JSONObject obj=asObject(value);
        if(obj==null)return null;
        String id=obj.optString("id"), title=obj.optString("name",obj.optString("title"));
        if(!"".equals(id)&&!"".equals(title)&&PlatformCatalog.trackId(PlatformCatalog.QS,id))return obj;
        JSONObject base=obj.optJSONObject("base_info");
        if(base!=null&&PlatformCatalog.trackId(PlatformCatalog.QS,base.optString("id")))return base;
        java.util.Iterator<String> keys=obj.keys();
        while(keys.hasNext()){
            String key=keys.next();
            JSONObject hit=deepTrack(obj.opt(key),depth-1);
            if(hit!=null)return hit;
        }
        return null;
    }
    /** 调试用：只印键名和类型，不印内容。 */
    private static String shape(Object value,int depth){
        if(value==null)return "null";
        if(value instanceof JSONArray)return "["+((JSONArray)value).length()+"]"+(depth>1&&((JSONArray)value).length()>0?"("+shape(((JSONArray)value).opt(0),depth-1)+")":"");
        if(value instanceof JSONObject){
            JSONObject obj=(JSONObject)value;
            StringBuilder out=new StringBuilder("{");
            java.util.Iterator<String> keys=obj.keys();
            int n=0;
            while(keys.hasNext()&&n<8){
                String key=keys.next();
                if(n++>0)out.append(',');
                out.append(key).append(':');
                Object child=obj.opt(key);
                if(depth>0&&(child instanceof JSONObject||child instanceof JSONArray))out.append(shape(child,depth-1));
                else out.append(child instanceof String?"s":child instanceof Number?"n":child instanceof Boolean?"b":"?");
            }
            return out.append('}').toString();
        }
        return value.getClass().getSimpleName();
    }
    private static Library.Track sodaTrack(JSONObject raw){
        if(raw==null)return null;
        JSONObject node=firstObj(raw,"track","track_entity","media");
        if(node!=null&&node.optJSONObject("track")!=null)node=node.optJSONObject("track");
        if(node==null)node=raw;
        JSONObject base=firstObj(node,"base_info","baseInfo");
        if(base==null)base=node;
        String id=base.optString("id",node.optString("id"));
        String title=base.optString("name",base.optString("title"));
        if(!PlatformCatalog.trackId(PlatformCatalog.QS,id)||title.isEmpty()){
            // 回包结构没摸清时不要放弃：往下钻，找第一个像曲目的对象。
            JSONObject found=deepTrack(raw,4);
            if(found==null)return null;
            base=found;node=found;
            id=found.optString("id");
            title=found.optString("name",found.optString("title"));
            if(!PlatformCatalog.trackId(PlatformCatalog.QS,id)||title.isEmpty())return null;
        }
        String artist=TrackCredits.names(base,"singer_list","singers","singer","artists","artist");
        int duration=base.optInt("duration",0);
        if(duration>0&&duration<3600)duration*=1000;
        Library.Track track=Library.networkTrack(PlatformCatalog.QS,id,Library.label(title,"",160),
            artist.isEmpty()?"未知歌手":artist,duration);
        JSONObject cover=firstObj(base,"url_cover","urlCover");
        if(cover==null)cover=firstObj(node,"url_cover","urlCover");
        if(cover==null){
            // 歌单详情里的封面挂在专辑上（entity.track.album.url_cover），不是曲目自己。
            JSONObject album=firstObj(base,"album","al");
            if(album==null)album=firstObj(node,"album","al");
            if(album!=null)cover=firstObj(album,"url_cover","urlCover","cover","cover_url");
        }
        String art=PlatformCatalog.qsImage(cover);
        return art.isEmpty()?track:track.withArtwork(art);
    }
    /** 配了签名器，默认模式就能走账号口味而不是匿名车载流。 */
    boolean hasSigner(){return !signerUrl().trim().isEmpty();}
    /** 签名器（libmssdk 兼容）配置：本机或局域网上的签名服务地址 + 可选 Token。 */
    String signerUrl(){return activity.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).getString("url","");}
    String signerToken(){return activity.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).getString("token","");}
    void saveSigner(String url,String token){
        activity.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).edit()
            .putString("url",Library.label(url.trim(),"",300))
            .putString("token",Library.label(token.trim(),"",200)).apply();
    }
    /**
     * 问签名器要一组签名头。支持两种服务：
     *  - 自带契约（本机 signer.cjs）：{"url","method","body","headers"} → {"ok","headers"}
     *  - openhongguo（unidbg 跑安卓 libmetasec_ml.so）：{"url","body_hex"} → {"headers"}
     * 汽水签名覆盖「URL + 请求头」，所以必须把即将发送的头交给第一类服务；第二类只吃 URL 与 body。
     */
    private java.util.Map<String,String> signLuna(String url,String body,String cookie)throws Exception{return signLuna(activity,url,body,cookie);}
    static java.util.Map<String,String> signLuna(Context context,String url,String body,String cookie)throws Exception{
        String endpoint=context.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).getString("url","").trim();
        if(endpoint.isEmpty())throw new IOException("还没有配置签名器地址。");
        String agent="LunaPC/3.5.2(432650163)";
        java.util.Map<String,String> sent=new java.util.LinkedHashMap<>();
        sent.put("User-Agent",agent);
        sent.put("Content-Type","application/json; charset=utf-8");
        sent.put("X-SS-STUB",md5Upper(body));
        if(cookie!=null&&!cookie.isEmpty())sent.put("Cookie",cookie);
        sent.put("x-luna-background-type","foreground");
        sent.put("x-luna-is-background-req","0");
        sent.put("x-luna-is-local-user","1");
        boolean openhongguo=endpoint.contains("/feature-hash");
        JSONObject request=new JSONObject();
        if(openhongguo){
            request.put("url",url);
            if(body!=null&&!body.isEmpty())request.put("body_hex",hexOf(body));
        }else{
            JSONObject headerPayload=new JSONObject();
            for(java.util.Map.Entry<String,String> e:sent.entrySet())headerPayload.put(e.getKey(),e.getValue());
            request.put("url",url).put("method","POST").put("body",body==null?"":body)
                .put("ts_ms",System.currentTimeMillis()).put("headers",headerPayload);
        }
        java.net.HttpURLConnection conn=(java.net.HttpURLConnection)java.net.URI.create(endpoint).toURL().openConnection();
        conn.setUseCaches(false);conn.setConnectTimeout(8000);conn.setReadTimeout(25000);
        conn.setRequestMethod("POST");conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type","application/json; charset=utf-8");
        String token=context.getSharedPreferences("qishui_signer",Context.MODE_PRIVATE).getString("token","").trim();
        if(!token.isEmpty()){
            conn.setRequestProperty("Authorization","Bearer "+token);
            conn.setRequestProperty("X-Signer-Token",token);
        }
        byte[] payload=request.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(payload.length);
        try(java.io.OutputStream stream=conn.getOutputStream()){stream.write(payload);}
        int code=conn.getResponseCode();
        String text;
        try(java.io.InputStream in=code>=200&&code<300?conn.getInputStream():conn.getErrorStream()){
            text=in==null?"":new String(LyricsLookup.readBounded(in,256*1024),java.nio.charset.StandardCharsets.UTF_8);
        }finally{conn.disconnect();}
        if(code!=200)throw new IOException("签名器返回 HTTP "+code+(text.isEmpty()?"":"："+Library.label(text,"",160)));
        JSONObject root=new JSONObject(text);
        if(root.has("ok")&&!root.optBoolean("ok")){
            throw new IOException("签名器拒绝签名："+root.optString("error",root.optString("message","未知原因")));
        }
        java.util.Map<String,String> out=new java.util.LinkedHashMap<>(sent);
        JSONObject headers=root.optJSONObject("headers");
        if(headers!=null){
            java.util.Iterator<String> keys=headers.keys();
            while(keys.hasNext()){
                String key=keys.next();
                String value=headers.optString(key);
                if(key.isEmpty()||value.isEmpty()||"Cookie".equalsIgnoreCase(key))continue;
                if("X-Neptune".equalsIgnoreCase(key))continue;
                out.put(key,value);
            }
        }
        boolean signed=false;
        for(String name:new String[]{"x-helios","x-medusa"})
            for(String key:out.keySet())
                if(key.equalsIgnoreCase(name)&&!out.get(key).isEmpty())signed=true;
        if(!signed)throw new IOException("签名器没有返回签名头。");
        return out;
    }
    private static String hexOf(String text){
        StringBuilder out=new StringBuilder();
        for(byte b:text.getBytes(java.nio.charset.StandardCharsets.UTF_8))out.append(String.format("%02x",b));
        return out.toString();
    }
    private static String md5Upper(String text){
        try{
            java.security.MessageDigest digest=java.security.MessageDigest.getInstance("MD5");
            byte[] bytes=digest.digest((text==null?"":text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder out=new StringBuilder();
            for(byte b:bytes)out.append(String.format("%02X",b));
            return out.toString();
        }catch(java.security.NoSuchAlgorithmException e){return "";}
    }
    /** luna 网关参数（App 客户端口径）。 */
    private static String lunaQuery(){
        return "&aid=386088&app_name=luna&device_platform=android&version_name=19.1.0&version_code=19010000&channel=official&region=cn&geo_region=cn&os_region=cn";
    }
    /**
     * 账号个性化推荐：走 beta-luna 的 feed/song-tab，但请求由签名页发出——
     * 这条接口对非客户端设备直接回 1000006，只有签名页那套身份才认。
     */
    AudiusCatalog.Result personalFeed(String platform,int limit)throws Exception{
        String value=session(platform);JSONObject profile=validate(platform,value);verifiedNow(platform,profile);
        JSONObject payload=new JSONObject()
            .put("played_media",new org.json.JSONArray())
            .put("is_first_request",true)
            .put("with_client_cache",false)
            .put("is_did_first_request",false)
            .put("count",Math.max(1,Math.min(30,limit)))
            .put("feed_preference",new JSONObject()
                .put("scene_mode_id",JSONObject.NULL).put("scene_mode_select_time",JSONObject.NULL)
                .put("preference_mode",JSONObject.NULL).put("total_request_count",1)
                .put("preference_mode_request_count",1).put("current_mode_request_count",1));
        JSONObject reply;
        String feedUrl="https://api.qishui.com/luna/pc/feed/song-tab?"+qsPcQuery()+"&version_name=3.5.2&version_code=30050200";
        if(!signerUrl().isEmpty()){
            java.util.Map<String,String> signed;
            try{
                signed=signLuna(feedUrl,payload.toString(),value);
            }catch(Exception e){
                Diagnostics.log("qishui-account","personal sign fail "+PublicHttps.message(e,""));
                throw e;
            }
            Diagnostics.log("qishui-account","personal signed="+signed.keySet());
            try{
                reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,
                    feedUrl.substring(feedUrl.indexOf("/luna/")),value,payload.toString(),2*1024*1024,"LunaPC/3.5.2(432650163)",signed);
            }catch(Exception e){
                Diagnostics.log("qishui-account","personal post fail "+PublicHttps.message(e,""));
                throw e;
            }
        }else{
            // 没有签名器：官方算法流要不到，就用账号数据 + 平台的相关推荐拼一条。
            return new AudiusCatalog.Result("汽水 · 按我的口味",localTaste(value,limit),0);
        }
        Diagnostics.log("qishui-account","personal status="+reply.optString("status_code")+" keys="+reply.names());
        JSONObject data=reply.optJSONObject("data");
        JSONArray rows=(data==null?reply:data).optJSONArray("items");
        if(rows==null&&data!=null)rows=data.optJSONArray("media");
        if(rows==null)Diagnostics.log("qishui-account","personal body="+shape(reply,2));
        else if(rows.length()>0)Diagnostics.log("qishui-account","personal row0="+shape(rows.opt(0),3));
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<(rows==null?0:rows.length())&&out.size()<limit;i++){
            Library.Track track=sodaTrack(rows.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        return new AudiusCatalog.Result("汽水 · 按我的口味",new java.util.ArrayList<>(out.values()),0);
    }
    /**
     * 不用签名的口味流：最近播放当种子去问「相关推荐」，再混进我喜欢的与个人歌单。
     * 相关推荐（/luna/playlist/related_media）只要求登录会话，不要求应用签名。
     */
    private java.util.List<Library.Track> localTaste(String value,int limit){
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        String seed="";
        try{
            for(Library.Track track:accountTracks(PlatformCatalog.QS,"recent",8).tracks){
                out.putIfAbsent(track.source,track);
                if(seed.isEmpty())seed=track.source;
            }
        }catch(Exception e){Diagnostics.log("qishui-account","taste recent fail "+PublicHttps.message(e,""));}
        if(!seed.isEmpty()){
            try{
                String body=new JSONObject().put("track_id",seed).put("count",Math.max(10,Math.min(30,limit))).toString();
                JSONObject reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,
                    "/luna/playlist/related_media?"+qsPcQuery(),value,body,2*1024*1024,QS_PC_UA,null);
                JSONArray rows=detailRows(reply);
                Diagnostics.log("qishui-account","taste related seed="+seed+" keys="+reply.names()+" rows="+(rows==null?-1:rows.length()));
                if(rows==null)Diagnostics.log("qishui-account","taste related body="+shape(reply,2));
                for(int i=0;rows!=null&&i<rows.length()&&out.size()<limit;i++){
                    Library.Track track=sodaTrack(rows.optJSONObject(i));
                    if(track!=null)out.putIfAbsent(track.source,track);
                }
            }catch(Exception e){Diagnostics.log("qishui-account","taste related fail "+PublicHttps.message(e,""));}
        }
        try{
            for(Library.Track track:accountTracks(PlatformCatalog.QS,"liked",Math.max(10,limit)).tracks){
                if(out.size()>=limit)break;
                out.putIfAbsent(track.source,track);
            }
        }catch(Exception ignored){}
        try{
            String pc=qsPcQuery();
            JSONObject reply=PlatformCatalog.get(PlatformCatalog.QS,"/luna/pc/me/playlist?aid=386088&version_code=30000000",value,2*1024*1024,QS_PC_UA);
            JSONArray rows=reply.optJSONArray("playlists");
            for(int i=0;rows!=null&&i<rows.length()&&out.size()<limit;i++){
                String id=rows.optJSONObject(i)==null?"":rows.optJSONObject(i).optString("id");
                if(!PlatformCatalog.songId(id))continue;
                for(Library.Track track:qishuiDetail(id,value,Math.min(10,limit)).tracks){
                    if(out.size()>=limit)break;
                    out.putIfAbsent(track.source,track);
                }
            }
        }catch(Exception e){Diagnostics.log("qishui-account","taste playlists fail "+PublicHttps.message(e,""));}
        return new java.util.ArrayList<>(out.values());
    }
    AudiusCatalog.Result detail(String platform,String id,int limit)throws Exception{
        String value=session(platform);JSONObject profile=validate(platform,value);verifiedNow(platform,profile);
        if(PlatformCatalog.QQ.equals(platform))return QqMusic.detail(id,value,profile.optString("encryptedId"),limit);
        if(PlatformCatalog.QS.equals(platform))return qishuiDetail(id,value,limit);
        return PlatformCatalog.detail(platform,id,value,limit);
    }
}
