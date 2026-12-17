package io.github.iamwilmar.mhriseport;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import me.zhanghai.android.libarchive.Archive;
import me.zhanghai.android.libarchive.ArchiveException;

// Port of the SDF scan in tools/rise_shader_pack.py. Only official RomFS PAKs are read.
final class GameShaderPackBuilder {
    private static final int MAX_ENTRIES = 600_000, MAX_SDF = 64 << 20;
    private static final int SDF = 0x00464453, CONTROL_MAGIC = 0x98761234;

    private static final int CHECKPOINT_INTERVAL = 1024, MAX_CHECKPOINT_BYTES = 128;
    private static final long CHECKPOINT_NS = 2_000_000_000L;

    static int buildResumable(List<File> folders, File target, BooleanSupplier cancel, IntConsumer progress) throws IOException {
        if (folders == null || folders.isEmpty()) throw new IOException("No base RomFS folder supplied");
        File installed = new File(target.getParentFile(), ShaderPack.NAME);
        if (ShaderPack.NAME.equalsIgnoreCase(target.getName()) || (target.exists() && installed.exists()
                && Files.isSameFile(target.toPath(), installed.toPath())))
            throw new IOException("Build into a staging file, not the installed shader pack");

        List<String> sources = new ArrayList<>();
        Map<Long, RisePak.Entry> files = new HashMap<>();
        int skippedDlc = 0;
        for (int i = 0; i < folders.size(); i++) {
            check(cancel);
            try {
                sources.add(indexFolder(folders.get(i), i > 0, files, cancel));
            } catch (InterruptedIOException cancelled) {
                throw cancelled;
            } catch (IOException | SecurityException invalid) {
                if (i == 0) throw invalid;
                skippedDlc++;
                System.err.println("[shader pack builder] Skipped DLC folder #" + i + ": " + invalid);
            }
        }
        List<RisePak.Entry> rows = new ArrayList<>(files.values());
        files.clear();
        rows.sort(Comparator.comparing((RisePak.Entry e) -> e.pak).thenComparingLong(e -> e.offset));
        String source = fingerprint(sources);
        check(cancel);
        File stateFile = new File(target.getPath() + ".state");
        Checkpoint checkpoint = readCheckpoint(stateFile);
        RiseOptionalModules.ShaderPackVariantSupport variantSupport = RiseOptionalModules.shaderPackVariantSupport();
        boolean variantMode = variantSupport != null;
        Set<Long> seen = new HashSet<>();
        boolean resumed = checkpoint != null && checkpoint.source.equals(source) && target.isFile()
                && checkpoint.rows <= rows.size();
        if (resumed) {
            try {
                seen = variantMode ? ShaderPack.resumeVariants(target, checkpoint.shaders)
                        : ShaderPack.resumePrints(target, checkpoint.shaders);
            } catch (IOException | RuntimeException invalidCheckpoint) {
                resumed = false;
            }
        }
        if (!resumed) {
            if (target.exists() && (!target.isFile() || !target.delete()))
                throw new IOException("Cannot replace incomplete shader pack");
            Files.deleteIfExists(stateFile.toPath());
            try (RandomAccessFile out = new RandomAccessFile(target, "rw")) {
                out.writeBytes(ShaderPack.MAGIC);
                out.writeInt(Integer.reverseBytes(ShaderPack.VERSION));
                out.writeInt(0);
                out.getFD().sync();
            }
            checkpoint = new Checkpoint(source, 0, 0, 0, variantMode);
            writeCheckpoint(stateFile, checkpoint);
        }
        int index = checkpoint.rows, skipped = checkpoint.skipped, lastPercent = -1;
        if (index > 0) progress.accept(lastPercent = (int) (100L * index / rows.size()));
        try (RandomAccessFile out = new RandomAccessFile(target, "rw"); PakReader reader = new PakReader()) {
            out.seek(out.length());
            long savedAt = System.nanoTime();
            while (index < rows.size()) {
                int before = seen.size();
                long start = 0;
                try {
                    check(cancel);
                    byte[] data;
                    try { data = reader.sdf(rows.get(index)); }
                    catch (IOException damagedOrUnsupported) { skipped++; data = null; }
                    if (data != null) {
                        start = out.getFilePointer();
                        writePrograms(data, out, seen, cancel, variantSupport);
                    }
                } catch (InterruptedIOException cancelled) {
                    // A single SDF can have already emitted several records when cancelled.
                    if (start != 0) out.setLength(start);
                    saveCheckpoint(out, stateFile, checkpoint, index, before, skipped);
                    throw cancelled;
                }
                index++;
                if (index == rows.size() || index - checkpoint.rows >= CHECKPOINT_INTERVAL
                        || System.nanoTime() - savedAt >= CHECKPOINT_NS) {
                    checkpoint = saveCheckpoint(out, stateFile, checkpoint, index, seen.size(), skipped);
                    savedAt = System.nanoTime();
                }
                int next = (int) (100L * index / rows.size());
                if (next != lastPercent) progress.accept(lastPercent = next);
            }
            if (seen.isEmpty()) throw new IOException("No eligible shaders found (" + skipped + " unreadable entries)");
        }
        check(cancel);
        return skipped + skippedDlc;
    }

