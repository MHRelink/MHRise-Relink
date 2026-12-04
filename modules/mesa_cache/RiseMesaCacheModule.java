package io.github.iamwilmar.mhriseport;

final class RiseMesaCacheModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"no_mesa_cache"}; }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page == 2) ui.flag(ui.tr("Mesa driver disk cache paths", "补全 Mesa 驱动缓存路径"),
                ui.tr("Create writable private cache directories before loading the driver. Existing driver environment values take priority. Restart to apply.",
                        "加载驱动前补全可写的私有缓存目录；保留已设置的驱动环境变量。重启游戏生效。"), "no_mesa_cache", true);
    }
}
