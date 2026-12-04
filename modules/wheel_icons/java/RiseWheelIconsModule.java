package io.github.iamwilmar.mhriseport;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.widget.Toast;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;

/** Twelve cached branch pictures, separate from both main-button pictures and combination slots. */
public final class RiseWheelIconsModule extends RiseOptionalModules.Module {
    private static final String KEY = "module_wheel_icons";
    private static final Controls.Ctl[] OWNERS = {Controls.Ctl.A, Controls.Ctl.X, Controls.Ctl.ZR};
    private final Bitmap[][] cache = new Bitmap[3][4];
    private final boolean[][] loaded = new boolean[3][4];
    private final Bitmap[] defaults = new Bitmap[4];
    private File directory;
    private boolean importing;

    @Override public void attach(Context context) {
        directory = new File(context.getFilesDir(), "wheel_icons");
        String[] directions = {"up", "right", "down", "left"};
        for (int branch = 0; branch < directions.length; branch++)
            try (java.io.InputStream in = context.getAssets().open("wheel_branch_" + directions[branch] + ".png")) {
                defaults[branch] = BitmapFactory.decodeStream(in);
            } catch (IOException ignored) { defaults[branch] = null; }
    }

    private static int owner(Controls.Ctl control) {
        for (int i = 0; i < OWNERS.length; i++) if (OWNERS[i] == control) return i;
        return -1;
    }

    // Keep the third slot's storage key so existing pictures and layout ZIPs follow the ZR wheel.
    private static String filename(int wheel, int branch) { return (wheel == 2 ? "ZL" : OWNERS[wheel].name()) + "_" + branch + ".png"; }
    private File file(int wheel, int branch) { return new File(directory, filename(wheel, branch)); }

    @Override public Bitmap branchIcon(Controls.Ctl control, int branch) {
        int wheel = owner(control);
        if (wheel < 0 || branch < 0 || branch >= 4 || directory == null) return null;
        if (!loaded[wheel][branch]) {
            loaded[wheel][branch] = true;
            File image = file(wheel, branch);
            if (image.isFile()) {
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(image.getPath(), options);
                if (options.outWidth > 0 && options.outWidth <= 256 && options.outHeight > 0 && options.outHeight <= 256)
                    cache[wheel][branch] = BitmapFactory.decodeFile(image.getPath());
            }
        }
        return cache[wheel][branch] != null ? cache[wheel][branch] : defaults[branch];
    }

    private void invalidate(int wheel, int branch) {
        Bitmap bitmap = cache[wheel][branch];
        if (bitmap != null) bitmap.recycle();
        cache[wheel][branch] = null;
        loaded[wheel][branch] = false;
    }

