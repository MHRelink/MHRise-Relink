package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** A diagnostic export of Android touch preferences, separate from the complete layout ZIP. */
public final class RiseControlsExportModule extends RiseOptionalModules.Module {
    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page != 5) return;
        menu.action(menu.tr("Export touch preferences XML", "导出触控偏好 XML（诊断）"),
                menu.tr("Touch preferences only; the layout ZIP also includes pictures.", "仅导出触控偏好；完整图片请使用布局 ZIP。"), () -> {
            Context context = menu.context();
            try {
                menu.controls().saveNow();
                File folder = context instanceof GameActivity
                        ? SettingsMenu.gameFolder((GameActivity) context) : null;
                if (folder == null) throw new IOException("game data folder is unavailable");
                File source = new File(context.getApplicationInfo().dataDir, "shared_prefs/controles.xml");
                if (!source.isFile()) throw new IOException("touch preferences have not been written");
                String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.ROOT).format(new Date());
                File target = new File(folder, "controles_export_" + stamp + ".xml");
                Files.copy(source.toPath(), target.toPath());
                Toast.makeText(context, "XML: " + target.getAbsolutePath(), Toast.LENGTH_LONG).show();
            } catch (IOException error) {
                Toast.makeText(context, "XML export: " + error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }
}
