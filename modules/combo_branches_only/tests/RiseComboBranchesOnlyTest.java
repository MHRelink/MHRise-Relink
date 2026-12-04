package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import sun.misc.Unsafe;

public final class RiseComboBranchesOnlyTest {
    private static final Unsafe UNSAFE;
    static {
        try {
            Field field = Unsafe.class.getDeclaredField("theUnsafe");
            field.setAccessible(true);
            UNSAFE = (Unsafe) field.get(null);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @SuppressWarnings("unchecked")
    private static RiseOptionalModules bridge(RiseOptionalModules.Module... implementations) throws Exception {
        Constructor<RiseOptionalModules> constructor = RiseOptionalModules.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        RiseOptionalModules bridge = constructor.newInstance();
        Field field = RiseOptionalModules.class.getDeclaredField("modules");
        field.setAccessible(true);
        ArrayList<RiseOptionalModules.Module> modules = (ArrayList<RiseOptionalModules.Module>) field.get(bridge);
        modules.addAll(Arrays.asList(implementations));
        return bridge;
    }

    private static Object call(TouchPad touch, String name, Class<?>[] types, Object... arguments) throws Exception {
        Method method = TouchPad.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(touch, arguments);
    }

    private static boolean visible(TouchPad touch, Controls.Ctl control) throws Exception {
        return (boolean) call(touch, "active", new Class<?>[] {Controls.Ctl.class}, control);
    }

    public static void main(String[] args) throws Exception {
        RiseComboBranchesOnly module = new RiseComboBranchesOnly();
        module.load(null);
        module.reset();
        RiseOptionalModules enabled = bridge(module);
        RiseOptionalModules absent = bridge();
        check(!module.standaloneCombosVisible() && !enabled.standaloneCombosVisible(), "module removes standalone buttons without settings");
        check(absent.standaloneCombosVisible() && RiseOptionalModules.EMPTY.standaloneCombosVisible(), "removal restores default policy");
        check(enabled.controlsVisible(), "ordinary controls stay visible");

        Controls cfg = (Controls) UNSAFE.allocateInstance(Controls.class);
        set(cfg, "optional", enabled);
        set(cfg, "touchOn", true);
        boolean[] shown = new boolean[Controls.Ctl.values().length];
        Arrays.fill(shown, true);
        set(cfg, "shown", shown);
        long[] combo = new long[Controls.COMBOS];
        Arrays.fill(combo, Controls.ZR | Controls.A);
        set(cfg, "combo", combo);
        boolean[] wheels = new boolean[Controls.WHEELS];
        int[][] mappings = new int[Controls.WHEELS][Controls.WHEEL_BUTTONS];
        set(cfg, "wheelEnabled", wheels);
        set(cfg, "wheelCombo", mappings);
        long[] pad = new long[Controls.COMBOS];
        int[] keys = new int[Controls.COMBOS];
        pad[0] = Controls.L | Controls.R;
        keys[0] = 96;
        set(cfg, "comboPad", pad);
        set(cfg, "comboKey", keys);
        set(cfg, "mapKey", new int[Controls.BUTTONS.length]);
        TouchPad touch = (TouchPad) UNSAFE.allocateInstance(TouchPad.class);
        set(touch, "cfg", cfg);

        for (boolean editing : new boolean[] {false, true}) {
            touch.editing = editing;
            for (Controls.Ctl control : Controls.Ctl.values())
                if (control.combo()) check(!visible(touch, control), "standalone slot hidden in game and editor: " + control);
            for (Controls.Ctl control : new Controls.Ctl[] {Controls.Ctl.A, Controls.Ctl.B, Controls.Ctl.X, Controls.Ctl.ZR, Controls.Ctl.LSTICK, Controls.Ctl.MENU})
                check(visible(touch, control), "ordinary control is unaffected: " + control);
        }
        for (int i = 0; i < 9; i++)
            check((boolean) call(touch, "barVisible", new Class<?>[] {int.class}, i) == (i != 3 && i != 4), "only independent-button Add/Delete are hidden");

        for (int wheel = 0; wheel < Controls.WHEELS; wheel++) {
            wheels[wheel] = true;
            for (int branch = 0; branch < Controls.WHEEL_BUTTONS; branch++) {
                int slot = (wheel * Controls.WHEEL_BUTTONS + branch) % Controls.COMBOS;
                combo[slot] = Controls.X | (1L << (slot + 6));
                mappings[wheel][branch] = slot + 1;
                check((long) call(touch, "wheelButton", new Class<?>[] {int.class, int.class}, wheel, branch) == combo[slot], "branch resolves hidden combo contents");
            }
        }
        long[] beforePad = cfg.padCombos(), beforeKeys = cfg.padMapping(), beforeCombo = combo.clone();
        set(cfg, "optional", absent);
        Arrays.fill(wheels, false);
        for (boolean editing : new boolean[] {false, true}) {
            touch.editing = editing;
            for (Controls.Ctl control : Controls.Ctl.values())
                if (control.combo()) check(visible(touch, control), "removal restores populated standalone slot: " + control);
        }
        for (int i = 0; i < 9; i++)
            check((boolean) call(touch, "barVisible", new Class<?>[] {int.class}, i), "removal restores editor entry");
        check(Arrays.equals(beforeCombo, combo), "policy does not mutate configured combos");
        check(Arrays.equals(beforePad, cfg.padCombos()), "controller bindings are preserved");
        check(Arrays.equals(beforeKeys, cfg.padMapping()), "keyboard bindings are preserved");
        check(shown[Controls.Ctl.COMBO1.ordinal()], "saved layout visibility is preserved for module removal");
        check(enabled.runButtons(true, RiseGameState.HUNT_HUD, true, 1, 0, 0) == 0, "module contributes no gameplay input");
        System.out.println("Combo branch-only visibility, branch routing, bindings and removal tests passed.");
    }
}
