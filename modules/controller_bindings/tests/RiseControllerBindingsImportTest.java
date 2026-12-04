package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import sun.misc.Unsafe;

public final class RiseControllerBindingsImportTest {
    private static final Unsafe UNSAFE;
    static {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
            UNSAFE = (Unsafe) field.get(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static final class Json extends JSONObject {
        Map<String, Object> values;
        @Override public boolean has(String key) { return values.containsKey(key); }
        @Override public Object opt(String key) { return values.get(key); }
        @Override public JSONArray getJSONArray(String key) { return (JSONArray) values.get(key); }
        @Override public long optLong(String key, long fallback) { return ((Number) values.getOrDefault(key, fallback)).longValue(); }
        @Override public int optInt(String key, int fallback) { return ((Number) values.getOrDefault(key, fallback)).intValue(); }
    }
    private static final class Array extends JSONArray {
        Object[] values;
        @Override public int length() { return values.length; }
        @Override public JSONObject getJSONObject(int slot) { return (JSONObject) values[slot]; }
    }
    private static Json json(Object... entries) throws Exception {
        Json json = (Json) UNSAFE.allocateInstance(Json.class); json.values = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2) json.values.put((String) entries[i], entries[i + 1]);
        return json;
    }
    private static Array array(Object... entries) throws Exception {
        Array array = (Array) UNSAFE.allocateInstance(Array.class); array.values = entries; return array;
    }
    private static void rejected(RiseControllerBindingsModule module, JSONObject incoming, long original) throws Exception {
        boolean rejected = false;
        try { module.validateImport(incoming, Map.of()); } catch (Exception expected) { rejected = true; }
        if (!rejected || module.padCombos()[1] != original) throw new AssertionError("invalid import must preserve physical bindings");
    }

    public static void main(String[] args) throws Exception {
        RiseControllerBindingsModule module = new RiseControllerBindingsModule();
        Field field = RiseControllerBindingsModule.class.getDeclaredField("data"); field.setAccessible(true);
        RiseControllerBindingsData data = (RiseControllerBindingsData) field.get(module);
        long original = Controls.ZR | Controls.X;
        data.output[0] = original; data.pad[0] = Controls.L | Controls.R;
        module.validateImport(json("module_controller_bindings", array(json("output", Controls.ZR | Controls.A, "pad", Controls.ZL, "key", 96))), Map.of());
        if (module.padCombos()[1] != original) throw new AssertionError("valid preflight must be read-only");
        rejected(module, json("module_controller_bindings", array(json("output", "broken", "pad", Controls.A))), original);
        rejected(module, json("module_controller_bindings", array(json("output", Controls.A, "key", 4294967296L))), original);
        rejected(module, json("module_controller_bindings", array(json("output", .5))), original);
        rejected(module, json("module_controller_bindings", array(json("output", 1L << 24))), original);
        System.out.println("Independent binding import preflight: OK");
    }
}
