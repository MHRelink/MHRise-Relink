package io.github.iamwilmar.mhriseport;

final class RiseBindlessArraysModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"bindless_arrays", "no_bindless_arrays"}; }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page == 1) ui.exclusive(ui.tr("Bindless texture arrays", "无绑定纹理数组"),
                ui.tr("Independent of shadows. Auto follows the driver compatibility policy. Restart to apply.",
                        "独立于阴影开关。自动模式使用驱动兼容策略；开、关可分别测试设备表现。重启游戏生效。"),
                new String[] {ui.tr("Auto", "自动"), ui.tr("On", "开"), ui.tr("Off", "关")},
                new String[] {null, "bindless_arrays", "no_bindless_arrays"});
    }
}
