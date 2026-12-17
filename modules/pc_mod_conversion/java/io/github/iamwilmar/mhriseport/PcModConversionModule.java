package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

// PC .pak and natives/STM conversion only. Switch MOD, quests and cheats stay in the base importer.
final class PcModConversionModule {
    private PcModConversionModule() {}

    static PcModConversion.Result convert(Map<String, File> files, List<File> pcPaks, File data, File work, File staged)
            throws IOException {
        Map<String, File> expanded = new LinkedHashMap<>(files);
        PcPak.unnamed = 0;
        if (!pcPaks.isEmpty()) {
            try {
                expanded.putAll(PcPak.unpack(pcPaks, data, work));
            } catch (PcPak.Unknown unknown) {
                throw new PcModConversion.Unknown();
            }
        }
        PcLooseMod.updated = PcLooseMod.unmatched = 0;
        RiseTexture.bigger = 0;
        Map<String, File> pc = PcLooseMod.select(expanded);
        if (pc.isEmpty()) return new PcModConversion.Result(expanded, null, null);

        File game = ModPakSlots.romfs(data);
        File romfs = new File(staged, "romfs");
        Files.createDirectory(romfs.toPath());
        int slot = ModPakSlots.nextSlot(data, game);
        int count = PcLooseMod.convert(pc, game, data, work, new File(romfs, ModPakSlots.name(slot)));
        Files.write(new File(staged, ModPakSlots.MARKER).toPath(),
                Long.toString(ModPakSlots.nextOrder(data)).getBytes(StandardCharsets.UTF_8));
        String description = count + " PC resources converted";
        if (PcPrefabs.dropped > 0)
            description += " (" + PcPrefabs.dropped + " PC prefabs skipped; their model files were redirected where possible)";
        if (PcPrefabs.moved > 0)
            description += " (" + PcPrefabs.moved + " prefab model/material paths redirected)";
        if (PcLooseMod.updated > 0)
            description += " (" + PcLooseMod.updated + " brought up to the Switch game's class versions)";
        if (RiseTexture.bigger > 0)
            description += " (" + RiseTexture.bigger + " textures kept at their PC size: no smaller copy in them)";
        if (PcPak.unnamed > 0)
            description += " (" + PcPak.unnamed + " of the .pak's files left out: no known name)";
        if (PcLooseMod.unmatched > 0)
            description += " (" + PcLooseMod.unmatched + " class versions not found in the Switch game's file list: a weapon or prefab may not load)";
        description += PcLooseMod.unconvertedNote();
        int unconverted = PcLooseMod.unconverted.values().stream().mapToInt(Integer::intValue).sum();
        long inactive = expanded.keySet().stream().filter(n -> n.matches("(?i)(?:.*/)?natives/stm/.+")).count()
                - pc.size() - unconverted;
        if (inactive > 0) description += ", " + inactive + " inactive or metadata files skipped";
        return new PcModConversion.Result(expanded, description, PcLooseMod.leftOutReport());
    }
}
