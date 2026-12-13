package app.tingyu.music;

import android.app.Activity;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.HorizontalScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native forms for one confirmed script; never expose stored variable values or playable URLs. */
final class NativeSourceTools {
    private final Activity activity;
    private final NativeSourcesPage page;
    private final SourcePlugins sources;
    NativeSourceTools(Activity activity,NativeSourcesPage page,SourcePlugins sources){this.activity=activity;this.page=page;this.sources=sources;}

    void variables(SourcePlugins.EditTarget target){
        LinearLayout body=page.column();TextView status=page.note("正在读取脚本声明…");body.addView(status);
        MiuixSheet pending=new MiuixSheet.Builder(activity).setTitle("插件变量").setView(body).setNegativeButton("关闭",null).create();page.showAction(pending);
        sources.readVariables(target,(form,error)->activity.runOnUiThread(()->{
            if(!page.actionCurrent(pending))return;
            if(form==null){status.setText(error);page.append(body,page.button("重新打开详情",0,false,()->page.details(target.id)),8);return;}
            if(form.fields.length()==0){status.setText("此脚本没有声明可设置的变量。");return;}
            editVariables(form);
        }));
    }
    private static final class Field {
        final String key;
        final EditText input;
        final MiuixSwitch clear;
        Field(String key,EditText input,MiuixSwitch clear){this.key=key;this.input=input;this.clear=clear;}
    }
    private void editVariables(SourcePlugins.VariablesForm form){
        LinearLayout body=page.column();body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        body.addView(page.note("变量仅供当前脚本使用。留空保留已有值；不要填写音乐平台登录凭据。"));
        List<Field> fields=new ArrayList<>();
        for(int i=0;i<form.fields.length();i++){
            JSONObject row=form.fields.optJSONObject(i);if(row==null)continue;
            String key=row.optString("key"),title=Library.label(row.optString("name"),key,80);boolean saved=row.optBoolean("configured");
            page.append(body,page.heading(title),12);
            EditText input=new EditText(activity);input.setSingleLine(true);input.setSaveEnabled(false);
            input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setImeOptions(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});
            input.setHint(saved?"已设置 · 可输入新值":"未设置 · 选填");input.setContentDescription(title);body.addView(input);
            MiuixSwitch clear=null;
            if(saved){LinearLayout clearRow=new LinearLayout(activity);clearRow.setGravity(android.view.Gravity.CENTER_VERTICAL);clearRow.setMinimumHeight(MiuixSheet.dp(activity,44));clearRow.addView(page.note("保存时清除此项"),new LinearLayout.LayoutParams(0,LinearLayout.LayoutParams.WRAP_CONTENT,1));clear=new MiuixSwitch(activity);clearRow.addView(clear,new LinearLayout.LayoutParams(MiuixSheet.dp(activity,44),MiuixSheet.dp(activity,44)));clear.setOnChange(on->input.setEnabled(!on));body.addView(clearRow);}
            fields.add(new Field(key,input,clear));
        }
        TextView status=page.note("");page.append(body,status,8);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("插件变量").setView(body).setNegativeButton("取消",null).setPositiveButton("保存变量",null).create();
        Button save=sheet.getButton(DialogInterface.BUTTON_POSITIVE);save.setOnClickListener(v->{
            if(!page.actionCurrent(sheet)||!save.isEnabled())return;
            try{
                JSONObject patch=new JSONObject();
                for(Field field:fields){
                    if(field.clear!=null&&field.clear.isChecked())patch.put(field.key,JSONObject.NULL);
                    else if(field.input.length()>0)patch.put(field.key,field.input.getText().toString());
                }
                if(patch.length()==0){status.setText("没有修改，原设置保留。");return;}
                save.setEnabled(false);status.setText("正在保存…");
                sources.saveVariables(form,patch.toString(),(ok,message)->activity.runOnUiThread(()->{
                    if(!page.actionCurrent(sheet))return;
                    if(ok){sheet.dismiss();page.message(message);page.reload();}else{status.setText(message);save.setEnabled(true);}
                }));
            }catch(Exception unavailable){status.setText("未能保存变量，原设置保留。");save.setEnabled(true);}
        });page.showAction(sheet,()->{for(Field field:fields)field.input.getText().clear();});
    }
    void test(SourcePlugins.EditTarget target){
        boolean mf="musicfree".equals(target.view.optString("mode"));LinearLayout body=page.column();
        body.addView(page.note("只测试此脚本。会检查媒体响应，不播放、不修改队列或上报。"));
        TextView status=page.note("");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout candidates=page.column();List<String> codes=new ArrayList<>(),names=new ArrayList<>();
        JSONArray providers=target.view.optJSONArray("providers");
        for(int i=0;providers!=null&&i<providers.length();i++){
            JSONObject provider=providers.optJSONObject(i);if(provider==null)continue;
            String code=provider.optString("key");if(!"qs".equals(code)&&PlatformBrowse.hasSongs(code)&&!codes.contains(code)){codes.add(code);names.add(PlatformCatalog.name(PlatformBrowse.kind(code)));}
        }
        final int[] picked={0};
        if(!mf&&!codes.isEmpty()){
            LinearLayout chips=new LinearLayout(activity);chips.setOrientation(LinearLayout.HORIZONTAL);
            TextView[] chipViews=new TextView[codes.size()];
            Runnable paint=()->{for(int i=0;i<chipViews.length;i++){boolean on=i==picked[0];TextView chip=chipViews[i];chip.setTextColor(on?NativeBackupLayout.PRIMARY:NativeBackupLayout.TEXT);GradientDrawable bg=new GradientDrawable();bg.setColor(on?0xffdbe8ff:NativeBackupLayout.SURFACE);bg.setCornerRadius(MiuixSheet.dp(activity,19));chip.setBackground(bg);}};
            for(int i=0;i<codes.size();i++){final int index=i;TextView chip=new TextView(activity);chip.setText(names.get(i));chip.setTextSize(13);chip.setGravity(android.view.Gravity.CENTER);chip.setPadding(MiuixSheet.dp(activity,14),0,MiuixSheet.dp(activity,14),0);chip.setContentDescription(names.get(i));chip.setOnClickListener(v->{picked[0]=index;paint.run();});chipViews[i]=chip;LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,MiuixSheet.dp(activity,38));if(i>0)cp.setMarginStart(MiuixSheet.dp(activity,6));chips.addView(chip,cp);}
            HorizontalScrollView scroll=new HorizontalScrollView(activity);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(chips,new android.widget.FrameLayout.LayoutParams(-2,-2));page.append(body,scroll,8);paint.run();
        }
        EditText query=new EditText(activity);query.setHint("歌名或歌手");query.setSingleLine(true);query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        Button search=new Button(activity);search.setText("搜索曲目");
        if(mf||!codes.isEmpty()){page.append(body,query,8);page.append(body,search,8);}
        page.append(body,candidates,8);page.append(body,status,8);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("测试取流").setView(body).setNegativeButton("关闭",null).create();
        List<Library.Track> shown=new ArrayList<>();boolean[] busy={false};
        Runnable render=()->{
            candidates.removeAllViews();for(Library.Track track:shown){
                Button pick=page.button(track.title+" · "+track.artist,0,false,()->{
                    if(busy[0]||!page.actionCurrent(sheet))return;busy[0]=true;search.setEnabled(false);status.setText("正在检查这个脚本的媒体响应…");
                    sources.test(target,track,(ok,message)->activity.runOnUiThread(()->{
                        if(!page.actionCurrent(sheet))return;busy[0]=false;search.setEnabled(true);status.setText((ok?"通过：":"未通过：")+message);
                    }));
                });page.append(candidates,pick,6);
            }
        };
        search.setOnClickListener(v->{
            String text=query.getText().toString().trim();if(text.isEmpty()){query.setError("请输入歌名或歌手。");return;}
            if(busy[0]||!page.actionCurrent(sheet))return;busy[0]=true;search.setEnabled(false);shown.clear();render.run();status.setText("正在搜索…");
            String code=mf?"":codes.get(picked[0]);
            sources.testSearch(target,text,code,(tracks,error)->activity.runOnUiThread(()->{
                if(!page.actionCurrent(sheet))return;busy[0]=false;search.setEnabled(true);
                if(tracks!=null)shown.addAll(tracks);render.run();status.setText(error!=null?error:shown.isEmpty()?"没有找到适合测试的曲目。":"选择一首检查媒体响应。");
            }));
        });
        try{
            Library.Track current=Library.get(activity).find(new JSONObject(PlaybackService.state(activity)).optString("id"));
            if(current!=null&&!mf&&PlatformCatalog.isReference(current)){
                String code=PlatformBrowse.code(current.kind);for(int i=0;providers!=null&&i<providers.length();i++){
                    JSONObject provider=providers.optJSONObject(i);if(provider!=null&&provider.optString("key").equals(code)){shown.add(current);break;}
                }
            }
        }catch(Exception ignored){}
        render.run();if(!mf&&codes.isEmpty()&&shown.isEmpty())status.setText("先选中该脚本支持的当前曲目，再回来测试。");
        page.showAction(sheet);
    }
}
