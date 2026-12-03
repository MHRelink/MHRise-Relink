package io.github.iamwilmar.mhriseport;

// Owns only touches on the game's visible shortcut ring; all output uses the existing pad merge.
final class RiseRadialTouch {
    private int pointer = -1, phase;
    private long started, lastTime;
    private float cx, cy, rx, ry, x, y;
    private boolean click, selected, released;

    boolean down(int id, float px, float py, float[] geometry, long now) {
        if (id < 0 || now < 0 || geometry == null || geometry.length < 5) return false;
        for (float value : geometry) if (!Float.isFinite(value)) return false;
        if (geometry[2] <= 0 || geometry[3] <= 0 || (geometry[4] != 0 && geometry[4] != 1)) return false;
        float dx = (px - geometry[0]) / geometry[2], dy = (py - geometry[1]) / geometry[3];
        if (!inRing(dx, dy)) return false;
        if (active()) return true;
        pointer = id;
        cx = geometry[0]; cy = geometry[1]; rx = geometry[2]; ry = geometry[3];
        click = geometry[4] == 1;
        phase = 1; started = lastTime = now; released = false;
        move(id, px, py);
        return true;
    }

    private static boolean inRing(float dx, float dy) {
        float distance = dx * dx + dy * dy;
        return Float.isFinite(distance) && distance >= .35f * .35f && distance <= 1;
    }

    boolean owns(int id) { return pointer >= 0 && pointer == id; }

    void move(int id, float px, float py) {
        if (!owns(id)) return;
        float dx = (px - cx) / rx, dy = (py - cy) / ry;
        selected = inRing(dx, dy);
        if (!selected) { x = y = 0; return; }
        double angle = Math.round(Math.atan2(dy, dx) / (Math.PI / 4)) * (Math.PI / 4);
        x = (float) Math.cos(angle); y = (float) Math.sin(angle);
    }

    void up(int id, float px, float py, long now) {
        if (!owns(id)) return;
        move(id, px, py);
        pointer = -1;
        if (!selected || now < lastTime) { cancel(); return; }
        released = true;
        started = lastTime = now;
    }

    void update(long now, boolean visible) {
        if (!active()) return;
        if (!visible || now < lastTime) { cancel(); return; }
        lastTime = now;
        if (phase == 1 && released && now - started >= 100) {
            phase = click ? 2 : 3; started = now;
        } else if (phase == 2 && now - started >= 80) {
            phase = 3; started = now;
        } else if (phase == 3 && now - started >= 100) cancel();
    }

    long buttons() { return !active() ? 0 : Controls.L | (phase == 2 ? Controls.RSTICK : 0); }
    float x() { return (phase == 1 && released) || phase == 2 ? x : 0; }
    float y() { return (phase == 1 && released) || phase == 2 ? y : 0; }
    boolean active() { return phase != 0; }
    void cancel() { pointer = -1; phase = 0; x = y = 0; selected = released = false; }
}
