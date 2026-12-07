package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;

final class RisePowerHudModule extends RiseOptionalModules.Module {
    private static final int UNAVAILABLE = Integer.MIN_VALUE;
    private static final long SAMPLE_MS = 2000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private Context context;
    private boolean foreground;

    private static native void nativeSample(int milliwatts);

    private final Runnable sample = new Runnable() {
        @Override public void run() {
            if (!foreground || context == null) return;
            int milliwatts = UNAVAILABLE;
            try {
                BatteryManager batteryManager = context.getSystemService(BatteryManager.class);
                Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
                if (batteryManager != null && battery != null)
                    milliwatts = estimateMilliwatts(
                            batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW),
                            battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1));
            } catch (RuntimeException ignored) {
                // Some device builds do not expose the sticky battery sample while the game is active.
            }
            nativeSample(milliwatts);
            main.postDelayed(this, SAMPLE_MS);
        }
    };

    @Override String[] flags() { return new String[] {"no_hud_power"}; }

    @Override void attach(Context context) { this.context = context.getApplicationContext(); }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        ui.flag(ui.tr("Battery power", "电池功率"),
                ui.tr("Battery-side power estimate. Positive while discharging, negative while charging; N/A if unsupported.",
                        "显示电池侧瞬时功率估算。放电为正，充电为负；设备不支持时显示 N/A。"),
                "no_hud_power", true);
    }

    @Override void foreground(boolean value) {
        foreground = value;
        main.removeCallbacks(sample);
        if (value && context != null) main.post(sample);
    }

    @Override void close() {
        foreground = false;
        main.removeCallbacks(sample);
        context = null;
    }

    static int estimateMilliwatts(int currentMicroamps, int voltageMillivolts) {
        if (currentMicroamps == UNAVAILABLE || voltageMillivolts <= 0) return UNAVAILABLE;
        long milliwatts = -(long) currentMicroamps * voltageMillivolts / 1_000_000L;
        return (int) Math.max(-Integer.MAX_VALUE, Math.min(Integer.MAX_VALUE, milliwatts));
    }
}
