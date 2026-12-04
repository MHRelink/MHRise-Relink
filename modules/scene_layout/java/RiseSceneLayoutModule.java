package io.github.iamwilmar.mhriseport;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/** Two independent layout snapshots driven by the existing native state bridge, without file polling. */
public final class RiseSceneLayoutModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_scene_layout";
    private static final String[] SCENES = {"village", "quest"};
    private final JSONObject[] snapshots = new JSONObject[2];
    private SharedPreferences prefs;
    private File directory;
    private Controls controls;
    private boolean enabled = true, importing, started;
    private int active = -1;

    @Override public void load(SharedPreferences value) {
        prefs = value;
        try { read(new JSONObject(prefs.getString(KEY, "{}"))); }
        catch (JSONException error) { Log.w("RiseSceneLayout", "Stored scene layout", error); }
    }

    @Override public void attach(Context context) { directory = new File(context.getFilesDir(), "scene_layout_images"); }

    private void read(JSONObject json) throws JSONException {
        JSONObject village = json.optJSONObject("village"), quest = json.optJSONObject("quest");
        if (village != null) village.getJSONObject("controls");
        if (quest != null) quest.getJSONObject("controls");
        enabled = json.optBoolean("enabled", true);
        active = json.optInt("active", -1);
        if (active < -1 || active > 1) active = -1;
        snapshots[0] = village;
        snapshots[1] = quest;
        started = false;
    }

    private JSONObject json() throws JSONException {
        JSONObject json = new JSONObject().put("enabled", enabled).put("active", active);
        for (int scene = 0; scene < 2; scene++) if (snapshots[scene] != null) json.put(SCENES[scene], snapshots[scene]);
        return json;
    }

    private void save() {
        if (prefs == null) return;
        try { prefs.edit().putString(KEY, json().toString()).apply(); }
        catch (JSONException error) { Log.w("RiseSceneLayout", "Save scene layout", error); }
    }

    private File images(int scene) { return new File(directory, SCENES[scene]); }
    private File image(int scene, Controls.Ctl control) { return new File(images(scene), control.name() + ".png"); }

    private void initializeImages(int scene) throws IOException {
        File folder = images(scene), ready = new File(folder, ".ready");
        if (ready.isFile()) return;
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("create scene image folder");
        for (Controls.Ctl control : Controls.Ctl.values()) {
            File source = new File(controls.imagesDir(), control.name() + ".png"), target = image(scene, control);
            if (source.isFile() && !target.isFile()) Files.copy(source.toPath(), target.toPath());
        }
        if (!ready.createNewFile() && !ready.isFile()) throw new IOException("initialize scene images");
    }

    // The base directory keeps the active scene's images, so deleting this module still leaves a complete layout.
    private void mirrorActiveImages() throws IOException {
        if (controls == null || active < 0) return;
        File base = controls.imagesDir();
        if (!base.isDirectory() && !base.mkdirs()) throw new IOException("create touch image folder");
        for (Controls.Ctl control : Controls.Ctl.values()) {
            File source = image(active, control), target = new File(base, control.name() + ".png");
            if (source.isFile()) Files.copy(source.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            else Files.deleteIfExists(target.toPath());
        }
    }

    @Override public File controlImage(Controls.Ctl control) {
        return enabled && directory != null && active >= 0 ? image(active, control) : null;
    }

    private void captureActive() {
        if (controls == null || active < 0 || !enabled) return;
        try { snapshots[active] = snapshot(controls); }
        catch (JSONException error) { Log.w("RiseSceneLayout", "Capture scene layout", error); }
    }

    @Override public boolean onGameState(Controls value, int state) {
        controls = value;
        if (!enabled) return false;
        int next = RiseSceneLayoutState.scene(state, -1);
        if (next < 0) return false;
        try {
            boolean firstSample = !started;
            // The core preferences contain the latest edits for the last saved scene, even after a process restart.
            if (!started && active >= 0) initializeImages(active);
            if (snapshots[0] == null && snapshots[1] == null) {
                snapshots[0] = snapshot(value); snapshots[1] = snapshot(value);
                initializeImages(0); initializeImages(1);
                active = next;
                started = true;
                save(); value.rescanImages();
                return true;
            }
            if (active == next) {
                started = true;
                if (firstSample) { mirrorActiveImages(); value.rescanImages(); }
                return firstSample;
            }
            captureActive();
            initializeImages(next);
            if (snapshots[next] == null) snapshots[next] = snapshot(value);
            apply(value, snapshots[next]);
            active = next;
            started = true;
            mirrorActiveImages();
            value.rescanImages(); value.saveNow(); save();
            return true;
        } catch (IOException | JSONException error) {
            Log.w("RiseSceneLayout", "Switch scene layout", error);
            return false;
        }
    }

    @Override public void foreground(boolean foreground) {
        if (foreground) return;
        captureActive(); save();
        if (enabled) try { mirrorActiveImages(); } catch (IOException error) { Log.w("RiseSceneLayout", "Mirror images", error); }
    }

    @Override public void close() { foreground(false); }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page != 5) return;
        controls = menu.controls();
        menu.toggle(menu.tr("Village / quest layouts", "村庄 / 任务自动切换布局"),
                menu.tr("Each scene keeps its own layout, action bars and button pictures.", "两种场景分别保存布局、动作栏和按钮图片。"),
                () -> enabled ? 1 : 0, setting -> {
                    boolean next = setting != 0;
                    if (enabled && !next) {
                        captureActive();
                        try { mirrorActiveImages(); } catch (IOException error) { Log.w("RiseSceneLayout", "Mirror images", error); }
                    }
                    enabled = next;
                    if (next) { active = -1; started = false; }
                    controls.rescanImages(); save(); menu.changed();
                });
    }

    @Override public void exportTo(JSONObject out) throws JSONException { captureActive(); out.put(KEY, json()); }

    @Override public void importFrom(JSONObject in) throws JSONException {
        importing = in.has(KEY);
        if (importing) { read(in.getJSONObject(KEY)); save(); }
    }

    private static JSONObject object(Object value, String name) throws JSONException {
        if (!(value instanceof JSONObject)) throw new JSONException("scene object: " + name);
        return (JSONObject) value;
    }

    private static JSONArray array(Object value, String name, int length) throws JSONException {
        if (!(value instanceof JSONArray) || ((JSONArray) value).length() != length) throw new JSONException("scene array: " + name);
        return (JSONArray) value;
    }

    private static void number(Object value, String name, double min, double max, boolean integer) throws JSONException {
        if (value == null) return;
        if (!(value instanceof Number)) throw new JSONException("scene number: " + name);
        double number = ((Number) value).doubleValue();
        if (!Double.isFinite(number) || number < min || number > max || integer && number != Math.rint(number))
            throw new JSONException("scene number range: " + name);
    }

    private static void bool(Object value, String name) throws JSONException {
        if (value != null && !(value instanceof Boolean)) throw new JSONException("scene boolean: " + name);
    }

    private static void validateSnapshot(JSONObject snapshot) throws JSONException {
        JSONObject buttons = object(snapshot.opt("controls"), "controls");
        Object rawBars = snapshot.opt("bars");
        if (!(rawBars instanceof JSONArray)) throw new JSONException("scene array: bars");
        JSONArray bars = (JSONArray) rawBars;
        if (bars.length() != 14 && bars.length() != Controls.ACTION_BARS) throw new JSONException("scene array: bars");
        number(snapshot.opt("activeBar"), "activeBar", 0, bars.length() - 1, true);
        for (Controls.Ctl control : Controls.Ctl.values()) {
            Object raw = buttons.opt(control.name());
            if (raw == null) continue;
            JSONObject item = object(raw, control.name());
            number(item.opt("x"), "x", 0, 1, false);
            number(item.opt("y"), "y", 0, 1, false);
            number(item.opt("scale"), "scale", .5, 2.5, false);
            number(item.opt("shape"), "shape", 0, Controls.SHAPES.length - 1, true);
            number(item.opt("icon"), "icon", 0, Controls.ICONS.length - 1, true);
            number(item.opt("alpha"), "alpha", 10, 100, true);
            number(item.opt("color"), "color", 0, Controls.COLORS.length - 1, true);
            number(item.opt("outline"), "outline", 0, 300, true);
            bool(item.opt("shown"), "shown"); bool(item.opt("hold"), "hold"); bool(item.opt("fit"), "fit");
            Object label = item.opt("label");
            if (label != null && (!(label instanceof String) || ((String) label).length() > 256)) throw new JSONException("scene label");
            if (control.combo()) {
                number(item.opt("buttons"), "buttons", 0, 0xFFFFFFL, true);
                number(item.opt("pad"), "pad", 0, 0xFFFFL, true);
                number(item.opt("key"), "key", 0, 65535, true);
            }
        }
        for (int i = 0; i < bars.length(); i++) {
            JSONObject bar = object(bars.opt(i), "bar");
            Object layout = bar.opt("layout");
            if (layout != null && (!(layout instanceof String) || ((String) layout).length() > 65536)) throw new JSONException("scene action-bar layout");
            Object name = bar.opt("name");
            if (bar.has("name") && (!(name instanceof String) || ((String) name).length() > 24)) throw new JSONException("scene action-bar name");
            JSONArray masks = array(bar.opt("buttons"), "buttons", Controls.COMBOS);
            for (int j = 0; j < Controls.COMBOS; j++) {
                Object mask = masks.opt(j);
                if (mask == null) throw new JSONException("scene action-bar button");
                number(mask, "bar buttons", 0, 0xFFFFFFL, true);
            }
        }
        JSONArray wheels = array(snapshot.opt("wheels"), "wheels", Controls.WHEELS);
        for (int i = 0; i < Controls.WHEELS; i++) {
            JSONObject wheel = object(wheels.opt(i), "wheel");
            bool(wheel.opt("enabled"), "wheel enabled");
            JSONArray map = array(wheel.opt("map"), "map", Controls.WHEEL_BUTTONS);
            for (int j = 0; j < Controls.WHEEL_BUTTONS; j++) {
                Object slot = map.opt(j);
                if (slot == null) throw new JSONException("scene wheel branch");
                number(slot, "wheel map", 0, Controls.COMBOS, true);
            }
        }
    }

    private static void validateImage(String name, byte[] bytes) throws IOException {
        byte[] signature = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
        if (bytes.length < signature.length || bytes.length > (4 << 20)) throw new IOException("invalid scene picture size: " + name);
        for (int i = 0; i < signature.length; i++) if (bytes[i] != signature[i]) throw new IOException("invalid scene PNG: " + name);
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, probe);
        if (probe.outWidth <= 0 || probe.outWidth > 256 || probe.outHeight <= 0 || probe.outHeight > 256)
            throw new IOException("invalid scene picture dimensions: " + name);
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bitmap == null) throw new IOException("invalid scene picture data: " + name);
        bitmap.recycle();
    }

    @Override public void validateImport(JSONObject in, Map<String, byte[]> files) throws JSONException, IOException {
        if (in == null || !in.has(KEY)) return;
        JSONObject config = in.getJSONObject(KEY);
        bool(config.opt("enabled"), "enabled");
        number(config.opt("active"), "active", -1, 1, true);
        for (String name : SCENES) if (config.opt(name) != null) validateSnapshot(object(config.opt(name), name));
        for (int scene = 0; scene < 2; scene++) for (Controls.Ctl control : Controls.Ctl.values()) {
            byte[] bytes = files.get("scene_layout/" + SCENES[scene] + "/" + control.name() + ".png");
            if (bytes != null) validateImage(control.name(), bytes);
        }
    }

    @Override public Map<String, byte[]> exportFiles() throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        if (directory == null) return files;
        for (int scene = 0; scene < 2; scene++) for (Controls.Ctl control : Controls.Ctl.values()) {
            File image = image(scene, control);
            if (image.isFile()) files.put("scene_layout/" + SCENES[scene] + "/" + control.name() + ".png", Files.readAllBytes(image.toPath()));
        }
        return files;
    }

    @Override public void importFiles(Map<String, byte[]> files) throws IOException {
        if (!importing) return;
        importing = false;
        // Validate every known image before replacing any of the stored scene pictures.
        for (int scene = 0; scene < 2; scene++) for (Controls.Ctl control : Controls.Ctl.values()) {
            byte[] bytes = files.get("scene_layout/" + SCENES[scene] + "/" + control.name() + ".png");
            if (bytes == null) continue;
            validateImage(control.name(), bytes);
        }
        for (int scene = 0; scene < 2; scene++) {
            File folder = images(scene);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("create scene image folder");
            for (Controls.Ctl control : Controls.Ctl.values()) {
                byte[] bytes = files.get("scene_layout/" + SCENES[scene] + "/" + control.name() + ".png");
                File target = image(scene, control);
                if (bytes == null) Files.deleteIfExists(target.toPath());
                else Files.write(target.toPath(), bytes);
            }
            File marker = new File(folder, ".ready");
            if (!marker.isFile() && !marker.createNewFile()) throw new IOException("initialize scene images");
        }
        if (controls != null) { mirrorActiveImages(); controls.rescanImages(); }
    }

    private static JSONObject snapshot(Controls cfg) throws JSONException {
        JSONObject out = new JSONObject(), buttons = new JSONObject();
        for (Controls.Ctl control : Controls.Ctl.values()) {
            int k = control.ordinal();
            JSONObject item = new JSONObject().put("x", cfg.place[k][0]).put("y", cfg.place[k][1]).put("scale", cfg.place[k][2])
                    .put("shown", cfg.shown[k]).put("shape", cfg.shape[k]).put("icon", cfg.icon[k]).put("hold", cfg.hold[k])
                    .put("alpha", cfg.alpha[k]).put("color", cfg.color[k]).put("outline", cfg.outline[k]).put("fit", cfg.fit[k]);
            if (cfg.label[k] != null) item.put("label", cfg.label[k]);
            if (control.combo()) {
                int slot = control.comboIndex();
                item.put("buttons", cfg.combo[slot]).put("pad", cfg.comboPad[slot]).put("key", cfg.comboKey[slot]);
            }
            buttons.put(control.name(), item);
        }
        out.put("controls", buttons).put("activeBar", cfg.activeActionBar);
        JSONArray bars = new JSONArray(), wheels = new JSONArray();
        for (int i = 0; i < Controls.ACTION_BARS; i++) {
            JSONObject bar = new JSONObject();
            if (cfg.actionBarLayout[i] != null) bar.put("layout", cfg.actionBarLayout[i]);
            if (cfg.actionBarName[i] != null) bar.put("name", cfg.actionBarName[i]);
            JSONArray combo = new JSONArray();
            for (long mask : cfg.actionBarCombo[i]) combo.put(mask);
            bars.put(bar.put("buttons", combo));
        }
        for (int i = 0; i < Controls.WHEELS; i++) {
            JSONArray map = new JSONArray();
            for (int slot : cfg.wheelCombo[i]) map.put(slot);
            wheels.put(new JSONObject().put("enabled", cfg.wheelEnabled[i]).put("map", map));
        }
        return out.put("bars", bars).put("wheels", wheels);
    }

    private static int clamp(int value, int min, int max) { return Math.max(min, Math.min(max, value)); }
    private static float number(double value, float fallback, double min, double max) {
        return (float) Math.max(min, Math.min(max, Double.isFinite(value) ? value : fallback));
    }

    private static void apply(Controls cfg, JSONObject in) throws JSONException {
        JSONObject buttons = in.getJSONObject("controls");
        for (Controls.Ctl control : Controls.Ctl.values()) {
            JSONObject item = buttons.optJSONObject(control.name());
            if (item == null) {
                if (control == Controls.Ctl.WIREBUG_XA) cfg.resetControl(control);
                continue;
            }
            int k = control.ordinal();
            cfg.place[k][0] = number(item.optDouble("x", Controls.HOME[k][0]), Controls.HOME[k][0], .02, .98);
            cfg.place[k][1] = number(item.optDouble("y", Controls.HOME[k][1]), Controls.HOME[k][1], .03, .97);
            cfg.place[k][2] = number(item.optDouble("scale", 1), 1, .5, 2.5);
            cfg.shown[k] = item.optBoolean("shown", true);
            cfg.shape[k] = clamp(item.optInt("shape", 0), 0, Controls.SHAPES.length - 1);
            cfg.icon[k] = clamp(item.optInt("icon", 0), 0, Controls.ICONS.length - 1);
            cfg.hold[k] = item.optBoolean("hold", false);
            cfg.alpha[k] = clamp(item.optInt("alpha", 100), 10, 100);
            cfg.color[k] = clamp(item.optInt("color", 0), 0, Controls.COLORS.length - 1);
            cfg.outline[k] = clamp(item.optInt("outline", 100), 0, 300);
            cfg.fit[k] = item.optBoolean("fit", false);
            String label = item.optString("label", null);
            cfg.label[k] = label == null ? null : label.substring(0, Math.min(48, label.length()));
            if (control.combo()) {
                int slot = control.comboIndex();
                cfg.combo[slot] = item.optLong("buttons", 0) & 0xFFFFFFL;
                cfg.comboPad[slot] = item.optLong("pad", 0) & 0xFFFFL;
                cfg.comboKey[slot] = clamp(item.optInt("key", 0), 0, 65535);
            }
        }
        cfg.activeActionBar = clamp(in.optInt("activeBar", 0), 0, Controls.ACTION_BARS - 1);
        JSONArray bars = in.optJSONArray("bars"), wheels = in.optJSONArray("wheels");
        for (int i = 0; i < Controls.ACTION_BARS; i++) {
            JSONObject bar = bars == null ? null : bars.optJSONObject(i);
            cfg.actionBarLayout[i] = bar == null ? null : bar.optString("layout", null);
            cfg.actionBarName[i] = bar == null ? null : Controls.cleanActionBarName(bar.optString("name", null));
            JSONArray masks = bar == null ? null : bar.optJSONArray("buttons");
            for (int j = 0; j < Controls.COMBOS; j++) cfg.actionBarCombo[i][j] = masks == null ? 0 : masks.optLong(j, 0) & 0xFFFFFFL;
        }
        for (int i = 0; i < Controls.WHEELS; i++) {
            JSONObject wheel = wheels == null ? null : wheels.optJSONObject(i);
            cfg.wheelEnabled[i] = wheel != null && wheel.optBoolean("enabled", false);
            JSONArray map = wheel == null ? null : wheel.optJSONArray("map");
            for (int j = 0; j < Controls.WHEEL_BUTTONS; j++) cfg.wheelCombo[i][j] = clamp(map == null ? j + 1 : map.optInt(j, 0), 0, Controls.COMBOS);
        }
        if (cfg.activeActionBar >= Controls.actionBarCount()) cfg.restoreActionBar();
    }
}
