package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

// Optional launch-time mirror for Android's <data>/natives tree. Removing this module leaves startup unchanged.
final class LooseNatives {
    static final String SWITCH_MOD = "00 Loose natives (Switch)";
    static final String PC_MOD = "00 Loose natives (PC)";
    private static final String SWITCH_MARKER = ".loose-natives-switch-owner";
    private static final String SWITCH_MANIFEST = ".loose-natives.manifest";
    private static final String PC_MARKER = ModPakSlots.MARKER;
    private static final String PC_SIGNATURE = ".loose-natives-pc.sig";
    private static final String SWITCH_MARKER_VALUE = "loose-natives-switch-v1\n";
    private static final String MANIFEST_HEADER = "loose-natives-switch-v1";
    private static final String PC_SIGNATURE_HEADER = "loose-natives-pc-v1";
    private static final Pattern HASH = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern PAK = Pattern.compile("re_chunk_000\\.pak\\.patch_[0-9]{3}\\.pak", Pattern.CASE_INSENSITIVE);

    interface Converter {
        PcModConversion.Result convert(Map<String, File> files, File data, File work, File staged) throws IOException;
    }

    private LooseNatives() {}

    static String sync(File data) throws IOException {
        return sync(data, (files, folder, work, staged) ->
                PcModConversion.convert(files, Collections.emptyList(), folder, work, staged));
    }

    // Converter injection exercises failure handling without requiring game assets in unit tests.
    static String sync(File data, Converter converter) throws IOException {
        synchronized (ModFiles.class) {
            try {
                return syncMirrors(data, converter);
            } finally {
                ModFiles.done();
            }
        }
    }

    private static String syncMirrors(File data, Converter converter) throws IOException {
        if (data == null) return null;
        Map<String, File> switchFiles = new TreeMap<>();
        Map<String, File> pcFiles = new TreeMap<>();
        scan(data, switchFiles, pcFiles);

        File modsFile = ModFiles.modsDir(data);
        if (modsFile == null || !ModFiles.selectProfileRoot(data).getAbsoluteFile().equals(modsFile.getAbsoluteFile()))
            throw new IOException("The active mods directory belongs to a different profile");
        if (switchFiles.isEmpty() && pcFiles.isEmpty() && Files.notExists(modsFile.toPath(), LinkOption.NOFOLLOW_LINKS))
            return null;
        Path mods = ensureDirectory(modsFile.toPath());
        List<String> results = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        try {
            String result = syncSwitch(data, mods, switchFiles);
            if (result != null) results.add(result);
        } catch (IOException | RuntimeException error) {
            failures.add("Switch: " + message(error));
        }
        try {
            String result = syncPc(data, mods, pcFiles, converter);
            if (result != null) results.add(result);
        } catch (IOException | RuntimeException error) {
            failures.add("PC: " + message(error));
        }
        if (!failures.isEmpty()) {
            String detail = String.join("; ", failures);
            if (!results.isEmpty()) detail += " (" + String.join("; ", results) + ")";
            throw new IOException("Loose natives sync incomplete: " + detail);
        }
        return results.isEmpty() ? null : "Loose natives: " + String.join("; ", results);
    }

    private static String message(Throwable error) {
        String text = error.getMessage();
        return text == null || text.trim().isEmpty() ? error.getClass().getSimpleName() : text;
    }

