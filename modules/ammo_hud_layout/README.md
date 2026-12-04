# 子弹袋 HUD 独立移动框

本目录实现任务内子弹／弓瓶 HUD 的移动。编辑入口、框尺寸和默认位置由 `RiseAmmoHudLayout.java` 提供；原生槽编号为 `6`，原有六项编号保留。

`ammo_layout.lua.h` 只移动 `GuiQuestHudBulletSlider._BulletSliderView` 共同父 View，外框和内部图标、名称、数量、列表及弓瓶继承同一位移。持续拖动使用原始位置加归一化偏移，重复更新不会累加；归零恢复原位。View 重建时重新捕获它自己的基线，暂时缺失时保留待复位状态。真实 JP 版本节点来源见 `evidence.md`。

删除整个 `modules/ammo_hud_layout` 目录后重新编译即可移除本功能。Java 使用可选加载，native 使用 `__has_include`；原有六个 HUD、触控输入和布局槽不受影响。已有保存的 `HUD_AMMO` 布局数据可保留，重新加入目录后继续使用。

主机 Lua 自检：

```powershell
& 'D:/Temp/Codex/mhrise-bow-charge-branch-only-20261204-153102/host-tests/lua.exe' `
  'D:/GIT/MHRise-Relink/modules/ammo_hud_layout/tests/ammo_layout_test.lua' `
  'D:/GIT/MHRise-Relink/modules/ammo_hud_layout/ammo_layout.lua.h' `
  'D:/GIT/MHRise-Relink/runtime/src/loader/rise_hud_transform.lua.h'
```

自检覆盖共同父级位移、内部嵌套内容、重复更新、持续拖动、归零、同对象位置重置、短暂消失与复位、View 重建及分辨率变化。真实游戏内外层联动仍需同一 APK 真机验收。
