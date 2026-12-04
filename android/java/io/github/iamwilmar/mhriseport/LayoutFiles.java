package io.github.iamwilmar.mhriseport;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

// The touch layout as a file to keep or share (Settings → Touch controls → Export / Import layout): a .zip with
// layout.json (Controls.toJson) and images/<CONTROL>.png, the pictures given to buttons. And the pictures themselves:
// whatever image the player picks is made a PNG of at most 256 pixels a side in the app's own files.
final class LayoutFiles {
    private LayoutFiles() {}

    static final int MAX_SIDE = 256;
    static final int PRESET_COUNT = 20;
    private static final int MAX_ENTRY = 4 << 20;  // (a picture or the json: more than this isn't ours)

    // An image from the system's picker, made small enough for a button
    static Bitmap readImage(ContentResolver cr, Uri uri) throws IOException {
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        try (InputStream in = cr.openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, probe);
        }
        if (probe.outWidth <= 0 || probe.outHeight <= 0) throw new IOException("not an image");
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = 1;
        while (Math.max(probe.outWidth, probe.outHeight) / (o.inSampleSize * 2) >= MAX_SIDE) o.inSampleSize *= 2;
        Bitmap b;
        try (InputStream in = cr.openInputStream(uri)) {
            b = BitmapFactory.decodeStream(in, null, o);
        }
        if (b == null) throw new IOException("not an image");
        int side = Math.max(b.getWidth(), b.getHeight());
        if (side > MAX_SIDE) {
            float k = (float) MAX_SIDE / side;
            Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, Math.round(b.getWidth() * k)),
                    Math.max(1, Math.round(b.getHeight() * k)), true);
            if (small != b) b.recycle();
            b = small;
        }
        return b;
    }

    static void export(Controls cfg, ContentResolver cr, Uri uri) throws IOException {
        OutputStream os = cr.openOutputStream(uri, "w");
        if (os == null) throw new IOException("can't write there");
        try (ZipOutputStream zip = new ZipOutputStream(os)) {
            writeArchive(cfg, zip);
        }
    }

    static File presetFile(File filesDir, int slot) {
        if (slot < 1 || slot > PRESET_COUNT) throw new IllegalArgumentException("preset slot");
        return new File(new File(filesDir, "touch_layout_presets"), String.format(java.util.Locale.ROOT, "%02d.zip", slot));
    }

    static boolean hasPreset(File filesDir, int slot) { return presetFile(filesDir, slot).isFile(); }

    static String presetName(File filesDir, int slot) {
        File preset = presetFile(filesDir, slot);
        File nameFile = new File(preset.getParentFile(), preset.getName().replace(".zip", ".name"));
        if (!preset.isFile() || !nameFile.isFile()) return null;
        try {
            if (Files.size(nameFile.toPath()) > 128) return null;
            String name = new String(Files.readAllBytes(nameFile.toPath()), StandardCharsets.UTF_8).trim();
            return name.length() > 24 ? name.substring(0, 24) : name.isEmpty() ? null : name;
        } catch (IOException ignored) {
            return null;
        }
    }

    static void renamePreset(File filesDir, int slot, String value) throws IOException {
        File preset = presetFile(filesDir, slot);
        if (!preset.isFile()) throw new IOException("preset is empty");
        String name = value == null ? "" : value.trim();
        if (name.length() > 24) throw new IllegalArgumentException("preset name is too long");
        File nameFile = new File(preset.getParentFile(), preset.getName().replace(".zip", ".name"));
        if (name.isEmpty()) {
            Files.deleteIfExists(nameFile.toPath());
            return;
        }
        File temporary = new File(nameFile.getPath() + ".new");
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                out.write(name.getBytes(StandardCharsets.UTF_8));
                out.getFD().sync();
            }
            try {
                Files.move(temporary.toPath(), nameFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), nameFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    static void savePreset(Controls cfg, File filesDir, int slot) throws IOException {
        File target = presetFile(filesDir, slot);
        File directory = target.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("can't create preset folder");
        File temporary = new File(directory, target.getName() + ".new");
        try {
            try (FileOutputStream out = new FileOutputStream(temporary); ZipOutputStream zip = new ZipOutputStream(out)) {
                writeArchive(cfg, zip);
                zip.finish();
                zip.flush();
                out.getFD().sync();
            }
            try {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }

    static void loadPreset(Controls cfg, File filesDir, int slot) throws IOException {
        File preset = presetFile(filesDir, slot);
        if (!preset.isFile()) throw new IOException("preset is empty");
        importArchive(cfg, Files.newInputStream(preset.toPath()));
    }

    private static void writeArchive(Controls cfg, ZipOutputStream zip) throws IOException {
        zip.putNextEntry(new ZipEntry("layout.json"));
        try {
            zip.write(cfg.toJson().toString(2).getBytes(StandardCharsets.UTF_8));
        } catch (org.json.JSONException e) {
            throw new IOException(e.getMessage());
        }
        zip.closeEntry();
        for (Controls.Ctl c : Controls.Ctl.values()) {
            if (!cfg.image[c.ordinal()]) continue;
            zip.putNextEntry(new ZipEntry("images/" + c.name() + ".png"));
            zip.write(Files.readAllBytes(cfg.imageFile(c).toPath()));
            zip.closeEntry();
        }
        for (java.util.Map.Entry<String, byte[]> entry : cfg.optional().exportFiles().entrySet()) {
            if (!optionalPath(entry.getKey()) || entry.getValue().length > MAX_ENTRY) throw new IOException("invalid module asset");
            zip.putNextEntry(new ZipEntry("optional/" + entry.getKey()));
            zip.write(entry.getValue());
            zip.closeEntry();
        }
    }

    // Replaces the layout with the file's. Nothing changes if the file isn't a layout (the json is read first, the
    // pictures only once it was).
    static void importFrom(Controls cfg, ContentResolver cr, Uri uri) throws IOException {
        InputStream is = cr.openInputStream(uri);
        if (is == null) throw new IOException("can't read it");
        importArchive(cfg, is);
    }

    private static void importArchive(Controls cfg, InputStream is) throws IOException {
        String json = null;
        java.util.Map<String, byte[]> pictures = new java.util.HashMap<>();
        java.util.Map<String, byte[]> optional = new java.util.LinkedHashMap<>();
        int total = 0, count = 0;
        try (ZipInputStream zip = new ZipInputStream(is)) {
            for (ZipEntry e; (e = zip.getNextEntry()) != null;) {
                if (e.isDirectory()) continue;
                String name = e.getName();
                if (++count > 512) throw new IOException("too many layout entries");
                if (name.equals("layout.json")) {
                    json = new String(read(zip), StandardCharsets.UTF_8);
                } else if (name.startsWith("images/") && name.endsWith(".png")) {
                    String ctl = name.substring(7, name.length() - 4);
                    try {
                        Controls.Ctl.valueOf(ctl);  // (only our controls' names: nothing else is written)
                    } catch (IllegalArgumentException unknown) {
                        continue;
                    }
                    byte[] data = read(zip);
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    if (o.outWidth > 0 && o.outHeight > 0) pictures.put(ctl, data);
                } else if (name.startsWith("optional/") && optionalPath(name.substring(9))) {
                    byte[] data = read(zip);
                    total += data.length;
                    if (total > (32 << 20)) throw new IOException("module assets are too big");
                    optional.put(name.substring(9), data);
                }
            }
        }
        if (json == null) throw new IOException("no layout.json in it: not a layout file");
        try {
            org.json.JSONObject layout = new org.json.JSONObject(json);
            if (!"mhrise-touch-layout".equals(layout.optString("format"))) throw new org.json.JSONException("not a layout");
            layout.getJSONObject("controls");
            validatePictures(optional);
            cfg.optional().validateImport(layout.optJSONObject("optionalModules"), optional);
            cfg.fromJson(layout);
        } catch (org.json.JSONException e) {
            throw new IOException("not a layout file (" + e.getMessage() + ")");
        }
        File dir = cfg.imagesDir();
        dir.mkdirs();
        for (Controls.Ctl c : Controls.Ctl.values()) cfg.imageFile(c).delete();
        for (java.util.Map.Entry<String, byte[]> p : pictures.entrySet()) {
            File target = cfg.imageFile(Controls.Ctl.valueOf(p.getKey()));
            target.getParentFile().mkdirs();
            try (FileOutputStream out = new FileOutputStream(target)) {
                out.write(p.getValue());
            }
        }
        cfg.optional().importFiles(optional);
        cfg.mirrorOptionalImages();
        cfg.rescanImages();
    }

    static boolean optionalPath(String path) {
        return path != null && path.length() < 160 && path.matches("[A-Za-z0-9_/-]+\\.png")
                && !path.startsWith("/") && !path.contains("//") && !path.contains("..");
    }

    private static void validatePictures(java.util.Map<String, byte[]> files) throws IOException {
        for (java.util.Map.Entry<String, byte[]> entry : files.entrySet()) {
            byte[] bytes = entry.getValue();
            BitmapFactory.Options probe = new BitmapFactory.Options();
            probe.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(bytes, 0, bytes.length, probe);
            if (probe.outWidth <= 0 || probe.outWidth > MAX_SIDE || probe.outHeight <= 0 || probe.outHeight > MAX_SIDE)
                throw new IOException("invalid module image: " + entry.getKey());
            Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
            if (image == null) throw new IOException("invalid module image data: " + entry.getKey());
            image.recycle();
        }
    }

    private static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0;) {
            b.write(buf, 0, n);
            if (b.size() > MAX_ENTRY) throw new IOException("a file in it is too big");
        }
        return b.toByteArray();
    }
}
