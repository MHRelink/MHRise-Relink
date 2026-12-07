package io.github.iamwilmar.mhriseport;

public final class RiseHudAdjustmentModuleTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        RiseHudAdjustmentModule module = new RiseHudAdjustmentModule();
        check(module.hudAdjustmentAvailable(), "the optional module exposes its dedicated HUD page");
        check(!module.hudAdjustmentEditing(), "the HUD editor starts inactive");
        module.hudAdjustmentEditing(true);
        check(module.hudAdjustmentEditing(), "the HUD editor has an independent active state");

        float[][] positions = new float[Controls.Ctl.values().length][];
        for (int i = 0; i < positions.length; i++) positions[i] = new float[] {.25f, .75f, 1};
        int button = Controls.Ctl.A.ordinal();
        module.resetHudLayout(positions);
        check(positions[button][0] == .25f && positions[button][1] == .75f,
                "resetting HUD frames leaves touch-button coordinates unchanged");
        for (int i = 0; i < RiseHudEditor.PART_COUNT; i++) {
            Controls.Ctl part = RiseHudEditor.part(i);
            check(positions[part.ordinal()][0] == RiseHudEditor.homeX(part)
                            && positions[part.ordinal()][1] == RiseHudEditor.homeY(part),
                    "reset restores only the HUD frame home coordinates");
        }
        module.hudAdjustmentEditing(false);
        check(!module.hudAdjustmentEditing(), "finishing the page clears its mode");
        RiseOptionalModules.EMPTY.resetHudLayout(positions);
        check(positions[button][0] == .25f && positions[button][1] == .75f,
                "the no-module bridge remains inert");
        System.out.println("Independent HUD adjustment module checks passed.");
    }
}
