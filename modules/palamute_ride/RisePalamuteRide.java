package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import java.io.IOException;

final class RisePalamuteRide extends RiseOptionalModules.Module {
    private long interactionStarted = -1;
    private Bitmap icon;

    @Override void attach(Context context) {
        try (java.io.InputStream in = context.getAssets().open("palamute_141.png")) {
            icon = BitmapFactory.decodeStream(in);
        } catch (IOException ignored) { icon = null; }
    }

    @Override Bitmap controlIcon(Controls.Ctl control) {
        return control == Controls.Ctl.PALAMUTE ? icon : null;
    }

    static boolean canRide(int state) {
        return (state & RiseGameState.CAN_RUN) != 0
                && (state & (RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING)) == 0;
    }

    @Override boolean rideVisible(int state, boolean editing) {
        return editing || canRide(state);
    }

    @Override long rideButtons(boolean held, int state) {
        // 141's dog-picture control is a held A copy, separate from the short interaction A.
        return held && canRide(state) ? Controls.A : 0;
    }

    @Override long interactionButtons(long buttons, int state, long now) {
        if ((buttons & Controls.A) == 0 || (state & RiseGameState.VILLAGE) == 0
                || (state & (RiseGameState.MENU | RiseGameState.ITEM_POUCH)) != 0) {
            interactionStarted = -1;
            return buttons;
        }
        if (interactionStarted < 0) interactionStarted = now;
        long elapsed = now - interactionStarted;
        return elapsed >= 0 && elapsed < 100 ? buttons : buttons & ~Controls.A;
    }

    @Override void reset() { interactionStarted = -1; }

    @Override void close() {
        reset();
        if (icon != null) { icon.recycle(); icon = null; }
    }
}
