package io.github.iamwilmar.mhriseport;

final class RiseDrawDistanceModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"draw_distance_75", "draw_distance_50", "draw_distance_33", "draw_distance_25"}; }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page == 1) ui.exclusive(ui.tr("Draw distance", "渲染距离"),
                ui.tr("Shorter object draw distance can reduce distant geometry work. 100% restores the game's distance. Applies live.",
                        "降低远处物体的绘制距离，减少远景几何处理；100% 恢复游戏原值。实时生效。"),
                new String[] {"100%", "75%", "50%", "33%", "25%"},
                new String[] {null, "draw_distance_75", "draw_distance_50", "draw_distance_33", "draw_distance_25"});
    }
}
