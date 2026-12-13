package app.tingyu.music;

import android.app.Activity;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** The file and public link flows share a single explicit confirmation. */
final class NativeSongImport {
    interface Fetch {void read(String text,String platform,BiConsumer<PlaylistImporter.Draft,String> done);}
    interface Save {void commit(String destination,List<PlaylistImporter.Choice> choices,Consumer<String> done);}
    private static final String[] PLATFORMS={"auto","netease","qq","kuwo","kugou","qishui"};
    private static final int PAGE=40;
    private final BitSet checks=new BitSet();
    private final List<Integer> matches=new ArrayList<>();
    private final List<String> keys=new ArrayList<>();
    private final PlaylistImporter.Draft draft;
    private final TextView count,pageLabel,status;
    private final Button prev,next,cancel,confirm;
    private final EditText query;
    private final ListView rows;
    private final MiuixSheet dialog;
    private int offset;

    NativeSongImport(Activity context,PlaylistImporter.Draft draft,JSONObject library,String targetHint,Save save){
        this.draft=draft;checks.set(0,draft.choices.size());
        LinearLayout body=column(context);TextView title=new TextView(context);title.setText(draft.title);body.addView(title);
        TextView description=new TextView(context);description.setText("读取到 "+draft.choices.size()+" 首"+(draft.skipped>0?"，另有 "+draft.skipped+" 首未读取或不可用":"")+"。只添加勾选内容，不覆盖已有歌曲。"+(draft.note.isEmpty()?"":"\n"+draft.note));body.addView(description);
        status=new TextView(context);status.setVisibility(View.GONE);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);body.addView(status);
        List<String> names=new ArrayList<>();keys.add("");names.add("新建歌单");keys.add("likes");names.add("我喜欢的音乐");
        JSONArray lists=library.optJSONArray("playlists");
        for(int i=0;lists!=null&&i<lists.length();i++){
            JSONObject row=lists.optJSONObject(i);if(row!=null){keys.add(row.optString("id"));names.add(row.optString("title"));}
        }
        TextView label=new TextView(context);label.setText("导入到");body.addView(label);
        Spinner target=spinner(context,names.toArray(new String[0]),"导入到哪个歌单");target.setSelection(Math.max(0,keys.indexOf(targetHint)));label.setLabelFor(target.getId());body.addView(target);
        query=new EditText(context);query.setSingleLine(true);query.setHint("搜索歌名或歌手");query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});body.addView(query);
        LinearLayout selection=new LinearLayout(context);selection.setGravity(android.view.Gravity.CENTER_VERTICAL);
        count=new TextView(context);count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);selection.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        selection.addView(button(context,"全选",()->{checks.set(0,draft.choices.size());paint();}));
        selection.addView(button(context,"清空",()->{checks.clear();paint();}));body.addView(selection);
        LinearLayout pager=new LinearLayout(context);pager.setGravity(android.view.Gravity.CENTER_VERTICAL);
        prev=button(context,"上一页",()->{offset-=PAGE;paint();});pager.addView(prev);
        pageLabel=new TextView(context);pageLabel.setGravity(android.view.Gravity.CENTER);pager.addView(pageLabel,new LinearLayout.LayoutParams(0,-2,1));
        next=button(context,"下一页",()->{offset+=PAGE;paint();});pager.addView(next);body.addView(pager);
        rows=new ListView(context);rows.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);rows.setNestedScrollingEnabled(true);
        body.addView(rows,new LinearLayout.LayoutParams(-1,MiuixSheet.dp(context,224)));

        dialog=new MiuixSheet.Builder(context).setTitle("选择要导入的歌曲").setView(body).setNegativeButton("取消",null).setPositiveButton("导入选中",null).create();
        cancel=dialog.getButton(DialogInterface.BUTTON_NEGATIVE);confirm=dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        confirm.setOnClickListener(v->{
            if(checks.isEmpty())return;
            List<PlaylistImporter.Choice> selected=new ArrayList<>();for(int i=checks.nextSetBit(0);i>=0;i=checks.nextSetBit(i+1))selected.add(draft.choices.get(i));
            confirm.setEnabled(false);cancel.setEnabled(false);dialog.setCancelable(false);
            target.setEnabled(false);query.setEnabled(false);rows.setEnabled(false);prev.setEnabled(false);next.setEnabled(false);
            selection.getChildAt(1).setEnabled(false);selection.getChildAt(2).setEnabled(false);
            status.setVisibility(View.VISIBLE);status.setText("正在保存选中的曲目…");
            save.commit(keys.get(target.getSelectedItemPosition()),selected,error->{
                if(!dialog.isShowing())return;
                if(error==null){dialog.dismiss();return;}
                cancel.setEnabled(true);dialog.setCancelable(true);dialog.setCanceledOnTouchOutside(true);
                target.setEnabled(true);query.setEnabled(true);rows.setEnabled(true);
                selection.getChildAt(1).setEnabled(true);selection.getChildAt(2).setEnabled(true);
                status.setText(error);paint();
            });
        });
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int n,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int n){offset=0;filter();}
            public void afterTextChanged(Editable s){}
        });
        rows.setOnItemClickListener((parent,view,position,id)->{
            int index=offset+position;if(index>=matches.size())return;checks.set(matches.get(index),rows.isItemChecked(position));updateCount();
        });
    }
    void show(){filter();dialog.show();}
    void show(Runnable closed){dialog.setOnDismissListener(d->closed.run());show();}
    private void filter(){
        matches.clear();String term=PlaylistOrder.fold(query.getText().toString());
        for(int i=0;i<draft.choices.size();i++){
            PlaylistImporter.Choice song=draft.choices.get(i);
            if(PlaylistOrder.matches(song.title,song.artist,term))matches.add(i);
        }
        paint();
    }
    private void paint(){
        offset=Math.max(0,Math.min(offset,Math.max(0,(matches.size()-1)/PAGE)*PAGE));
        List<String> labels=new ArrayList<>();for(int i=offset;i<Math.min(offset+PAGE,matches.size());i++){
            PlaylistImporter.Choice song=draft.choices.get(matches.get(i));labels.add(song.title+(song.artist.isEmpty()?"":" · "+song.artist));
        }
        rows.clearChoices();rows.setAdapter(new ArrayAdapter<>(rows.getContext(),android.R.layout.simple_list_item_multiple_choice,labels));
        for(int i=0;i<labels.size();i++)rows.setItemChecked(i,checks.get(matches.get(offset+i)));
        rows.setVisibility(labels.isEmpty()?View.GONE:View.VISIBLE);
        prev.setEnabled(offset>0);next.setEnabled(offset+PAGE<matches.size());
        pageLabel.setText(matches.isEmpty()?"没有匹配的歌曲":(offset/PAGE+1)+" / "+((matches.size()+PAGE-1)/PAGE));updateCount();
    }
    private void updateCount(){count.setText("已选 "+checks.cardinality()+" / "+draft.choices.size()+" 首");confirm.setEnabled(!checks.isEmpty()&&cancel.isEnabled());}

    static void showLink(Activity context,Fetch fetch,Consumer<PlaylistImporter.Draft> preview){
        LinearLayout fields=column(context);String[] names=new String[PLATFORMS.length];names[0]="自动识别";
        for(int i=1;i<PLATFORMS.length;i++)names[i]=PlatformCatalog.name(PLATFORMS[i]);
        Spinner platform=spinner(context,names,"选择平台");fields.addView(platform);
        EditText text=new EditText(context);text.setMinLines(2);text.setMaxLines(3);
        text.setHint("粘贴歌单链接、含链接的分享文本，或歌单 ID");text.setFilters(new InputFilter[]{new InputFilter.LengthFilter(850)});fields.addView(text);
        TextView status=new TextView(context);status.setText("公开歌单不用登录。读取后可勾选歌曲。");status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);fields.addView(status);
        MiuixSheet sheet=new MiuixSheet.Builder(context).setTitle("从平台导入歌单").setView(fields).setNegativeButton("取消",null).setPositiveButton("读取歌单",null).create();
        Button read=sheet.getButton(DialogInterface.BUTTON_POSITIVE);
        read.setOnClickListener(v->{
            String input=text.getText().toString().trim();if(input.isEmpty()){text.setError("请输入歌单链接或 ID。");return;}
            read.setEnabled(false);text.setEnabled(false);platform.setEnabled(false);status.setText("正在读取歌单…");
            fetch.read(input,PLATFORMS[platform.getSelectedItemPosition()],(result,error)->{
                if(!sheet.isShowing()||context.isFinishing()||context.isDestroyed())return;
                if(error!=null||result==null||result.choices.isEmpty()){
                    read.setEnabled(true);text.setEnabled(true);platform.setEnabled(true);
                    status.setText(error!=null?error:"歌单没有可导入的曲目。");return;
                }
                sheet.dismiss();preview.accept(result);
            });
        });sheet.show();
    }
    private static LinearLayout column(Activity ctx){LinearLayout view=new LinearLayout(ctx);view.setOrientation(LinearLayout.VERTICAL);return view;}
    private static Button button(Activity ctx,String text,Runnable action){Button b=new Button(ctx);MiuixSheet.styleButton(b,false);b.setText(text);b.setOnClickListener(v->action.run());return b;}
    private static Spinner spinner(Activity ctx,String[] values,String a11y){
        Spinner out=new Spinner(ctx,Spinner.MODE_DIALOG);out.setId(View.generateViewId());out.setContentDescription(a11y);out.setMinimumHeight(MiuixSheet.dp(ctx,48));
        ArrayAdapter<String> options=new ArrayAdapter<>(ctx,android.R.layout.simple_spinner_item,values);options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);out.setAdapter(options);return out;
    }
}
