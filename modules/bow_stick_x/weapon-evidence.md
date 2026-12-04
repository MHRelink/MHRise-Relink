# 弓武器识别依据

## 实际读取链

`PlayerManager → findMasterPlayer() → get_field('_playerWeaponType')`

`bow_state.lua.h` 每次重新取得当前玩家并读取字段；值为 `13` 且 `isWeaponOn()` 严格返回 true 时，继续读取该玩家的操作模式和最终射击键。有效结果为 `Bow = 512` 加上唯一一个蓄力键状态位：`1024 = R`、`2048 = X`、`4096 = ZR`。其余武器、收刀、缺失对象、非布尔状态或模式、未知射击键及调用异常返回 `0`。脚本没有缓存对象、武器或操作模式；左摇杆判断和持续按键输出由本模块的 Java 部分处理。

原生调用方在狩猎 HUD 且没有菜单、道具袋或加载状态时采样。脚本的整个读取过程由 `pcall` 包裹，采样失效即可释放自动按键。关闭模块或删除模块目录后，原生可选 include 和 Java 可选加载均保留无模块回退。

## JP 16.0.2 原始文件

- ELF：`D:/Temp/Codex/rise-jp-1602-static/main.elf`
- SHA-256：`bb1fca831e6d26a74c4d214d06a89c70a2e5ad5b602eb57c63f1f1bc92818c63`
- Build ID：`d2fd97779381fb9a836c674192d0133adbf4acac`
- 类型与签名取自该 ELF 内的 TDB71；方法地址通过原生类型描述、直接方法表和 ELF 重定位交叉解析。

## 武器字段与两个不同的枚举

| 项目 | TDB 依据 | 实际值 |
| --- | --- | --- |
| 玩家武器字段 | `snow.player.PlayerBase`，type `153606`，field `258403`，`_playerWeaponType` | 类型为 `snow.player.PlayerWeaponType` |
| 玩家弓枚举 | `snow.player.PlayerWeaponType`，type `137447`，field `14280`，`Bow` | `13`，初始化字节 `0d 00 00 00` |
| 数据表弓枚举 | `snow.data.weapon.WeaponTypes`，type `204815`，field `5891`，`Bow` | `10`，初始化字节 `0a 00 00 00` |

`PlayerWeaponType` 的 14 种玩家武器是 `0..13`，弓为 `13`；其中 `10` 是狩猎笛。脚本比较字段自身所属的枚举，避免把数据表枚举的 `10` 用到玩家字段上。

字段的 TDB 声明偏移为 `0xe4`。JP 对象继承布局的实际读取位置是 `0x134`；例如真实指令 `0x05443994: ldr w8, [x21, #0x134]` 后紧接 `cmp w8, #0xd`。运行时使用 TDB 字段名解析，不使用这两个固定偏移。

## Getter 和收刀 / 拔刀状态

`PlayerBase` 的 499 个直接方法中没有直接返回 `snow.player.PlayerWeaponType` 的 getter。已验证的间接 getter 链为：

| 完整签名 | TDB method | JP RVA |
| --- | --- | --- |
| `snow.data.WeaponData snow.player.PlayerBase.getWeaponListData()` | `581096` | `0x050d3c4c` |
| `snow.player.PlayerWeaponType snow.data.WeaponData.get_PlWeaponType()` | `484137` | `0x00395060` |
| `snow.player.PlayerWeaponType snow.data.WeaponData.getWeaponType()` | `484213` | `0x00395060` |
| `System.Boolean snow.player.PlayerBase.isWeaponOn()` | `580968` | `0x04fea440` |
| `System.Boolean snow.player.PlayerBase.isInput()` | `580947` | `0x050e17b4` |
| `snow.otomo.OtomoBase snow.player.PlayerBase.getRidingDog()` | `581086` | `0x0075a684` |

`getWeaponListData()` 在缓存缺失时会查询并写入武器数据缓存；当前实现直接读取已存在的玩家字段，避免在逐帧识别时构建该缓存。

收刀 / 拔刀通过 `isWeaponOn()` 读取。真实代码读取当前 `PlayerAction`，检查有效对象并比较动作武器标志是否为 `1`；TDB 中 `PlayerAction.WeaponFlag.WeaponOff = 0`、`WeaponOn = 1`。当前 Lua 先确认弓类型，再严格确认拔刀；只有两者同时满足才采集蓄力键，收刀和未知状态均返回 0。

输入过滤由已有状态桥统一提供：当前本地玩家、可操作状态、狩猎 HUD，排除菜单、道具袋和加载；摇杆回中、收刀、状态失效或玩家切换时释放自动蓄力键。Java 端额外拒绝 `CAN_RUN` 状态，避免采样过渡中残留的弓模式阻断收刀奔跑；不修改自动跑模块或开关。

## 蓄力键的真实操作模式来源

在同一 JP ELF 中，弓的蓄力输入使用 `snow.player.PlayerInput.Command.BowReadyShot = 99`，不是固定 X，也不是奔跑键。对应读取链为：

`当前玩家 → get_RefPlayerInput() → IsActiveOperationTypeChange() → X 或 getZRButton()`

| 方法 | TDB method | JP RVA | 已核实签名 |
| --- | --- | --- | --- |
| `PlayerInput.IsActiveOperationTypeChange()` | `383452` | `0x0039ac30` | 实例、零参数、`System.Boolean` |
| `PlayerInput.getZRButton()` | `383454` | `0x046d4db8` | 实例、零参数、`snow.Pad.Button` |
| `PlayerInput.isCmd(Command)` | `383430` | `0x046c95bc` | 实例、一个枚举参数、`System.Boolean` |

