package app.tingyu.music;

import android.content.Context;
import android.widget.LinearLayout;
import org.json.JSONObject;

/** The WebDAV scope is a separate page, as in the classic app. */
final class NativeBackupScopePage extends NativeBackupLayout {
    NativeBackupScopePage(Context context,NativePageHost host,JSONObject status){
        super(context,"同步内容",host::nativeBack);
        NativeBackupSelection manual=group("手动推送","仅在你主动点击推送时使用。",status.optInt("mask",1),0);
        NativeBackupSelection automatic=group("自动同步","App 运行中按间隔推送这些内容。默认不备份登录账号。",status.optInt("autoMask",1),16);
        append(body,button("保存范围",0,true,()->{
            if(manual.mask()==0){host.nativeToast("请选择手动推送的内容。");return;}
            if(host.nativeWebDavScopes(manual.mask(),automatic.mask()))host.nativeBack();
        }),16);
    }

    NativeBackupScopePage(Context context,NativePageHost host,int mask,java.util.function.IntPredicate save){
        super(context,"备份内容",host::nativeBack);
        NativeBackupSelection local=group("选择要备份的数据","只备份勾选内容，不包含音频。账号默认不选；多类备份会加密。",mask,0);
        append(body,button("保存范围",0,true,()->{
            if(local.mask()==0){host.nativeToast("至少选择一类备份内容。");return;}
            if(save.test(local.mask()))host.nativeBack();
        }),16);
    }

    private NativeBackupSelection group(String title,String detail,int mask,int gap){
        LinearLayout card=card();card.addView(heading(title));append(card,note(detail),8);
        NativeBackupSelection options=new NativeBackupSelection(getContext(),15,mask,true);
        append(card,options,8);append(body,card,gap);return options;
    }
}
