package io.github.iamwilmar.mhriseport;

import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.widget.Toast;
import io.github.iamwilmar.mhriseport.Controls.Ctl;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;

/** An override belongs to a wheel direction, never to the underlying combo slot. */
final class RiseActionWheelIcon {
    private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    final String entry;
    private final File file;
    private TouchPad.Picture cached;
    private boolean loaded;

    RiseActionWheelIcon(File root, Ctl main, int direction) {
        // Older layouts used ZL as the storage name for the third (now ZR) wheel.
        entry = "wheel_icons/" + (main == Ctl.ZR ? "ZL" : main.name()) + "_" + direction + ".png";
        file = new File(root, entry);
    }

    TouchPad.Picture picture() {
        if (!loaded) {
            loaded = true;
            try {
                if (file.isFile()) cached = new TouchPad.Picture(decode(bytes()));
            } catch (IOException ignored) { /* A missing or damaged override falls back to the combo. */ }
        }
        return cached;
    }

    void invalidate() {
        cached = null;
        loaded = false;
    }

    private byte[] bytes() throws IOException {
        if (file.length() > LayoutFiles.MAX_ENTRY) throw new IOException("oversized wheel icon: " + entry);
        return Files.readAllBytes(file.toPath());
    }

    void exportTo(Map<String, byte[]> files) throws IOException {
        if (file.isFile()) files.put(entry, bytes());
    }

    void checkPng(byte[] data) throws IOException {
        if (data == null) return;
        for (int i = 0; i < PNG.length; i++)
            if (i >= data.length || data[i] != PNG[i]) throw new IOException("invalid wheel PNG: " + entry);
    }

    Bitmap decode(byte[] data) throws IOException {
        if (data == null) return null;
        checkPng(data);
        return LayoutFiles.decodePicture(entry, data);
    }

    void replace(Bitmap image) throws IOException {
        if (image == null) {
            Files.deleteIfExists(file.toPath());
        } else {
            Files.createDirectories(file.getParentFile().toPath());
            File temp = new File(file.getPath() + ".new");
            try {
                try (FileOutputStream out = new FileOutputStream(temp)) {
                    if (!image.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("encode wheel icon");
                }
                LayoutFiles.replace(temp, file);
            } finally {
                Files.deleteIfExists(temp.toPath());
            }
        }
        invalidate();
    }

    void settings(RiseOptionalModules.Menu ui, String branch) {
        String title = branch + ui.tr(" · Custom button icon", " · 自定义按键图标");
        ui.action(title + (file.isFile() ? ui.tr(" (set)", "（已设置）") : ""),
                ui.tr("Only this branch. Keeps the image's original proportions and transparent edges.",
                        "只修改这个分支。保留原图比例和透明轮廓，不裁剪，不影响独立组合键。"), () -> {
                    if (!file.isFile()) {
                        ui.pickImage(image -> update(ui, image));
                        return;
                    }
                    String[] choices = {ui.tr("Replace picture", "更换图片"), ui.tr("Restore default icon", "恢复默认图标")};
                    new AlertDialog.Builder(ui.context()).setTitle(title).setItems(choices, (dialog, which) -> {
                        if (which == 0) ui.pickImage(image -> update(ui, image));
                        else update(ui, null);
                    }).setNegativeButton(android.R.string.cancel, null).show();
                });
    }

    private void update(RiseOptionalModules.Menu ui, Bitmap image) {
        try {
            replace(image);
            if (image == null) ui.changed(); // The picker already refreshes after a successful selection.
            ui.rebuild();
        } catch (IOException error) {
            Toast.makeText(ui.context(), ui.tr("Could not update icon: ", "无法更新图标：") + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
