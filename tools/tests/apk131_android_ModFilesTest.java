package io.github.iamwilmar.mhriseport;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

// Compile into a separate test output placed before app classes on the host JVM classpath.
// Only archive transport is replaced: the production ModFiles import/routing/commit code runs unchanged.
final class Apk131AndroidModFilesTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static byte[] zip(Object... entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (int i = 0; i < entries.length; i += 2) {
                zip.putNextEntry(new ZipEntry((String) entries[i]));
                Object value = entries[i + 1];
                zip.write(value instanceof byte[] ? (byte[]) value : value.toString().getBytes("UTF-8"));
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }

    private static String install(byte[] archive, String name, File data) throws IOException {
        return ModFiles.importArchive(new ByteArrayInputStream(archive), name, data);
    }

    private static void reject(byte[] archive, File data, String message) throws IOException {
        int before = ModFiles.list(data).size();
        try {
            install(archive, "invalid.zip", data);
            throw new AssertionError("Accepted invalid mod");
        } catch (IOException expected) {
            check(expected.getMessage().contains(message), "Wrong error: " + expected.getMessage());
            check(ModFiles.list(data).size() == before, "Failed mod was partly committed");
        }
    }

    private static void rejectFile(File archive, File data, String message) throws IOException {
        int before = ModFiles.list(data).size();
        try (java.io.InputStream input = Files.newInputStream(archive.toPath())) {
            ModFiles.importArchive(input, archive.getName(), data);
            throw new AssertionError("Accepted invalid mod: " + archive);
        } catch (IOException expected) {
            check(expected.getMessage().contains(message), "Wrong file error: " + expected.getMessage());
            check(ModFiles.list(data).size() == before, "Failed file import was partly committed");
        }
    }

    public static void main(String[] args) throws Exception {
        Path base = Files.createTempDirectory(new File(args[0]).toPath(), "apk131-mods-");
        try {
            File data = base.toFile();
            ModFiles.setSharedRoot(null);
            byte[] quests = zip("SomeMod/quests/one.json", "{}", "SomeMod/quests/spawn/stage/stage1.json", "{}");
            install(quests, "quests.zip", data);
            File questMod = ModFiles.lastImported;
            check(new File(questMod, "reframework/quests/one.json").isFile(), "Bare quest layout");
            check(new File(questMod, "reframework/quests/spawn/stage/stage1.json").isFile(), "Custom spawn layout");
            check(new File(questMod, ModPakSlots.LUA_ORDER).isFile(), "Bare quest load order marker");
            check(ModFiles.lastImportScripts && !ModFiles.lastImportGameFiles, "Quest import classification");
            reject(zip("quests/same.json", "{}", "quests/SAME.json", "{}"), data, "Duplicate quest");
            reject(zip("plugins/example.dll", "windows"), data, "native x64 code cannot run on Android");
            reject(zip("Initializing Fix/RiseCharmEditorREF.dll", "MZ",
                    "Initializing Fix/languages/zh-cn.json", "{}"), data, "no portable script implementation");
            reject(zip("plugins/RiseQuestLoader.dll", "windows"), data, "built in");
            reject(zip("re_chunk_000.pak.patch_001.pak", "pc"), data, "RomFS");
            byte[] bundle = zip("resources.zip", zip("romfs/example.bin", "game"),
                    "lua.zip", zip("reframework/autorun/example.lua", "return true"),
                    "bad.zip", zip("example.dll", "windows"));
            String result = install(bundle, "bundle.zip", data);
            check(result.contains("Not added:") && result.contains("bad.zip"), "Per-mod failure report");
            check(ModFiles.list(data).size() == 3, "Independent mods in a bundle");
            check(ModFiles.lastImportGameFiles && ModFiles.lastImportScripts, "Bundle aggregates restart and reload needs");
            check(ModFiles.lastImported != null && ModFiles.lastImported.isDirectory(), "Last successful import retained");
            String overlay = "MHR Overlay/reframework/";
            install(zip(overlay + "autorun/MHR_Overlay.lua", "return true",
                    overlay + "data/MHR Overlay/languages/zh-cn.json", "{}",
                    overlay + "fonts/NotoSansSC-Bold.otf", "font"), "MHR Overlay.zip", data);
            File overlayMod = ModFiles.lastImported;
            check(new File(overlayMod, "reframework/autorun/MHR_Overlay.lua").isFile(), "Overlay Lua staged");
            check(new File(overlayMod, "reframework/data/MHR Overlay/languages/zh-cn.json").isFile(), "Overlay JSON staged");
            check(new File(overlayMod, "reframework/fonts/NotoSansSC-Bold.otf").isFile(), "Overlay OTF staged");
            check(ModFiles.scripts(overlayMod) && !ModFiles.gameFiles(overlayMod), "Overlay runtime compatibility classification");
            if (args.length > 1) {
                File overlayArchive = new File(args[1]);
                try (java.io.InputStream input = Files.newInputStream(overlayArchive.toPath())) {
                    ModFiles.importArchive(input, overlayArchive.getName(), data);
                }
                File installedOverlay = ModFiles.lastImported;
                check(new File(installedOverlay, "reframework/autorun/MHR_Overlay.lua").isFile(),
                        "Real Overlay entry script imported");
                check(new File(installedOverlay, "reframework/autorun/MHR_Overlay/UI/drawing.lua").isFile(),
                        "Real Overlay D2D script imported");
                check(new File(installedOverlay, "reframework/data/MHR Overlay/languages/zh-cn.json").isFile(),
                        "Real Overlay language data imported");
                check(new File(installedOverlay, "reframework/fonts/NotoSansSC-Bold.otf").isFile(),
                        "Real Overlay font imported");
            }
            if (args.length > 2)
                rejectFile(new File(args[2]), data, "no portable script implementation");
            byte[] deep = zip("reframework/autorun/deep.lua", "return true");
            for (int i = 0; i < 10; i++) deep = zip("nested.zip", deep);
            reject(deep, data, "nested too deeply");
            try (java.util.stream.Stream<Path> paths = Files.walk(base.resolve("mods"))) {
                check(paths.noneMatch(path -> path.getFileName().toString().startsWith(".import-")), "Import staging leak");
            }
            System.out.println("Apk131AndroidModFilesTest OK");
        } finally {
            ModFiles.setSharedRoot(null);
            try (java.util.stream.Stream<Path> paths = Files.walk(base)) {
                for (Path path : (Iterable<Path>) paths.sorted(Comparator.reverseOrder())::iterator)
                    Files.deleteIfExists(path);
            }
        }
    }
}

// JVM test fixture for deterministic generated ZIPs; libarchive's Android JNI is not under test here.
final class ModArchive {
    static Map<String, File> unpack(File archive, File staging) throws IOException {
        Map<String, File> files = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive.toPath()))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                if (entry.isDirectory()) continue;
                File target = new File(staging, "entry-" + files.size());
                Files.copy(zip, target.toPath());
                files.put(entry.getName(), target);
            }
        }
        if (files.isEmpty()) throw new IOException("Empty test ZIP");
        return files;
    }

    static Map<String, File> unpack(File archive, File staging, long maxBytes) throws IOException {
        return unpack(archive, staging);
    }

    static void zstd(File input, File output) throws IOException {
        throw new IOException("Zstandard is outside this test's generated ZIP inputs");
    }

    static byte[] zstdPrefix(File file, int count) throws IOException {
        throw new IOException("Zstandard is outside this test's generated ZIP inputs");
    }
}

