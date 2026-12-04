package io.github.iamwilmar.mhriseport;

public final class RiseAmmoHudLayoutTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private static void close(float expected, float actual) {
        check(Math.abs(expected - actual) < .0001f, "expected " + expected + ", got " + actual);
    }
    public static void main(String[] args) {
        Controls.Ctl ammo = Controls.Ctl.HUD_AMMO;
        check(Controls.Ctl.AUTO_RUN_R.ordinal() == 37 && ammo.ordinal() == 38, "original control ordinals stay intact");
        check(ammo.hud() && !ammo.combo() && !Controls.isButton(ammo), "ammo handle never emits game buttons");
        check(RiseHudEditor.PART_COUNT == 7 && RiseHudEditor.part(6) == ammo, "ammo appends native HUD slot 6");
        check(RiseHudEditor.available(ammo), "installed module exposes its handle");
        RiseHudEditor.Layout layout = new RiseAmmoHudLayout();
        close(layout.homeX, Controls.HOME[ammo.ordinal()][0]);
        close(layout.homeY, Controls.HOME[ammo.ordinal()][1]);
        float[] imported = {.98f, .97f, 1};
        RiseHudEditor.move(ammo, imported[0], imported[1], 0, 0, 1, 1, imported);
        close(1 - layout.width / 2, imported[0]);
        close(1 - layout.height / 2, imported[1]);
        close(RiseHudEditor.screenX(ammo, imported[0], 320, 2880), 320 + imported[0] * 2560);
        float[] position = {0, 0, 1};
        RiseHudEditor.move(ammo, -100, 2000, 320, 0, 2880, 1440, position);
        close(layout.width / 2, position[0]);
        close(1 - layout.height / 2, position[1]);
        RiseHudEditor.move(ammo, Float.NaN, Float.POSITIVE_INFINITY, 320, 0, 2880, 1440, position);
        close(layout.homeX, position[0]);
        close(layout.homeY, position[1]);
        RiseHudEditor.move(ammo, 1600, 720, 320, 0, 2880, 1440, position);
        close(.5f, position[0]); close(.5f, position[1]);
        close(1600, RiseHudEditor.screenX(ammo, position[0], 320, 2880));
        close(720, RiseHudEditor.screenY(ammo, position[1], 0, 1440));
        System.out.println("Ammo HUD module geometry and slot tests passed.");
    }
}
