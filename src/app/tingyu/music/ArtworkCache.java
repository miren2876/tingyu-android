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
    private ArtworkCache(Context context) { this.context=context.getApplicationContext(); }
    static synchronized ArtworkCache get(Context context){if(shared==null)shared=new ArtworkCache(context);return shared;}
    Bitmap thumbnail(Library.Track track){byte[] bytes=load(track);return bytes==null||bytes.length==0?null:BitmapFactory.decodeByteArray(bytes,0,bytes.length);}
    private byte[] load(Library.Track track) {
        byte[] cover = null;
        if (track != null) {
            String key = track.id + ':' + track.artwork.hashCode();
            cover = cache.get(key);
            if (cover == null) {
                try {
                    cover = fromTrack(track);
                    cache.put(key,cover==null?NONE:cover);
                } catch (Exception ignored) { cover = null; }
            }
        }
        return cover;
    }
    WebResourceResponse response(Library.Track track)throws IOException{
        byte[] cover=load(track);
        if (cover == null || cover.length == 0) return new WebResourceResponse("image/jpeg",null,200,"OK",Collections.singletonMap("Cache-Control","no-store"),context.getAssets().open("web/assets/ai-photo-scenery-01.jpg"));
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
        if(bytes==null){
            // 冷启动并发抓图时第一批常常超时；重试一次再判定失败，否则前几张会一直是占位图。
            for(int attempt=0;attempt<2&&(bytes==null||bytes.length==0);attempt++){
                try{bytes=normalize(PublicHttps.get(url,null,3*1024*1024,"image/*").bytes);}
                catch(Exception ignored){bytes=null;}
            }
            cache.put(key,bytes==null?NONE:bytes);
        }
        return render(bytes);
    }
    private WebResourceResponse render(byte[] bytes)throws IOException{
        if(bytes==null||bytes.length==0)return new WebResourceResponse("image/jpeg",null,200,"OK",Collections.singletonMap("Cache-Control","no-store"),context.getAssets().open("web/assets/ai-photo-scenery-01.jpg"));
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
