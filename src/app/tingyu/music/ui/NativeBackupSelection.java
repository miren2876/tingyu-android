package app.tingyu.music;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.function.IntConsumer;

/** Uses the persisted backup mask, with no opt-in to credentials on a new restore. */
final class NativeBackupSelection extends LinearLayout {
    private static final String[] LABELS={"歌单与喜欢","JS 音源","登录账号","应用设置"};
    private final View[] boxes=new View[LABELS.length];

    NativeBackupSelection(Context context,int available,int checked){this(context,available,checked,false);}
    NativeBackupSelection(Context context,int available,int checked,boolean scope){
        super(context);setOrientation(VERTICAL);
        for(int i=0;i<boxes.length;i++){
            int bit=1<<i;if((available&bit)==0)continue;
            View box;
            if(scope){
                View divider=new View(context);divider.setBackgroundColor(NativeBackupLayout.LINE);addView(divider,new LayoutParams(-1,MiuixSheet.dp(this,1)));
                LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(MiuixSheet.dp(this,48));
                TextView name=new TextView(context);name.setText(LABELS[i]);name.setTextSize(14);name.setTextColor(NativeBackupLayout.TEXT);
                row.addView(name,new LayoutParams(0,-2,1));
                MiuixSwitch toggle=new MiuixSwitch(context);toggle.setContentDescription(LABELS[i]);
                row.addView(toggle,new LayoutParams(MiuixSheet.dp(this,44),MiuixSheet.dp(this,44)));
                row.setOnClickListener(v->toggle.setChecked(!toggle.isChecked()));addView(row,new LayoutParams(-1,-2));box=toggle;
            }else{
                LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(MiuixSheet.dp(this,48));
                TextView name=new TextView(context);name.setText(LABELS[i]);name.setTextSize(14);name.setTextColor(NativeBackupLayout.TEXT);row.addView(name,new LayoutParams(0,-2,1));
                MiuixSwitch choice=new MiuixSwitch(context);row.addView(choice,new LayoutParams(MiuixSheet.dp(this,44),MiuixSheet.dp(this,44)));addView(row,new LayoutParams(-1,-2));box=choice;
            }
            if(box instanceof MiuixSwitch)((MiuixSwitch)box).setChecked((checked&bit)!=0);else ((CheckBox)box).setChecked((checked&bit)!=0);boxes[i]=box;
        }
    }

    int mask(){int out=0;for(int i=0;i<boxes.length;i++)if(boxes[i] instanceof MiuixSwitch?((MiuixSwitch)boxes[i]).isChecked():boxes[i]!=null&&((CheckBox)boxes[i]).isChecked())out|=1<<i;return out;}

    void showRestore(Activity activity,boolean local,IntConsumer confirm){
        LinearLayout content=new LinearLayout(activity);content.setOrientation(VERTICAL);
        TextView help=new TextView(activity);
        help.setText("只恢复勾选的类别。保留本机歌单及已有登录，补充未保存的曲目；恢复的 JS 音源默认关闭。");
        content.addView(help);content.addView(this);
        MiuixSheet sheet=new MiuixSheet.Builder(activity).setTitle(local?"恢复本地备份":"恢复 WebDAV 备份")
            .setView(content).setNegativeButton("取消",null).setPositiveButton("确认恢复",(d,w)->confirm.accept(mask())).create();
        sheet.show();
        android.widget.Button yes=sheet.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        yes.setEnabled(mask()!=0);
        for(View box:boxes){if(box instanceof MiuixSwitch)((MiuixSwitch)box).setOnChange(on->yes.setEnabled(mask()!=0));else if(box instanceof CompoundButton)((CompoundButton)box).setOnCheckedChangeListener((v,on)->yes.setEnabled(mask()!=0));}
    }
}
