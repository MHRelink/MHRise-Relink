# 热状态 HUD

把上游的 `HEAT` 统计行及其 Android thermal-headroom 采样放在本模块。它显示系统热降频余量，不是摄氏温度；Android 12 以下或读数不可用时显示 `HEAT N/A`。保留「性能 → 性能监视 → 发热」开关。

删除整个 `modules/thermal_hud` 目录并重新构建，即移除设置入口、采样和统计行；帧率、CPU/GPU、内存、着色器及其他性能 HUD 保持原样。
