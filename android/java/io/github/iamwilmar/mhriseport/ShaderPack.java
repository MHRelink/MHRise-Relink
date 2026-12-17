package io.github.iamwilmar.mhriseport;

import android.content.ContentResolver;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

// The shader pack the warm-up reads (runtime/src/nnsdk/nvn/program.cpp, warmup_loop): <data>/rise_shaders.pack, the
// game's shaders as tools/rise_shader_pack.py takes them out of the game's own files. "RSPK", version 1 and the count,
// then one record per variant: code print (8 bytes), stage (4: 5 is compute), code size (4), control (0x880 bytes),
// and code. Settings → Memory and shaders adds one (the .pack, or a zip with it) or removes it.
final class ShaderPack {
    private ShaderPack() {}

    static final String MAGIC = "RSPK", NAME = "rise_shaders.pack", DONE = "spirv_warm.done";
    static final int VERSION = 1, CONTROL = 0x880, WARM_MIN = 8 << 10;  // (as the warm-up: computes from 8 KB)
    static final long MAX_BYTES = 1L << 30;
    static final int MAX_CODE = 16 << 20;

    // The picker and builder run on workers. A UI action must not wait on a multi-GB backup.
    private static final ReentrantLock operation = new ReentrantLock();
    private static volatile File appFiles;

    static void init(File filesDir) { appFiles = filesDir; }

    static final class Info {
        int shaders, computes, warm;  // warm: large computes only, for quick mode
        final int[] stages = new int[6];  // RSPK order, not Vulkan order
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

    interface Source {
        void read(File file, Record record) throws IOException;
    }

    interface Record {
        void visit(RandomAccessFile file, long codeAt, long print, byte[] control, int size, int stage) throws IOException;
    }

    static Info inspect(File pack) throws IOException {
        return inspect(pack, -1, null);
    }

    static Set<Long> resumeVariants(File pack, int expectedShaders) throws IOException {
        if (expectedShaders < 0) throw new IOException("invalid shader checkpoint");
        RiseOptionalModules.ShaderPackVariantSupport support = RiseOptionalModules.shaderPackVariantSupport();
        if (support == null) throw new IOException("shader pack variant module is unavailable");
        Set<Long> variants = new HashSet<>();
        inspect(pack, expectedShaders, (f, at, print, control, size, stage) -> {
            if (!variants.add(support.fromPack(print, f, at, control, size, stage)))
                throw new IOException("duplicate shader variant in checkpoint");
        });
        return variants;
    }

    static Set<Long> resumePrints(File pack, int expectedShaders) throws IOException {
        if (expectedShaders < 0) throw new IOException("invalid shader checkpoint");
        Set<Long> prints = new HashSet<>();
        inspect(pack, expectedShaders, (f, at, print, control, size, stage) -> {
            if (!prints.add(print)) throw new IOException("duplicate shader print in checkpoint");
        });
        return prints;
    }

