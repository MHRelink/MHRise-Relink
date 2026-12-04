package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.view.WindowManager;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseGyroMotionModule extends RiseOptionalModules.Module implements SensorEventListener {
    private SharedPreferences prefs;
    private SensorManager sensors;
    private WindowManager windows;
    private boolean enabled, foreground, listening;
    private int sensitivity = 100, deadzone = 13, smoothing = 60;
    private boolean shock = true, invertYaw, invertPitch;
    private final float[] acceleration = {0, 0, SensorManager.GRAVITY_EARTH};

    private static native void nativeSample(long timestamp, float ax, float ay, float az,
            float gx, float gy, float gz, int rotation, int sensitivity, int deadzone, int smoothing,
            boolean shock, boolean invertYaw, boolean invertPitch);
    private static native void nativeReset();

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs.getBoolean("gyro_enabled", false);
        sensitivity = clamp(prefs.getInt("gyro_sensitivity", 100), 25, 300);
        deadzone = clamp(prefs.getInt("gyro_deadzone", 13), 0, 100);
        smoothing = clamp(prefs.getInt("gyro_smoothing", 60), 0, 90);
        shock = prefs.getBoolean("gyro_shock", true);
        invertYaw = prefs.getBoolean("gyro_invert_yaw", false);
        invertPitch = prefs.getBoolean("gyro_invert_pitch", false);
    }

    @Override void attach(Context context) {
        Context app = context.getApplicationContext();
        sensors = (SensorManager) app.getSystemService(Context.SENSOR_SERVICE);
        windows = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);
        refresh();
    }

    private static int clamp(int value, int lo, int hi) { return Math.max(lo, Math.min(hi, value)); }

    private void save() {
        if (prefs != null) prefs.edit().putBoolean("gyro_enabled", enabled)
                .putInt("gyro_sensitivity", sensitivity).putInt("gyro_deadzone", deadzone)
                .putInt("gyro_smoothing", smoothing).putBoolean("gyro_shock", shock)
                .putBoolean("gyro_invert_yaw", invertYaw).putBoolean("gyro_invert_pitch", invertPitch).apply();
        refresh();
    }

    private void refresh() {
        if (sensors == null) return;
        sensors.unregisterListener(this);
        listening = false;
        nativeReset();
        if (!foreground || !enabled) return;
        Sensor gyro = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (gyro == null) return;
        try {
            listening = sensors.registerListener(this, gyro, 10_000);
            Sensor accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            if (listening && accelerometer != null) sensors.registerListener(this, accelerometer, 10_000);
        } catch (RuntimeException e) {
            sensors.unregisterListener(this);
            listening = false;
            System.err.println("[gyro] sensor unavailable: " + e);
        }
    }

    @Override void foreground(boolean value) { foreground = value; refresh(); }
    @Override void close() { foreground = false; refresh(); sensors = null; windows = null; }
    @Override void reset() { nativeReset(); }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!listening || !foreground || !enabled || event.values.length < 3) return;
        if (event.sensor.getType() == Sensor.TYPE_ACCELEROMETER) {
            System.arraycopy(event.values, 0, acceleration, 0, 3);
        } else if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            int rotation = windows == null ? 0 : windows.getDefaultDisplay().getRotation();
            nativeSample(event.timestamp, acceleration[0], acceleration[1], acceleration[2],
                    event.values[0], event.values[1], event.values[2], rotation,
                    sensitivity, deadzone, smoothing, shock, invertYaw, invertPitch);
        }
    }
    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 7) return;
        ui.toggle(ui.tr("Phone motion input", "手机体感输入"),
                ui.tr("Send the phone gyroscope to the game's six-axis controls. Stops in the background.",
                        "将手机陀螺仪接入游戏六轴输入；后台自动停止，需要手机具备陀螺仪。"),
                () -> enabled ? 1 : 0, v -> { enabled = v != 0; save(); });
        ui.number(ui.tr("Motion sensitivity", "体感灵敏度"), ui.tr("100 is one to one.", "100 为一比一。"),
                25, 300, 25, " %", () -> sensitivity, v -> { sensitivity = v; save(); });
        ui.number(ui.tr("Motion dead zone", "体感死区"), ui.tr("Ignore small hand tremors.", "忽略细小手抖。"),
                0, 100, 5, " %", () -> deadzone, v -> { deadzone = v; save(); });
        ui.number(ui.tr("Motion smoothing", "体感平滑"), ui.tr("Higher values reduce jitter.", "数值越高越平稳。"),
                0, 90, 10, " %", () -> smoothing, v -> { smoothing = v; save(); });
        ui.toggle(ui.tr("Ignore knocks", "忽略撞击"), ui.tr("Briefly suppress motion when the phone is knocked.",
                "手机受撞击时短暂屏蔽体感。"), () -> shock ? 1 : 0, v -> { shock = v != 0; save(); });
        ui.toggle(ui.tr("Invert motion horizontally", "体感水平反向"), "", () -> invertYaw ? 1 : 0,
                v -> { invertYaw = v != 0; save(); });
        ui.toggle(ui.tr("Invert motion vertically", "体感垂直反向"), "", () -> invertPitch ? 1 : 0,
                v -> { invertPitch = v != 0; save(); });
    }

    @Override void exportTo(JSONObject json) throws JSONException {
        JSONObject gyro = new JSONObject();
        gyro.put("enabled", enabled).put("sensitivity", sensitivity).put("deadzone", deadzone)
                .put("smoothing", smoothing).put("shock", shock).put("invertYaw", invertYaw).put("invertPitch", invertPitch);
        json.put("phoneMotion", gyro);
    }
    @Override void importFrom(JSONObject json) throws JSONException {
        JSONObject gyro = json.optJSONObject("phoneMotion");
        if (gyro == null) return;
        enabled = gyro.optBoolean("enabled", enabled);
        sensitivity = clamp(gyro.optInt("sensitivity", sensitivity), 25, 300);
        deadzone = clamp(gyro.optInt("deadzone", deadzone), 0, 100);
        smoothing = clamp(gyro.optInt("smoothing", smoothing), 0, 90);
        shock = gyro.optBoolean("shock", shock);
        invertYaw = gyro.optBoolean("invertYaw", invertYaw);
        invertPitch = gyro.optBoolean("invertPitch", invertPitch);
        save();
    }
}
