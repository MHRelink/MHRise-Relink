# 任务内子弹袋 HUD 节点证据

目标：本地 JP 16.0.2 的原始 `main.elf`。SHA-256：`bb1fca831e6d26a74c4d214d06a89c70a2e5ad5b602eb57c63f1f1bc92818c63`；build ID：`d2fd97779381fb9a836c674192d0133adbf4acac`。

真实 TDB 与 ARM64 指令交叉核对：

- `snow.gui.GuiManager.get_refGuiQuestHudBulletSlider()`（方法 441154）返回 `snow.gui.GuiQuestHudBulletSlider`（类型 145023）。
- 该对象的 `_BulletSliderView` 是 `via.gui.View`，TDB 声明偏移 `0x50`，实际对象字段偏移 `0xa0`；Lua 使用 TDB 字段名访问，不硬编码这些偏移。
- `awake`（方法 422015，`0x565e024`）从同一个 GUI controller 解析 View 并存入 `+0xa0`，后续 16 个 Panel 也由该 controller 按资源路径解析。
- `start`（422016，`0x565ec9c`）、`lateUpdate`（422017，`0x565f36c`）及列表、弓瓶更新没有直接修改 View Position。
- `GuiManager` 另有专用 `entryBulletSliderUIPrefab` 与 `guiHudBulletSliderUIObject`，不同于道具 HUD。getter 441154（`0x275cfc`）返回实际 `+0x408`，弹药 HUD 的 `start` 将自身注册到该字段。

因此模块只移动专用 `_BulletSliderView` 一次，由其后代继承相同位移；不逐个移动 `_BulletSliderPanel`、列表、行、图标、名称、数量或弓瓶 Panel，避免父子叠加位移。此目标与菜单中的 `_BulletItemListGrid` 无关。

复用现有 `create_hud_transform(true)`；仅在此模块检测 View 地址变化时重建变换闭包，以新对象的原始坐标为基线，避免分辨率变化后重建仍继承旧对象的绝对位置。暂时无法取得已移动 View 时保留 active，保证归零请求可在 View 返回后完成。

可重复原始证据位于 `D:/Temp/Codex/mhrise-ammo-hud-20261204/`：`ammo-types.txt`、`ammo-methods.txt`、`gui-methods.txt`、`ammo-manager.txt`、`ammo-evidence.py`。这是独立任务弹药 HUD、且 `_BulletSliderView` 是其唯一专用 View，可由静态代码及 TDB 确认；实际资源中的所有父子连接仍需 GUI 资源树或真机画面验收，本轮没有设备控件树或真机验收。
