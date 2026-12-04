package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;

public final class RiseWheelGlowLifecycleTest {
    public static void main(String[] args) {
        SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(RiseWheelGlowLifecycleTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (proxy, method, values) -> {
                    if (method.getName().equals("getBoolean")) return true;
                    if (method.getName().equals("getInt")) return 1;
                    throw new AssertionError("runtime reset must not write preferences: " + method.getName());
                });
        RiseWheelGlowModule module = new RiseWheelGlowModule();
        module.load(prefs); module.reset(); module.foreground(false);
        if (!module.wheelGlowEnabled() || module.wheelGlowStyle() != 1)
            throw new AssertionError("input release keeps the selected glow and colour");
        System.out.println("Wheel glow lifecycle: OK");
    }
}
