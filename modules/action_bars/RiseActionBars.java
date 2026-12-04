package io.github.iamwilmar.mhriseport;

final class RiseActionBars extends RiseOptionalModules.Module {
    @Override int actionBarCount() { return 21; }

    @Override String actionBarLabel(Controls cfg, int slot, String fallback) {
        String name = cfg.actionBarName[slot];
        return name == null || name.isEmpty() ? fallback : name;
    }

    @Override void actionBarSettings(RiseOptionalModules.Menu ui) {
        String title = ui.tr("Rename current bar", "重命名当前栏");
        String help = ui.tr("Name this action bar (up to 24 characters). Leave empty to restore its default name.",
                "为当前动作栏命名，最多 24 个字符；留空恢复默认名称。");
        ui.action(title, help, () -> {
            Controls cfg = ui.controls();
            int slot = cfg.activeActionBar;
            String name = cfg.actionBarName[slot];
            ui.prompt(title, help, name == null ? "" : name, 24, value -> {
                if (value == null) return;
                cfg.actionBarName[slot] = Controls.cleanActionBarName(value);
                cfg.saveNow();
                ui.changed();
            });
        });
    }
}
