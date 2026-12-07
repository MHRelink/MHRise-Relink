package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;

final class RiseBowStickX extends RiseOptionalModules.Module {
    private static final String KEY = "bow_stick_charge_enabled";
    private SharedPreferences prefs;
    private boolean enabled = true;
    private boolean sheathing;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        if (prefs != null) enabled = prefs.getBoolean(KEY, true);
    }

    void setEnabled(boolean value) {
        enabled = value;
        sheathing = false;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 5) return;
        ui.toggle(ui.tr("Bow charge with left stick", "左摇杆弓箭蓄力"),
                ui.tr("When enabled, pushing the touch left stick while the bow is drawn holds the game's selected charge key.",
                        "开启后，弓箭拔刀时推动触屏左摇杆会按住游戏当前选择的蓄力键。"),
                () -> enabled ? 1 : 0, value -> setEnabled(value != 0));
    }

    boolean isEnabled() { return enabled; }

    @Override long stickButtons(boolean active, int state, boolean stick, float x, float y, long manual) {
        if (!enabled) return 0;
        int mode = state & (RiseGameState.BOW_CHARGE_R | RiseGameState.BOW_CHARGE_X | RiseGameState.BOW_CHARGE_ZR);
        long charge = mode == RiseGameState.BOW_CHARGE_R ? Controls.R
                : mode == RiseGameState.BOW_CHARGE_X ? Controls.X
                : mode == RiseGameState.BOW_CHARGE_ZR ? Controls.ZR : 0;
        int required = RiseGameState.HUNT_HUD | RiseGameState.BOW;
        int blocked = RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING;
        long interrupts = Controls.A | Controls.B | Controls.Y | Controls.L | Controls.PLUS | Controls.MINUS;
        if (charge != Controls.X) interrupts |= Controls.X;
        if (!active || !stick || (state & RiseGameState.CAN_RUN) != 0
                || !Float.isFinite(x) || !Float.isFinite(y) || (x == 0 && y == 0)) {
            sheathing = false;
            return 0;
        }
        if ((state & blocked) != 0) return 0;
        // Survive transient HUD resets while Y's sheathing animation finishes.
        if ((manual & Controls.Y) != 0) sheathing = true;
        if ((state & required) != required) return 0;
        return !sheathing && (manual & interrupts) == 0 ? charge : 0;
    }
}
