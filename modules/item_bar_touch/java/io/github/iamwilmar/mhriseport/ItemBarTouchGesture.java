package io.github.iamwilmar.mhriseport;

/** Tracks one item-bar finger and separates taps from horizontal and vertical gestures. */
final class ItemBarTouchGesture {
    private int pointer = -1;
    private float stepX, startY, stepDistance;
    private boolean horizontal, vertical;

    boolean down(int id, float x, float y, float distance) {
        if (pointer >= 0 || id < 0 || !Float.isFinite(x) || !Float.isFinite(y)
                || !Float.isFinite(distance) || distance <= 0) return false;
        pointer = id;
        stepX = x;
        startY = y;
        stepDistance = distance;
        horizontal = vertical = false;
        return true;
    }

    boolean owns(int id) { return pointer >= 0 && pointer == id; }

    int move(int id, float x, float y) {
        if (!owns(id) || !Float.isFinite(x) || !Float.isFinite(y) || vertical) return 0;
        float dx = x - stepX;
        if (!horizontal) {
            float dy = Math.abs(y - startY);
            if (dy >= stepDistance && dy > Math.abs(dx)) vertical = true;
            if (vertical || Math.abs(dx) < stepDistance || Math.abs(dx) < dy * 1.35f) return 0;
            horizontal = true;
        }
        int steps = (int) (Math.abs(dx) / stepDistance);
        if (steps == 0) return 0;
        stepX += Math.copySign(steps * stepDistance, dx);
        return dx < 0 ? -steps : steps;
    }

    boolean up(int id, float x, float y) {
        if (!owns(id)) return false;
        move(id, x, y);
        boolean tap = !horizontal && !vertical;
        cancel();
        return tap;
    }

    boolean active() { return pointer >= 0; }
    void cancel() { pointer = -1; horizontal = vertical = false; }
}
