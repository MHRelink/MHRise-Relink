package io.github.iamwilmar.mhriseport;

final class RiseWidescreenFovModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"hud_stretch"}; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 1) return;
        ui.flag(ui.tr("Stretch the HUD", "拉伸 HUD"),
                ui.tr("Stretch the HUD and menus together. Restart the game after changing this setting.",
                        "让 HUD 和菜单整体随画面拉伸。更改后需完全退出并重新启动游戏。"), "hud_stretch", false);
    }
}
