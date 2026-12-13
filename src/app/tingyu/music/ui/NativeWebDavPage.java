package app.tingyu.music;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Inline configuration and sync controls, following the existing WebDAV screen. */
final class NativeWebDavPage extends NativeBackupLayout {
    private static final int[] INTERVALS={15,60,360,1440};
    private static final String[] INTERVAL_LABELS={"15 分钟","1 小时","6 小时","24 小时"};
    private final NativePageHost host;
    private final EditText server,user,password,path,passphrase;
    private final MiuixSwitch clearPassword;
    private final MiuixSwitch automatic;
    private final TextView intervalValue,scopeValue,status,logs;
    private final ScrollView logScroll;
    private final View intervalRow,scopeRow;
    private final Button save,pull,push;
    private JSONObject data=new JSONObject();
    private boolean binding,dirty,saving;

    NativeWebDavPage(Activity context,NativePageHost host){
        super(context,"WebDAV 同步",host::nativeBack);
        this.host=host;
        LinearLayout config=card();
        LinearLayout title=row();
        title.addView(icon(R.drawable.ic_settings,PRIMARY),new LayoutParams(dp(18),dp(18)));
        LayoutParams titleParams=new LayoutParams(WRAP_CONTENT,WRAP_CONTENT);titleParams.setMarginStart(dp(8));
        title.addView(heading("连接配置"),titleParams);config.addView(title);
        server=field(config,"服务器地址","https://…/webdav",InputType.TYPE_TEXT_VARIATION_URI,2048,16);
        user=field(config,"用户名（可选）","",0,250,12);
        password=field(config,"密码（可选）","没有密码可留空",InputType.TYPE_TEXT_VARIATION_PASSWORD,1000,12);
        LinearLayout clearRow=row();clearRow.setMinimumHeight(dp(44));clearRow.addView(text("清除已保存的登录密码",12,MUTED),new LayoutParams(0,WRAP_CONTENT,1));clearPassword=new MiuixSwitch(context);clearRow.addView(clearPassword,new LayoutParams(dp(44),dp(44)));config.addView(clearRow);
        path=field(config,"备份路径","/Tingyu/ 或留空",0,512,12);
        passphrase=field(config,"加密备份口令","至少 10 位，恢复时需要",InputType.TYPE_TEXT_VARIATION_PASSWORD,1024,12);
        append(config,note("使用 HTTPS 和已存在的目录。填好后先保存，再拉取或推送；密码不会在页面回读。"),8);
        save=button("保存配置",0,true,this::saveConfiguration);append(config,save,12);
        LinearLayout toggle=row();toggle.setMinimumHeight(dp(52));toggle.setPadding(0,dp(8),0,dp(8));
        LinearLayout copy=column();copy.addView(heading("自动同步"));append(copy,note("应用运行时按间隔推送，遇到远端冲突不覆盖"),4);
        toggle.addView(copy,new LayoutParams(0,WRAP_CONTENT,1));
        automatic=new MiuixSwitch(context);automatic.setContentDescription("自动同步");
        toggle.addView(automatic,new LayoutParams(dp(44),dp(44)));append(config,toggle,8);divider(config);
        intervalValue=text("",14,MUTED);intervalRow=option("同步间隔",intervalValue,()->pickInterval(context));config.addView(intervalRow);divider(config);
        scopeValue=text("",14,MUTED);scopeRow=option("同步内容",scopeValue,()->host.nativeOpen(NativeHomePolicy.Route.WEBDAV_SCOPE));config.addView(scopeRow);divider(config);
        LinearLayout actions=row();
        pull=button("拉取",R.drawable.ic_download,false,host::nativeWebDavPull);
        push=button("推送",R.drawable.ic_upload,true,host::nativeWebDavPush);
        actions.addView(pull,new LayoutParams(0,WRAP_CONTENT,1));
        LayoutParams pushParams=new LayoutParams(0,WRAP_CONTENT,1);pushParams.setMarginStart(dp(8));actions.addView(push,pushParams);
        append(config,actions,16);body.addView(config);
        LinearLayout logCard=card();logCard.addView(heading("同步日志"));
        status=note("");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);append(logCard,status,8);
        logScroll=new ScrollView(context){
            @Override protected void onMeasure(int width,int height){
                super.onMeasure(width,MeasureSpec.makeMeasureSpec(dp(160),MeasureSpec.AT_MOST));
            }
        };
        logScroll.setNestedScrollingEnabled(true);logScroll.setBackground(shape(ALT,12));
        logs=note("");logs.setPadding(dp(12),dp(8),dp(12),dp(8));logScroll.addView(logs);append(logCard,logScroll,8);append(logCard,note("日志保留最近 160 条，超限自动清理最早记录。"),8);append(body,logCard,16);
        TextWatcher edits=new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){if(!binding)edited();}
            public void afterTextChanged(Editable s){}
        };
        for(EditText field:new EditText[]{server,user,password,path,passphrase})field.addTextChangedListener(edits);
        clearPassword.setOnChange(on->{if(!binding)edited();});
        automatic.setOnChange(on->{
            if(binding)return;
            if(on&&!data.optBoolean("configured"))host.nativeToast("请先保存 WebDAV 配置。");
            else if(on&&data.optInt("autoMask",1)==0){host.nativeToast("请先选择自动同步内容。");host.nativeOpen(NativeHomePolicy.Route.WEBDAV_SCOPE);}
            else host.nativeWebDavAuto(on);
            setStatus(host.nativeWebDavStatus());
        });
        setStatus(host.nativeWebDavStatus());requestFocus();
    }

    private void edited(){
        dirty=true;
        host.nativeWebDavPrivacy(password.length()>0||passphrase.length()>0);
        updateControls();
    }

    private void saveConfiguration(){
        if(saving||data.optBoolean("busy"))return;
        if(server.getText().toString().trim().isEmpty()){server.setError("请填写 HTTPS 服务器地址。");server.requestFocus();return;}
        try{
            JSONObject json=new JSONObject().put("server",server.getText().toString()).put("user",user.getText().toString())
                .put("pass",password.getText().toString()).put("path",path.getText().toString())
                .put("key",passphrase.getText().toString()).put("clearPassword",clearPassword.isChecked());
            saving=true;updateControls();host.nativeWebDavSave(json.toString());
        }catch(JSONException error){saved(false);host.nativeToast("配置格式不正确。");}
    }

    void saved(boolean ok){
        saving=false;
        if(ok){binding=true;password.setText("");passphrase.setText("");clearPassword.setChecked(false);binding=false;dirty=false;host.nativeWebDavPrivacy(false);}
        setStatus(host.nativeWebDavStatus());
    }

    void setStatus(String raw){
        try{data=new JSONObject(raw);}catch(JSONException invalid){return;}
        binding=true;
        if(!dirty&&!saving){
            server.setText(data.optString("server"));user.setText(data.optString("user"));path.setText(data.optString("path"));
            password.setHint(data.optBoolean("hasPassword")?"已保存，留空保留":"没有密码可留空");
            clearPassword.setVisibility(data.optBoolean("hasPassword")?VISIBLE:GONE);
            passphrase.setHint(data.optBoolean("configured")?"地址和用户名不变可留空":"至少 10 位，恢复时需要");
        }
        automatic.setChecked(data.optBoolean("auto"));binding=false;
        intervalValue.setText(INTERVAL_LABELS[intervalIndex(data.optInt("interval",60))]);
        scopeValue.setText("手动 "+Integer.bitCount(data.optInt("mask",1)&15)+" 项 · 自动 "+Integer.bitCount(data.optInt("autoMask",1)&15)+" 项");
        JSONArray entries=data.optJSONArray("logs");StringBuilder log=new StringBuilder();
        for(int i=entries==null?0:Math.max(0,entries.length()-24);entries!=null&&i<entries.length();i++){
            if(log.length()>0)log.append('\n');log.append(entries.optString(i));
        }
        logs.setText(log);logScroll.setVisibility(log.length()>0?VISIBLE:GONE);
        updateControls();
    }

    @Override protected void onDetachedFromWindow(){
        host.nativeWebDavPrivacy(false);
        super.onDetachedFromWindow();
    }

    private void updateControls(){
        boolean waiting=saving||data.optBoolean("busy"), blocked=waiting||dirty;
        boolean configured=data.optBoolean("configured");
        save.setEnabled(!waiting);automatic.setEnabled(!blocked);intervalRow.setEnabled(!blocked);scopeRow.setEnabled(!blocked);
        pull.setEnabled(configured&&!blocked);push.setEnabled(configured&&!blocked);
        status.setText(data.optString("note").isEmpty()?configured?"可拉取预览或推送加密备份":"先保存连接配置":data.optString("note"));
        if(dirty&&!waiting)status.setText("配置已修改，请先保存。"+(data.optString("note").isEmpty()?"":"\n"+data.optString("note")));
    }

    private View option(String name,TextView value,Runnable click){
        LinearLayout row=row();row.setMinimumHeight(dp(52));row.setPadding(0,dp(8),0,dp(8));
        row.addView(text(name,14,TEXT),new LayoutParams(0,WRAP_CONTENT,1));row.addView(value);
        LayoutParams p=new LayoutParams(dp(18),dp(18));p.setMarginStart(dp(8));row.addView(icon(R.drawable.ic_chevron,MUTED),p);
        row.setFocusable(true);row.setOnClickListener(v->click.run());return row;
    }

    private void pickInterval(Activity context){
        LinearLayout choices=column();int selected=intervalIndex(data.optInt("interval",60));
        MiuixSheet sheet=new MiuixSheet.Builder(context).setTitle("同步间隔").setView(choices).setNegativeButton("取消",null).create();
        for(int i=0;i<INTERVALS.length;i++){
            final int index=i;boolean on=index==selected;LinearLayout row=row();row.setMinimumHeight(dp(50));row.setPadding(dp(14),0,dp(14),0);
            GradientDrawable bg=new GradientDrawable();bg.setColor(on?0xffdbe8ff:NativeBackupLayout.SURFACE);bg.setCornerRadius(dp(14));row.setBackground(bg);
            row.addView(text(INTERVAL_LABELS[i],14,on?NativeBackupLayout.PRIMARY:NativeBackupLayout.TEXT),new LayoutParams(0,WRAP_CONTENT,1));
            ImageView check=icon(R.drawable.ic_check_white,NativeBackupLayout.PRIMARY);check.setVisibility(on?VISIBLE:INVISIBLE);row.addView(check,new LayoutParams(dp(18),dp(18)));
            row.setContentDescription(INTERVAL_LABELS[i]);row.setOnClickListener(v->{sheet.dismiss();host.nativeWebDavInterval(INTERVALS[index]);});
            LayoutParams rp=new LayoutParams(-1,WRAP_CONTENT);rp.bottomMargin=dp(4);choices.addView(row,rp);
        }
        sheet.show();
    }

    private static int intervalIndex(int minutes){for(int i=0;i<INTERVALS.length;i++)if(INTERVALS[i]==minutes)return i;return 1;}

    private EditText field(LinearLayout parent,String label,String hint,int type,int limit,int top){
        TextView labelView=text(label,14,MUTED);append(parent,labelView,top);
        EditText edit=new EditText(getContext());edit.setId(View.generateViewId());labelView.setLabelFor(edit.getId());
        edit.setHint(hint);edit.setHintTextColor(MUTED);edit.setTextColor(TEXT);edit.setTextSize(14);edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT|type);edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        edit.setSaveEnabled(false);edit.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        StateListDrawable bg=new StateListDrawable();
        GradientDrawable focus=shape(SURFACE,12);focus.setStroke(dp(2),PRIMARY);
        GradientDrawable normal=shape(SURFACE,12);normal.setStroke(dp(1),LINE);
        bg.addState(new int[]{android.R.attr.state_focused},focus);bg.addState(new int[]{},normal);edit.setBackground(bg);
        edit.setPadding(dp(12),0,dp(12),0);
        LayoutParams p=new LayoutParams(MATCH_PARENT,dp(48));p.topMargin=dp(4);parent.addView(edit,p);return edit;
    }
}
