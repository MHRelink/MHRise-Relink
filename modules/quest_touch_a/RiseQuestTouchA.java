package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

final class RiseQuestTouchA extends RiseOptionalModules.Module {
    private static final String KEY = "module_quest_touch_a";
    private static final int QUEST = RiseGameState.HUNT_HUD | RiseGameState.CAN_RUN;
    private static final int OTHER = RiseGameState.VILLAGE | RiseGameState.MENU | RiseGameState.ITEM_POUCH | RiseGameState.LOADING;
    private SharedPreferences prefs;
    private boolean enabled = true;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs == null || prefs.getBoolean(KEY, true);
    }

    private void setEnabled(boolean value) {
        enabled = value;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override boolean screenGestureAEnabled(int state) {
        return enabled || (state & QUEST) == 0 || (state & OTHER) != 0;
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page == 5) ui.toggle(ui.tr("Blank-screen A in quests", "任务中空白区域触发 A"),
                ui.tr("Tap or hold an eligible blank area to press A during quests. The A button, camera swipes and menus still work when this is off.",
                        "在任务中，轻点或长按指定空白区域可触发 A。关闭后，屏幕 A 按键、滑动视角和菜单操作仍可使用。"),
                () -> enabled ? 1 : 0, value -> setEnabled(value != 0));
    }

    @Override void exportTo(JSONObject json) throws JSONException { json.put(KEY, enabled); }
    @Override void importFrom(JSONObject json) { if (json.has(KEY)) setEnabled(json.optBoolean(KEY, enabled)); }
}
