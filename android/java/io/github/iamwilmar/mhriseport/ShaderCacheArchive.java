package io.github.iamwilmar.mhriseport;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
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
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

// RSPK is portable. Native translations and pipeline state are only restored from an
// authenticated backup made with this installation's private key, never from a plain zip.
final class ShaderCacheArchive {
    private static final String SPIRV = "spirv.bin", STATE = "pipelines_estado.bin", RECENT = "pipelines_recent.bin";
    private static final String RESUME = "shader_warmup.resume", AUTH = "shader_cache.hmac";
    private static final String[] FILES = {ShaderPack.NAME, SPIRV, STATE, RECENT};
    private static final String[] CLEAR = {SPIRV, SPIRV + ".prev", SPIRV + ".moving", ShaderPack.DONE,
            "spirv_warm.bad", "spirv_warm.inflight", "spirv_warm.suspect", "spirv_warm.kills", "spirv_warm.translator",
            "shader_warmup.quarantine", "shader_warmup.suspect"};
    private static final int KEY_VERSION = 6, PIPELINE_RECORD = 592;
    private final File data, files, privateDir, active;

    ShaderCacheArchive(File data, File appFiles) {
        this.data = data;
        files = appFiles;
        File dir = directory(files) ? new File(files, "shader_cache") : null;
        boolean usePrivate = dir != null && !new Ini(data).on("spirv_cache_in_data_folder");
        if (usePrivate && !dir.exists()) dir.mkdir();
        privateDir = directory(dir) ? dir : null;
        active = usePrivate && privateDir != null && privateDir.canWrite() ? privateDir : data;
    }

