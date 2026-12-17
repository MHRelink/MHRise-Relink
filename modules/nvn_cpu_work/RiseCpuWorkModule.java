package io.github.iamwilmar.mhriseport;

final class RiseCpuWorkModule extends RiseOptionalModules.Module {
    @Override String[] flags() {
        return new String[] {"no_cmd_thread", "no_pso_stamp", "no_compute_skip", "no_mirror_memo"};
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        ui.header(ui.tr("CPU work", "CPU 工作"));
        ui.flag(ui.tr("Command recording thread", "命令录制线程"),
                ui.tr("Record Vulkan commands on a separate thread. Turn off if a driver is unstable.",
                        "在独立线程录制 Vulkan 命令；若驱动不稳定可关闭。"), "no_cmd_thread", true);
        ui.flag(ui.tr("Pipeline-state cache", "管线状态缓存"),
                ui.tr("Reuse unchanged pipeline state during command submission.", "提交命令时复用未变化的管线状态。"),
                "no_pso_stamp", true);
        ui.flag(ui.tr("Compute binding reuse", "计算绑定复用"),
                ui.tr("Skip compatible bindless descriptor-set rebinding between dispatches.",
                        "连续计算调度时跳过兼容的无绑定描述符集重绑。"), "no_compute_skip", true);
        ui.flag(ui.tr("Buffer mirror reuse", "缓冲镜像复用"),
                ui.tr("Reuse validated CPU-side buffer copies. Turn off if data appears stale.",
                        "复用已校验的 CPU 缓冲副本；若数据异常陈旧可关闭。"), "no_mirror_memo", true);
    }
}
