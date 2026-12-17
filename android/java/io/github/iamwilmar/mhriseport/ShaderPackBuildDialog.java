package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

final class ShaderPackBuildDialog {
    private static final int SCANNING = 0, CANCELLED = 1, COMMITTING = 2;
    private static final AtomicBoolean running = new AtomicBoolean();

    static void build(Activity activity, File data, DumpScanner.Result game, boolean chinese, Runnable launch) {
        AtomicBoolean launched = new AtomicBoolean();
        Runnable launchOnce = () -> {
            if (launch != null && launched.compareAndSet(false, true)) launch.run();
        };
        if (!running.compareAndSet(false, true)) {
            try {
                Toast.makeText(activity, chinese ? "着色器包生成尚未结束" : "Shader pack build still running", Toast.LENGTH_SHORT).show();
            } finally {
                launchOnce.run();
            }
            return;
        }
        AtomicInteger state = new AtomicInteger(SCANNING);
        Runnable cancel = () -> state.compareAndSet(SCANNING, CANCELLED);
        AlertDialog dialog = null;
        boolean workerStarted = false;
        try {
            ProgressBar bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            bar.setIndeterminate(true);
            TextView message = new TextView(activity);
            message.setText(chinese ? "正在读取游戏索引…" : "Reading game indexes…");
            message.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
            LinearLayout view = new LinearLayout(activity);
            view.setOrientation(LinearLayout.VERTICAL);
            int inset = (int) (24 * activity.getResources().getDisplayMetrics().density);
            view.setPadding(inset, inset, inset, 0);
            view.addView(message);
            view.addView(bar);
            AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                    .setTitle(chinese ? "准备游戏着色器" : "Preparing game shaders")
                    .setView(view);
            if (launch == null) builder.setNegativeButton(android.R.string.cancel, (d, w) -> cancel.run());
            else builder.setNegativeButton(chinese ? "跳过并启动" : "Skip and start", (d, w) -> cancel.run());
            dialog = builder.create();
            AlertDialog progressDialog = dialog;
            progressDialog.setCancelable(launch == null);
            progressDialog.setOnCancelListener(d -> cancel.run());
            progressDialog.setCanceledOnTouchOutside(false);
            Thread worker = new Thread(() -> {
                String result = null;
                boolean quietSuccess = false;
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND);
                    // In-game settings have only the data directory; read its paths on the worker.
                    DumpScanner.Result source = game != null ? game : DumpScanner.load(data);
                    if (source == null || source.romfs == null)
                        throw new IOException(chinese ? "请重新选择游戏目录" : "Select the game folder again");
                    List<File> folders = new ArrayList<>();
                    folders.add(new File(source.romfs));
                    for (String dlc : source.dlc.values()) folders.add(new File(dlc));
                    File stage = new File(data, ShaderPack.NAME + ".building");
                    int skipped = GameShaderPackBuilder.buildResumable(folders, stage,
                            () -> state.get() == CANCELLED || activity.isFinishing() || activity.isDestroyed(),
                            percent -> activity.runOnUiThread(() -> {
                                if (!progressDialog.isShowing()) return;
                                bar.setIndeterminate(false);
                                bar.setProgress(percent);
                                message.setText((chinese ? "正在扫描：" : "Scanning: ") + percent + "%");
                            }));
                    if (activity.isFinishing() || activity.isDestroyed()) cancel.run();
                    if (state.compareAndSet(SCANNING, COMMITTING)) {
                        activity.runOnUiThread(() -> {
                            if (progressDialog.isShowing()) {
                                android.widget.Button button = progressDialog.getButton(AlertDialog.BUTTON_NEGATIVE);
                                if (button != null) button.setEnabled(false);
                            }
                        });
                        ShaderPack.Info info = ShaderPack.activate(stage, data);
                        quietSuccess = launch != null && skipped == 0;
                        result = chinese ? "着色器包已生成：" + info.shaders + " 个变体（含 " + info.computes + " 个计算着色器）。" : ShaderPack.describe(info) + ".";
                        if (launch == null) result += chinese ? " 下次启动时预热。" : " Warm-up begins next launch.";
                        if (skipped > 0) result += chinese ? " 已跳过不可读条目或 DLC：" + skipped : " Skipped entries or DLC: " + skipped;
                    }
                } catch (IOException | RuntimeException | LinkageError error) {
                    result = (chinese ? "生成失败：" : "Build failed: ") + error.getMessage();
                } finally {
                    final String status = result;
                    final boolean showStatus = !quietSuccess;
                    Runnable finish = () -> {
                        try {
                            boolean active = !activity.isFinishing() && !activity.isDestroyed();
                            if (active && progressDialog.isShowing()) progressDialog.dismiss();
                            boolean cancelled = state.get() == CANCELLED;
                            if (active && !cancelled && showStatus && status != null)
                                Toast.makeText(activity, status, Toast.LENGTH_LONG).show();
                        } finally {
                            running.set(false);
                            launchOnce.run();
                        }
                    };
                    try {
                        if (Looper.myLooper() == activity.getMainLooper()) finish.run();
                        else if (!new Handler(activity.getMainLooper()).post(finish)) {
                            running.set(false);
                            launchOnce.run();
                        }
                    } catch (RuntimeException | LinkageError dispatchFailure) {
                        System.err.println("[shader pack builder] completion: " + dispatchFailure);
                        running.set(false);
                        launchOnce.run();
                    }
                }
            }, "RiseShaderPackBuilder");
            progressDialog.show();
            worker.start();
            workerStarted = true;
        } catch (RuntimeException | LinkageError startFailure) {
            System.err.println("[shader pack builder] start: " + startFailure);
            if (!activity.isFinishing() && !activity.isDestroyed())
                Toast.makeText(activity, (chinese ? "生成失败：" : "Build failed: ")
                        + startFailure.getMessage(), Toast.LENGTH_LONG).show();
        } finally {
            if (!workerStarted) {
                running.set(false);
                try {
                    if (dialog != null && dialog.isShowing()) dialog.dismiss();
                } finally {
                    launchOnce.run();
                }
            }
        }
    }
}
