package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import java.io.File;

final class RiseShaderPreparationModule {
    static void beforeLaunch(Activity activity, File data, DumpScanner.Result game, boolean chinese, Runnable launch) {
        Ini ini = new Ini(data);
        if (ini.on("no_shader_warmup") || ini.on("no_spirv_cache") || game == null || game.romfs == null
                || !new File(game.romfs, "re_chunk_000.pak").isFile()) {
            launch.run();
            return;
        }
        File installed = new File(data, ShaderPack.NAME);
        if (installed.isFile()) {
            // A compute-only pack may be a manual import. Never overwrite it without asking.
            new Thread(() -> {
                ShaderPack.Info info = ShaderPack.read(installed);
                activity.runOnUiThread(() -> {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    if (info != null && info.shaders == info.warm && !ini.on("warmup_fast")
                            && RiseOptionalModules.shaderPackVariantSupport() != null) {
                        android.content.SharedPreferences prefs = activity.getSharedPreferences("shader_preparation", 0);
                        String stamp = installed.getAbsolutePath() + ":" + installed.length() + ":" + installed.lastModified();
                        if (!stamp.equals(prefs.getString("offered", ""))) {
                            new android.app.AlertDialog.Builder(activity)
                                    .setTitle(chinese ? "升级着色器包？" : "Upgrade shader pack?")
                                    .setMessage(chinese ? "现有包只有大型计算着色器。重新生成将替换现有包，加入图形阶段和其他变体。"
                                            : "This pack only has large compute shaders. Rebuilding replaces it with all stages and variants.")
                                    .setNegativeButton(chinese ? "保留现有包" : "Keep pack", (d, w) -> {
                                        prefs.edit().putString("offered", stamp).apply();
                                        launch.run();
                                    }).setPositiveButton(chinese ? "重新生成" : "Rebuild", (d, w) ->
                                            ShaderPackBuildDialog.build(activity, data, game, chinese, launch))
                                    .setOnCancelListener(d -> launch.run()).show();
                            return;
                        }
                    }
                    launch.run();
                });
            }, "CheckShaderPack").start();
            return;
        }
        ShaderPackBuildDialog.build(activity, data, game, chinese, launch);
    }
}
