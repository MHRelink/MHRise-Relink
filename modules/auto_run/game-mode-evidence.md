# 自动跑 R / ZR 的游戏来源

## 接入规则

`run_mode.lua.h` 直接读取游戏已决定的奔跑肩键，不按“World / Portable”名称推测，也不保存第二份 R / ZR 选择：

1. `snow.player.PlayerManager.findMasterPlayer()` 取得当前玩家。
2. `snow.gui.OptionManager.getDashOperationState()` 须为 `R1=1` 或 `L3andR1=2`。`L3=0` 保留游戏的仅摇杆按下操作，本模块不额外代按 L3。
3. `PlayerBase.get_RefPlayerInput().getCommandButtonDash()` 取得当前物理奔跑肩键。
4. `0x400` 对应物理 R，输出原生状态位 `128`；`0x800` 对应物理 ZR，输出 `256`。可接受同一返回值附带 L3，但须只有一个已验证的肩键。
5. 空对象、调用错误、非整数、额外未知按键、双肩键或没有肩键均返回 `0`；每次采样重新读取，没有模式缓存。

原生桥只在 `CanRun` 时调用本模块。原 `CanRun` 检查来自 `rise_game_state.lua.h` 的玩家存在、`isInput()`、`isWeaponOn()` 和菜单状态，保持收刀与可操作条件。模块通过可选 include 加载；删除整个 `modules/auto_run` 后重新编译会同时移除该 Lua 采样和 Java 功能。

## 真实 JP 16.0.2 静态证据

输入文件为 `D:/Temp/Codex/rise-jp-1602-static/main.elf`，SHA-256：

```text
bb1fca831e6d26a74c4d214d06a89c70a2e5ad5b602eb57c63f1f1bc92818c63
```

这是 JP 16.0.2 `main` 的展开 ELF，游戏 Build ID 为 `d2fd97779381fb9a836c674192d0133adbf4acac`。下列地址仅用于解释和复核此输入；模块运行时通过现有 TDB 按名称调用，不硬编码这些地址或对象偏移。

### 游戏自己选择 R / ZR

TDB71 类型 `snow.player.PlayerInput` 的原生注册描述位于 `0xd556920`，声明方法表位于 `0xcc063b8`，首方法 ID 为 `383411`、数量为 `76`。利用 ELF 的 `R_AARCH64_RELATIVE` 重定位还原方法指针，得到：

| TDB 方法 | JP RVA | 已确认行为 |
| --- | --- | --- |
| `383461 getCommandButtonDash()` | `0x39ace4` | 调用 `isChangeR1ZR()`，false 返回 `0x400`，true 返回 `0x800` |
| `383465 getPadButtonR1()` | `0x39ace4` | 与上一方法共用同一个原生函数 |
| `383466 getPadButtonRB()` | `0x39acc0` | 使用同一个判断，返回值与奔跑肩键相反 |
| `383482 isChangeR1ZR()` | `0x46d862c` | 从当前玩家类型和游戏的 `Controls_ChangeLR` 选项判断是否交换 |

`0x39acec` 调用 `0x46d862c`；`0x39acf0` 检查返回布尔位；`0x39acf4–0x39acfc` 在 `0x400 / 0x800` 中选择。这一函数只返回一个肩键，不包含 L3。

`isChangeR1ZR()` 的普通玩家路径在 `0x46d8684–0x46d86b8` 读取选项数据的 `+0xa4`；值为 `2` 或 `3` 时交换，其余值不交换。`OptionManager.getChangeLRState()`（TDB `197502`，RVA `0x74ecc8`）读取同一字段。游戏还存在玩家类型例外，因此模块直接调用最终 getter，不自行复制这些分支。

`getOperationTypeState()`（TDB `197495`）读取的是另一字段 `+0x8c`，枚举为 `WorldType=0 / PortableType=1 / Null=2`。它不是已验证的 R / ZR 交换来源。`getDashOperationState()`（TDB `197500`，RVA `0x74ec98`）读取 `+0x9c`，其枚举为 `L3=0 / R1=1 / L3andR1=2 / Null=3`；它决定是否允许用肩键奔跑。

### 物理按键映射，依据原始输入转换

映射没有仅依赖 `RT / RB` 名称：

- `nn::hid::GetNpadState(NpadHandheldState*, ...)` 的 GOT 槽为 `0x12726e60`，PLT 为 `0x7df3f70`。
- `0x6fca9cc` 调用该导入；随后把同一状态的 `+8` 原始 `NpadButton` 指针作为 `x3` 传给 `0x6fcceb0` 转换器。FullKey、JoyDual 等状态也调用同一个转换器。
- 转换器 `0x6fccefc` 从 `[x3]` 读取原始按键。`0x6fccf30 / 0x6fccf34` 计算 `(raw << 3) & 0x400`，即 `Npad R = 1 << 7` 转成 `0x400`。
- `0x6fccf44 / 0x6fccf50` 计算 `(raw << 2) & 0x800`，即 `Npad ZR = 1 << 9` 转成 `0x800`。
- 同一 TDB 的 `via.hid.GamePadButton` 枚举进一步交叉确认 `RTrigTop=0x400 / RTrigBottom=0x800`；`snow.Pad.Button` 使用同一数值。本工程 `Controls.R=1<<7 / Controls.ZR=1<<9` 与原始输入位一致。

## 可复核记录与验证范围

D 盘证据目录：`D:/Temp/Codex/mhrise-shared-run-20261204-142107/`。

- `run-mode-evidence.py`：只读解析 ELF、TDB71、原生注册表和重定位并做限定范围反汇编。
- `run-mode-evidence.txt`：游戏 getter 和选项读取的原始字节、地址、反汇编。
- `npad-raw-bit-evidence.txt`：Npad 导入、PLT、调用点和状态参数传递。
- `npad-converter-evidence.txt`：原始 R / ZR 位转换的反汇编。
- `tests/run_mode_test.lua`：动态切换、L3-only、组合掩码、错误和缺失对象测试；测试只要求原生运行时已有的 Lua 基础库。

本轮为真实二进制静态核验与 Lua 主机测试，未运行游戏或声称真机效果已验收。US 等其他已支持版本继续使用相同 TDB 名称解析；读取缺失或签名不匹配时返回 `0`，不会根据 JP RVA 套地址。
