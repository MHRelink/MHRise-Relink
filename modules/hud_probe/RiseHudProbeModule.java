package io.github.iamwilmar.mhriseport;

final class RiseHudProbeModule extends RiseOptionalModules.Module {
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 11) return;
        ui.number(ui.tr("HUD probe: keep final draws", "HUD 定位：保留末尾绘制数"),
                ui.tr("Skip this many draws from the previous complete frame's end before hiding a range. Disabled while count is zero.",
                        "按上一完整帧从末尾回数，跳过这里指定的绘制数，再隐藏选定数量；隐藏数量为 0 时关闭。"),
                0, 1995, 5, "", () -> part(ui.ini(), "hud_probe_tail", 0), v -> setPart(ui.ini(), "hud_probe_tail", 0, v));
        ui.number(ui.tr("HUD probe: hidden draw count", "HUD 定位：隐藏绘制数量"),
                ui.tr("Diagnostic tool, default off. It may hide game graphics; set to zero to restore them.",
                        "默认关闭的诊断工具，会隐藏选中绘制片段；调回 0 即恢复。"),
                0, 60, 1, "", () -> part(ui.ini(), "hud_probe_tail", 1), v -> setPart(ui.ini(), "hud_probe_tail", 1, v));
        ui.action(ui.tr("Reset HUD draw diagnostics", "关闭 HUD 绘制诊断"), "", () -> {
            ui.ini().set("hud_probe_tail", null); ui.ini().set("hud_probe_hide", null); ui.changed();
        });
    }
    private static int part(Ini ini, String key, int index) {
        try { return Math.max(0, Math.min(index == 0 ? 1995 : 60, Integer.parseInt(ini.get(key).split(",")[index]))); }
        catch (RuntimeException invalid) { return 0; }
    }
    private static void setPart(Ini ini, String key, int index, int value) {
        int a = index == 0 ? value : part(ini, key, 0), b = index == 1 ? value : part(ini, key, 1);
        ini.set("hud_probe_hide", null);
        ini.set(key, b == 0 ? (a == 0 ? null : a + ",0") : a + "," + b);
    }
}
