package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import sun.misc.Unsafe;

/** Restores the module's snapshot independently from Android's throwing JSON constructors. */
public final class RiseSceneLayoutSnapshotTest {
    private static final Unsafe UNSAFE;
    static {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            UNSAFE = (Unsafe) field.get(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static <T> T allocate(Class<T> type) throws InstantiationException { return type.cast(UNSAFE.allocateInstance(type)); }

    private static final class Json extends JSONObject {
        Map<String, Object> values;
        @Override public boolean has(String key) { return values.containsKey(key); }
        @Override public Object opt(String key) { return values.get(key); }
        @Override public JSONObject getJSONObject(String key) throws JSONException { return (JSONObject) values.get(key); }
        @Override public JSONObject optJSONObject(String key) { return (JSONObject) values.get(key); }
        @Override public JSONArray optJSONArray(String key) { return (JSONArray) values.get(key); }
        @Override public int optInt(String key, int fallback) { return ((Number) values.getOrDefault(key, fallback)).intValue(); }
        @Override public long optLong(String key, long fallback) { return ((Number) values.getOrDefault(key, fallback)).longValue(); }
        @Override public double optDouble(String key, double fallback) { return ((Number) values.getOrDefault(key, fallback)).doubleValue(); }
        @Override public boolean optBoolean(String key, boolean fallback) { return (Boolean) values.getOrDefault(key, fallback); }
        @Override public String optString(String key, String fallback) { return (String) values.getOrDefault(key, fallback); }
    }
    private static final class Array extends JSONArray {
        Object[] values;
        @Override public int length() { return values.length; }
        @Override public Object opt(int slot) { return slot >= values.length ? null : values[slot]; }
        @Override public JSONObject optJSONObject(int slot) { return slot >= values.length ? null : (JSONObject) values[slot]; }
        @Override public long optLong(int slot, long fallback) { return slot >= values.length ? fallback : ((Number) values[slot]).longValue(); }
        @Override public int optInt(int slot, int fallback) { return slot >= values.length ? fallback : ((Number) values[slot]).intValue(); }
    }
    private static Json json(Object... entries) throws Exception {
        Json json = allocate(Json.class); json.values = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2) json.values.put((String) entries[i], entries[i + 1]);
        return json;
    }
    private static Array array(Object... entries) throws Exception { Array array = allocate(Array.class); array.values = entries; return array; }

    private static Controls controls() throws Exception {
        Controls cfg = allocate(Controls.class);
        for (Field field : Controls.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) || !field.getType().isArray()) continue;
            field.setAccessible(true);
            Object value;
            String name = field.getName();
            if (name.equals("place")) value = new float[Controls.Ctl.values().length][3];
            else if (name.equals("actionBarCombo")) value = new long[Controls.ACTION_BARS][Controls.COMBOS];
            else if (name.equals("wheelCombo")) value = new int[Controls.WHEELS][Controls.WHEEL_BUTTONS];
            else {
                int length = name.equals("actionBarLayout") ? Controls.ACTION_BARS : name.equals("wheelEnabled") ? Controls.WHEELS
                        : name.equals("mapKey") ? Controls.BUTTONS.length
                        : name.equals("combo") || name.equals("comboPad") || name.equals("comboKey") ? Controls.COMBOS : Controls.Ctl.values().length;
                value = java.lang.reflect.Array.newInstance(field.getType().getComponentType(), length);
            }
            field.set(cfg, value);
        }
        cfg.resetLayout();
        return cfg;
    }

    public static void main(String[] args) throws Exception {
        Controls cfg = controls();
        Object[] bars = new Object[Controls.ACTION_BARS];
        for (int i = 0; i < bars.length; i++) {
            Object[] masks = new Object[Controls.COMBOS];
            java.util.Arrays.fill(masks, i + 1L);
            bars[i] = json("layout", "saved-bar-" + i, "buttons", array(masks));
        }
        Json controls = json("A", json("x", .65, "y", .35, "label", "village A"),
                "COMBO1", json("buttons", Controls.ZR | Controls.A, "pad", Controls.L | Controls.R, "key", 96));
        Json snapshot = json("controls", controls, "activeBar", 13, "bars", array(bars), "wheels",
                array(json("enabled", true, "map", array(8, 4, 0, 1)),
                        json("enabled", false, "map", array(1, 2, 3, 4)), json("enabled", false, "map", array(1, 2, 3, 4))));
        Method apply = RiseSceneLayoutModule.class.getDeclaredMethod("apply", Controls.class, JSONObject.class);
        apply.setAccessible(true);
        apply.invoke(null, cfg, snapshot);
        if (cfg.activeActionBar != 13 || !"saved-bar-13".equals(cfg.actionBarLayout[13])
                || cfg.actionBarCombo[13][0] != 14 || !"saved-bar-0".equals(cfg.actionBarLayout[0]))
            throw new AssertionError("all fourteen action bars survive scene restore");
        if (Math.abs(cfg.place[Controls.Ctl.A.ordinal()][0] - .65f) > .001
                || !"village A".equals(cfg.label[Controls.Ctl.A.ordinal()]) || cfg.combo[0] != (Controls.ZR | Controls.A)
                || cfg.comboPad[0] != (Controls.L | Controls.R) || cfg.comboKey[0] != 96)
            throw new AssertionError("scene layout, labels and touch combinations restore together");
        if (!cfg.wheelEnabled[0] || cfg.wheelCombo[0][0] != 8 || cfg.wheelCombo[0][2] != 0)
            throw new AssertionError("wheel branches restore independently");
        try (java.io.InputStream in = RiseSceneLayoutModule.class.getResourceAsStream("RiseSceneLayoutModule.class")) {
            if (in == null) throw new AssertionError("scene module bytecode missing");
            String bytecode = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
            if (bytecode.contains("toJson") || bytecode.contains("fromJson"))
                throw new AssertionError("scene snapshots must avoid recursive Controls export/import callbacks");
        }
        RiseSceneLayoutModule module = new RiseSceneLayoutModule();
        Field active = RiseSceneLayoutModule.class.getDeclaredField("active");
        active.setAccessible(true); active.set(module, 1);
        module.reset();
        if (active.getInt(module) != 1) throw new AssertionError("runtime reset must keep the active scene");
        Json incoming = json("module_scene_layout", json("enabled", false, "active", 0, "village", snapshot, "quest", snapshot));
        module.validateImport(incoming, Map.of());
        if (active.getInt(module) != 1) throw new AssertionError("preflight must not replace active scene");
        Object originalBars = snapshot.values.get("bars");
        snapshot.values.put("bars", array(bars[0]));
        boolean rejected = false;
        try { module.validateImport(incoming, Map.of()); } catch (Exception expected) { rejected = true; }
        if (!rejected || active.getInt(module) != 1) throw new AssertionError("bad action bars must leave the current scene intact");
        snapshot.values.put("bars", originalBars);
        rejected = false;
        try { module.validateImport(incoming, Map.of("scene_layout/village/A.png", new byte[]{1, 2, 3})); }
        catch (java.io.IOException expected) { rejected = true; }
        if (!rejected || active.getInt(module) != 1) throw new AssertionError("bad scene PNG must leave the current scene intact");
        System.out.println("Scene layout snapshot and lifecycle: OK");
    }
}
