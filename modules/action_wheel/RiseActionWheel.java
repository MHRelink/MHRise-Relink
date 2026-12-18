package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import io.github.iamwilmar.mhriseport.Controls.Ctl;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** The saved action bar owns the mappings. Only a new pointer can select a branch. */
final class RiseActionWheel extends RiseOptionalModules.ActionWheel {
    private static final Ctl[] MAIN = {Ctl.A, Ctl.X, Ctl.ZR};
    private static final Ctl[] CONTROLS = Ctl.values();
    private static final long IDLE_MS = 4000;
    private static final String ICONS = "module_wheel_icons";
    private final RiseActionWheelIcon[] icons = new RiseActionWheelIcon[MAIN.length * Controls.WHEEL_BUTTONS];
    private boolean importingIcons;
    private int expanded = -1, open = -1;
    private TouchPad pad;
    private int pointers;
    private long deadline;
    private final Runnable hide = this::reset;

    @Override void attach(Context context) {
        File root = context.getFilesDir();
        for (int i = 0; i < icons.length; i++)
            icons[i] = new RiseActionWheelIcon(root, MAIN[i / Controls.WHEEL_BUTTONS], i % Controls.WHEEL_BUTTONS);
    }

    private RiseActionWheelIcon icon(int wheel, int direction) {
        return icons[wheel * Controls.WHEEL_BUTTONS + direction];
    }

    private TouchPad.Picture picture(int direction, Ctl combo) {
        TouchPad.Picture image = icon(open, direction).picture();
        return image != null ? image : pad.picture(combo);
    }

    private static boolean enabled(Controls cfg, int wheel) {
        return cfg.wheelEnabled[wheel] && cfg.shown[MAIN[wheel].ordinal()];
    }

    @Override boolean assigned(Controls cfg, int index) {
        for (int w = 0; w < MAIN.length; w++) {
            if (!enabled(cfg, w)) continue;
            for (int slot : cfg.wheelCombo[w]) if (slot == index + 1) return true;
        }
        return false;
    }

    private boolean visible() {
        return open >= 0 && (pointers != 0 || SystemClock.uptimeMillis() < deadline)
                && enabled(pad.cfg, open) && pad.cfg.touchOn && pad.cfg.optional().controlsVisible();
    }

    // Drawing and DOWN hit-testing share the same live geometry, including near screen edges.
    private float bx, by, br;
    private Ctl branch(int direction) {
        int slot = pad.cfg.wheelCombo[open][direction];
        if (slot < 1 || slot > Controls.COMBOS || pad.cfg.combo[slot - 1] == 0) return null;
        Ctl main = MAIN[open];
        float x = pad.cx(main), y = pad.cy(main), r = pad.radius(main);
        br = r * .65f;
        float distance = r * 1.7f;
        float dx = direction == 1 ? distance : direction == 3 ? -distance : 0;
        float dy = direction == 2 ? distance : direction == 0 ? -distance : 0;
        float width = pad.getWidth(), height = pad.getHeight();
        // Fold a clipped branch along the edge rather than covering the main key's center.
        if (dx != 0 && (dx > 0 ? width - x : x) < 2 * br) dy = y < height / 2 ? 2 * distance : -2 * distance;
        if (dx == 0 && (dy > 0 ? height - y : y) < 2 * br) dx = x < width / 2 ? 2 * distance : -2 * distance;
        bx = Math.max(br, Math.min(width - br, x + dx));
        by = Math.max(br, Math.min(height - br, y + dy));
        return CONTROLS[Ctl.COMBO1.ordinal() + slot - 1];
    }

    @Override Ctl down(TouchPad view, int id, Ctl ordinary, float x, float y) {
        int next = -1;
        for (int w = 0; w < MAIN.length; w++)
            if (ordinary == MAIN[w] && enabled(view.cfg, w)) next = w;
        Ctl result = ordinary;
        if (visible() && view == pad && ordinary != Ctl.MENU && ordinary != Ctl.MOD) {
            // Keep main key centers reachable even if a branch was clamped against an edge.
            float best = next < 0 ? 1f : Math.min(1f,
                    (float) Math.hypot(x - pad.cx(ordinary), y - pad.cy(ordinary)) / pad.radius(ordinary));
            for (int d = 0; d < Controls.WHEEL_BUTTONS; d++) {
                Ctl combo = branch(d);
                if (combo == null) continue;
                Boolean inside = pad.insidePicture(picture(d, combo), bx, by, br, x, y);
                if (Boolean.FALSE.equals(inside)) continue;
                float score = (float) Math.hypot(x - bx, y - by) / br;
                if (inside != null) score = Math.min(score, .99f); // The picture can extend outside the circle.
                if (score < best) {
                    best = score;
                    result = combo;
                    next = open;
                }
            }
        }
        if (next < 0) return null;
        if (pad != null) pad.removeCallbacks(hide);
        if (next != open) pointers = 0;
        pad = view;
        open = next;
        pointers |= 1 << id;
        if (result.combo()) pad.releasePrimary(MAIN[open]);
        pad.redrawOverlay();
        return result;
    }

