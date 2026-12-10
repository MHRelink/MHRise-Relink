package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseComboBranchesOnly extends RiseOptionalModules.Module {
    private static final String KEY = "standalone_combos_visible";
    private SharedPreferences prefs;
    private boolean enabled;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs != null && prefs.getBoolean(KEY, false);
    }

    void setEnabled(boolean value) {
        enabled = value;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override boolean standaloneCombosVisible() { return enabled; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 6) return;
        ui.toggle(ui.tr("Standalone combo buttons", "独立组合键按键"),
                ui.tr("Show configured combo slots as touch buttons. Action-wheel branches can use the same slots independently.",
                        "将已配置的组合槽显示为触屏按键；动作轮盘分支可独立使用同一组组合槽。"),
                () -> enabled ? 1 : 0, value -> setEnabled(value != 0));
    }

    @Override void exportTo(JSONObject json) throws JSONException { json.put(KEY, enabled); }
    @Override void importFrom(JSONObject json) throws JSONException {
        if (json.has(KEY)) setEnabled(json.optBoolean(KEY, enabled));
    }
}
