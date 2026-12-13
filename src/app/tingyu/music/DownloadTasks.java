package app.tingyu.music;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.LinkedHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Current process tasks. Playback cache does not enter this queue. */
final class DownloadTasks {
    private static final int LIMIT=400;
    private static final LinkedHashMap<String,Task> tasks=new LinkedHashMap<>();
    private static final Pattern RANGE=Pattern.compile("bytes 0-([0-9]{1,18})/([0-9]{1,18})");
    private DownloadTasks(){}

    static final class Task {
        final String id,title,artist;
        private String state="queued",note="",location="";
        private long bytes,total=-1;
        Task(String id,String title,String artist){this.id=id;this.title=title;this.artist=artist;}
        synchronized boolean pending(){return state.equals("queued")||state.equals("downloading")||state.equals("saving");}
        synchronized void start(){state="downloading";note="正在获取下载音源…";}
        synchronized void progress(long copied,long expected){bytes=copied;total=expected;note="";}
        synchronized void saving(){state="saving";note="正在校验并写入保存目录…";}
        synchronized void finish(String destination){state="completed";note="";location=destination;}
        synchronized void fail(String message){state="failed";note=message;}
        synchronized JSONObject json()throws JSONException{
            return new JSONObject().put("id",id).put("title",title).put("artist",artist).put("state",state)
                .put("note",note).put("location",location).put("bytes",bytes).put("total",total);
        }
    }
    static synchronized Task queue(String id,String title,String artist){
        Task old=tasks.get(id);if(old!=null&&old.pending())return null;
        tasks.remove(id);
        if(tasks.size()>=LIMIT){
            for(java.util.Iterator<Task> it=tasks.values().iterator();it.hasNext();)if(!it.next().pending()){it.remove();break;}
        }
        if(tasks.size()>=LIMIT)return null;
        Task task=new Task(id,title,artist);tasks.put(id,task);return task;
    }
    static synchronized boolean pending(){for(Task task:tasks.values())if(task.pending())return true;return false;}
    static synchronized boolean pending(String id){Task task=tasks.get(id);return task!=null&&task.pending();}
    static synchronized void forget(String id){Task task=tasks.get(id);if(task!=null&&!task.pending())tasks.remove(id);}
    static synchronized void clearHistory(){tasks.values().removeIf(task->!task.pending());}
    static synchronized String snapshot(){
        JSONArray result=new JSONArray();
        try{for(Task task:tasks.values())result.put(task.json());}catch(JSONException ignored){}
        return result.toString();
    }
    static long expectedLength(int status,long length,String contentRange)throws IOException{
        if(status==200)return length;
        if(status==206){
            Matcher range=RANGE.matcher(contentRange==null?"":contentRange);
            if(range.matches()){
                long end=Long.parseLong(range.group(1)),total=Long.parseLong(range.group(2));
                if(end+1==total&&(length<0||length==total))return total;
            }
            throw new IOException("音源只返回部分文件，未保存下载。");
        }
        throw new IOException("音源返回 HTTP "+status+"。");
    }
    static void copy(InputStream in,OutputStream out,long expected,long limit,Task task)throws IOException{
        if(in==null)throw new IOException("无法打开音频文件。");
        if(expected>limit)throw new IOException("音频文件超过 96 MB。");
        if(task!=null)task.progress(0,expected);
        byte[] buffer=new byte[32768];long size=0;
        for(int n;(n=in.read(buffer))!=-1;){
            if((size+=n)>limit)throw new IOException("音频文件超过 96 MB。");
            out.write(buffer,0,n);
            if(task!=null)task.progress(size,expected);
        }
        if(size==0)throw new IOException("音频文件为空。");
        if(expected>=0&&size!=expected)throw new IOException("下载不完整，未保存文件。");
        if(task!=null)task.saving();
    }
    static String failure(Exception error){
        if(error instanceof java.net.SocketTimeoutException)return "连接超时，下载未完成。";
        if(error instanceof java.net.UnknownHostException)return "无法解析音源地址，请检查网络。";
        if(error instanceof SecurityException)return "无法读取音频或写入所选文件夹。";
        String text=error.getMessage();
        return text!=null&&text.length()<=100&&text.matches("[\\p{IsHan}A-Za-z0-9 ，。；（）。·！-]+")&&text.matches(".*[\\p{IsHan}].*")
            ?text:"无法完成下载，请检查音源、网络和保存目录后重试。";
    }
}
