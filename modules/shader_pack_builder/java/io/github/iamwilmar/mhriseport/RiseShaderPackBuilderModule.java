package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import android.app.AlertDialog;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.BiConsumer;

final class RiseShaderPackBuilderModule implements RiseOptionalModules.ShaderPackVariantSupport {
    private static final int CONTROL_SIZE = 0x880, MAX_CODE_SIZE = 16 << 20, CONTROL_MAGIC = 0x98761234;
    private static final long FNV_PRIME = 0x100000001b3L;

    @Override public long fromSdf(long print, byte[] data, int controlOffset, int codeOffset, int codeSize)
            throws IOException {
        if (data == null || controlOffset < 0 || controlOffset > data.length - CONTROL_SIZE || codeOffset < 0
                || codeSize <= 0 || codeSize > MAX_CODE_SIZE || codeOffset > data.length - codeSize)
            throw new IOException("invalid shader variant bounds");
        ByteBuffer control = ByteBuffer.wrap(data, controlOffset, CONTROL_SIZE).slice().order(ByteOrder.LITTLE_ENDIAN);
        long begin = control.getInt(0x700) & 0xffffffffL, end = control.getInt(0x704) & 0xffffffffL;
        if (control.getInt(0) != CONTROL_MAGIC || control.getInt(0x714) < 0 || control.getInt(0x714) > 5 || begin == 0 || begin > codeSize
                || (end != 0 && (end < begin || end > codeSize)))
            throw new IOException("invalid shader variant control or code bounds");
        long hash = print;
        if (end > begin) hash = fnv(hash, data, codeOffset + (int) begin, (int) (end - begin));
        return fnv(hash, data, controlOffset, CONTROL_SIZE);
    }

    @Override public long fromPack(long print, RandomAccessFile pack, long codeOffset, byte[] control, int codeSize,
                                   int stage) throws IOException {
        if (pack == null || control == null || control.length != CONTROL_SIZE || stage < 0 || stage > 5
                || codeOffset < 0 || codeSize <= 0 || codeSize > MAX_CODE_SIZE
                || codeOffset > pack.length() - codeSize)
            throw new IOException("invalid shader pack variant bounds");
        ByteBuffer fields = ByteBuffer.wrap(control).order(ByteOrder.LITTLE_ENDIAN);
        long begin = fields.getInt(0x700) & 0xffffffffL, end = fields.getInt(0x704) & 0xffffffffL;
        if (fields.getInt(0) != CONTROL_MAGIC || fields.getInt(0x714) != stage || begin == 0 || begin > codeSize
                || (end != 0 && (end < begin || end > codeSize)))
            throw new IOException("invalid shader pack variant control or code bounds");
        long hash = print;
        if (end > begin) {
            pack.seek(codeOffset + begin);
            byte[] chunk = new byte[Math.min(64 << 10, (int) (end - begin))];
            int remaining = (int) (end - begin);
            while (remaining > 0) {
                int count = Math.min(remaining, chunk.length);
                pack.readFully(chunk, 0, count);
                hash = fnv(hash, chunk, 0, count);
                remaining -= count;
            }
        }
        return fnv(hash, control, 0, CONTROL_SIZE);
    }

    private static long fnv(long hash, byte[] bytes, int offset, int length) {
        for (int i = offset, end = offset + length; i < end; i++) hash = (hash ^ (bytes[i] & 255)) * FNV_PRIME;
        return hash;
    }

    static void offer(Activity activity, File data, DumpScanner.Result game, boolean chinese,
                      BiConsumer<String, Runnable> add) {
        add.accept(chinese ? "从游戏生成着色器包" : "Build shader pack from game", () -> new AlertDialog.Builder(activity)
                .setTitle(chinese ? "生成着色器包" : "Build shader pack")
                .setMessage(chinese ? "扫描当前版本的 RomFS 与 DLC。中断后可续做；成功后替换着色器包，已编译缓存保留。"
                        : "Scan this game's RomFS and DLC. Interrupted scans can resume; a complete build replaces the pack and keeps the compiled cache.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> ShaderPackBuildDialog.build(activity, data, game, chinese, null))
                .show());
    }
}
