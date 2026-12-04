package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;

public final class RiseMotionRumbleTest {
    private static void equal(int expected, int actual) {
        if (expected != actual) throw new AssertionError(expected + " != " + actual);
    }
    private static SharedPreferences preferences(Map<String, Object> values) {
        SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
                RiseMotionRumbleTest.class.getClassLoader(), new Class<?>[]{SharedPreferences.Editor.class}, (p, m, a) -> {
                    if (m.getName().startsWith("put")) { values.put((String) a[0], a[1]); return p; }
                    if (m.getName().equals("commit")) return true;
                    return null;
                });
        return (SharedPreferences) Proxy.newProxyInstance(RiseMotionRumbleTest.class.getClassLoader(),
                new Class<?>[]{SharedPreferences.class}, (p, m, a) -> {
                    if (m.getName().equals("edit")) return editor;
                    if (m.getName().startsWith("get")) return values.getOrDefault(a[0], a[1]);
                    return null;
                });
    }
    private static int value(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.getInt(object);
    }
    public static void main(String[] args) throws Exception {
        equal(0, RiseGameRumbleModule.amplitude(0, 100));
        equal(0, RiseGameRumbleModule.amplitude(Float.NaN, 100));
        equal(0, RiseGameRumbleModule.amplitude(Float.POSITIVE_INFINITY, 100));
        equal(0, RiseGameRumbleModule.amplitude(.5f, 0));
        equal(255, RiseGameRumbleModule.amplitude(1, 100));
        equal(255, RiseGameRumbleModule.amplitude(2, 200));
        equal(128, RiseGameRumbleModule.amplitude(1, 50));
        if (RiseGameRumbleModule.amplitude(.5f, 100) <= RiseGameRumbleModule.amplitude(.25f, 100))
            throw new AssertionError("strength must increase with game level");
        Map<String, Object> values = new HashMap<>();
        values.put("gyro_sensitivity", 5000);
        values.put("gyro_deadzone", -100);
        values.put("gyro_smoothing", 5000);
        RiseGyroMotionModule gyro = new RiseGyroMotionModule();
        gyro.load(preferences(values));
        equal(300, value(gyro, "sensitivity"));
        equal(0, value(gyro, "deadzone"));
        equal(90, value(gyro, "smoothing"));
        RiseOptionalModules.Menu menu = (RiseOptionalModules.Menu) Proxy.newProxyInstance(
                RiseMotionRumbleTest.class.getClassLoader(), new Class<?>[]{RiseOptionalModules.Menu.class}, (p, m, a) -> {
                    if (m.getName().equals("tr")) return a[0];
                    if (m.getName().equals("number") && a[0].equals("Motion sensitivity"))
                        ((IntConsumer) a[7]).accept(150);
                    return null;
                });
        gyro.settings(menu, 7);
        equal(150, (Integer) values.get("gyro_sensitivity"));
        RiseGyroMotionModule restored = new RiseGyroMotionModule();
        restored.load(preferences(values));
        equal(150, value(restored, "sensitivity"));
        System.out.println("Motion settings and rumble level tests passed.");
    }
}
