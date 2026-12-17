package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ProgressBar;

final class ModImportProgressModule {
    static AlertDialog show(Activity activity) {
        boolean zh = SettingsMenu.usesChinese(activity);
        String title = zh ? "正在导入 MOD" : "Importing mod";
        ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(title).setMessage("…")
                .setView(bar).setCancelable(false).show();
        Runnable update = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing() || activity.isDestroyed() || activity.isFinishing()) return;
                int value = ModFiles.percent;
                String step = ModFiles.progress;
                bar.setIndeterminate(value < 0);
                if (value >= 0) bar.setProgress(value);
                dialog.setMessage((step == null ? title : step) + (value < 0 ? "…" : " · " + value + "%"));
                bar.postDelayed(this, 200);
            }
        };
        dialog.setOnDismissListener(d -> bar.removeCallbacks(update));
        bar.post(update);
        return dialog;
    }
}
