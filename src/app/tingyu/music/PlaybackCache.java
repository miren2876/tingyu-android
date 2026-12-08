package app.tingyu.music;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.util.Arrays;
import java.util.Comparator;

/** 播放过的音频在本地留一份；下次同一首直接用文件，不再走网络。 */
final class PlaybackCache {
    /** 上限存在设置里（MB），0 表示不限制。 */
    private static final int DEFAULT_LIMIT_MB = 800;
    private static final java.util.concurrent.Executor IO = java.util.concurrent.Executors.newSingleThreadExecutor();
    private static final java.util.Set<String> RUNNING = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static PlaybackCache shared;
    private final Context context;
    private final android.content.SharedPreferences qualityIndex;

    private PlaybackCache(Context context) {
        this.context = context.getApplicationContext();
        qualityIndex=this.context.getSharedPreferences("audio_cache_quality",Context.MODE_PRIVATE);
    }

    static synchronized PlaybackCache get(Context context) {
        if (shared == null) shared = new PlaybackCache(context);
        return shared;
    }

    int limitMb() {
        return context.getSharedPreferences("playback", Context.MODE_PRIVATE).getInt("cache-limit", DEFAULT_LIMIT_MB);
    }
    void setLimitMb(int mb) {
        context.getSharedPreferences("playback", Context.MODE_PRIVATE).edit().putInt("cache-limit", Math.max(0, mb)).apply();
        trim();
    }
    private File dir() { return new File(context.getFilesDir(), "cache-audio"); }

    private File file(String id) { return new File(dir(), id + ".audio"); }

    File ready(String id) {
        if (id == null || !id.matches("[a-z0-9-]{1,48}")) return null;
        File saved = file(id);
        return saved.isFile() && saved.length() > 1024 ? saved : null;
    }

    static final class Entry {
        final File file;
        final StreamQuality tier;
        final String platform;
        Entry(File file,StreamQuality tier,String platform){this.file=file;this.tier=tier;this.platform=platform;}
        boolean matches(StreamQuality quality,String source){return tier==quality&&platform.equals(source);}
    }
    synchronized Entry entry(String id){
        File file=ready(id);if(file==null)return null;
        String[] spec=qualityIndex.getString(id,"").split("/",4);
        if(spec.length==4&&spec[2].equals(String.valueOf(file.length()))&&spec[3].equals(String.valueOf(file.lastModified())))
            return new Entry(file,StreamQuality.fromKey(spec[0]),spec[1]);
        return new Entry(file,StreamQuality.UNKNOWN,"");
    }

    interface LocalInput { void bind(java.io.FileDescriptor file) throws java.io.IOException; }