    // Only a complete listing can establish absence. File.isDirectory() also returns false on access failures.
    private static void scan(File data, Map<String, File> switchFiles, Map<String, File> pcFiles) throws IOException {
        if (!Files.readAttributes(data.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory())
            throw new IOException("Unsafe data directory");
        Path match = null;
        try (DirectoryStream<Path> children = Files.newDirectoryStream(data.toPath())) {
            for (Path child : children) {
                if (!child.getFileName().toString().equalsIgnoreCase("natives")) continue;
                if (!Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory())
                    throw new IOException("Unsafe natives source");
                if (match != null) throw new IOException("More than one natives folder was found");
                match = child;
            }
        }
        if (match != null) {
            ModFiles.step("Scanning natives", -1);
            collect(match, match, switchFiles, pcFiles);
        }
    }

    private static void collect(Path root, Path current, Map<String, File> switchFiles, Map<String, File> pcFiles)
            throws IOException {
        List<Path> children = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(current)) {
            for (Path entry : entries) children.add(entry);
        }
        children.sort(Comparator.comparing(p -> p.getFileName().toString().toLowerCase(Locale.ROOT)));
        for (Path child : children) {
            String name = child.getFileName().toString();
            if (name.startsWith(".") || name.equalsIgnoreCase("desktop.ini") || name.equalsIgnoreCase("Thumbs.db")) continue;
            if (Files.isSymbolicLink(child)) throw new IOException("Symbolic links are not supported in natives: " + child);
            BasicFileAttributes attributes = Files.readAttributes(child, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isDirectory()) {
                collect(root, child, switchFiles, pcFiles);
            } else if (current.equals(root) && (name.equalsIgnoreCase("STM") || name.equalsIgnoreCase("NSW"))) {
                throw new IOException("Expected a natives directory: " + child);
            } else if (attributes.isRegularFile() && Files.isReadable(child)) {
                String relative = root.relativize(child).toString().replace(File.separatorChar, '/');
                validateRelative(relative);
                String lower = relative.toLowerCase(Locale.ROOT);
                if (lower.startsWith("stm/")) addUnique(pcFiles, relative.substring(4), child.toFile());
                else if (lower.startsWith("nsw/")) addUnique(switchFiles, relative.substring(4), child.toFile());
                else addUnique(switchFiles, relative, child.toFile());
            } else throw new IOException("Unreadable or unsupported natives entry: " + child);
        }
    }

    private static void addUnique(Map<String, File> files, String relative, File source) throws IOException {
        validateRelative(relative);
        String key = relative.toLowerCase(Locale.ROOT);
        for (String existing : files.keySet())
            if (existing.toLowerCase(Locale.ROOT).equals(key))
                throw new IOException("Case-insensitive duplicate natives path: " + relative);
        files.put(relative, source);
    }

