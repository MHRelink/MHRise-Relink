package io.github.iamwilmar.mhriseport;

final class RiseBowStickX extends RiseOptionalModules.Module {
    @Override long stickButtons(boolean active, int state, boolean stick, float x, float y, long manual) {
        int mode = state & (RiseGameState.BOW_CHARGE_R | RiseGameState.BOW_CHARGE_X | RiseGameState.BOW_CHARGE_ZR);
        long charge = mode == RiseGameState.BOW_CHARGE_R ? Controls.R
                : mode == RiseGameState.BOW_CHARGE_X ? Controls.X
                : mode == RiseGameState.BOW_CHARGE_ZR ? Controls.ZR : 0;
        int required = RiseGameState.HUNT_HUD | RiseGameState.BOW;
        int blocked = RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING | RiseGameState.CAN_RUN;
        long interrupts = Controls.A | Controls.B | Controls.Y | Controls.L | Controls.PLUS | Controls.MINUS;
        if (charge != Controls.X) interrupts |= Controls.X;
        return active && stick && (state & required) == required && (state & blocked) == 0
                && (manual & interrupts) == 0 && Float.isFinite(x) && Float.isFinite(y)
                && (x != 0 || y != 0) ? charge : 0;
    }
}
