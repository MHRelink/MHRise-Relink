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
        int state = STATE | RiseGameState.BOW_CHARGE_X;
        check(bow.isEnabled(), "module remains enabled by default for existing installs");
        equal(Controls.X, bow.stickButtons(true, state, true, 1, 0, 0), "module is active by default without preferences");
        bow.setEnabled(false);
        check(!bow.isEnabled(), "module switch disables left-stick bow charge");
        for (int mode : MODES)
            equal(0, bow.stickButtons(true, STATE | mode, true, 1, 0, 0), "disabled module adds no charge input");
        bow.setEnabled(true);
        check(bow.isEnabled(), "module switch re-enables left-stick bow charge");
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
            for (int mode : MODES) {
                bow.stickButtons(false, state, false, 0, 0, 0);
                equal(0, bow.stickButtons(true, STATE | mode, true, 1, 0, manual | SHOULDERS), "manual action takes priority");
            }
        bow.stickButtons(false, state, false, 0, 0, 0);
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
            equal(0, both.stickButtons(true, sample, true, 1, 0, Controls.Y), "manual sheathe releases charge through the optional bridge");
            equal(0, both.stickButtons(true, sample, true, 1, 0, 0), "bridge keeps charging paused after Y key-up");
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

    private static void sheathing() {
        for (int i = 0; i < MODES.length; i++) {
            RiseBowStickX bow = new RiseBowStickX();
            int state = STATE | MODES[i];
            equal(BUTTONS[i], bow.stickButtons(true, state, true, 1, 0, 0), "moving begins charge before sheathing");
            equal(Controls.Y, Controls.Y | bow.stickButtons(true, state, true, 1, 0, Controls.Y),
                    "sheathe input is forwarded without an automatic charge key");
            for (int frame = 0; frame < 20; frame++)
                equal(0, bow.stickButtons(true, state, true, 1, 0, 0),
                        "releasing Y must not resume charge before the sheathing animation completes");
            for (int mode : MODES)
                equal(0, bow.stickButtons(true, STATE | mode, true, 1, 0, Controls.ZL),
                        "operation mode changes and aiming must not cancel a pending sheathe");
            equal(0, bow.stickButtons(true, RiseGameState.HUNT_HUD, true, 1, 0, 0), "temporarily missing bow mode stays released");
            bow.reset();
            equal(0, bow.stickButtons(true, 0, true, 1, 0, 0), "temporarily missing HUD stays released");
            bow.reset();
            equal(0, bow.stickButtons(true, state, true, 1, 0, 0), "a returning bow mode cannot restart pending charge");
            for (int blocked : new int[] {RiseGameState.MENU, RiseGameState.ITEM_POUCH, RiseGameState.LOADING}) {
                equal(0, bow.stickButtons(true, state | blocked, true, 1, 0, 0), "blocked HUD stays released");
                equal(0, bow.stickButtons(true, state, true, 1, 0, 0), "closing blocked HUD preserves pending sheathe");
            }
            equal(0, bow.stickButtons(true, RiseGameState.HUNT_HUD | RiseGameState.CAN_RUN | RiseGameState.RUN_R,
                    true, 1, 0, 0), "confirmed sheathing clears the pending action without charging");
            equal(BUTTONS[i], bow.stickButtons(true, state, true, 1, 0, 0), "drawing again permits charge without lifting the stick");
            bow.stickButtons(true, state, true, 1, 0, Controls.Y);
            equal(0, bow.stickButtons(true, state, true, 0, 0, 0), "recentering clears the pending sheathe");
            equal(BUTTONS[i], bow.stickButtons(true, state, true, .5f, 0, 0), "a fresh stick movement can charge again");
            bow.stickButtons(true, state, true, 1, 0, Controls.Y);
            bow.stickButtons(true, state, false, 0, 0, 0);
            equal(BUTTONS[i], bow.stickButtons(true, state, true, 1, 0, 0), "releasing stick ownership clears the pending sheathe");
            bow.stickButtons(true, state, true, 1, 0, Controls.Y);
            bow.reset();
            equal(0, bow.stickButtons(true, state, true, 1, 0, 0), "generic HUD reset preserves the pending sheathe");
            bow.stickButtons(false, state, true, 1, 0, 0);
            equal(BUTTONS[i], bow.stickButtons(true, state, true, 1, 0, 0), "inactive lifecycle input clears the pending sheathe");
            equal(0, bow.stickButtons(true, 0, true, 1, 0, Controls.Y), "Y during a transient HUD gap releases charge");
            equal(0, bow.stickButtons(true, state, true, 1, 0, 0), "Y captured during HUD gap still pauses after recovery");
            for (int blocked : new int[] {RiseGameState.MENU, RiseGameState.ITEM_POUCH, RiseGameState.LOADING}) {
                bow.stickButtons(true, state, true, 0, 0, 0);
                equal(0, bow.stickButtons(true, state | blocked, true, 1, 0, Controls.Y), "Y in blocked HUD is not a sheathe request");
                equal(BUTTONS[i], bow.stickButtons(true, state, true, 1, 0, 0), "blocked HUD cannot create a new pause");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        sheathing();
        input();
        isolation();
        System.out.println("Bow left-stick charge module tests passed.");
    }
}
