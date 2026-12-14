package app.tingyu.music;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Arrays;

public final class LxHttpCheck {
    public static void main(String[] args)throws Exception{
        for(int size:new int[]{0,17,8192,16384}){
            byte[] input=new byte[size];Arrays.fill(input,(byte)7);
            if(!Arrays.equals(input,LxHttp.readBounded(new ByteArrayInputStream(input),16384)))throw new AssertionError("short/full response changed");
        }
        try{LxHttp.readBounded(new ByteArrayInputStream(new byte[16385]),16384);throw new AssertionError("unbounded response accepted");}
        catch(IOException expected){}
        System.out.println("PASS LX HTTP: short response, exact bound, chunk boundary, oversize rejection");
    }
}
