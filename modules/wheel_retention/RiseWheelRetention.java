package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseWheelRetention extends RiseOptionalModules.Module {
    static final long KEEP_MS = 4000;
    private SharedPreferences prefs;
    private boolean enabled = true;
    private final long[] until = new long[Controls.WHEELS];

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs.getBoolean("wheel_retention", true);
    }
    void setEnabled(boolean enabled) {
        this.enabled = enabled; reset();
        if (prefs != null) prefs.edit().putBoolean("wheel_retention", enabled).apply();
    }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page == 5) ui.toggle(ui.tr("Keep action wheel after release", "松手保留动作轮盘"),
                ui.tr("Keep branches for four seconds after releasing A, X or ZR. Tap a branch to execute it and restart the timer. Only the wheel remains, no buttons stay held.",
                        "松开 A、X 或 ZR 主键后保留分支 4 秒，点击分支触发组合键并重新计时；保留期间自动释放主键。"),
                () -> enabled ? 1 : 0, value -> setEnabled(value != 0));
    }
    private boolean valid(int wheel) { return wheel >= 0 && wheel < until.length; }
    @Override void wheelOpened(int wheel, long now) { if (valid(wheel)) until[wheel] = 0; }
    @Override void wheelReleased(int wheel, long now) { if (enabled && valid(wheel)) until[wheel] = now + KEEP_MS; }
    @Override void wheelUsed(int wheel, long now) { wheelReleased(wheel, now); }
    @Override boolean wheelOpen(int wheel, long now) { return enabled && valid(wheel) && now < until[wheel]; }
    @Override long nextWheelExpiry(long now) {
        long next = Long.MAX_VALUE;
        if (enabled) for (long expiry : until) if (expiry > now) next = Math.min(next, expiry);
        return next;
    }
    @Override void reset() { java.util.Arrays.fill(until, 0); }
    @Override void exportTo(JSONObject json) throws JSONException { json.put("wheelRetention", enabled); }
    @Override void importFrom(JSONObject json) throws JSONException {
        if (json.has("wheelRetention")) setEnabled(json.optBoolean("wheelRetention", enabled));
    }
}
