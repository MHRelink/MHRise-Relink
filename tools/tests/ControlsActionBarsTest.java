package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import sun.misc.Unsafe;

// Android's SDK jar has throwing constructors; bypass them and supply only the storage used by these tests.
public final class ControlsActionBarsTest {
    private static final Unsafe UNSAFE;
    static {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            UNSAFE = (Unsafe) field.get(null);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static <T> T allocate(Class<T> type) throws InstantiationException {
        return type.cast(UNSAFE.allocateInstance(type));
    }
    private static Object call(Controls cfg, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = Controls.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(cfg, args);
    }
    private static void read(Controls cfg, Json json) throws Exception {
        call(cfg, "readActionBars", new Class<?>[] {org.json.JSONObject.class}, json);
    }
    private static String snapshot(Controls cfg) throws Exception {
        return (String) call(cfg, "actionBarSnapshot", new Class<?>[0]);
    }
    private static SharedPreferences preferences(Map<String, Object> values) {
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                ControlsActionBarsTest.class.getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class}, (p, m, a) -> {
                    if (m.getName().startsWith("put")) { values.put((String) a[0], a[1]); return p; }
                    if (m.getName().equals("remove")) { values.remove(a[0]); return p; }
                    if (m.getName().equals("commit")) return true;
                    return null;
                });
        return (SharedPreferences) Proxy.newProxyInstance(ControlsActionBarsTest.class.getClassLoader(),
                new Class<?>[] {SharedPreferences.class}, (p, m, a) -> {
                    if (m.getName().equals("edit")) return editor;
                    if (m.getName().startsWith("get")) return values.getOrDefault(a[0], a[1]);
                    return null;
                });
    }
    private static Controls controls(Map<String, Object> values) throws Exception {
        Controls cfg = allocate(Controls.class);
        for (Field field : Controls.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())) continue;
            field.setAccessible(true);
            String name = field.getName();
            if (name.equals("prefs")) { field.set(cfg, preferences(values)); continue; }
            if (name.equals("images")) { field.set(cfg, new java.io.File(System.getProperty("java.io.tmpdir"), "action-bars-test-images")); continue; }
            if (!field.getType().isArray()) continue;
            Object value;
            switch (name) {
                case "place": value = new float[Controls.Ctl.values().length][3]; break;
                case "actionBarCombo": value = new long[Controls.ACTION_BARS][Controls.COMBOS]; break;
                case "wheelCombo": value = new int[Controls.WHEELS][Controls.WHEEL_BUTTONS]; break;
                default:
                    int size = name.equals("actionBarLayout") || name.equals("actionBarName") ? Controls.ACTION_BARS
                            : name.equals("wheelEnabled") ? Controls.WHEELS
                            : name.equals("mapKey") ? Controls.BUTTONS.length
                            : name.equals("combo") || name.equals("comboPad") || name.equals("comboKey") ? Controls.COMBOS
                            : Controls.Ctl.values().length;
                    value = java.lang.reflect.Array.newInstance(field.getType().getComponentType(), size);
            }
            field.set(cfg, value);
        }
        cfg.resetLayout();
        call(cfg, "resetWheels", new Class<?>[0]);
        return cfg;
    }
    private static final class Json extends org.json.JSONObject {
        Map<String, Object> values;
        @Override public int optInt(String key, int fallback) { return ((Number) values.getOrDefault(key, fallback)).intValue(); }
        @Override public org.json.JSONArray optJSONArray(String key) { return (org.json.JSONArray) values.get(key); }
        @Override public String optString(String key, String fallback) { return (String) values.getOrDefault(key, fallback); }
    }
    private static final class Array extends org.json.JSONArray {
        Object[] values;
        @Override public int length() { return values.length; }
        @Override public org.json.JSONObject optJSONObject(int i) { return (org.json.JSONObject) values[i]; }
        @Override public long optLong(int i, long fallback) { return ((Number) values[i]).longValue(); }
    }
    private static Json json(Object... entries) throws Exception {
        Json object = allocate(Json.class);
        object.values = new HashMap<>();
        for (int i = 0; i < entries.length; i += 2) object.values.put((String) entries[i], entries[i + 1]);
        return object;
    }
    private static Array array(Object... entries) throws Exception {
        Array array = allocate(Array.class);
        array.values = entries;
        return array;
    }

    private static void withoutActionBars() throws Exception {
        check(Controls.ACTION_BARS == 21 && Controls.actionBarCount() == 14,
                "removing the module hides extra bars without shrinking storage");
        Map<String, Object> values = new HashMap<>();
        Controls cfg = controls(values);
        int a = Controls.Ctl.A.ordinal();
        cfg.combo[0] = Controls.A;
        cfg.place[a][0] = .7f;
        call(cfg, "loadActionBars", new Class<?>[0]);
        String base = cfg.actionBarLayout[0];
        cfg.activeActionBar = 20;
        cfg.combo[0] = Controls.B;
        cfg.place[a][0] = .4f;
        cfg.actionBarName[20] = "弓箭栏";
        cfg.saveNow();
        String extra = cfg.actionBarLayout[20];
        Controls loaded = controls(values);
        call(loaded, "load", new Class<?>[0]);
        check(loaded.activeActionBar == 0 && loaded.combo[0] == Controls.A && loaded.place[a][0] == .7f,
                "an active hidden bar falls back to the saved base layout and combination");
        loaded.saveNow();
        check(base.equals(values.get("action_bar_layout_0")) && extra.equals(values.get("action_bar_layout_20"))
                        && "弓箭栏".equals(values.get("action_bar_name_20"))
                        && loaded.actionBarCombo[20][0] == Controls.B,
                "saving after removal preserves both the base and the hidden extra data");
        Object[] bars = new Object[Controls.ACTION_BARS];
        bars[0] = json("layout", base, "buttons", array(Controls.A));
        bars[20] = json("name", "弓箭栏", "layout", extra, "buttons", array(Controls.B));
        read(loaded, json("activeActionBar", 20, "actionBars", array(bars)));
        check(loaded.activeActionBar == 0 && loaded.combo[0] == Controls.A && loaded.place[a][0] == .7f
                        && extra.equals(loaded.actionBarLayout[20]) && "弓箭栏".equals(loaded.actionBarName[20])
                        && loaded.actionBarCombo[20][0] == Controls.B,
                "imports retain hidden slots while restoring the visible base");
        boolean rejected = false;
        try { loaded.useActionBar(14); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "the first hidden bar has no selection entry");
        System.out.println("Action-bar removal preserves all twenty-one stored slots: OK");
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].equals("--without-action-bars")) {
            withoutActionBars();
            return;
        }
        Map<String, Object> values = new HashMap<>();
        Controls cfg = controls(values);
        boolean targetLockRemoved = false;
        try { Controls.Ctl.valueOf("TARGET_LOCK"); }
        catch (IllegalArgumentException expected) { targetLockRemoved = true; }
        check(targetLockRemoved && cfg.shown[Controls.Ctl.MOD.ordinal()]
                        && Controls.shownByDefault(Controls.Ctl.MOD),
                "lock touch control is removed while MOD and camera swipe remain");
        int a = Controls.Ctl.A.ordinal(), combo1 = Controls.Ctl.COMBO1.ordinal();
        int wirebugA = Controls.Ctl.WIREBUG_A.ordinal(), wirebugX = Controls.Ctl.WIREBUG_X.ordinal(),
                wirebugB = Controls.Ctl.WIREBUG_B.ordinal();
        for (Controls.Ctl control : new Controls.Ctl[]{Controls.Ctl.WIREBUG_A, Controls.Ctl.WIREBUG_X,
                Controls.Ctl.WIREBUG_B, Controls.Ctl.WIREBUG_XA})
            check(cfg.buttons(control) == 0, "wirebug buttons have no output without their module");
        cfg.combo[0] = Controls.A | Controls.X;
        cfg.label[combo1] = "Counter";
        cfg.comboPad[0] = Controls.L | Controls.R;
        cfg.comboKey[0] = 99;
        cfg.label[a] = "基础;标签:中文";
        cfg.place[a][0] = .7f;
        cfg.wheelEnabled[0] = true;
        cfg.wheelCombo[0][0] = 8;
        call(cfg, "loadActionBars", new Class<?>[0]);
        check(cfg.activeActionBar == 0 && cfg.actionBarCombo[0][0] == (Controls.A | Controls.X), "legacy settings migrate into base bar");
        cfg.useActionBar(13);
        check(cfg.combo[0] == 0, "new bar starts with empty combos");
        check("Counter".equals(cfg.comboName(0)), "new bar copies the base layout combo name");
        cfg.combo[0] = Controls.B;
        cfg.label[combo1] = "回避;派生:中文";
        cfg.label[a] = "第十三栏";
        cfg.place[a][0] = .4f;
        cfg.place[wirebugA][0] = .77f;
        cfg.place[wirebugX][1] = .41f;
        cfg.wheelEnabled[0] = false;
        cfg.wheelCombo[0][0] = 3;
        check(cfg.comboPad[0] == (Controls.L | Controls.R) && cfg.comboKey[0] == 99, "physical bindings stay global");
        check(Arrays.equals(cfg.padCombos(), new long[] {Controls.L | Controls.R, Controls.B}), "physical bindings trigger active bar combo");
        cfg.useActionBar(0);
        check(cfg.combo[0] == (Controls.A | Controls.X) && cfg.place[a][0] == .7f && "基础;标签:中文".equals(cfg.label[a]), "base bar restores layout, combo and label");
        check("Counter".equals(cfg.comboName(0)), "base bar retains its own combo name");
        check(cfg.place[wirebugA][0] == Controls.HOME[wirebugA][0] &&
                cfg.place[wirebugX][1] == Controls.HOME[wirebugX][1] &&
                cfg.place[wirebugB][1] == Controls.HOME[wirebugB][1], "base bar has its own wirebug button layout");
        check(cfg.wheelEnabled[0] && cfg.wheelCombo[0][0] == 8, "base wheel settings restored");
        cfg.useActionBar(13);
        check(cfg.place[wirebugA][0] == .77f && cfg.place[wirebugX][1] == .41f, "other bar restores its wirebug button layout");
        check("回避;派生:中文".equals(cfg.comboName(0)), "other bar restores its own combo name");
        cfg.saveNow();
        Controls loaded = controls(values);
        call(loaded, "load", new Class<?>[0]);
        check(loaded.activeActionBar == 13 && loaded.combo[0] == Controls.B && loaded.place[a][0] == .4f && "第十三栏".equals(loaded.label[a]), "active bar survives preference reload");
        check("回避;派生:中文".equals(loaded.comboName(0)), "active bar combo name survives preference reload");
        loaded.useActionBar(0);
        check(loaded.combo[0] == (Controls.A | Controls.X) && "基础;标签:中文".equals(loaded.label[a]), "inactive bar survives preference reload");
        check("Counter".equals(loaded.comboName(0)), "inactive bar combo name survives preference reload");

        loaded.wheelEnabled[1] = true;
        loaded.wheelCombo[1][0] = 8;
        read(loaded, json());
        check(loaded.activeActionBar == 0 && loaded.actionBarLayout[13] == null, "old JSON discards previous bars");
        for (int wheel = 0; wheel < Controls.WHEELS; wheel++) {
            check(!loaded.wheelEnabled[wheel], "old JSON cannot retain previous wheel switch");
            check(Arrays.equals(loaded.wheelCombo[wheel], new int[] {1, 2, 3, 4}), "old JSON starts with default wheel mappings");
        }
        String stored = snapshot(cfg);
        read(loaded, json("activeActionBar", 1, "actionBars", array(
                json("layout", snapshot(loaded), "buttons", array(Controls.X)),
                json("layout", stored, "buttons", array(Controls.B)))));
        check(loaded.activeActionBar == 1 && loaded.combo[0] == Controls.B && "第十三栏".equals(loaded.label[a]), "JSON bar payload restores active data");
        check("回避;派生:中文".equals(loaded.comboName(0)), "JSON bar payload restores its combo name");

        Object[] namedBars = new Object[Controls.ACTION_BARS];
        for (int i = 0; i < namedBars.length; i++)
            namedBars[i] = json("name", "  动作栏 " + i + "  ", "layout", stored, "buttons", array(i + 1L));
        read(loaded, json("activeActionBar", 20, "actionBars", array(namedBars)));
        int expectedActive = Controls.actionBarCount() == 21 ? 20 : 0;
        check(loaded.activeActionBar == expectedActive && loaded.combo[0] == expectedActive + 1
                        && "动作栏 20".equals(loaded.actionBarName[20]) && loaded.actionBarCombo[20][0] == 21,
                "the twentieth custom bar imports its data and activates only when visible");
        loaded.saveNow();
        Controls namedReload = controls(values);
        call(namedReload, "load", new Class<?>[0]);
        for (int i = 0; i < Controls.ACTION_BARS; i++)
            check(("动作栏 " + i).equals(namedReload.actionBarName[i]) && namedReload.actionBarCombo[i][0] == i + 1L,
                    "all names and combinations survive a preference reload");
        read(loaded, json("activeActionBar", 13, "actionBars", array(Arrays.copyOf(namedBars, 14))));
        check(loaded.activeActionBar == 13 && "动作栏 13".equals(loaded.actionBarName[13]),
                "legacy fourteen-bar imports remain usable");
        for (int i = 14; i < Controls.ACTION_BARS; i++)
            check(loaded.actionBarName[i] == null && loaded.actionBarLayout[i] == null && loaded.actionBarCombo[i][0] == 0,
                    "legacy imports clear missing extra slots without leaking earlier names");
        read(loaded, json());
        for (String name : loaded.actionBarName) check(name == null, "old unnamed layouts clear previous bar names");
        loaded.combo[0] = Controls.B;
        read(loaded, json("activeActionBar", 13, "actionBars", array()));
        check(loaded.activeActionBar == 0 && loaded.actionBarLayout[0] != null && loaded.combo[0] == Controls.B, "missing base and active snapshots preserve imported controls in base");

        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "A:NaN,Infinity,-Infinity,1,0,0,0,100,0,100,0;@wheels:1,0,0;@wheel0:9,-1,8,0;");
        check(Float.isFinite(loaded.place[a][0]) && Float.isFinite(loaded.place[a][1]) && Float.isFinite(loaded.place[a][2]), "nonfinite snapshot coordinates fall back");
        check(Arrays.equals(loaded.wheelCombo[0], new int[] {0, 0, 8, 0}), "invalid imported slots are rejected rather than remapped");
        check(loaded.label[a] == null, "missing labels do not bleed across bars");
        check("Combo 1".equals(loaded.comboName(0)), "missing combo names return to the default number");
        boolean rejected = false;
        try { loaded.useActionBar(Controls.actionBarCount()); } catch (IllegalArgumentException expected) { rejected = true; }
        check(rejected, "bar index is checked");
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "A:0.7,0.46,1,1,0,0,0,100,0,100,0;");
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "TARGET_LOCK:0.72,0.23,0.8,1,0,0,0,100,0,100,0;A:0.7,0.46,1,1,0,0,0,100,0,100,0;");
        check(loaded.place[a][0] == .7f, "legacy lock layout entries are skipped without shifting other controls");
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "A:0.7,0.46,1,1,0,0,0,100,0,100,0;");
        check(loaded.place[wirebugA][0] == Controls.HOME[wirebugA][0] &&
                loaded.place[wirebugX][1] == Controls.HOME[wirebugX][1] &&
                loaded.place[wirebugB][0] == Controls.HOME[wirebugB][0] &&
                loaded.place[wirebugB][1] == Controls.HOME[wirebugB][1],
                "old saved bars initialize newly added wirebug controls");
        int run = Controls.Ctl.AUTO_RUN_R.ordinal();
        check(run == Controls.Ctl.PALAMUTE.ordinal() + 1 && !Controls.isButton(Controls.Ctl.AUTO_RUN_R)
                        && cfg.buttons(Controls.Ctl.AUTO_RUN_R) == 0,
                "run switch appends a layout slot without becoming a game button");
        loaded.place[run][0] = .18f;
        loaded.place[run][1] = .72f;
        loaded.shown[run] = false;
        loaded.icon[run] = 5;
        loaded.label[run] = "奔跑开关";
        String runLayout = snapshot(loaded);
        loaded.place[run][0] = .8f;
        loaded.shown[run] = true;
        loaded.icon[run] = 0;
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class}, runLayout);
        check(loaded.place[run][0] == .18f && loaded.place[run][1] == .72f && !loaded.shown[run]
                        && loaded.icon[run] == 5 && "奔跑开关".equals(loaded.label[run]),
                "run control location, visibility, icon and label round-trip through layouts");
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "A:0.7,0.46,1,1,0,0,0,100,0,100,0;");
        check(Arrays.equals(loaded.place[run], Controls.HOME[run]) && loaded.shown[run]
                        && loaded.icon[run] == 0 && loaded.label[run] == null,
                "older bars initialize run switch instead of inheriting another bar's position");
        int ammo = Controls.Ctl.HUD_AMMO.ordinal();
        loaded.place[ammo][0] = .3f;
        loaded.place[ammo][1] = .4f;
        String ammoLayout = snapshot(loaded);
        loaded.place[ammo][0] = .8f;
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class}, ammoLayout);
        check(loaded.place[ammo][0] == .3f && loaded.place[ammo][1] == .4f,
                "ammo HUD position round-trips through action bar layouts");
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class},
                "A:0.7,0.46,1,1,0,0,0,100,0,100,0;");
        check(Arrays.equals(loaded.place[ammo], Controls.HOME[ammo]),
                "old saved bars restore the ammo HUD game position");
        Method merge = Controls.class.getDeclaredMethod("appendBindings", long[].class, long[].class, boolean.class);
        merge.setAccessible(true);
        long[] baseBindings = {Controls.L, Controls.B, Controls.L | Controls.R, Controls.X};
        long[] independent = {Controls.L | Controls.R | Controls.ZL, Controls.A, Controls.ZR, Controls.Y};
        long[] merged = (long[]) merge.invoke(null, baseBindings, independent, true);
        check(Arrays.equals(merged, new long[] {Controls.L | Controls.R | Controls.ZL, Controls.A,
                Controls.L | Controls.R, Controls.X, Controls.ZR, Controls.Y, Controls.L, Controls.B}),
                "independent and touch bindings share specificity ordering without remapping their outputs");
        check(baseBindings[0] == Controls.L && independent[0] == (Controls.L | Controls.R | Controls.ZL), "binding merge leaves source slots unchanged");
        check(Arrays.equals((long[]) merge.invoke(null, new long[] {96, Controls.B}, new long[] {96, Controls.A}, false),
                new long[] {96, Controls.A}), "explicit independent key mapping takes priority without merging unrelated outputs");
        check(LayoutFiles.optionalPath("scene_layout/village/A.png") && LayoutFiles.optionalPath("wheel_icons/ZL_3.png"),
                "known module assets fit the archive path contract");
        for (String path : new String[] {"../A.png", "/A.png", "wheel_icons//A.png", "C:/A.png", "wheel_icons/A.jpg", "wheel_icons/../A.png"})
            check(!LayoutFiles.optionalPath(path), "module archive rejects unsafe or unexpected paths: " + path);
        System.out.println("Controls action-bar persistence tests passed.");
    }
}
