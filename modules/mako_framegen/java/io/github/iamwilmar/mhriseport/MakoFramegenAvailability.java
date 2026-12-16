package io.github.iamwilmar.mhriseport;

import android.content.Context;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class MakoFramegenAvailability {
    private static final String WEIGHTS_SHA256 = "08ed3acfefa71a6d29a208e9a64c73d6593bfc2e83eb0230fe4f8d62ff7ea781";
    private static final String TRANSPORT_SHA256 = "d2285a08b046fcb40ef63254589df3e1defa43e11e8f1026dd9a10c922db992d";
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    static boolean available(Context context, File folder) {
        if (folder == null) return false;
        for (File model : new File[] {new File(folder, "mako"), new File(folder, "mako/model")})
            if (matches(new File(model, "weights.bin"), WEIGHTS_SHA256, 914)
                    && matches(new File(model, "transport.spv"), TRANSPORT_SHA256, 1 << 20)) return true;
        File bundled = new File(context.getFilesDir(), "mako-v124");
        try {
            return (bundled.isDirectory() || bundled.mkdirs())
                    && install(context, bundled, "weights.bin", WEIGHTS_SHA256, 914)
                    && install(context, bundled, "transport.spv", TRANSPORT_SHA256, 1 << 20);
        } catch (IOException | SecurityException error) {
            return false;
        }
    }

    private static boolean install(Context context, File dir, String name, String hash, int limit) throws IOException {
        File dest = new File(dir, name);
        if (matches(dest, hash, limit)) return true;
        // Only publish verified assets in app-private storage; never replace a player's files.
        File tmp = File.createTempFile(name, ".tmp", dir);
        try (InputStream input = context.getAssets().open("mako/" + name)) {
            Files.copy(input, tmp.toPath(), StandardCopyOption.REPLACE_EXISTING);
            if (!matches(tmp, hash, limit)) return false;
            Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } finally {
            tmp.delete();
        }
    }

    private static boolean matches(File file, String expected, int maxBytes) {
        if (!file.isFile() || file.length() > maxBytes) return false;
        try (InputStream input = new FileInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int count;
            long total = 0;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > maxBytes) return false;
                digest.update(buffer, 0, count);
            }
            byte[] hash = digest.digest();
            char[] actual = new char[hash.length * 2];
            for (int i = 0; i < hash.length; i++) {
                actual[i * 2] = HEX[(hash[i] >>> 4) & 15];
                actual[i * 2 + 1] = HEX[hash[i] & 15];
            }
            return expected.contentEquals(new String(actual));
        } catch (IOException | NoSuchAlgorithmException error) {
            return false;
        }
    }
}