    // Pass a readable descriptor through Binder; the file lives in the app's private directory.
    static void bind(File saved, LocalInput input) throws java.io.IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(saved)) { input.bind(in.getFD()); }
    }

    long bytes() {
        long total = 0;
        File[] files = dir().listFiles();
        if (files != null) for (File file : files) total += file.length();
        return total;
    }

    int count() {
        File[] files = dir().listFiles();
        return files == null ? 0 : files.length;
    }

    /** 缓存文件坏了或地址失效时删掉它，让下次重新联网取。 */
    synchronized void remove(String id) {
        if(id!=null&&id.matches("[a-z0-9-]{1,48}")&&file(id).delete())qualityIndex.edit().remove(id).apply();
    }

    synchronized void clear() {
        File[] files = dir().listFiles();
        if (files != null) for (File file : files) file.delete();
        qualityIndex.edit().clear().apply();
    }

    /** 边播边存：先写临时文件，完成后再改名，避免半截文件被当成可用缓存。 */
    void save(String id,String url,String headersJson,StreamQuality tier,String platform) {
        if (id == null || !id.matches("[a-z0-9-]{1,48}") || url == null || !url.startsWith("http")) return;
        Entry existing=entry(id);
        if(existing!=null&&existing.matches(tier,platform)||!RUNNING.add(id))return;
        IO.execute(() -> {
            File tmp = new File(dir(), id + ".part");
            HttpURLConnection conn = null;
            try {
                if (!dir().isDirectory()) dir().mkdirs();
                conn = (HttpURLConnection) new java.net.URI(url).toURL().openConnection();
                if (headersJson != null && !headersJson.isEmpty()) {
                    try {
                        org.json.JSONObject sent = new org.json.JSONObject(headersJson);
                        for (java.util.Iterator<String> keys = sent.keys(); keys.hasNext(); ) {
                            String name = keys.next();
                            conn.setRequestProperty(name, sent.optString(name, ""));
                        }
                    } catch (Exception ignored) {}
                }
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(60000);
                conn.setRequestProperty("Accept-Encoding", "identity");
                if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) return;
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    copyComplete(in,out,conn.getContentLengthLong(),200L*1024*1024);
                }
                if(tmp.length()>1024&&decryptIfNeeded(tmp,url)){
                    synchronized(this){
                        File dest=file(id);
                        if(!tmp.renameTo(dest))return;
                        qualityIndex.edit().putString(id,tier.key+"/"+platform+"/"+dest.length()+"/"+dest.lastModified()).apply();
                    }
                    trim();
                }
            } catch (Exception e) {
                Diagnostics.log("play", "未保存播放缓存："+e.getClass().getSimpleName());
            } finally {
                if(conn!=null)conn.disconnect();
                tmp.delete();
                RUNNING.remove(id);
            }
        });
    }

    static void copyComplete(InputStream in,java.io.OutputStream out,long expected,long limit)throws java.io.IOException {
        if(expected>limit)throw new java.io.IOException("Audio exceeds cache file limit");
        byte[] buffer=new byte[64*1024];
        long total=0;
        for(int read;(read=in.read(buffer))!=-1;){
            total+=read;
            if(total>limit)throw new java.io.IOException("Audio exceeds cache file limit");
            out.write(buffer,0,read);
        }
        if(expected>=0&&total!=expected)throw new java.io.EOFException("Incomplete audio download");
    }

    /** 加密流（.mflac/.mgg 等）下载完就地解密；没有 ekey 就放弃，别留下不能播的文件。 */
    private boolean decryptIfNeeded(File tmp, String url) {
        try {
            byte[] qsKey=QishuiPlayback.keyFor(url);
            if(qsKey!=null){
                if(tmp.length()>120L*1024*1024)throw new java.io.IOException("汽水音频超过 120MB。");
                byte[] plain=QishuiAudio.decrypt(java.nio.file.Files.readAllBytes(tmp.toPath()),qsKey);
                java.nio.file.Files.write(tmp.toPath(),plain);return true;
            }
            byte[] head = new byte[8];
            try (java.io.FileInputStream in = new java.io.FileInputStream(tmp)) {
                if (in.read(head) < 4) return true;
            }
            String fmt = Qmc2.detectFormat(head);
            boolean looksPlain = !"bin".equals(fmt);
            if (looksPlain && !Qmc2.isMusicExHead(head)) return true;
            String ekey = Qmc2.ekeyFor(url);
            if (ekey == null) {
                Diagnostics.log("qmc", "加密流没有 ekey，放弃缓存 " + Diagnostics.safeUrl(url));
                tmp.delete();
                return false;
            }
            if (tmp.length() > 120L * 1024 * 1024) {
                Diagnostics.log("qmc", "文件过大，跳过解密 " + tmp.length() + "B");
                tmp.delete();
                return false;
            }
            byte[] all = java.nio.file.Files.readAllBytes(tmp.toPath());
            byte[] audio = Qmc2.audioOnly(all);
            byte[] plain = Qmc2.decrypt(audio, ekey);
            String outFmt = Qmc2.detectFormat(plain);
            if ("bin".equals(outFmt)) {
                Diagnostics.log("qmc", "解密后仍不是音频，丢弃（ekey 可能不对）");
                tmp.delete();
                return false;
            }
            java.nio.file.Files.write(tmp.toPath(), plain);
            Diagnostics.log("qmc", "解密成功 " + outFmt + " " + plain.length + "B");
            return true;
        } catch (Exception e) {
            Diagnostics.log("qmc", "解密失败: " + PublicHttps.message(e, ""));
            tmp.delete();
            return false;
        }
    }

    private void trim() {
        int mb = limitMb();
        if (mb <= 0) return;
        long limit = (long) mb * 1024 * 1024;
        long total = bytes();
        if (total <= limit) return;
        File[] files = dir().listFiles();
        if (files == null) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File file : files) {
            if (total <= limit) break;
            long size = file.length();
            if (file.delete()) total -= size;
        }
    }
}
