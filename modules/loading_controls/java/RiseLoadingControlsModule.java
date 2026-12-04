package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

/** Hides gameplay buttons only while the native state bridge reports a scene transition. */
public final class RiseLoadingControlsModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_loading_controls";
    private SharedPreferences prefs;
    private boolean enabled = true;
    private boolean visible = true;

    @Override public void load(SharedPreferences value) {
        prefs = value;
        enabled = prefs.getBoolean(KEY, true);
    }

    private void set(boolean value) {
        enabled = value;
        if (!value) visible = true;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override public boolean onGameState(Controls controls, int state) {
        // An explicit transition sample, never the generic MENU bit.
        visible = !enabled || (state & RiseGameState.LOADING) == 0;
        return false;
    }

    @Override public boolean controlsVisible() { return visible; }
    @Override public void foreground(boolean foreground) { if (!foreground) visible = true; }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page == 5) menu.toggle(menu.tr("Hide controls while loading", "加载时隐藏常规虚拟键"), "", () -> enabled ? 1 : 0,
                value -> { set(value != 0); menu.changed(); });
    }

    @Override public void exportTo(JSONObject out) throws JSONException { out.put(KEY, enabled); }
    @Override public void importFrom(JSONObject in) { if (in.has(KEY)) set(in.optBoolean(KEY, true)); }
}
