package io.github.iamwilmar.mhriseport;

// Matches loader/rise_touch.h. A stale native sample permits menus, never hunt actions.
final class RiseGameState {
    static final int MENU = 1, HUNT_HUD = 2, CAN_RUN = 4, ITEM_POUCH = 16, VILLAGE = 32, LOADING = 64;
    static final int RUN_R = 128, RUN_ZR = 256;
    static final int BOW = 512;
    static final int BOW_CHARGE_R = 1024, BOW_CHARGE_X = 2048, BOW_CHARGE_ZR = 4096;
}
