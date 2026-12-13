package app.tingyu.music;

import android.app.Activity;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.BiConsumer;
import org.json.JSONObject;

/** The account page displays status only; credentials stay inside the existing authorization owner. */
final class NativeAccountsPage extends NativeBackupLayout {
    private final Activity activity;
    private final BiConsumer<String,String> action;
    private final LinearLayout accounts;
    private final TextView status;
    private MiuixSheet activeSheet;
    private static final String[] PLATFORMS={PlatformCatalog.WY,PlatformCatalog.QQ,PlatformCatalog.QS};
    private static final int[] MARKS={R.drawable.platform_netease,R.drawable.platform_qq,R.drawable.platform_qishui};

    NativeAccountsPage(Activity activity,NativePageHost host,BiConsumer<String,String> action,Runnable publicImport){
        super(activity,"设置",host::nativeBack);this.activity=activity;this.action=action;
        TextView title=heading("平台账号");title.setTextSize(32);title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);append(body,title,0);
        append(body,text("登录后，在「我的」查看对应平台的歌单。",14,MUTED),10);
        accounts=card();accounts.setPadding(dp(16),dp(2),dp(16),dp(2));append(body,accounts,20);
        status=note("");status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);status.setVisibility(GONE);append(body,status,10);
        append(body,note("断开只解除听屿与该账号的关联，不删除已导入的本地歌单。"),14);
        append(body,heading("不登录也能导入"),24);
        LinearLayout option=card();option.setPadding(0,0,0,0);LinearLayout importRow=row();importRow.setMinimumHeight(dp(72));importRow.setPadding(dp(16),dp(8),dp(16),dp(8));
        FrameLayout importIcon=new FrameLayout(activity);importIcon.setBackground(shape(0xffdbe8ff,12));importIcon.addView(icon(R.drawable.ic_plus,PRIMARY),new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));importRow.addView(importIcon,new LayoutParams(dp(44),dp(44)));
        LinearLayout importCopy=column();LayoutParams importCopyParams=new LayoutParams(0,-2,1);importCopyParams.setMarginStart(dp(12));importCopy.addView(heading("通过分享链接导入"));append(importCopy,note("导入公开歌单，无需连接账号。"),4);importRow.addView(importCopy,importCopyParams);
        importRow.addView(icon(R.drawable.ic_chevron,MUTED),new LayoutParams(dp(20),dp(20)));importRow.setOnClickListener(v->publicImport.run());option.addView(importRow);append(body,option,10);
    }
    @Override protected void onDetachedFromWindow(){if(activeSheet!=null)activeSheet.dismiss();super.onDetachedFromWindow();}
    private void show(MiuixSheet sheet){
        if(activeSheet!=null)activeSheet.dismiss();activeSheet=sheet;
        sheet.setOnDismissListener(d->{if(activeSheet==sheet)activeSheet=null;});sheet.show();
    }
    void message(String value){status.setText(value);status.setVisibility(value.isEmpty()?GONE:VISIBLE);}
    void authorization(String platform,boolean saved){
        String site=AccountAuthorizationPolicy.website(platform);if(site.isEmpty())return;
        boolean scan=AccountAuthorizationPolicy.nativeQr(platform);
        LinearLayout options=column();LinearLayout preview=row();preview.addView(platformMark(platform),new LayoutParams(dp(44),dp(44)));TextView previewName=heading(PlatformCatalog.name(platform));LayoutParams previewParams=new LayoutParams(0,-2,1);previewParams.setMarginStart(dp(12));preview.addView(previewName,previewParams);options.addView(preview);
        append(options,note("扫码由平台本人确认；只有平台核验通过才会更新听屿的本机关联。"),8);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("登录平台账号").setView(options).setNegativeButton("暂不登录",null).create();
        if(scan)append(options,button("使用网易云音乐扫码",0,true,()->{sheet.dismiss();action.accept(platform,"native-qr");}),12);
        if(PlatformCatalog.QQ.equals(platform)){
            append(options,button("QQ 扫码登录",0,true,()->{sheet.dismiss();action.accept(platform,"qq-qr");}),12);
            append(options,button("微信扫码登录",0,false,()->{sheet.dismiss();action.accept(platform,"qq-wechat-qr");}),8);
        }
        if(PlatformCatalog.QS.equals(platform))append(options,button("汽水音乐扫码登录",0,true,()->{sheet.dismiss();action.accept(platform,"qishui-qr");}),12);
        append(options,button("Cookie 登录",0,false,()->{sheet.dismiss();action.accept(platform,"cookie");}),8);
        if(saved)append(options,button("重新验证本机关联",0,false,()->{sheet.dismiss();action.accept(platform,"verify");}),8);
        append(options,button("在系统中打开平台官网",0,false,()->{sheet.dismiss();action.accept(platform,"visit-site");}),8);
        append(options,note("扫码由平台本人确认；只打开平台官网不改变本机关联，也不需要粘贴任何凭据。"),6);show(sheet);
    }
    void bind(JSONObject state){
        accounts.removeAllViews();
        for(int i=0;i<PLATFORMS.length;i++){
            if(i>0)divider(accounts);
            String platform=PLATFORMS[i];JSONObject known=state.optJSONObject(platform);if(known==null)known=new JSONObject();
            boolean connected=known.optBoolean("connected")&&AccountPlaylists.validOwner(known.optString("accountKey"));
            boolean saved=known.optBoolean("stored"),expired=known.optBoolean("needsLogin");
            String name=PlatformCatalog.name(platform),nickname=Library.label(known.optString("nickname"),"已连接",80);
            String caption=connected?nickname+(PlatformCatalog.QQ.equals(platform)&&"web".equals(known.optString("audience"))?" · 网页会话":""):
                expired?"登录需更新":saved?"已保存 · 待验证":"未登录";
            LinearLayout row=row();row.setMinimumHeight(dp(72));row.setPadding(0,dp(8),0,dp(8));
            FrameLayout mark=platformMark(platform);row.addView(mark,new LayoutParams(dp(44),dp(44)));
            LinearLayout copy=column();LayoutParams slot=new LayoutParams(0,-2,1);slot.setMarginStart(dp(12));row.addView(copy,slot);
            copy.addView(heading(name));append(copy,note(caption),5);
            String label=connected?"歌单":saved&&!expired?"验证":"登录";
            Button first=button(label,0,false,()->action.accept(platform,connected?"lists":saved&&!expired?"verify":"authorize"));
            first.setContentDescription(name+label);first.setTextColor(PRIMARY);first.setTextSize(14);first.setBackground(shape(0xffe8efff,12));first.setMinWidth(0);first.setMinimumWidth(0);first.setMinHeight(0);first.setMinimumHeight(0);first.setPadding(dp(8),0,dp(8),0);row.addView(first,new LayoutParams(dp(56),dp(44)));
            if(saved||connected){
                android.widget.ImageButton more=new android.widget.ImageButton(activity);more.setImageResource(R.drawable.ic_more);more.setColorFilter(MUTED);more.setBackgroundColor(0);
                more.setContentDescription(name+"的更多操作");more.setOnClickListener(v->menu(platform,connected));row.addView(more,new LayoutParams(dp(44),dp(48)));
            }
            accounts.addView(row,new LayoutParams(-1,-2));
        }
    }
    private FrameLayout platformMark(String platform){
        FrameLayout mark=new FrameLayout(activity);mark.setBackground(shape(0xffdbe8ff,12));
        ImageView glyph=new ImageView(activity);glyph.setScaleType(ImageView.ScaleType.FIT_CENTER);glyph.setColorFilter(PRIMARY);
        glyph.setImageResource(PlatformCatalog.WY.equals(platform)?R.drawable.platform_netease:PlatformCatalog.QQ.equals(platform)?R.drawable.platform_qq:R.drawable.platform_qishui);
        mark.addView(glyph,new FrameLayout.LayoutParams(dp(26),dp(26),Gravity.CENTER));return mark;
    }
    private void menu(String platform,boolean connected){
        LinearLayout options=column();MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(PlatformCatalog.name(platform))
            .setView(options).setNegativeButton("取消",null).create();
        if(connected){
            append(options,button("管理歌单同步",0,false,()->{sheet.dismiss();action.accept(platform,"lists");}),0);
            if(AccountAuthorizationPolicy.personalTracks(platform,"liked")){
                append(options,button("汽水 · 我喜欢的",0,false,()->{sheet.dismiss();action.accept(platform,"liked");}),8);
                append(options,button("汽水 · 最近播放",0,false,()->{sheet.dismiss();action.accept(platform,"recent");}),8);
            }
        }
        append(options,button("重新验证",0,false,()->{sheet.dismiss();action.accept(platform,"verify");}),8);
        append(options,button("登录方式",0,false,()->{sheet.dismiss();action.accept(platform,"authorize");}),8);
        append(options,button("断开关联…",0,false,()->{sheet.dismiss();action.accept(platform,"disconnect");}),8);show(sheet);
    }
}
