package app.tingyu.music;

import java.nio.charset.StandardCharsets;

/** QR version 5, level L, byte mode, mask 0, for the short first-party login link. */
final class QrMatrix {
    static final int SIZE=37;
    private final boolean[][] pixels=new boolean[SIZE][SIZE], fixed=new boolean[SIZE][SIZE];
    static boolean[][] encode(String text){
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
        if(bytes.length>106)throw new IllegalArgumentException("QR payload too long");
        int[] data=new int[134];int bit=0;
        bit=put(data,bit,4,4);bit=put(data,bit,bytes.length,8);
        for(byte b:bytes)bit=put(data,bit,b&255,8);
        bit=put(data,bit,0,Math.min(4,864-bit));
        for(int i=(bit+7)/8;i<108;i++)data[i]=((i-(bit+7)/8)&1)==0?236:17;
        int[] divisor=new int[26],rem=new int[26];divisor[25]=1;
        for(int i=0,root=1;i<26;i++,root=mul(root,2))for(int j=0;j<26;j++)divisor[j]=mul(divisor[j],root)^(j<25?divisor[j+1]:0);
        for(int i=0;i<108;i++){
            int factor=data[i]^rem[0];
            for(int j=0;j<26;j++)rem[j]=(j<25?rem[j+1]:0)^mul(divisor[j],factor);
        }
        System.arraycopy(rem,0,data,108,26);
        QrMatrix qr=new QrMatrix();qr.functions();qr.write(data);return qr.pixels;
    }
    private static int put(int[] dst,int offset,int value,int bits){
        for(int i=bits-1;i>=0;i--,offset++)dst[offset/8]|=((value>>>i)&1)<<(7-offset%8);
        return offset;
    }
    private static int mul(int x,int y){
        int z=0;for(int i=7;i>=0;i--)z=((z<<1)^((z>>>7)*0x11D))^(((y>>>i)&1)*x);return z;
    }
    private void set(int x,int y,boolean value){if(0<=x&&x<SIZE&&0<=y&&y<SIZE){pixels[y][x]=value;fixed[y][x]=true;}}
    private void finder(int cx,int cy){
        for(int y=-4;y<=4;y++)for(int x=-4;x<=4;x++){int d=Math.max(Math.abs(x),Math.abs(y));set(cx+x,cy+y,d!=2&&d!=4);}
    }
    private void functions(){
        for(int i=0;i<SIZE;i++){set(6,i,(i&1)==0);set(i,6,(i&1)==0);}
        finder(3,3);finder(SIZE-4,3);finder(3,SIZE-4);
        for(int y=-2;y<=2;y++)for(int x=-2;x<=2;x++)set(30+x,30+y,Math.max(Math.abs(x),Math.abs(y))!=1);
        int format=8,rem=format;
        for(int i=0;i<10;i++)rem=(rem<<1)^((rem>>>9)*0x537);
        int bits=((format<<10)|rem)^0x5412;
        for(int i=0;i<=5;i++)set(8,i,bit(bits,i));
        set(8,7,bit(bits,6));set(8,8,bit(bits,7));set(7,8,bit(bits,8));
        for(int i=9;i<15;i++)set(14-i,8,bit(bits,i));
        for(int i=0;i<8;i++)set(SIZE-1-i,8,bit(bits,i));
        for(int i=8;i<15;i++)set(8,SIZE-15+i,bit(bits,i));
        set(8,SIZE-8,true);
    }
    private static boolean bit(int value,int i){return ((value>>>i)&1)!=0;}
    private void write(int[] data){
        int index=0;
        for(int right=SIZE-1;right>=1;right-=2){
            if(right==6)right=5;
            for(int v=0;v<SIZE;v++)for(int j=0;j<2;j++){
                int x=right-j,y=((right+1)&2)==0?SIZE-1-v:v;
                if(fixed[y][x])continue;
                boolean b=index<data.length*8&&bit(data[index/8],7-index%8);index++;
                pixels[y][x]=b^(((x+y)&1)==0);
            }
        }
    }
}