    private static String indexFolder(File folder, boolean dlc, Map<Long, RisePak.Entry> files,
                                      BooleanSupplier cancel) throws IOException {
        if (folder == null || folder.getPath().trim().isEmpty()) throw new IOException("Empty PAK path");
        String name = dlc ? "re_dlc_000.pak" : "re_chunk_000.pak";
        String patch = java.util.regex.Pattern.quote(name) + "\\.patch_[0-9]{3}\\.pak";
        File[] found = folder.listFiles(f -> f.isFile() && (f.getName().equals(name) || f.getName().matches(patch)));
        if (found == null || found.length == 0) throw new IOException("Cannot find " + name);
        Arrays.sort(found);
        if (!found[0].getName().equals(name)) throw new IOException("Missing " + name);

        // A broken DLC patch must not leave earlier overrides in the base index.
        Map<Long, RisePak.Entry> index = dlc ? new HashMap<>() : files;
        StringBuilder identity = new StringBuilder();
        int total = files.size();
        for (File pak : found) {
            check(cancel);
            Map<Long, RisePak.Entry> entries = RisePak.entries(pak, MAX_ENTRIES);
            if (entries.isEmpty() && pak.getName().equals(name)) throw new IOException("Empty index in " + name);
            identity.append(pak.getCanonicalPath()).append('\0').append(pak.length()).append('\0')
                    .append(pak.lastModified()).append('\n');
            for (Map.Entry<Long, RisePak.Entry> row : entries.entrySet()) {
                if (index.put(row.getKey(), row.getValue()) == null && (!dlc || !files.containsKey(row.getKey())))
                    total++;
                if (total > MAX_ENTRIES) throw new IOException("Too many Rise PAK entries");
            }
        }
        if (dlc) files.putAll(index);
        return identity.toString();
    }

    private static Checkpoint saveCheckpoint(RandomAccessFile out, File stateFile, Checkpoint previous,
                                             int rows, int shaders, int skipped) throws IOException {
        if (rows == previous.rows) return previous;
        // The previous state still names a valid prefix until the new header and records are durable.
        if (shaders != previous.shaders) {
            long end = out.getFilePointer();
            out.seek(8);
            out.writeInt(Integer.reverseBytes(shaders));
            out.getFD().sync();
            out.seek(end);
        }
        Checkpoint next = new Checkpoint(previous.source, rows, shaders, skipped, previous.variantMode);
        writeCheckpoint(stateFile, next);
        return next;
    }

