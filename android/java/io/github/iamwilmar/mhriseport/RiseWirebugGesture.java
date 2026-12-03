package io.github.iamwilmar.mhriseport;

final class RiseWirebugGesture {
    static final int NONE = -1, UP = 0, DOWN = 1, LEFT = 2;

    static int branch(float dx, float dy, float radius) {
        if (!Float.isFinite(dx) || !Float.isFinite(dy) || !Float.isFinite(radius) || radius <= 0
                || Math.hypot(dx, dy) <= radius * 1.1f) return NONE;
        if (Math.abs(dx) > Math.abs(dy)) return dx < 0 ? LEFT : NONE;
        return dy < 0 ? UP : DOWN;
    }

    static long buttons(int branch) {
        switch (branch) {
            case UP: return Controls.ZL | Controls.X;
            case DOWN: return Controls.ZL | Controls.A;
            case LEFT: return Controls.ZL | Controls.B | Controls.LS_LEFT;
            default: return 0;
        }
    }
}
