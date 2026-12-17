package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

// Frame captures and the report zip, shared by Debug → Bug report and the floating capture button.
final class BugReport {
    static final String DUMPS = "/storage/emulated/0/NieR-volcados";  // where the runtime saves captured frames
    static final String ZIP = "/storage/emulated/0/Download/mhrise-report.zip";

    private BugReport() {}

    // Clears the last capture and asks the runtime for the next frame (it deletes <data>/trazar once it's done).
    static void capture(File folder) {
        clearDir(new File(DUMPS));
        trigger(folder, "trazar", "completa");
    }

    // One-shot requests the runtime picks up and deletes (a capture, a GPU profile): plain files, not settings.
    static boolean trigger(File folder, String name, String content) {
        if (folder == null) return false;
        try {
            Files.write(new File(folder, name).toPath(), content.getBytes());
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    // Zips log.txt, the settings and the captured frame on a thread of its own; done gets the line to show the user,
    // on that thread.
    static boolean shouldIncludeLanDiagnostics(boolean moduleAvailable, boolean enabled) {
        return moduleAvailable && enabled;
    }

    static void save(File folder, Consumer<String> done) {
        save(folder, null, false, done);
    }

    static void save(File folder, boolean chinese, Consumer<String> done) {
        save(folder, null, chinese, done);
    }

    static void save(File folder, File appFiles, boolean chinese, Consumer<String> done) {
        save(folder, appFiles, false, chinese, done);
    }

    static void save(File folder, File appFiles, boolean includeLanDiagnostics, boolean chinese, Consumer<String> done) {
        new Thread(() -> {
            File out = new File(ZIP);
            String result;
            File temp = null;
            try {
                if (Files.isSymbolicLink(out.toPath())) throw new IOException("report destination is a symbolic link");
                temp = File.createTempFile("mhrise-report-", ".zip", out.getParentFile());
                try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(temp))) {
                    for (String name : new String[] {"log.txt", Ini.NAME, "game_settings.txt", "rutas.txt", "integer_textures.txt"})
                        if (folder != null) add(zip, new File(folder, name), name);
                    if (folder != null) add(zip, new File(folder, "log_prev.txt"), "log_prev.txt");
                    addLanDiagnostics(zip, appFiles, includeLanDiagnostics);
                    File[] dumps = new File(DUMPS).listFiles();
                    if (dumps != null)
                        for (File f : dumps) add(zip, f, "frame/" + f.getName());
                }
                Files.move(temp.toPath(), out.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                result = String.format(Locale.ROOT, chinese ? "报告已保存到 Download/mhrise-report.zip（%.1f MB）。" : "Report saved: Download/mhrise-report.zip (%.1f MB).",
                        out.length() / 1048576.0);
            } catch (IOException e) {
                result = (chinese ? "无法保存报告：" : "Couldn't save the report: ") + e.getMessage();
            } finally {
                if (temp != null) try { Files.deleteIfExists(temp.toPath()); } catch (IOException ignored) {}
            }
            done.accept(result);
        }, "Report").start();
    }

    static void addLanDiagnostics(ZipOutputStream zip, File appFiles, boolean include) throws IOException {
        if (appFiles == null || !include) return;
        for (String name : new String[] {"lan-diagnostics.log", "lan-diagnostics.log.1"})
            add(zip, new File(appFiles, name), name);
    }

    private static void add(ZipOutputStream zip, File f, String name) throws IOException {
        if (!Files.isRegularFile(f.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        try (InputStream in = Files.newInputStream(f.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            zip.putNextEntry(new ZipEntry(name));
            byte[] buffer = new byte[8192];
            for (int count; (count = in.read(buffer)) != -1;) zip.write(buffer, 0, count);
            zip.closeEntry();
        }
    }

    private static void clearDir(File dir) {
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) clearDir(f);
            f.delete();
        }
    }
}
