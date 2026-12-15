package io.github.iamwilmar.mhriseport;

final class RiseWirebugMode extends RiseOptionalModules.Module {
    @Override boolean wirebugControlsEnabled() { return true; }

    @Override long controlButtons(Controls.Ctl control, int state, long original) {
        if (original == 0 || (control != Controls.Ctl.WIREBUG_A && control != Controls.Ctl.WIREBUG_X
                && control != Controls.Ctl.WIREBUG_XA)) return original;
        int blocked = RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING;
        if ((state & (RiseGameState.HUNT_HUD | RiseGameState.VILLAGE)) == 0 || (state & blocked) != 0) return 0;
        int mode = state & RiseGameState.WIREBUG_MODIFIERS;
        long shoulder = mode == RiseGameState.WIREBUG_L ? Controls.L
                : mode == RiseGameState.WIREBUG_ZL ? Controls.ZL
                : mode == RiseGameState.WIREBUG_R ? Controls.R
                : mode == RiseGameState.WIREBUG_ZR ? Controls.ZR : 0;
        return shoulder == 0 ? 0 : (original & ~(Controls.L | Controls.ZL | Controls.R | Controls.ZR)) | shoulder;
    }

    @Override boolean wirebugBVisible(int state) {
        return (state & RiseGameState.WIREBUG_B_STATE_KNOWN) == 0
                || (state & RiseGameState.WIREBUG_B_VISIBLE) != 0;
    }
}