    private static boolean directory(File f) {
        return f != null && Files.isDirectory(f.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private static boolean regular(File f) {
        return Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    private File target(String name) {
        return new File(SPIRV.equals(name) || ShaderPack.DONE.equals(name) ? active : data, name);
    }

    // Until the runtime migrates an old cache, the only copy may still be in the game folder.
    File source(String name) {
        File current = target(name);
        return Files.notExists(current.toPath(), LinkOption.NOFOLLOW_LINKS) ? new File(data, name) : current;
    }

    long cacheBytes() {
        long bytes = 0;
        for (File dir : new File[]{data, privateDir}) {
            if (!directory(dir) || (dir == privateDir && dir.equals(data))) continue;
            for (String name : new String[]{SPIRV, SPIRV + ".prev"}) {
                File f = new File(dir, name);
                if (regular(f)) bytes += f.length();
            }
        }
        return bytes;
    }

    private static boolean delete(File dir, String name) {
        if (dir == null) return true;
        File f = new File(dir, name);
        return Files.notExists(f.toPath(), LinkOption.NOFOLLOW_LINKS) || (regular(f) && f.delete());
    }

    void resetDone() {
        delete(data, ShaderPack.DONE);
        delete(privateDir, ShaderPack.DONE);
    }

    private static File temp(File dir) throws IOException {
        if (!directory(dir)) throw new IOException("shader directory unavailable");
        return Files.createTempFile(dir.toPath(), ".shader-", ".tmp").toFile();
    }

    private static void replace(File stage, File dest) throws IOException {
        if (!regular(stage) || (!Files.notExists(dest.toPath(), LinkOption.NOFOLLOW_LINKS) && !regular(dest)))
            throw new IOException("unsafe shader file: " + dest.getName());
        Files.move(stage.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    // Absence means "migrate from shared storage" to the native reader. Publish an empty
    // private checkpoint even when the obsolete shared file could not be removed.
    private boolean clearResume() {
        File dir = files != null ? files : data;
        if (!directory(dir)) return false;
        File target = new File(dir, RESUME);
        File stage = null;
        try {
            stage = temp(dir);
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(stage)) { out.getFD().sync(); }
            replace(stage, target);
            return true;
        } catch (IOException e) {
            return false;
        } finally { if (stage != null) stage.delete(); }
    }

    boolean clearCache() {
        if (!directory(data)) return false;
        boolean ok = clearResume();
        for (String name : CLEAR) {
            ok &= delete(data, name);
            ok &= delete(privateDir, name);
        }
        return ok;
    }

    private static long limit(String name) throws IOException {
        switch (name) {
            case ShaderPack.NAME: return ShaderPack.MAX_BYTES;
            case SPIRV: return 16L << 30;
            case STATE: return 64L << 20;
            case RECENT: return 16 + 8000 * 8;
            case AUTH: return 32;
            default: throw new IOException("unexpected shader archive entry");
        }
    }

    // Key material is never taken from the archive or the user-selected game directory.
    private Mac authenticator(boolean create) throws IOException {
        if (!directory(files)) return null;
        File key = new File(files, ".shader-cache-backup-key");
        if (create && Files.notExists(key.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            byte[] secret = new byte[32];
            new SecureRandom().nextBytes(secret);
            Files.write(key.toPath(), secret, StandardOpenOption.CREATE_NEW);
        }
        if (!regular(key) || key.length() != 32) return null;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(Files.readAllBytes(key.toPath()), "HmacSHA256"));
            return mac;
        } catch (GeneralSecurityException e) { throw new IOException("shader backup authentication unavailable", e); }
    }

    // Fixed file order and a presence byte per slot bind both names and contents, including the pack.
    private static byte[] tag(Mac mac, Map<String, byte[]> hashes) {
        mac.update("rise-shaders-v1".getBytes(StandardCharsets.US_ASCII));
        for (String name : FILES) {
            byte[] digest = hashes.get(name);
            mac.update((byte) (digest == null ? 0 : 1));
            if (digest != null) mac.update(digest);
        }
        return mac.doFinal();
    }

    // Import counts actual inflated bytes, not the untrusted zip lengths. Export stops at
    // the snapshot length even if the running translator continues appending records.
    private static byte[] transfer(InputStream in, OutputStream out, String name, long snapshot, byte[] buf)
            throws IOException {
        MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); }
        catch (GeneralSecurityException e) { throw new IOException(e); }
        long max = limit(name), size = 0;
        while (snapshot < 0 || size < snapshot) {
            int n = in.read(buf, 0, snapshot < 0 ? buf.length : (int) Math.min(buf.length, snapshot - size));
            if (n < 0) break;
            size += n;
            if (size > max) throw new IOException(name + (ShaderPack.NAME.equals(name) ? " exceeds 1 GiB" : " too large"));
            hash.update(buf, 0, n);
            out.write(buf, 0, n);
        }
        if (snapshot >= 0 && size != snapshot) throw new IOException(name + " changed during export");
        return hash.digest();
    }

    // Match the little-endian runtime headers and record boundaries, not just the suffix.
    private static long nativeBuild(File file, String name, long length) throws IOException {
        boolean recent = RECENT.equals(name), spirv = SPIRV.equals(name);
        int header = recent ? 16 : 32;
        if (!regular(file) || length < header || length > limit(name)) throw new IOException("invalid " + name + " size");
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] bytes = new byte[32];
            ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
            in.readFully(bytes, 0, header);
            String magic = recent ? "VRECENT1" : spirv ? "NVSPIRV1" : "NVPIPES1";
            if (!magic.equals(new String(bytes, 0, 8, StandardCharsets.US_ASCII)) || (recent ? (length - 16) % 8 != 0
                    : b.getInt(8) != 1 || b.getLong(24) != 0 || b.getInt(12) != (spirv ? KEY_VERSION : PIPELINE_RECORD)))
                throw new IOException("incompatible " + name + " header");
            long build = b.getLong(recent ? 8 : 16);
            if (recent) return build;
            for (long at = header; at < length;) {
                in.seek(at);
                in.readFully(bytes, 0, 8);
                if (!spirv) {
                    if (length - at < PIPELINE_RECORD || b.getInt(0) != 0x54534550 || (b.getInt(4) & ~1) != 0)
                        throw new IOException("invalid pipeline record");
                    at += PIPELINE_RECORD;
                    continue;
                }
                long size = Integer.toUnsignedLong(b.getInt(4));
                if (b.getInt(0) != 0x52565053 || size < 140 || size > length - at - 32)
                    throw new IOException("invalid SPIR-V record");
                in.seek(at + 32);
                in.readFully(bytes, 0, 12);
                long words = Integer.toUnsignedLong(b.getInt(4));
                if (Integer.toUnsignedLong(b.getInt(0)) > 5 || words < 5 || 120 + 4 * words > size
                        || b.getInt(8) != 0x07230203) throw new IOException("invalid SPIR-V payload");
                in.seek(at + 40 + 4 * words);
                long resources = Integer.toUnsignedLong(Integer.reverseBytes(in.readInt()));
                if (120 + 4 * words + 72 * resources != size) throw new IOException("invalid SPIR-V resources");
                at += 32 + size;
            }
            return build;
        }
    }

    String export(OutputStream raw) throws IOException {
        if (!directory(data)) throw new IOException("game folder unavailable");
        Map<String, byte[]> hashes = new HashMap<>();
        byte[] buf = new byte[128 << 10];
        Mac mac = null;
        int skipped = 0;
        File snapshot = null;
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(raw))) {
            zip.setLevel(1);
            for (String name : FILES) {
                File f = source(name);
                if (name.equals(ShaderPack.NAME)) {
                    File journal = new File(data, "rise_shaders.runtime.rspj");
                    ShaderPack.Source capture = regular(journal) && journal.length() > 12
                            ? RiseOptionalModules.runtimeShaders() : null;
                    if (capture != null) {
                        if (!Files.notExists(f.toPath(), LinkOption.NOFOLLOW_LINKS) && !regular(f))
                            throw new IOException("unsafe installed shader pack");
                        snapshot = temp(data);
                        if (ShaderPack.merge(f, journal, snapshot, capture) > 0) f = snapshot;
                    }
                }
                if (!regular(f)) continue;
                long length = f.length();
                if (name.equals(ShaderPack.NAME)) {
                    length = ShaderPack.inspect(f).bytes;
                } else {
                    if (mac == null) mac = authenticator(true);
                    if (mac == null) { skipped++; continue; }
                    try { nativeBuild(f, name, length); }
                    catch (IOException incompatible) { skipped++; continue; }
                }
                zip.putNextEntry(new ZipEntry(name));
                try (InputStream in = Files.newInputStream(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                    hashes.put(name, transfer(in, zip, name, length, buf));
                }
                zip.closeEntry();
            }
            if (hashes.isEmpty()) throw new IOException("no valid shader files to export");
            if (mac != null) {
                zip.putNextEntry(new ZipEntry(AUTH));
                zip.write(tag(mac, hashes));
                zip.closeEntry();
            }
        } finally {
            if (snapshot != null) snapshot.delete();
        }
        return hashes.size() + " shader files exported" + (skipped == 0 ? "" : "; incompatible caches skipped: " + skipped);
    }

    String install(InputStream raw) throws IOException {
        if (!directory(data)) throw new IOException("game folder unavailable");
        Map<String, File> parts = new HashMap<>();
        Map<String, byte[]> hashes = new HashMap<>();
        List<File> temps = new ArrayList<>();
        byte[] buf = new byte[128 << 10];
        try (BufferedInputStream in = new BufferedInputStream(raw)) {
            in.mark(4);
            int first = in.read();
            in.reset();
            if (first == 'P') {
                try (ZipInputStream zip = new ZipInputStream(in)) {
                    ZipEntry entry;
                    while ((entry = zip.getNextEntry()) != null) {
                        String name = entry.getName();
                        if (entry.getSize() > limit(name) || parts.containsKey(name))
                            throw new IOException("duplicate or oversized shader archive entry");
                        File part = temp(target(name).getParentFile());
                        temps.add(part);
                        parts.put(name, part);
                        try (OutputStream out = Files.newOutputStream(part.toPath())) {
                            hashes.put(name, transfer(zip, out, name, -1, buf));
                        }
                    }
                }
            } else {
                if (first != 'R') throw new IOException("expected a shader pack or zip");
                File part = temp(data);
                temps.add(part);
                parts.put(ShaderPack.NAME, part);
                try (OutputStream out = Files.newOutputStream(part.toPath())) {
                    transfer(in, out, ShaderPack.NAME, -1, buf);
                }
            }

            File incoming = parts.remove(ShaderPack.NAME), auth = parts.remove(AUTH);
            File pack = new File(data, ShaderPack.NAME);
            long before = pack.exists() ? pack.length() : -1, modified = pack.lastModified();
            int added = 0, skipped = 0;
            File merged = null;
            ShaderPack.Info info = null;
            if (incoming != null) {
                if (!Files.notExists(pack.toPath(), LinkOption.NOFOLLOW_LINKS) && !regular(pack))
                    throw new IOException("unsafe installed shader pack");
                merged = temp(data);
                temps.add(merged);
                added = ShaderPack.merge(pack, incoming, merged);
                info = ShaderPack.inspect(merged);
            }
            if (!parts.isEmpty()) {
                Mac mac = authenticator(false);
                if (mac == null || auth == null || auth.length() != 32
                        || !MessageDigest.isEqual(tag(mac, hashes), Files.readAllBytes(auth.toPath()))) {
                    skipped = parts.size();
                    parts.clear();
                }
            }
            if (info == null && parts.isEmpty()) throw new IOException("no pack or authenticated shader cache");
            Long build = null;
            for (Map.Entry<String, File> e : parts.entrySet()) {
                String name = e.getKey();
                File part = e.getValue(), current = source(name);
                long id = nativeBuild(part, name, part.length());
                if ((build != null && build != id) || (current.exists() && nativeBuild(current, name, current.length()) != id))
                    throw new IOException("different shader translator build");
                build = id;
            }
            if (incoming != null && ((pack.exists() ? pack.length() : -1) != before || pack.lastModified() != modified))
                throw new IOException("installed shader pack changed during import");
            for (Map.Entry<String, File> e : parts.entrySet()) {
                replace(e.getValue(), target(e.getKey()));
                if (SPIRV.equals(e.getKey())) {
                    resetDone();
                    if (!clearResume()) throw new IOException("cache restored but could not reset shader progress");
                }
            }
            if (added > 0) {
                replace(merged, pack);
                resetDone();
            }
            String result = info == null ? "" : ShaderPack.describe(info) + "; " + added + " new";
            if (!parts.isEmpty()) result += (info == null ? "" : "; ") + parts.size() + " caches restored";
            if (skipped != 0) result += "; skipped " + skipped + " unauthenticated caches";
            return result;
        } finally {
            for (File file : temps) file.delete();
        }
    }
}
