package io.github.iamwilmar.mhriseport;

public final class RiseRadialTouchTest {
    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
    private static void equal(long expected, long actual, String message) {
        check(expected == actual, message + ": " + actual);
    }
    private static void near(float expected, float actual, String message) {
        check(Math.abs(expected - actual) < .001f, message + ": " + actual);
    }
    public static void main(String[] args) {
        RiseRadialTouch touch = new RiseRadialTouch();
        float[] geometry = {.6f, .55f, .1f, .2f, 0};
        check(!touch.down(1, .6f, .55f, geometry, 0), "center remains free");
        check(!touch.down(1, .85f, .55f, geometry, 0), "outside ring remains free");
        check(!touch.down(1, Float.NaN, .55f, geometry, 0), "invalid point remains free");
        check(!touch.down(1, .68f, .55f, new float[] {.6f, .55f, 0, .2f, 0}, 0), "zero radius is rejected");
        check(!touch.down(1, .68f, .55f, new float[] {.6f, .55f, .1f, .2f, 2}, 0), "unknown confirmation mode is rejected");
        for (int mode = 0; mode < 2; mode++) {
            geometry[4] = mode;
            for (int sector = 0; sector < 8; sector++) {
                float x = (float) Math.cos(sector * Math.PI / 4), y = (float) Math.sin(sector * Math.PI / 4);
                float px = geometry[0] + .8f * geometry[2] * x, py = geometry[1] + .8f * geometry[3] * y;
                check(touch.down(1, px, py, geometry, 1000), "visible icon is captured");
                near(0, touch.x(), "held touch cannot use a Type1 item before lifting");
                near(0, touch.y(), "held touch leaves stick neutral");
                check(touch.down(2, px, py, geometry, 1001), "second ring touch is consumed");
                check(touch.owns(1) && !touch.owns(2), "first touch keeps ownership");
                touch.up(2, px, py, 1002);
                check(touch.owns(1), "second lift cannot commit first touch");
                touch.up(1, px, py, 1010);
                near(x, touch.x(), "sector x"); near(y, touch.y(), "sector y");
                touch.update(1109, true);
                equal(Controls.L, touch.buttons(), "selection holds L without premature R3");
                touch.update(1110, true);
                if (mode == 1) {
                    equal(Controls.L | Controls.RSTICK, touch.buttons(), "Type2 clicks R3 once");
                    near(x, touch.x(), "Type2 holds direction through click");
                    touch.update(1190, true);
                }
                equal(Controls.L, touch.buttons(), "neutral interval holds L");
                near(0, touch.x(), "neutral x"); near(0, touch.y(), "neutral y");
                touch.update(mode == 0 ? 1210 : 1290, true);
                equal(0, touch.buttons(), "command releases all buttons");
                check(!touch.active(), "command completes");
            }
        }
        geometry[4] = 0;
        touch.down(3, .68f, .55f, geometry, 2000);
        touch.up(3, .6f, .55f, 2001);
        check(!touch.active(), "lifting in center cancels without using");
        touch.down(3, .68f, .55f, geometry, 3000);
        touch.up(3, .68f, .55f, 3001);
        touch.update(4000, true);
        equal(Controls.L, touch.buttons(), "delayed polling preserves a neutral packet");
        touch.update(4099, true); check(touch.active(), "neutral interval gets its full duration");
        touch.update(4100, false); check(!touch.active(), "hidden ring cancels input");
        touch.down(3, .68f, .55f, geometry, 5000);
        touch.update(4999, true); check(!touch.active(), "backward clock cancels");
        touch.down(3, .68f, .55f, geometry, 6000);
        touch.cancel();
        check(!touch.active() && !touch.owns(3), "pause and layout changes release ownership");
        System.out.println("RiseRadialTouchTest OK");
    }
}
