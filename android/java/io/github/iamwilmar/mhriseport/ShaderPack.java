package io.github.iamwilmar.mhriseport;

import android.content.ContentResolver;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

// The shader pack the warm-up reads (runtime/src/nnsdk/nvn/program.cpp, warmup_loop): <data>/rise_shaders.pack, the
// game's shaders as tools/rise_shader_pack.py takes them out of the game's own files. "RSPK", version 1 and the count,
// then per shader its print (8 bytes), stage (4: 5 is compute), code size (4), the 0x880-byte control section and the
// code. Settings → Memory and shaders adds one (the .pack, or a zip with it) or removes it.
final class ShaderPack {
    private ShaderPack() {}

    static final String NAME = "rise_shaders.pack", DONE = "spirv_warm.done";
    static final int CONTROL = 0x880, WARM_MIN = 8 << 10;  // (as the warm-up: computes from 8 KB)
    static final long MAX_BYTES = 1L << 30;
    static final int MAX_CODE = 16 << 20;

    static final class Info {
        int shaders, computes, warm;  // warm: the computes the warm-up builds
        long bytes;
    }

    // What a pack holds; null if it isn't a whole pack this runtime reads
    static Info read(File pack) {
        try {
            return inspect(pack);
        } catch (IOException e) {
            return null;
        }
    }

    private static Info inspect(File pack) throws IOException {
        return inspect(pack, -1, false, null);
    }

    static java.util.Set<Long> resumePrints(File pack, int expectedShaders) throws IOException {
        if (expectedShaders < 0) throw new IOException("invalid shader checkpoint");
        java.util.Set<Long> prints = new java.util.HashSet<>();
        inspect(pack, expectedShaders, true, prints);
        return prints;
    }

    private static Info inspect(File pack, int prefixCount, boolean trim, java.util.Set<Long> prints) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(pack, trim ? "rw" : "r")) {
            long length = f.length();
            byte[] head = new byte[16];
            if (length < 12 || length > MAX_BYTES) throw new IOException("shader pack must be between 12 bytes and 1 GiB");
            f.readFully(head, 0, 12);
            ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            if (!new String(head, 0, 4, StandardCharsets.US_ASCII).equals("RSPK") || b.getInt(4) != 1)
                throw new IOException("not a version 1 RSPK shader pack");
            long declared = b.getInt(8) & 0xFFFFFFFFL;
            long count = prefixCount < 0 ? declared : prefixCount;
            if (prefixCount < -1 || (prefixCount == -1 && count == 0) || count > declared
                    || count > (length - 12) / (16 + CONTROL))
                throw new IOException("invalid shader count");
            byte[] control = new byte[CONTROL];
            ByteBuffer c = ByteBuffer.wrap(control).order(ByteOrder.LITTLE_ENDIAN);
            Info info = new Info();
            long at = 12;
            for (long k = 0; k < count; k++) {
                if (at + 16 + CONTROL > length) throw new IOException("truncated shader record");
                f.seek(at);
                f.readFully(head);
                long print = b.getLong(0);
                int stage = b.getInt(8);
                long size = b.getInt(12) & 0xFFFFFFFFL;
                at += 16 + CONTROL + size;
                if (print == 0 || stage < 0 || stage > 5 || size == 0 || size > MAX_CODE || at > length)
                    throw new IOException("invalid shader record (nonzero print, stage 0-5, code at most 16 MiB)");
                if (prints != null && !prints.add(print)) throw new IOException("duplicate shader print in checkpoint");
                f.readFully(control);
                long begin = c.getInt(0x700) & 0xFFFFFFFFL, end = c.getInt(0x704) & 0xFFFFFFFFL;
                if (c.getInt(0) != 0x98761234 || c.getInt(0x714) != stage
                        || begin == 0 || begin > size || (end != 0 && (end < begin || end > size)))
                    throw new IOException("invalid shader control section or code/constant bounds");
                info.shaders++;
                if (stage == 5) {
                    info.computes++;
                    if (size >= WARM_MIN) info.warm++;
                }
            }
            if (trim) {
                f.setLength(at);
                f.seek(8);
                f.writeInt(Integer.reverseBytes((int) count));
                info.bytes = at;
            } else {
                info.bytes = length;
                if (at != length) throw new IOException("extra bytes after the last shader record");
            }
            return info;
        }
    }

    static Info installed(File data) {
        File pack = new File(data, NAME);
        return pack.isFile() ? read(pack) : null;
    }

    // How many of the pack's shaders earlier sessions already built
    static long done(File data) {
        return new File(data, DONE).length() / 8;
    }

    static String describe(Info i) {
        return String.format(Locale.ROOT, "%d shaders (%.0f MB), %d for the warm-up", i.shaders, i.bytes / 1048576.0, i.warm);
    }

    // The picked file (a .pack, or a zip with one in it) as <data>/rise_shaders.pack, once it reads as a whole pack.
    // The warm-up's progress starts over with a new pack: what it built stays in the SPIR-V cache either way.
    static String install(ContentResolver cr, Uri uri, File data) throws IOException {
        try (InputStream raw = cr.openInputStream(uri)) {
            if (raw == null) throw new IOException("can't open the file");
            return install(raw, data);
        }
    }

    static synchronized String install(InputStream raw, File data) throws IOException {
        File temp = new File(data, NAME + ".import");
        try {
            try (InputStream in = new BufferedInputStream(raw)) {
                in.mark(4);
                byte[] magic = new byte[4];
                int n = 0;
                while (n < magic.length) {
                    int got = in.read(magic, n, magic.length - n);
                    if (got < 0) break;
                    n += got;
                }
                in.reset();
                if (n == 4 && magic[0] == 'P' && magic[1] == 'K') {
                    ZipInputStream zip = new ZipInputStream(in);
                    ZipEntry e;
                    while ((e = zip.getNextEntry()) != null && (e.isDirectory() || !e.getName().toLowerCase(Locale.ROOT).endsWith(".pack"))) {}
                    if (e == null) throw new IOException("no .pack file in that zip");
                    copyPack(zip, temp);
                } else {
                    copyPack(in, temp);
                }
            }
            return describe(activate(temp, data)) + ". The warm-up starts after the next start.";
        } finally {
            temp.delete();
        }
    }

    static synchronized Info activate(File verifiedStagingFile, File data) throws IOException {
        Info info = inspect(verifiedStagingFile);
        if (info.warm == 0) throw new IOException("that pack has no compute shaders to warm up");
        Files.move(verifiedStagingFile.toPath(), new File(data, NAME).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        new File(data, DONE).delete();
        new File(verifiedStagingFile.getPath() + ".state").delete();
        return info;
    }

    private static void copyPack(InputStream in, File target) throws IOException {
        try (java.io.OutputStream out = Files.newOutputStream(target.toPath())) {
            byte[] bytes = new byte[65536];
            long total = 0;
            int n;
            while ((n = in.read(bytes)) != -1) {
                total += n;
                if (total > MAX_BYTES) throw new IOException("shader pack exceeds the 1 GiB limit");
                out.write(bytes, 0, n);
            }
        }
    }

    static boolean remove(File data) {
        new File(data, DONE).delete();
        return new File(data, NAME).delete();
    }
}
