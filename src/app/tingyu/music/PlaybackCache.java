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

    private PlaybackCache(Context context) { this.context = context.getApplicationContext(); }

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

    File file(String id) { return new File(dir(), id + ".audio"); }

    boolean has(String id) {
        File saved = file(id);
        return saved.isFile() && saved.length() > 1024;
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
    void remove(String id) { if (id != null) file(id).delete(); }

    void clear() {
        File[] files = dir().listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    /** 边播边存：先写临时文件，完成后再改名，避免半截文件被当成可用缓存。 */
    void save(String id, String url, String headersJson) {
        if (id == null || id.isEmpty() || url == null || !url.startsWith("http")) return;
        if (has(id) || !RUNNING.add(id)) return;
        IO.execute(() -> {
            File tmp = new File(dir(), id + ".part");
            try {
                if (!dir().isDirectory()) dir().mkdirs();
                HttpURLConnection conn = (HttpURLConnection) new java.net.URI(url).toURL().openConnection();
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
                try (InputStream in = conn.getInputStream(); FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buffer = new byte[64 * 1024];
                    long total = 0;
                    int read;
                    while ((read = in.read(buffer)) > 0) {
                        out.write(buffer, 0, read);
                        total += read;
                        if (total > 200L * 1024 * 1024) break;
                    }
                }
                if (tmp.length() > 1024 && decryptIfNeeded(tmp, url) && tmp.renameTo(file(id))) trim();
                else tmp.delete();
            } catch (Exception e) {
                tmp.delete();
            } finally {
                RUNNING.remove(id);
            }
        });
    }

    /** 加密流（.mflac/.mgg 等）下载完就地解密；没有 ekey 就放弃，别留下不能播的文件。 */
    private boolean decryptIfNeeded(File tmp, String url) {
        try {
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
