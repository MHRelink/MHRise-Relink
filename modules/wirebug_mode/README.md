# 四键翔虫快捷模块

本目录统一管理 `WIREBUG_A / WIREBUG_X / WIREBUG_B / WIREBUG_XA` 四个触屏快捷按钮及翔虫图标。三个动态组合为肩键+A、肩键+X、肩键+X+A，图标下的组合键文字与实际输出使用同一次状态选择。B 受身保留原来的固定 ZL+B 含义。

- 近战或收刀：读取游戏最终的左肩键，为 `L+A / L+X / L+X+A` 或 `ZL+A / ZL+X / ZL+X+A`。
- 两弩和弓拔刀、World 操作：读取游戏最终的右肩键，为 `R+A / R+X / R+X+A` 或 `ZR+A / ZR+X / ZR+X+A`。
- 两弩和弓拔刀、Portable 操作：仍读取游戏最终左肩键。最终 getter 包含游戏中的肩键交换与输入类型判定，不复制自动奔跑或弓蓄力模块的选择。
- 每次采样读取当前本地玩家、武器、收拔刀和实际输入对象；按住时改变模式也会释放旧肩键并使用新肩键。未知、冲突或过期状态不猜测按键；菜单、道具袋和加载时不合成三个动态翔虫组合。
- 只按动态快捷按钮的控件身份转换，不扫描其他组合中的 ZL。原生实体输入、普通肩键、手动配置的轮盘组合、保存的绑定及 B 受身保持原有含义。

核心通过可选模块的存在性门控四个快捷控件，再以 `controlButtons` 桥接动态按键。已验证的只读 Lua 状态脚本位于 `runtime/src/loader/rise_wirebug_mode.lua.h`，仅由本目录的 `wirebug_mode.h` 标记启用，沿用原状态 JNI，不依赖自动跑、弓蓄力或骑乘模块。默认图标位于本目录的 `assets/wirebug_action.png`，由既有模块资产收集流程打包。

## 删除与验证

删除整个 `modules/wirebug_mode` 目录后重新编译，四个快捷按钮连同编辑入口和默认图标一并移除，原始四键控件也不再输出按键。核心中的共享状态脚本不加载、不采样；普通 A、X、B、肩键及其他功能照常工作，无需编辑调用方、构建源列表或清除用户布局。打包另存新的时间戳文件名，保留旧 APK。

`tests/RiseWirebugModeTest.java` 与 `tests/RiseWirebugControlsTest.java` 核对四键模块归属、四种动态肩键、未知或冲突状态、空桥、模块组合、零输出、非目标透传和非肩键内容保留；`tests/wirebug_mode_test.lua` 直接执行共享生产脚本 `runtime/src/loader/rise_wirebug_mode.lua.h`，覆盖 14 种武器、收拔刀、操作模式与肩键交换矩阵，另验证缺失值、错误类型、SDK 异常、玩家替换和运行中切换。生产触屏聚合、按住状态和标签刷新由同目录的 `tests/touch_routing_test.py` 验证。

JP 16.0.2 的 getter 与命令选择依据见 [游戏证据](game-evidence.md)。主机测试覆盖逻辑与编译；实际游戏内两种操作模式和肩键交换仍需真机验证。
