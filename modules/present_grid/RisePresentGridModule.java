package io.github.iamwilmar.mhriseport;

final class RisePresentGridModule extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"no_present_grid"}; }
    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 0) return;
        ui.flag(ui.tr("Even frame pacing", "均匀帧间隔"),
                ui.tr("Request a matching display rate and use actual presentation times when available.",
                        "向系统请求匹配的刷新率。设备支持时，根据实际呈现时间调整帧间隔。"),
                "no_present_grid", true);
    }
}
