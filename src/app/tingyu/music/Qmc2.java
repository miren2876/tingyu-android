package app.tingyu.music;

import java.util.Base64;

/**
 * QQ 音乐 QMC2 解密（musicex 格式）。
 * 算法与常量来自公开实现 qmunlock 的 qmc2.py：
 * ekey(base64) → 可选 EncV2 双层 TEA → 密钥推导（TEA-CBC）→
 * 密钥 ≤300 字节走 Map-XOR，>300 字节走分段伪 RC4。
 */
final class Qmc2 {
    private static final byte[] SIMPLE_KEY = {0x69,0x56,0x46,0x38,0x2B,0x20,0x15,0x0B};
    private static final byte[] V2K1 = {0x33,0x38,0x36,0x5A,0x4A,0x59,0x21,0x40,0x23,0x2A,0x24,0x25,0x5E,0x26,0x29,0x28};
    private static final byte[] V2K2 = {0x2A,0x2A,0x23,0x21,0x28,0x23,0x24,0x25,0x26,0x5E,0x61,0x31,0x63,0x5A,0x2C,0x54};
    private static final byte[] V2P = "QQMusic EncV2,Key:".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
    private static final byte[] MUSICEX = "musicex\u0000".getBytes(java.nio.charset.StandardCharsets.US_ASCII);