    private static Path ensureDirectory(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(path) || !Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Not a safe directory: " + path);
        } else Files.createDirectories(path);
        return path.toRealPath();
    }

    private static String syncSwitch(File data, Path mods, Map<String, File> files) throws IOException {
        ModPaths paths = findMod(mods, SWITCH_MOD);
        if (paths.disabled != null) return null;
        boolean exists = paths.enabled != null;
        Path target = exists ? paths.enabled : mods.resolve(SWITCH_MOD);
        if (exists && (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target)))
            throw new IOException("The Switch loose-natives name is already used by an unowned path");
        if (!exists && files.isEmpty()) return null;

        ModFiles.step("Checking Switch natives", -1);
        Map<String, String> before = exists ? readSwitchState(target) : Collections.emptyMap();
        if (files.isEmpty()) {
            verifySwitchRemoval(target, before);
            removeMirror(data, mods, target, false);
            return "Switch files gone, managed mod removed";
        }
        Path stage = createTempDirectory(mods, ".loose-natives-switch-stage-");
        boolean committed = false;
        int copied = 0, kept = 0, removed = 0, preserved = 0;
        Map<String, String> after = new TreeMap<>();
        try {
            if (exists) copyTreeContents(target, stage);
            else Files.write(stage.resolve(SWITCH_MARKER), SWITCH_MARKER_VALUE.getBytes(StandardCharsets.UTF_8));
            Path mirror = safeResolve(stage, "romfs/natives/NSW");
            Files.createDirectories(mirror);

            for (Map.Entry<String, File> entry : files.entrySet()) {
                int done = copied + kept + preserved;
                if (done % 50 == 0) ModFiles.step("Switch natives: " + done + " / " + files.size(), -1);
                String rel = entry.getKey();
                Path destination = safeResolve(mirror, rel);
                String sourceHash = sha256(entry.getValue().toPath());
                String previousHash = before.get(rel);
                if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
                    if (Files.isSymbolicLink(destination)) throw new IOException("Symbolic link in managed Switch mod: " + rel);
                    if (!Files.isRegularFile(destination, LinkOption.NOFOLLOW_LINKS)) {
                        preserved++;
                        continue;
                    }
                    String actualHash = sha256(destination);
                    if (previousHash == null || !actualHash.equals(previousHash)) {
                        preserved++;
                        continue; // Unowned or user-edited output is kept.
                    }
                    if (actualHash.equals(sourceHash)) {
                        after.put(rel, actualHash);
                        kept++;
                        continue;
                    }
                }
                Files.createDirectories(destination.getParent());
                Path copy = destination.resolveSibling(destination.getFileName() + ".loose-tmp-" + UUID.randomUUID());
                try {
                    copyStable(entry.getValue().toPath(), copy);
                    String copiedHash = sha256(copy);
                    if (!copiedHash.equals(sourceHash)) throw new IOException("Source changed while copying: " + rel);
                    move(copy, destination, true);
                    after.put(rel, copiedHash);
                    copied++;
                } finally {
                    Files.deleteIfExists(copy);
                }
            }

            for (Map.Entry<String, String> old : before.entrySet()) {
                if (files.containsKey(old.getKey())) continue;
                Path stale = safeResolve(mirror, old.getKey());
                if (!Files.exists(stale, LinkOption.NOFOLLOW_LINKS)) continue;
                if (Files.isSymbolicLink(stale)) throw new IOException("Symbolic link in managed Switch mod: " + old.getKey());
                if (Files.isRegularFile(stale, LinkOption.NOFOLLOW_LINKS) && sha256(stale).equals(old.getValue())) {
                    Files.delete(stale);
                    for (Path parent = stale.getParent(); !parent.equals(mirror); parent = parent.getParent()) {
                        try { Files.delete(parent); }
                        catch (DirectoryNotEmptyException keep) { break; }
                    }
                    removed++;
                } else preserved++;
            }
            writeSwitchManifest(stage.resolve(SWITCH_MANIFEST), after);
            if (!exists || copied != 0 || removed != 0 || !before.equals(after)) {
                replaceDirectory(stage, target, exists, mods, ".loose-natives-switch-backup-");
                committed = true;
            } else return null;
            if (copied == 0 && removed == 0 && preserved == 0) return null;
            return copied + " Switch file" + (copied == 1 ? "" : "s") + " copied"
                    + (removed > 0 ? ", " + removed + " removed" : "")
                    + (preserved > 0 ? ", " + preserved + " user file" + (preserved == 1 ? " preserved" : "s preserved") : "");
        } finally {
            if (!committed && Files.exists(stage, LinkOption.NOFOLLOW_LINKS))
                deleteTreeNoFollow(stage, mods, ".loose-natives-switch-stage-");
        }
    }

    private static void verifySwitchRemoval(Path target, Map<String, String> manifest) throws IOException {
        Set<Path> owned = new HashSet<>();
        owned.add(target.resolve(SWITCH_MARKER));
        owned.add(target.resolve(SWITCH_MANIFEST));
        Path mirror = safeResolve(target, "romfs/natives/NSW");
        if (!Files.isDirectory(mirror, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Missing Switch mirror");
        for (Path dir = mirror; !dir.equals(target); dir = dir.getParent()) owned.add(dir);
        for (Map.Entry<String, String> entry : manifest.entrySet()) {
            Path file = safeResolve(mirror, entry.getKey());
            if (!sha256(file).equals(entry.getValue()))
                throw new IOException("Managed Switch file was modified: " + entry.getKey());
            for (Path path = file; !path.equals(mirror); path = path.getParent()) owned.add(path);
        }
        try (java.util.stream.Stream<Path> entries = Files.walk(target)) {
            if (entries.skip(1).anyMatch(path -> !owned.contains(path)))
                throw new IOException("Managed Switch mod contains user data; preserving it");
        }
    }

    private static void removeMirror(File data, Path mods, Path target, boolean pc) throws IOException {
        // The source may have reappeared while we hashed the mirror.
        Map<String, File> nsw = new TreeMap<>(), stm = new TreeMap<>();
        scan(data, nsw, stm);
        if (!(pc ? stm : nsw).isEmpty()) throw new IOException("The natives source changed during sync");
        replaceDirectory(null, target, true, mods, pc ? ".loose-natives-pc-backup-" : ".loose-natives-switch-backup-");
    }

    private static Map<String, String> readSwitchState(Path target) throws IOException {
        assertNoLinks(target);
        Path marker = target.resolve(SWITCH_MARKER);
        Path manifest = target.resolve(SWITCH_MANIFEST);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("The Switch loose-natives folder is unowned; leaving it untouched");
        if (!SWITCH_MARKER_VALUE.equals(new String(Files.readAllBytes(marker), StandardCharsets.UTF_8)))
            throw new IOException("The Switch loose-natives ownership marker is invalid");
        return readSwitchManifest(manifest);
    }

    private static Map<String, String> readSwitchManifest(Path manifest) throws IOException {
        List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
        if (lines.isEmpty() || !MANIFEST_HEADER.equals(lines.get(0))) throw new IOException("Invalid loose-natives manifest");
        Map<String, String> out = new TreeMap<>();
        Base64.Decoder decoder = Base64.getUrlDecoder();
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        for (int i = 1; i < lines.size(); i++) {
            String line = lines.get(i);
            int tab = line.indexOf('\t');
            if (tab <= 0 || tab != line.lastIndexOf('\t')) throw new IOException("Invalid loose-natives manifest row " + i);
            String encoded = line.substring(0, tab), hash = line.substring(tab + 1);
            if (!HASH.matcher(hash).matches()) throw new IOException("Invalid loose-natives manifest digest at row " + i);
            final String relative;
            try { relative = new String(decoder.decode(encoded), StandardCharsets.UTF_8); }
            catch (IllegalArgumentException malformed) { throw new IOException("Invalid loose-natives manifest path at row " + i, malformed); }
            if (!encoder.encodeToString(relative.getBytes(StandardCharsets.UTF_8)).equals(encoded))
                throw new IOException("Non-canonical loose-natives manifest path at row " + i);
            validateRelative(relative);
            if (out.put(relative, hash) != null) throw new IOException("Duplicate loose-natives manifest path: " + relative);
        }
        return out;
    }

    private static void writeSwitchManifest(Path path, Map<String, String> entries) throws IOException {
        StringBuilder text = new StringBuilder(MANIFEST_HEADER).append('\n');
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        for (Map.Entry<String, String> entry : new TreeMap<>(entries).entrySet()) {
            validateRelative(entry.getKey());
            if (!HASH.matcher(entry.getValue()).matches()) throw new IOException("Invalid generated digest");
            text.append(encoder.encodeToString(entry.getKey().getBytes(StandardCharsets.UTF_8)))
                    .append('\t').append(entry.getValue()).append('\n');
        }
        atomicWrite(path, text.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String syncPc(File data, Path mods, Map<String, File> files, Converter converter) throws IOException {
        ModPaths paths = findMod(mods, PC_MOD);
        if (paths.disabled != null) return null;
        boolean exists = paths.enabled != null;
        Path target = exists ? paths.enabled : mods.resolve(PC_MOD);
        if (exists && (!Files.isDirectory(target, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(target)))
            throw new IOException("The PC loose-natives name is already used by an unowned path");
        if (!exists && files.isEmpty()) return null;
        ModFiles.step("Checking PC natives", -1);
        PcState previous = exists ? readPcState(target) : null;
        if (files.isEmpty()) {
            removeMirror(data, mods, target, true);
            return "PC files gone, managed mod removed";
        }

        String inputSignature = inputSignature(files);
        if (previous != null && previous.inputSignature.equals(inputSignature)) return null;
        Path work = createTempDirectory(mods, ".loose-natives-work-");
        Path staged = createTempDirectory(mods, ".loose-natives-pc-stage-");
        boolean committed = false;
        try {
            Map<String, File> input = new LinkedHashMap<>();
            int index = 0;
            for (Map.Entry<String, File> entry : files.entrySet()) {
                if (index % 50 == 0) ModFiles.step("Copying PC natives: " + index + " / " + files.size(),
                        2 + 10 * index / files.size());
                Path copy = work.resolve("input").resolve(String.format(Locale.ROOT, "%08d", index++));
                Files.createDirectories(copy.getParent());
                copyStable(entry.getValue().toPath(), copy);
                input.put("natives/STM/" + entry.getKey(), copy.toFile());
            }
            PcModConversion.Result result = converter.convert(input, data, work.toFile(), staged.toFile());
            if (result == null || result.description == null)
                throw new IOException("PC conversion did not produce a converted resources mod");
            ModFiles.step("Verifying converted PC natives", 97);
            String pakHash = validateNewPcStage(staged);
            String reportHash = "-";
            if (result.leftOutReport != null) {
                byte[] report = result.leftOutReport.getBytes(StandardCharsets.UTF_8);
                Files.write(staged.resolve("left out.txt"), report,
                        java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
                reportHash = sha256(report);
            }
            String signature = PC_SIGNATURE_HEADER + "\n" + inputSignature + "\n" + pakHash + "\n" + reportHash + "\n";
            Files.write(staged.resolve(PC_SIGNATURE), signature.getBytes(StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
            if (exists) readPcState(target); // Refuse to replace data edited while conversion was running.
            replaceDirectory(staged, target, exists, mods, ".loose-natives-pc-backup-");
            committed = true;
            return result.description;
        } finally {
            if (Files.exists(work, LinkOption.NOFOLLOW_LINKS))
                deleteTreeNoFollow(work, mods, ".loose-natives-work-");
            if (!committed && Files.exists(staged, LinkOption.NOFOLLOW_LINKS))
                deleteTreeNoFollow(staged, mods, ".loose-natives-pc-stage-");
        }
    }

    private static String inputSignature(Map<String, File> files) throws IOException {
        StringBuilder value = new StringBuilder();
        for (Map.Entry<String, File> entry : new TreeMap<>(files).entrySet()) {
            validateRelative(entry.getKey());
            Path path = entry.getValue().toPath();
            if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                throw new IOException("PC source is not a regular file: " + path);
            BasicFileAttributes attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            value.append(entry.getKey()).append('\t').append(attributes.size()).append(':')
                    .append(attributes.lastModifiedTime().toMillis()).append('\n');
        }
        return sha256(value.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String validateNewPcStage(Path stage) throws IOException {
        assertNoLinks(stage);
        Path marker = stage.resolve(PC_MARKER);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("PC converter did not write its managed-mod marker");
        String order = new String(Files.readAllBytes(marker), StandardCharsets.UTF_8).trim();
        try { if (Long.parseLong(order) < 1) throw new NumberFormatException(); }
        catch (NumberFormatException invalid) { throw new IOException("PC converter wrote an invalid managed-mod marker", invalid); }
        Path romfs = stage.resolve("romfs");
        if (!Files.isDirectory(romfs, LinkOption.NOFOLLOW_LINKS)) throw new IOException("PC converter produced no RomFS folder");
        Path pak = onlyPak(romfs);
        if (pak == null || Files.size(pak) == 0) throw new IOException("PC converter produced no valid patch PAK");
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(stage)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (!name.equals(PC_MARKER) && !name.equals("romfs"))
                    throw new IOException("PC converter produced an unexpected entry: " + name);
            }
        }
        return sha256(pak);
    }

    private static PcState readPcState(Path target) throws IOException {
        assertNoLinks(target);
        Path marker = target.resolve(PC_MARKER), signatureFile = target.resolve(PC_SIGNATURE);
        if (!Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(signatureFile, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("The PC loose-natives folder is unowned; leaving it untouched");
        String order = new String(Files.readAllBytes(marker), StandardCharsets.UTF_8).trim();
        try { if (Long.parseLong(order) < 1) throw new NumberFormatException(); }
        catch (NumberFormatException invalid) { throw new IOException("Invalid PC loose-natives order marker", invalid); }
        Path romfs = target.resolve("romfs");
        if (!Files.isDirectory(romfs, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Managed PC mod has no RomFS folder");
        Path pak = onlyPak(romfs);
        if (pak == null) throw new IOException("Managed PC mod does not contain exactly one patch PAK");
        List<String> lines = Files.readAllLines(signatureFile, StandardCharsets.UTF_8);
        if ((lines.size() != 3 && lines.size() != 4) || !PC_SIGNATURE_HEADER.equals(lines.get(0))
                || !HASH.matcher(lines.get(1)).matches() || !HASH.matcher(lines.get(2)).matches())
            throw new IOException("Invalid PC loose-natives ownership signature");
        if (!sha256(pak).equals(lines.get(2)))
            throw new IOException("Managed PC PAK was modified; preserving it and skipping replacement");
        Path report = target.resolve("left out.txt");
        boolean reportExists = Files.exists(report, LinkOption.NOFOLLOW_LINKS);
        String reportHash = lines.size() == 4 ? lines.get(3) : "-";
        if (!reportHash.equals("-") && !HASH.matcher(reportHash).matches())
            throw new IOException("Invalid PC loose-natives report signature");
        if (reportHash.equals("-")) {
            if (reportExists)
                throw new IOException("PC loose-natives report is unowned; preserving it and skipping replacement");
        } else if (!Files.isRegularFile(report, LinkOption.NOFOLLOW_LINKS) || !sha256(report).equals(reportHash)) {
            throw new IOException("Managed PC report was modified; preserving it and skipping replacement");
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(target)) {
            for (Path entry : entries) {
                String name = entry.getFileName().toString();
                if (!name.equals(PC_MARKER) && !name.equals(PC_SIGNATURE) && !name.equals("romfs")
                        && !(name.equals("left out.txt") && !reportHash.equals("-")))
                    throw new IOException("Managed PC mod contains user data; preserving it and skipping replacement");
            }
        }
        return new PcState(lines.get(1));
    }

    private static Path onlyPak(Path romfs) throws IOException {
        Path pak = null;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(romfs)) {
            for (Path entry : entries) {
                if (Files.isSymbolicLink(entry) || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)
                        || !PAK.matcher(entry.getFileName().toString()).matches() || pak != null) return null;
                pak = entry;
            }
        }
        return pak;
    }

    private static final class PcState {
        final String inputSignature;
        PcState(String inputSignature) { this.inputSignature = inputSignature; }
    }

    private static final class ModPaths {
        final Path enabled;
        final Path disabled;
        ModPaths(Path enabled, Path disabled) { this.enabled = enabled; this.disabled = disabled; }
    }

    private static ModPaths findMod(Path mods, String name) throws IOException {
        Path enabled = null, disabled = null;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(mods)) {
            for (Path entry : entries) {
                String leaf = entry.getFileName().toString();
                if (leaf.equalsIgnoreCase(name)) {
                    if (enabled != null) throw new IOException("Duplicate mod folders named " + name);
                    enabled = entry;
                } else if (leaf.equalsIgnoreCase("#" + name)) {
                    if (disabled != null) throw new IOException("Duplicate disabled mod folders named " + name);
                    disabled = entry;
                }
            }
        }
        if (enabled != null && disabled != null) throw new IOException("Both enabled and disabled " + name + " folders exist");
        return new ModPaths(enabled, disabled);
    }

    private static Path createTempDirectory(Path mods, String prefix) throws IOException {
        return Files.createTempDirectory(mods, prefix).toRealPath();
    }

    private static void replaceDirectory(Path stage, Path target, boolean hadTarget, Path mods, String backupPrefix)
            throws IOException {
        Path backup = null;
        if (hadTarget) {
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Managed output disappeared during sync");
            backup = mods.resolve(backupPrefix + UUID.randomUUID());
            move(target, backup, false);
        }
        try {
            if (stage != null) move(stage, target, false);
            // Recheck the exact directory we moved out of the way before irreversible cleanup.
            else if (target.getFileName().toString().equalsIgnoreCase(PC_MOD)) readPcState(backup);
            else verifySwitchRemoval(backup, readSwitchState(backup));
        } catch (IOException | RuntimeException failure) {
            if (backup != null && Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                try { move(backup, target, false); }
                catch (IOException | RuntimeException rollback) { failure.addSuppressed(rollback); }
            }
            throw failure;
        }
        if (backup != null && Files.exists(backup, LinkOption.NOFOLLOW_LINKS))
            deleteTreeNoFollow(backup, mods, backupPrefix);
    }

    private static void move(Path from, Path to, boolean replace) throws IOException {
        try {
            if (replace) Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            if (replace) Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(from, to);
        }
    }

    private static void copyTreeContents(Path source, Path destination) throws IOException {
        assertNoLinks(source);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(source)) {
            for (Path entry : entries) {
                Path to = destination.resolve(entry.getFileName().toString());
                BasicFileAttributes attributes = Files.readAttributes(entry, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                if (attributes.isDirectory()) {
                    Files.createDirectory(to);
                    copyTreeContents(entry, to);
                } else if (attributes.isRegularFile()) {
                    Files.copy(entry, to, StandardCopyOption.COPY_ATTRIBUTES);
                } else throw new IOException("Unsupported entry in managed Switch folder: " + entry);
            }
        }
    }

    private static void assertNoLinks(Path root) throws IOException {
        BasicFileAttributes attributes = Files.readAttributes(root, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (attributes.isSymbolicLink() || attributes.isOther())
            throw new IOException("Link or unsupported file in managed loose-natives output: " + root);
        if (attributes.isDirectory()) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(root)) {
                for (Path entry : entries) assertNoLinks(entry);
            }
        }
    }

    private static void copyStable(Path source, Path destination) throws IOException {
        if (Files.isSymbolicLink(source) || !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Source is not a regular file: " + source);
        BasicFileAttributes before = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        Files.copy(source, destination, StandardCopyOption.COPY_ATTRIBUTES);
        BasicFileAttributes after = Files.readAttributes(source, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (before.size() != after.size() || !before.lastModifiedTime().equals(after.lastModifiedTime())) {
            Files.deleteIfExists(destination);
            throw new IOException("Source changed while being copied: " + source);
        }
    }

    private static void atomicWrite(Path path, byte[] bytes) throws IOException {
        Path temp = path.getParent().resolve(path.getFileName() + ".tmp-" + UUID.randomUUID());
        try {
            Files.write(temp, bytes);
            move(temp, path, true);
        } finally { Files.deleteIfExists(temp); }
    }

    private static void deleteTreeNoFollow(Path root, Path containment, String requiredPrefix) throws IOException {
        Path absolute = root.toAbsolutePath().normalize();
        Path parent = absolute.getParent();
        if (parent == null || !parent.toRealPath().equals(containment.toRealPath())
                || !absolute.getFileName().toString().startsWith(requiredPrefix))
            throw new IOException("Refusing to remove a path outside the owned temporary area: " + root);
        if (!Files.exists(absolute, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isSymbolicLink(absolute) && Files.isDirectory(absolute, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(absolute)) {
                for (Path entry : entries) deleteEntryNoFollow(entry);
            }
        }
        Files.deleteIfExists(absolute);
    }

    private static void deleteEntryNoFollow(Path path) throws IOException {
        if (!Files.isSymbolicLink(path) && Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(path)) {
                for (Path entry : entries) deleteEntryNoFollow(entry);
            }
        }
        Files.deleteIfExists(path);
    }

    private static Path safeResolve(Path root, String relative) throws IOException {
        validateRelative(relative);
        Path base = root.toRealPath(), resolved = base.resolve(relative).normalize();
        if (resolved.equals(base) || !resolved.startsWith(base)) throw new IOException("Path escapes managed directory: " + relative);
        Path cursor = base;
        for (Path part : base.relativize(resolved)) {
            cursor = cursor.resolve(part);
            if (Files.isSymbolicLink(cursor)) throw new IOException("Symbolic link in managed output path: " + relative);
        }
        return resolved;
    }

    private static void validateRelative(String relative) throws IOException {
        if (relative == null || relative.isEmpty() || relative.startsWith("/") || relative.indexOf('\\') >= 0
                || relative.indexOf('\0') >= 0 || relative.indexOf(':') >= 0)
            throw new IOException("Invalid relative path: " + relative);
        for (String part : relative.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new IOException("Invalid relative path: " + relative);
    }

    private static String sha256(Path path) throws IOException {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            throw new IOException("Cannot hash a non-regular file: " + path);
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            MessageDigest digest = digest();
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            return hex(digest.digest());
        }
    }

    private static String sha256(byte[] bytes) { return hex(digest().digest(bytes)); }
    private static MessageDigest digest() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) out.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        return out.toString();
    }
}
