package io.github.iamwilmar.mhriseport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

final class Apk131AndroidShaderPackTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static byte[] pack(int stage, int codeSize) {
        ByteBuffer b = ByteBuffer.allocate(12 + 16 + 0x880 + codeSize).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[] {'R', 'S', 'P', 'K'}).putInt(1).putInt(1);
        b.putLong(123).putInt(stage).putInt(codeSize);
        b.putInt(28, 0x98761234);
        b.putInt(28 + 0x700, codeSize);
        b.putInt(28 + 0x704, codeSize);
        b.putInt(28 + 0x714, stage);
        return b.array();
    }

    private static byte[] zip(String entry, byte[] contents) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            zip.putNextEntry(new ZipEntry("README.txt"));
            zip.write(new byte[] {1});
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(contents);
            zip.closeEntry();
        }
        return bytes.toByteArray();
    }

    private static void reject(byte[] bytes, File data, byte[] preserved) throws IOException {
        try {
            ShaderPack.install(new ByteArrayInputStream(bytes), data);
            throw new AssertionError("Accepted invalid shader pack");
        } catch (IOException expected) {
            check(Arrays.equals(Files.readAllBytes(new File(data, ShaderPack.NAME).toPath()), preserved),
                    "A rejected import replaced the installed pack");
            check(!new File(data, ShaderPack.NAME + ".import").exists(), "Temporary import was left behind");
        }
    }

    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory(new File(args[0]).toPath(), "apk131-shaders-");
        try {
            File data = base.toFile();
            byte[] valid = pack(5, 8192);
            Files.write(base.resolve(ShaderPack.NAME), valid);
            ShaderPack.Info info = ShaderPack.installed(data);
            check(info != null && info.shaders == 1 && info.computes == 1 && info.warm == 1, "Valid pack metadata");
            byte[] badMagic = valid.clone(); badMagic[0] = 0;
            reject(badMagic, data, valid);
            byte[] badVersion = valid.clone(); badVersion[4] = 2;
            reject(badVersion, data, valid);
            byte[] zeroPrint = valid.clone();
            ByteBuffer.wrap(zeroPrint).order(ByteOrder.LITTLE_ENDIAN).putLong(12, 0);
            reject(zeroPrint, data, valid);
            reject(pack(6, 8192), data, valid);
            byte[] badControl = valid.clone(); badControl[28] = 0;
            reject(badControl, data, valid);
            byte[] badStage = valid.clone(); badStage[28 + 0x714] = 0;
            reject(badStage, data, valid);
            byte[] badBegin = valid.clone();
            ByteBuffer.wrap(badBegin).order(ByteOrder.LITTLE_ENDIAN).putInt(28 + 0x700, 0);
            reject(badBegin, data, valid);
            byte[] badEnd = valid.clone();
            ByteBuffer.wrap(badEnd).order(ByteOrder.LITTLE_ENDIAN).putInt(28 + 0x704, 8193);
            reject(badEnd, data, valid);
            byte[] hugeCode = valid.clone();
            ByteBuffer.wrap(hugeCode).order(ByteOrder.LITTLE_ENDIAN).putInt(24, (16 << 20) + 1);
            reject(hugeCode, data, valid);
            reject(Arrays.copyOf(valid, valid.length - 1), data, valid);
            reject(Arrays.copyOf(valid, valid.length + 1), data, valid);
            reject(pack(5, 8191), data, valid);
            reject(pack(0, 8192), data, valid);
            reject(zip("README.pack", new byte[0]), data, valid);
            try {
                ShaderPack.install(new java.io.FilterInputStream(new ByteArrayInputStream(valid)) {
                    private int reads;
                    @Override public int read(byte[] b, int offset, int length) throws IOException {
                        if (reads++ > 0) throw new IOException("interrupted import");
                        return super.read(b, offset, length);
                    }
                }, data);
                throw new AssertionError("Accepted interrupted input");
            } catch (IOException expected) {
                check(Arrays.equals(Files.readAllBytes(base.resolve(ShaderPack.NAME)), valid), "Interrupted import replaced pack");
                check(!base.resolve(ShaderPack.NAME + ".import").toFile().exists(), "Interrupted import left staging");
            }
            Files.write(base.resolve(ShaderPack.DONE), new byte[16]);
            check(ShaderPack.done(data) == 2, "Progress count");
            byte[] zipped = zip("nested/rise_shaders.pack", valid);
            ShaderPack.install(new ByteArrayInputStream(zipped) {
                @Override public synchronized int read(byte[] b, int offset, int length) {
                    return super.read(b, offset, Math.min(2, length));
                }
            }, data);
            check(!base.resolve(ShaderPack.DONE).toFile().exists(), "Successful import resets progress");
            check(Arrays.equals(Files.readAllBytes(base.resolve(ShaderPack.NAME)), valid), "ZIP pack contents");
            Files.write(base.resolve("spirv.bin"), new byte[] {7});
            check(ShaderPack.remove(data), "Remove installed pack");
            check(base.resolve("spirv.bin").toFile().isFile(), "Removing source pack deleted compiled cache");
            System.out.println("Apk131AndroidShaderPackTest OK");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(base)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator)
                    Files.deleteIfExists(path);
            }
        }
    }
}

