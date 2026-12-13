package app.tingyu.music;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** Keep aliases and associated-data scopes separate for the different credential owners. */
final class LocalSecretBox {
    private LocalSecretBox() {}

    private static synchronized SecretKey key(String alias, boolean create) throws Exception {
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing=store.getKey(alias,null);
        if(existing instanceof SecretKey)return (SecretKey)existing;
        if(!create)throw new IOException("无法读取本机密钥。");
        KeyGenerator maker=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        maker.init(new KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return maker.generateKey();
    }

    static String seal(String alias,String scope,String value)throws Exception {
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE,key(alias,true));
        aes.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(aes.getIV(),Base64.NO_WRAP)+":"+
            Base64.encodeToString(aes.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
    }

    static String open(String alias,String scope,String sealed)throws Exception {
        String[] parts=sealed.split(":",2);
        if(parts.length!=2)throw new IOException("本机密文不可读。");
        Cipher aes=Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE,key(alias,false),new GCMParameterSpec(128,Base64.decode(parts[0],Base64.NO_WRAP)));
        aes.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        return new String(aes.doFinal(Base64.decode(parts[1],Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
}
