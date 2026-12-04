package io.github.iamwilmar.mhriseport;

public final class RiseTouchModulesTest {
    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual);
    }
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        RiseAutoZr run = new RiseAutoZr();
        equal(0, run.buttons(false, true, true, 1, 0, 0), "disabled");
        equal(0, run.buttons(true, false, true, 1, 0, 0), "weapon/menu gate");
        equal(0, run.buttons(true, true, false, 1, 0, 0), "no touch stick");
        equal(0, run.buttons(true, true, true, .25f, 0, 0), "below engage threshold");
        equal(Controls.ZR, run.buttons(true, true, true, .35f, 0, 0), "ZR, not R");
        equal(Controls.ZR, run.buttons(true, true, true, .25f, 0, 0), "hysteresis");
        equal(0, run.buttons(true, true, true, .15f, 0, 0), "stop moving");
        equal(0, run.buttons(true, true, true, 1, 0, Controls.Y), "item/sheathing interrupts");
        equal(Controls.ZR, run.buttons(true, true, true, 1, 0, 0), "resume");
        equal(0, run.buttons(true, false, true, 1, 0, 0), "drawing weapon releases active auto ZR with stick held");
        equal(0, run.buttons(true, false, true, 1, 0, 0), "drawn weapon keeps auto ZR off");
        equal(0, run.buttons(true, true, true, .25f, 0, 0), "sheathing requires engage threshold again");
        equal(Controls.ZR, run.buttons(true, true, true, .35f, 0, 0), "sheathed weapon can resume auto ZR");
        run.reset();
        equal(0, run.buttons(true, true, true, .25f, 0, 0), "release resets hysteresis");

        equal(-1, RiseTouchWheel.branch(.44f, 0, 1), "wheel keeps a small center dead zone");
        equal(0, RiseTouchWheel.branch(0, -.46f, 1), "wheel up short drag");
        equal(1, RiseTouchWheel.branch(.46f, 0, 1), "wheel right short drag");
        equal(2, RiseTouchWheel.branch(0, .46f, 1), "wheel down short drag");
        equal(3, RiseTouchWheel.branch(-.46f, 0, 1), "wheel left short drag");
        equal(-1, RiseTouchWheel.branch(0, 0, 10), "wheel center does not select");
        equal(-1, RiseTouchWheel.branch(Float.NaN, 20, 10), "invalid wheel point does not select");
        equal(-1, RiseTouchWheel.branch(20, 0, 0), "invalid wheel size does not select");
        float[] wheelSlot = new float[3];
        for (int branch = 0; branch < Controls.WHEEL_BUTTONS; branch++) {
            RiseTouchWheel.slot(500, 300, 40, branch, 1280, 720, 1, wheelSlot);
            float x = 500 + (branch == 1 ? 68 : branch == 3 ? -68 : 0);
            float y = 300 + (branch == 2 ? 68 : branch == 0 ? -68 : 0);
            check(Math.abs(wheelSlot[0] - x) < .001f && Math.abs(wheelSlot[1] - y) < .001f
                            && Math.abs(wheelSlot[2] - 28.8f) < .001f,
                    "141 branches use 1.7r distance and .72r size");
            check(RiseTouchWheel.contains(x + 28.7f, y, wheelSlot), "visible branch outer edge can be pressed");
            check(!RiseTouchWheel.contains(x + 28.9f, y, wheelSlot), "outside branch circle is ignored");
            check(!RiseTouchWheel.contains(x + 28, y + 28, wheelSlot), "transparent bounding-box corners are ignored");
        }
        RiseTouchWheel.slot(500, 300, 40, 0, 1280, 720, 1, wheelSlot);
        check(RiseTouchWheel.contains(500, 204, wheelSlot), "outer branch beyond the old 1.75r ring is clickable");
        check(!RiseTouchWheel.contains(Float.NaN, 232, wheelSlot), "invalid touch cannot hit a branch");
        RiseTouchWheel.slot(500, 300, 40, 0, 1280, 720, 0, wheelSlot);
        check(Math.abs(wheelSlot[1] - 276.2f) < .001f && Math.abs(wheelSlot[2] - 17.28f) < .001f,
                "141 animation starts at 35 percent distance and 60 percent size");
        RiseTouchWheel.slot(20, 700, 40, 2, 1280, 720, 1, wheelSlot);
        check(Math.abs(wheelSlot[0] - 36.8f) < .001f && Math.abs(wheelSlot[1] - 683.2f) < .001f,
                "branch drawing and hit-test clamp to a radius-plus-eight screen margin");
        check(RiseTouchWheel.expansion(100, 100) == 0 &&
                Math.abs(RiseTouchWheel.expansion(185, 100) - .75f) < .001f &&
                RiseTouchWheel.expansion(270, 100) == 1, "wheel branches ease out over 170 ms");
        long[] wheelCombos = {Controls.A, Controls.B, Controls.X, Controls.Y, Controls.L, Controls.R, Controls.ZL, Controls.ZR};
        int[] wheelMap = {1, 4, 8, 9};
        equal(Controls.A, RiseTouchWheel.button(wheelMap, 0, wheelCombos), "wheel maps to first combo");
        equal(Controls.Y, RiseTouchWheel.button(wheelMap, 1, wheelCombos), "wheel maps to fourth combo");
        equal(Controls.ZR, RiseTouchWheel.button(wheelMap, 2, wheelCombos), "wheel maps to eighth combo");
        wheelCombos[7] = Controls.ZR | Controls.A;
        equal(Controls.ZR | Controls.A, RiseTouchWheel.button(new int[] {8, 0, 0, 0}, 0, wheelCombos),
                "wheel preserves the ZR+A combo");
        equal(Controls.ZR | Controls.A, RiseTouchWheel.commandOrPrimary(Controls.X, Controls.ZR | Controls.A, false),
                "selected X wheel branch replaces the X primary button");
        equal(Controls.X, RiseTouchWheel.commandOrPrimary(Controls.X, 0, false),
                "unmapped wheel branch keeps the X primary button");
        equal(0, RiseTouchWheel.commandOrPrimary(Controls.X, 0, true),
                "tap-selected X wheel suppresses the primary while its finger remains down");
        equal(0, RiseTouchWheel.commandOrPrimary(Controls.X, Controls.B, true),
                "old main finger cannot add a second branch after another finger selected one");
        equal(0, RiseTouchWheel.button(wheelMap, 3, wheelCombos), "out-of-range wheel combo is empty");
        equal(0, RiseTouchWheel.button(wheelMap, -1, wheelCombos), "wheel center has no combo");
        equal(0, RiseTouchWheel.button(new int[] {0}, 0, wheelCombos), "unassigned wheel slot is empty");
        equal(0, RiseTouchWheel.button(null, 0, wheelCombos), "missing wheel mapping is empty");
        long[] comboOnly = new long[Controls.COMBOS];
        comboOnly[2] = Controls.ZL | Controls.X;
        equal(Controls.ZL | Controls.X, RiseTouchWheel.button(new int[] {3}, 0, comboOnly),
                "wheel binding resolves a combo without a displayed layout button");
        RiseMenuPointerTouch menu = new RiseMenuPointerTouch();
        check(menu.down(1, 200, 200, 1000, 100), "capture direct tap");
        check(!menu.move(1, 200, 210), "touch jitter is not a drag");
        check(!menu.tap(2, 200, 200, 200), "second finger cannot confirm");
        check(menu.tap(1, 205, 200, 200), "stationary tap confirms target");
        check(!menu.tap(1, 205, 200, 210), "tap consumed once");
        check(menu.down(1, 200, 200, 1000, 300), "capture drag");
        check(!menu.move(1, 200, 220), "drag slop filters small movement");
        check(menu.move(1, 200, 230), "drag begins after touch slop");
        check(!menu.move(2, 200, 400), "wrong pointer cannot move menu");
        check(menu.move(1, 200, 200), "captured drag remains owner");
        check(!menu.tap(1, 200, 200, 350), "returning drag cannot confirm");
        check(menu.down(1, 200, 200, 1000, 400), "capture hold");
        check(!menu.tap(1, 200, 200, 801), "long press cannot confirm");
        check(menu.down(1, 200, 200, 1000, 900), "capture cancelled tap");
        menu.cancel(); check(!menu.tap(1, 200, 200, 950), "cancel cannot confirm");

        RiseItemPouchTouch pouch = new RiseItemPouchTouch();
        check(!pouch.down(1, Float.NaN, 20, 1000, 0), "invalid pouch point");
        check(pouch.down(1, 100, 100, 1000, 100), "capture pouch gesture");
        check(!pouch.move(2, 200, 100), "other finger cannot steal pouch gesture");
        check(!pouch.move(1, 112, 100), "pouch tap jitter does not move selection");
        check(pouch.tap(1, 112, 100, 200), "pouch tap tolerates small movement");
        check(pouch.down(1, 100, 100, 1000, 250), "capture pouch drag");
        check(pouch.move(1, 130, 100), "pouch drag emits selection move");
        check(!pouch.tap(1, 130, 100, 350), "drag selects without consuming item");
        check(pouch.down(1, 100, 100, 1000, 400), "capture pouch tap");
        check(pouch.tap(1, 104, 103, 500), "short pouch tap confirms");
        check(pouch.down(1, 100, 100, 1000, 600), "capture pouch cancel");
        pouch.cancel(); check(!pouch.tap(1, 100, 100, 700), "cancel cannot confirm pouch item");
        java.util.HashSet<String> presetNames = new java.util.HashSet<>();
        for (int slot = 1; slot <= LayoutFiles.PRESET_COUNT; slot++)
            check(presetNames.add(LayoutFiles.presetFile(new java.io.File("root"), slot).getName()),
                    "each layout preset has its own numbered file");
        check(presetNames.size() == 20 && LayoutFiles.presetFile(new java.io.File("root"), 20).getName().equals("20.zip"),
                "there are exactly twenty layout preset slots");
        boolean invalidPreset = false;
        try { LayoutFiles.presetFile(new java.io.File("root"), 0); }
        catch (IllegalArgumentException expected) { invalidPreset = true; }
        check(invalidPreset, "preset slot is range checked");
        java.nio.file.Path presetRoot = java.nio.file.Files.createTempDirectory(java.nio.file.Paths.get("."), "preset-name-test-");
        try {
            java.io.File preset = LayoutFiles.presetFile(presetRoot.toFile(), 1);
            preset.getParentFile().mkdirs();
            java.nio.file.Files.write(preset.toPath(), new byte[0]);
            check(LayoutFiles.presetName(presetRoot.toFile(), 1) == null, "unnamed preset keeps its numbered default");
            LayoutFiles.renamePreset(presetRoot.toFile(), 1, "  Hunt  ");
            check("Hunt".equals(LayoutFiles.presetName(presetRoot.toFile(), 1)), "renamed preset persists its custom name");
            boolean longName = false;
            try { LayoutFiles.renamePreset(presetRoot.toFile(), 1, "abcdefghijklmnopqrstuvwxyz"); }
            catch (IllegalArgumentException expected) { longName = true; }
            check(longName && "Hunt".equals(LayoutFiles.presetName(presetRoot.toFile(), 1)),
                    "invalid rename preserves the saved name");
            LayoutFiles.renamePreset(presetRoot.toFile(), 1, "");
            check(LayoutFiles.presetName(presetRoot.toFile(), 1) == null, "empty name restores the numbered default");
        } finally {
            java.io.File presetDir = new java.io.File(presetRoot.toFile(), "touch_layout_presets");
            java.nio.file.Files.deleteIfExists(new java.io.File(presetDir, "01.zip").toPath());
            java.nio.file.Files.deleteIfExists(new java.io.File(presetDir, "01.name").toPath());
            java.nio.file.Files.deleteIfExists(presetDir.toPath());
            java.nio.file.Files.deleteIfExists(presetRoot);
        }
        check("Combo name".equals(Controls.cleanComboLabel("  Combo name  ")) && Controls.cleanComboLabel("  ") == null,
                "combo names are trimmed and blank names restore the default");
        check(Controls.cleanComboLabel("abcdefghijklmnopqrstuvwxyz").length() == 24,
                "combo names are limited to 24 characters");

        RiseButtonPulse item = new RiseButtonPulse();
        item.add(Controls.L | Controls.A, 100);
        equal(Controls.L, item.buttons(100), "L precedes item edge");
        equal(Controls.L, item.buttons(164), "hold L lead");
        equal(Controls.L | Controls.A, item.buttons(165), "item button edge");
        equal(0, item.buttons(265), "release both");
        item.add(Controls.L | Controls.Y, 280);
        equal(0, item.buttons(300), "gap between requests");
        equal(Controls.L, item.buttons(330), "next request begins with L");
        item.cancel();
        equal(0, item.buttons(400), "pause clears item queue");
        RiseButtonPulse menuNav = new RiseButtonPulse();
        for (int i = 0; i < 12; i++) menuNav.add(Controls.UP, 500);
        for (int i = 0; i < 12; i++) equal(Controls.UP, menuNav.buttons(500 + i * 165), "long menu swipe keeps queued steps");
        equal(0, menuNav.buttons(500 + 12 * 165), "menu navigation releases after last step");

        RiseButtonCameraSwipe camera = new RiseButtonCameraSwipe();
        check(!camera.down(1, false, 100, 100, 1000), "button chord is required");
        check(camera.down(1, true, 100, 100, 1000), "capture button-assisted camera swipe");
        check(camera.down(3, true, 100, 100, 1000), "track a second swipe candidate");
        check(!camera.move(2, 150, 100), "wrong pointer cannot start camera swipe");
        check(!camera.move(1, 110, 100), "camera touch slop filters jitter");
        check(camera.move(3, 130, 100), "drag starts camera swipe");
        check(!camera.move(1, 140, 100), "only one pointer owns the camera");
        camera.up(2);
        check(camera.owns(1) && camera.owns(3), "unrelated pointer release keeps candidates");
        camera.up(3);
        check(camera.move(1, 140, 100), "remaining pointer can take over after release");
        camera.cancel();
        check(!camera.owns(1) && !camera.owns(3), "cancel releases camera pointers");

        check(RiseThermalBoost.allowed(1, 2), "GPU boost remains below moderate thermal status");
        check(!RiseThermalBoost.allowed(2, 2), "GPU boost stops at moderate thermal status");
        equal(Controls.Ctl.values().length, Controls.HOME.length, "layout covers every control");
        if (Controls.Ctl.AUTO_ZR.combo()) throw new AssertionError("dedicated controls are not combos");
        for (Controls.Ctl c : new Controls.Ctl[]{Controls.Ctl.WIREBUG_A, Controls.Ctl.WIREBUG_X, Controls.Ctl.WIREBUG_B, Controls.Ctl.WIREBUG_XA})
            check(!c.combo() && Controls.isButton(c), "wirebug action is an independent layout button");
        check(Controls.Ctl.WIREBUG_XA.ordinal() == Controls.Ctl.HUD_AMMO.ordinal() + 1,
                "fourth wirebug button appends a slot without shifting existing controls");
        for (Controls.Ctl c : new Controls.Ctl[]{Controls.Ctl.DPAD_TOGGLE, Controls.Ctl.HUD_MAP, Controls.Ctl.HUD_ITEMS}) {
            check(!c.combo() && !Controls.isButton(c), "UI action cannot become a held controller button");
        }
        for (Controls.Ctl c : new Controls.Ctl[]{Controls.Ctl.HUD_WIREBUG, Controls.Ctl.HUD_SCROLL,
                Controls.Ctl.HUD_RADIAL, Controls.Ctl.HUD_SHORTCUT})
            check(c.hud() && !c.combo() && !Controls.isButton(c), "HUD layout handle is not an input button");
        check(Controls.isCustomIcon(Controls.Ctl.A, true) && Controls.isCustomIcon(Controls.Ctl.ZR, true) &&
                Controls.isCustomIcon(Controls.Ctl.COMBO1, true),
                "game buttons and combos can replace their drawing with a custom icon");
        check(!Controls.isCustomIcon(Controls.Ctl.A, false) && !Controls.isCustomIcon(Controls.Ctl.MENU, true),
                "replacement icon requires an image on an input button");
        check(RiseWirebugLayout.x(Float.NaN) == RiseWirebugLayout.HOME_X, "wirebug invalid position defaults");
        check(RiseWirebugLayout.y(-1) == RiseWirebugLayout.HEIGHT / 2, "wirebug top clamp");
        check(RiseWeaponScrollLayout.x(2) == 1 - RiseWeaponScrollLayout.WIDTH / 2, "weapon scroll right clamp");
        check(RiseWeaponScrollLayout.HOME_X + RiseWeaponScrollLayout.WIDTH / 2 <
                RiseItemBarLayout.HOME_X - RiseItemBarLayout.WIDTH / 2, "weapon scroll edit target stays clear of item pouch");
        check(RiseRadialLayout.x(Float.NaN) == RiseRadialLayout.HOME_X, "radial invalid position defaults");
        check(RiseRadialLayout.y(-1) == RiseRadialLayout.HEIGHT / 2, "radial top clamp");
        check(Math.abs(RiseRadialLayout.HOME_X - .64f) < .001f && Math.abs(RiseRadialLayout.HOME_Y - .84f) < .001f,
                "radial edit handle matches the gameplay HUD position");
        check(Math.abs(RiseRadialLayout.migrateX(.72f) - RiseRadialLayout.HOME_X) < .001f &&
                Math.abs(RiseRadialLayout.migrateY(.62f) - .86f) < .001f,
                "radial saved positions migrate without losing user offsets");
        check(RiseShortcutLayout.x(2) == 1 - RiseShortcutLayout.WIDTH / 2, "shortcut right clamp");
        check(RiseShortcutLayout.y(2) == 1 - RiseShortcutLayout.HEIGHT / 2, "shortcut bottom clamp");
        check(Math.abs(RiseShortcutLayout.HOME_X - .55f) < .001f && Math.abs(RiseShortcutLayout.HOME_Y - .66f) < .001f,
                "shortcut edit handle matches the gameplay HUD position");
        check(Math.abs(RiseShortcutLayout.migrateX(.42f) - RiseShortcutLayout.HOME_X) < .001f &&
                Math.abs(RiseShortcutLayout.migrateY(.62f) - .76f) < .001f,
                "shortcut saved positions migrate without losing user offsets");
        RiseFloatingStick floating = new RiseFloatingStick();
        check(!floating.down(1, 800, 800, 1000, 1000, 100), "right side is not floating stick");
        check(!floating.down(1, 100, 100, 1000, 1000, 100), "top menu area is excluded");
        check(!floating.down(1, Float.NaN, 800, 1000, 1000, 100), "invalid coordinate");
        check(floating.down(1, 0, 1000, 1000, 1000, 100), "edge origin accepted");
        check(floating.x() == 0 && floating.y() == 1000, "origin is neutral at exact touch point");
        check(!floating.down(2, 200, 800, 1000, 1000, 100), "second pointer cannot steal origin");
        floating.up(2);
        check(floating.owns(1), "unrelated pointer release ignored");
        floating.up(1);
        check(!floating.active(), "release hides floating stick");
        check(floating.down(3, 200, 800, 1000, 1000, 100), "new floating origin");
        floating.cancel();
        check(!floating.active(), "pause/cancel releases origin");
        check(RiseMapLayout.x(Float.NaN) == RiseMapLayout.HOME_X, "map invalid position defaults");
        check(RiseMapLayout.x(-1) == RiseMapLayout.WIDTH / 2, "map left clamp");
        check(RiseMapLayout.x(1) == 1 - RiseMapLayout.WIDTH / 2, "map can reach the full-screen right edge");
        check(RiseMapLayout.x(0) == RiseMapLayout.WIDTH / 2, "map can reach the full-screen left edge");
        check(RiseMapLayout.y(2) == 1 - RiseMapLayout.HEIGHT / 2, "map bottom clamp");
        check(Math.abs(RiseMapLayout.screenX(RiseMapLayout.HOME_X, 400, 2960) - 732.8f) < .001f,
                "map home handle follows the centered game viewport");
        check(Math.abs(RiseMapLayout.viewX(732.8f, 400, 2960) - RiseMapLayout.HOME_X) < .001f,
                "map drag converts screen coordinates back into viewport coordinates");
        float[] viewport = RiseMapLayout.viewport(3200, 1440, 16f / 10f, 0, 0);
        check(viewport[0] == 448 && viewport[1] == 0 && viewport[2] == 2752 && viewport[3] == 1440,
                "16:10 viewport is centered within a 20:9 screen");
        check(Math.abs(RiseMapLayout.screenX(.9f, viewport[0], viewport[2]) - 2521.6f) < .001f,
                "map frame uses the same viewport as the game picture");
        viewport = RiseMapLayout.viewport(3200, 1440, 21f / 9f, 0, 0);
        check(viewport[0] == 0 && viewport[1] == 34 && viewport[2] == 3200 && viewport[3] == 1405,
                "21:9 viewport letterboxes vertically on a 20:9 screen");
        viewport = RiseMapLayout.viewport(3200, 1440, 0, 0, 0);
        check(viewport[0] == 0 && viewport[1] == 0 && viewport[2] == 3200 && viewport[3] == 1440,
                "stretch mode uses the full screen");
        viewport = RiseMapLayout.viewport(3200, 1440, 16f / 9f, 0, 0);
        check(viewport[0] == 320 && viewport[1] == 0 && viewport[2] == 2880 && viewport[3] == 1440,
                "16:9 viewport keeps its existing position");
        viewport = RiseMapLayout.viewport(2880, 1380, 16f / 10f, 160, 24);
        check(viewport[0] == 496 && viewport[1] == 24 && viewport[2] == 2704 && viewport[3] == 1404,
                "16:10 map uses the game surface origin and size inside a larger touch overlay");
        check(Math.abs(RiseMapLayout.screenX(.9f, viewport[0], viewport[2]) - 2483.2f) < .001f
                        && Math.abs(RiseMapLayout.viewX(2483.2f, viewport[0], viewport[2]) - .9f) < .001f,
                "map frame and dragging share the offset game surface coordinates");
        viewport = RiseMapLayout.viewport(2880, 1380, 4f / 3f, 160, 24);
        check(viewport[0] == 680 && viewport[1] == 24 && viewport[2] == 2520 && viewport[3] == 1404,
                "4:3 map retains both game surface offsets");
        viewport = RiseMapLayout.viewport(2880, 1380, 0, 160, 24);
        check(viewport[0] == 160 && viewport[1] == 24 && viewport[2] == 3040 && viewport[3] == 1404,
                "stretch map uses the game surface instead of the overlay extent");
        check(Math.abs(RiseMapLayout.viewY(720, 0, 1440) - .5f) < .001f,
                "map drag converts vertical screen coordinates back into viewport coordinates");
        check(RiseItemBarLayout.y(Float.POSITIVE_INFINITY) == RiseItemBarLayout.HOME_Y, "items invalid position defaults");
        check(RiseItemBarLayout.x(2) == 1 - RiseItemBarLayout.WIDTH / 2, "items right clamp");
        check(RiseItemBarLayout.offsetX(RiseItemBarLayout.HOME_X, 1000) == 0, "default items have no offset");
        check(RiseItemBarLayout.WIDTH == .08f && RiseItemBarLayout.HEIGHT == .12f, "item handle fits the pouch HUD");
        check(RiseWirebugLayout.WIDTH == .06f && RiseWirebugLayout.HEIGHT == .05f, "wirebug handle fits the icons");
        check(RiseRadialLayout.WIDTH == .12f && RiseRadialLayout.HEIGHT == .20f, "radial handle is compact");
        check(RiseShortcutLayout.WIDTH == .16f && RiseShortcutLayout.HEIGHT == .14f, "shortcut handle is compact");
        check(RiseWeaponScrollLayout.WIDTH == .22f && RiseWeaponScrollLayout.HEIGHT == .20f,
                "scroll handle encloses the icon and action prompts");
        RiseTouchOutput output = new RiseTouchOutput();
        check(output.changed(0, 0, 0, 0, 0, 0), "first packet always published");
        for (int i = 0; i < 1000; i++) check(!output.changed(0, 0, 0, 0, 0, 0), "idle packets suppressed");
        check(output.changed(0, 1, 0, 0, 0, 0), "neutral touch claims stick from physical pad");
        check(output.changed(Controls.ZR, 1, 1, 0, 0, 0), "press and move published");
        check(!output.changed(Controls.ZR, 1, 1, 0, 0, 0), "steady held stick suppressed");
        check(output.changed(Controls.ZR, 1, .9f, 0, 0, 0), "axis change published immediately");
        check(output.changed(Controls.ZR, 3, .9f, 0, 0, 0), "second stick claims ownership");
        check(output.changed(Controls.ZR, 3, .9f, 0, 0, .2f), "right stick change published");
        check(output.changed(0, 0, 0, 0, 0, 0), "release returns ownership to pad");
        check(!output.changed(0, 0, .5f, 0, 0, 0), "inactive axes do not generate input");
        equal(16, RiseTouchOutput.pollDelay(true, false), "pulse timings retained");
        equal(50, RiseTouchOutput.pollDelay(false, true), "touch polling retained");
        check(RiseTouchOutput.pollDelay(false, false) > 50 && RiseTouchOutput.pollDelay(false, false) < 300,
                "idle checks reduced while state stays fresh");
        System.out.println("RiseTouchModulesTest OK");
    }
}
