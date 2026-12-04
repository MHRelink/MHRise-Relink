package io.github.iamwilmar.mhriseport;

final class RiseDshGesture {
    private static final int NONE = 0, RIGHT = 1, PAD = 2, TAP = 3;
    private int kind;
    private float x0, y0, moveThreshold, padThreshold, tapReach;
    private long downAt, direction;
    private boolean moved;

    boolean down(float x, float y, int width, int height, float contentLeft, float contentRight,
                 float density, long time) {
        return down(x, y, width, height, contentLeft, contentRight, density, time, false);
    }

    boolean down(float x, float y, int width, int height, float contentLeft, float contentRight,
                 float density, long time, boolean shortcut) {
        cancel();
        if (width <= 0 || height <= 0 || time < 0 || !Float.isFinite(x) || !Float.isFinite(y)
                || !Float.isFinite(contentLeft) || !Float.isFinite(contentRight)
                || !Float.isFinite(density) || density <= 0 || x < 0 || x > width || y < 0 || y > height
                || contentLeft < 0 || contentRight > width || contentRight <= contentLeft) return false;
        float padRight = contentLeft + (contentRight - contentLeft) * .32f;
        if (shortcut) kind = PAD;
        else if (x >= width * .5f) kind = RIGHT;
        else if (x >= contentLeft && x < padRight && y > height * .635f) return false;
        else if (x < padRight && y >= height * .165f && y <= height * .635f) kind = PAD;
        else kind = TAP;
        x0 = x; y0 = y; downAt = time;
        moveThreshold = height * (kind == RIGHT ? .025f : .03f);
        padThreshold = Math.max(height * .06f, 40);
        tapReach = 40 * density;
        return true;
    }

    boolean active() { return kind != NONE; }
    boolean right() { return kind == RIGHT; }
    boolean cameraEligible() { return kind == RIGHT || kind == TAP; }
    boolean moved() { return moved; }

    void move(float x, float y) {
        if (!active()) return;
        if (!Float.isFinite(x) || !Float.isFinite(y)) { cancel(); return; }
        float dx = x - x0, dy = y - y0;
        if (kind == PAD) {
            if (Math.abs(dx) > padThreshold || Math.abs(dy) > padThreshold) {
                direction = Math.abs(dx) > Math.abs(dy)
                        ? (dx < 0 ? Controls.LEFT : Controls.RIGHT)
                        : (dy < 0 ? Controls.UP : Controls.DOWN);
                moved = true;
            }
        } else {
            double distance = Math.hypot(dx, dy);
            if (distance > moveThreshold) moved = true;
        }
    }

    long buttons(long now) {
        if (!active() || now < downAt) return 0;
        if (kind == PAD) return direction;
        return kind == TAP && !moved && now - downAt >= 1000 ? Controls.A : 0;
    }

    long up(float x, float y, long now, boolean cancelled, boolean camera) {
        move(x, y);
        long result = 0;
        if (active() && !cancelled && !camera && !moved && now >= downAt
                && (kind != RIGHT || Math.hypot(x - x0, y - y0) < tapReach)
                && (kind == RIGHT || kind == TAP) && now - downAt < (kind == RIGHT ? 900 : 1000))
            result = Controls.A;
        cancel();
        return result;
    }

    void cancel() { kind = NONE; direction = 0; moved = false; }
}
