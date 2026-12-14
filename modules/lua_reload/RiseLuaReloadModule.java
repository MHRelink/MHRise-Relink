package io.github.iamwilmar.mhriseport;

import android.widget.Toast;

final class RiseLuaReloadModule extends RiseOptionalModules.Module {
    @Override void luaSettings(RiseOptionalModules.Menu ui, GameActivity activity) {
        ui.action(ui.tr("Reload Lua mods", "热重载 Lua MOD"),
                ui.tr("Rerun enabled Lua scripts. A mod's game files (PAK) load on the next start.",
                        "重新执行已启用的 Lua 脚本。MOD 的游戏文件（PAK）需重启游戏后加载。"),
                () -> Toast.makeText(activity, reload(ui, activity), Toast.LENGTH_LONG).show());
    }

    private static String reload(RiseOptionalModules.Menu ui, GameActivity activity) {
        switch (ModUi.runtime()) {
            case 0:
                return ui.tr("Lua is inactive. Enable a Lua mod and restart the game.", "Lua 运行时未启动。请启用 Lua MOD 后重启游戏。");
            case 1:
                return ui.tr("Scripts will load when you enter the village or a quest.", "进入村庄或任务后，Lua 脚本会自动加载。");
            default:
                return activity.reloadScripts()
                        ? ui.tr("Lua reload requested. See Debug → Lua / TDB for the result.", "已请求热重载，结果可在「调试 → Lua / TDB」查看。")
                        : ui.tr("Couldn't queue the Lua reload request.", "未能提交 Lua 热重载请求。");
        }
    }
}