    private static Info inspect(File pack, int prefixCount, Record record) throws IOException {
        boolean trim = prefixCount >= 0;  // Only builder checkpoints may have an unfinished tail.
        try (RandomAccessFile f = new RandomAccessFile(pack, trim ? "rw" : "r")) {
            long length = f.length();
            byte[] head = new byte[16];
            if (length < 12 || length > MAX_BYTES) throw new IOException("shader pack must be between 12 bytes and 1 GiB");
            f.readFully(head, 0, 12);
            ByteBuffer b = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            if (!new String(head, 0, 4, StandardCharsets.US_ASCII).equals(MAGIC) || b.getInt(4) != VERSION)
                throw new IOException("not a supported RSPK version 1 shader pack");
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
                if (at > length - 16L - CONTROL) throw new IOException("truncated shader record");
                f.seek(at);
                f.readFully(head);
                long print = b.getLong(0);
                int stage = b.getInt(8);
                long size = b.getInt(12) & 0xFFFFFFFFL;
                long codeAt = at + 16L + CONTROL;
                if (print == 0 || stage < 0 || stage > 5 || size == 0 || size > MAX_CODE || size > length - codeAt)
                    throw new IOException("invalid shader record (nonzero print, stage 0-5, code at most 16 MiB)");
                f.seek(at + 16);
                f.readFully(control);
                long begin = c.getInt(0x700) & 0xFFFFFFFFL, end = c.getInt(0x704) & 0xFFFFFFFFL;
                if (c.getInt(0) != 0x98761234 || c.getInt(0x714) != stage
                        || begin == 0 || begin > size || (end != 0 && (end < begin || end > size)))
                    throw new IOException("invalid shader control section or code/constant bounds");
                if (record != null) record.visit(f, codeAt, print, control, (int) size, stage);
                at = codeAt + size;
                info.shaders++;
                info.stages[stage]++;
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

    // Relink's old done file is headerless. WARMDON2 has an 8-byte marker, not a shader.
    static long done(File data) {
        File file = new ShaderCacheArchive(data, appFiles).source(DONE);
        if (!file.isFile()) return 0;
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            long records = in.length() / 8;
            return records > 0 && in.readLong() == 0x5741524d444f4e32L ? records - 1 : records;
        } catch (IOException e) { return 0; }
    }

    static String describe(Info i) {
        return String.format(Locale.ROOT, "%d shaders (%.1f MB): %d vertex, %d pixel, %d tess control, "
                        + "%d tess eval, %d geometry, %d compute", i.shaders, i.bytes / 1048576.0,
                i.stages[0], i.stages[1], i.stages[2], i.stages[3], i.stages[4], i.computes);
    }

    // Only the staging file is writable. Keep the existing record order; a duplicate import is a no-op.
    static int merge(File installed, File incoming, File stage) throws IOException {
        return merge(installed, incoming, stage, (file, record) -> inspect(file, -1, record));
    }

    static int merge(File installed, File incoming, File stage, Source source) throws IOException {
        Set<Long> seen = new HashSet<>();
        byte[] chunk = new byte[64 << 10];
        RiseOptionalModules.ShaderPackVariantSupport support = RiseOptionalModules.shaderPackVariantSupport();
        if (stage.exists() && stage.length() != 0) throw new IOException("shader staging file is not empty");
        try (RandomAccessFile out = new RandomAccessFile(stage, "rw")) {
            out.writeBytes(MAGIC);
            out.writeInt(Integer.reverseBytes(VERSION));
            out.writeInt(0);
            final int[] records = {0}, added = {0};
            Record appendExisting = (f, codeAt, print, control, size, shaderStage) -> {
                long variant = support != null ? support.fromPack(print, f, codeAt, control, size, shaderStage)
                        : importedVariant(f, codeAt, print, control, chunk);
                seen.add(variant); // Preserve every installed record and its order, including legacy duplicates.
                copyRecord(f, codeAt, size, out, chunk, records);
            };
            Record appendIncoming = (f, codeAt, print, control, size, shaderStage) -> {
                long variant = support != null ? support.fromPack(print, f, codeAt, control, size, shaderStage)
                        : importedVariant(f, codeAt, print, control, chunk);
                if (!seen.add(variant)) return;
                copyRecord(f, codeAt, size, out, chunk, records);
                added[0]++;
            };
            if (installed.exists()) inspect(installed, -1, appendExisting);
            source.read(incoming, appendIncoming);
            out.seek(8);
            out.writeInt(Integer.reverseBytes(records[0]));
            return added[0];
        }
    }

    private static void copyRecord(RandomAccessFile input, long codeAt, int codeSize, RandomAccessFile output,
                                   byte[] chunk, int[] records) throws IOException {
        int length = 16 + CONTROL + codeSize;
        if (output.getFilePointer() > MAX_BYTES - length) throw new IOException("merged pack exceeds the 1 GiB limit");
        input.seek(codeAt - 16 - CONTROL);
        while (length > 0) {
            int n = Math.min(length, chunk.length);
            input.readFully(chunk, 0, n);
            output.write(chunk, 0, n);
            length -= n;
        }
        records[0]++;
    }

    // Removing the optional builder keeps its print-only checkpoint behavior, but must not collapse
    // other people's RSPK variants on import. The control/constant bounds were checked by inspect.
    private static long importedVariant(RandomAccessFile f, long codeAt, long hash, byte[] control, byte[] chunk)
            throws IOException {
        ByteBuffer b = ByteBuffer.wrap(control).order(ByteOrder.LITTLE_ENDIAN);
        int begin = b.getInt(0x700), end = b.getInt(0x704), remaining = end == 0 ? 0 : end - begin;
        if (remaining < 0) throw new IOException("invalid shader constant bounds");
        f.seek(codeAt + begin);
        while (remaining > 0) {
            int n = Math.min(remaining, chunk.length);
            f.readFully(chunk, 0, n);
            for (int i = 0; i < n; i++) hash = (hash ^ (chunk[i] & 255)) * 0x100000001b3L;
            remaining -= n;
        }
        for (byte value : control) hash = (hash ^ (value & 255)) * 0x100000001b3L;
        return hash;
    }

    static long cacheBytes(File data) { return new ShaderCacheArchive(data, appFiles).cacheBytes(); }

    static boolean clearCache(File data) {
        if (!operation.tryLock()) return false;
        try { return new ShaderCacheArchive(data, appFiles).clearCache(); }
        finally { operation.unlock(); }
    }

    static String install(ContentResolver cr, Uri uri, File data) throws IOException {
        try (InputStream raw = cr.openInputStream(uri)) {
            if (raw == null) throw new IOException("can't open the file");
            return install(raw, data);
        }
    }

    static String install(InputStream raw, File data) throws IOException {
        if (!operation.tryLock()) throw new IOException("shader files are busy");
        try { return new ShaderCacheArchive(data, appFiles).install(raw); }
        finally { operation.unlock(); }
    }

    static String export(ContentResolver cr, Uri uri, File data) throws IOException {
        if (!operation.tryLock()) throw new IOException("shader files are busy");
        try (OutputStream out = cr.openOutputStream(uri, "wt")) {
            if (out == null) throw new IOException("can't write there");
            return new ShaderCacheArchive(data, appFiles).export(out);
        } finally { operation.unlock(); }
    }

    static Info activate(File verifiedStagingFile, File data) throws IOException {
        if (!operation.tryLock()) throw new IOException("shader files are busy");
        try {
            File target = new File(data, NAME);
            if (data == null || !Files.isDirectory(data.toPath(), LinkOption.NOFOLLOW_LINKS)
                    || !Files.isRegularFile(verifiedStagingFile.toPath(), LinkOption.NOFOLLOW_LINKS)
                    || !Files.isSameFile(verifiedStagingFile.getAbsoluteFile().getParentFile().toPath(), data.toPath())
                    || (target.exists() && Files.isSameFile(verifiedStagingFile.toPath(), target.toPath())))
                throw new IOException("invalid shader staging file");
            Info info = inspect(verifiedStagingFile);
            Files.move(verifiedStagingFile.toPath(), target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            new ShaderCacheArchive(data, appFiles).resetDone();
            new File(verifiedStagingFile.getPath() + ".state").delete();
            return info;
        } finally { operation.unlock(); }
    }

    static boolean remove(File data) {
        if (!operation.tryLock()) return false;
        try {
            if (!new File(data, NAME).delete()) return false;
            new ShaderCacheArchive(data, appFiles).resetDone();
            return true;
        } finally { operation.unlock(); }
    }
}
