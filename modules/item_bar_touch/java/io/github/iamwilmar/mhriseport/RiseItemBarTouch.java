package io.github.iamwilmar.mhriseport;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;
import android.view.View;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;

/** Owns item-bar hit testing, swipe selection and tap-to-use input. */
public final class RiseItemBarTouch extends RiseOptionalModules.Module {
    private static final String TAG = "RiseItemBarTouch";
    private static final String MODE = "item_bar_touch_mode";
    private static final String TAP_USE = "item_bar_touch_tap_use";
    private static final int HOLD_L = 0, DPAD = 1, MAX_PENDING_STEPS = 3;
    private static final long MAX_BOUNDS_AGE_MS = 1800, OPEN_DELAY_MS = 300,
            SELECTION_HOLD_MS = 75, RELEASE_GAP_MS = 45;
    private static final String SCRIPT = "dsh_item_bar_bounds.lua";
    private final ItemBarTouchGesture gesture = new ItemBarTouchGesture();
    private final ArrayDeque<Long> pending = new ArrayDeque<>(MAX_PENDING_STEPS);
    private final RiseButtonPulse useItem = new RiseButtonPulse();
    private int mode = HOLD_L;
    private SharedPreferences prefs;
    private boolean tapUse = true, dpad, swiping, sending;
    private long mask, readyAt, nextStepAt;
    private TouchPad pad;
    private File gameFolder;
    private long folderCheckedAt = -1000;
    private String lastProbeStatus;
    private final Runnable finish = this::finishSelection;
    private final Runnable select = this::sendSelection;

