package app.tingyu.music;

import java.io.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;

/** User-configured WebDAV resource, encrypted and authenticated before upload. */
final class WebDavBackup {
    static final int MAX=12*1024*1024;
    private static final byte[] AAD="tingyu-webdav-v1".getBytes(StandardCharsets.UTF_8);
    private static final int ITERATIONS=600000;
    private WebDavBackup(){}
    static URI resource(String value)throws IOException{
        try{
            URI u=URI.create(value.trim());String path=u.getRawPath();
            if(!"https".equalsIgnoreCase(u.getScheme())||u.getHost()==null||u.getUserInfo()!=null||u.getRawQuery()!=null||u.getFragment()!=null||!u.normalize().equals(u))throw new IllegalArgumentException();
            if(path==null||path.isEmpty()||path.endsWith("/"))return URI.create(u.toASCIIString()+(path==null||path.isEmpty()?"/":"")+"tingyu-backup-v1.json");
            if(!path.toLowerCase(java.util.Locale.ROOT).endsWith(".json"))return URI.create(u.toASCIIString()+"/tingyu-backup-v1.json");
            return u;
        }catch(RuntimeException invalid){throw new IOException("请输入可用的 HTTPS WebDAV 目录或备份文件地址。");}
    }
    static URI resource(String server,String directory)throws IOException{
        URI implicit=resource(server);String folder=directory==null?"":directory.trim();
        if(folder.isEmpty()||"/".equals(folder))return implicit;
        try{
            URI base=URI.create(server.trim());
            if(base.getPath().toLowerCase(java.util.Locale.ROOT).endsWith(".json")||folder.length()>512||folder.startsWith("//"))throw new IllegalArgumentException();
            folder=folder.replaceFirst("^/", "").replaceFirst("/$", "");
            String[] parts=folder.split("/",-1);if(parts.length>8)throw new IllegalArgumentException();
            for(String part:parts)if(!part.matches("[\\p{L}\\p{N} _.()-]{1,100}")||part.trim().isEmpty()||".".equals(part.trim())||"..".equals(part.trim()))throw new IllegalArgumentException();
            String suffix=new URI(null,null,"/"+folder,null).getRawPath();
            return resource(base.toASCIIString().replaceFirst("/$", "")+suffix+"/");
        }catch(java.net.URISyntaxException|RuntimeException invalid){throw new IOException("备份路径须是服务器地址下的文件夹，不能包含回退层级或另一个网址。");}
    }
    static boolean validInterval(int minutes){return minutes==15||minutes==60||minutes==360||minutes==1440;}
    static int mask(JSONObject options){return (options.optBoolean("playlists")?1:0)|(options.optBoolean("sources")?2:0)|(options.optBoolean("accounts")?4:0)|(options.optBoolean("settings")?8:0);}
    static JSONObject options(int mask)throws Exception{return new JSONObject().put("playlists",(mask&1)!=0).put("sources",(mask&2)!=0).put("accounts",(mask&4)!=0).put("settings",(mask&8)!=0);}
    private static Cipher cipher(int op,char[] password,byte[] salt,byte[] iv)throws Exception{
        if(password.length<10||salt.length!=16||iv.length!=12)throw new IOException("需要至少 10 位的备份口令。");
        PBEKeySpec spec=new PBEKeySpec(password,salt,ITERATIONS,256);byte[] key=null;
        try{
            key=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(op,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,iv));cipher.updateAAD(AAD);return cipher;
        }finally{spec.clearPassword();if(key!=null)Arrays.fill(key,(byte)0);}
    }
    static byte[] encrypt(JSONObject payload,char[] password)throws Exception{
        byte[] salt=new byte[16],iv=new byte[12];SecureRandom random=new SecureRandom();random.nextBytes(salt);random.nextBytes(iv);
        byte[] plain=payload.toString().getBytes(StandardCharsets.UTF_8);
        if(plain.length>MAX*3/4-256)throw new IOException("备份太大，请少选几类内容。");
        try{
            Base64.Encoder b=Base64.getEncoder();return new JSONObject().put("format","tingyu-webdav-v1").put("salt",b.encodeToString(salt)).put("iv",b.encodeToString(iv))
                .put("data",b.encodeToString(cipher(Cipher.ENCRYPT_MODE,password,salt,iv).doFinal(plain))).toString().getBytes(StandardCharsets.UTF_8);
        }finally{Arrays.fill(plain,(byte)0);}
    }
    static JSONObject decrypt(byte[] body,char[] password)throws Exception{
        if(body.length==0||body.length>MAX)throw new IOException("备份文件大小无效。");
        JSONObject wrapper=new JSONObject(new String(body,StandardCharsets.UTF_8));
        if(!"tingyu-webdav-v1".equals(wrapper.optString("format")))throw new IOException("不是听屿 WebDAV 备份。");
        Base64.Decoder b=Base64.getDecoder();
        byte[] plain=cipher(Cipher.DECRYPT_MODE,password,b.decode(wrapper.getString("salt")),b.decode(wrapper.getString("iv"))).doFinal(b.decode(wrapper.getString("data")));
        try{JSONObject result=new JSONObject(new String(plain,StandardCharsets.UTF_8));if(result.optInt("version")!=1)throw new IOException("不支持此备份版本。");return result;}
        finally{Arrays.fill(plain,(byte)0);}
    }
    static final class Remote {
        final byte[] bytes; final String etag;
        Remote(byte[] bytes,String etag){this.bytes=bytes;this.etag=etag;}
    }
    static boolean strongTag(String tag){return tag!=null&&tag.matches("\"[!#-~]{1,200}\"");}
    private static HttpsURLConnection connect(URI uri,String username,String password,String method)throws IOException{
        HttpsURLConnection c=(HttpsURLConnection)uri.toURL().openConnection();c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(16000);c.setUseCaches(false);c.setRequestMethod(method);
        if(!username.isEmpty()||!password.isEmpty())c.setRequestProperty("Authorization","Basic "+Base64.getEncoder().encodeToString((username+":"+password).getBytes(StandardCharsets.UTF_8)));
        return c;
    }
    static Remote read(URI uri,String username,String password)throws Exception{
        HttpsURLConnection c=connect(uri,username,password,"GET");
        try{
            int code=c.getResponseCode();if(code==404)return new Remote(null,"missing");
            if(code!=200)throw new IOException("WebDAV 读取失败（HTTP "+code+"）。");
            String tag=c.getHeaderField("ETag");
            try(InputStream in=c.getInputStream()){return new Remote(LyricsLookup.readBounded(in,MAX),tag==null?"":tag);}
        }finally{c.disconnect();}
    }
    static String put(URI uri,String username,String password,byte[] body,String expected)throws Exception{return put(uri,username,password,body,expected,false);}
    static String put(URI uri,String username,String password,byte[] body,String expected,boolean overwrite)throws Exception{
        if(!overwrite&&!"missing".equals(expected)&&!strongTag(expected))throw new IOException("未确认远端版本，不能覆盖。请先预览远端备份。");
        HttpsURLConnection c=connect(uri,username,password,"PUT");
        try{
            c.setDoOutput(true);c.setFixedLengthStreamingMode(body.length);c.setRequestProperty("Content-Type","application/json");
            if("missing".equals(expected))c.setRequestProperty("If-None-Match","*");else if(strongTag(expected))c.setRequestProperty("If-Match",expected);
            try(OutputStream out=c.getOutputStream()){out.write(body);}
            int code=c.getResponseCode();if(code==412)throw new IOException("远端备份已变化，未覆盖，请重新预览。");
            if(code==409&&"missing".equals(expected))throw new IOException("请先在服务器创建备份目录，并确保有写入权限。");
            if(code==409)throw new IOException("远端备份存在冲突，未覆盖，请重新预览。");
            if(code<200||code>=300)throw new IOException("WebDAV 写入失败（HTTP "+code+"）。");
            String actual=c.getHeaderField("ETag");return strongTag(actual)?actual:"";
        }finally{c.disconnect();}
    }
}
