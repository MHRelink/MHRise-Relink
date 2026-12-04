package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseAutoRun extends RiseOptionalModules.Module {
    private static final String KEY = "auto_run_enabled";
    private SharedPreferences prefs;
    private boolean enabled;
    private boolean running;
    private int mode;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        if (prefs.contains(KEY)) enabled = prefs.getBoolean(KEY, false);
        else {
            enabled = prefs.getBoolean("auto_run_r", false) || prefs.getBoolean("auto_zr", false);
            prefs.edit().putBoolean(KEY, enabled).apply();
        }
        reset();
    }

    void setEnabled(boolean value) {
        enabled = value;
        reset();
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 5) return;
        ui.toggle(ui.tr("Auto run", "自动奔跑"),
                ui.tr("With a sheathed weapon, push the touch stick past 30% to run using R or ZR, following the game's control type. Below 20%, action buttons or menus stop it. Shoulder buttons remain usable together.",
                        "收刀时推动触屏左摇杆超过 30% 自动奔跑，随游戏操作类型使用 R 或 ZR；回到 20% 以下、按动作键或打开菜单时停止，可与肩键同时使用。"),
                this::autoRunState, value -> setEnabled(value != 0));
    }

    @Override void exportTo(JSONObject json) throws JSONException { json.put("autoRunEnabled", enabled); }

    @Override void importFrom(JSONObject json) throws JSONException { importFrom(json, null); }

    @Override void importFrom(JSONObject json, JSONObject root) throws JSONException {
        if (json != null && json.has("autoRunEnabled")) {
            setEnabled(json.optBoolean("autoRunEnabled", enabled));
        } else if ((json != null && json.has("autoRunR")) || (root != null && root.has("autoZr"))) {
            setEnabled((json != null && json.optBoolean("autoRunR", false))
                    || (root != null && root.optBoolean("autoZr", false)));
        }
    }

    @Override boolean replacesAutoZr() { return true; }

    @Override int autoRunState() { return enabled ? 1 : 0; }

    @Override boolean toggleAutoRun() {
        setEnabled(!enabled);
        return true;
    }

    @Override long runButtons(boolean active, int gameState, boolean stick, float x, float y, long manual) {
        int selected = gameState & (RiseGameState.RUN_R | RiseGameState.RUN_ZR);
        if (selected != mode) {
            running = false;
            mode = selected;
        }
        long button = mode == RiseGameState.RUN_R ? Controls.R : mode == RiseGameState.RUN_ZR ? Controls.ZR : 0;
        long interrupts = Controls.A | Controls.B | Controls.X | Controls.Y | Controls.PLUS | Controls.MINUS;
        running = enabled && active && stick && button != 0 && (gameState & RiseGameState.CAN_RUN) != 0
                && (gameState & (RiseGameState.MENU | RiseGameState.ITEM_POUCH)) == 0
                && (manual & interrupts) == 0 && Float.isFinite(x) && Float.isFinite(y)
                && Math.hypot(x, y) >= (running ? 0.20f : 0.30f);
        return running ? button : 0;
    }

    @Override void reset() {
        running = false;
        mode = 0;
    }
}
