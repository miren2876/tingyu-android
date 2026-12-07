import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class ApkCheck {
    public static void main(String[] args) throws IOException {
        Path assets = Path.of(args[1]);
        try (ZipFile apk = new ZipFile(args[0]); var staged = Files.walk(assets)) {
            for (String name : List.of("AndroidManifest.xml", "classes.dex", "resources.arsc", "res/drawable/ic_tingyu.xml")) require(apk, name);
            if (apk.stream().anyMatch(entry -> entry.getName().contains("\\"))) throw new IOException("APK contains Windows-style ZIP paths");
            if (require(apk, "assets/web/index.html").isDirectory()) throw new IOException("WebView entry is not a file");
            int count = 0;
            for (Path file : staged.filter(Files::isRegularFile).toList()) {
                String name = "assets/" + assets.relativize(file).toString().replace('\\', '/');
                ZipEntry entry = require(apk, name);
                if (name.endsWith(".wav") && entry.getMethod() != ZipEntry.STORED) throw new IOException("AssetFileDescriptor requires a stored WAV: " + name);
                try (var stream = apk.getInputStream(entry)) {
                    if (!Arrays.equals(stream.readAllBytes(), Files.readAllBytes(file))) throw new IOException("Changed APK asset: " + name);
                }
                count++;
            }
            for (String id : List.of("wave", "night", "fog")) require(apk, "assets/web/demo/demo-" + id + ".wav");
            System.out.println("APK payload verified: " + count + " assets, canonical paths, 3 stored WAVs, Android resources and DEX.");
        }
    }

    private static ZipEntry require(ZipFile apk, String name) throws IOException {
        ZipEntry entry = apk.getEntry(name);
        if (entry == null || entry.getSize() <= 0 || !name.equals(entry.getName())) throw new IOException("Missing APK payload: " + name);
        return entry;
    }
}
