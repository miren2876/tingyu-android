package app.tingyu.music;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

public final class LxRuntimeCheck {
    private interface Case {void run()throws Exception;}
    private static void check(boolean valid,String why){if(!valid)throw new AssertionError(why);}
    private static void reject(Case call,String why)throws Exception{
        try{call.run();throw new AssertionError(why);}catch(IOException expected){}
    }
    private static byte[] compressed(byte[] data,boolean raw)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();Deflater compressor=new Deflater(Deflater.DEFAULT_COMPRESSION,raw);
        try(DeflaterOutputStream stream=new DeflaterOutputStream(bytes,compressor)){stream.write(data);}finally{compressor.end();}
        return bytes.toByteArray();
    }
    public static void main(String[] args)throws Exception{
        check(LxRuntime.qualities(Arrays.asList("flac","320k","128k"),"flac",true).equals(Collections.singletonList("flac")),"exact must not race another tier");
        java.util.List<String> exact=LxRuntime.qualities(Arrays.asList("flac","128k"),"flac",true);
        exact.removeIf(q->q.equals("64k"));
        check(exact.equals(Collections.singletonList("flac")),"engine low-tier filtering must accept exact quality lists");
        check(LxRuntime.qualities(Arrays.asList("flac","320k","128k"),"flac",false).equals(Arrays.asList("flac","320k","128k")),"ordinary playback retains fallback order");
        check(LxRuntime.qualities(Collections.emptyList(),"",true).isEmpty(),"missing exact request cannot select a default");
        LxRuntime.qualities(Collections.emptyList(),"",true).removeIf(q->true);
        byte[] text="歌词 · LX\u0000".getBytes(StandardCharsets.UTF_8);
        byte[] wrapped=LxRuntime.zlib("deflate",text);
        check(Arrays.equals(text,LxRuntime.zlib("inflate",wrapped)),"wrapped zlib preserves bytes");
        check(Arrays.equals(text,LxRuntime.zlib("inflate",compressed(text,true))),"existing raw deflate fixture still works");
        check(LxRuntime.zlib("inflate",LxRuntime.zlib("deflate",new byte[0])).length==0,"empty input round trip");
        reject(()->LxRuntime.zlib("inflate",new byte[]{1,2,3}),"invalid data accepted");
        reject(()->LxRuntime.zlib("inflate",Arrays.copyOf(wrapped,wrapped.length-1)),"partial stream accepted");
        reject(()->LxRuntime.zlib("deflate",new byte[LxRuntime.ZLIB_INPUT+1]),"input bound missing");
        byte[] over=compressed(new byte[LxRuntime.ZLIB_OUTPUT+1],false);
        reject(()->LxRuntime.zlib("inflate",over),"inflation bound missing");
        System.out.println("PASS isolated LX quality and compression: exact tier, fallback order, zlib/raw bytes and limits.");
    }
}
