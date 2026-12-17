package io.github.iamwilmar.mhriseport;

final class RiseOtherHuntersCompanionsModule extends RiseOptionalModules.Module {
    @Override String[] flags() {
        return new String[] {"other_hunters_no_effects", "other_hunters_hidden"};
    }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 1 || !GameActivity.luaBuild(ui.context())) return;
        ui.exclusive(ui.tr("Other hunters and companions", "其他玩家猎人／随从显示"),
                ui.tr("Full: unchanged. No effects: disable only remote effects. Simple: colored hunter/buddy markers and available player names. Your hunter and buddies stay unchanged. Applies live.",
                        "完整：保持原状；关闭特效：仅关闭其他玩家及其随从特效；简化：使用彩色猎人／猫／狗标记与可读取的玩家名。保留自己的猎人和随从。实时生效。"),
                new String[] {ui.tr("Full", "完整"), ui.tr("No effects", "关闭特效"), ui.tr("Simple", "简化")},
                new String[] {null, "other_hunters_no_effects", "other_hunters_hidden"});
    }
}
