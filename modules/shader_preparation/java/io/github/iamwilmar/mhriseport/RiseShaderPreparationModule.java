package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import java.io.File;

final class RiseShaderPreparationModule {
    static void beforeLaunch(Activity activity, File data, DumpScanner.Result game, boolean chinese, Runnable launch) {
        File installed = new File(data, ShaderPack.NAME);
        if (ShaderPack.read(installed) != null || game == null || game.romfs == null
                || !new File(game.romfs, "re_chunk_000.pak").isFile()) {
            launch.run();
            return;
        }
        ShaderPackBuildDialog.build(activity, data, game, chinese, launch);
    }
}
