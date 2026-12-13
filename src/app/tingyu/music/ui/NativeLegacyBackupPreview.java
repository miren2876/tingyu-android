package app.tingyu.music;

import android.app.Activity;
import android.content.DialogInterface;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/** Preview and select a plain backup before a single local commit. */
final class NativeLegacyBackupPreview {
    private final Activity activity;
    private final LegacyPlaylistBackup.Preview preview;
    private final List<List<String>> tracks=new ArrayList<>();
    private final boolean[] chosen;
    private final Consumer<JSONObject> commit;
    NativeLegacyBackupPreview(Activity activity,LegacyPlaylistBackup.Preview preview,Consumer<JSONObject> commit){
        this.activity=activity;this.preview=preview;this.commit=commit;
        chosen=new boolean[preview.groups.size()];java.util.Arrays.fill(chosen,true);
        for(LegacyPlaylistBackup.Group group:preview.groups)tracks.add(new ArrayList<>(group.ids));
    }
    void show(){
        LinearLayout fields=column();TextView intro=new TextView(activity);
        intro.setText(preview.groups.isEmpty()?"备份里没有可导入的歌单或匹配的喜欢歌曲。":
            "勾选整张歌单，或点「选歌曲」逐首选择。原有歌单不变。"+(preview.missed>0?" 有 "+preview.missed+" 条曲目未能在本机匹配。":""));
        fields.addView(intro);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle("选择要导入的歌单").setView(fields)
            .setNegativeButton("取消",null).setPositiveButton("导入选中",(d,w)->confirm()).create();
        for(int i=0;i<preview.groups.size();i++){
            final int index=i;
            LegacyPlaylistBackup.Group group=preview.groups.get(index);
            LinearLayout row=new LinearLayout(activity);row.setGravity(Gravity.CENTER_VERTICAL);
            TextView label=new TextView(activity);label.setText(group.title+" · "+tracks.get(index).size()+" 首");label.setTextSize(14);label.setTextColor(NativeBackupLayout.TEXT);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            MiuixSwitch box=new MiuixSwitch(activity);box.setChecked(chosen[index]);box.setOnChange(on->{chosen[index]=on;update(sheet);});row.addView(box,new LinearLayout.LayoutParams(MiuixSheet.dp(activity,44),MiuixSheet.dp(activity,44)));
            if(!group.ids.isEmpty()){
                Button select=new Button(activity);select.setText("选歌曲");MiuixSheet.styleButton(select,false);
                select.setContentDescription("选歌曲："+group.title);select.setOnClickListener(v->{sheet.dismiss();songs(index);});row.addView(select);
            }
            fields.addView(row);
        }
        sheet.show();update(sheet);
    }
    private void update(MiuixSheet sheet){
        for(boolean on:chosen)if(on){sheet.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(true);return;}
        sheet.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(false);
    }
    private void songs(int index){
        LegacyPlaylistBackup.Group group=preview.groups.get(index);
        String[] labels=new String[group.ids.size()];
        for(int i=0;i<labels.length;i++){
            JSONObject row=preview.songs.get(group.ids.get(i));
            labels[i]=row.optString("title")+(row.optString("artist").isEmpty()?"":" · "+row.optString("artist"));
        }
        ListView list=new ListView(activity);list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);list.setNestedScrollingEnabled(true);
        list.setAdapter(new ArrayAdapter<>(activity,android.R.layout.simple_list_item_multiple_choice,labels));
        java.util.HashSet<String> saved=new java.util.HashSet<>(tracks.get(index));
        for(int i=0;i<labels.length;i++)list.setItemChecked(i,saved.contains(group.ids.get(i)));
        LinearLayout fields=column();fields.addView(list,new LinearLayout.LayoutParams(-1,MiuixSheet.dp(activity,Math.min(320,Math.max(60,labels.length*52)))));
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(group.title).setView(fields).setNegativeButton("返回",(d,w)->show())
            .setPositiveButton("保存选择",(d,w)->{
                List<String> selection=new ArrayList<>();for(int i=0;i<labels.length;i++)if(list.isItemChecked(i))selection.add(group.ids.get(i));
                tracks.set(index,selection);chosen[index]=!selection.isEmpty();show();
            }).create();
        sheet.setOnCancelListener(d->show());sheet.show();
    }
    private void confirm(){
        JSONArray playlists=new JSONArray(),liked=new JSONArray();
        try{
            for(int i=0;i<chosen.length;i++)if(chosen[i]){
                LegacyPlaylistBackup.Group group=preview.groups.get(i);
                if(group.likes)liked=new JSONArray(tracks.get(i));
                else playlists.put(new JSONObject().put("id",UUID.randomUUID().toString().replace("-","")).put("title",group.title).put("tracks",new JSONArray(tracks.get(i))));
            }
            commit.accept(new JSONObject().put("liked",liked).put("playlists",playlists));
        }catch(JSONException invalid){android.widget.Toast.makeText(activity,"无法读取所选歌单。",android.widget.Toast.LENGTH_SHORT).show();}
    }
    private LinearLayout column(){LinearLayout view=new LinearLayout(activity);view.setOrientation(LinearLayout.VERTICAL);return view;}
}
