package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;

public final class RiseLoadingControlsStateTest {
    private static void visible(RiseLoadingControlsModule module, int state, boolean expected) {
        module.onGameState(null, state);
        if (module.controlsVisible() != expected) throw new AssertionError("loading visibility for state " + state);
    }

    public static void main(String[] args) {
        RiseLoadingControlsModule module = new RiseLoadingControlsModule();
        visible(module, RiseGameState.MENU, true);
        visible(module, RiseGameState.MENU | RiseGameState.LOADING, false);
        module.reset();
        if (module.controlsVisible()) throw new AssertionError("input release must keep loading visibility");
        visible(module, RiseGameState.HUNT_HUD | RiseGameState.VILLAGE, true);
        SharedPreferences disabled = (SharedPreferences) Proxy.newProxyInstance(RiseLoadingControlsStateTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, values) -> false);
        module.load(disabled);
        module.reset();
        visible(module, RiseGameState.MENU | RiseGameState.LOADING, true);
        System.out.println("Loading control visibility: OK");
    }
}
