package app.tingyu.music;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Bounded job protocol. Binder passes only a socket; music data does not travel in Parcels. */
final class LxWire {
    static final int START=1, HTTP=2, RESULT=3;
    static final int SCRIPT_MAX=SourceVersions.MAX_SCRIPT, MESSAGE_MAX=256*1024, RESPONSE_MAX=4*1024*1024;
    static final int MAX_REQUESTS=120, DEADLINE_MS=25000;
    static final String SOCKET="lx-socket";
    final DataInputStream in;
    final DataOutputStream out;

    LxWire(InputStream in,OutputStream out){this.in=new DataInputStream(in);this.out=new DataOutputStream(out);}
    String readText(int limit)throws IOException{return new String(readBytes(limit),StandardCharsets.UTF_8);}
    byte[] readBytes(int limit)throws IOException{
        int size=in.readInt();if(size<0||size>limit)throw new IOException("洛雪隔离消息超出范围。");
        byte[] data=new byte[size];in.readFully(data);return data;
    }
    static byte[] text(String value,int limit)throws IOException{
        if(value==null||value.length()>limit)throw new IOException("洛雪隔离消息超出范围。");
        byte[] bytes=value.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>limit)throw new IOException("洛雪隔离消息超出范围。");
        return bytes;
    }
    void writeText(String value,int limit)throws IOException{writeBytes(text(value,limit),limit);}
    void writeBytes(byte[] data,int limit)throws IOException{
        if(data.length>limit)throw new IOException("洛雪隔离消息超出范围。");
        out.writeInt(data.length);out.write(data);out.flush();
    }
}
