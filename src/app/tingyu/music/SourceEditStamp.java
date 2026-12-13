package app.tingyu.music;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashSet;
import java.util.Set;

/** Identifies one displayed script and its local configuration without disclosing any values. */
final class SourceEditStamp {
    static final String STALE="脚本或配置已变化，原内容未改动。请重新打开详情。";
    static final String HOSTS_CHANGED="新脚本声明了额外域名；未扩大权限，原脚本仍保留。";
    private final Object lifetime;
    private final byte[] proof;

    SourceEditStamp(Object lifetime,String... fields)throws NoSuchAlgorithmException{
        this.lifetime=lifetime;MessageDigest digest=MessageDigest.getInstance("SHA-256");
        for(String field:fields){
            if(field==null){digest.update((byte)0);continue;}
            digest.update((byte)1);byte[] bytes=field.getBytes(StandardCharsets.UTF_8);int n=bytes.length;
            digest.update((byte)(n>>>24));digest.update((byte)(n>>>16));digest.update((byte)(n>>>8));digest.update((byte)n);digest.update(bytes);
        }
        proof=digest.digest();
    }
    boolean matches(SourceEditStamp current){return current!=null&&lifetime!=null&&lifetime==current.lifetime&&MessageDigest.isEqual(proof,current.proof);}
    static Set<String> keepHosts(Set<String> existing,Set<String> proposed)throws IOException{
        if(!existing.containsAll(proposed))throw new IOException(HOSTS_CHANGED);
        return new LinkedHashSet<>(existing);
    }
}
