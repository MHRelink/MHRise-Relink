package io.github.iamwilmar.mhriseport;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;

public final class GameProfileTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private static void write(File file, byte[] bytes) throws IOException {
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdir " + parent);
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(bytes); }
    }

    private static byte[] identity(long appId) {
        byte[] npdm = new byte[0xA0];
        System.arraycopy("META".getBytes(), 0, npdm, 0, 4);
        npdm[0x70] = (byte) 0x80;
        System.arraycopy("ACI0".getBytes(), 0, npdm, 0x80, 4);
        for (int i = 0; i < 8; i++) npdm[0x90 + i] = (byte) (appId >>> (8 * i));
        return npdm;
    }

    private static void exefs(File root, String name, Game.Profile profile, long appId) throws IOException {
        File dir = new File(root, name);
        byte[] npdm = identity(appId);
        byte[] nso = new byte[0x60];
        System.arraycopy("NSO0".getBytes(), 0, nso, 0, 4);
        for (int i = 0; i < 32; i++) nso[0x40 + i] = (byte) Integer.parseInt(profile.buildId.substring(i * 2, i * 2 + 2), 16);
        write(new File(dir, "main.npdm"), npdm);
        write(new File(dir, "main"), nso);
    }

    private static void romfs(File root, String name, String updateMarker) throws IOException {
        File dir = new File(root, name);
        write(new File(dir, "re_chunk_000.pak"), new byte[] {1});
        write(new File(dir, updateMarker), new byte[] {1});
    }

    private static void dlc(File root, long titleId) throws IOException {
        File dir = new File(root, String.format("DLC (%016X)", titleId));
        write(new File(dir, "romfs/re_dlc_000.pak"), new byte[] {1});
    }

    private static long dlcId(Game.Profile profile, int index) {
        return profile.appId + 0x1000 + index;
    }

    private static void testProfiles(File base) throws Exception {
        check(Game.JP_1602.addressFeaturesVerified, "JP launcher flag must match the verified native address profile");
        File root = new File(base, "both");
        exefs(root, "us-exefs", Game.US_1601, Game.US_1601.appId);
        exefs(root, "jp-exefs", Game.JP_1602, Game.JP_1602.appId);
        romfs(root, "us-romfs", Game.US_1601.updateMarker);
        romfs(root, "jp-romfs", Game.JP_1602.updateMarker);
        dlc(root, dlcId(Game.US_1601, 3));
        dlc(root, dlcId(Game.JP_1602, 7));

        DumpScanner.Result us = DumpScanner.scan(root, Game.US_1601);
        check(us.ready() && us.profile == Game.US_1601, "US profile should select its own ExeFS/RomFS");
        check(us.romfs.endsWith("us-romfs") && us.dlc.size() == 1 && us.dlc.containsKey(3), "US RomFS/DLC isolation");
        DumpScanner.Result jp = DumpScanner.scan(root, Game.JP_1602);
        check(jp.ready() && jp.profile == Game.JP_1602, "JP profile should select its own ExeFS/RomFS");
        check(jp.romfs.endsWith("jp-romfs") && jp.dlc.size() == 1 && jp.dlc.containsKey(7), "JP RomFS/DLC isolation");

        File data = new File(base, "jp-data");
        check(data.mkdirs(), "create JP data dir");
        DumpScanner.writePaths(data, jp);
        DumpScanner.Result loaded = DumpScanner.load(data);
        check(loaded != null && loaded.profile == Game.JP_1602 && loaded.dlc.containsKey(7), "JP route reload");
        File routeFile = new File(data, "rutas.txt");
        byte[] routes = Files.readAllBytes(routeFile.toPath());
        String mismatched = new String(routes, java.nio.charset.StandardCharsets.UTF_8)
                .replace("profile=jp-16.0.2", "profile=us-16.0.1");
        Files.write(routeFile.toPath(), mismatched.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        check(DumpScanner.load(data) == null, "route profile must match the main build ID");

        File mismatch = new File(base, "mismatch");
        exefs(mismatch, "hybrid", Game.JP_1602, Game.US_1601.appId);
        romfs(mismatch, "romfs", Game.JP_1602.updateMarker);
        check(!DumpScanner.scan(mismatch, Game.US_1601).ready(), "mismatched title/build identity must reject");
    }

    private static void testRealJapaneseDump(File dump) {
        DumpScanner.Result result = DumpScanner.scan(dump, Game.JP_1602);
        check(result.ready(), "the supplied JP 16.0.2 dump should be recognized: "
                + (result.exefsProblem == null ? "no ExeFS" : result.exefsProblem.text(false)) + "; "
                + (result.romfsProblem == null ? "no RomFS" : result.romfsProblem.text(false)));
        check(result.profile == Game.JP_1602, "the supplied dump should resolve to the JP profile");
        check(result.dlc.size() > 0, "the supplied Japanese dump should discover DLC");
        System.out.println("JP dump: " + result.profile.id + ", DLC=" + result.dlc.size() + ", exefs=" + result.exefs);
    }

    public static void main(String[] args) throws Exception {
        File base = Files.createTempDirectory(new File(args[0]).toPath(), "game-profile-").toFile();
        testProfiles(base);
        if (args.length > 1) testRealJapaneseDump(new File(args[1]));
        System.out.println("GameProfileTest OK");
    }
}