`IsActiveOperationTypeChange()` 先检查当前输入对象的 AI 类型例外；匹配时返回 false，否则比较实际选项 `Controls_OperationType` 是否为 `PortableType = 1`。`WorldType = 0`、`Null = 2` 为该选项同一枚举中的其他成员。探针直接使用游戏的布尔 getter，保留游戏自身的例外分支，不复制这些对象偏移或原始选项逻辑。

`isCmd()` 的分发表中，`BowReadyShot = 99` 进入 `0x046cbd1c`；普通输入路径 `0x046cda88–0x046cda9c` 检查同一个 `Controls_OperationType == 1`，AI 输入例外也与布尔 getter 一致：

- 布尔值为 true：游戏在 `0x046cdaa0` / `0x046d3320` 检查 X，对应 `snow.Pad.Button.RU = 0x10`。
- 布尔值为 false：游戏在 `0x046cf77c–0x046cf7ac` 按当前 `Controls_ChangeLR` 选择物理射击肩键；默认 `0x800 = ZR`，交换 R/ZR 后为 `0x400 = R`。`getZRButton()` 返回同一个最终选择，保留输入类型例外。
- 探针仅接受严格 true / false；肩键仅接受精确 `0x400` 或 `0x800`，不把 L3、双肩键、字符串、未知掩码混入蓄力输出。

物理按键映射由游戏原始 Npad 转换器交叉确认：`0x06fccf0c–0x06fccf10` 将 Npad X 的 bit 2 写入内部 bit 4；`0x06fccf30–0x06fccf34` 将 Npad R 的 bit 7 映射到 `0x400`；`0x06fccf44–0x06fccf50` 将 Npad ZR 的 bit 9 映射到 `0x800`。不能仅根据内部 `RU / RT / RB` 名称猜测物理按钮。

持续蓄力依据：`PlayerFsm2ActionBowChargeUpLevelNeedInput.update()` 在 `0x0294226c` 传入 `99`，`0x02942274` 调用 `isCmd()`，成功后才进入增加蓄力的路径；`PlayerFsm2ConditionBowIsChargingAndInput.evaluate()` 在 `0x06a07d84–0x06a07d94` 同样检查 `isCmd(99)` 且 `ChargeTimer > 0`。上述物理输入读取 `PlPad.mPadOn`（对象 `+0x10`），与 `mPadTrg`（`+0x14`）区分，因此模块需要持续按住当前蓄力键，而不是循环点按。

调用只使用当前 `live_read.cpp` 已有的 managed singleton、实例零参 `call()`、枚举整数返回和布尔返回；无需新增静态调用、SDK 能力或固定地址。模式探针没有依赖 `auto_run` 目录或奔跑开关。

模式静态证据与可复核脚本：

`D:/Temp/Codex/mhrise-bow-charge-mode-20261204/charge-mode-evidence.py`

`D:/Temp/Codex/mhrise-bow-charge-mode-20261204/charge-mode-evidence.txt`

## 本地验证

### Y 收刀过渡（2026-12-04）

`PlayerInput.isCmd(Command.WpEnd = 18)` 的日版入口为 `0x046cd080`。弓类型 `13` 在 `0x046d03f4–0x046d0410` 命中 `0x2018` 特殊武器掩码，绕过通用的 R/ZR 肩键收刀分支；`0x046d39b8–0x046d39c4` 检查 `PlPad.mPadTrg(+0x14)` 的 bit6，即物理 Y 按下沿。本次只暂停 Y 收刀后的自动蓄力，不把射击或瞄准肩键识别成收刀。

`TouchPad.update()` 先收集手动按键再调用 `stickButtons()`；Y 松开时立即更新，而 `isWeaponOn()` 可能仍在收刀动画中返回 true。因此只在 Y 按住时中断会过早重新输出蓄力键。Java 模块现保留等待至确认 `CAN_RUN`、摇杆回中 / 松手或输入失活。HUD 采样短暂失效时的通用 `reset()` 不清除等待；真实 `releaseAll()` 清空摇杆并更新输入，自然清除等待。此修复没有修改游戏地址、Lua 探针或核心桥。

弓另有由操作选项启用的内部 L3 路径，`PlayerInput.isCommandButtonDashOnLsOnly()`（TDB `383463`，RVA `0x046d4480`）返回其有效状态；本次未改变该路径。

- `tests/bow_state_test.lua`：覆盖 `0..55` 的武器值、`13` 与另一枚举的 `10`、严格布尔收拔刀状态、收刀与异常时跳过输入采样、R/X/ZR 模式、非布尔模式、未知及复合肩键、缺失对象、SDK / 方法 / 字段异常，以及运行中切换收拔刀、武器、模式、肩键、玩家和输入对象后即时更新及失效释放。
- 生产脚本只依赖 Lua 基础库的 `pcall` 与已提供的 SDK，不依赖额外 Lua 库。
- 静态核验脚本与原始输出：`D:/Temp/Codex/mhrise-bow-stick-x-20261204-150905/weapon-evidence.py`、`weapon-evidence.txt`。
- 本页记录真实二进制静态核验与本地单测，未将其表述为真机操作验收。
