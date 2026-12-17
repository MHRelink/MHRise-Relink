package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.app.AlertDialog;
import android.os.Process;
import android.os.SystemClock;
import android.widget.ProgressBar;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** Settings surface for the native warm-up status/control sidecars. */
final class RiseShaderWarmupModule extends RiseOptionalModules.Module {
    private Thread monitor;
    private AlertDialog dialog;
    private ProgressBar bar;
    private volatile boolean closed;

    private static boolean current(Map<String, String> status) {
        return ShaderWarmupProtocol.current(status, Process.myPid(), Process.getStartUptimeMillis(), SystemClock.uptimeMillis());
    }

    @Override String[] flags() { return new String[] {"warmup_fast", "warmup_all", "warmup_background"}; }

    @Override void attach(Context context) {
        if (!(context instanceof GameActivity)) return;
        GameActivity activity = (GameActivity) context;
        File folder = SettingsMenu.gameFolder(activity);
        if (folder == null) return;
        Ini ini = new Ini(folder);
        if (ini.on("no_shader_warmup") || ini.on("no_spirv_cache") || ini.on("warmup_background")) return;
        File file = new File(folder, "shader_warmup.status");
        boolean zh = SettingsMenu.usesChinese(activity);
        monitor = new Thread(() -> {
            long deadline = SystemClock.uptimeMillis() + 180000, finished = -1;
            Map<String, String> previous = null;
            while (!closed && SystemClock.uptimeMillis() < deadline) {
                try {
                    Thread.sleep(350);
                    Map<String, String> status = ShaderWarmupProtocol.readStatus(file);
                    if (!current(status)) continue;
                    if (!"1".equals(status.get("holding"))) break;
                    status.remove("elapsed_ms");
                    if (status.equals(previous)) continue;
                    previous = status;
                    long count = number(status.get("done")) + number(status.get("failed"));
                    if (count > finished) {
                        finished = count;
                        deadline = SystemClock.uptimeMillis() + 180000;
                    }
                    activity.runOnUiThread(() -> update(activity, folder, zh, status));
                } catch (InterruptedException stop) { return; }
                catch (IOException | SecurityException ignored) { /* a subsequent atomic status update can recover */ }
            }
            activity.runOnUiThread(this::close);
        }, "ShaderProgress");
        monitor.start();
    }

