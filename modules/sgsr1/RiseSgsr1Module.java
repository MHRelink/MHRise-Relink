package io.github.iamwilmar.mhriseport;

final class RiseSgsr1Module extends RiseOptionalModules.Module {
    @Override String[] flags() { return new String[] {"sgsr"}; }

    @Override boolean upscaler(RiseOptionalModules.Menu ui) {
        ui.exclusive(ui.tr("Upscaler", "画面缩放"),
                ui.tr("FSR 1 sharpens in two passes. SGSR 1 uses one pass and falls back to FSR 1 if unavailable. Linear uses the least GPU time. Applies at once.",
                        "FSR 1 分两次处理，画面更锐利。SGSR 1 只需一次处理，不支持时回退到 FSR 1。线性缩放的 GPU 开销最低。立即生效。"),
                new String[] {"FSR 1", ui.tr("Linear", "线性"), "SGSR 1"}, new String[] {null, "no_fsr", "sgsr"});
        return true;
    }
}
