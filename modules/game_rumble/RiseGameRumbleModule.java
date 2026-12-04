package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.view.InputDevice;
import java.util.ArrayList;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseGameRumbleModule extends RiseOptionalModules.Module {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayList<Vibrator[]> pads = new ArrayList<>();
    private SharedPreferences prefs;
    private Context context;
    private Vibrator phone;
    private boolean enabled, phoneFallback, foreground, active;
    private int strength = 100;
    private long scannedAt = -2000;
    private static native long nativeRead();
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!foreground || !enabled) return;
            long packed = nativeRead();
            float left = Float.intBitsToFloat((int) packed);
            float right = Float.intBitsToFloat((int) (packed >>> 32));
            rumble(left, right);
            main.postDelayed(this, 20);
        }
    };

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs.getBoolean("game_rumble_enabled", false);
        phoneFallback = prefs.getBoolean("game_rumble_phone", false);
        strength = Math.max(0, Math.min(200, prefs.getInt("game_rumble_strength", 100)));
    }
    @Override void attach(Context context) { this.context = context.getApplicationContext(); }
    private void save() {
        if (prefs != null) prefs.edit().putBoolean("game_rumble_enabled", enabled)
                .putBoolean("game_rumble_phone", phoneFallback).putInt("game_rumble_strength", strength).apply();
        restart();
    }
    private void restart() {
        main.removeCallbacks(tick);
        stop();
        if (foreground && enabled && context != null) main.post(tick);
    }
    @Override void foreground(boolean value) { foreground = value; restart(); }
    @Override void reset() { stop(); }
    @Override void close() {
        foreground = false;
        main.removeCallbacks(tick);
        stop();
        pads.clear(); phone = null; context = null;
    }

    static int amplitude(float level, int strength) {
        if (!Float.isFinite(level) || level <= 0 || strength <= 0) return 0;
        return Math.round(Math.min(1f, (float) Math.pow(Math.min(1f, level), .7) * Math.min(200, strength) / 100f) * 255);
    }
    @Override synchronized void rumble(float left, float right) {
        if (!enabled || !foreground || strength <= 0 || context == null) { stop(); return; }
        if (amplitude(Math.max(left, right), strength) == 0) { stop(); return; }
        try {
            if (SystemClock.uptimeMillis() - scannedAt >= 2000) scan();
            active = true;
            output(left, right, 60);
        } catch (RuntimeException e) {
            stop();
            System.err.println("[rumble] vibrator unavailable: " + e);
        }
    }
    private synchronized void test() {
        if (context == null || strength <= 0) return;
        stop();
        try {
            scan();
            active = true;
            output(.9f, .9f, 350);
        } catch (RuntimeException e) {
            stop();
            System.err.println("[rumble] vibrator test unavailable: " + e);
        }
    }
    private void output(float left, float right, long duration) {
        if (pads.isEmpty() && phoneFallback) {
            if (phone == null) {
                if (Build.VERSION.SDK_INT >= 31) {
                    VibratorManager manager = (VibratorManager) context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
                    if (manager != null) phone = manager.getDefaultVibrator();
                } else phone = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (phone != null && phone.hasVibrator()) play(phone, Math.max(left, right), duration);
        } else {
            if (phone != null) phone.cancel();
            for (Vibrator[] pad : pads) {
                if (pad.length >= 2) { play(pad[0], left, duration); play(pad[1], right, duration); }
                else play(pad[0], Math.max(left, right), duration);
            }
        }
    }
    private void play(Vibrator vibrator, float level, long duration) {
        int value = amplitude(level, strength);
        boolean amplitudeControl = vibrator.hasAmplitudeControl();
        if (value == 0 || (!amplitudeControl && value < 48)) { vibrator.cancel(); return; }
        vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitudeControl ? value : VibrationEffect.DEFAULT_AMPLITUDE));
    }
    private synchronized void stop() {
        if (!active) return;
        active = false;
        for (Vibrator[] pad : pads) for (Vibrator vibrator : pad) cancel(vibrator);
        if (phone != null) cancel(phone);
    }
    private static void cancel(Vibrator vibrator) {
        try { vibrator.cancel(); } catch (RuntimeException ignored) {}
    }
    private void scan() {
        for (Vibrator[] pad : pads) for (Vibrator vibrator : pad) cancel(vibrator);
        pads.clear();
        scannedAt = SystemClock.uptimeMillis();
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice device = InputDevice.getDevice(id);
            if (device == null || device.isVirtual()
                    || (!device.supportsSource(InputDevice.SOURCE_GAMEPAD) && !device.supportsSource(InputDevice.SOURCE_JOYSTICK))) continue;
            ArrayList<Vibrator> motors = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager = device.getVibratorManager();
                for (int motor : manager.getVibratorIds()) {
                    Vibrator vibrator = manager.getVibrator(motor);
                    if (vibrator.hasVibrator()) motors.add(vibrator);
                }
            } else {
                Vibrator vibrator = device.getVibrator();
                if (vibrator != null && vibrator.hasVibrator()) motors.add(vibrator);
            }
            if (!motors.isEmpty()) pads.add(motors.toArray(new Vibrator[0]));
        }
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 7) return;
        ui.toggle(ui.tr("Game event rumble", "游戏事件震动"),
                ui.tr("Use game vibration output on connected controllers. Independent of touch button feedback.",
                        "将游戏事件震动传给实体手柄，与触屏按键反馈独立。"),
                () -> enabled ? 1 : 0, v -> { enabled = v != 0; save(); });
        ui.number(ui.tr("Game rumble strength", "游戏震动强度"), "", 0, 200, 10, " %",
                () -> strength, v -> { strength = v; save(); });
        ui.toggle(ui.tr("Use phone if no rumble controller", "无震动手柄时使用手机"), "",
                () -> phoneFallback ? 1 : 0, v -> { phoneFallback = v != 0; save(); });
        ui.action(ui.tr("Test game rumble", "测试游戏震动"), ui.tr("Vibrate for 350 ms.", "持续震动 350 毫秒。"),
                this::test);
    }
    @Override void exportTo(JSONObject json) throws JSONException {
        json.put("gameRumble", new JSONObject().put("enabled", enabled).put("strength", strength).put("phone", phoneFallback));
    }
    @Override void importFrom(JSONObject json) throws JSONException {
        JSONObject rumble = json.optJSONObject("gameRumble");
        if (rumble == null) return;
        enabled = rumble.optBoolean("enabled", enabled);
        phoneFallback = rumble.optBoolean("phone", phoneFallback);
        strength = Math.max(0, Math.min(200, rumble.optInt("strength", strength)));
        save();
    }
}
