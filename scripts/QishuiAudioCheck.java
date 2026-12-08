package app.tingyu.music;
import java.nio.file.*;
import java.util.Arrays;
public final class QishuiAudioCheck {
 static byte[] join(byte[]... parts)throws Exception{java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();for(byte[] p:parts)out.write(p);return out.toByteArray();}
 static byte[] ints(int... values){java.nio.ByteBuffer b=java.nio.ByteBuffer.allocate(values.length*4);for(int v:values)b.putInt(v);return b.array();}
 static byte[] box(String type,byte[]... data)throws Exception{byte[] p=join(data);return join(ints(p.length+8),type.getBytes("US-ASCII"),p);}
 static byte[] moov(int offset,int size,byte[] iv)throws Exception{
  byte[] entry=box("enca",new byte[28],box("sinf",box("frma","mp4a".getBytes("US-ASCII"))));
  return box("moov",box("trak",box("mdia",box("minf",box("stbl",box("stsd",ints(0,1),entry),box("stsz",ints(0,0,1,size)),box("stsc",ints(0,1,1,1,1)),box("stco",ints(0,1,offset)),box("senc",ints(0,1),iv))))));
 }
 static void synthetic()throws Exception{
  byte[] key=new byte[16],iv=new byte[8],plain="deterministic AAC sample test bytes".getBytes("UTF-8");
  for(int i=0;i<16;i++)key[i]=(byte)(i+1);iv[7]=7;
  javax.crypto.Cipher cipher=javax.crypto.Cipher.getInstance("AES/CTR/NoPadding");cipher.init(1,new javax.crypto.spec.SecretKeySpec(key,"AES"),new javax.crypto.spec.IvParameterSpec(Arrays.copyOf(iv,16)));
  byte[] ftyp=box("ftyp","M4A ".getBytes("US-ASCII")),header=moov(0,plain.length,iv);int offset=ftyp.length+header.length+8;
  byte[] encrypted=join(ftyp,moov(offset,plain.length,iv),box("mdat",cipher.doFinal(plain))),result=QishuiAudio.decrypt(encrypted,key);
  if(!Arrays.equals(plain,Arrays.copyOfRange(result,offset,result.length)))throw new AssertionError("sample roundtrip");
  if(!new String(result,"ISO-8859-1").contains("mp4a"))throw new AssertionError("sample entry not restored");
  try{QishuiAudio.decrypt(Arrays.copyOf(encrypted,encrypted.length-1),key);throw new AssertionError("truncated accepted");}catch(java.io.IOException expected){}
  System.out.println("PASS deterministic AES-CTR sample, box offsets, codec restoration, truncation rejection");
 }
 public static void main(String[] args)throws Exception{
  synthetic();
  try{QishuiAudio.key("invalid");throw new AssertionError("bad spade accepted");}catch(java.io.IOException expected){}
  try{QishuiAudio.decrypt(new byte[16],new byte[16]);throw new AssertionError("bad mp4 accepted");}catch(java.io.IOException expected){}
  if(args.length==3){byte[] encrypted=Files.readAllBytes(Paths.get(args[0]));byte[] key=QishuiAudio.key(new String(Files.readAllBytes(Paths.get(args[1])),"UTF-8"));byte[] plain=QishuiAudio.decrypt(encrypted,key);if(Arrays.equals(encrypted,plain))throw new AssertionError("unchanged encrypted audio");Files.write(Paths.get(args[2]),plain);System.out.println("PASS real CENC decrypt "+plain.length+" bytes");}
  System.out.println("PASS malformed MP4 and spade rejected");
 }
}
