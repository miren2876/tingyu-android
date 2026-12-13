package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** CENC non-fragmented audio. Keep box sizes/offsets intact; unsupported layouts fail closed. */
final class QishuiAudio {
    private QishuiAudio(){}
    static byte[] cek(String hex)throws IOException{
        if(hex==null||!hex.matches("[a-fA-F0-9]{32}"))throw new IOException("插件播放密钥无效。");
        byte[] key=new byte[16];for(int i=0;i<16;i++)key[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);return key;
    }
    static byte[] key(String spade)throws IOException{
        try{
            byte[] input=java.util.Base64.getDecoder().decode(spade);
            if(input.length<3||input.length>4096)throw new IOException("汽水播放密钥无效。");
            int pad=((input[0]^input[1]^input[2])&255)-48;
            if(pad<0||pad>input.length-3)throw new IOException("汽水播放密钥格式异常。");
            int size=input.length-pad-1;byte[] decoded=new byte[size];
            for(int i=0;i<size;i++){
                int back=i<2?(i==0?250:85):(input[i-1]&255);
                int value=((input[i+1]&255)^back)-Integer.bitCount(i)-21;
                while(value<0)value+=255;
                decoded[i]=(byte)value;
            }
            int skip=Character.digit((char)(decoded[0]&255),36),end=input.length-pad-1-skip;
            if(skip<0||end<1||end>decoded.length)throw new IOException("汽水播放密钥格式异常。");
            String hex=new String(decoded,1,end-1,StandardCharsets.UTF_8).trim();
            if(!hex.matches("[a-fA-F0-9]{32}"))throw new IOException("汽水未提供有效播放密钥。");
            byte[] result=new byte[16];for(int i=0;i<16;i++)result[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);return result;
        }catch(IllegalArgumentException e){throw new IOException("汽水播放密钥格式异常。",e);}
    }
    static final class Box {
        final int at,end;final String type;
        Box(int at,int end,String type){this.at=at;this.end=end;this.type=type;}
        int data(){return at+8;}
    }
    private static long u32(byte[] data,int at)throws IOException{
        if(at<0||at>data.length-4)throw new IOException("音频容器已截断。");
        return ((long)(data[at]&255)<<24)|((long)(data[at+1]&255)<<16)|((long)(data[at+2]&255)<<8)|(data[at+3]&255);
    }
    private static int count(byte[] data,int at,int max)throws IOException{long n=u32(data,at);if(n>max)throw new IOException("音频容器表超过限制。");return (int)n;}
    private static List<Box> boxes(byte[] data,int start,int end)throws IOException{
        List<Box> out=new ArrayList<>();
        for(int at=start;at<end;){if(at>end-8)throw new IOException("音频容器 box 不完整。");long size=u32(data,at);if(size==0)size=end-at;
            if(size<8||size>end-at||out.size()>=10000)throw new IOException("不支持的音频容器结构。");
            out.add(new Box(at,at+(int)size,new String(data,at+4,4,StandardCharsets.US_ASCII)));at+=(int)size;}
        return out;
    }
    private static Box find(byte[] data,Box parent,String name)throws IOException{for(Box b:boxes(data,parent.data(),parent.end))if(name.equals(b.type))return b;throw new IOException("音频缺少 "+name+"。");}
    private static Box optional(byte[] data,Box parent,String name)throws IOException{for(Box b:boxes(data,parent.data(),parent.end))if(name.equals(b.type))return b;return null;}
    private static void type(byte[] data,Box b,String name){System.arraycopy(name.getBytes(StandardCharsets.US_ASCII),0,data,b.at+4,4);}
    private static void require(Box b,int at,long length)throws IOException{if(at<b.data()||length<0||at>b.end-length)throw new IOException("音频样本表已截断。");}
    static byte[] decrypt(byte[] input,byte[] key)throws IOException{
        if(input==null||input.length>120*1024*1024)throw new IOException("音频无效。");
        return decryptInPlace(input.clone(),key);
    }
    static byte[] decryptInPlace(byte[] data,byte[] key)throws IOException{
        if(data==null||data.length<16||data.length>120*1024*1024||key==null||key.length!=16)throw new IOException("音频或密钥无效。");
        Box moov=null;List<Box> mdats=new ArrayList<>();
        for(Box b:boxes(data,0,data.length)){if("moov".equals(b.type))moov=b;if("mdat".equals(b.type))mdats.add(b);if("moof".equals(b.type))throw new IOException("暂不支持分片加密音频。");}
        if(moov==null||mdats.isEmpty())throw new IOException("不是完整的 MP4 音频。");
        int tracks=0;
        for(Box trak:boxes(data,moov.data(),moov.end)){
            if(!"trak".equals(trak.type))continue;
            Box stbl=find(data,find(data,find(data,trak,"mdia"),"minf"),"stbl");
            Box senc=optional(data,stbl,"senc");if(senc==null)continue;
            if(++tracks>1)throw new IOException("暂不支持多条加密音轨。");
            Box stsz=find(data,stbl,"stsz"),stsc=find(data,stbl,"stsc"),stco=optional(data,stbl,"stco");boolean wide=stco==null;
            if(wide)stco=find(data,stbl,"co64");
            require(stsz,stsz.data(),12);int fixed=count(data,stsz.data()+4,32*1024*1024),samples=count(data,stsz.data()+8,200000);
            if(fixed==0)require(stsz,stsz.data()+12,4L*samples);
            require(senc,senc.data(),8);int flags=(int)u32(data,senc.data())&0xffffff;
            if((flags&~2)!=0||count(data,senc.data()+4,200000)!=samples)throw new IOException("不支持的 CENC 样本表。");
            require(stsc,stsc.data(),8);int mappings=count(data,stsc.data()+4,20000);require(stsc,stsc.data()+8,12L*mappings);
            if(mappings<1||u32(data,stsc.data()+8)!=1)throw new IOException("音频 chunk 映射无效。");
            require(stco,stco.data(),8);int chunks=count(data,stco.data()+4,200000);require(stco,stco.data()+8,(wide?8L:4L)*chunks);
            int sample=0,ivAt=senc.data()+8,map=0;long lastEnd=0;
            try{
                for(int chunk=1;chunk<=chunks;chunk++){
                    while(map+1<mappings&&u32(data,stsc.data()+8+(map+1)*12)<=chunk)map++;
                    int per=count(data,stsc.data()+12+map*12,200000);
                    int at=stco.data()+8+(chunk-1)*(wide?8:4);long pos=wide?u32(data,at)*4294967296L+u32(data,at+4):u32(data,at);
                    for(int j=0;j<per;j++){
                        if(sample>=samples)throw new IOException("音频样本数量不一致。");
                        int size=fixed==0?count(data,stsz.data()+12+sample*4,32*1024*1024):fixed;
                        boolean fits=false;for(Box m:mdats)if(pos>=m.data()&&pos+size<=m.end)fits=true;
                        if(!fits||pos<lastEnd||pos>Integer.MAX_VALUE)throw new IOException("音频样本偏移无效。");
                        require(senc,ivAt,8);byte[] iv=new byte[16];System.arraycopy(data,ivAt,iv,0,8);ivAt+=8;
                        Cipher cipher=Cipher.getInstance("AES/CTR/NoPadding");cipher.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new IvParameterSpec(iv));
                        int begin=(int)pos;
                        if((flags&2)==0){byte[] plain=cipher.doFinal(data,begin,size);System.arraycopy(plain,0,data,begin,size);}
                        else{
                            require(senc,ivAt,2);int subs=((data[ivAt]&255)<<8)|(data[ivAt+1]&255);ivAt+=2;long used=0;
                            for(int sub=0;sub<subs;sub++){
                                require(senc,ivAt,6);int clear=((data[ivAt]&255)<<8)|(data[ivAt+1]&255);long encrypted=u32(data,ivAt+2);ivAt+=6;used+=clear;
                                if(used+encrypted>size)throw new IOException("CENC 子样本越界。");
                                if(encrypted>0){byte[] plain=cipher.update(data,begin+(int)used,(int)encrypted);System.arraycopy(plain,0,data,begin+(int)used,plain.length);}used+=encrypted;
                            }
                            if(used!=size)throw new IOException("CENC 子样本大小不一致。");cipher.doFinal();
                        }
                        lastEnd=pos+size;pos+=size;sample++;
                    }
                }
            }catch(java.security.GeneralSecurityException e){throw new IOException("汽水音频解密失败。",e);}
            if(sample!=samples||ivAt!=senc.end)throw new IOException("音频样本不完整。");
            Box stsd=find(data,stbl,"stsd");require(stsd,stsd.data(),8);
            for(Box entry:boxes(data,stsd.data()+8,stsd.end))if("enca".equals(entry.type)){
                require(entry,entry.data(),28);Box sinf=null;
                for(Box child:boxes(data,entry.data()+28,entry.end))if("sinf".equals(child.type))sinf=child;
                if(sinf==null)throw new IOException("加密音轨缺少编码信息。");
                Box frma=find(data,sinf,"frma");require(frma,frma.data(),4);String codec=new String(data,frma.data(),4,StandardCharsets.US_ASCII);
                if(!Arrays.asList("mp4a","fLaC","alac").contains(codec))throw new IOException("不支持的汽水音频编码。");type(data,entry,codec);type(data,sinf,"free");
            }
            for(Box b:boxes(data,stbl.data(),stbl.end))if(Arrays.asList("senc","saiz","saio").contains(b.type))type(data,b,"free");
        }
        if(tracks==0)throw new IOException("没有可解密的汽水音轨。");return data;
    }
}
