package app.tingyu.music;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.zip.DataFormatException;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;

/** Local, bounded helpers shared by the isolated LX entry and its contract tests. */
final class LxRuntime {
    static final int ZLIB_INPUT=256*1024-1, ZLIB_OUTPUT=1024*1024;
    private LxRuntime(){}

    static List<String> qualities(List<String> declared,String requested,boolean exact){
        String want=requested==null?"":requested.trim();
        if(exact)return new ArrayList<>(want.isEmpty()?Collections.emptyList():Collections.singletonList(want));
        List<String> order=new ArrayList<>();
        if(!want.isEmpty()&&declared.contains(want))order.add(want);
        for(String q:new String[]{"320k","256k","128k","flac","flac24bit","192k","64k"})
            if(declared.contains(q)&&!order.contains(q))order.add(q);
        if(order.isEmpty())order.addAll(declared);
        if(order.isEmpty())order.add(want.isEmpty()?"128k":want);
        return order;
    }
    static byte[] zlib(String action,byte[] bytes)throws IOException{
        if(bytes.length>ZLIB_INPUT)throw new IOException("洛雪压缩输入超限。");
        if("deflate".equals(action)){
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            try(DeflaterOutputStream zip=new DeflaterOutputStream(out)){zip.write(bytes);}
            return out.toByteArray();
        }
        if(!"inflate".equals(action))throw new IOException("未知洛雪压缩操作。");
        try{return inflate(bytes,false);}
        catch(DataFormatException wrapped){
            try{return inflate(bytes,true);}
            catch(DataFormatException raw){throw new IOException("洛雪压缩数据无效。");}
        }
    }
    private static byte[] inflate(byte[] bytes,boolean raw)throws IOException,DataFormatException{
        Inflater zip=new Inflater(raw);
        try{
            zip.setInput(bytes);byte[] chunk=new byte[8192];ByteArrayOutputStream out=new ByteArrayOutputStream();
            while(!zip.finished()){
                int count=zip.inflate(chunk);
                if(count==0&&!zip.finished())throw new DataFormatException("Incomplete stream");
                if(count>ZLIB_OUTPUT-out.size())throw new IOException("洛雪解压输出超限。");
                out.write(chunk,0,count);
            }
            if(zip.getRemaining()!=0)throw new DataFormatException("Trailing data");
            return out.toByteArray();
        }finally{zip.end();}
    }
}
