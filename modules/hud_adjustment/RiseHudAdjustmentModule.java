package io.github.iamwilmar.mhriseport;

final class RiseHudAdjustmentModule extends RiseOptionalModules.Module {
    private boolean editing;

    @Override boolean hudAdjustmentAvailable() { return true; }
    @Override boolean hudAdjustmentEditing() { return editing; }
    @Override void hudAdjustmentEditing(boolean active) { editing = active; }

    @Override void resetHudLayout(float[][] positions) {
        if (positions == null) return;
        for (int i = 0; i < RiseHudEditor.PART_COUNT; i++) {
            Controls.Ctl part = RiseHudEditor.part(i);
            if (!RiseHudEditor.available(part) || part.ordinal() >= positions.length) continue;
            float[] position = positions[part.ordinal()];
            if (position == null || position.length < 2) continue;
            position[0] = RiseHudEditor.homeX(part);
            position[1] = RiseHudEditor.homeY(part);
        }
    }
}
