package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;

/** First-run deployment of the bundled driver; never changes an existing driver choice. */
public final class RiseBakedDriverModule extends RiseOptionalModules.Module {
    private static final String DEPLOYED = "module_baked_driver_deployed_v1";
    private static final String DIRECTORY = "module_baked_driver_directory";
    private static final String ASSET = "turnip_baked.zip";
    private SharedPreferences prefs;
    private Context context;

    @Override public void load(SharedPreferences value) { prefs = value; }

    static boolean autoSelect(boolean firstDeployment, boolean selectionMade, boolean hasLayout,
                              boolean hasChosen, boolean anyDriver) {
        return firstDeployment && !selectionMade && !hasLayout && !hasChosen && !anyDriver;
    }

    /** Called before NativeActivity starts its loader, including a direct activity launch. */
    public static void prepareLaunch(Context value) {
        Context context = value.getApplicationContext();
        SharedPreferences prefs = context.getSharedPreferences("controles", Context.MODE_PRIVATE);
        if (prefs.getBoolean(DEPLOYED, false)) return;
        boolean select = autoSelect(true, context.getSharedPreferences("gpu_driver", Context.MODE_PRIVATE)
                .getBoolean("selection_made", false), prefs.contains("layout_version"),
                Drivers.chosen(context) != null, !Drivers.list(context).isEmpty());
        RiseBakedDriverModule module = new RiseBakedDriverModule();
        module.load(prefs);
        module.context = context;
        try {
            File driver = module.install();
            if (select) Drivers.choose(context, driver);
        } catch (IOException error) {
            Log.w("RiseBakedDriver", "Prepare bundled driver", error);
        }
    }

    @Override public void attach(Context value) {
        context = value.getApplicationContext();
        if (prefs.getBoolean(DEPLOYED, false)) return;
        try { install(); }
        catch (IOException error) { Log.w("RiseBakedDriver", "Bundled driver deployment", error); }
    }

    private File installed() {
        String saved = prefs.getString(DIRECTORY, "");
        for (Drivers.Driver driver : Drivers.list(context)) if (driver.dir.getName().equals(saved)) return driver.dir;
        return null;
    }

    private File install() throws IOException {
        File existing = installed();
        if (existing != null) return existing;
        File temporary = new File(context.getCacheDir(), "optional_baked_driver.zip");
        Set<String> before = new HashSet<>();
        for (Drivers.Driver driver : Drivers.list(context)) before.add(driver.dir.getName());
        try {
            try (InputStream in = context.getAssets().open(ASSET); FileOutputStream out = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[65536];
                for (int count; (count = in.read(buffer)) != -1;) out.write(buffer, 0, count);
            }
            Drivers.unpack(context, Uri.fromFile(temporary));
            for (Drivers.Driver driver : Drivers.list(context)) if (!before.contains(driver.dir.getName())) {
                prefs.edit().putString(DIRECTORY, driver.dir.getName()).putBoolean(DEPLOYED, true).commit();
                return driver.dir;
            }
            throw new IOException("deployed driver was not found");
        } finally {
            temporary.delete();
        }
    }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page != 2) return;
        menu.action(menu.tr("Use bundled Turnip Gen8 V37", "使用内置 Turnip Gen8 V37"),
                menu.tr("Deployed on first start. Selecting it applies at the next game launch.", "首次启动部署；选择后在下次启动游戏时生效。"), () -> {
                    try {
                        Drivers.choose(context, install());
                        menu.changed();
                        Toast.makeText(menu.context(), menu.tr("Bundled driver selected; restart the game.", "已选择内置驱动，重启游戏生效。"), Toast.LENGTH_LONG).show();
                    } catch (IOException error) {
                        Toast.makeText(menu.context(), "Turnip: " + error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
    }
}
