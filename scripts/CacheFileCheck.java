package app.tingyu.music;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class CacheFileCheck {
    public static void main(String[] args) throws Exception {
        Path path = Path.of(args[0]);
        byte[] original = Files.readAllBytes(path);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PlaybackCache.bind(path.toFile(), fd -> {
            if (!fd.valid()) throw new AssertionError("Local playback needs an open descriptor");
            byte[] read = new FileInputStream(fd).readAllBytes();
            if (!Arrays.equals(original, read)) throw new AssertionError("Cached audio bytes differ");
        });
        PlaybackCache.copyComplete(new ByteArrayInputStream(original), out, original.length, original.length);
        if (!Arrays.equals(original, out.toByteArray())) throw new AssertionError("Complete response was changed");
        reject(original, original.length + 1L, original.length + 1L);
        reject(original, -1, original.length - 1L);
        System.out.println("PASS: bind a saved WAV by descriptor, accept complete bytes, reject truncated or oversized downloads");
    }
    private static void reject(byte[] audio, long expected, long limit) throws IOException {
        try {
            PlaybackCache.copyComplete(new ByteArrayInputStream(audio),new ByteArrayOutputStream(),expected,limit);
        } catch(IOException correct) { return; }
        throw new AssertionError("An incomplete/oversized audio response was accepted");
    }
}
