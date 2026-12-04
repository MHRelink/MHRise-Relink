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
                int length = name.equals("actionBarLayout") || name.equals("actionBarName") ? Controls.ACTION_BARS : name.equals("wheelEnabled") ? Controls.WHEELS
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
        if (Controls.ACTION_BARS != 21) throw new AssertionError("storage must retain the base bar and twenty custom bars");
        Object[] bars = new Object[Controls.ACTION_BARS];
        for (int i = 0; i < bars.length; i++) {
            Object[] masks = new Object[Controls.COMBOS];
            java.util.Arrays.fill(masks, i + 1L);
            bars[i] = json("name", "动作栏" + i, "layout", "saved-bar-" + i, "buttons", array(masks));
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
                || cfg.actionBarCombo[13][0] != 14 || !"saved-bar-0".equals(cfg.actionBarLayout[0])
                || !"saved-bar-20".equals(cfg.actionBarLayout[20]) || cfg.actionBarCombo[20][0] != 21
                || !"动作栏0".equals(cfg.actionBarName[0]) || !"动作栏20".equals(cfg.actionBarName[20]))
            throw new AssertionError("all twenty-one action bars, names and combinations survive scene restore");
        if (Math.abs(cfg.place[Controls.Ctl.A.ordinal()][0] - .65f) > .001
                || !"village A".equals(cfg.label[Controls.Ctl.A.ordinal()]) || cfg.combo[0] != (Controls.ZR | Controls.A)
                || cfg.comboPad[0] != (Controls.L | Controls.R) || cfg.comboKey[0] != 96)
            throw new AssertionError("scene layout, labels and touch combinations restore together");
        if (!cfg.wheelEnabled[0] || cfg.wheelCombo[0][0] != 8 || cfg.wheelCombo[0][2] != 0)
            throw new AssertionError("wheel branches restore independently");
        int xa = Controls.Ctl.WIREBUG_XA.ordinal();
        controls.values.put("WIREBUG_XA", json("x", .55, "y", .65, "label", "翔虫 X+A", "hold", true));
        apply.invoke(null, cfg, snapshot);
        if (Math.abs(cfg.place[xa][0] - .55f) > .001 || !cfg.hold[xa] || !"翔虫 X+A".equals(cfg.label[xa]))
            throw new AssertionError("fourth wirebug control keeps its independent scene layout");
        controls.values.remove("WIREBUG_XA");
        apply.invoke(null, cfg, snapshot);
        if (!java.util.Arrays.equals(cfg.place[xa], Controls.HOME[xa]) || cfg.hold[xa] || cfg.label[xa] != null)
            throw new AssertionError("old scene snapshots reset the newly added wirebug slot without position bleed");
        if (Controls.actionBarCount() == 14) {
            Json base = (Json) bars[0];
            Object originalBase = base.values.put("layout", "A:0.25,0.5,1,1,0,0,0,100,0,100,0;");
            snapshot.values.put("activeBar", 20);
            apply.invoke(null, cfg, snapshot);
            if (cfg.activeActionBar != 0 || Math.abs(cfg.place[Controls.Ctl.A.ordinal()][0] - .25f) > .001
                    || cfg.combo[0] != 1 || !"动作栏20".equals(cfg.actionBarName[20])
                    || !"saved-bar-20".equals(cfg.actionBarLayout[20]) || cfg.actionBarCombo[20][0] != 21)
                throw new AssertionError("removed action-bar module restores the base layout and retains hidden slots");
            base.values.put("layout", originalBase);
            snapshot.values.put("activeBar", 13);
            apply.invoke(null, cfg, snapshot);
        }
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
        snapshot.values.put("activeBar", 20);
        module.validateImport(incoming, Map.of());
        snapshot.values.put("activeBar", 13);
        for (int size : new int[]{0, 1, 13, 15, 20, 22}) {
            snapshot.values.put("bars", array(java.util.Arrays.copyOf(bars, size)));
            rejectedImport(module, incoming, "action bar count " + size);
        }
        snapshot.values.put("bars", array(java.util.Arrays.copyOf(bars, 14)));
        module.validateImport(incoming, Map.of());
        for (int invalidActive : new int[]{14, 20}) {
            snapshot.values.put("activeBar", invalidActive);
            rejectedImport(module, incoming, "active bar outside legacy storage");
        }
        snapshot.values.put("activeBar", 13);
        Json legacyBar = (Json) bars[0];
        Object originalName = legacyBar.values.remove("name");
        apply.invoke(null, cfg, snapshot);
        if (cfg.activeActionBar != 13 || cfg.actionBarName[0] != null
                || !"动作栏13".equals(cfg.actionBarName[13]))
            throw new AssertionError("legacy snapshots allow unnamed action bars");
        for (int i = 14; i < Controls.ACTION_BARS; i++) {
            if (cfg.actionBarName[i] != null || cfg.actionBarLayout[i] != null)
                throw new AssertionError("legacy restore clears absent action-bar names and layouts");
            for (long mask : cfg.actionBarCombo[i]) if (mask != 0)
                throw new AssertionError("legacy restore clears absent action-bar combinations");
        }
        module.validateImport(incoming, Map.of());
        snapshot.values.put("bars", originalBars);
        for (Object invalidName : new Object[]{42, true, null, "1234567890123456789012345"}) {
            legacyBar.values.put("name", invalidName);
            rejectedImport(module, incoming, "invalid action-bar name");
        }
        legacyBar.values.put("name", "123456789012345678901234");
        module.validateImport(incoming, Map.of());
        legacyBar.values.put("name", "  弓箭栏  ");
        apply.invoke(null, cfg, snapshot);
        if (!"弓箭栏".equals(cfg.actionBarName[0])) throw new AssertionError("restored action-bar names are cleaned");
        legacyBar.values.put("name", originalName);
        Json wheel = (Json) ((Array) snapshot.values.get("wheels")).values[0];
        Object originalMap = wheel.values.put("map", array(1, 2, 3));
        rejectedImport(module, incoming, "wheel maps must still contain exactly four branches");
        wheel.values.put("map", originalMap);
        if (active.getInt(module) != 1 || !"弓箭栏".equals(cfg.actionBarName[0]))
            throw new AssertionError("rejected preflight must leave the current scene and controls intact");
        boolean rejected = false;
        try { module.validateImport(incoming, Map.of("scene_layout/village/A.png", new byte[]{1, 2, 3})); }
        catch (java.io.IOException expected) { rejected = true; }
        if (!rejected || active.getInt(module) != 1) throw new AssertionError("bad scene PNG must leave the current scene intact");
        System.out.println("Scene layout snapshot and lifecycle: OK");
    }

    private static void rejectedImport(RiseSceneLayoutModule module, Json incoming, String message) throws Exception {
        boolean rejected = false;
        try { module.validateImport(incoming, Map.of()); } catch (Exception expected) { rejected = true; }
        if (!rejected) throw new AssertionError(message);
    }
}