    private void write(int wheel, int branch, Bitmap bitmap) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("create wheel image folder");
        File target = file(wheel, branch), temporary = new File(target.getPath() + ".new");
        int longest = Math.max(bitmap.getWidth(), bitmap.getHeight());
        Bitmap scaled = longest <= 256 ? bitmap : Bitmap.createScaledBitmap(bitmap,
                Math.max(1, bitmap.getWidth() * 256 / longest), Math.max(1, bitmap.getHeight() * 256 / longest), true);
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                if (!scaled.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("encode wheel image");
            }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            invalidate(wheel, branch);
        } finally {
            temporary.delete();
            if (scaled != bitmap) scaled.recycle();
        }
    }

    @Override public void settings(RiseOptionalModules.Menu menu, int page) {
        if (page != 5) return;
        menu.action(menu.tr("Wheel branch pictures", "轮盘分支独立图片"),
                menu.tr("Custom pictures for A, X and ZR's four directions.", "分别设置 A、X、ZR 轮盘的四个方向图片。"), () -> {
                    String[] names = {"A", "X", "ZR"};
                    new AlertDialog.Builder(menu.context()).setTitle(menu.tr("Wheel owner", "选择轮盘主键"))
                            .setItems(names, (dialog, wheel) -> chooseBranch(menu, wheel))
                            .setNegativeButton(android.R.string.cancel, null).show();
                });
    }

    private void chooseBranch(RiseOptionalModules.Menu menu, int wheel) {
        String[] directions = {menu.tr("Up", "上"), menu.tr("Right", "右"), menu.tr("Down", "下"), menu.tr("Left", "左")};
        new AlertDialog.Builder(menu.context()).setTitle(OWNERS[wheel].name())
                .setItems(directions, (dialog, branch) -> {
                    String[] actions = {menu.tr("Choose picture", "选择图片"), menu.tr("Restore default icon", "恢复默认图标")};
                    new AlertDialog.Builder(menu.context()).setTitle(OWNERS[wheel].name() + " · " + directions[branch])
                            .setItems(actions, (d, which) -> {
                                if (which == 0) menu.pickImage(bitmap -> {
                                    try { write(wheel, branch, bitmap); menu.changed(); }
                                    catch (IOException error) { Toast.makeText(menu.context(), error.getMessage(), Toast.LENGTH_LONG).show(); }
                                });
                                else {
                                    file(wheel, branch).delete(); invalidate(wheel, branch); menu.changed();
                                }
                            }).setNegativeButton(android.R.string.cancel, null).show();
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    @Override public void exportTo(JSONObject json) throws JSONException { json.put(KEY, 1); }
    @Override public void importFrom(JSONObject json) { importing = json.has(KEY); }

    private static Bitmap checkedImage(String name, byte[] bytes) throws IOException {
        byte[] signature = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
        if (bytes.length < signature.length || bytes.length > (4 << 20)) throw new IOException("invalid wheel picture size: " + name);
        for (int i = 0; i < signature.length; i++) if (bytes[i] != signature[i]) throw new IOException("invalid wheel PNG: " + name);
        BitmapFactory.Options probe = new BitmapFactory.Options();
        probe.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, probe);
        if (probe.outWidth <= 0 || probe.outWidth > 256 || probe.outHeight <= 0 || probe.outHeight > 256)
            throw new IOException("invalid wheel branch picture: " + name);
        Bitmap bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.length);
        if (bitmap == null) throw new IOException("invalid wheel picture data: " + name);
        return bitmap;
    }

    @Override public void validateImport(JSONObject json, Map<String, byte[]> files) throws JSONException, IOException {
        if (json == null || !json.has(KEY)) return;
        Object version = json.get(KEY);
        if (!(version instanceof Number) || ((Number) version).doubleValue() != 1) throw new JSONException("wheel picture version");
        for (int wheel = 0; wheel < 3; wheel++) for (int branch = 0; branch < 4; branch++) {
            String name = filename(wheel, branch);
            byte[] bytes = files.get("wheel_icons/" + name);
            if (bytes != null) checkedImage(name, bytes).recycle();
        }
    }

    @Override public Map<String, byte[]> exportFiles() throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        for (int wheel = 0; wheel < 3; wheel++) for (int branch = 0; branch < 4; branch++) {
            File image = file(wheel, branch);
            if (image.isFile()) files.put("wheel_icons/" + filename(wheel, branch), Files.readAllBytes(image.toPath()));
        }
        return files;
    }

    @Override public void importFiles(Map<String, byte[]> files) throws IOException {
        if (!importing) return;
        importing = false;
        Map<String, Bitmap> checked = new HashMap<>();
        try {
            for (int wheel = 0; wheel < 3; wheel++) for (int branch = 0; branch < 4; branch++) {
                String name = filename(wheel, branch);
                byte[] bytes = files.get("wheel_icons/" + name);
                if (bytes == null) continue;
                checked.put(name, checkedImage(name, bytes));
            }
            for (int wheel = 0; wheel < 3; wheel++) for (int branch = 0; branch < 4; branch++) {
                Bitmap bitmap = checked.get(filename(wheel, branch));
                if (bitmap == null) { file(wheel, branch).delete(); invalidate(wheel, branch); }
                else write(wheel, branch, bitmap);
            }
        } finally {
            for (Bitmap bitmap : checked.values()) bitmap.recycle();
        }
    }

    @Override public void close() {
        for (int wheel = 0; wheel < 3; wheel++) for (int branch = 0; branch < 4; branch++) invalidate(wheel, branch);
        for (int branch = 0; branch < defaults.length; branch++) {
            if (defaults[branch] != null) defaults[branch].recycle();
            defaults[branch] = null;
        }
    }
}
