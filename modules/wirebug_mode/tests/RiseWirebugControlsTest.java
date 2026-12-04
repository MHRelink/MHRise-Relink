package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public final class RiseWirebugControlsTest {
    private static final Controls.Ctl XA = Controls.Ctl.WIREBUG_XA;
    private static final Controls.Ctl[] TARGETS = {Controls.Ctl.WIREBUG_A, Controls.Ctl.WIREBUG_X,
            Controls.Ctl.WIREBUG_B, XA};
    private static final long[] SOURCES = {Controls.ZL | Controls.A, Controls.ZL | Controls.X,
            Controls.ZL | Controls.B, Controls.ZL | Controls.X | Controls.A};

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": expected " + expected + ", got " + actual);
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

    private static Controls controls(Map<String, Object> values, RiseOptionalModules modules) throws Exception {
        Method factory = ControlsActionBarsTest.class.getDeclaredMethod("controls", Map.class);
        factory.setAccessible(true);
        Controls cfg = (Controls) factory.invoke(null, values);
        Field optional = Controls.class.getDeclaredField("optional");
        optional.setAccessible(true);
        optional.set(cfg, modules);
        return cfg;
    }

    private static Object call(Controls cfg, String name, Class<?>[] types, Object... arguments) throws Exception {
        Method method = Controls.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(cfg, arguments);
    }

    private static void layout(RiseOptionalModules enabled, RiseOptionalModules absent) throws Exception {
        check(XA.ordinal() == Controls.Ctl.HUD_AMMO.ordinal() + 1 && Controls.Ctl.HUD_AMMO.ordinal() == 38,
                "new button appends after the original controls without changing their ordinals");
        check(Controls.HOME.length == Controls.Ctl.values().length, "every control has a default layout");
        check(!XA.hud() && !XA.combo() && Controls.isButton(XA), "XA is its own editable touch button");
        Map<String, Object> values = new HashMap<>();
        Controls cfg = controls(values, enabled);
        int slot = XA.ordinal(), a = Controls.Ctl.A.ordinal();
        Controls removed = controls(new HashMap<>(), absent);
        for (int i = 0; i < TARGETS.length; i++) {
            check(Controls.isButton(TARGETS[i]) && !TARGETS[i].combo() && !TARGETS[i].hud(),
                    "four wirebug controls have their own editable identities");
            equal(SOURCES[i], cfg.buttons(TARGETS[i]), "installed module exposes each literal source");
            equal(0, removed.buttons(TARGETS[i]), "removed module disables all four sources");
        }
        cfg.saveNow();
        cfg.useActionBar(1);
        cfg.place[slot][0] = .61f;
        cfg.place[slot][1] = .43f;
        cfg.place[slot][2] = 1.2f;
        cfg.shown[slot] = false;
        cfg.shape[slot] = 3;
        cfg.hold[slot] = true;
        cfg.fit[slot] = true;
        cfg.alpha[slot] = 70;
        cfg.color[slot] = 2;
        cfg.outline[slot] = 140;
        cfg.label[slot] = "翔虫 XA";
        cfg.place[a][0] = .67f;
        cfg.saveNow();
        String saved = cfg.actionBarLayout[1];
        check(saved.contains("WIREBUG_XA:") && saved.contains("@label.WIREBUG_XA:"),
                "bar snapshot stores the new control and its label");
        cfg.useActionBar(0);
        check(cfg.place[slot][0] == Controls.HOME[slot][0] && !cfg.hold[slot] && cfg.shown[slot],
                "base bar retains its own default XA layout");
        cfg.useActionBar(1);
        check(cfg.place[slot][0] == .61f && cfg.place[slot][1] == .43f && cfg.place[slot][2] == 1.2f
                        && !cfg.shown[slot] && cfg.hold[slot] && "翔虫 XA".equals(cfg.label[slot]),
                "switching bars restores the saved XA layout");
        Controls loaded = controls(values, enabled);
        call(loaded, "load", new Class<?>[0]);
        check(loaded.activeActionBar == 1 && loaded.place[slot][0] == .61f && !loaded.shown[slot]
                        && loaded.shape[slot] == 3 && loaded.hold[slot] && loaded.fit[slot]
                        && loaded.alpha[slot] == 70 && loaded.color[slot] == 2 && loaded.outline[slot] == 140
                        && "翔虫 XA".equals(loaded.label[slot]),
                "preference round trip restores XA independently of other modules");

        StringBuilder legacy = new StringBuilder();
        for (String entry : saved.split(";"))
            if (!entry.startsWith("WIREBUG_XA:") && !entry.startsWith("@label.WIREBUG_XA:"))
                legacy.append(entry).append(';');
        call(loaded, "applyActionBarLayout", new Class<?>[] {String.class}, legacy.toString());
        check(loaded.place[slot][0] == Controls.HOME[slot][0] && loaded.place[slot][1] == Controls.HOME[slot][1]
                        && loaded.place[slot][2] == Controls.HOME[slot][2] && loaded.shown[slot]
                        && loaded.shape[slot] == 0 && !loaded.hold[slot] && !loaded.fit[slot]
                        && loaded.alpha[slot] == 100 && loaded.color[slot] == 0 && loaded.outline[slot] == 100
                        && loaded.label[slot] == null && loaded.place[a][0] == .67f,
                "legacy bars reset only the missing XA control instead of inheriting the previous bar");
    }

    public static void main(String[] args) throws Exception {
        RiseWirebugMode module = new RiseWirebugMode();
        module.load(null);
        module.reset();
        module.settings(null, 0);
        RiseOptionalModules enabled = bridge(module), absent = bridge();
        RiseOptionalModules.Module passthrough = new RiseOptionalModules.Module() {};
        check(module.wirebugControlsEnabled() && enabled.wirebugControlsEnabled(), "module owns all four wirebug buttons");
        check(!passthrough.wirebugControlsEnabled() && !absent.wirebugControlsEnabled()
                        && !RiseOptionalModules.EMPTY.wirebugControlsEnabled(),
                "absent and empty providers hide all four buttons");
        check(bridge(passthrough, module).wirebugControlsEnabled() && bridge(module, passthrough).wirebugControlsEnabled(),
                "unrelated modules cannot disable the independent provider");

        for (int state : new int[] {0, RiseGameState.MENU, RiseGameState.CAN_RUN, RiseGameState.VILLAGE,
                RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_L,
                RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_ZL,
                RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_R,
                RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_ZR,
                RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_L | RiseGameState.WIREBUG_R,
                RiseGameState.HUNT_HUD | RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING}) {
            equal(Controls.ZL | Controls.B,
                    enabled.controlButtons(Controls.Ctl.WIREBUG_B, state, Controls.ZL | Controls.B),
                    "wirefall B retains its original ZL+B behavior in every mode");
            equal(0, enabled.controlButtons(Controls.Ctl.WIREBUG_B, state, 0), "released wirefall stays released");
        }
        layout(enabled, absent);
        System.out.println("Unified four-button wirebug ownership, mode, removal and layout checks passed.");
    }
}
