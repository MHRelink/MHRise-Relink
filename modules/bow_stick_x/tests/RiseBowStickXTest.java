package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;

public final class RiseBowStickXTest {
    private static final int STATE = RiseGameState.HUNT_HUD | RiseGameState.BOW;
    private static final int[] MODES = {RiseGameState.BOW_CHARGE_R, RiseGameState.BOW_CHARGE_X, RiseGameState.BOW_CHARGE_ZR};
    private static final long[] BUTTONS = {Controls.R, Controls.X, Controls.ZR};
    private static final long SHOULDERS = Controls.R | Controls.ZL | Controls.ZR;

    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual);
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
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

    private static long moving(RiseOptionalModules bridge, long manual) {
        return bridge.stickButtons(true, STATE | RiseGameState.BOW_CHARGE_X, true, .5f, 0, manual);
    }

    private static void input() {
        RiseBowStickX bow = new RiseBowStickX();
        bow.load(null);
        bow.settings(null, 5);
        int state = STATE | RiseGameState.BOW_CHARGE_X;
        equal(Controls.X, bow.stickButtons(true, state, true, 1, 0, 0), "module is active without settings or preferences");
        for (int i = 0; i < MODES.length; i++) {
            int selected = STATE | MODES[i];
            equal(BUTTONS[i], bow.stickButtons(true, selected, true, 1, 0, 0), "uses the game's selected charge key");
            equal(BUTTONS[i], bow.stickButtons(true, selected, true, 1, 0, 0), "holds the key continuously for charge");
            equal(0, bow.stickButtons(true, selected, true, 0, 0, 0), "neutral releases every charge mode");
            equal(0, bow.stickButtons(false, selected, true, 1, 0, 0), "inactive input releases every charge mode");
            equal(0, bow.stickButtons(true, selected, false, 1, 0, 0), "touch release stops every charge mode");
            equal(BUTTONS[i] == Controls.X ? Controls.X : 0,
                    bow.stickButtons(true, selected, true, 1, 0, Controls.X),
                    "manual X interrupts shoulder charge and coexists only with X charge");
        }
        for (int invalid : new int[] {0, MODES[0] | MODES[1], MODES[0] | MODES[2], MODES[1] | MODES[2],
                MODES[0] | MODES[1] | MODES[2]})
            equal(0, bow.stickButtons(true, STATE | invalid, true, 1, 0, 0), "missing or ambiguous charge mode releases input");
        for (float[] position : new float[][] {{.0001f, 0}, {0, -.0001f}, {-.5f, .5f}})
            equal(Controls.X, bow.stickButtons(true, state, true, position[0], position[1], 0),
                    "nonzero input already passed the existing dead zone");
        equal(0, bow.stickButtons(true, state, true, 0, 0, 0), "returning to dead zone releases X");
        equal(0, bow.stickButtons(true, state, false, 1, 0, 0), "physical stick or released touch has no ownership");
        equal(0, bow.stickButtons(false, state, true, 1, 0, 0), "editing or inactive input releases X");
        for (int unavailable : new int[] {0, RiseGameState.HUNT_HUD, RiseGameState.BOW,
                STATE | RiseGameState.MENU, STATE | RiseGameState.ITEM_POUCH, STATE | RiseGameState.LOADING,
                STATE | RiseGameState.CAN_RUN})
            for (int mode : MODES)
                equal(0, bow.stickButtons(true, unavailable | mode, true, 1, 0, 0), "non-bow or unavailable HUD releases charge");
        for (float bad : new float[] {Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY}) {
            equal(0, bow.stickButtons(true, state, true, bad, 1, 0), "invalid horizontal input releases X");
            equal(0, bow.stickButtons(true, state, true, 1, bad, 0), "invalid vertical input releases X");
        }
        for (long manual : new long[] {Controls.A, Controls.B, Controls.Y, Controls.L, Controls.PLUS, Controls.MINUS})
            for (int mode : MODES)
                equal(0, bow.stickButtons(true, STATE | mode, true, 1, 0, manual | SHOULDERS), "manual action takes priority");
        for (long manual : new long[] {Controls.X, Controls.R, Controls.ZL, Controls.ZR, Controls.X | SHOULDERS}) {
            long added = bow.stickButtons(true, state, true, 1, 0, manual);
            equal(Controls.X, added, "manual X and shoulders coexist, including ZL aiming");
            equal(manual | Controls.X, manual | added, "OR merge retains original manual input");
        }
        bow.reset();
        equal(0, bow.stickButtons(true, STATE, true, 0, 0, 0), "reset retains no held X");
        equal(Controls.X, bow.stickButtons(true, state, true, .001f, 0, 0), "valid movement resumes immediately without state");
        equal(-1, bow.autoRunState(), "bow module owns no auto-run state");
        check(!bow.toggleAutoRun() && !bow.replacesAutoZr(), "bow module never changes the run switch or fallback");
        equal(0, bow.runButtons(true, STATE, true, 1, 0, 0), "bow module contributes only through its own hook");
    }

    private static void isolation() throws Exception {
        RiseOptionalModules empty = bridge();
        RiseOptionalModules bow = bridge(new RiseBowStickX());
        equal(0, moving(empty, 0), "absent module adds no X");
        equal(Controls.X, moving(bow, 0), "optional bridge invokes the bow hook");
        equal(0, bow.stickButtons(true, RiseGameState.HUNT_HUD, true, 1, 0, 0), "weapon change releases X immediately");
        equal(0, bow.stickButtons(true, STATE, true, 0, 0, 0), "bridge propagates neutral release");
        equal(0, RiseOptionalModules.EMPTY.stickButtons(true, STATE, true, 1, 0, 0), "shared empty bridge remains untouched");

        RiseOptionalModules.Module run;
        try {
            Constructor<?> constructor = Class.forName("io.github.iamwilmar.mhriseport.RiseAutoRun").getDeclaredConstructor();
            constructor.setAccessible(true);
            run = (RiseOptionalModules.Module) constructor.newInstance();
        } catch (ClassNotFoundException removed) {
            System.out.println("Auto-run integration skipped: independent auto-run module is removed.");
            return;
        }
        check(run.toggleAutoRun(), "independent auto-run module can enable itself");
        RiseOptionalModules both = bridge(new RiseBowStickX(), run);
        int state = STATE;
        RiseAutoZr original = new RiseAutoZr();
        for (int i = 0; i < MODES.length; i++) for (int runMode : new int[] {RiseGameState.RUN_R, RiseGameState.RUN_ZR}) {
            int sample = state | MODES[i] | runMode;
            long assisted = both.stickButtons(true, sample, true, 1, 0, 0);
            check(assisted != 0, "recognized bow always selects one charge key");
            equal(0, both.runButtons(assisted == 0, sample, true, 1, 0, assisted), "any stick action suspends independent auto-run");
            equal(0, original.buttons(assisted == 0, true, true, 1, 0, assisted), "any stick action suspends legacy auto-ZR");
            int sheathed = sample | RiseGameState.CAN_RUN;
            assisted = both.stickButtons(true, sheathed, true, 1, 0, 0);
            equal(0, assisted, "sheathed bow releases charge even if a stale charge mode remains");
            long runButton = runMode == RiseGameState.RUN_R ? Controls.R : Controls.ZR;
            equal(runButton, both.runButtons(assisted == 0, sheathed, true, 1, 0, assisted),
                    "sheathed bow permits the game-selected auto-run key");
            equal(BUTTONS[i],
                    both.stickButtons(true, sample, true, 1, 0, 0), "drawing the bow resumes the selected charge key");
            equal(0, both.runButtons(true, sample, true, 1, 0, 0), "drawn bow disables auto-run independently");
        }
        equal(1, both.autoRunState(), "bow movement never toggles auto-run off");
        RiseOptionalModules runOnly = bridge(run);
        equal(0, moving(runOnly, 0), "removing bow restores zero assistance");
        equal(Controls.ZR, runOnly.runButtons(true, state | RiseGameState.CAN_RUN | RiseGameState.RUN_ZR, true, 1, 0, 0), "remaining run module still works independently");
        equal(Controls.R, both.runButtons(true, state | RiseGameState.CAN_RUN | RiseGameState.RUN_R, true, 1, 0, 0), "run resumes when charge ends");
    }

    public static void main(String[] args) throws Exception {
        input();
        isolation();
        System.out.println("Bow left-stick charge module tests passed.");
    }
}
