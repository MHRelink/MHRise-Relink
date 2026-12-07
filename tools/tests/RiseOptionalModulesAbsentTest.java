package io.github.iamwilmar.mhriseport;

import java.lang.reflect.Field;
import java.util.Collections;

/** Runs against a core-only build: no implementation from modules/ may be present. */
public final class RiseOptionalModulesAbsentTest {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        Field classes = RiseOptionalModules.class.getDeclaredField("CLASSES");
        classes.setAccessible(true);
        String[] names = (String[]) classes.get(null);
        require(names.length > 0, "The optional module registry must be covered");
        for (String name : names) {
            try {
                Class.forName("io.github.iamwilmar.mhriseport." + name);
                throw new AssertionError("Module implementation remained on the classpath: " + name);
            } catch (ClassNotFoundException expected) {
                // Proves the fallback is tested without implementation classes.
            }
        }

        RiseOptionalModules.prepareLaunch(null);
        RiseOptionalModules modules = new RiseOptionalModules(null, null);
        require(modules.size() == 0, "All absent modules must be ignored");
        require(RiseOptionalModules.EMPTY.size() == 0, "EMPTY must stay empty");
        require(Controls.ACTION_BARS == 21 && Controls.actionBarCount() == 14,
                "Absent action-bar module must retain storage and the original visible count");
        require("Base".equals(RiseOptionalModules.ACTION_BARS.actionBarLabel(null, 0, "Base")),
                "Absent action-bar module must use the default bar labels");
        RiseOptionalModules.ACTION_BARS.actionBarSettings(null);
        require(RiseHudEditor.PART_COUNT == 6, "Absent ammo module must retain the six original HUD slots");
        require(!RiseHudEditor.available(Controls.Ctl.HUD_AMMO), "Absent ammo module must hide its editor handle");
        require(!Controls.isButton(Controls.Ctl.HUD_AMMO), "Reserved ammo slot must never emit input");
        modules.settings(null, 0);
        modules.exportTo(null);
        modules.importFrom(null);
        require(modules.exportFiles().isEmpty(), "Absent modules must export no files");
        modules.importFiles(Collections.emptyMap());
        modules.reset();
        modules.foreground(true);
        modules.foreground(false);
        modules.rumble(1, 1);
        require(modules.flags().length == 0, "Absent modules must add no flags");
        require(!modules.replacesAutoZr(), "Original auto-ZR must be preserved");
        require(!modules.hudAdjustmentAvailable() && !modules.hudAdjustmentEditing(),
                "Absent HUD adjustment module must hide its separate page and editor mode");
        modules.hudAdjustmentEditing(true);
        modules.resetHudLayout(null);
        require(!modules.hudAdjustmentEditing(), "Absent HUD module must not enter its editor mode");
        require(modules.autoRunState() == -1, "Absent auto run must have no state provider");
        require(!modules.toggleAutoRun(), "Absent auto run must not consume a toggle");
        require(modules.standaloneCombosVisible(), "Absent combo policy preserves standalone controls");
        modules.importFrom(null, null);
        require(modules.stickButtons(true, RiseGameState.HUNT_HUD | RiseGameState.BOW, true, 1, 1, 0) == 0,
                "Absent stick action modules must add no buttons");
        require(modules.runButtons(true, 1, true, 1, 1, 0) == 0, "Absent modules must add no buttons");
        require(!modules.onGameState(null, 1), "Absent modules must leave the scene unchanged");
        require(modules.controlImage(null) == null, "Original control images must be preserved");
        require(modules.controlIcon(null) == null, "Absent modules must add no control icons");
        require(modules.branchIcon(null, 0) == null, "Original branch icons must be preserved");
        int rideState = RiseGameState.VILLAGE | RiseGameState.CAN_RUN | RiseGameState.HUNT_HUD;
        require(!modules.rideVisible(rideState, false), "Absent ride module must hide its control");
        require(!modules.rideVisible(rideState, true), "Absent ride module must remain hidden in the editor");
        require(modules.rideButtons(true, rideState) == 0, "Absent ride module must add no ride A");
        require(modules.rideButtons(false, rideState) == 0, "Absent ride module must leave ride A released");
        require(modules.controlButtons(Controls.Ctl.WIREBUG_A, rideState, Controls.ZL | Controls.A) == (Controls.ZL | Controls.A),
                "Absent wirebug module must preserve the original touch binding");
        require(modules.controlButtons(null, rideState, Controls.ZL | Controls.X) == (Controls.ZL | Controls.X),
                "Absent modules must preserve wheel branches and other raw masks");
        require(!modules.wirebugControlsEnabled() && !RiseOptionalModules.EMPTY.wirebugControlsEnabled(),
                "Absent wirebug module must hide all four optional controls");
        for (int wheel = -1; wheel <= Controls.WHEELS; wheel++) {
            require(!modules.wheelCameraSwipe(wheel) && !RiseOptionalModules.EMPTY.wheelCameraSwipe(wheel),
                    "Absent wheel camera module must preserve drag-to-branch routing");
            modules.wheelSettings(null, wheel);
        }
        long interaction = Controls.A | Controls.B;
        require(modules.interactionButtons(interaction, rideState, 10000) == interaction,
                "Absent ride module must preserve original interaction buttons");
        require(modules.interactionButtons(interaction, rideState, 11000) == interaction,
                "Absent ride module must preserve held interaction buttons");
        require(modules.padCombos().length == 0, "Absent modules must add no controller bindings");
        require(modules.keyCombos().length == 0, "Absent modules must add no keyboard bindings");
        require(modules.controlsVisible(), "Original controls must remain visible");
        require(!modules.wheelGlowEnabled(), "Optional glow must be disabled");
        require(modules.wheelGlowStyle() == 0, "Default glow style must remain zero");
        modules.wheelOpened(0, 100);
        modules.wheelReleased(0, 100);
        modules.wheelUsed(0, 100);
        require(!modules.wheelOpen(0, 100), "Absent modules must retain no wheel");
        require(modules.nextWheelExpiry(100) == Long.MAX_VALUE, "Absent modules must schedule no expiry");
        modules.close();
        System.out.println("Optional bridge works with all " + names.length + " implementation classes absent");
    }
}
