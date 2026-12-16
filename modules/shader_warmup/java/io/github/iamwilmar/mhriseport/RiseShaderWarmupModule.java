package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.widget.Toast;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Map;

/** Settings surface for the native warm-up status/control sidecars. */
final class RiseShaderWarmupModule extends RiseOptionalModules.Module {
    @Override boolean shaderWarmupAvailable() { return true; }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 4) return;
        Context context = ui.context();
        File folder = context instanceof GameActivity ? SettingsMenu.gameFolder((GameActivity) context) : null;
        ui.header(ui.tr("Shader preloading", "着色器预加载"));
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
        if (runId == null || !runId.matches("[0-9]+-[0-9]+")) return;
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
        return ui.tr("Unknown", "未知");
    }
}
