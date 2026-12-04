package io.github.iamwilmar.mhriseport;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;

/** Sixteen physical bindings, independent from the eight on-screen combination buttons. */
public final class RiseControllerBindingsModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_controller_bindings";
    private final RiseControllerBindingsData data = new RiseControllerBindingsData();
    private SharedPreferences prefs;

    @Override public void load(SharedPreferences value) {
        prefs = value;
        try { read(new JSONArray(prefs.getString(KEY, "[]"))); }
        catch (JSONException ignored) { data.clear(); }
    }

    private JSONArray json() throws JSONException {
        JSONArray slots = new JSONArray();
        for (int i = 0; i < RiseControllerBindingsData.SLOTS; i++)
            slots.put(new JSONObject().put("output", data.output[i]).put("pad", data.pad[i]).put("key", data.key[i]));
        return slots;
    }

    private static RiseControllerBindingsData parse(JSONArray slots) throws JSONException {
        if (slots.length() > RiseControllerBindingsData.SLOTS) throw new JSONException("controller binding count");
        RiseControllerBindingsData incoming = new RiseControllerBindingsData();
        for (int i = 0; i < slots.length(); i++) {
            JSONObject slot = slots.getJSONObject(i);
            for (String key : new String[]{"output", "pad", "key"}) {
                Object raw = slot.opt(key);
                if (raw == null) continue;
                if (!(raw instanceof Number)) throw new JSONException("controller binding number: " + key);
                double number = ((Number) raw).doubleValue();
                long max = key.equals("output") ? RiseControllerBindingsData.OUTPUT_MASK : 65535;
                if (!Double.isFinite(number) || number != Math.rint(number) || number < 0 || number > max)
                    throw new JSONException("controller binding integer: " + key);
            }
            long output = slot.optLong("output", 0), pad = slot.optLong("pad", 0);
            int key = slot.optInt("key", 0);
            if (!RiseControllerBindingsData.valid(output, pad, key)) throw new JSONException("controller binding mask");
            incoming.output[i] = output;
            incoming.setPad(i, pad);
            incoming.setKey(i, key);
        }
        return incoming;
    }

    private void read(JSONArray slots) throws JSONException {
        RiseControllerBindingsData incoming = parse(slots);
        System.arraycopy(incoming.output, 0, data.output, 0, data.output.length);
        System.arraycopy(incoming.pad, 0, data.pad, 0, data.pad.length);
        System.arraycopy(incoming.key, 0, data.key, 0, data.key.length);
    }

    private void save() {
        if (prefs == null) return;
        try { prefs.edit().putString(KEY, json().toString()).apply(); }
        catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    @Override public long[] padCombos() { return data.padPairs(); }
    @Override public long[] keyCombos() { return data.keyPairs(); }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page == 7) menu.action(menu.tr("Independent controller bindings (16)", "独立实体手柄绑定（16 条）"),
                menu.tr("Separate from the eight touch combination buttons.", "与 8 个触屏组合键槽独立保存。"), () -> list(menu));
    }

    private void list(RiseOptionalModules.Menu menu) {
        String[] labels = new String[RiseControllerBindingsData.SLOTS];
        for (int i = 0; i < labels.length; i++) {
            String trigger = data.pad[i] == 0 ? "" : Controls.names(data.pad[i]);
            if (data.key[i] != 0) trigger += (trigger.isEmpty() ? "" : " / ") + Controls.keyName(data.key[i]);
            labels[i] = (i + 1) + ". " + (data.output[i] == 0 ? menu.tr("Empty", "空")
                    : (trigger.isEmpty() ? menu.tr("Choose trigger", "待设置触发键") : trigger) + " → " + Controls.names(data.output[i]));
        }
        new AlertDialog.Builder(menu.context()).setTitle(menu.tr("Independent controller bindings", "独立实体手柄绑定"))
                .setItems(labels, (dialog, which) -> edit(menu, which)).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void edit(RiseOptionalModules.Menu menu, int slot) {
        String[] labels = {menu.tr("Output buttons", "输出组合键"), menu.tr("Controller trigger", "手柄组合触发键"),
                menu.tr("Learn physical key", "识别实体按键"), menu.tr("Clear binding", "清空此绑定")};
        new AlertDialog.Builder(menu.context()).setTitle(menu.tr("Binding ", "绑定 ") + (slot + 1))
                .setItems(labels, (dialog, which) -> {
                    if (which == 0 || which == 1) chooseMask(menu, slot, which == 1);
                    else if (which == 2) learnKey(menu, slot);
                    else {
                        data.output[slot] = data.pad[slot] = 0; data.key[slot] = 0;
                        save(); menu.changed(); list(menu);
                    }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void chooseMask(RiseOptionalModules.Menu menu, int slot, boolean trigger) {
        int length = trigger ? 16 : Controls.BUTTONS.length;
        String[] names = Arrays.copyOf(Controls.NAMES, length);
        boolean[] checked = new boolean[length];
        long initial = trigger ? data.pad[slot] : data.output[slot];
        for (int i = 0; i < length; i++) checked[i] = (initial & Controls.BUTTONS[i]) != 0;
        new AlertDialog.Builder(menu.context()).setTitle(trigger ? menu.tr("Controller trigger", "手柄组合触发键")
                        : menu.tr("Output buttons", "输出组合键"))
                .setMultiChoiceItems(names, checked, (dialog, which, value) -> checked[which] = value)
                .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                    long mask = 0;
                    for (int i = 0; i < length; i++) if (checked[i]) mask |= Controls.BUTTONS[i];
                    if (trigger) data.setPad(slot, mask); else data.output[slot] = mask;
                    save(); menu.changed(); edit(menu, slot);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void learnKey(RiseOptionalModules.Menu menu, int slot) {
        AlertDialog dialog = new AlertDialog.Builder(menu.context()).setTitle(menu.tr("Press a controller key", "请按实体手柄按键"))
                .setMessage(menu.tr("Analog triggers and the D-pad are accepted too.", "也支持模拟扳机和方向键。"))
                .setNeutralButton(menu.tr("Clear key", "清空实体键"), (d, which) -> {
                    data.setKey(slot, 0); save(); menu.changed(); edit(menu, slot);
                }).setNegativeButton(android.R.string.cancel, null).create();
        java.util.function.IntConsumer take = key -> {
            if (key <= 0 || key > 65535) return;
            data.setKey(slot, key); save(); menu.changed(); dialog.dismiss(); edit(menu, slot);
        };
        dialog.setOnKeyListener((d, code, event) -> {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && event.getRepeatCount() == 0) take.accept(code);
            return true;
        });
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().getDecorView().setOnGenericMotionListener((view, event) -> {
            if ((event.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false;
            if (Math.max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE)) > .6f)
                take.accept(KeyEvent.KEYCODE_BUTTON_L2);
            else if (Math.max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS)) > .6f)
                take.accept(KeyEvent.KEYCODE_BUTTON_R2);
            else if (event.getAxisValue(MotionEvent.AXIS_HAT_X) < -.5f) take.accept(KeyEvent.KEYCODE_DPAD_LEFT);
            else if (event.getAxisValue(MotionEvent.AXIS_HAT_X) > .5f) take.accept(KeyEvent.KEYCODE_DPAD_RIGHT);
            else if (event.getAxisValue(MotionEvent.AXIS_HAT_Y) < -.5f) take.accept(KeyEvent.KEYCODE_DPAD_UP);
            else if (event.getAxisValue(MotionEvent.AXIS_HAT_Y) > .5f) take.accept(KeyEvent.KEYCODE_DPAD_DOWN);
            else return false;
            return true;
        });
    }

    @Override public void exportTo(JSONObject out) throws JSONException { out.put(KEY, json()); }
    @Override public void validateImport(JSONObject in, java.util.Map<String, byte[]> files) throws JSONException {
        if (in != null && in.has(KEY)) parse(in.getJSONArray(KEY));
    }
    @Override public void importFrom(JSONObject in) throws JSONException {
        if (in.has(KEY)) { read(in.getJSONArray(KEY)); save(); }
    }
}
