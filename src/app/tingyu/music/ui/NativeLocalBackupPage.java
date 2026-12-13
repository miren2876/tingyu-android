package app.tingyu.music;

import android.content.Context;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONException;
import org.json.JSONObject;

final class NativeLocalBackupPage extends NativeBackupLayout {
    private final TextView status;
    private final Button restore,export;
    private final LinearLayout scope;
    NativeLocalBackupPage(Context context,Runnable back,int mask,Runnable chooseScope,Runnable restoreFile,Runnable exportFile){
        super(context,"本地备份",back);
        LinearLayout config=card(),title=row();
        title.addView(icon(R.drawable.ic_download,PRIMARY),new LayoutParams(dp(18),dp(18)));
        LayoutParams tp=new LayoutParams(WRAP_CONTENT,WRAP_CONTENT);tp.setMarginStart(dp(8));
        title.addView(heading("本地备份"),tp);config.addView(title);
        append(config,note("导出选中的内容，不包含音频。仅歌单时兼容旧版 JSON；其他范围使用口令加密。"),12);
        scope=row();scope.setGravity(Gravity.CENTER_VERTICAL);scope.setMinimumHeight(dp(52));
        scope.addView(text("备份内容",14,TEXT),new LayoutParams(0,WRAP_CONTENT,1));
        scope.addView(text("已选 "+Integer.bitCount(mask)+" 项",14,MUTED));
        LayoutParams chevron=new LayoutParams(dp(18),dp(18));chevron.setMarginStart(dp(8));scope.addView(icon(R.drawable.ic_chevron,MUTED),chevron);
        scope.setFocusable(true);scope.setOnClickListener(v->chooseScope.run());append(config,scope,8);divider(config);
        LinearLayout actions=row();restore=button("导入备份",R.drawable.ic_upload,false,restoreFile);export=button("导出备份",R.drawable.ic_download,true,exportFile);
        actions.addView(restore,new LayoutParams(0,WRAP_CONTENT,1));
        LayoutParams ep=new LayoutParams(0,WRAP_CONTENT,1);ep.setMarginStart(dp(8));actions.addView(export,ep);append(config,actions,16);
        status=note("");status.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);append(config,status,8);body.addView(config);
    }
    void setStatus(String raw){
        try{
            JSONObject result=new JSONObject(raw);boolean idle=!result.optBoolean("busy");
            restore.setEnabled(idle);export.setEnabled(idle);scope.setEnabled(idle);status.setText(result.optString("note"));
        }catch(JSONException ignored){}
    }
}
