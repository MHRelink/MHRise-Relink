# 怪物任务图标映射

读取每个启用的 REFramework 根目录中的 `data/quest_icon_mappings.json`。数组项格式：

```json
[{"EnemyType":356,"Frame":356,"ReferenceFrame":33}]
```

`EnemyType` 对应新怪物类型，`Frame` 是新图标帧，`ReferenceFrame` 是任务列表绘制时借用的原版怪物帧。模块分别挂接 `getBossEnemyIconFrame` 与返回 `System.Single` 的 `getEnemyIconFrameForQuestOrder`，保持与 mhrise-recomp 1.0.139 的行为一致。

私有 REFramework 目录优先于启用 MOD；重复的 `EnemyType` 或 `Frame` 保留先遇到的映射。拒绝相对路径逃逸、符号链接文件、非数组 JSON、非 int32 字段以及超限文件。单文件上限为 1 MiB，累计读取上限为 8 MiB，映射上限为 65,536 项。坏行和重复项会跳过并记录有限条警告。

从“自定义任务”导入文件、压缩包或目录时，`QuestPacks` 把 `quest_icon_mappings.json` 原样存到 `<data>/quests/<包名>/data/`。支持只含映射的包。一次导入若含多份同名映射，会提示分包导入。原生模块在 REFramework 根目录之后按包名顺序读取启用的任务包，跳过 `#` 禁用包和 `.` 临时目录。开关或删除整个包会同时影响图标映射，单条任务的 `.off` 不影响共享图标。

Lua 钩子通过共享的 `optional_gameplay_lua` 注册。若任一钩子注册失败，该次模块注册的钩子和事件会一并回滚。删除本目录并重新构建后，加载器不再读取映射，也不会注册这两个钩子。

本模块不实现 `sdk.create_userdata`。

映射格式和游戏钩子参考 mhrise-recomp v1.0.139 的 [quest_loader.cpp](https://github.com/klark231/mhrise-recomp/blob/v1.0.139/runtime/src/loader/quest_loader.cpp)（GPL-3.0-or-later），兼容 Fexty 的 [RiseQuestLoader](https://github.com/Fexty12573/RiseQuestLoader)。
