package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Expose complete, verified RSPJ frames to the portable RSPK exporter. */
final class RuntimeShaderJournal implements ShaderPack.Source {
    private static final long OFFSET = 0xcbf29ce484222325L;

    private static long fnv(long hash, byte[] bytes, int length) {
        for (int i = 0; i < length; ++i) hash = (hash ^ (bytes[i] & 255)) * 0x100000001b3L;
        return hash;
    }

    @Override public void read(File file, ShaderPack.Record record) throws IOException {
        try (RandomAccessFile f = new RandomAccessFile(file, "r")) {
            long bound = f.length();
            if (bound < 12 || bound > ShaderPack.MAX_BYTES || f.readInt() != 0x5253504a
                    || Integer.reverseBytes(f.readInt()) != 1 || f.readInt() != 0) return;
            byte[] meta = new byte[16], control = new byte[ShaderPack.CONTROL], chunk = new byte[64 << 10];
            ByteBuffer m = ByteBuffer.wrap(meta).order(ByteOrder.LITTLE_ENDIAN);
            ByteBuffer c = ByteBuffer.wrap(control).order(ByteOrder.LITTLE_ENDIAN);
            int prefix = meta.length + control.length;
            for (long at = 12; at <= bound - 12;) {
                f.seek(at);
                int length = Integer.reverseBytes(f.readInt());
                if (length <= prefix || length > prefix + ShaderPack.MAX_CODE || length > bound - at - 12) break;
                at += 12L + length;
                f.readFully(meta);
                f.readFully(control);
                long print = m.getLong(0), codeAt = f.getFilePointer();
                int stage = m.getInt(8), size = m.getInt(12), begin = c.getInt(0x700), end = c.getInt(0x704);
                if (size != length - prefix || print == 0 || stage < 0 || stage > 5 || c.getInt(0) != 0x98761234
                        || stage != c.getInt(0x714) || begin <= 0 || begin > size
                        || (end != 0 && (end < begin || end > size))) continue;
                long hash = fnv(fnv(OFFSET, meta, meta.length), control, control.length), codeHash = OFFSET;
                for (int pos = 0; pos < size;) {
                    int n = Math.min(chunk.length, size - pos);
                    f.readFully(chunk, 0, n);
                    hash = fnv(hash, chunk, n);
                    if (pos < begin) codeHash = fnv(codeHash, chunk, Math.min(begin - pos, n));
                    pos += n;
                }
                if (print == codeHash && hash == Long.reverseBytes(f.readLong()))
                    record.visit(f, codeAt, print, control, size, stage);
            }
        }
    }
}
