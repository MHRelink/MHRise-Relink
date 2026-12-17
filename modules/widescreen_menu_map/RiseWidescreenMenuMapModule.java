package io.github.iamwilmar.mhriseport;

final class RiseWidescreenMenuMapModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"widescreen_menu_map_disabled"}; }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 1 || !GameActivity.luaBuild(ui.context())) return;
        ui.flag(ui.tr("Aspect-ratio menu and map fixes", "宽屏菜单／地图修正"),
                ui.tr("Fit loading screens, dialogs, maps, results and event filters to the game's validated window aspect. 16:9 stays unchanged. Takes effect on the next game start, together with Display > Aspect ratio.",
                        "按游戏窗口已校验生效的比例适配加载画面、对话框、地图、结算背景及过场滤镜；16:9 保持原状。与显示→屏幕比例一起在下次启动游戏时生效。"),
                "widescreen_menu_map_disabled", true);
    }
}
