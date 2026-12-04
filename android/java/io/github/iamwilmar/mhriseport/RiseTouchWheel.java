package io.github.iamwilmar.mhriseport;

final class RiseTouchWheel {
    static float expansion(long now, long startedAt) {
        float t = Math.max(0, Math.min(1, (now - startedAt) / 170f));
        return 1f - (1f - t) * (1f - t);
    }

    static int branch(float dx, float dy, float radius) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(radius) || radius <= 0
                || Math.hypot(dx, dy) <= radius * .45f) return -1;
        if (Math.abs(dx) > Math.abs(dy)) return dx > 0 ? 1 : 3;
        return dy < 0 ? 0 : 2;
    }

    // Reference 141 geometry, shared by drawing and touch hit-testing throughout the animation.
    static void slot(float x, float y, float radius, int branch, float width, float height,
                     float ease, float[] out) {
        float distance = radius * 1.7f, size = radius * .72f, margin = size + 8f;
        float sx = x + (branch == 1 ? distance : branch == 3 ? -distance : 0);
        float sy = y + (branch == 2 ? distance : branch == 0 ? -distance : 0);
        sx = Math.max(margin, Math.min(width - margin, sx));
        sy = Math.max(margin, Math.min(height - margin, sy));
        out[0] = x + (sx - x) * (.35f + .65f * ease);
        out[1] = y + (sy - y) * (.35f + .65f * ease);
        out[2] = size * (.6f + .4f * ease);
    }

    static boolean contains(float x, float y, float[] slot) {
        return slot[2] > 0 && Math.hypot(x - slot[0], y - slot[1]) <= slot[2];
    }

    static long button(int[] mapping, int branch, long[] combos) {
        if (mapping == null || combos == null || branch < 0 || branch >= Controls.WHEEL_BUTTONS
                || branch >= mapping.length) return 0;
        int slot = mapping[branch];
        return slot >= 1 && slot <= Math.min(Controls.COMBOS, combos.length) ? combos[slot - 1] : 0;
    }

    static long commandOrPrimary(long primary, long command, boolean tapSelected) {
        return tapSelected ? 0 : command != 0 ? command : primary;
    }

}
