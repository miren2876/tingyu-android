package app.tingyu.music;

import android.app.Activity;
import android.widget.TextView;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

final class DownloadFolderSheet {
    private DownloadFolderSheet(){}
    static void show(Activity activity,Library library,Executor files,Runnable pick,Consumer<String> updated,Consumer<String> error){
        TextView body=new TextView(activity);
        body.setText("当前："+library.documents.downloadLabel()+"\n只更改之后下载的保存位置，不移动已保存文件。");
        new MiuixSheet.Builder(activity).setTitle("下载保存位置").setView(body).setNeutralButton("应用专用目录",(d,w)->files.execute(()->{
            try{library.documents.resetDownloads();String value=library.documents.downloadLabel();activity.runOnUiThread(()->{if(!activity.isDestroyed())updated.accept(value);});}
            catch(Exception failure){activity.runOnUiThread(()->{if(!activity.isDestroyed())error.accept("未能保存目录设置，原设置保留。");});}
        })).setPositiveButton("选择共享文件夹",(d,w)->pick.run()).setNegativeButton("取消",null).create().show();
    }
}
