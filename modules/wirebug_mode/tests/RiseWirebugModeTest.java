package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;

public final class RiseWirebugModeTest {
    private static final Controls.Ctl[] TARGETS = {Controls.Ctl.WIREBUG_A, Controls.Ctl.WIREBUG_X, Controls.Ctl.WIREBUG_XA};
    private static final int[] MODES = {RiseGameState.WIREBUG_L, RiseGameState.WIREBUG_ZL,
            RiseGameState.WIREBUG_R, RiseGameState.WIREBUG_ZR};
    private static final long[] SHOULDERS = {Controls.L, Controls.ZL, Controls.R, Controls.ZR};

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

    public static void main(String[] args) throws Exception {
        RiseWirebugMode module = new RiseWirebugMode();
        module.load(null);
        module.reset();
        module.settings(null, 0);
        RiseOptionalModules enabled = bridge(module), absent = bridge();
        RiseOptionalModules.Module passthrough = new RiseOptionalModules.Module() {};
        for (Controls.Ctl control : TARGETS) {
            long face = control == Controls.Ctl.WIREBUG_A ? Controls.A
                    : control == Controls.Ctl.WIREBUG_X ? Controls.X : Controls.X | Controls.A;
            long original = Controls.ZL | face;
            for (int i = 0; i < MODES.length; i++) {
                int state = RiseGameState.HUNT_HUD | MODES[i];
                equal(SHOULDERS[i] | face, enabled.controlButtons(control, state, original), "current game shoulder and original action");
                equal(SHOULDERS[i] | face, enabled.controlButtons(control, state, original), "held touch retains original mask and uses current mode");
                equal(0, enabled.controlButtons(control, state, 0), "released touch never creates a shoulder press");
                equal(SHOULDERS[i] | face | Controls.Y,
                        enabled.controlButtons(control, state, original | Controls.Y | Controls.R | Controls.ZR | Controls.L),
                        "replace old shoulders while preserving all non-shoulder content");
                equal(original, absent.controlButtons(control, state, original), "removed module restores literal original binding");
                equal(original, RiseOptionalModules.EMPTY.controlButtons(control, state, original), "EMPTY bridge preserves original binding");
                equal(original, passthrough.controlButtons(control, state, original), "default hook is transparent");
            }
            for (int selection = 0; selection < 16; selection++) {
                int state = RiseGameState.HUNT_HUD;
                long expected = 0;
                for (int i = 0; i < MODES.length; i++) if ((selection & (1 << i)) != 0) state |= MODES[i];
                if (Integer.bitCount(selection) == 1) expected = face | SHOULDERS[Integer.numberOfTrailingZeros(selection)];
                equal(expected, enabled.controlButtons(control, state, original), "only one verified shoulder is accepted");
            }
            for (int state : new int[] {0, RiseGameState.MENU, RiseGameState.CAN_RUN,
                    RiseGameState.HUNT_HUD | RiseGameState.MENU, RiseGameState.HUNT_HUD | RiseGameState.ITEM_POUCH,
                    RiseGameState.HUNT_HUD | RiseGameState.LOADING})
                for (int mode : MODES)
                    equal(0, enabled.controlButtons(control, state | mode, original), "unavailable game state suppresses shortcut");
            for (int i = 0; i < MODES.length; i++)
                equal(SHOULDERS[i] | face,
                        enabled.controlButtons(control, RiseGameState.VILLAGE | MODES[i], original),
                        "village shortcut follows the current operation type");
            equal(Controls.ZR | face,
                    enabled.controlButtons(control, RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_ZR
                            | RiseGameState.CAN_RUN | RiseGameState.VILLAGE | RiseGameState.RUN_R | RiseGameState.BOW_CHARGE_X, original),
                    "independent state ignores other module choices and permits sheathed HUD use");
        }
        long literal = Controls.ZL | Controls.A;
        for (Controls.Ctl control : Controls.Ctl.values()) {
            if (control == Controls.Ctl.WIREBUG_A || control == Controls.Ctl.WIREBUG_X || control == Controls.Ctl.WIREBUG_XA) continue;
            for (int state : new int[] {0, RiseGameState.MENU, RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_R})
                equal(literal, enabled.controlButtons(control, state, literal), "ordinary controls, B and configured combos stay literal: " + control);
        }
        equal(literal, enabled.controlButtons(null, RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_R, literal),
                "wheel-branch and game touches with no control retain their raw combination");
        equal(0, enabled.controlButtons(null, 0, 0), "empty null touch stays empty");

        RiseOptionalModules.Module extra = new RiseOptionalModules.Module() {
            @Override long controlButtons(Controls.Ctl control, int state, long original) { return original | Controls.Y; }
        };
        equal(Controls.R | Controls.A | Controls.Y,
                bridge(extra, module).controlButtons(Controls.Ctl.WIREBUG_A,
                        RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_R, literal),
                "bridge passes each transform result to the next module");
        equal(Controls.R | Controls.A | Controls.Y,
                bridge(module, extra).controlButtons(Controls.Ctl.WIREBUG_A,
                        RiseGameState.HUNT_HUD | RiseGameState.WIREBUG_R, literal),
                "independent non-shoulder modules compose in either order");
        System.out.println("Wirebug operation-mode module tests passed.");
    }
}
