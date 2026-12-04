package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import org.json.JSONObject;

public final class RiseWheelCameraSwipeTest {
    private static final String[] KEYS = {"wheel_camera_swipe_a", "wheel_camera_swipe_x", "wheel_camera_swipe_zr"};

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static SharedPreferences preferences(Map<String, Object> values) throws Exception {
        Method factory = ControlsActionBarsTest.class.getDeclaredMethod("preferences", Map.class);
        factory.setAccessible(true);
        return (SharedPreferences) factory.invoke(null, values);
    }

    private static final class Json extends JSONObject {
        Map<String, Object> values;
        @Override public boolean has(String key) { return values.containsKey(key); }
        @Override public boolean optBoolean(String key, boolean fallback) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : fallback;
        }
        @Override public JSONObject put(String key, boolean value) { values.put(key, value); return this; }
    }

    private static Json json() throws Exception {
        Method factory = ControlsActionBarsTest.class.getDeclaredMethod("allocate", Class.class);
        factory.setAccessible(true);
        Json json = (Json) factory.invoke(null, Json.class);
        json.values = new HashMap<>();
        return json;
    }

    private static final class Menu {
        int calls;
        String title, help;
        IntSupplier get;
        IntConsumer set;

        RiseOptionalModules.Menu ui() {
            return (RiseOptionalModules.Menu) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {RiseOptionalModules.Menu.class}, (proxy, method, args) -> {
                        if (method.getName().equals("tr")) return args[1];
                        if (method.getName().equals("toggle")) {
                            calls++;
                            title = (String) args[0]; help = (String) args[1];
                            get = (IntSupplier) args[2]; set = (IntConsumer) args[3];
                            return null;
                        }
                        throw new AssertionError("unexpected settings dependency: " + method.getName());
                    });
        }
    }

    private static void state(RiseOptionalModules.Module module, boolean a, boolean x, boolean zr) {
        check(module.wheelCameraSwipe(0) == a && module.wheelCameraSwipe(1) == x
                        && module.wheelCameraSwipe(2) == zr, "A, X and ZR keep independent choices");
        for (int wheel : new int[] {-1, 3, Integer.MIN_VALUE, Integer.MAX_VALUE})
            check(!module.wheelCameraSwipe(wheel), "invalid wheels never claim camera input");
    }

    public static void main(String[] args) throws Exception {
        RiseWheelCameraSwipe module = new RiseWheelCameraSwipe();
        state(module, false, false, false);
        state(new RiseOptionalModules.Module() {}, false, false, false);
        for (int wheel = -1; wheel <= 3; wheel++)
            check(!RiseOptionalModules.EMPTY.wheelCameraSwipe(wheel), "absent optional bridge preserves branch dragging");
        module.load(null);
        module.setEnabled(1, true);
        state(module, false, true, false);

        Map<String, Object> values = new HashMap<>();
        values.put("unrelated_module", "keep");
        values.put(KEYS[0], true);
        module.load(preferences(values));
        state(module, true, false, false);
        Map<String, Object> before = new HashMap<>(values);
        module.setEnabled(-1, true); module.setEnabled(3, true);
        check(before.equals(values), "invalid writes preserve every preference");

        Menu menu = new Menu();
        module.wheelSettings(menu.ui(), -1); module.wheelSettings(menu.ui(), 3);
        check(menu.calls == 0, "invalid wheels do not add settings");
        for (int wheel = 0; wheel < 3; wheel++) {
            module.wheelSettings(menu.ui(), wheel);
            check(menu.calls == wheel + 1 && menu.title.equals("允许单键滑动视角")
                            && menu.help.contains("点按已展开分支"), "each expanded wheel gets its own clear toggle");
            check(menu.get.getAsInt() == (wheel == 0 ? 1 : 0), "toggle reads its own preference");
            menu.set.accept(1);
            check(menu.get.getAsInt() == 1 && Boolean.TRUE.equals(values.get(KEYS[wheel])),
                    "settings writes and immediately persists only its selected wheel");
        }
        module.setEnabled(1, false);
        state(module, true, false, true);
        check(values.size() == 4 && values.get("unrelated_module").equals("keep"),
                "module writes leave unrelated preferences untouched");
        module.reset(); module.wheelOpened(0, 0); module.wheelReleased(0, 100); module.close();
        state(module, true, false, true);
        RiseWheelCameraSwipe reloaded = new RiseWheelCameraSwipe();
        reloaded.load(preferences(values));
        state(reloaded, true, false, true);

        Json exported = json();
        exported.values.put("anotherModule", true);
        reloaded.exportTo(exported);
        check(exported.values.size() == 4 && Boolean.TRUE.equals(exported.values.get("anotherModule")),
                "export adds only the three module choices");
        RiseWheelCameraSwipe imported = new RiseWheelCameraSwipe();
        Map<String, Object> importedValues = new HashMap<>();
        importedValues.put("unrelated_module", 42);
        imported.load(preferences(importedValues));
        imported.importFrom(exported);
        state(imported, true, false, true);
        RiseWheelCameraSwipe importedReloaded = new RiseWheelCameraSwipe();
        importedReloaded.load(preferences(importedValues));
        state(importedReloaded, true, false, true);
        Json partial = json();
        partial.values.put(KEYS[1], true);
        imported.importFrom(partial);
        state(imported, true, true, true);
        imported.importFrom(json());
        partial.values.put(KEYS[1], 123);
        imported.importFrom(partial);
        state(imported, true, true, true);
        check(importedValues.get("unrelated_module").equals(42), "partial and old imports retain unrelated module data");
        System.out.println("Wheel single-button camera settings, persistence and removal-default tests passed.");
    }
}
