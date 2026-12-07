package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Verifies the conversion bridges with their implementations present and removed. */
public final class OptionalConversionModulesTest {
    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static boolean present(String name) {
        try {
            Class.forName("io.github.iamwilmar.mhriseport." + name);
            return true;
        } catch (ClassNotFoundException removed) {
            return false;
        }
    }

    private static boolean has(List<SaveData.Root> roots, int hash) {
        for (SaveData.Root root : roots) if (root.hash == hash) return true;
        return false;
    }

    private static SaveData.Root root(List<SaveData.Root> roots, int hash) {
        for (SaveData.Root root : roots) if (root.hash == hash) return root;
        return null;
    }

    private static SaveData.Field field(SaveData.Cls cls, int hash) {
        for (SaveData.Field field : cls.fields) if (field.hash == hash) return field;
        return null;
    }

    private static byte[] intBytes(int value) {
        return ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(value).array();
    }

    private static int intValue(SaveData.Field field, int type, String message) {
        require(field != null && field.type == type && field.value instanceof SaveData.Val, message);
        byte[] data = ((SaveData.Val) field.value).data;
        require(data.length == 4, message + " (wrong size)");
        return ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    private static List<SaveData.Root> roundTrip(List<SaveData.Root> roots) throws SaveData.Problem {
        return SaveData.parse(SaveData.write(roots, SaveData.STEAM_BASE), SaveData.STEAM_BASE);
    }

    private static void checkPcConversion(File root, String name, Map<String, File> files, List<File> paks,
            File data, byte[] expected) throws Exception {
        File work = new File(root, name + "-work");
        File staged = new File(root, name + "-staged");
        Files.createDirectory(work.toPath());
        Files.createDirectory(staged.toPath());
        PcModConversion.Result converted = PcModConversion.convert(files, paks, data, work, staged);
        require(converted.description != null && converted.description.contains("PC resources converted"),
                name + " conversion did not report converted resources");

        File outputPak = new File(staged, "romfs/" + ModPakSlots.name(1));
        Map<Long, RisePak.Entry> entries = RisePak.entries(outputPak);
        RisePak.Entry resource = entries.get(RisePak.hash("natives/NSW/player/e2e.mdf2.23"));
        require(resource != null, name + " output PAK is missing the converted Switch resource");
        File extracted = new File(root, name + "-extracted");
        resource.extract(extracted);
        require(Arrays.equals(expected, Files.readAllBytes(extracted.toPath())),
                name + " output resource changed during conversion");
    }

    private static void deleteTree(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }

    private static void verifyPcModEndToEnd() throws Exception {
        File temp = new File(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(temp.toPath());
        File root = Files.createTempDirectory(temp.toPath(), "pc-mod-conversion-e2e-").toFile();
        try {
            File data = new File(root, "data");
            File romfs = new File(data, "romfs");
            Files.createDirectories(romfs.toPath());
            RisePak.write(new File(romfs, "re_chunk_000.pak"), Collections.emptyMap());

            String pcPath = "natives/STM/player/e2e.mdf2.23";
            Files.write(new File(data, "mhrisePC.list").toPath(), (pcPath + "\n").getBytes(StandardCharsets.UTF_8));
            byte[] payload = new byte[] {0, 1, 2, 31, 63, 127, (byte) 0x80, (byte) 0xff};

            File loose = new File(root, "loose.mdf2.23");
            Files.write(loose.toPath(), payload);
            Map<String, File> looseFiles = new LinkedHashMap<>();
            looseFiles.put(pcPath, loose);
            checkPcConversion(root, "loose", looseFiles, Collections.emptyList(), data, payload);

            File pakResource = new File(root, "pak-resource.mdf2.23");
            File pcPak = new File(root, "pc-mod.pak");
            Files.write(pakResource.toPath(), payload);
            Map<String, File> pakResources = new LinkedHashMap<>();
            pakResources.put(pcPath, pakResource);
            RisePak.write(pcPak, pakResources);
            checkPcConversion(root, "pak", Collections.emptyMap(), Collections.singletonList(pcPak), data, payload);
        } finally {
            deleteTree(root);
        }
    }

    private static void verifySystemDefaultsRoundTrip() throws Exception {
        List<SaveData.Root> input = new ArrayList<>();
        SaveData.Cls marker = new SaveData.Cls();
        marker.fields.add(new SaveData.Field(7654321, 7, new SaveData.Val(intBytes(42))));
        input.add(new SaveData.Root(-492574056, marker));

        List<SaveData.Root> saved = roundTrip(SteamSaveDefaultsBridge.add(input));
        SaveData.Root retained = root(saved, -492574056);
        require(retained != null && intValue(field(retained.cls, 7654321), 7, "Existing system data must survive serialization") == 42,
                "Existing system data value changed during serialization");

        SaveData.Root version = root(saved, 1688090879);
        require(version != null && version.cls.hash == -207100252, "Steam version-check root must survive serialization");
        require(intValue(field(version.cls, -284118696), 8, "Steam version field must survive serialization") == 827392000,
                "Steam version default changed during serialization");

        SaveData.Root options = root(saved, 1510267897);
        SaveData.Field packedField = options == null ? null : field(options.cls, 2071636360);
        require(packedField != null && packedField.type == -1 && packedField.value instanceof SaveData.Arr,
                "Steam options array must survive serialization");
        SaveData.Arr packed = (SaveData.Arr) packedField.value;
        require(packed.memberType == 7 && packed.memberSize == 4 && packed.count == 5 && packed.packed.length == 20,
                "Steam options array layout changed during serialization");
        require(intValue(field(options.cls, 1725483088), 7, "Steam options scalar must survive serialization") == 50,
                "Steam options scalar changed during serialization");

        SaveData.Root keys = root(saved, -2120912410);
        SaveData.Field outer = keys == null ? null : field(keys.cls, 77311945);
        SaveData.Field profile = outer != null && outer.value instanceof SaveData.Cls
                ? field((SaveData.Cls) outer.value, 1939894577) : null;
        SaveData.Field name = profile != null && profile.value instanceof SaveData.Cls
                ? field((SaveData.Cls) profile.value, -1124680653) : null;
        require(name != null && name.type == 15 && name.value instanceof SaveData.Str,
                "Nested Steam key-config string must survive serialization");
        require("Default".equals(new String(((SaveData.Str) name.value).utf16, StandardCharsets.UTF_16LE)),
                "Nested Steam key-config string value changed during serialization");
    }

    private static void verifySlotDefaultsRoundTrip() throws Exception {
        List<SaveData.Root> input = new ArrayList<>();
        SaveData.Cls marker = new SaveData.Cls();
        marker.fields.add(new SaveData.Field(7654322, 7, new SaveData.Val(intBytes(84))));
        input.add(new SaveData.Root(-688622995, marker));

        List<SaveData.Root> saved = roundTrip(SteamSaveDefaultsBridge.add(input));
        SaveData.Root retained = root(saved, -688622995);
        require(retained != null && intValue(field(retained.cls, 7654322), 7, "Existing character data must survive serialization") == 84,
                "Existing character data value changed during serialization");

        SaveData.Root quests = root(saved, -1153229962);
        SaveData.Field flagsField = quests == null ? null : field(quests.cls, 21863832);
        require(flagsField != null && flagsField.type == -1 && flagsField.value instanceof SaveData.Arr,
                "Steam quest flags array must survive serialization");
        SaveData.Arr flags = (SaveData.Arr) flagsField.value;
        require(flags.memberType == 2 && flags.memberSize == 1 && flags.count == 100 && flags.packed.length == 100,
                "Steam quest flags array layout changed during serialization");

        SaveData.Root options = root(saved, 1510267897);
        require(options != null, "Steam character-options root must survive serialization");
        require(intValue(field(options.cls, -284118696), 8, "Steam character-options version must survive serialization") == 1000,
                "Steam character-options version changed during serialization");
    }

    private static void verifySteamDefaultsDoNotMutateInput() throws IOException {
        List<SaveData.Root> system = new ArrayList<>();
        system.add(new SaveData.Root(-492574056, new SaveData.Cls()));
        SaveData.Cls info = new SaveData.Cls();
        info.hash = -425288054;
        SaveData.Cls dlc = new SaveData.Cls();
        dlc.hash = -1599716323;
        dlc.fields.add(new SaveData.Field(940683293, 8, new SaveData.Val(intBytes(7))));
        dlc.fields.add(new SaveData.Field(-284118696, 8, new SaveData.Val(intBytes(1))));
        SaveData.Root infoRoot = new SaveData.Root(186251099, info);
        SaveData.Root dlcRoot = new SaveData.Root(1298434004, dlc);
        system.add(infoRoot);
        system.add(dlcRoot);
        List<SaveData.Root> patchedSystem = SteamSaveDefaultsBridge.add(system);
        require(info.fields.isEmpty() && dlc.fields.size() == 2,
                "Steam system defaults must not mutate caller-owned classes");
        require(field(root(patchedSystem, 186251099).cls, -1147010682) != null,
                "Steam load-info default must be added to the returned copy");
        require(field(root(patchedSystem, 1298434004).cls, 173069020) != null,
                "Steam DLC default must be added to the returned copy");

        List<SaveData.Root> slot = new ArrayList<>();
        slot.add(new SaveData.Root(-688622995, new SaveData.Cls()));
        SaveData.Cls consistency = new SaveData.Cls();
        consistency.hash = 1466364683;
        SaveData.Root consistencyRoot = new SaveData.Root(896476939, consistency);
        SaveData.Cls telemetry = new SaveData.Cls();
        telemetry.hash = -1791884252;
        SaveData.Cls parent = new SaveData.Cls();
        parent.hash = -1955840548;
        parent.fields.add(new SaveData.Field(218177100, 17, telemetry));
        SaveData.Root telemetryRoot = new SaveData.Root(321030202, parent);
        slot.add(consistencyRoot);
        slot.add(telemetryRoot);
        List<SaveData.Root> patchedSlot = SteamSaveDefaultsBridge.add(slot);
        SaveData.Cls patchedConsistency = root(patchedSlot, 896476939).cls;
        SaveData.Cls patchedTelemetry = (SaveData.Cls) field(root(patchedSlot, 321030202).cls, 218177100).value;
        require(consistency.fields.isEmpty() && telemetry.fields.isEmpty(),
                "Steam slot defaults must not mutate caller-owned nested classes");
        require(field(patchedConsistency, -468729651) != null && !patchedTelemetry.fields.isEmpty(),
                "Steam consistency and telemetry defaults must exist in the returned copy");
    }

    public static void main(String[] args) throws Exception {
        boolean pc = present("PcModConversionModule");
        Map<String, File> ordinary = new LinkedHashMap<>();
        ordinary.put("romfs/example.bin", new File("unused"));
        PcModConversion.Result result = PcModConversion.convert(ordinary, Collections.emptyList(), null, null, null);
        require(result.files.containsKey("romfs/example.bin"), "Switch MOD pass-through must survive module removal");
        if (pc) {
            verifyPcModEndToEnd();
        } else {
            Map<String, File> pcFiles = new LinkedHashMap<>();
            pcFiles.put("natives/STM/example.user.2", new File("unused"));
            try {
                PcModConversion.convert(pcFiles, Collections.emptyList(), null, null, null);
                throw new AssertionError("PC resources must report the removed converter");
            } catch (IOException expected) {
                require(expected.getMessage().contains("PC MOD conversion module is missing"), "Wrong missing-module error");
            }
        }

        List<SaveData.Root> roots = new ArrayList<>();
        boolean steam = SteamSaveDefaultsBridge.available();
        List<SaveData.Root> empty = SteamSaveDefaultsBridge.add(roots);
        if (steam) {
            require(empty.isEmpty(), "Empty Steam-default input remains empty");
            verifySystemDefaultsRoundTrip();
            verifySlotDefaultsRoundTrip();
            verifySteamDefaultsDoNotMutateInput();
            roots.add(new SaveData.Root(-492574056, new SaveData.Cls()));
            List<SaveData.Root> system = SteamSaveDefaultsBridge.add(roots);
            require(has(system, 1688090879) && has(system, -2120912410), "Steam system defaults must be supplied");
            List<SaveData.Root> slot = new ArrayList<>();
            slot.add(new SaveData.Root(-688622995, new SaveData.Cls()));
            List<SaveData.Root> savedSlot = SteamSaveDefaultsBridge.add(slot);
            require(has(savedSlot, -1153229962) && has(savedSlot, 1510267897), "Steam slot defaults must be supplied");
        } else {
            require(empty == roots, "Removing defaults must preserve empty input");
            require(SteamSaveDefaultsBridge.add(roots) == roots, "Removing defaults must preserve the source list");
        }
        System.out.println("PC conversion and Steam defaults bridges passed");
    }
}
