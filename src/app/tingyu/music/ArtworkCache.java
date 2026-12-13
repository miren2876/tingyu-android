package app.tingyu.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.webkit.WebResourceResponse;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collections;

final class ArtworkCache {
    private static final byte[] NONE = new byte[0];
    private final Context context;
    private final android.util.LruCache<String,byte[]> cache = new android.util.LruCache<String,byte[]>(8*1024*1024) {
        @Override protected int sizeOf(String key,byte[] data) { return Math.max(1024,data.length); }
    };
    private static ArtworkCache shared;
    /** 失败结果的冷却时间：冷启动那批请求失败过不能永久当作没有封面。 */
    private static final java.util.Map<String,Long> EMPTY_AT=new java.util.concurrent.ConcurrentHashMap<>();
    private static final long EMPTY_TTL_MS=20_000L;
    /** 一屏几百张封面同时打平台接口会被限流，这里限制同时进行的数量。 */
    private static final java.util.concurrent.Semaphore GATE=new java.util.concurrent.Semaphore(6);
    private ArtworkCache(Context context) { this.context=context.getApplicationContext(); }
    static synchronized ArtworkCache get(Context context){if(shared==null)shared=new ArtworkCache(context);return shared;}
    private static Bitmap bitmap(byte[] bytes){return bytes==null||bytes.length==0?null:BitmapFactory.decodeByteArray(bytes,0,bytes.length);}
    Bitmap thumbnail(Library.Track track){
        if(track==null)return null;
        Bitmap remembered=bitmap(readSourceImage(coverDir(),track.id));
        return remembered!=null?remembered:bitmap(load(track));
    }
    Bitmap rememberSourceCover(Library.Track original,Library.Track candidate){
        Bitmap existing=thumbnail(original);
        if(existing!=null){existing.recycle();return null;}
        byte[] jpeg=load(candidate);Bitmap answer=bitmap(jpeg);
        if(answer==null)return null;
        if(!saveSourceImage(coverDir(),original.id,jpeg)){answer.recycle();return null;}
        return answer;
    }
    static String sourcePath(String id){return id!=null&&id.matches("[a-z0-9-]{1,48}")?"cover/"+id+"/source.jpg":"";}
    private static java.io.File sourceFile(java.io.File dir,String id){return sourcePath(id).isEmpty()?null:new java.io.File(dir,"resolved-"+id+".img");}
    private static boolean usableSource(java.io.File file){return file!=null&&file.isFile()&&file.length()>2&&file.length()<=3*1024*1024;}
    static byte[] readSourceImage(java.io.File dir,String id){
        java.io.File file=sourceFile(dir,id);if(!usableSource(file))return null;
        try{return java.nio.file.Files.readAllBytes(file.toPath());}catch(IOException ignored){return null;}
    }
    static boolean saveSourceImage(java.io.File dir,String id,byte[] jpeg){
        java.io.File file=sourceFile(dir,id);if(file==null||jpeg==null||jpeg.length<4||jpeg.length>3*1024*1024||(jpeg[0]&255)!=255||(jpeg[1]&255)!=216)return false;
        java.nio.file.Path temp=null;
        try{
            java.nio.file.Files.createDirectories(dir.toPath());temp=java.nio.file.Files.createTempFile(dir.toPath(),"resolved-", ".tmp");
            java.nio.file.Files.write(temp,jpeg);
            java.nio.file.Files.move(temp,file.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING,java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            return true;
        }catch(IOException|RuntimeException ignored){return false;}
        finally{if(temp!=null)try{java.nio.file.Files.deleteIfExists(temp);}catch(IOException ignored){}}
    }
    String storedSourcePath(String id){return usableSource(sourceFile(coverDir(),id))?sourcePath(id):"";}
    String sourceIds(){
        org.json.JSONArray out=new org.json.JSONArray();java.io.File[] files=coverDir().listFiles();
        if(files!=null)for(java.io.File file:files){
            String name=file.getName();if(!name.startsWith("resolved-")||!name.endsWith(".img")||!usableSource(file))continue;
            String id=name.substring(9,name.length()-4);if(!sourcePath(id).isEmpty())out.put(id);
        }
        return out.toString();
    }
    WebResourceResponse responseSource(String id)throws IOException{return render(readSourceImage(coverDir(),id));}
    /** 封面按「曲目 + 封面地址」落盘，进程重启后第一帧就能显示，不必先看到占位图。 */
    private static final java.util.concurrent.Executor DISK=java.util.concurrent.Executors.newSingleThreadExecutor();
    private java.io.File coverDir(){return new java.io.File(context.getFilesDir(),"covers");}
    private java.io.File diskForKey(String key){
        try{
            java.security.MessageDigest md=java.security.MessageDigest.getInstance("SHA-256");
            byte[] digest=md.digest(key.getBytes("UTF-8"));
            StringBuilder name=new StringBuilder();
            for(int i=0;i<12;i++)name.append(String.format(java.util.Locale.ROOT,"%02x",digest[i]&255));
            return new java.io.File(coverDir(),name+".img");
        }catch(Exception e){return null;}
    }
    /** 只按曲目 id 建键：封面地址不持久化，冷启动时为空，用「id+地址」在第二次启动必然对不上。 */
    private java.io.File diskFor(Library.Track t){ return diskForKey("t:"+t.id); }
    long diskBytes(){return CacheFiles.bytes(CacheFiles.entries(coverDir(),CacheFiles::cover));}
    CacheFiles.Removal clearDisk(){
        CacheFiles.Removal report=CacheFiles.remove(coverDir(),CacheFiles::cover,-1);cache.evictAll();return report;
    }
    private byte[] load(Library.Track track) {
        byte[] cover = null;
        if (track != null) {
            String key = track.id + ':' + track.artwork.hashCode();
            cover = cache.get(key);
            if (cover != null && cover.length == 0) {
                Long failedAt = EMPTY_AT.get(key);
                if (failedAt != null && System.currentTimeMillis() - failedAt < EMPTY_TTL_MS) return cover;
                cache.remove(key); EMPTY_AT.remove(key); cover = null;
            }
            if (cover == null) {
                java.io.File saved = diskFor(track);
                if (saved != null && saved.isFile() && saved.length() > 0) {
                    try { cover = java.nio.file.Files.readAllBytes(saved.toPath()); cache.put(key, cover); }
                    catch (Exception ignored) { cover = null; }
                }
                if (cover == null) {
                    try {
                        boolean entered = false;
                        try { entered = GATE.tryAcquire(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
                        try { cover = fromTrack(track); } finally { if (entered) GATE.release(); }
                        if (cover == null) { cache.put(key, NONE); EMPTY_AT.put(key, System.currentTimeMillis()); }
                        else { cache.put(key, cover); EMPTY_AT.remove(key); }
                        if (cover != null && cover.length > 0 && saved != null) {
                            final byte[] data = cover;
                            final java.io.File target = saved;
                            DISK.execute(() -> {
                                try {
                                    java.io.File dir = target.getParentFile();
                                    if (dir != null && !dir.isDirectory()) dir.mkdirs();
                                    java.nio.file.Files.write(target.toPath(), data);
                                } catch (Exception ignored) {}
                            });
                        }
                    } catch (Exception ignored) { cover = null; }
                }
            }
        }
        return cover;
    }
    WebResourceResponse response(Library.Track track)throws IOException{
        byte[] cover=load(track);
        if (cover == null || cover.length == 0) throw new IOException("No song artwork");
        return new WebResourceResponse("image/jpeg",null,200,"OK",Collections.singletonMap("Cache-Control","private, max-age=600"),new ByteArrayInputStream(cover));
    }
    private byte[] fromTrack(Library.Track t) throws Exception {
        byte[] raw=null;
        String url=t.artwork;
        if(url.isEmpty()&&t.kind.equals("audius"))url=AudiusCatalog.findArtwork(t.source);
        if(url.isEmpty()&&t.kind.equals("netease"))url=PlatformCatalog.findArtwork(t.source);
        if (!url.isEmpty()) raw=PublicHttps.get(url,t.kind.equals("script")?Collections.singleton(PublicHttps.parse(url,null).getHost().toLowerCase(java.util.Locale.ROOT)):null,3*1024*1024,"image/*").bytes;
        else if (t.kind.equals("file") || t.kind.equals("media")) {
            MediaMetadataRetriever retriever=new MediaMetadataRetriever();
            try { retriever.setDataSource(context,Uri.parse(t.source)); raw=retriever.getEmbeddedPicture(); }
            catch(RuntimeException ignored){}
            finally { try { retriever.release(); } catch (IOException | RuntimeException ignored) {} }
        }
        if((raw==null||raw.length==0)&&(t.kind.equals("file")||t.kind.equals("media"))&&android.os.Build.VERSION.SDK_INT>=29){
            try{
                Uri item=Uri.parse(t.source);
                Bitmap embedded=null;
                try{embedded=context.getContentResolver().loadThumbnail(item,new android.util.Size(512,512),null);}catch(IOException|RuntimeException ignored){}
                if(embedded==null&&"media".equals(item.getAuthority()))try(android.database.Cursor cur=context.getContentResolver().query(item,new String[]{"album_id"},null,null,null)){
                    if(cur!=null&&cur.moveToFirst()&&cur.getLong(0)>0){
                        Uri album=android.content.ContentUris.withAppendedId(android.provider.MediaStore.Audio.Albums.getContentUri(android.provider.MediaStore.getVolumeName(item)),cur.getLong(0));
                        embedded=context.getContentResolver().loadThumbnail(album,new android.util.Size(512,512),null);
                    }
                }
                if(embedded!=null)try(ByteArrayOutputStream out=new ByteArrayOutputStream()){return embedded.compress(Bitmap.CompressFormat.JPEG,87,out)?out.toByteArray():null;}finally{embedded.recycle();}
            }catch(IOException|RuntimeException ignored){}
        }
        return normalize(raw);
    }
    /** 远程封面直取：平台歌单这类没有曲目对象的图片走这里。 */
    WebResourceResponse responseUrl(String url)throws IOException{
        if(url==null||url.isEmpty())return render(null);
        String key="u:"+url;
        byte[] bytes=cache.get(key);
        if(bytes!=null&&bytes.length==0){
            Long failedAt=EMPTY_AT.get(key);
            if(failedAt!=null&&System.currentTimeMillis()-failedAt<EMPTY_TTL_MS)return render(bytes);
            cache.remove(key);EMPTY_AT.remove(key);bytes=null;
        }
        java.io.File saved=diskForKey(key);
        if(bytes==null&&saved!=null&&saved.isFile()&&saved.length()>0){
            try{bytes=java.nio.file.Files.readAllBytes(saved.toPath());cache.put(key,bytes);}catch(Exception ignored){bytes=null;}
        }
        if(bytes==null){
            for(int attempt=0;attempt<2&&(bytes==null||bytes.length==0);attempt++){
                try{bytes=normalize(PublicHttps.get(url,null,3*1024*1024,"image/*").bytes);}
                catch(Exception ignored){bytes=null;}
            }
            if(bytes==null||bytes.length==0){cache.put(key,NONE);EMPTY_AT.put(key,System.currentTimeMillis());}
            else{
                cache.put(key,bytes);EMPTY_AT.remove(key);
                if(saved!=null){
                    final byte[] data=bytes;final java.io.File target=saved;
                    DISK.execute(()->{try{java.io.File dir=target.getParentFile();if(dir!=null&&!dir.isDirectory())dir.mkdirs();java.nio.file.Files.write(target.toPath(),data);}catch(Exception ignored){}});
                }
            }
        }
        return render(bytes);
    }
    /** 冷启动时曲目对象可能还没建出来，但磁盘里可能已经有这张封面：按 id 直接供图。 */
    WebResourceResponse responseById(String id)throws IOException{
        if(id==null||id.isEmpty())return render(null);
        String key="t:"+id;
        byte[] bytes=cache.get(key);
        if(bytes==null||bytes.length==0){
            java.io.File file=diskForKey(key);
            if(file!=null&&file.isFile()&&file.length()>0){
                try{bytes=java.nio.file.Files.readAllBytes(file.toPath());cache.put(key,bytes);}catch(Exception ignored){bytes=null;}
            }
        }
        return render(bytes);
    }
    private WebResourceResponse render(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length==0)throw new IOException("No artwork image");
        return new WebResourceResponse("image/jpeg",null,200,"OK",Collections.singletonMap("Cache-Control","private, max-age=600"),new ByteArrayInputStream(bytes));
    }
    private static byte[] normalize(byte[] raw)throws IOException{
        if (raw==null || raw.length==0 || raw.length>3*1024*1024) return null;
        BitmapFactory.Options info=new BitmapFactory.Options(); info.inJustDecodeBounds=true;
        BitmapFactory.decodeByteArray(raw,0,raw.length,info);
        if (info.outWidth<1 || info.outHeight<1 || info.outWidth>8192 || info.outHeight>8192 || info.outMimeType==null || !info.outMimeType.matches("image/(jpeg|png|webp)")) return null;
        info.inJustDecodeBounds=false; info.inSampleSize=1;
        while (Math.max(info.outWidth,info.outHeight)/info.inSampleSize>512) info.inSampleSize*=2;
        Bitmap bitmap=BitmapFactory.decodeByteArray(raw,0,raw.length,info);
        if (bitmap==null) return null;
        try (ByteArrayOutputStream out=new ByteArrayOutputStream()) { return bitmap.compress(Bitmap.CompressFormat.JPEG,87,out)?out.toByteArray():null; }
        finally { bitmap.recycle(); }
    }
}
