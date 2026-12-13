package app.tingyu.music;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.text.InputType;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Account credentials stay outside the UI JavaScript bridge and are sent only to their first-party host. */
final class PlatformAccounts {
    private static final ExecutorService IO=Executors.newSingleThreadExecutor();
    private static final String ALIAS="tingyu-platform-sessions-v1";
    private final Activity activity;
    private final SharedPreferences prefs;
    private final BiConsumer<String,String> event;
    private final Map<String,JSONObject> verified=new LinkedHashMap<>();
    private final java.util.Set<String> rejected=new java.util.HashSet<>();
    private volatile boolean closed;
    private Dialog nativeDialog;
    PlatformAccounts(Activity activity,BiConsumer<String,String> event){
        this.activity=activity;this.event=event;prefs=activity.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE);
    }
    void close(){closed=true;dismissLogin();}
    void dismissLogin(){Dialog dialog=nativeDialog;nativeDialog=null;if(dialog!=null)dialog.dismiss();}
    private void send(String key,Object data){if(!closed)event.accept(key,String.valueOf(data));}
    private static String empty(String s){return s==null?"":s;}
    static String filterSession(String platform,String value)throws IOException{
        if(!PlatformCatalog.accountPlatform(platform)||value==null||value.length()>16000||value.indexOf('\r')>=0||value.indexOf('\n')>=0)throw new IOException("不是有效的平台会话格式。");
        String allow=PlatformCatalog.WY.equals(platform)?"MUSIC_U|__csrf|NMTID":PlatformCatalog.QQ.equals(platform)?"uin|p_uin|qqmusic_uin|wxuin|musicid|qm_str_musicid|euin|qm_keyst|qqmusic_key|musickey|music_key|login_type|tmeLoginType":"sessionid|sessionid_ss|sid_tt|sid_guard|uid_tt|uid_tt_ss|passport_csrf_token|passport_csrf_token_default|ttwid|odin_tt|ssid_ucp_v1|session_tlb_tag";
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
    private void store(String platform,String cookie)throws Exception{
        String record=LocalSecretBox.seal(ALIAS,platform,cookie);
        SharedPreferences.Editor change=prefs.edit().putString(platform,record);
        if(PlatformCatalog.QQ.equals(platform)||QQ_MOBILE.equals(platform))change.putString(QQ_ACTIVE,platform);
        if(!change.commit())throw new IOException("保存平台会话失败。");
        if(PlatformCatalog.QS.equals(platform))PlaybackService.discardQishuiPlayed();
    }
    private static final String QQ_MOBILE="qq:mobile", QQ_ACTIVE="qq:active-session";
    static String storageKey(SharedPreferences prefs,String platform){
        if(!PlatformCatalog.QQ.equals(platform))return platform;
        String selected=prefs.getString(QQ_ACTIVE,"");
        if((PlatformCatalog.QQ.equals(selected)||QQ_MOBILE.equals(selected))&&prefs.contains(selected))return selected;
        return prefs.contains(QQ_MOBILE)?QQ_MOBILE:platform;
    }
    private String session(String platform)throws Exception{return decodeSession(prefs,storageKey(prefs,platform));}
    JSONObject backupAccounts()throws Exception{
        JSONObject result=new JSONObject();
        for(String platform:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS}){
            String key=storageKey(prefs,platform);if(!prefs.contains(key))continue;
            result.put(platform,new JSONObject().put("scope",key).put("session",filterSession(platform,session(platform))));
        }
        return result;
    }
    int restoreBackupAccounts(JSONObject accounts){
        int restored=0;
        for(String platform:new String[]{PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS}){
            if(closed||prefs.contains(storageKey(prefs,platform)))continue;
            JSONObject row=accounts.optJSONObject(platform);if(row==null)continue;
            try{
                String key=PlatformCatalog.QQ.equals(platform)&&QQ_MOBILE.equals(row.optString("scope"))?QQ_MOBILE:platform;
                String value=filterSession(platform,row.optString("session"));JSONObject profile=validate(platform,value);
                if(closed||prefs.contains(storageKey(prefs,platform)))continue;
                store(key,value);verifiedNow(platform,profile);restored++;
            }catch(Exception ignored){}
        }
        return restored;
    }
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
        if(!encrypted.contains(":"))throw new SessionGone("本机会话不可读。");
        return LocalSecretBox.open(ALIAS,platform,encrypted);
    }
    private static final String[] PLATFORMS={PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS};
    private boolean restored;
    static String accountKey(String platform,JSONObject profile){
        String id=profile==null?"":profile.optString("id");
        return id.isEmpty()?"":java.util.UUID.nameUUIDFromBytes((platform+":"+id).getBytes(StandardCharsets.UTF_8)).toString();
    }
    AccountPlaylists.Scope playlistScope(String platform){
        if(closed||!PlatformCatalog.accountPlatform(platform))return null;
        synchronized(verified){
            String key=storageKey(prefs,platform),binding=prefs.getString(key,"");
            if(binding.isEmpty())return null;
            try{return new AccountPlaylists.Scope(platform,accountKey(platform,verified.get(platform)),key,
                SourcePlugins.digest(binding.getBytes(StandardCharsets.UTF_8)));}catch(Exception unavailable){return null;}
        }
    }
    boolean current(AccountPlaylists.Scope scope){return scope!=null&&scope.same(playlistScope(scope.platform));}
    String state(){
        JSONObject result=new JSONObject();
        for(String platform:PLATFORMS)try{
            JSONObject active;boolean refused;
            synchronized(verified){active=verified.get(platform);refused=rejected.contains(platform);}
            String key=storageKey(prefs,platform);
            boolean stored=prefs.contains(key);
            JSONObject row=new JSONObject().put("stored",stored).put("connected",active!=null)
                .put("needsLogin",stored&&active==null&&refused)
                .put("audience",QQ_MOBILE.equals(key)?"mobile":PlatformCatalog.QQ.equals(platform)?"web":PlatformCatalog.QS.equals(platform)?"desktop":"netease");
            if(active!=null){
                row.put("nickname",active.optString("nickname"));
                row.put("accountKey",accountKey(platform,active));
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
            catch(Exception e){if(sessionGone(e))invalidate(platform,true);}
        });
    }
    /**
     * 汽水核验：同一个会话在 /luna/pc/* 上是否被接受取决于客户端标识与请求方式，
     * 一次把组合试完（UA × GET/POST），取第一个真的返回 my_info 的，其余记进日志。
     */
    private static JSONObject validateQishui(String value)throws Exception{
        String route="/luna/pc/me?aid=386088";
        String[] agents={"LunaPC/3.0.0(290101097)","Luna/19.1.0 Android",null};
        Exception unavailable=null;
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
                    if(!sessionGone(e))unavailable=e;
                    Diagnostics.log("qishui-login","me "+label+" fail "+PublicHttps.message(e,""));
                }
            }
        }
        if(unavailable!=null)throw unavailable;
        throw new SessionGone("平台未确认登录，会话可能已失效。");
    }
    private static JSONObject profileOf(JSONObject profile)throws Exception{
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
    private void verifiedNow(String platform,JSONObject profile){
        synchronized(verified){verified.put(platform,profile);rejected.remove(platform);}
        send("account-state",state());
    }
    private void invalidate(String platform,boolean refused){
        synchronized(verified){verified.remove(platform);if(refused)rejected.add(platform);else rejected.remove(platform);}
        send("account-state",state());
    }
    void refresh(String platform){
        if(!PlatformCatalog.accountPlatform(platform))return;
        IO.execute(()->{
            if(closed)return;
            try{verifiedNow(platform,validate(platform,session(platform)));}
            catch(Exception e){
                // Losing the network must not look like losing the account.
                if(sessionGone(e)){
                    invalidate(platform,true);
                    send("account-error","未能验证 "+PlatformCatalog.name(platform)+" 的登录。会话可能已失效，请重新关联账号。");
                }else send("account-error","网络不可用，已保留上次的登录状态（"+PlatformCatalog.name(platform)+"）。");
            }
        });
    }
    void disconnect(String platform){disconnect(playlistScope(platform));}
    void disconnect(AccountPlaylists.Scope scope){
        if(scope==null)return;String platform=scope.platform;
        IO.execute(()->{
            if(!current(scope)){send("account-error","账号状态已变化，请重新确认。");return;}
            SharedPreferences.Editor change=prefs.edit().remove(platform);if(PlatformCatalog.QQ.equals(platform))change.remove(QQ_MOBILE).remove(QQ_ACTIVE);
            if(change.commit()){
                if(PlatformCatalog.QS.equals(platform))PlaybackService.discardQishuiPlayed();
                invalidate(platform,false);send("account-notice","已断开听屿与该账号的关联。");
            }
            else send("account-error","无法保存断开状态。");});
    }
    private void associateResult(String platform,String raw,java.util.function.Consumer<Boolean> done){associateResult(platform,platform,raw,()->true,done);}
    private void associateResult(String platform,String key,String raw,java.util.function.BooleanSupplier active,java.util.function.Consumer<Boolean> done){
        IO.execute(()->{
            if(closed||!active.getAsBoolean())return;
            try{
                String value=filterSession(platform,raw);
                if(PlatformCatalog.QQ.equals(key))value=QqMusic.webSession(value);
                JSONObject profile=validate(platform,value);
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
    boolean beginNativeQr(String platform){
        if(!AccountAuthorizationPolicy.nativeQr(platform)||!canOpenLogin())return false;
        try{
            nativeDialog=NeteaseLogin.show(activity,(value,active,done)->associateResult(platform,platform,value,active,done),null);
            return true;
        }catch(RuntimeException unavailable){return false;}
    }
    boolean beginQqQr(boolean wechat){
        if(!canOpenLogin())return false;
        try{nativeDialog=QqLogin.show(activity,wechat,(value,active,done)->associateResult(PlatformCatalog.QQ,PlatformCatalog.QQ,value,active,done));return true;}
        catch(RuntimeException unavailable){return false;}
    }
    boolean beginQishuiQr(){
        if(!canOpenLogin())return false;
        try{nativeDialog=QishuiLogin.show(activity,(cookie,done)->associateResult(PlatformCatalog.QS,cookie,done),()->importLocal(PlatformCatalog.QS));return true;}
        catch(RuntimeException unavailable){return false;}
    }
    void begin(String platform,boolean website){
        if(!PlatformCatalog.accountPlatform(platform))return;
        activity.runOnUiThread(()->{
            if(!canOpenLogin())return;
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
            nativeDialog=NeteaseLogin.show(activity,(value,active,done)->associateResult(platform,platform,value,active,done),()->openWebsite(platform));
        });
    }
    void cookie(String platform){
        if(!PlatformCatalog.accountPlatform(platform))return;
        activity.runOnUiThread(()->{if(canOpenLogin())importLocal(platform);});
    }
    void qqQr(boolean wechat){
        activity.runOnUiThread(()->{
            if(canOpenLogin())nativeDialog=QqLogin.show(activity,wechat,
                (value,active,done)->associateResult(PlatformCatalog.QQ,PlatformCatalog.QQ,value,active,done));
        });
    }
    private boolean canOpenLogin(){return !closed&&!activity.isFinishing()&&!activity.isDestroyed()&&(nativeDialog==null||!nativeDialog.isShowing());}
    private void importLocal(String platform){
        EditText field=new EditText(activity);field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setSingleLine(true);field.setHint("粘贴本人账号的 Cookie");field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout body=new LinearLayout(activity);body.setOrientation(LinearLayout.VERTICAL);int padding=(int)(18*activity.getResources().getDisplayMetrics().density);body.setPadding(padding,0,padding,0);
        TextView desc=new TextView(activity);desc.setText("粘贴本人账号已有的登录 Cookie。听屿只向对应平台核验，成功后在本机加密保存，不交给音源脚本。请勿把 Cookie 发给他人。");
        Button paste=new Button(activity);paste.setText("从剪贴板粘贴");
        paste.setOnClickListener(v->{
            android.content.ClipboardManager clips=(android.content.ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
            CharSequence text=clips!=null&&clips.hasPrimaryClip()&&clips.getPrimaryClip()!=null&&clips.getPrimaryClip().getItemCount()>0?clips.getPrimaryClip().getItemAt(0).coerceToText(activity):null;
            if(text==null||text.length()==0)Toast.makeText(activity,"剪贴板里没有可粘贴的 Cookie。",Toast.LENGTH_SHORT).show();
            else field.setText(text.toString());
        });
        body.addView(desc);body.addView(paste);body.addView(field);
        MiuixSheet box=new MiuixSheet.Builder(activity).setTitle(PlatformCatalog.name(platform)+" · Cookie 登录").setView(body).setNegativeButton("取消",null).setPositiveButton("验证并登录",null).create();
        nativeDialog=box;box.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);box.show();
        java.util.concurrent.atomic.AtomicBoolean active=new java.util.concurrent.atomic.AtomicBoolean(true);
        box.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            final String value;
            try{value=filterSession(platform,field.getText().toString());}
            catch(IOException invalid){Toast.makeText(activity,"Cookie 格式不正确，或缺少该平台的登录字段。",Toast.LENGTH_LONG).show();return;}
            field.setText("");v.setEnabled(false);
            associateResult(platform,platform,value,active::get,ok->{
                if(!active.get())return;
                if(ok)box.dismiss();else v.setEnabled(true);
            });
        });
        box.setOnDismissListener(d->{active.set(false);field.setText("");if(nativeDialog==box)nativeDialog=null;});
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
        LinearLayout layout=new LinearLayout(activity);layout.setOrientation(LinearLayout.VERTICAL);layout.setBackgroundColor(0xfff2f3f5);
        int space=MiuixSheet.dp(activity,16);
        LinearLayout header=new LinearLayout(activity);header.setOrientation(LinearLayout.VERTICAL);header.setPadding(space,space,space,space);
        TextView title=new TextView(activity);title.setText(PlatformCatalog.name(platform)+" · 网页登录");title.setTextSize(22);title.setTextColor(0xff171b22);
        title.setTypeface(android.graphics.Typeface.DEFAULT,android.graphics.Typeface.BOLD);title.setAccessibilityHeading(true);header.addView(title);
        LinearLayout bar=new LinearLayout(activity);Button close=new Button(activity),verify=new Button(activity);close.setText("返回");verify.setText("验证登录");
        MiuixSheet.styleButton(close,false);MiuixSheet.styleButton(verify,true);
        bar.addView(close,new LinearLayout.LayoutParams(0,-2,1));LinearLayout.LayoutParams primary=new LinearLayout.LayoutParams(0,-2,1);primary.setMarginStart(MiuixSheet.dp(activity,8));bar.addView(verify,primary);
        LinearLayout.LayoutParams barRow=new LinearLayout.LayoutParams(-1,-2);barRow.topMargin=MiuixSheet.dp(activity,12);header.addView(bar,barRow);layout.addView(header);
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
    private String qsPcQuery(){return qsPcQuery(activity);}
    private static String qsPcQuery(Context context){
        String saved=QishuiLogin.devicePreferences(context).getString("device","");
        String dev=saved.matches("[0-9]{10,20}")?saved:"7398712345678901";
        return qsPcQuery(dev,dev);
    }
    private static String qsPcQuery(String dev,String iid){
        return "aid=386088&app_name=luna_pc&region=cn&geo_region=cn&os_region=cn&sim_region="
            +"&device_id="+dev+"&cdid=&iid="+iid+"&fp="+dev
            +"&version_name=3.3.0&version_code=30030000&channel=official&build_mode=master"
            +"&network_carrier=&ac=wifi&tz_name=Asia%2FShanghai&resolution="
            +"&device_platform=windows&device_type=Windows&os_version=Windows%2011";
    }
    private static boolean qishuiLoginRequired(int code){return code==1000003||code==1000016;}
    static String qishuiAccountBinding(Context context){
        // Web login and imported sessions also store a verified record, without a QR device entry.
        return context.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE).getString(PlatformCatalog.QS,"");
    }
    private static String openQishuiAccount(Context context,String binding)throws Exception{
        if(binding.isEmpty()||!binding.equals(qishuiAccountBinding(context)))throw new IOException("账号已变更。");
        String cookie;
        try{cookie=LocalSecretBox.open(ALIAS,PlatformCatalog.QS,binding);}
        catch(Exception e){throw new PlatformCatalog.Rejected("汽水会话不可读。");}
        if(!hasSession(PlatformCatalog.QS,cookie))throw new PlatformCatalog.Rejected("汽水账号不可用。");
        return cookie;
    }
    private static Map<String,String> qishuiAccountHeaders(){
        Map<String,String> headers=new LinkedHashMap<>();
        headers.put("x-luna-background-type","foreground");headers.put("x-luna-is-background-req","0");headers.put("x-luna-is-local-user","1");
        return headers;
    }
    private static void reportResult(String key,String binding,String state,String note){
        PlayReportResult.put(key,binding,state,note);Diagnostics.log("play-report",note);
    }
    static void reportQishuiRecent(Context context,String trackId,String binding,java.util.function.BooleanSupplier authorized){
        try{
            if(!authorized.getAsBoolean())return;
            String cookie;
            try{cookie=openQishuiAccount(context,binding);}
            catch(PlatformCatalog.Rejected e){
                if(authorized.getAsBoolean())reportResult(PlayReportResult.QISHUI_HISTORY,binding,"skipped","当前汽水会话不可用，本次未发送。");
                return;
            }
            String body=PlatformReportWire.recent(trackId);
            Map<String,String> headers=qishuiAccountHeaders();headers.put("X-SS-STUB",md5Upper(body));
            if(!authorized.getAsBoolean())return;
            JSONObject reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,"/luna/pc/me/recently-played-media?"+qsPcQuery(context),
                cookie,body,128*1024,QS_PC_UA,headers);
            if(!authorized.getAsBoolean())return;
            int code=reply.optInt("status_code",-1);
            reportResult(PlayReportResult.QISHUI_HISTORY,binding,code==0?"receipt":"failed",code==0?"汽水已接收最近播放请求；请在平台历史核对。":
                qishuiLoginRequired(code)?"汽水会话已失效；未确认上报。":"汽水未确认最近播放上报（状态码 "+code+"）。");
        }catch(PlatformCatalog.Rejected e){if(authorized.getAsBoolean())reportResult(PlayReportResult.QISHUI_HISTORY,binding,"failed","汽水拒绝了最近播放请求；没有自动重试。");}
        catch(Exception e){if(authorized.getAsBoolean())reportResult(PlayReportResult.QISHUI_HISTORY,binding,"failed","最近播放请求未完成，没有自动重试。");}
    }
    static String reportBinding(Context context,String platform){
        if(!PlatformCatalog.accountPlatform(platform))return "";
        SharedPreferences prefs=context.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE);
        return prefs.getString(storageKey(prefs,platform),"");
    }
    private static String reportSession(Context context,String platform,String binding)throws Exception{
        SharedPreferences prefs=context.getSharedPreferences("platform_sessions",Context.MODE_PRIVATE);
        String key=storageKey(prefs,platform);
        if(binding.isEmpty()||!binding.equals(prefs.getString(key,"")))throw new SessionGone("账号已变更。");
        return LocalSecretBox.open(ALIAS,key,binding);
    }
    private static synchronized String reportInstallation(Context context,String platform){
        SharedPreferences prefs=context.getSharedPreferences("report_installation",Context.MODE_PRIVATE);
        String id=prefs.getString(platform,"");
        if(!id.matches("[a-f0-9]{32}")){
            id=java.util.UUID.randomUUID().toString().replace("-","");prefs.edit().putString(platform,id).apply();
        }
        return id;
    }
    private static String statsBinding="",statsUser="";
    private static String qishuiStatsUser(String binding,String session,java.util.function.BooleanSupplier authorized)throws Exception{
        synchronized(PlatformAccounts.class){if(binding.equals(statsBinding))return statsUser;}
        if(!authorized.getAsBoolean())return "";
        String uid=validateQishui(session).optString("id");
        if(!PlatformCatalog.songId(uid)||!authorized.getAsBoolean())return "";
        synchronized(PlatformAccounts.class){statsBinding=binding;statsUser=uid;}
        return uid;
    }
    static void reportPlayback(Context context,PlayReporting.Event event,String binding,java.util.function.BooleanSupplier authorized){
        if(!authorized.getAsBoolean())return;
        String platform=event.track.platform,name=PlatformCatalog.name(platform);
        if(!PlatformCatalog.accountPlatform(platform))return;
        if(PlatformCatalog.QS.equals(platform)&&event.phase==PlayReporting.START&&event.history())
            reportQishuiRecent(context,event.track.id,binding,authorized);
        if(!event.statistics()||!authorized.getAsBoolean())return;
        if(PlatformCatalog.WY.equals(platform)&&event.phase==PlayReporting.END&&!event.substantial()){
            reportResult(platform,binding,"skipped","实播时长不足，未发送结束统计。");return;
        }
        String session;
        try{session=reportSession(context,platform,binding);}
        catch(Exception e){if(authorized.getAsBoolean())reportResult(platform,binding,"skipped",name+"账号会话不可用，本次未发送。");return;}
        if(!authorized.getAsBoolean())return;
        try{
            if(PlatformCatalog.WY.equals(platform)){
                if(!hasSession(platform,session)){Diagnostics.log("play-report","网易云账号会话不可用，本次未发送。");return;}
                boolean accepted=PlatformReportWire.netease(event,session,reportInstallation(context,platform),authorized);
                if(authorized.getAsBoolean())reportResult(platform,binding,accepted?"receipt":"unconfirmed",accepted?"网易云接口已接收；未核实平台记录。":"网易云未明确确认接收。");
            }else if(PlatformCatalog.QQ.equals(platform)){
                String uin=QqMusic.userId(session);
                if(!uin.matches("[1-9][0-9]{0,12}")){reportResult(platform,binding,"skipped","未取得 QQ 数字账号，本次未发送。");return;}
                if(!authorized.getAsBoolean())return;
                String id=QqMusic.songIdForReport(event.track.id,session);
                if(id.isEmpty()){reportResult(platform,binding,"skipped","未核对到 QQ 曲目编号，本次未发送。");return;}
                PlatformReportWire.qq(event,uin,id,reportInstallation(context,platform),authorized);
                if(authorized.getAsBoolean())reportResult(platform,binding,"receipt","QQ 音乐统计接口有 HTTP 回执；未核实平台记录。");
            }else if(PlatformCatalog.QS.equals(platform)){
                if(!hasSession(platform,session)){Diagnostics.log("play-report","汽水账号会话不可用，本次未发送。");return;}
                String uid=qishuiStatsUser(binding,session,authorized);
                if(uid.isEmpty()){if(authorized.getAsBoolean())Diagnostics.log("play-report","汽水未核实本人账号，统计未发送。");return;}
                SharedPreferences identity=QishuiLogin.devicePreferences(context);
                String device=identity.getString("device","");
                if(!device.matches("[0-9]{10,20}"))device=QishuiLogin.installNumber(identity,"report-device",16);
                if(event.phase==PlayReporting.START&&authorized.getAsBoolean()){
                    String body=PlatformReportWire.sodaCount(event.track.id);
                    Map<String,String> headers=qishuiAccountHeaders();headers.put("X-SS-STUB",md5Upper(body));
                    JSONObject reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,"/luna/pc/action?"+qsPcQuery(device,device),
                        session,body,128*1024,QS_PC_UA,headers);
                    if(authorized.getAsBoolean())Diagnostics.log("play-report",reply.optInt("status_code",-1)==0?"汽水播放计数请求已接收，尚未核对入账。":"汽水未确认播放计数请求。");
                }
                PlatformReportWire.sodaStatistics(event,uid,device,android.os.Build.VERSION.RELEASE,authorized);
                if(authorized.getAsBoolean())reportResult(platform,binding,"receipt",(event.track.script?"脚本同曲全长 · ":"官方源 · ")+"汽水统计接口有回执；未核实平台记录。");
            }
        }catch(Exception e){if(authorized.getAsBoolean())reportResult(platform,binding,"failed",name+"请求失败或被拒，没有自动重试。");}
    }
    void playlists(String platform,int request){
        AccountPlaylists.Scope scope=playlistScope(platform);
        loadPlaylists(scope,()->true,(rows,error)->{
            try{
                JSONObject event=new JSONObject().put("request",request).put("platform",platform);
                if(error!=null)event.put("error",error);else event.put("accountKey",scope.owner).put("rows",rows);
                send("account-playlists",event);
            }catch(JSONException ignored){}
        });
    }
    private void requirePlaylistScope(AccountPlaylists.Scope scope)throws IOException{
        if(scope==null||!scope.verified()||!current(scope))throw new IOException("平台账号已变化，请重新验证或同步。");
    }
    private JSONObject playlistProfile(AccountPlaylists.Scope scope,String value)throws Exception{
        requirePlaylistScope(scope);JSONObject profile=validate(scope.platform,value);requirePlaylistScope(scope);
        verifiedNow(scope.platform,profile);requirePlaylistScope(scope);
        return profile;
    }
    void loadPlaylists(AccountPlaylists.Scope scope,java.util.function.BooleanSupplier wanted,java.util.function.BiConsumer<JSONArray,String> done){
        IO.execute(()->{
            if(closed||!wanted.getAsBoolean())return;
            try{
                requirePlaylistScope(scope);String value=session(scope.platform);JSONObject profile=playlistProfile(scope,value);
                if(!wanted.getAsBoolean())return;
                JSONArray rows=readPlaylists(scope,value,profile);
                requirePlaylistScope(scope);
                if(wanted.getAsBoolean())done.accept(AccountPlaylists.normalize(rows),null);
            }catch(Exception failed){
                boolean stale=!current(scope),gone=!stale&&sessionGone(failed);
                if(gone)invalidate(scope.platform,true);
                if(wanted.getAsBoolean())done.accept(null,stale||gone?"未能读取个人歌单，账号已变化或待验证。":"暂未读取个人歌单，已保留同账号的既有结果。请重试。");
            }
        });
    }
    private JSONArray readPlaylists(AccountPlaylists.Scope scope,String value,JSONObject profile)throws Exception{
        String platform=scope.platform;requirePlaylistScope(scope);
        if(PlatformCatalog.QQ.equals(platform))return QqMusic.playlists(value,profile);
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
                requirePlaylistScope(scope);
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
        return output;
    }
    /** Liked songs and recently played. Both are cookie-only endpoints, no request signing needed. */
    /** Account-personalised Qishui feed; needs the session cookie and returns no play urls by itself. */
    AudiusCatalog.Result qishuiFeed(int limit)throws Exception{
        String value=session(PlatformCatalog.QS);
        JSONObject profile=validate(PlatformCatalog.QS,value);verifiedNow(PlatformCatalog.QS,profile);
        return new AudiusCatalog.Result("汽水 · 个性化推荐",QishuiCar.pcSongs(value,limit),0);
    }
    AudiusCatalog.Result accountTracks(String platform,String kind,int limit,String owner)throws Exception{
        AccountPlaylists.Scope scope=playlistScope(platform);
        if(scope==null||!scope.owner.equals(owner))throw new IOException("平台账号已变化，请重新验证。");
        return accountTracks(scope,kind,limit);
    }
    AudiusCatalog.Result accountTracks(AccountPlaylists.Scope scope,String kind,int limit)throws Exception{
        requirePlaylistScope(scope);
        if(!AccountAuthorizationPolicy.personalTracks(scope.platform,kind))throw new IOException("不支持读取此账号内容。");
        try{
            String value=session(scope.platform);playlistProfile(scope,value);
            AudiusCatalog.Result result=readAccountTracks(scope,kind,Math.max(1,Math.min(PlatformCatalog.MAX_BROWSE_TRACKS,limit)),value);
            requirePlaylistScope(scope);return result;
        }catch(Exception unavailable){if(current(scope)&&sessionGone(unavailable))invalidate(scope.platform,true);throw unavailable;}
    }
    private AudiusCatalog.Result readAccountTracks(AccountPlaylists.Scope scope,String kind,int limit,String value)throws Exception{
        String platform=scope.platform;requirePlaylistScope(scope);
        boolean recent="recent".equals(kind);
        String path=(recent?"/luna/pc/me/recently-played-media":"/luna/pc/me/collection/mixed")
            +"?"+qsPcQuery()+(recent?"&cursor=0&media_type=track&scene=&count="+Math.max(1,Math.min(100,limit)):"");
        JSONObject body=PlatformCatalog.get(platform,path,value,2*1024*1024,QS_PC_UA);
        if(recent)return new AudiusCatalog.Result("汽水 · 最近播放",qishuiRecentTracks(body,limit),0);
        JSONArray rows=qishuiLikedRows(body);
        if(rows==null){
            requirePlaylistScope(scope);JSONObject alternate=null;
            try{alternate=PlatformCatalog.post(platform,path,value,"{}",2*1024*1024,QS_PC_UA);}
            catch(Exception failure){if(sessionGone(failure))throw failure;}
            if(alternate!=null)rows=qishuiLikedRows(alternate);
        }
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<(rows==null?0:rows.length())&&out.size()<limit;i++){
            Library.Track track=sodaTrack(rows.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        if(out.isEmpty()){
            // 「我喜欢的」在汽水里就是一个歌单，收藏混排读不到时直接打开那个歌单。
            requirePlaylistScope(scope);String likedId=likedPlaylistId(value);
            if(!likedId.isEmpty()){
                requirePlaylistScope(scope);AudiusCatalog.Result detail=qishuiDetail(likedId,value,limit);
                return detail;
            }
        }
        if(rows==null||rows.length()>0&&out.isEmpty())throw new IOException("平台未返回可读取的收藏曲目。");
        return new AudiusCatalog.Result("汽水 · 我喜欢的",new java.util.ArrayList<>(out.values()),0);
    }
    private static boolean acceptedAccountPayload(JSONObject body){
        if(body==null)return false;
        for(JSONObject level:new JSONObject[]{body,body.optJSONObject("data")})
            if(level!=null&&level.has("status_code")&&level.optInt("status_code",-1)!=0)return false;
        return true;
    }
    static JSONArray qishuiLikedRows(JSONObject body)throws IOException{
        if(!acceptedAccountPayload(body))throw new IOException("汽水未确认当前账号的收藏查询。");
        JSONArray empty=null;
        for(JSONObject level:new JSONObject[]{body,body.optJSONObject("data")})if(level!=null){
            for(String key:new String[]{"mixed_collections","media_entities","media"}){
                JSONArray rows=level.optJSONArray(key);if(rows==null)continue;
                if(rows.length()>0)return rows;empty=rows;
            }
        }return empty;
    }
    static java.util.List<Library.Track> qishuiRecentTracks(JSONObject body,int limit)throws IOException {
        JSONObject[] levels={body,body.optJSONObject("data")};
        for(JSONObject level:levels)if(level!=null&&level.has("status_code")){
            int code=level.optInt("status_code",-1);
            if(code!=0)throw new IOException(qishuiLoginRequired(code)?"汽水未接受当前账号的最近播放查询。":"汽水未确认最近播放查询，暂时无法核对上报。");
        }
        boolean empty=false;
        for(String field:new String[]{"media_list","recently_played_media","items","media","media_entities"})for(JSONObject level:levels){
            JSONArray rows=level==null?null:level.optJSONArray(field);
            if(rows==null)continue;
            if(rows.length()==0){empty=true;continue;}
            java.util.List<Library.Track> tracks=detailTracks(rows,limit);
            if(tracks.isEmpty())throw new IOException("汽水最近播放回包无法识别曲目，暂时无法核对上报。");
            return tracks;
        }
        if(empty)return java.util.Collections.emptyList();
        throw new IOException("汽水未返回可核对的最近播放列表。");
    }
    /**
     * 汽水歌单详情：GET /luna/pc/playlist/detail?playlist_id=…&cursor=0&count=N（带 PC 客户端参数）。
     * 参考实现用 POST /luna/playlist/detail，但客户端实际用的是 PC 网关这一条，两条都试。
     */
    private AudiusCatalog.Result qishuiDetail(String id,String value,int limit)throws Exception{
        int count=Math.max(1,Math.min(100,limit));
        JSONObject reply=null;JSONArray first=null;int variant=0;
        for(int attempt=0;attempt<3;attempt++)try{
            JSONObject candidate=qishuiDetailPage(id,value,count,"0",attempt);
            JSONArray entries=acceptedAccountPayload(candidate)?detailRows(candidate):null;
            if(entries==null)continue;
            if(first==null||entries.length()>0){reply=candidate;first=entries;variant=attempt;}
            if(entries.length()>0)break;
        }catch(Exception e){Diagnostics.log("qishui-account","detail unavailable: "+e.getClass().getSimpleName());}
        if(first==null)throw new IOException("汽水未返回可读取的歌单明细。");
        String title=detailTitle(reply,"汽水歌单"),cover="";
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        java.util.Set<String> visited=new java.util.HashSet<>();visited.add("0");
        int skipped=0,total=0;
        for(int page=0;page<PlatformCatalog.playlistPages(limit,count)&&out.size()<limit;page++){
            if(!acceptedAccountPayload(reply)){skipped=1;break;}
            JSONArray rows=detailRows(reply);if(rows==null){skipped=1;break;}if(rows.length()==0)break;
            JSONObject meta=reply.optJSONObject("playlist");
            if(meta!=null){total=Math.max(total,meta.optInt("count_tracks"));String image=PlatformCatalog.qsImage(meta.optJSONObject("url_cover"));if(!image.isEmpty())cover=image;}
            int before=out.size();for(Library.Track row:detailTracks(rows,limit-out.size()))out.putIfAbsent(row.source,row);
            String next=reply.optString("next_cursor","");
            if(out.size()>=limit||out.size()==before||!reply.optBoolean("has_more",true)||next.isEmpty()||next.length()>160||!visited.add(next))break;
            try{reply=qishuiDetailPage(id,value,count,next,variant);}catch(Exception e){skipped=1;break;}
        }
        if(first.length()>0&&out.isEmpty())throw new IOException("汽水歌单明细没有可识别的曲目。");
        return new AudiusCatalog.Result(title,new java.util.ArrayList<>(out.values()),Math.max(skipped,total-out.size())).withCover(cover);
    }
    private JSONObject qishuiDetailPage(String id,String value,int count,String cursor,int variant)throws Exception{
        if(variant==2){
            Object token=cursor.matches("[0-9]{1,18}")?Long.parseLong(cursor):cursor;
            JSONObject body=new JSONObject().put("playlist_id",id).put("cursor",token).put("count",count);
            return PlatformCatalog.post(PlatformCatalog.QS,"/luna/playlist/detail",value,body.toString(),2*1024*1024,QS_PC_UA);
        }
        String path="/luna/pc/playlist/detail?playlist_id="+PlatformCatalog.enc(id)+"&cursor="+PlatformCatalog.enc(cursor)
            +"&count="+count+"&"+(variant==0?"aid=386088&version_code=30000000":qsPcQuery());
        return PlatformCatalog.get(PlatformCatalog.QS,path,value,2*1024*1024,QS_PC_UA);
    }
    /** Do not substitute an unrelated personal playlist when the liked collection is not identifiable. */
    private String likedPlaylistId(String value){
        try{
            String pc=qsPcQuery();
            JSONArray rows=null;
            for(String query:new String[]{"/luna/pc/me/playlist?"+pc,"/luna/pc/me/playlist?"+pc+"&cursor=0&count=50"}){
                JSONObject reply=PlatformCatalog.get(PlatformCatalog.QS,query,value,2*1024*1024,QS_PC_UA);
                if(!acceptedAccountPayload(reply))return "";
                rows=reply.optJSONArray("playlists");
                if(rows==null)rows=reply.optJSONArray("my_playlists");
                JSONObject inner=reply.optJSONObject("data");
                if(rows==null&&inner!=null)rows=inner.optJSONArray("playlists");
                if(rows!=null&&rows.length()>0)break;
            }
            return qishuiLikedPlaylist(rows);
        }catch(Exception e){
            Diagnostics.log("qishui-account","liked lookup fail "+PublicHttps.message(e,""));
            return "";
        }
    }
    static String qishuiLikedPlaylist(JSONArray rows){
        String found="";
        for(int i=0;rows!=null&&i<rows.length();i++){
            JSONObject row=rows.optJSONObject(i);if(row==null)continue;
            String name=row.optString("title",row.optString("name")).trim(),id=row.optString("id",row.optString("playlist_id"));
            if((!"我喜欢的".equals(name)&&!"我喜欢的音乐".equals(name))||!PlatformCatalog.songId(id))continue;
            if(!found.isEmpty()&&!found.equals(id))return "";found=id;
        }return found;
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
        if(node==null)return null;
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
        JSONObject entity=firstObj(raw,"entity");
        JSONObject wrapper=firstObj(entity,"track_wrapper");
        JSONObject node=firstObj(wrapper,"track");
        if(node==null)node=firstObj(raw,"track","track_entity","media");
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
        String artist=PlatformCatalog.qsArtists(base);if(artist.isEmpty())artist=PlatformCatalog.qsArtists(node);
        int duration=base.optInt("duration",0);
        if(duration>0&&duration<3600)duration*=1000;
        Library.Track track=Library.networkTrack(PlatformCatalog.QS,id,Library.label(title,"",160),
            artist.isEmpty()?"未知歌手":artist,duration);
        String art=PlatformCatalog.qsCover(node);
        if(art.isEmpty())art=PlatformCatalog.qsCover(base);
        return art.isEmpty()?track:track.withArtwork(art);
    }
    /** 配了签名器，默认模式就能走账号口味而不是匿名车载流。 */
    /** 签名器（libmssdk 兼容）配置：本机或局域网上的签名服务地址 + 可选 Token。 */
    boolean hasSigner(){return !signerUrl().trim().isEmpty();}
    boolean connected(String platform){synchronized(verified){return verified.get(platform)!=null;}}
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
        long started=System.currentTimeMillis();String host="?";
        try{host=java.net.URI.create(endpoint).getHost();}catch(Exception ignored){}
        Diagnostics.log("qishui-signer","POST "+host+" start");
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
        int code;
        try{code=conn.getResponseCode();}
        catch(java.net.SocketTimeoutException e){
            Diagnostics.log("qishui-signer","timeout "+host+" "+Library.label(e.getMessage(),"",60)+" "+(System.currentTimeMillis()-started)+"ms");
            throw e;
        }
        Diagnostics.log("qishui-signer","status="+code+" "+(System.currentTimeMillis()-started)+"ms");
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
    /** Only the first-party account feed may receive measured local listening. */
    static JSONObject qishuiFeedWithPlayed(Context context,String binding,JSONObject baseline,java.util.function.BooleanSupplier active)throws Exception{
        QishuiPlayedMedia.Snapshot played=PlaybackService.qishuiPlayed(context,binding);
        java.util.function.BooleanSupplier permitted=()->active.getAsBoolean()&&PlaybackService.allowQishuiPlayed(context,binding,played);
        if(!permitted.getAsBoolean())return null;
        String value=openQishuiAccount(context,binding);
        String body=new JSONObject(baseline.toString()).put("played_media",played.json()).toString();
        Map<String,String> headers=qishuiAccountHeaders();headers.put("X-SS-STUB",md5Upper(body));
        JSONObject reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,"/luna/pc/feed/song-tab?"+qsPcQuery(context),
            value,body,2*1024*1024,QS_PC_UA,headers,permitted);
        JSONArray rows=qishuiFeedRows(reply);
        if(!permitted.getAsBoolean()||reply.optInt("status_code",0)!=0||rows==null||rows.length()==0)return null;
        Diagnostics.log("qishui-feed","已直连汽水推荐，本次请求附 "+played.size()+" 首实播记录。");
        return reply;
    }
    private static JSONArray qishuiFeedRows(JSONObject reply){
        JSONObject data=reply.optJSONObject("data");
        JSONArray rows=(data==null?reply:data).optJSONArray("items");
        return rows==null&&data!=null?data.optJSONArray("media"):rows;
    }
    static final class QishuiScope {
        private final String owner,binding;
        private QishuiScope(String owner,String binding){this.owner=owner;this.binding=binding;}
    }
    QishuiScope qishuiScope(){
        synchronized(verified){
            String owner=accountKey(PlatformCatalog.QS,verified.get(PlatformCatalog.QS)),binding=qishuiAccountBinding(activity);
            return closed||owner.isEmpty()||binding.isEmpty()?null:new QishuiScope(owner,binding);
        }
    }
    boolean qishuiScopeCurrent(QishuiScope scope){
        synchronized(verified){
            return scope!=null&&!closed&&scope.owner.equals(accountKey(PlatformCatalog.QS,verified.get(PlatformCatalog.QS)))
                &&scope.binding.equals(qishuiAccountBinding(activity));
        }
    }
    static final class PersonalFeed {
        final AudiusCatalog.Result result;
        final boolean personalized;
        PersonalFeed(AudiusCatalog.Result result,boolean personalized){this.result=result;this.personalized=personalized;}
    }
    PersonalFeed personalFeed(QishuiScope scope,int limit)throws Exception{
        if(!qishuiScopeCurrent(scope))throw new SessionGone("汽水账号已变更，请重新选择口味模式。");
        return personalFeed(limit,scope.owner,"",scope.binding,()->qishuiScopeCurrent(scope));
    }
    PersonalFeed personalFeed(QishuiScope scope,int limit,String scene)throws Exception{
        if(!qishuiScopeCurrent(scope))throw new SessionGone("汽水账号已变更，请重新选择模式。");
        return personalFeed(limit,scope.owner,scene,scope.binding,()->qishuiScopeCurrent(scope));
    }
    PersonalFeed personalFeed(String platform,int limit,String owner,String scene)throws Exception{
        if(!PlatformCatalog.QS.equals(platform))throw new IOException("该平台无此推荐入口。");
        String binding=qishuiAccountBinding(activity);
        return personalFeed(limit,owner,scene,binding,()->!closed&&binding.equals(qishuiAccountBinding(activity)));
    }
    private PersonalFeed personalFeed(int limit,String owner,String scene,String binding,java.util.function.BooleanSupplier sameAccount)throws Exception{
        String value=openQishuiAccount(activity,binding),platform=PlatformCatalog.QS;
        JSONObject profile=validate(platform,value);verifyRequestedAccount(platform,profile,owner);
        if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
        JSONObject payload=new JSONObject()
            .put("played_media",new org.json.JSONArray())
            .put("is_first_request",true)
            .put("with_client_cache",false)
            .put("is_did_first_request",false)
            .put("count",Math.max(1,Math.min(30,limit)))
            .put("feed_preference",new JSONObject()
                .put("scene_mode_id",scene==null||scene.isEmpty()?JSONObject.NULL:Long.parseLong(scene)).put("scene_mode_select_time",scene==null||scene.isEmpty()?JSONObject.NULL:System.currentTimeMillis())
                .put("preference_mode",JSONObject.NULL).put("total_request_count",1)
                .put("preference_mode_request_count",1).put("current_mode_request_count",1));
        JSONObject reply=null;
        try{reply=qishuiFeedWithPlayed(activity,binding,payload,sameAccount);}catch(Exception e){
            if(sameAccount.getAsBoolean())Diagnostics.log("qishui-feed","未确认带实播记录的汽水推荐，改用不带记录的原推荐。");
        }
        if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
        String feedUrl="https://api.qishui.com/luna/pc/feed/song-tab?"+qsPcQuery()+"&version_name=3.5.2&version_code=30050200";
        if(reply==null&&!signerUrl().isEmpty()){
            try{
                java.util.Map<String,String> signed=signLuna(feedUrl,payload.toString(),value);
                Diagnostics.log("qishui-account","personal signed="+signed.keySet());
                reply=PlatformCatalog.postWithHeaders(PlatformCatalog.QS,
                    feedUrl.substring(feedUrl.indexOf("/luna/")),value,payload.toString(),2*1024*1024,"LunaPC/3.5.2(432650163)",signed,sameAccount);
            }catch(Exception e){
                // The signer is an external service; if it stalls, the account-derived list still needs no signature.
                Diagnostics.log("qishui-account","personal signer fallback "+PublicHttps.message(e,""));
                if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
                java.util.List<Library.Track> fallback=localTaste(value,limit,accountKey(platform,profile));
                if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
                if(!fallback.isEmpty())return new PersonalFeed(new AudiusCatalog.Result("汽水 · 账号汇总",fallback,0),false);
                throw QishuiCar.recommendationFailure("读取汽水账号推荐",e);
            }
        }else if(reply==null){
            // No first-party feed result; keep the established no-history fallback.
            java.util.List<Library.Track> fallback=localTaste(value,limit,accountKey(platform,profile));
            if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
            return new PersonalFeed(new AudiusCatalog.Result("汽水 · 账号汇总",fallback,0),false);
        }
        Diagnostics.log("qishui-account","personal status="+reply.optString("status_code")+" keys="+reply.names());
        JSONArray rows=qishuiFeedRows(reply);
        if(rows==null)Diagnostics.log("qishui-account","personal body="+shape(reply,2));
        else if(rows.length()>0)Diagnostics.log("qishui-account","personal row0="+shape(rows.opt(0),3));
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        for(int i=0;i<(rows==null?0:rows.length())&&out.size()<limit;i++){
            Library.Track track=sodaTrack(rows.optJSONObject(i));
            if(track!=null)out.putIfAbsent(track.source,track);
        }
        if(!sameAccount.getAsBoolean())throw new SessionGone("汽水账号已变更。");
        if(reply.optInt("status_code",0)!=0)throw new IOException("汽水暂未返回账号推荐。");
        return new PersonalFeed(new AudiusCatalog.Result("汽水 · 按我的口味",new java.util.ArrayList<>(out.values()),0),true);
    }
    /**
     * 不用签名的口味流：最近播放当种子去问「相关推荐」，再混进我喜欢的与个人歌单。
     * 相关推荐（/luna/playlist/related_media）只要求登录会话，不要求应用签名。
     */
    private java.util.List<Library.Track> localTaste(String value,int limit,String owner){
        LinkedHashMap<String,Library.Track> out=new LinkedHashMap<>();
        String seed="";
        try{
            for(Library.Track track:accountTracks(PlatformCatalog.QS,"recent",8,owner).tracks){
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
            for(Library.Track track:accountTracks(PlatformCatalog.QS,"liked",Math.max(10,limit),owner).tracks){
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
    private void verifyRequestedAccount(String platform,JSONObject profile,String owner)throws IOException{
        verifiedNow(platform,profile);
        if(owner==null||owner.isEmpty()||!owner.equals(accountKey(platform,profile)))throw new IOException("平台账号已变更，请返回重新同步。");
    }
    AudiusCatalog.Result detail(String platform,String id,int limit,String owner)throws Exception{
        AccountPlaylists.Scope scope=playlistScope(platform);
        if(scope==null||!scope.owner.equals(owner))throw new IOException("平台账号已变化，请返回重新同步。");
        return detail(scope,id,limit);
    }
    AudiusCatalog.Result detail(AccountPlaylists.Scope scope,String id,int limit)throws Exception{
        requirePlaylistScope(scope);if(!PlatformCatalog.songId(id))throw new IOException("个人歌单标识无效。");
        String platform=scope.platform;
        try{
            String value=session(platform);JSONObject profile=playlistProfile(scope,value);
            AudiusCatalog.Result result=PlatformCatalog.QQ.equals(platform)?QqMusic.detail(id,value,profile.optString("encryptedId"),limit)
                :PlatformCatalog.QS.equals(platform)?qishuiDetail(id,value,limit):PlatformCatalog.detail(platform,id,value,limit);
            requirePlaylistScope(scope);return result;
        }catch(Exception failed){if(current(scope)&&sessionGone(failed))invalidate(platform,true);throw failed;}
    }
}
