package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Switch PAK ordering is shared by ordinary Switch mods and converted PC resource mods.
final class ModPakSlots {
    static final String MARKER = ".rise-pc-loose";
    static final String LUA_ORDER = ".rise-lua-order";
    private static final Pattern PATCH = Pattern.compile("re_chunk_000\\.pak\\.patch_([0-9]{3})\\.pak", Pattern.CASE_INSENSITIVE);

    private ModPakSlots() {}

    static File romfs(File data) throws IOException {
        DumpScanner.Result config = DumpScanner.load(data);
        File root = config != null && config.romfs != null ? new File(config.romfs) : new File(data, "romfs");
        if (!new File(root, "re_chunk_000.pak").isFile())
            throw new IOException("Select the game's RomFS before importing PC mods");
        return root;
    }

    private static void reserve(File dir, BitSet slots) throws IOException {
        if (!dir.exists()) return;
        File[] files = dir.listFiles();
        if (files == null) throw new IOException("Cannot inspect patch numbers in " + dir);
        for (File file : files) {
            Matcher m = PATCH.matcher(file.getName());
            if (m.matches()) slots.set(Integer.parseInt(m.group(1)));
        }
    }

    static String name(int slot) throws IOException {
        if (slot > 999) throw new IOException("No free patch numbers");
        return String.format(Locale.ROOT, "re_chunk_000.pak.patch_%03d.pak", slot);
    }

    static int nextSlot(File data, File game) throws IOException {
        BitSet slots = new BitSet();
        reserve(game, slots);
        int first = Math.max(1, slots.length());
        for (ModFiles.Mod mod : ModFiles.list(data)) reserve(new File(mod.dir, "romfs"), slots);
        return slots.nextClearBit(first);
    }

    private static long order(File dir) throws IOException {
        File marker = new File(dir, MARKER);
        if (!marker.isFile()) marker = new File(dir, LUA_ORDER);
        String value = new String(Files.readAllBytes(marker.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw new IOException("Invalid PC mod order: " + dir);
        }
    }

    static long nextOrder(File data) throws IOException {
        long latest = 0;
        for (ModFiles.Mod mod : ModFiles.list(data))
            if (new File(mod.dir, MARKER).isFile() || new File(mod.dir, LUA_ORDER).isFile())
                latest = Math.max(latest, order(mod.dir));
        return Math.addExact(latest, 1);
    }

    static void prepareForLaunch(File data) throws IOException {
        List<File> managed = new ArrayList<>();
        BitSet occupied = new BitSet();
        for (ModFiles.Mod mod : ModFiles.list(data)) {
            File root = new File(mod.dir, "romfs");
            if (new File(mod.dir, MARKER).isFile()) {
                if (mod.on) managed.add(root);
            } else if (mod.on) reserve(root, occupied);
        }
        if (managed.isEmpty()) return;
        BitSet official = new BitSet();
        reserve(romfs(data), official);
        int slot = Math.max(1, official.length());
        Map<File, Long> order = new HashMap<>();
        for (File root : managed) order.put(root, order(root.getParentFile()));
        managed.sort(Comparator.comparingLong(order::get));
        for (File root : managed) {
            File[] paks = root.listFiles(f -> PATCH.matcher(f.getName()).matches());
            if (paks == null || paks.length != 1)
                throw new IOException("Expected one converted PAK in " + root);
            slot = occupied.nextClearBit(slot);
            File dest = new File(root, name(slot++));
            if (!paks[0].equals(dest)) Files.move(paks[0].toPath(), dest.toPath());
        }
    }
}
