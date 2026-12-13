package app.tingyu.music;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.util.Arrays;

public final class Release104Check {
    private static void ok(boolean value,String why){if(!value)throw new AssertionError(why);}
    private static void reject(String address,String path)throws Exception{
        try { WebDavBackup.resource(address,path); }
        catch(IOException expected){return;}
        throw new AssertionError("accepted an invalid WebDAV endpoint");
    }
    public static void main(String[] args)throws Exception{
        File images=Files.createTempDirectory("tingyu-source-art-").toFile();
        try{
            byte[] first={(byte)255,(byte)216,3,4,(byte)255,(byte)217},second={(byte)255,(byte)216,5,6,(byte)255,(byte)217};
            ok(ArtworkCache.saveSourceImage(images,"song-1",first),"saved original-song fallback");
            ok(ArtworkCache.saveSourceImage(images,"song-2",second),"saved independent fallback");
            ok(Arrays.equals(first,ArtworkCache.readSourceImage(images,"song-1")),"switching songs keeps the first persisted bytes");
            ok(Arrays.equals(second,ArtworkCache.readSourceImage(images,"song-2")),"second track gets its own image");
            ok(!ArtworkCache.saveSourceImage(images,"../outside",first)&&ArtworkCache.readSourceImage(images,"../outside")==null,"reject traversal");
            ok(!ArtworkCache.saveSourceImage(images,"invalid",new byte[]{1,2,3,4}),"reject non-JPEG bytes");
            ok(ArtworkCache.sourcePath("song-1").equals("cover/song-1/source.jpg"),"local stable route");
        }finally{
            File[] contents=images.listFiles();if(contents!=null)for(File art:contents)Files.deleteIfExists(art.toPath());Files.deleteIfExists(images.toPath());
        }
        URI sub=WebDavBackup.resource("https://example.invalid/webdav","/Tingyu/backup/");
        ok(sub.toString().equals("https://example.invalid/webdav/Tingyu/backup/tingyu-backup-v1.json"),"preserve server base path");
        ok(WebDavBackup.resource("https://example.invalid/dav/old.json","").toString().endsWith("/dav/old.json"),"existing full resource remains compatible");
        ok(WebDavBackup.resource("https://example.invalid/webdav/","/中文 备份/").toASCIIString().contains("%20"),"path encoding");
        reject("https://example.invalid/dav","../outside");reject("https://example.invalid/dav","//other.invalid/folder");reject("https://example.invalid/dav","%2e%2e/");
        reject("https://example.invalid/dav/old.json","/folder/");reject("http://example.invalid/dav","/folder/");reject("https://x:secret@example.invalid/dav","/folder/");
        for(int ms:new int[]{15,60,360,1440})ok(WebDavBackup.validInterval(ms),"allowed interval");
        ok(!WebDavBackup.validInterval(1)&&!WebDavBackup.validInterval(-1),"no unbounded timer interval");
        System.out.println("PASS: source artwork remains keyed by track; safe WebDAV directory and interval compatibility");
    }
}
