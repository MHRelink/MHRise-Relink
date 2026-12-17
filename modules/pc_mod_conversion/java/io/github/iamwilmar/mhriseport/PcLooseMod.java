package io.github.iamwilmar.mhriseport;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PcLooseMod {
    private static final String NSW = "natives/NSW/";
    private static final Pattern PC = Pattern.compile("^(.*?)(?:^|/)natives/stm/(.+)$", Pattern.CASE_INSENSITIVE);
    // Same resource versions as the PC -> NS conversions verified on Rise 16.0.1.
    private static final Pattern SHARED =
            Pattern.compile(".*\\.(?:user\\.2|pfb\\.17|rcol\\.20|motlist\\.528|efx\\.2818730|mesh\\.2109148288|"
                    + "mdf2\\.23|chain\\.48|scn\\.20|clip\\.43|uvs\\.7|jcns\\.21|motfsm2\\.43|bnk\\.2\\.x64)$");

    private static final Pattern RSZ = Pattern.compile(".*\\.(?:pfb\\.17|user\\.2|scn\\.20|rcol\\.20)$");
    static int updated;  // files of the last convert() whose class CRCs were put to the Switch game's
    static int unmatched;  // classes in them the Switch game's files nearby don't have
    static final Map<String, Integer> unconverted = new TreeMap<>();
    static final List<String> failed = new ArrayList<>();

    static String unconvertedNote() {
        String fail = failed.isEmpty() ? "" : " (" + failed.size() + " file"
                + (failed.size() == 1 ? "" : "s") + " failed to convert and left out, e.g. " + failed.get(0) + ")";
        if (unconverted.isEmpty()) return fail;
        int count = 0;
        List<String> kinds = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : unconverted.entrySet()) {
            count += entry.getValue();
            kinds.add(entry.getKey() + " ×" + entry.getValue());
        }
        return " (" + count + " file" + (count == 1 ? "" : "s") + " left out, no converter for them yet: "
                + String.join(", ", kinds) + ")" + fail;
    }

    static String leftOutReport() {
        if (unconverted.isEmpty() && failed.isEmpty()) return null;
        StringBuilder report = new StringBuilder("Files of this mod left out when it was added:\n\n");
        for (Map.Entry<String, Integer> entry : unconverted.entrySet())
            report.append("no converter yet: ").append(entry.getKey()).append(" x").append(entry.getValue()).append('\n');
        for (String file : failed) report.append("failed: ").append(file).append('\n');
        return report.toString();
    }

    static Map<String, File> select(Map<String, File> files) throws IOException {
        unconverted.clear();
        String root = null;
        Map<String, File> selected = new TreeMap<>();
        Map<String, String> alternates = new LinkedHashMap<>();
        boolean nsw = false;
        for (Map.Entry<String, File> entry : files.entrySet()) {
            String path = entry.getKey();
            if (("/" + path.toLowerCase(Locale.ROOT)).contains("/natives/nsw/"))
                nsw = true;
            Matcher m = PC.matcher(path);
            if (!m.matches())
                continue;
            if (root != null && !root.equalsIgnoreCase(m.group(1)))
                throw new IOException(
                        "Archive contains multiple PC variants. Import one natives/STM tree at a time.");
            root = m.group(1);
            String rel = m.group(2).toLowerCase(Locale.ROOT);
            if (rel.endsWith(".txt") || rel.endsWith(".md") || rel.endsWith("/.ds_store") || rel.equals(".ds_store"))
                continue;
            // Alternate names stay out unless the game's own version is present too.
            String active = rel.replaceFirst("(\\.[a-z0-9]+\\.[0-9]+(?:\\.x64)?)(?:-[^/]+|\\.bak)$", "$1")
                                    .replaceFirst("(\\.(?:mdf2|chain)) ?- ?[^/]+(\\.(?:23|48))$", "$1$2")
                                    .replaceFirst("(\\.[a-z0-9]+) +- ?[^/.]+(\\.[0-9]+)$", "$1$2")
                                    .replaceFirst(" +- +[^/.]+(\\.[a-z0-9]+\\.[0-9]+)$", "$1")
                                    .replaceFirst("(^|/)bak-([^/]+)$", "$1$2");
            if (!active.equals(rel)) {
                alternates.put(rel, active);
                continue;
            }
            if (!SHARED.matcher(rel).matches() && !rel.endsWith(".tex.28") && !rel.endsWith(".dds")) {
                String kind = rel.substring(rel.lastIndexOf('/') + 1);
                kind = kind.indexOf('.') >= 0 ? kind.substring(kind.indexOf('.')) : kind;
                unconverted.merge(kind, 1, Integer::sum);
                continue;
            }
            if (selected.put(rel, entry.getValue()) != null)
                throw new IOException("Duplicate PC resource: " + rel);
        }
        if (root != null && selected.isEmpty() && !unconverted.isEmpty() && !nsw)
            throw new IOException("none of its PC files can be converted yet" + unconvertedNote());
        if (root != null && (selected.isEmpty() || nsw))
            throw new IOException("Empty or mixed PC/Switch resource tree");
        for (Map.Entry<String, String> variant : alternates.entrySet())
            if (!selected.containsKey(variant.getValue()))
                throw new IOException(
                        "Select the active version of " + variant.getValue() + " (found " + variant.getKey() + ")");
        for (String rel : selected.keySet())
            if (rel.endsWith(".dds") && !selected.containsKey(rel.substring(0, rel.length() - 4) + ".tex.28"))
                throw new IOException("DDS source has no companion game TEX: " + rel);
        return PcPrefabs.apply(selected);
    }

    static int convert(Map<String, File> input, File romfs, File data, File work, File output) throws IOException {
        ModFiles.step("Reading the game's own copies of the files the mod changes", 45);
        Set<Long> wanted = new HashSet<>();
        for (String rel : input.keySet())
            if (rel.endsWith(".tex.28")) {
                wanted.add(RisePak.hash(NSW + rel));
                if (rel.startsWith("streaming/"))
                    wanted.add(RisePak.hash(NSW + rel.substring(10)));
            }
        for (String rel : input.keySet())
            if (rel.endsWith(".bnk.2.x64"))
                wanted.add(RisePak.hash(NSW + switchBank(rel)));
        for (String rel : input.keySet())
            if (RSZ.matcher(rel).matches())
                wanted.add(RisePak.hash(NSW + rel));
        Map<Long, RisePak.Entry> originals = RisePak.find(romfs, wanted);
        Map<String, File> result = new TreeMap<>();
        File compressed = new File(work, "base-entry");
        // The CRCs the Switch game has for the classes in the files this mod replaces
        Map<Integer, Integer> crcs = new HashMap<>();
        for (String rel : input.keySet()) {
            RisePak.Entry original = RSZ.matcher(rel).matches() ? originals.get(RisePak.hash(NSW + rel)) : null;
            if (original == null)
                continue;
            original.extract(compressed);
            RiseRsz.collect(Files.readAllBytes(compressed.toPath()), crcs);
        }
        // Classes the replaced files don't have (a long sword prefab made from a dual blades one): from the Switch
        // game's other files of that kind nearby (player/prefab/weapon/ for a weapon prefab), named by the PC list
        Set<Integer> missing = new HashSet<>();
        Set<String> near = new HashSet<>();
        for (String rel : input.keySet())
            if (RSZ.matcher(rel).matches()) {
                Set<Integer> types = new HashSet<>();
                RiseRsz.types(Files.readAllBytes(input.get(rel).toPath()), types);
                types.removeAll(crcs.keySet());
                if (types.isEmpty())
                    continue;
                missing.addAll(types);
                String[] parts = rel.split("/");
                StringBuilder scope = new StringBuilder();
                for (int i = 0; i < Math.max(1, parts.length - 2); i++) scope.append(parts[i]).append('/');
                String name = parts[parts.length - 1];
                near.add(scope + "|" + name.substring(name.indexOf('.')));
            }
        if (!missing.isEmpty()) {
            Map<Long, String> candidates = new HashMap<>();
            try {
                for (String path : PcPak.paths(data)) {
                    String rel = path.substring(12).toLowerCase(Locale.ROOT);
                    for (String n : near) {
                        int bar = n.indexOf('|');
                        if (rel.startsWith(n.substring(0, bar)) && rel.endsWith(n.substring(bar + 1)))
                            candidates.put(RisePak.hash(NSW + rel), rel);
                    }
                }
            } catch (IOException e) {
                candidates.clear();  // (no list, no internet: those classes keep the PC CRCs)
            }
            Map<Long, RisePak.Entry> nearby = candidates.isEmpty() ? Collections.emptyMap()
                    : RisePak.find(romfs, candidates.keySet());
            for (RisePak.Entry entry : nearby.values()) {
                if (missing.isEmpty())
                    break;
                entry.extract(compressed);
                byte[] bytes = Files.readAllBytes(compressed.toPath());
                Set<Integer> types = new HashSet<>();
                RiseRsz.types(bytes, types);
                types.retainAll(missing);
                if (types.isEmpty())
                    continue;
                RiseRsz.collect(bytes, crcs);
                missing.removeAll(types);
            }
        }
        unmatched = missing.size();
        updated = 0;
        failed.clear();
        int done = 0;
        for (Map.Entry<String, File> e : input.entrySet()) {
            String rel = e.getKey();
            ModFiles.step("Converting " + ++done + " of " + input.size() + ": "
                    + rel.substring(rel.lastIndexOf('/') + 1), 50 + 45 * done / input.size());
            try {
                File file = e.getValue();
                if (rel.endsWith(".motfsm2.43") || rel.endsWith(".bnk.2.x64")) {
                    File converted = File.createTempFile("converted-", ".bin", work);
                    try {
                        if (rel.endsWith(".motfsm2.43"))
                            RiseMotionFsm.convert(file, converted);
                        else {
                            rel = switchBank(rel);
                            RiseSoundBank.convert(file, originals.get(RisePak.hash(NSW + rel)), compressed, converted);
                        }
                    } catch (IOException error) {
                        throw new IOException(rel + ": " + error.getMessage(), error);
                    }
                    result.put(NSW + rel, converted);
                    continue;
                }
                if (RSZ.matcher(rel).matches() && !crcs.isEmpty()) {
                    byte[] bytes = Files.readAllBytes(file.toPath());
                    int n = RiseRsz.update(bytes, crcs);
                    if (n > 0) {
                        file = File.createTempFile("rsz-", ".bin", work);
                        Files.write(file.toPath(), bytes);
                        updated++;
                    }
                }
                if (PcPrefabs.isMaterial(rel)) {
                    byte[] bytes = Files.readAllBytes(file.toPath());
                    byte[] fixed = PcPrefabs.fixMaterial(bytes);
                    if (fixed != bytes) {
                        file = File.createTempFile("mdf2-", ".bin", work);
                        Files.write(file.toPath(), fixed);
                    }
                }
                if (!rel.endsWith(".tex.28")) {
                    result.put(NSW + rel, file);
                    continue;
                }
                boolean streaming = rel.startsWith("streaming/");
                RisePak.Entry target = originals.get(RisePak.hash(NSW + rel));
                if (!streaming || target != null)
                    texture(result, rel, file, target, streaming, compressed, work);
                if (streaming) {
                    String resident = rel.substring(10);
                    RisePak.Entry base = originals.get(RisePak.hash(NSW + resident));
                    if (!input.containsKey(resident) && base != null)
                        texture(result, resident, file, base, true, compressed, work);
                    else if (target == null && base == null)
                        throw new IOException("No NS streaming or resident target for " + rel);
                }
            } catch (IOException error) {
                String message = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
                failed.add(message.startsWith(rel) ? message : rel + ": " + message);
            }
        }
        if (result.isEmpty())
            throw new IOException("No installable PC resources");
        ModFiles.step("Packing " + result.size() + " files for the Switch game", 96);
        RisePak.write(output, result);
        return result.size();
    }
    private static String switchBank(String rel) {
        return rel.substring(0, rel.length() - 3) + "nsw";
    }
    private static void texture(Map<String, File> resources, String rel, File input, RisePak.Entry base, boolean tier,
            File compressed, File work) throws IOException {
        File output = File.createTempFile("tex-", ".bin", work);
        try {
            RiseTexture.convert(input, output, base == null ? null : base.prefix(40, compressed), tier);
        } catch (IOException e) {
            throw new IOException(rel + ": " + (e instanceof EOFException ? "truncated texture" : e.getMessage()), e);
        }
        resources.put(NSW + rel, output);
    }

}
