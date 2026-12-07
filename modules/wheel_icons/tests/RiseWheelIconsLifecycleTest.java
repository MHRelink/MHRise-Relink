package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import org.json.JSONObject;
import sun.misc.Unsafe;

public final class RiseWheelIconsLifecycleTest {
    private static final class Json extends JSONObject {
        @Override public boolean has(String key) { return key.equals("module_wheel_icons"); }
        @Override public Object get(String key) { return 1; }
    }
    public static void main(String[] args) throws Exception {
        java.lang.reflect.Method owner = RiseWheelIconsModule.class.getDeclaredMethod("owner", Controls.Ctl.class);
        owner.setAccessible(true);
        if ((int) owner.invoke(null, Controls.Ctl.ZR) != 2 || (int) owner.invoke(null, Controls.Ctl.ZL) != -1)
            throw new AssertionError("third wheel pictures must belong to ZR, not ZL");
        java.lang.reflect.Method filename = RiseWheelIconsModule.class.getDeclaredMethod("filename", int.class, int.class);
        filename.setAccessible(true);
        for (int branch = 0; branch < Controls.WHEEL_BUTTONS; branch++)
            if (!filename.invoke(null, 2, branch).equals("ZL_" + branch + ".png"))
                throw new AssertionError("ZR wheel must retain its previous third-slot picture keys");
        Path root = Path.of(System.getProperty("java.io.tmpdir"));
        Files.createDirectories(root);
        Path directory = Files.createTempDirectory(root, "wheel-icons-test-");
        Path picture = directory.resolve("A_0.png");
        try {
            byte[] bytes = {1, 2, 3};
            Files.write(picture, bytes);
            RiseWheelIconsModule module = new RiseWheelIconsModule();
            Field field = RiseWheelIconsModule.class.getDeclaredField("directory");
            field.setAccessible(true); field.set(module, directory.toFile());
            module.reset(); module.foreground(false);
            if (!Files.isRegularFile(picture)) throw new AssertionError("input release must keep wheel pictures");
            Map<String, byte[]> archive = module.exportFiles();
            if (archive.size() != 1 || !Arrays.equals(archive.get("wheel_icons/A_0.png"), bytes))
                throw new AssertionError("wheel picture archive uses a fixed module path");
            Field unsafeField = Unsafe.class.getDeclaredField("theUnsafe");
            unsafeField.setAccessible(true);
            Json incoming = (Json) ((Unsafe) unsafeField.get(null)).allocateInstance(Json.class);
            boolean rejected = false;
            try { module.validateImport(incoming, archive); } catch (java.io.IOException expected) { rejected = true; }
            if (!rejected || !Arrays.equals(Files.readAllBytes(picture), bytes))
                throw new AssertionError("PNG preflight must preserve the existing wheel picture");
            module.importFrom(incoming);
            rejected = false;
            try { module.importFiles(archive); } catch (java.io.IOException expected) { rejected = true; }
            if (!rejected) throw new AssertionError("bad PNG accepted");
            module.importFiles(Map.of());
            if (!Arrays.equals(Files.readAllBytes(picture), bytes)) throw new AssertionError("failed import must not arm a later clearing import");
            module.close();
            if (!Files.isRegularFile(picture)) throw new AssertionError("closing only frees cached bitmaps");
            System.out.println("Wheel picture lifecycle and archive: OK");
        } finally {
            Files.deleteIfExists(picture); Files.deleteIfExists(directory);
        }
    }
}
