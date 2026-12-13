package app.tingyu.music;

import android.app.Activity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

final class NativeLibraryStartup extends NativeBackupLayout {
    private final TextView message;
    private final ProgressBar progress;
    private final Button retry,classic;
    NativeLibraryStartup(Activity screen,Runnable again,Runnable compatibility){
        super(screen,"听屿",screen::finish);
        TextView title=heading("本机曲库");title.setTextSize(30);append(body,title,16);
        LinearLayout info=card();message=text("正在检查本机曲库…",14,TEXT);
        message.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);info.addView(message);
        progress=new ProgressBar(screen);append(info,progress,12);append(body,info,16);
        retry=button("重试",0,true,again);classic=button("查看经典界面",0,false,compatibility);
        append(body,retry,16);append(body,classic,8);retry.setVisibility(GONE);classic.setVisibility(GONE);
    }
    void reading(){message.setText("正在读取旧版曲库和设置，不会改动旧数据。");}
    void unavailable(){
        progress.setVisibility(GONE);message.setText("暂时无法确认本机曲库。没有用空曲库替换原数据。可重试，或先在经典界面查看原记录。");
        retry.setVisibility(VISIBLE);classic.setVisibility(VISIBLE);
    }
}
