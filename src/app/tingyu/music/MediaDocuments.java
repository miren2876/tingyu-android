package app.tingyu.music;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayDeque;
import java.util.Locale;

/** Only reads and writes document trees explicitly selected through Android's picker. */
final class MediaDocuments {
    private final ContentResolver resolver;
    private final SharedPreferences prefs;
    MediaDocuments(Context context) {
        resolver = context.getContentResolver();
        prefs = context.getSharedPreferences("documentFolders", Context.MODE_PRIVATE);
    }

    void selectFolder(Uri uri, int flags, boolean download) throws IOException {
        if (!"content".equals(uri.getScheme()) || !DocumentsContract.isTreeUri(uri)) throw new IOException("请选择系统文件夹。");
        int required = Intent.FLAG_GRANT_READ_URI_PERMISSION | (download ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
        if ((flags & required) != required) throw new IOException(download ? "所选文件夹不可写，请换一个目录。" : "所选歌词文件夹不可读。");
        resolver.takePersistableUriPermission(uri, required);
        String name = nameOf(DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri)));
        String key = download ? "download" : "lyrics";
        if (!prefs.edit().putString(key, uri.toString()).putString(key + "Label", name).commit()) throw new IOException("保存文件夹设置失败。");
    }
    void resetDownloads() throws IOException {
        if (!prefs.edit().remove("download").remove("downloadLabel").commit()) throw new IOException("保存下载目录失败。");
    }
    String downloadLabel() { return prefs.getString("downloadLabel", "应用专用目录"); }
    boolean hasDownloadFolder() { return prefs.contains("download"); }
    boolean hasLyricFolder() { return prefs.contains("lyrics"); }
    Uri saved(String id) {
        String raw = prefs.getString("saved:" + id, null);
        return raw == null ? null : Uri.parse(raw);
    }
    Uri readableDownload(String id){
        Uri doc=saved(id);if(doc==null)return null;
        try(android.content.res.AssetFileDescriptor handle=resolver.openAssetFileDescriptor(doc,"r")){
            return handle!=null&&handle.getLength()!=0?doc:null;
        }catch(IOException|RuntimeException ignored){return null;}
    }
    long[] details(Uri doc){
        long[] result={-1,-1};
        try(Cursor cursor=resolver.query(doc,new String[]{OpenableColumns.SIZE,DocumentsContract.Document.COLUMN_LAST_MODIFIED},null,null,null)){
            if(cursor!=null&&cursor.moveToFirst()){
                int size=cursor.getColumnIndex(OpenableColumns.SIZE),modified=cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                if(size>=0&&!cursor.isNull(size))result[0]=cursor.getLong(size);
                if(modified>=0&&!cursor.isNull(modified))result[1]=cursor.getLong(modified);
            }
        }catch(RuntimeException ignored){}
        return result;
    }
    boolean isOriginalDownloadTarget(Library.Track track,Uri doc){
        if(!track.kind.matches("file|media"))return false;
        Uri original=Uri.parse(track.source);if(doc.equals(original))return true;
        if(!java.util.Objects.equals(doc.getAuthority(),original.getAuthority()))return false;
        try{return DocumentsContract.getDocumentId(doc).equals(DocumentsContract.getDocumentId(original));}
        catch(IllegalArgumentException notDocument){return false;}
    }
    String savedLabel(String id,Uri doc){
        String recorded=prefs.getString("savedLabel:"+id,"");
        return recorded.isEmpty()?"所选文件夹 / "+nameOf(doc):recorded;
    }
    private String nameOf(Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst() && cursor.getString(0) != null) return cursor.getString(0);
        } catch (RuntimeException ignored) {}
        return "已选文件夹";
    }
    String sourceName(Library.Track track) {
        if ("file".equals(track.kind) || "media".equals(track.kind)) return nameOf(Uri.parse(track.source));
        return Uri.parse(track.source).getLastPathSegment();
    }
    void saveDownload(Library.Track track, File contents, String mime) throws IOException {
        Uri tree = Uri.parse(prefs.getString("download", ""));
        Uri folder = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        String type = mime == null ? "" : mime.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        String source = sourceName(track);
        String ext = source == null ? "" : source.substring(source.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!ext.matches("mp3|m4a|aac|flac|wav|ogg|opus|amr|wma|aiff|mp4")) ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(type);
        if (ext == null || !ext.matches("[a-z0-9]{1,8}")) ext = "audio";
        if (!type.startsWith("audio/")) {
            String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            type = guessed != null && guessed.startsWith("audio/") ? guessed : "application/octet-stream";
        }
        String title = track.title.replaceAll("[\\p{Cc}\\\\/:*?\"<>|]+", " ").trim();
        if (title.isEmpty()) title = "听屿音频";
        Uri doc = DocumentsContract.createDocument(resolver, folder, type, title.substring(0, Math.min(100, title.length())) + "." + ext);
        if (doc == null) throw new IOException("无法写入所选下载目录，请重新选择文件夹。");
        if (isOriginalDownloadTarget(track,doc)) throw new IOException("下载目标指向原音频，未修改文件。");
        boolean indexed = false;
        try {
            try (InputStream in = new FileInputStream(contents); OutputStream out = resolver.openOutputStream(doc, "w")) {
                if (out == null) throw new IOException("无法写入所选下载目录。");
                byte[] buffer = new byte[32768]; int n;
                while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            }
            if (!prefs.edit().putString("saved:" + track.id, doc.toString()).putString("savedLabel:"+track.id,nameOf(folder)+" / "+nameOf(doc)).commit()) throw new IOException("保存下载记录失败。");
            indexed = true;
        } finally {
            if (!indexed) try { DocumentsContract.deleteDocument(resolver, doc); } catch (RuntimeException | FileNotFoundException ignored) {}
        }
    }
    boolean deleteDownload(String id) throws IOException {
        Uri doc = saved(id);
        if (doc == null) return false;
        try {
            if (!DocumentsContract.deleteDocument(resolver, doc)) throw new IOException("无法删除所选目录里的听屿副本。");
        } catch (FileNotFoundException ignored) { /* The user already removed the generated copy. */ }
        if (!prefs.edit().remove("saved:" + id).remove("savedLabel:"+id).commit()) throw new IOException("无法更新下载记录。");
        return true;
    }

    java.util.List<Uri> audioFolder(Uri tree,int flags,int limit)throws IOException{
        if(tree==null||!"content".equals(tree.getScheme())||!DocumentsContract.isTreeUri(tree)||(flags&Intent.FLAG_GRANT_READ_URI_PERMISSION)==0)throw new IOException("请选择可读取的音乐文件夹。");
        resolver.takePersistableUriPermission(tree,Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ArrayDeque<String> folders=new ArrayDeque<>();folders.add(DocumentsContract.getTreeDocumentId(tree));
        java.util.List<Uri> rows=new java.util.ArrayList<>();java.util.Set<String> seen=new java.util.HashSet<>();int examined=0;
        String[] columns={Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE};
        while(!folders.isEmpty()&&seen.size()<256&&examined<10000&&rows.size()<limit){
            String id=folders.removeFirst();if(!seen.add(id))continue;
            Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,id);
            try(Cursor cursor=resolver.query(children,columns,null,null,null)){
                while(cursor!=null&&cursor.moveToNext()&&rows.size()<limit&&examined++<10000){
                    String child=cursor.getString(0),name=cursor.getString(1),type=cursor.getString(2);if(child==null)continue;
                    if(Document.MIME_TYPE_DIR.equals(type)){if(folders.size()<256)folders.addLast(child);}
                    else if(type!=null&&type.startsWith("audio/")||name!=null&&name.toLowerCase(Locale.ROOT).matches(".*\\.(mp3|m4a|aac|flac|wav|ogg|opus|amr|mp4|wma|aiff)$"))rows.add(DocumentsContract.buildDocumentUriUsingTree(tree,child));
                }
            }
        }
        return rows;
    }
    String matchSidecar(Library.Track track) throws IOException {
        String name=sourceName(track);if(name==null)return "";String stem=name.replaceFirst("\\.[^.]+$","");Uri source=Uri.parse(track.source);
        if("file".equals(source.getScheme())){File audio=new File(source.getPath()),side=new File(audio.getParentFile(),stem+".lrc");if(side.isFile())try(InputStream in=new FileInputStream(side)){return LyricsLookup.decode(LyricsLookup.readBounded(in,512*1024));}}
        try{Uri files=MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL);String[] columns={MediaStore.Files.FileColumns._ID};try(Cursor cursor=resolver.query(files,columns,MediaStore.Files.FileColumns.DISPLAY_NAME+"=?",new String[]{stem+".lrc"},null)){while(cursor!=null&&cursor.moveToNext()){Uri doc=android.content.ContentUris.withAppendedId(files,cursor.getLong(0));try(InputStream in=resolver.openInputStream(doc)){if(in!=null)return LyricsLookup.decode(LyricsLookup.readBounded(in,512*1024));}}}}catch(Exception ignored){}
        return "";
    }
    String matchLocal(Library.Track track) throws IOException {
        String raw = prefs.getString("lyrics", null);
        if (raw == null) throw new IOException("还没有选择歌词文件夹。");
        Uri tree = Uri.parse(raw), chosen = null;
        ArrayDeque<String> folders = new ArrayDeque<>();
        folders.add(DocumentsContract.getTreeDocumentId(tree));
        int best = 0, ties = 0, seen = 0, opened = 0;
        String basename = sourceName(track);
        if (basename != null) basename = basename.replaceFirst("\\.[^.]+$", "");
        String[] columns = {Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE};
        while (!folders.isEmpty() && seen < 2000 && opened++ < 64) {
            Uri childList = DocumentsContract.buildChildDocumentsUriUsingTree(tree, folders.removeFirst());
            try (Cursor cursor = resolver.query(childList, columns, null, null, null)) {
                if (cursor == null) throw new IOException("无法读取歌词文件夹，请重新选择。");
                while (seen < 2000 && cursor.moveToNext()) {
                    seen++;
                    String id = cursor.getString(0), name = cursor.getString(1), type = cursor.getString(2);
                    if (id == null) continue;
                    if (Document.MIME_TYPE_DIR.equals(type)) { folders.addLast(id); continue; }
                    int score = LyricsLookup.localScore(name, basename, track.title, track.artist);
                    if (score > best) {
                        best = score; ties = 1; chosen = DocumentsContract.buildDocumentUriUsingTree(tree, id);
                    } else if (score > 0 && score == best) ties++;
                }
            }
        }
        if (chosen == null) throw new IOException("没有找到同名 LRC。请检查歌词文件名，或手动导入。");
        if (ties > 1) throw new IOException("有多份同名 LRC，请手动选择正确版本。");
        try (InputStream in = resolver.openInputStream(chosen)) { return LyricsLookup.decode(LyricsLookup.readBounded(in, 512 * 1024)); }
    }
}