    /** 脚本取地址时接口若同时给了 ekey，就按 url 记下来，下载完直接解密。 */
    private static final java.util.Map<String,String> EKEYS =
        java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String,String>(16,0.75f,true){
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,String> eldest){ return size() > 32; }
        });

    static void rememberEkey(String url, String ekey){
        if(url == null || ekey == null) return;
        if(url.isEmpty() || ekey.trim().isEmpty()) return;
        EKEYS.put(url.trim(), ekey.trim());
        Diagnostics.log("qmc", "记下 ekey（" + ekey.trim().length() + " 字符）for " + Diagnostics.safeUrl(url));
    }

    static String ekeyFor(String url){
        if(url == null) return null;
        String direct = EKEYS.get(url.trim());
        if(direct != null) return direct;
        int q = url.indexOf('?');
        return q > 0 ? EKEYS.get(url.substring(0, q)) : null;
    }

    private Qmc2() {}

    /** 只有文件头时无法判断 musicex（标识在尾部），这里恒为 false，保留接口便于以后扩展。 */
    static boolean isMusicExHead(byte[] head) { return false; }

    /** 只看地址扩展名判断是不是 QQ 的加密封装。 */
    /** 从加密地址里取文件名，GetEVkey 要求带 .mflac/.mgg 后缀。 */
    static String filenameOf(String url) {
        if (url == null) return "";
        String path = url;
        int query = path.indexOf('?');
        if (query > 0) path = path.substring(0, query);
        int slash = path.lastIndexOf('/');
        return slash >= 0 ? path.substring(slash + 1) : path;
    }

    static boolean looksEncryptedUrl(String url) {
        if (url == null || url.isEmpty()) return false;
        String path = url.toLowerCase(java.util.Locale.ROOT);
        int query = path.indexOf('?');
        if (query > 0) path = path.substring(0, query);
        return path.endsWith(".mflac") || path.endsWith(".mflac0") || path.endsWith(".mgg")
            || path.endsWith(".mgg1") || path.endsWith(".mggl") || path.endsWith(".qmc0")
            || path.endsWith(".qmc2") || path.endsWith(".qmcflac") || path.endsWith(".qmcogg")
            || path.endsWith(".mmp4");
    }

    static boolean isMusicEx(byte[] data) {
        if (data == null || data.length < 8) return false;
        for (int i = 0; i < 8; i++) if (data[data.length - 8 + i] != MUSICEX[i]) return false;
        return true;
    }

    /** 去掉 musicex footer，只留音频密文。 */
    static byte[] audioOnly(byte[] data) {
        if (!isMusicEx(data)) return data;
        int tag = readLE(data, data.length - 16);
        if (tag <= 0 || tag >= data.length) return data;
        return java.util.Arrays.copyOf(data, data.length - tag);
    }

    static String detectFormat(byte[] b) {
        if (b == null || b.length < 4) return "bin";
        if (b[0]=='I' && b[1]=='D' && b[2]=='3') return "mp3";
        if (b[0]=='f' && b[1]=='L' && b[2]=='a' && b[3]=='C') return "flac";
        if (b[0]=='O' && b[1]=='g' && b[2]=='g' && b[3]=='S') return "ogg";
        if (b.length >= 8 && b[4]=='f' && b[5]=='t' && b[6]=='y' && b[7]=='p') return "m4a";
        if ((b[0] & 0xff) == 0xFF && ((b[1] & 0xff) == 0xF2 || (b[1] & 0xff) == 0xF3 || (b[1] & 0xff) == 0xFB)) return "mp3";
        return "bin";
    }

    /** 密文 + ekey → 明文；ekey 无效会抛异常。 */
    static byte[] decrypt(byte[] encrypted, String ekeyBase64) {
        byte[] key = deriveKey(ekeyBase64);
        byte[] audio = encrypted.clone();
        if (key.length > 300) new Rc4(key).decryptInto(audio, 0);
        else mapDecrypt(audio, key, 0);
        return audio;
    }

    static byte[] deriveKey(String ekeyBase64) {
        byte[] dec = Base64.getDecoder().decode(ekeyBase64.trim());
        if (startsWith(dec, V2P)) {
            byte[] body = java.util.Arrays.copyOfRange(dec, V2P.length, dec.length);
            body = tencentTeaDec(body, V2K1);
            body = tencentTeaDec(body, V2K2);
            dec = Base64.getDecoder().decode(new String(body, java.nio.charset.StandardCharsets.US_ASCII));
        }
        if (dec.length < 16) throw new IllegalArgumentException("ekey 过短");
        byte[] tk = new byte[16];
        for (int i = 0; i < 8; i++) {
            tk[2 * i] = SIMPLE_KEY[i];
            tk[2 * i + 1] = dec[i];
        }
        byte[] head = java.util.Arrays.copyOf(dec, 8);
        try {
            byte[] body = tencentTeaDec(java.util.Arrays.copyOfRange(dec, 8, dec.length), tk);
            byte[] out = new byte[8 + body.length];
            System.arraycopy(head, 0, out, 0, 8);
            System.arraycopy(body, 0, out, 8, body.length);
            return out;
        } catch (RuntimeException raw) {
            return dec;
        }
    }

    // ── Tencent-TEA（大端，16 轮，CBC 变体） ───────────────────────────
    private static int readBE(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    private static void writeBE(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 24);
        b[o + 1] = (byte) (v >>> 16);
        b[o + 2] = (byte) (v >>> 8);
        b[o + 3] = (byte) v;
    }

    private static int readLE(byte[] b, int o) {
        return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8) | ((b[o + 2] & 0xff) << 16) | ((b[o + 3] & 0xff) << 24);
    }

    private static void teaBlockDec(byte[] block, int off, int[] k) {
        int v0 = readBE(block, off), v1 = readBE(block, off + 4);
        int delta = 0x9E3779B9, sm = 0xE3779B90;
        for (int i = 0; i < 16; i++) {
            v1 -= (((v0 << 4) + k[2]) ^ (v0 + sm) ^ ((v0 >>> 5) + k[3]));
            v0 -= (((v1 << 4) + k[0]) ^ (v1 + sm) ^ ((v1 >>> 5) + k[1]));
            sm -= delta;
        }
        writeBE(block, off, v0);
        writeBE(block, off + 4, v1);
    }

    static byte[] tencentTeaDec(byte[] data, byte[] key) {
        if (data.length % 8 != 0 || data.length < 16) throw new IllegalArgumentException("tea: 长度非法");
        int[] tk = {readBE(key, 0), readBE(key, 4), readBE(key, 8), readBE(key, 12)};
        byte[] dest = java.util.Arrays.copyOf(data, 8);
        teaBlockDec(dest, 0, tk);
        int padLen = dest[0] & 0x07;
        int outLen = data.length - 1 - padLen - 2 - 7;
        if (outLen < 0) throw new IllegalArgumentException("tea: outLen<0");
        byte[] out = new byte[outLen];
        byte[] ivPrev = new byte[8];
        byte[] ivCur = java.util.Arrays.copyOf(data, 8);
        int inPos = 8, destIdx = 1 + padLen;
        int op = 0;
        int i = 1;
        while (i <= 2) {
            if (destIdx < 8) { destIdx++; i++; }
            else {
                System.arraycopy(ivCur, 0, ivPrev, 0, 8);
                System.arraycopy(data, inPos, ivCur, 0, 8);
                for (int j = 0; j < 8; j++) dest[j] ^= data[inPos + j];
                teaBlockDec(dest, 0, tk);
                inPos += 8; destIdx = 0;
            }
        }
        while (op < outLen) {
            if (destIdx < 8) { out[op] = (byte) (dest[destIdx] ^ ivPrev[destIdx]); destIdx++; op++; }
            else {
                System.arraycopy(ivCur, 0, ivPrev, 0, 8);
                System.arraycopy(data, inPos, ivCur, 0, 8);
                for (int j = 0; j < 8; j++) dest[j] ^= data[inPos + j];
                teaBlockDec(dest, 0, tk);
                inPos += 8; destIdx = 0;
            }
        }
        int checked = 0;
        while (checked < 7) {
            if (destIdx < 8) {
                if ((byte) (dest[destIdx] ^ ivPrev[destIdx]) != 0) throw new IllegalArgumentException("tea: zero padding invalid");
                destIdx++; checked++;
            } else {
                System.arraycopy(ivCur, 0, ivPrev, 0, 8);
                System.arraycopy(data, inPos, ivCur, 0, 8);
                for (int j = 0; j < 8; j++) dest[j] ^= data[inPos + j];
                teaBlockDec(dest, 0, tk);
                inPos += 8; destIdx = 0;
            }
        }
        return out;
    }

    // ── Map-XOR（密钥 ≤300 字节） ─────────────────────────────────────
    private static int mapMask(byte[] key, long off) {
        if (off > 0x7FFF) off %= 0x7FFF;
        int size = key.length;
        int idx = (int) (((off * off) + 71214) % size);
        int v = key[idx] & 0xff;
        int r = ((idx & 7) + 4) % 8;
        return r == 0 ? v : (((v << r) | (v >>> r)) & 0xff);
    }

    static void mapDecrypt(byte[] buf, byte[] key, int off0) {
        for (int i = 0; i < buf.length; i++) buf[i] ^= (byte) mapMask(key, (long) off0 + i);
    }

    // ── 分段伪 RC4（密钥 >300 字节） ──────────────────────────────────
    static final class Rc4 {
        private static final int SEG = 5120, FIRST = 128;
        private final byte[] key;
        private final int n;
        private final int[] box;
        private final long hash;

        Rc4(byte[] key) {
            this.key = key;
            this.n = key.length;
            this.box = new int[n];
            for (int i = 0; i < n; i++) box[i] = i & 0xff;
            int j = 0;
            for (int i = 0; i < n; i++) {
                j = (j + (box[i] & 0xff) + (key[i % n] & 0xff)) % n;
                int t = box[i]; box[i] = box[j]; box[j] = t;
            }
            long h = 1;
            for (int i = 0; i < n; i++) {
                int v = key[i] & 0xff;
                if (v == 0) continue;
                long next = (h * v) & 0xffffffffL;
                if (next == 0 || next <= h) break;
                h = next;
            }
            this.hash = h;
        }

        private int segSkip(int id) {
            int seed = key[id % n] & 0xff;
            if (seed == 0) return 0;
            return (int) (((long) ((double) hash / ((id + 1) * seed) * 100)) % n);
        }

        private void aInto(byte[] buf, int off, int length, int offset) {
            int[] b = box.clone();
            int j = 0, k = 0;
            int skipLen = (offset % SEG) + segSkip(offset / SEG);
            int i = -skipLen;
            while (i < length) {
                j = (j + 1) % n;
                k = ((b[j] & 0xff) + k) % n;
                int t = b[j]; b[j] = b[k]; b[k] = t;
                if (i >= 0) buf[off + i] ^= (byte) b[((b[j] & 0xff) + (b[k] & 0xff)) % n];
                i++;
            }
        }

        void decryptInto(byte[] buf, int off0) {
            int offset = off0;
            int to = buf.length;
            int proc = 0;
            if (offset < FIRST) {
                int bs = Math.min(to, FIRST - offset);
                for (int i = 0; i < bs; i++) buf[proc + i] ^= (byte) (key[segSkip(offset + i)] & 0xff);
                offset += bs; to -= bs; proc += bs;
                if (to == 0) return;
            }
            if (offset % SEG != 0) {
                int bs = Math.min(to, SEG - offset % SEG);
                aInto(buf, proc, bs, offset);
                offset += bs; to -= bs; proc += bs;
                if (to == 0) return;
            }
            while (to > SEG) {
                aInto(buf, proc, SEG, offset);
                offset += SEG; to -= SEG; proc += SEG;
            }
            if (to > 0) aInto(buf, proc, to, offset);
        }
    }

    private static boolean startsWith(byte[] data, byte[] prefix) {
        if (data.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (data[i] != prefix[i]) return false;
        return true;
    }
}
