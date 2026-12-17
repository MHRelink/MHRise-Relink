package io.github.iamwilmar.mhriseport;

final class RiseThermalHudModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"no_hud_heat"}; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        ui.flag(ui.tr("Heat", "发热"),
                ui.tr("Shows the hottest readable CPU/GPU thermal-zone temperature in °C; falls back to battery temperature, then Android thermal headroom (Android 12+). CPU/GPU: yellow at 70°C, red at 80°C; battery: yellow at 42°C, red at 46°C.",
                        "优先显示可读取的 CPU/GPU 热区最高温度；不可用时依次回退到电池温度和 Android 热压力余量（仅 Android 12 及以上）。CPU/GPU 温度 70°C 起黄色、80°C 起红色；电池温度 42°C 起黄色、46°C 起红色。"),
                "no_hud_heat", true);
    }
}
