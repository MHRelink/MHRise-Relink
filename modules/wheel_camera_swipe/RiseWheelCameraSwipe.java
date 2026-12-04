package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseWheelCameraSwipe extends RiseOptionalModules.Module {
    private static final String[] KEYS = {"wheel_camera_swipe_a", "wheel_camera_swipe_x", "wheel_camera_swipe_zr"};
    private final boolean[] enabled = new boolean[KEYS.length];
    private SharedPreferences prefs;

    private boolean valid(int wheel) { return wheel >= 0 && wheel < enabled.length; }

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        for (int wheel = 0; wheel < enabled.length; wheel++)
            enabled[wheel] = prefs != null && prefs.getBoolean(KEYS[wheel], false);
    }

    void setEnabled(int wheel, boolean value) {
        if (!valid(wheel)) return;
        enabled[wheel] = value;
        if (prefs != null) prefs.edit().putBoolean(KEYS[wheel], value).apply();
    }

    @Override boolean wheelCameraSwipe(int wheel) { return valid(wheel) && enabled[wheel]; }

    @Override void wheelSettings(RiseOptionalModules.Menu ui, int wheel) {
        if (!valid(wheel)) return;
        ui.toggle(ui.tr("Allow single-button camera swipe", "允许单键滑动视角"),
                ui.tr("Drag this main button to turn the camera while holding its action. Tap an open branch to use its combo. Off: drag the main button toward a branch.",
                        "拖动本主键时保持主键动作并转动视角，组合键通过点按已展开分支触发。关闭后恢复从主键滑向分支。"),
                () -> enabled[wheel] ? 1 : 0, value -> setEnabled(wheel, value != 0));
    }

    @Override void exportTo(JSONObject json) throws JSONException {
        for (int wheel = 0; wheel < enabled.length; wheel++) json.put(KEYS[wheel], enabled[wheel]);
    }

    @Override void importFrom(JSONObject json) throws JSONException {
        for (int wheel = 0; wheel < enabled.length; wheel++)
            if (json.has(KEYS[wheel])) setEnabled(wheel, json.optBoolean(KEYS[wheel], enabled[wheel]));
    }
}