    @Override void up(int id) {
        if ((pointers & (1 << id)) == 0) return;
        pointers &= ~(1 << id);
        if (pointers == 0) {
            deadline = SystemClock.uptimeMillis() + IDLE_MS;
            pad.postDelayed(hide, IDLE_MS);
        }
        pad.redrawOverlay();
    }

    @Override void reset() {
        if (pad == null) return;
        pad.removeCallbacks(hide);
        pad.redrawOverlay();
        pad = null;
        pointers = 0;
        open = -1;
    }

    @Override void draw(Canvas canvas, int alpha) {
        if (!visible()) return;
        for (int d = 0; d < Controls.WHEEL_BUTTONS; d++) {
            Ctl combo = branch(d);
            if (combo != null) pad.drawBranch(canvas, combo, alpha, bx, by, br, picture(d, combo));
        }
    }

    @Override void settings(RiseOptionalModules.Menu ui, int page) {
        if (page != 5 && page != 6) return;
        Controls cfg = ui.controls();
        ui.header(ui.tr("Action wheels", "动作轮盘"));
        ui.note(ui.tr("Tap a main key to open its wheel, then tap a branch. Drag to turn the camera, not to select. The wheel hides 4 seconds after the last release. Assigned combos have no separate buttons.",
                "点一下主键展开轮盘，再直接点按分支使用组合键。按住滑动只转动视角，不切换按键。最后一次松手 4 秒后自动收起，已分配的组合键不再单独显示。"));
        String[] directions = {ui.tr("Up", "上"), ui.tr("Right", "右"), ui.tr("Down", "下"), ui.tr("Left", "左")};
        String[] options = new String[Controls.COMBOS + 1];
        options[0] = ui.tr("None", "无");
        for (int k = 0; k < Controls.COMBOS; k++) {
            String name = cfg.label[Ctl.COMBO1.ordinal() + k];
            options[k + 1] = (name == null ? ui.tr("Combo ", "组合键 ") + (k + 1) : name) + " · "
                    + (cfg.combo[k] == 0 ? ui.tr("Empty", "未配置") : Controls.names(cfg.combo[k]));
        }
        for (int i = 0; i < MAIN.length; i++) {
            final int w = i;
            String title = MAIN[w] + ui.tr(" wheel", " 轮盘");
            ui.action(title + " · " + (cfg.wheelEnabled[w] ? ui.tr("On", "开") : ui.tr("Off", "关"))
                            + (expanded == w ? "  ▴" : "  ▾"),
                    ui.tr("Tap to configure the four branches.", "点击设置主键和四个分支。"),
                    () -> { expanded = expanded == w ? -1 : w; ui.rebuild(); });
            if (expanded != w) continue;
            ui.toggle(ui.tr("Enable wheel", "启用轮盘"),
                    ui.tr("Move the main key in Edit layout. Hidden main keys and empty slots show no branches.",
                            "在「编辑布局」中移动主键，分支会跟随。主键隐藏或组合键为空时，不显示对应分支。"),
                    () -> cfg.wheelEnabled[w] ? 1 : 0, value -> { cfg.wheelEnabled[w] = value != 0; ui.rebuild(); });
            for (int j = 0; j < Controls.WHEEL_BUTTONS; j++) {
                final int d = j;
                String branch = MAIN[w] + " · " + directions[d];
                ui.choice(branch, ui.tr("Tap to choose a combo.", "点按选择组合键。"), options,
                        () -> cfg.wheelCombo[w][d], value -> cfg.wheelCombo[w][d] = value);
                icon(w, d).settings(ui, branch);
            }
        }
    }

    @Override void exportTo(JSONObject json) throws JSONException { json.put(ICONS, 1); }

    @Override Map<String, byte[]> exportFiles() throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        for (RiseActionWheelIcon icon : icons) icon.exportTo(files);
        return files;
    }

    @Override void validateImport(JSONObject json, Map<String, byte[]> files) throws JSONException, IOException {
        if (json == null || !json.has(ICONS)) return;
        Object version = json.get(ICONS);
        if (!(version instanceof Number) || ((Number) version).doubleValue() != 1) throw new JSONException("wheel picture version");
        // LayoutFiles has already checked dimensions and decoded every optional image.
        for (RiseActionWheelIcon icon : icons) icon.checkPng(files.get(icon.entry));
    }

    @Override void importFrom(JSONObject extensions, JSONObject root) {
        importingIcons = extensions != null && extensions.has(ICONS);
    }

    @Override void importFiles(Map<String, byte[]> files) throws IOException {
        if (!importingIcons) return;
        importingIcons = false;
        Bitmap[] images = new Bitmap[icons.length];
        try {
            for (int i = 0; i < icons.length; i++) images[i] = icons[i].decode(files.get(icons[i].entry));
            for (int i = 0; i < icons.length; i++) icons[i].replace(images[i]);
        } finally {
            for (Bitmap image : images) if (image != null) image.recycle();
        }
    }

    @Override void close() {
        reset();
        for (RiseActionWheelIcon icon : icons) icon.invalidate();
    }
}
