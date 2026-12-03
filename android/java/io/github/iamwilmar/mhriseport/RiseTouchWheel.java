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

    static int tapBranch(float dx, float dy, float radius) {
        double distance = Math.hypot(dx, dy);
        if (!Double.isFinite(distance) || !Float.isFinite(radius) || radius <= 0
                || distance < radius * .85 || distance > radius * 1.75) return -1;
        return branch(dx, dy, radius);
    }

    static long button(int[] mapping, int branch, long[] combos) {
        if (mapping == null || combos == null || branch < 0 || branch >= Controls.WHEEL_BUTTONS
                || branch >= mapping.length) return 0;
        int slot = mapping[branch];
        return slot >= 1 && slot <= Math.min(Controls.COMBOS, combos.length) ? combos[slot - 1] : 0;
    }

    static long commandOrPrimary(long primary, long command, boolean tapSelected) {
        return command != 0 ? command : tapSelected ? 0 : primary;
    }

}