    @Override void load(SharedPreferences prefs) {
        this.prefs = prefs;
        if (prefs == null) return;
        int selected = prefs.getInt(MODE, HOLD_L);
        mode = selected == DPAD ? DPAD : HOLD_L;
        tapUse = prefs.getBoolean(TAP_USE, true);
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 5) return;
        ui.choice(ui.tr("Item bar swipe mode", "道具栏滑动方式"),
                ui.tr("Match this to the in-game item bar control setting.", "选择与游戏内道具栏操作设置一致的方式。"),
                new String[] {ui.tr("Hold L", "按住 L"), ui.tr("D-pad left / right", "十字键左右")},
                () -> mode,
                selected -> {
                    mode = selected == DPAD ? DPAD : HOLD_L;
                    if (prefs != null) prefs.edit().putInt(MODE, mode).apply();
                });
        ui.toggle(ui.tr("Tap item bar to use current item", "点按道具栏使用当前道具"),
                ui.tr("Tap the visible item bar to send Y. Horizontal swipes still change the selected item.",
                        "点按当前显示的道具栏发送 Y 使用当前道具；水平滑动仍用于切换道具。"),
                () -> tapUse ? 1 : 0,
                value -> {
                    tapUse = value != 0;
                    if (prefs != null) prefs.edit().putBoolean(TAP_USE, tapUse).apply();
                });
    }

    /** Called before the native game runtime starts, so its autorun probe is present at startup. */
    public static void prepareLaunch(Context value) {
        Context context = value.getApplicationContext();
        File autorun = new File(context.getFilesDir(), "reframework/autorun");
        File script = new File(autorun, SCRIPT);
        File staging = new File(autorun, SCRIPT + ".tmp");
        try (InputStream input = context.getAssets().open(SCRIPT)) {
            Files.createDirectories(autorun.toPath());
            Files.copy(input, staging.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.move(staging.toPath(), script.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(new File(context.getFilesDir(), "item_touch_bounds.txt").toPath());
        } catch (IOException | RuntimeException error) {
            Log.w(TAG, "Could not install item-bar bounds probe", error);
        }
    }

    @Override boolean itemBarTouchDown(int id, float x, float y, float rawX, float rawY, int gameState,
                      boolean enabled, TouchPad owner, long now) {
        if (!enabled || gesture.active() || (gameState & (RiseGameState.HUNT_HUD | RiseGameState.MENU
                | RiseGameState.ITEM_POUCH)) != RiseGameState.HUNT_HUD || !hitsBar(owner, rawX, rawY)) return false;
        float density = owner.getResources().getDisplayMetrics().density;
        float threshold = Math.max(18 * density, owner.getHeight() * 0.028f);
        if (!gesture.down(id, x, y, threshold)) return false;
        pad = owner;
        swiping = sending = false;
        pending.clear();
        return true;
    }

    @Override void itemBarTouchMove(int id, float x, float y, long now) {
        if (!gesture.owns(id)) return;
        int steps = gesture.move(id, x, y);
        if (steps == 0) return;
        if (!swiping) {
            swiping = true;
            dpad = mode == DPAD;
            readyAt = now + (dpad ? 0 : OPEN_DELAY_MS);
            if (!dpad) setButtons(Controls.L);
        }
        long button = dpad ? (steps < 0 ? Controls.LEFT : Controls.RIGHT)
                : (steps < 0 ? Controls.Y : Controls.A);
        if (!pending.isEmpty() && pending.peekLast() != button) pending.clear();
        int accepted = Math.min(Math.abs(steps), MAX_PENDING_STEPS - pending.size());
        for (int i = 0; i < accepted; i++) pending.addLast(button);
        scheduleSelection();
    }

    @Override void itemBarTouchUp(int id, float x, float y, long now, boolean cancelled) {
        if (cancelled) { reset(); return; }
        if (!gesture.owns(id)) return;
        itemBarTouchMove(id, x, y, now);
        boolean tap = gesture.up(id, x, y);
        if (sending) pending.clear();
        else while (pending.size() > 1) pending.removeLast();
        if (!sending && pending.isEmpty()) setButtons(0);
        if (tap && tapUse) {
            useItem.add(Controls.Y, now);
            refresh();
        }
    }

    @Override long itemBarTouchButtons(long now) { return mask | useItem.buttons(now); }
    @Override boolean itemBarTouchActive() { return gesture.active() || sending || mask != 0 || !pending.isEmpty() || useItem.active(); }

    @Override void reset() {
        gesture.cancel();
        if (pad != null) { pad.removeCallbacks(select); pad.removeCallbacks(finish); }
        pending.clear();
        useItem.cancel();
        swiping = sending = false;
        readyAt = nextStepAt = 0;
        if (mask != 0) { mask = 0; refresh(); }
    }

    private void sendSelection() {
        if (pending.isEmpty()) return;
        long button = pending.removeFirst();
        sending = true;
        setButtons(dpad ? button : Controls.L | button);
        pad.postDelayed(finish, SELECTION_HOLD_MS);
    }

    private void finishSelection() {
        sending = false;
        nextStepAt = android.os.SystemClock.uptimeMillis() + RELEASE_GAP_MS;
        setButtons(!dpad && (gesture.active() || !pending.isEmpty()) ? Controls.L : 0);
        scheduleSelection();
    }

    private void scheduleSelection() {
        if (pad == null || pending.isEmpty() || sending) return;
        long ready = Math.max(readyAt, nextStepAt);
        pad.removeCallbacks(select);
        pad.postDelayed(select, Math.max(0, ready - android.os.SystemClock.uptimeMillis()));
    }

    private void setButtons(long buttons) {
        mask = buttons;
        refresh();
    }

    private void refresh() { if (pad != null) pad.refreshItemBarTouchInput(); }

    private boolean hitsBar(TouchPad owner, float rawX, float rawY) {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - folderCheckedAt >= 1000) {
            folderCheckedAt = now;
            gameFolder = owner.getContext() instanceof GameActivity
                    ? SettingsMenu.gameFolder((GameActivity) owner.getContext()) : null;
        }
        if (gameFolder == null || !(owner.getContext() instanceof Activity)) return false;
        File file = new File(owner.getContext().getFilesDir(), "item_touch_bounds.txt");
        try {
            long age = System.currentTimeMillis() - file.lastModified();
            if (!file.isFile() || age < -1000 || age > MAX_BOUNDS_AGE_MS || file.length() > 1024) {
                probeStatus("HUD bounds missing or stale");
                return false;
            }
            String[] values = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim().split("\\s+");
            if (values.length != 7 || !"v1".equals(values[0])) {
                probeStatus("HUD probe has no visible item bar");
                return false;
            }
            float[] bounds = new float[6];
            for (int i = 0; i < bounds.length; i++) {
                bounds[i] = Float.parseFloat(values[i + 1]);
                if (!Float.isFinite(bounds[i])) return false;
            }
            if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1] || bounds[4] <= 0 || bounds[5] <= 0) return false;
            Activity activity = (Activity) owner.getContext();
            View decor = activity.getWindow().getDecorView();
            int width = decor.getWidth(), height = decor.getHeight();
            if (width <= 0 || height <= 0) return false;
            int[] origin = new int[2];
            decor.getLocationOnScreen(origin);
            float aspect = 16f / 9f;
            Ini ini = new Ini(gameFolder);
            if (ini.on("aspect_4_3")) aspect = 4f / 3f;
            else if (ini.on("aspect_16_10")) aspect = 16f / 10f;
            else if (ini.on("aspect_21_9")) aspect = 21f / 9f;
            else if (ini.on("aspect_stretch")) aspect = (float) width / height;
            float pictureW = Math.min(width, height * aspect), pictureH = pictureW / aspect;
            float left = origin[0] + (width - pictureW) * 0.5f;
            float top = origin[1] + (height - pictureH) * 0.5f;
            boolean hit = hitBounds(bounds, rawX, rawY, left, top, pictureW, pictureH,
                    8 * owner.getResources().getDisplayMetrics().density);
            if (hit) Log.i(TAG, "Item bar touch captured");
            probeStatus("HUD bounds available");
            return hit;
        } catch (IOException | RuntimeException error) {
            probeStatus("HUD bounds read failed: " + error.getClass().getSimpleName());
            return false;
        }
    }

    static boolean hitBounds(float[] bounds, float x, float y, float left, float top,
                             float pictureW, float pictureH, float padding) {
        if (bounds == null || bounds.length < 6 || !Float.isFinite(x) || !Float.isFinite(y)
                || !Float.isFinite(left) || !Float.isFinite(top) || !Float.isFinite(pictureW)
                || !Float.isFinite(pictureH) || !Float.isFinite(padding) || pictureW <= 0
                || pictureH <= 0 || padding < 0) return false;
        for (int i = 0; i < 6; i++) if (!Float.isFinite(bounds[i])) return false;
        if (bounds[2] <= bounds[0] || bounds[3] <= bounds[1] || bounds[4] <= 0 || bounds[5] <= 0) return false;
        float right = left + pictureW, bottom = top + pictureH;
        if (x < left || x > right || y < top || y > bottom) return false;
        return x >= left + bounds[0] / bounds[4] * pictureW - padding
                && x <= left + bounds[2] / bounds[4] * pictureW + padding
                && y >= top + bounds[1] / bounds[5] * pictureH - padding
                && y <= top + bounds[3] / bounds[5] * pictureH + padding;
    }

    private void probeStatus(String status) {
        if (status.equals(lastProbeStatus)) return;
        lastProbeStatus = status;
        Log.i(TAG, status);
    }
}