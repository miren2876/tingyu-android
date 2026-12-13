package app.tingyu.music;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Cache accounting and eviction consider committed app-owned files only, never staging or downloads. */
final class CacheFiles {
    private static final Pattern AUDIO=Pattern.compile("[a-z0-9-]{1,48}\\.audio");
    private static final Pattern COVER=Pattern.compile("(?:[0-9a-f]{24}|resolved-[a-z0-9-]{1,48})\\.img");
    private CacheFiles(){}
    static boolean audio(String name){return AUDIO.matcher(name).matches();}
    static boolean cover(String name){return COVER.matcher(name).matches();}
    static File[] entries(File root,Predicate<String> allowed){
        if(!Files.isDirectory(root.toPath(),LinkOption.NOFOLLOW_LINKS))return new File[0];
        File[] rows=root.listFiles(file->allowed.test(file.getName())&&Files.isRegularFile(file.toPath(),LinkOption.NOFOLLOW_LINKS));
        return rows==null?new File[0]:rows;
    }
    static long bytes(File[] rows){long bytes=0;for(File row:rows)bytes+=row.length();return bytes;}
    static final class Removal {
        final List<String> names=new ArrayList<>();
        int failed;
        long bytes;
    }
    static Removal remove(File root,Predicate<String> allowed,long limit){
        File[] rows=entries(root,allowed);long left=bytes(rows);
        Arrays.sort(rows,Comparator.comparingLong(File::lastModified));
        Removal result=new Removal();
        for(File row:rows){
            if(limit>=0&&left<=limit)break;
            long size=row.length();
            try{if(Files.deleteIfExists(row.toPath())){result.names.add(row.getName());result.bytes+=size;left-=size;}}
            catch(java.io.IOException|SecurityException failure){result.failed++;}
        }
        return result;
    }
}
