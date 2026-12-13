package app.tingyu.music;

import java.io.*;
import java.util.Arrays;
import org.json.JSONArray;

/** Offline proof of truthful byte progress and completion boundaries. */
public final class DownloadTasksCheck {
    private static void check(boolean good,String message){if(!good)throw new AssertionError(message);}
    private interface IO {void run()throws Exception;}
    private static void rejects(IO test,String label)throws Exception{
        try{test.run();}catch(IOException expected){return;}
        throw new AssertionError(label);
    }
    public static void main(String[] args)throws Exception{
        DownloadTasks.Task first=DownloadTasks.queue("demo-task","待保存歌曲","歌手");
        check(first!=null&&first.pending()&&first.json().getString("state").equals("queued"),"task is visible before opening a stream");
        check(DownloadTasks.queue(first.id,"重复","")==null,"repeated download is not queued twice");
        byte[] bytes=new byte[69000];Arrays.fill(bytes,(byte)2);
        first.start();ByteArrayOutputStream copied=new ByteArrayOutputStream();
        DownloadTasks.copy(new ByteArrayInputStream(bytes),copied,bytes.length,100000,first);
        check(first.json().getLong("bytes")==69000&&first.json().getLong("total")==69000,"counts actual bytes copied");
        check(first.json().getString("state").equals("saving")&&first.pending(),"copy of all bytes not a committed download yet");
        check(Arrays.equals(bytes,copied.toByteArray()),"preserves original encoding");
        first.finish("音乐 / 待保存歌曲.flac");
        check(new JSONArray(DownloadTasks.snapshot()).getJSONObject(0).getString("location").endsWith(".flac")&&!first.pending(),"completed job records actual destination");
        DownloadTasks.Task second=DownloadTasks.queue("short-task","截断歌曲","歌手");second.start();
        rejects(()->DownloadTasks.copy(new ByteArrayInputStream(new byte[4]),new ByteArrayOutputStream(),8,100,second),"truncated bytes must not be committed");
        check(second.json().getString("state").equals("downloading"),"never advances to saving on short stream");
        second.fail("下载不完整，未保存文件。");
        check(DownloadTasks.queue(second.id,"重试","歌手")!=null,"failed job can be retried");
        check(DownloadTasks.expectedLength(206,8,"bytes 0-7/8")==8,"full 206 normalized");
        rejects(()->DownloadTasks.expectedLength(206,8,"bytes 4-11/12"),"partial ranges other than full rejected");
        rejects(()->DownloadTasks.copy(new ByteArrayInputStream(new byte[0]),new ByteArrayOutputStream(),-1,100,null),"empty file rejected");
        check(!DownloadTasks.failure(new IOException("无法读取 https://example.invalid/a?token=secret")).contains("secret"),"signed media URL never shown");
        DownloadTasks.forget(first.id);
        check(!DownloadTasks.snapshot().contains("demo-task"),"removed completion no longer listed");
        System.out.println("PASS: real bytes, complete file before success, known destination and safe retry");
    }
}