    private void update(GameActivity activity, File folder, boolean zh, Map<String, String> status) {
        if (closed || activity.isFinishing() || activity.isDestroyed()) return;
        if (dialog == null) {
            bar = new ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
            dialog = new AlertDialog.Builder(activity)
                    .setTitle(zh ? "正在预热着色器" : "Preparing shaders").setView(bar)
                    .setMessage("…").setCancelable(false)
                    .setNegativeButton(zh ? "进入游戏，后台继续" : "Play and continue in background", null).show();
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v ->
                    send(activity, folder, status.get("run_id"), "background", zh ? "转到后台预热" : "Continuing in background"));
        }
        int total = (int) Math.min(Integer.MAX_VALUE, number(status.get("total")));
        long failed = number(status.get("failed"));
        int finished = (int) Math.min(total, number(status.get("done")) + failed);
        bar.setIndeterminate(total == 0);
        if (total > 0) { bar.setMax(total); bar.setProgress(finished); }
        String message = total == 0 ? (zh ? "读取着色器包和缓存…" : "Reading shader pack and cache…") : finished + " / " + total;
        if (failed > 0) message += (zh ? " · 失败 " : " · Failed: ") + failed;
        if ("low_memory".equals(status.get("reason"))) message += zh ? " · 等待可用内存" : " · Waiting for memory";
        dialog.setMessage(message);
    }

    @Override void close() {
        closed = true;
        if (monitor != null) monitor.interrupt();
        if (dialog != null) dialog.dismiss();
        monitor = null;
        dialog = null;
        bar = null;
    }

    @Override boolean shaderWarmupAvailable() { return true; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        Context context = ui.context();
        File folder = context instanceof GameActivity ? SettingsMenu.gameFolder((GameActivity) context) : null;
        ui.header(ui.tr("Shader preloading", "着色器预加载"));
        ui.choice(ui.tr("Preparation mode", "着色器准备模式"),
                ui.tr("Full warms every shader stage. Fast prepares large compute and previously used graphics shaders. "
                                + "Background starts immediately; Off disables pack preparation.",
                        "完整模式预热所有着色器阶段；快速模式处理大型计算着色器和运行时记录的图形着色器；后台模式立即开始，关闭则停用预热。"),
                new String[] {ui.tr("Full", "完整"), ui.tr("Fast", "快速"),
                        ui.tr("Background", "后台"), ui.tr("Off", "关闭")},
                () -> mode(ui), value -> {
                    ui.ini().setOn("warmup_all", false);
                    ui.ini().setOn("warmup_fast", value == 1);
                    ui.ini().setOn("warmup_background", value == 2);
                    ui.ini().setOn("no_shader_warmup", value == 3);
                    ui.changed();
                });
        if (folder == null) {
            ui.note(ui.tr("Choose the game data folder to view shader warm-up status.", "选择游戏数据目录后可查看着色器预热状态。"));
            return;
        }
        Map<String, String> status;
        try {
            status = ShaderWarmupProtocol.readStatus(new File(folder, "shader_warmup.status"));
        } catch (IOException error) {
            status = null;
        }
        if (status == null) {
            ui.note(ui.tr("No warm-up status yet. It appears after the game starts.", "暂无预热状态；启动游戏后会显示。"));
            return;
        }
        String state = status.get("state");
        long done = number(status.get("done")), total = number(status.get("total"));
        String detail = label(ui, state) + (total > 0 ? " — " + Math.min(done, total) + "/" + total : "");
        if (number(status.get("failed")) > 0)
            detail += ui.tr("; failed ", "；失败 ") + number(status.get("failed"));
        ui.note(detail);
        if ("spirv_cache_not_persisted".equals(status.get("reason")))
            ui.note(ui.tr("Couldn't save the shader cache. Check free space and folder permissions, then restart.",
                    "着色器缓存未写入。请检查可用空间和目录写入权限，重启后可继续预热。"));
        if ("resume_write_failed".equals(status.get("reason")))
            ui.note(ui.tr("Couldn't save warm-up progress. Check free space and folder permissions, then restart.",
                    "无法保存预热进度。请检查可用空间和目录写入权限后重启。"));
        String runId = status.get("run_id");
        if (!current(status)) return;
        String command = "running".equals(state) || "waiting".equals(state) || "starting".equals(state)
                ? "pause" : "paused".equals(state) ? "continue" : null;
        if (command != null) {
            final String next = command;
            String title = "pause".equals(next) ? ui.tr("Pause warm-up", "暂停预热") : ui.tr("Resume warm-up", "继续预热");
            ui.action(title, ui.tr("Controls only background shader preloading; gameplay keeps running.", "仅控制后台着色器预加载，不影响游戏运行。"),
                    () -> send(context, folder, runId, next, title));
        }
        if ("running".equals(state) || "waiting".equals(state) || "paused".equals(state) || "starting".equals(state)) {
            String title = ui.tr("Skip warm-up this run", "本次跳过预热");
            ui.action(title, ui.tr("Stops this run only. Successfully compiled shaders remain resumable next time.", "仅停止本次预热；已成功编译的着色器会保留续做记录。"),
                    () -> send(context, folder, runId, "skip", title));
        }
    }

    private static int mode(RiseOptionalModules.Menu ui) {
        if (ui.ini().on("no_shader_warmup")) return 3;
        if (ui.ini().on("warmup_fast")) return 1;
        if (ui.ini().on("warmup_background")) return 2;
        return 0;
    }

    private static void send(Context context, File folder, String runId, String command, String success) {
        File target = new File(folder, "shader_warmup.control");
        File temp = new File(folder, "shader_warmup.control.tmp");
        try {
            Files.write(temp.toPath(), ShaderWarmupProtocol.control(runId, command).getBytes(StandardCharsets.UTF_8));
            try {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException unsupported) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            Toast.makeText(context, success, Toast.LENGTH_SHORT).show();
        } catch (IOException | RuntimeException error) {
            temp.delete();
            Toast.makeText(context, error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static long number(String value) {
        try { return Math.max(0, Long.parseLong(value)); } catch (RuntimeException ignored) { return 0; }
    }

    private static String label(RiseOptionalModules.Menu ui, String state) {
        if ("starting".equals(state) || "waiting".equals(state)) return ui.tr("Waiting", "等待中");
        if ("running".equals(state)) return ui.tr("Running", "运行中");
        if ("paused".equals(state)) return ui.tr("Paused", "已暂停");
        if ("skipped".equals(state)) return ui.tr("Skipped", "已跳过");
        if ("complete".equals(state)) return ui.tr("Complete", "已完成");
        if ("failed".equals(state)) return ui.tr("Failed", "失败");
        if ("partial".equals(state)) return ui.tr("Partial (some shaders skipped)", "部分完成（跳过了一些着色器）");
        return ui.tr("Unknown", "未知");
    }
}
