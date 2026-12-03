package io.github.iamwilmar.mhriseport;

final class RisePalamuteRide {
    private long interactionStarted = -1;

    static boolean canRide(int state) {
        return (state & (RiseGameState.VILLAGE | RiseGameState.CAN_RUN))
                == (RiseGameState.VILLAGE | RiseGameState.CAN_RUN)
                && (state & (RiseGameState.MENU | RiseGameState.ITEM_POUCH)) == 0;
    }

    boolean tap(boolean lifted, boolean moved, int state) {
        return lifted && !moved && canRide(state);
    }

    long interactionButtons(long buttons, int state, long now) {
        if ((buttons & Controls.A) == 0 || (state & RiseGameState.VILLAGE) == 0
                || (state & (RiseGameState.MENU | RiseGameState.ITEM_POUCH)) != 0) {
            interactionStarted = -1;
            return buttons;
        }
        if (interactionStarted < 0) interactionStarted = now;
        long elapsed = now - interactionStarted;
        return elapsed >= 0 && elapsed < 100 ? buttons : buttons & ~Controls.A;
    }

    void cancel() { interactionStarted = -1; }
}
