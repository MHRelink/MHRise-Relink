package io.github.iamwilmar.mhriseport;

final class RiseThermalHudModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"no_hud_heat"}; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        ui.flag(ui.tr("Heat", "发热"),
                ui.tr("Android's thermal headroom, not a temperature reading. Android 12 and later; yellow from 80%, red from 95%, with throttling likely near 100%.",
                        "显示 Android 系统热压力余量，并非摄氏温度；需 Android 12 及以上。80% 起黄色，95% 起红色，接近 100% 时可能降频。"),
                "no_hud_heat", true);
    }
}
