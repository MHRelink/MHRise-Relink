package io.github.iamwilmar.mhriseport;

import android.content.SharedPreferences;
import org.json.JSONException;
import org.json.JSONObject;

// Owns wheel availability and settings; removing this directory restores ordinary A/X/ZR buttons.
final class RiseWheelCombosModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_wheel_combos";
    private SharedPreferences prefs;
    private boolean enabled = true;
    private int expandedWheel = -1;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        enabled = prefs == null || prefs.getBoolean(KEY, true);
    }

    void setEnabled(boolean value) {
        enabled = value;
        if (prefs != null) prefs.edit().putBoolean(KEY, value).apply();
    }

    @Override boolean actionWheelsEnabled() { return enabled; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 5 && page != 6) return;
        ui.toggle(ui.tr("Combos on wheels", "组合键放入轮盘"),
                ui.tr("Enable combo branches on A, X and ZR. Independent combo buttons have their own switch; both can be enabled. Assignments stay saved when off.",
                        "启用 A、X、ZR 的组合键分支。与独立组合键按键分别开关，可以同时开启；关闭后保留映射。"),
                () -> enabled ? 1 : 0, value -> setEnabled(value != 0));
        if (page != 5) return;
        Controls cfg = ui.controls();
        ui.header(ui.tr("Action wheels", "动作轮盘"));
        String[] wheelNames = {"A", "X", "ZR"};
        String[] directions = {ui.tr("Up", "上"), ui.tr("Right", "右"), ui.tr("Down", "下"), ui.tr("Left", "左")};
        String[] mappings = new String[Controls.COMBOS + 1];
        mappings[0] = ui.tr("None", "无");
        for (int i = 1; i < mappings.length; i++) {
            String name = cfg.label[Controls.Ctl.COMBO1.ordinal() + i - 1];
            mappings[i] = name == null ? ui.tr("Combo " + i, "组合键 " + i) : name;
        }
        for (int wheel = 0; wheel < Controls.WHEELS; wheel++) {
            final int w = wheel;
            ui.action(ui.tr(wheelNames[w] + " wheel", wheelNames[w] + " 轮盘") + " · "
                            + (cfg.wheelEnabled[w] ? ui.tr("On", "开") : ui.tr("Off", "关"))
                            + (expandedWheel == w ? "  ▴" : "  ▾"),
                    ui.tr("Tap to show or hide the switch and four directions.", "点击展开或收起开关和四个方向。"),
                    () -> { expandedWheel = expandedWheel == w ? -1 : w; ui.rebuild(); });
            if (expandedWheel != w) continue;
            ui.toggle(ui.tr("Enable wheel", "启用轮盘"),
                    ui.tr("Slide from the main button to a branch, or tap an open branch.", "从主键滑向分支，或点按已展开的分支。"),
                    () -> cfg.wheelEnabled[w] ? 1 : 0, value -> { cfg.wheelEnabled[w] = value != 0; ui.rebuild(); });
            cfg.optional().wheelSettings(ui, w);
            for (int branch = 0; branch < Controls.WHEEL_BUTTONS; branch++) {
                final int b = branch;
                ui.choice(wheelNames[w] + " · " + directions[b],
                        ui.tr("The combo to press in this direction.", "设置此方向触发的组合键。"), mappings,
                        () -> Math.max(0, Math.min(Controls.COMBOS, cfg.wheelCombo[w][b])),
                        value -> cfg.wheelCombo[w][b] = value);
            }
        }
    }

    @Override void exportTo(JSONObject json) throws JSONException { json.put(KEY, enabled); }

    @Override void importFrom(JSONObject json) {
        if (json.has(KEY)) setEnabled(json.optBoolean(KEY, enabled));
    }
}