    // v3 includes all stages and small compute shaders; older variant checkpoints omit them.
    private static void writeCheckpoint(File path, Checkpoint checkpoint) throws IOException {
        File temp = new File(path.getPath() + ".tmp");
        if (temp.isFile() || Files.isSymbolicLink(temp.toPath())) Files.delete(temp.toPath());
        String version = checkpoint.variantMode ? "v3" : "v1";
        byte[] bytes = (version + "\nsource=" + checkpoint.source + "\nrows=" + checkpoint.rows + "\nshaders="
                + checkpoint.shaders + "\nskipped=" + checkpoint.skipped + "\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        try (FileOutputStream out = new FileOutputStream(temp)) {
            out.write(bytes);
            out.getFD().sync();
        }
        try {
            Files.move(temp.toPath(), path.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
            Files.move(temp.toPath(), path.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static Checkpoint readCheckpoint(File path) {
        boolean variantMode = RiseOptionalModules.shaderPackVariantSupport() != null;
        if (!path.isFile() || path.length() > MAX_CHECKPOINT_BYTES) return null;
        try {
            byte[] bytes = new byte[MAX_CHECKPOINT_BYTES + 1];
            int length = 0;
            try (InputStream in = Files.newInputStream(path.toPath())) {
                while (length < bytes.length) {
                    int count = in.read(bytes, length, bytes.length - length);
                    if (count < 0) break;
                    if (count == 0) {
                        int next = in.read();
                        if (next < 0) break;
                        bytes[length++] = (byte) next;
                    } else length += count;
                }
            }
            if (length > MAX_CHECKPOINT_BYTES || length == 0 || bytes[length - 1] != '\n') return null;
            String text = new String(bytes, 0, length, java.nio.charset.StandardCharsets.US_ASCII);
            String[] lines = text.split("\n");
            String expectedVersion = variantMode ? "v3" : "v1";
            if (lines.length != 5 || !expectedVersion.equals(lines[0]) || !lines[1].matches("source=[0-9a-f]{64}")
                    || !lines[2].matches("rows=(?:0|[1-9][0-9]{0,5})")
                    || !lines[3].matches("shaders=(?:0|[1-9][0-9]{0,9})")
                    || !lines[4].matches("skipped=(?:0|[1-9][0-9]{0,5})")) return null;
            int rows = Integer.parseInt(lines[2].substring(5));
            int shaders = Integer.parseInt(lines[3].substring(8));
            int skipped = Integer.parseInt(lines[4].substring(8));
            long maxShaders = (ShaderPack.MAX_BYTES - 12) / (16L + ShaderPack.CONTROL + (variantMode ? 1 : ShaderPack.WARM_MIN));
            if (rows > MAX_ENTRIES || skipped > rows || shaders > MAX_ENTRIES || shaders > maxShaders
                    || (rows == 0 && (shaders != 0 || skipped != 0))) return null;
            String source = lines[1].substring(7);
            if (!text.equals(expectedVersion + "\nsource=" + source + "\nrows=" + rows + "\nshaders=" + shaders
                    + "\nskipped=" + skipped + "\n")) return null;
            return new Checkpoint(source, rows, shaders, skipped, variantMode);
        } catch (IOException | RuntimeException invalid) {
            return null;
        }
    }

    // shortcut: identical path, size, and timestamp can hide changed PAK bytes; hash contents only if such a collision appears.
    private static String fingerprint(List<String> sources) throws IOException {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            for (String identity : sources) digest.update(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte b : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", b & 255));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static final class Checkpoint {
        final String source;
        final int rows, shaders, skipped;
        final boolean variantMode;
        Checkpoint(String source, int rows, int shaders, int skipped, boolean variantMode) {
            this.source = source; this.rows = rows; this.shaders = shaders; this.skipped = skipped;
            this.variantMode = variantMode;
        }
    }

    private static void check(BooleanSupplier cancel) throws InterruptedIOException {
        if (cancel.getAsBoolean()) throw new InterruptedIOException("Shader pack generation cancelled");
    }

    private static void writePrograms(byte[] data, RandomAccessFile out, Set<Long> seen,
                                      BooleanSupplier cancel, RiseOptionalModules.ShaderPackVariantSupport variantSupport)
            throws IOException {
        ByteBuffer b = RisePak.le(data);
        int ctrl = ShaderPack.CONTROL;
        for (int at = 8; at <= data.length - ctrl; at += 4) {
            if ((at & 0xffff) == 8) check(cancel);
            if (b.getInt(at) != CONTROL_MAGIC || b.getInt(at - 8) != ctrl) continue;
            int stage = b.getInt(at + 0x714);
            if (stage < 0 || stage > 5 || (variantSupport == null && stage != 5)) continue;
            int size = b.getInt(at - 4), begin = b.getInt(at + 0x700), end = b.getInt(at + 0x704);
            if (size < (variantSupport == null ? ShaderPack.WARM_MIN : 1)
                    || size > ShaderPack.MAX_CODE || size > data.length - at - ctrl
                    || begin <= 0 || begin > size || (end != 0 && (end < begin || end > size))) continue;
            long print = 0xcbf29ce484222325L;
            for (int i = at + ctrl; i < at + ctrl + begin; i++) {
                if ((i & 0xffff) == 0) check(cancel);
                print = (print ^ (data[i] & 255)) * 0x100000001b3L;
            }
            if (print == 0) continue;
            long identity = print;
            if (variantSupport != null) {
                try { identity = variantSupport.fromSdf(print, data, at, at + ctrl, size); }
                catch (IOException invalidBounds) { continue; }
            }
            if (seen.contains(identity)) continue;
            if (seen.size() >= MAX_ENTRIES || out.getFilePointer() > ShaderPack.MAX_BYTES - (16L + ctrl + size))
                throw new IOException("Shader pack exceeds the size limit");
            out.writeLong(Long.reverseBytes(print));
            out.writeInt(Integer.reverseBytes(stage));
            out.writeInt(Integer.reverseBytes(size));
            out.write(data, at, ctrl + size);
            seen.add(identity);
            at += ctrl + ((size + 3) & ~3) - 4;
        }
    }

    private static final class PakReader implements Closeable {
        private final byte[] tag = new byte[4], chunk = new byte[32 << 10];
        private final ByteBuffer input = ByteBuffer.allocateDirect(chunk.length), output = ByteBuffer.allocateDirect(chunk.length);
        private File pak;
        private RandomAccessFile file;
        private long left;

        byte[] sdf(RisePak.Entry e) throws IOException {
            if (e.size < tag.length) return null;
            int codec = (int) (e.flags & 15);
            if ((e.flags & 0x00ff0070L) != 0 || codec > 2) throw new IOException("Unsupported PAK entry");
            if (!e.pak.equals(pak)) {
                if (file != null) file.close();
                file = new RandomAccessFile(e.pak, "r");
                pak = e.pak;
            }
            file.seek(e.offset);
            left = e.packed;
            if (codec == 0) {
                if (e.size != e.packed) throw new IOException("Invalid stored PAK entry size");
                file.readFully(tag);
                byte[] data = body(e);
                if (data != null) file.readFully(data, tag.length, data.length - tag.length);
                return data;
            }
            if (codec == 1) {
                InputStream slice = new InputStream() {
                    @Override public int read(byte[] b, int off, int len) throws IOException {
                        if (len == 0) return 0;
                        if (left == 0) return -1;
                        int n = (int) Math.min(len, left);
                        file.readFully(b, off, n);
                        left -= n;
                        return n;
                    }
                    @Override public int read() throws IOException {
                        if (left == 0) return -1;
                        left--;
                        return file.readUnsignedByte();
                    }
                };
                // Android can close the inflater with the stream; an ended inflater cannot be reset.
                Inflater inflater = new Inflater(true);
                try (DataInputStream in = new DataInputStream(new InflaterInputStream(slice, inflater, 8192))) {
                    in.readFully(tag);
                    byte[] data = body(e);
                    if (data != null) {
                        in.readFully(data, tag.length, data.length - tag.length);
                        if (in.read() != -1) throw new IOException("PAK entry exceeds its declared size");
                    }
                    return data;
                } finally { inflater.end(); }
            }
            long a = Archive.readNew();
            try {
                Archive.readSupportFormatRaw(a);
                Archive.readSupportFilterZstd(a);
                Archive.readOpen(a, this, null, (handle, reader) -> reader.readChunk(), null);
                if (Archive.readNextHeader(a) == 0) throw new EOFException("Empty Zstandard entry");
                readData(a, tag, 0, tag.length);
                byte[] data = body(e);
                if (data != null) {
                    readData(a, data, tag.length, data.length - tag.length);
                    output.clear().limit(1);
                    Archive.readData(a, output);
                    if (output.position() != 0) throw new IOException("PAK entry exceeds its declared size");
                }
                return data;
            } finally { Archive.free(a); }
        }

        private byte[] body(RisePak.Entry e) throws IOException {
            if (RisePak.le(tag).getInt() != SDF) return null;
            if (e.size > MAX_SDF) throw new IOException("SDF entry exceeds scan limit");
            byte[] data = new byte[(int) e.size];
            System.arraycopy(tag, 0, data, 0, tag.length);
            return data;
        }

        private ByteBuffer readChunk() throws ArchiveException {
            int n = (int) Math.min(left, chunk.length);
            try { file.readFully(chunk, 0, n); }
            catch (IOException e) { throw new ArchiveException(Archive.ERRNO_FATAL, "Truncated PAK entry", e); }
            left -= n;
            input.clear();
            input.put(chunk, 0, n).flip();
            return input;
        }

        private void readData(long a, byte[] to, int at, int length) throws IOException {
            while (length > 0) {
                output.clear().limit(Math.min(output.capacity(), length));
                Archive.readData(a, output);
                int n = output.position();
                if (n == 0) throw new EOFException("Truncated Zstandard entry");
                output.flip();
                output.get(to, at, n);
                at += n;
                length -= n;
            }
        }

        @Override public void close() throws IOException {
            if (file != null) file.close();
        }
    }
}
