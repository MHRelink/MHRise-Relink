# 热状态 HUD

本可选模块提供 `性能 → 性能监视 → 发热` 行，并保留 `no_hud_heat` 开关。采样在独立后台线程运行，每两秒最多检查 200 个 thermal zone 和 64 个候选 CPU/GPU 热区；路径、每行读取长度及传感器值均有上限。HUD 按优先级显示可读 CPU/GPU 热区中的最高摄氏温度、电池摄氏温度、Android thermal headroom，均不可用时显示 `HEAT N/A`。热余量每 12 秒采样一次，以符合 Android API 的调用间隔。

CPU/GPU 温度 70°C 起黄色、80°C 起红色；电池温度 42°C 起黄色、46°C 起红色；热余量 80% 起黄色、95% 起红色。删除整个 `modules/thermal_hud` 目录并重新构建，即移除设置入口、采样和统计行；其他性能 HUD 保持原样。
