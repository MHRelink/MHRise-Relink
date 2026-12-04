package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional main-wheel light ring; removing this directory restores the stock drawing. */
public final class RiseWheelGlowModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_wheel_glow";
    private SharedPreferences prefs;
    private boolean enabled;
    private int style;

    @Override public void load(SharedPreferences value) {
        prefs = value;
        enabled = prefs.getBoolean(KEY, false);
        style = Math.max(0, Math.min(1, prefs.getInt(KEY + "_style", 0)));
    }

    private void set(boolean value) {
        enabled = value;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override public boolean wheelGlowEnabled() { return enabled; }
    @Override public int wheelGlowStyle() { return style; }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page != 5) return;
        menu.toggle(menu.tr("Wheel main-button glow", "轮盘主键光效"), "", () -> enabled ? 1 : 0,
                value -> { set(value != 0); menu.changed(); });
        if (enabled) menu.choice(menu.tr("Wheel glow colour", "轮盘光效颜色"), "",
                new String[]{menu.tr("Gold", "金色"), menu.tr("Blue", "蓝色")}, () -> style,
                value -> {
                    style = Math.max(0, Math.min(1, value));
                    if (prefs != null) prefs.edit().putInt(KEY + "_style", style).apply();
                    menu.changed();
                });
    }

    @Override public void exportTo(JSONObject out) throws JSONException { out.put(KEY, enabled).put(KEY + "_style", style); }
    @Override public void importFrom(JSONObject in) {
        if (in.has(KEY)) set(in.optBoolean(KEY, false));
        style = Math.max(0, Math.min(1, in.optInt(KEY + "_style", style)));
        if (prefs != null) prefs.edit().putInt(KEY + "_style", style).apply();
    }
}
