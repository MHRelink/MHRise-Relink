# JP 16.0.2 翔虫肩键依据

核验日期：2026-12-04。依据为本地日版 `main.elf` 的 TDB 和 ARM64 静态反汇编，未连接设备。实现通过 TDB 名称调用实例 getter，不使用下列 RVA 或对象字段偏移写入游戏。

- ELF SHA256：`bb1fca831e6d26a74c4d214d06a89c70a2e5ad5b602eb57c63f1f1bc92818c63`
- Build ID：`d2fd97779381fb9a836c674192d0133adbf4acac`

## 玩家、武器与操作类型

`snow.player.PlayerBase._playerWeaponType` 是 TDB field `258403`，类型 `snow.player.PlayerWeaponType`（TDB `137447`，Int32）。普通玩家类型范围 `[0,14)`：0 GreatSword、1 SlashAxe、2 LongSword、3 LightBowgun、4 HeavyBowgun、5 Hammer、6 GunLance、7 Lance、8 ShortSword、9 DualBlades、10 Horn、11 ChargeAxe、12 InsectGlaive、13 Bow。14 为 Max / FemaleStart 边界，28 和 42 为 AI 分段边界，探针对普通范围外值返回 0。

不要改用 `snow.data.weapon.WeaponTypes`，其中 Bow=10，与玩家字段的 Bow=13 不同。

| 方法 | TDB method | JP RVA | 返回类型 |
|---|---:|---|---|
| `PlayerBase.get_RefPlayerInput()` | 580741 | `0x001fd6e4` | PlayerInput |
| `PlayerBase.isWeaponOn()` | 580968 | `0x04fea440` | Boolean |
| `PlayerInput.IsActiveOperationTypeChange()` | 383452 | `0x0039ac30` | Boolean |
| `PlayerInput.getPadButtonR1()` | 383465 | `0x0039ace4` | snow.Pad.Button |
| `PlayerInput.getCommandButtonZL()` | 383467 | `0x0039ad08` | snow.Pad.Button |
| `PlayerInput.getPadButtonZL()` | 383468 | `0x0039ad08` | snow.Pad.Button |

以上都是实例零参方法。`isWeaponOn()` 根据 PlayerAction 当前状态返回实际收拔刀 bool。`IsActiveOperationTypeChange()` 的普通玩家路径比较选项 OperationType 与 1：WorldType=0，PortableType=1，Null=2（OptionManager.Controls_OperationType，TDB `124266`）。探针只在远程拔刀时调用此模式 getter。

## 最终肩键

`getPadButtonR1()` 经 `isChangeR1ZR`（`0x046d862c`），`0x0039acf4–0x0039acfc` 返回 `0x400` 或 `0x800`。`getCommandButtonZL()` 经 `isChangeL1ZL`（`0x046d8724`），`0x0039ad18–0x0039ad20` 返回 `0x200` 或 `0x100`。两者读取游戏肩键互换选项及输入类型例外；ChangeLR 1/3 交换左肩，2/3 交换右肩。

`snow.Pad.Button`（TDB `191869`，UInt32）与应用按键、状态编码不同，须显式映射：

| 游戏 getter 掩码 | 物理键 | 应用 Controls 掩码 | 本模块状态位 |
|---|---|---:|---:|
| `0x100` | L | 64 | 8192 |
| `0x200` | ZL | 256 | 16384 |
| `0x400` | R | 128 | 32768 |
| `0x800` | ZR | 512 | 65536 |

左 getter 只接受 L / ZL，右 getter 只接受 R / ZR。未知值或错误统一返回 0，原生桥与 Java 再验证唯一模式位。

## 命令分支交叉核对

`PlayerInput.isCmd(Command)` 为 TDB `383430` / RVA `0x046c95bc`，以下仅静态读取，不在探针中调用。分发表入口为 `0x046c9614 + uint16(0x0b773a96 + command*2)*4`。

| 命令 | ID | 命令入口 |
|---|---:|---|
| WireUp / WireFront | 33 / 34 | `0x046cb32c` / `0x046cc580` |
| WireUpGunner / WireFrontGunner | 38 / 39 | `0x046c9b5c` / `0x046cb0d8` |
| BowWireUpReadyBow / BowWireFrontReadyBow | 107 / 108 | `0x046ca74c` / `0x046ccf50` |
| WireUpReadyHeavy / WireFrontReadyHeavy | 120 / 121 | `0x046cb460` / `0x046cca18` |

通用命令 33 / 34 分别检查 X / A，汇入 `0x046cf550` 的左肩路径：`0x046cf55c–0x046cf580` 依 ChangeLR 选择 ZL / L，不分 World / Portable。远程拔刀命令的 Portable 分支同样用左肩；World 最终在 `0x046ceef8–0x046cef28`、`0x046d02f0–0x046d0320` 读取 ChangeLR，选 `0x400` / `0x800` 后测试 `PlPad.mPadOn`。

`isWireAtkButtonWeaponOn()`（`0x046d80f4`）使用武器掩码 `0x2018`，对应 3 / 4 / 13。结合这些远程专用命令与通用命令，采样选择如下：近战或收刀使用左 getter；远程拔刀、Portable 使用左 getter；远程拔刀、World 使用右 getter。此结论是命令族与 getter 的静态交叉验证，尚未真机遍历武器动作 FSM。

## SDK 与模块边界

`runtime/src/loader/live_read.cpp` 的实例 `obj:call(name)` 已按实际类型、名称和参数数查 TDB，经 `managed_call` 与 VM Invoke 执行零参 getter；没有方法名白名单。返回枚举会沿 `value__` 解箱为底层 UInt32 / Lua integer，Boolean 解箱为 Lua bool，异常由生产脚本的 `pcall` 转成 0。

以上生产探针位于共享的 `runtime/src/loader/rise_wirebug_mode.lua.h`，从原模块脚本原样迁移。它只读玩家和所选 getter；不调用 `isCmd`、不写按键、不借用自动奔跑或弓蓄力状态，不将 `getZRButton()` 的射击语义当翔虫修饰键。仅 `wirebug_mode/wirebug_mode.h` 标记存在时，原生 loader 加载探针；删除该模块后停止采样。

本目录的 Java 模块统一管理 `WIREBUG_A / WIREBUG_X / WIREBUG_B / WIREBUG_XA` 四个快捷控件，只对 A、X、X+A 三个组合变换修饰肩键。B 受身保留原固定组合，普通肩键和手动轮盘组合不在模式转换范围。删除本模块会隐藏全部四个快捷控件并停止其按键输出，其他输入功能保留。
