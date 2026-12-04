package io.github.iamwilmar.mhriseport;

final class RisePerformanceHudModule extends RiseOptionalModules.Module {
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        ui.choice(ui.tr("Performance overlay position", "性能悬浮窗位置"), "", new String[] {
                ui.tr("Top left", "左上"), ui.tr("Top center", "上中"), ui.tr("Top right", "右上"),
                ui.tr("Bottom left", "左下"), ui.tr("Bottom center", "下中"), ui.tr("Bottom right", "右下")},
                () -> value(ui.ini(), "hud_pos", 0, 0, 5), v -> ui.ini().set("hud_pos", Integer.toString(v)));
        ui.choice(ui.tr("Performance overlay size", "性能悬浮窗字号"), "", new String[] {
                ui.tr("Small", "小"), ui.tr("Normal", "标准"), ui.tr("Large", "大")},
                () -> value(ui.ini(), "hud_size", 1, 0, 2), v -> ui.ini().set("hud_size", Integer.toString(v)));
        ui.toggle(ui.tr("Horizontal performance overlay", "性能悬浮窗横向排列"), "",
                () -> value(ui.ini(), "hud_horizontal", 0, 0, 1), v -> ui.ini().set("hud_horizontal", Integer.toString(v)));
        ui.number(ui.tr("Performance overlay background", "性能悬浮窗背景透明度"),
                ui.tr("0 is transparent; 100 is opaque. Text remains readable.", "0 为全透明，100 为不透明；文字保持显示。"),
                0, 100, 20, " %", () -> value(ui.ini(), "hud_opacity", 100, 0, 100), v -> ui.ini().set("hud_opacity", Integer.toString(v)));
    }
    static int value(Ini ini, String key, int fallback, int lo, int hi) {
        try { return Math.max(lo, Math.min(hi, Integer.parseInt(ini.get(key)))); }
        catch (RuntimeException invalid) { return fallback; }
    }
}
