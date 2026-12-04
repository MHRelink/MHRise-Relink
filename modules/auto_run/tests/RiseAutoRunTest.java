package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import org.json.JSONObject;
import sun.misc.Unsafe;

public final class RiseAutoRunTest {
    private static final int R_STATE = RiseGameState.CAN_RUN | RiseGameState.HUNT_HUD | RiseGameState.RUN_R;
    private static final int ZR_STATE = RiseGameState.CAN_RUN | RiseGameState.HUNT_HUD | RiseGameState.RUN_ZR;
    private static final long SHOULDERS = Controls.L | Controls.R | Controls.ZL | Controls.ZR;

    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static SharedPreferences preferences(Map<String, Object> values) {
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                RiseAutoRunTest.class.getClassLoader(), new Class<?>[] {SharedPreferences.Editor.class}, (p, m, a) -> {
                    if (m.getName().equals("putBoolean")) { values.put((String) a[0], a[1]); return p; }
                    if (m.getName().equals("commit")) return true;
                    return null;
                });
        return (SharedPreferences) Proxy.newProxyInstance(RiseAutoRunTest.class.getClassLoader(),
                new Class<?>[] {SharedPreferences.class}, (p, m, a) -> {
                    if (m.getName().equals("edit")) return editor;
                    if (m.getName().equals("contains")) return values.containsKey(a[0]);
                    if (m.getName().equals("getBoolean")) return values.getOrDefault(a[0], a[1]);
                    return null;
                });
    }

    private static final class Json extends JSONObject {
        Map<String, Object> values;
        @Override public JSONObject put(String key, boolean value) { values.put(key, value); return this; }
        @Override public boolean has(String key) { return values.containsKey(key); }
        @Override public boolean optBoolean(String key, boolean fallback) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : fallback;
        }
    }

    private static Json json(String key, boolean value) throws Exception {
        Json json = json();
        json.put(key, value);
        return json;
    }

    private static Json json() throws Exception {
        Field field = Unsafe.class.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Json json = (Json) ((Unsafe) field.get(null)).allocateInstance(Json.class);
        json.values = new HashMap<>();
        return json;
    }

    @SuppressWarnings("unchecked")
    private static RiseOptionalModules bridge(RiseOptionalModules.Module... modules) throws Exception {
        Constructor<RiseOptionalModules> constructor = RiseOptionalModules.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RiseOptionalModules bridge = constructor.newInstance();
        Field field = RiseOptionalModules.class.getDeclaredField("modules");
        field.setAccessible(true);
        ArrayList<RiseOptionalModules.Module> values = (ArrayList<RiseOptionalModules.Module>) field.get(bridge);
        for (RiseOptionalModules.Module module : modules) values.add(module);
        return bridge;
    }

    private static void migration() throws Exception {
        for (int bits = 0; bits < 4; bits++) {
            Map<String, Object> values = new HashMap<>();
            values.put("auto_run_r", (bits & 1) != 0);
            values.put("auto_zr", (bits & 2) != 0);
            RiseAutoRun run = new RiseAutoRun();
            run.load(preferences(values));
            equal(bits == 0 ? 0 : 1, run.autoRunState(), "legacy effective state migrates");
            check(values.size() == 3 && values.get("auto_run_r").equals((bits & 1) != 0)
                    && values.get("auto_zr").equals((bits & 2) != 0), "migration only writes the new key");
            run.setEnabled(false);
            RiseAutoRun restored = new RiseAutoRun();
            restored.load(preferences(values));
            equal(0, restored.autoRunState(), "saved false takes precedence over legacy true after reload");
        }
        Map<String, Object> values = new HashMap<>();
        RiseAutoRun run = new RiseAutoRun();
        run.load(preferences(values));
        equal(0, run.autoRunState(), "new installation defaults off");
        check(values.size() == 1 && Boolean.FALSE.equals(values.get("auto_run_enabled")), "default migration is recorded once");
        run.setEnabled(true);
        RiseAutoRun restored = new RiseAutoRun();
        restored.load(preferences(values));
        equal(1, restored.autoRunState(), "new preference restores true");

        Json out = json();
        run.exportTo(out);
        check(Boolean.TRUE.equals(out.values.get("autoRunEnabled")) && !out.has("autoRunR"), "export uses only the new module key");
        Json mixed = json("autoRunEnabled", false);
        mixed.put("autoRunR", true);
        run.importFrom(mixed, json("autoZr", true));
        equal(0, run.autoRunState(), "new false wins over both legacy true values");
        run.importFrom(json("autoRunEnabled", true), json("autoZr", false));
        equal(1, run.autoRunState(), "new true wins over legacy false");
        for (int bits = 0; bits < 4; bits++) {
            run.importFrom(json("autoRunR", (bits & 1) != 0), json("autoZr", (bits & 2) != 0));
            equal(bits == 0 ? 0 : 1, run.autoRunState(), "legacy document values are combined");
        }
        run.importFrom(null, json("autoZr", false));
        equal(0, run.autoRunState(), "pure legacy ZR layout can disable the module");
        run.importFrom(null, json("autoZr", true));
        equal(1, run.autoRunState(), "pure legacy ZR layout can enable the module");
        run.importFrom(json("autoRunR", false), json());
        equal(0, run.autoRunState(), "missing legacy document value is false, not the current setting");
        run.setEnabled(true);
        run.importFrom(json(), json());
        run.importFrom(null, null);
        equal(1, run.autoRunState(), "documents without run fields preserve current state");
        run.importFrom(json("autoRunEnabled", false));
        check(Boolean.FALSE.equals(values.get("auto_run_enabled")) && values.size() == 1,
                "import persists the new key and never creates legacy keys");

        ArrayList<IntSupplier> getters = new ArrayList<>();
        ArrayList<IntConsumer> setters = new ArrayList<>();
        RiseOptionalModules.Menu menu = (RiseOptionalModules.Menu) Proxy.newProxyInstance(
                RiseAutoRunTest.class.getClassLoader(), new Class<?>[] {RiseOptionalModules.Menu.class}, (p, m, a) -> {
                    if (m.getName().equals("tr")) return a[1];
                    if (m.getName().equals("toggle")) {
                        check(((String) a[1]).contains("R") && ((String) a[1]).contains("ZR"), "menu explains game-selected R/ZR");
                        getters.add((IntSupplier) a[2]);
                        setters.add((IntConsumer) a[3]);
                    } else if (!m.getName().equals("tr")) throw new AssertionError("unexpected menu item: " + m.getName());
                    return null;
                });
        run.settings(menu, 4);
        check(getters.isEmpty(), "other settings pages contain no auto-run entry");
        run.settings(menu, 5);
        check(getters.size() == 1, "touch settings contain one shared switch");
        equal(0, getters.get(0).getAsInt(), "menu reads the shared state");
        setters.get(0).accept(1);
        equal(1, run.autoRunState(), "menu changes the same shared state");
        check(Boolean.TRUE.equals(values.get("auto_run_enabled")) && values.size() == 1, "menu persists only the new key");
    }

    private static void input() {
        RiseAutoRun run = new RiseAutoRun();
        check(run.replacesAutoZr(), "present module owns auto-run even while off");
        equal(0, run.runButtons(true, R_STATE, true, 1, 0, 0), "default disabled emits no button");
        run.setEnabled(true);
        for (int state : new int[] {R_STATE, ZR_STATE}) {
            long button = state == R_STATE ? Controls.R : Controls.ZR;
            run.reset();
            equal(0, run.runButtons(true, state, true, .29f, 0, 0), "below engage threshold");
            equal(button, run.runButtons(true, state, true, .30f, 0, 0), "30 percent engages selected run key");
            equal(button, run.runButtons(true, state, true, .20f, 0, 0), "20 percent holds selected run key");
            equal(0, run.runButtons(true, state, true, .19f, 0, 0), "below 20 percent releases");
            equal(0, run.runButtons(true, state, true, .25f, 0, 0), "stopped run needs full engage threshold");
            equal(button, run.runButtons(true, state, true, .22f, .22f, 0), "diagonal uses radial magnitude");
            for (long manual : new long[] {Controls.L, Controls.R, Controls.ZL, Controls.ZR, SHOULDERS})
                equal(button, run.runButtons(true, state, true, 1, 0, manual), "shoulder keys coexist without being emitted by module");
            for (long manual : new long[] {Controls.A, Controls.B, Controls.X, Controls.Y, Controls.PLUS, Controls.MINUS}) {
                equal(0, run.runButtons(true, state, true, 1, 0, manual | SHOULDERS), "action/menu key interrupts");
                equal(0, run.runButtons(true, state, true, .25f, 0, 0), "interrupt resets hysteresis");
                equal(button, run.runButtons(true, state, true, 1, 0, 0), "released action permits run again");
            }
            equal(0, run.runButtons(false, state, true, 1, 0, 0), "inactive or editing releases run");
            equal(0, run.runButtons(true, state, false, 1, 0, 0), "physical stick alone cannot start touch auto-run");
            equal(0, run.runButtons(true, state & ~RiseGameState.CAN_RUN, true, 1, 0, 0), "drawn weapon releases run");
            equal(0, run.runButtons(true, state | RiseGameState.MENU, true, 1, 0, 0), "menu blocks contradictory can-run state");
            equal(0, run.runButtons(true, state | RiseGameState.ITEM_POUCH, true, 1, 0, 0), "pouch blocks contradictory can-run state");
            for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
                equal(0, run.runButtons(true, state, true, bad, 1, 0), "nonfinite horizontal input releases");
                equal(0, run.runButtons(true, state, true, 1, bad, 0), "nonfinite vertical input releases");
            }
            equal(button, run.runButtons(true, state, true, 1, 0, 0), "finite input recovers");
        }
        equal(0, run.runButtons(true, R_STATE, true, .25f, 0, 0), "ZR to R mode change resets hysteresis");
        equal(Controls.R, run.runButtons(true, R_STATE, true, .30f, 0, 0), "new R mode starts at 30 percent");
        equal(0, run.runButtons(true, ZR_STATE, true, .25f, 0, 0), "R to ZR mode change resets hysteresis");
        equal(Controls.ZR, run.runButtons(true, ZR_STATE, true, 1, 0, 0), "new ZR mode emits no previous R bit");
        for (int state : new int[] {RiseGameState.CAN_RUN, R_STATE | RiseGameState.RUN_ZR, 0}) {
            equal(0, run.runButtons(true, state, true, 1, 0, 0), "unknown or ambiguous mode releases both keys");
            equal(0, run.runButtons(true, R_STATE, true, .25f, 0, 0), "invalid mode resets hysteresis");
            equal(Controls.R, run.runButtons(true, R_STATE, true, 1, 0, 0), "valid mode can recover");
        }
        equal(Controls.R, run.runButtons(true, RiseGameState.CAN_RUN | RiseGameState.VILLAGE | RiseGameState.RUN_R,
                true, 1, 0, 0), "village sheathed movement uses selected mode");
        run.reset();
        equal(0, run.runButtons(true, R_STATE, true, .25f, 0, 0), "explicit reset releases hysteresis");
        run.setEnabled(false);
        equal(0, run.runButtons(true, R_STATE, true, 1, 0, 0), "switching off releases selected key");
        check(run.replacesAutoZr(), "off switch still suppresses legacy auto-ZR");
    }

    private static void bridgeFallback() throws Exception {
        RiseOptionalModules empty = bridge();
        equal(-1, empty.autoRunState(), "missing provider hides shared entry");
        check(!empty.toggleAutoRun() && !empty.replacesAutoZr(), "missing provider restores original switch and output path");
        equal(0, empty.runButtons(true, R_STATE, true, 1, 0, 0), "missing provider adds no input");
        empty.importFrom(null, json("autoZr", true));
        RiseAutoZr fallback = new RiseAutoZr();
        equal(Controls.ZR, fallback.buttons(!empty.replacesAutoZr(), true, true, 1, 0, 0), "original auto-ZR remains usable after module removal");
        RiseAutoRun run = new RiseAutoRun();
        RiseOptionalModules shared = bridge(run);
        equal(0, shared.autoRunState(), "one module exposes one off state");
        check(shared.replacesAutoZr(), "disabled provider prevents two competing run paths");
        check(shared.toggleAutoRun(), "shared entry consumes its toggle");
        equal(1, shared.autoRunState(), "entry enables the module");
        equal(Controls.R, shared.runButtons(true, R_STATE, true, 1, 0, SHOULDERS), "bridge preserves selected R with shoulders");
        shared.importFrom(null, json("autoZr", false));
        equal(0, shared.autoRunState(), "bridge forwards root-only legacy import");
        shared.importFrom(json("autoRunEnabled", true), json("autoZr", false));
        equal(1, shared.autoRunState(), "bridge forwards new import with priority");
        shared.reset();
        equal(0, shared.runButtons(true, R_STATE, true, .25f, 0, 0), "bridge reset releases hysteresis");
        check(shared.toggleAutoRun(), "shared entry can switch off");
        equal(0, shared.runButtons(true, ZR_STATE, true, 1, 0, 0), "off entry emits neither run key");
        equal(-1, RiseOptionalModules.EMPTY.autoRunState(), "test leaves shared empty bridge untouched");
    }

    public static void main(String[] args) throws Exception {
        migration();
        input();
        bridgeFallback();
        System.out.println("Unified auto-run module tests passed.");
    }
}
