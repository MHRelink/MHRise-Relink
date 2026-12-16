package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import android.app.AlertDialog;
import java.io.File;
import java.util.function.BiConsumer;

final class RiseShaderPackBuilderModule {
    static void offer(Activity activity, File data, DumpScanner.Result game, boolean chinese,
                      BiConsumer<String, Runnable> add) {
        add.accept(chinese ? "从游戏生成着色器包" : "Build shader pack from game", () -> new AlertDialog.Builder(activity)
                .setTitle(chinese ? "生成着色器包" : "Build shader pack")
                .setMessage(chinese ? "扫描当前版本的 RomFS 与 DLC。中断后可续做；成功后替换着色器包，已编译缓存保留。"
                        : "Scan this game's RomFS and DLC. Interrupted scans can resume; a complete build replaces the pack and keeps the compiled cache.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, w) -> ShaderPackBuildDialog.build(activity, data, game, chinese, null))
                .show());
    }
}
