package io.github.iamwilmar.mhriseport;

public final class RiseDshGestureTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual);
    }
    private static boolean down(RiseDshGesture gesture, float x, float y) {
        return gesture.down(x, y, 2000, 1000, 100, 1900, 2, 100);
    }
    public static void main(String[] args) {
        RiseDshGesture gesture = new RiseDshGesture();
        check(!down(gesture, 200, 800) && !gesture.active(), "lower-left stick zone remains original input");
        check(down(gesture, 50, 300) && !gesture.right(), "left black bar participates in pad zone");
        check(!gesture.cameraEligible(), "left directional pad keeps its camera gesture zone");
        equal(0, gesture.buttons(100), "pad starts neutral");
        gesture.move(110, 300);
        equal(0, gesture.buttons(110), "pad threshold is strict");
        gesture.move(111, 300);
        equal(Controls.RIGHT, gesture.buttons(120), "pad follows horizontal main axis");
        gesture.move(50, 300);
        equal(Controls.RIGHT, gesture.buttons(130), "pad direction latches when returning to center");
        gesture.move(50, 220);
        equal(Controls.UP, gesture.buttons(140), "pad can change main direction");
        equal(0, gesture.up(50, 220, 150, false, false), "pad release is never A");
        equal(0, gesture.buttons(160), "pad releases completely");
        check(gesture.down(20, 100, 1000, 400, 0, 1000, 1, 100), "small screen pad");
        gesture.move(59, 100);
        equal(0, gesture.buttons(110), "small screen still requires forty pixels");
        gesture.move(61, 100);
        equal(Controls.RIGHT, gesture.buttons(120), "small screen pad threshold reached");

        // Stable-1340 PAD input must also follow an edited shortcut palette outside its original left-side zone.
        long[] directions = {Controls.UP, Controls.RIGHT, Controls.DOWN, Controls.LEFT};
        float[][] offsets = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
        for (int i = 0; i < directions.length; i++) {
            check(gesture.down(1500, 800, 2000, 1000, 100, 1900, 2, 100, true), "moved shortcut captures pad");
            check(!gesture.right() && !gesture.cameraEligible(), "shortcut never becomes camera input");
            equal(0, gesture.buttons(1100), "shortcut long hold never sends A");
            gesture.move(1500 + offsets[i][0] * 60, 800 + offsets[i][1] * 60);
            equal(0, gesture.buttons(1100), "shortcut keeps stable strict threshold");
            gesture.move(1500 + offsets[i][0] * 61, 800 + offsets[i][1] * 61);
            equal(directions[i], gesture.buttons(1100), "shortcut sends stable direction");
            gesture.move(1500, 800);
            equal(directions[i], gesture.buttons(1100), "shortcut direction stays latched");
            equal(0, gesture.up(1500, 800, 1200, false, false), "shortcut release never taps A");
            equal(0, gesture.buttons(1200), "shortcut releases direction");
        }
        check(gesture.down(200, 800, 2000, 1000, 100, 1900, 2, 100, true), "shortcut overrides lower-left stick zone");
        gesture.move(261, 861);
        equal(Controls.DOWN, gesture.buttons(200), "stable diagonal tie chooses vertical direction");
        gesture.cancel();
        equal(0, gesture.buttons(200), "shortcut cancellation releases direction");
        check(!gesture.down(Float.NaN, 800, 2000, 1000, 100, 1900, 2, 100, true), "shortcut validates coordinates");

        check(down(gesture, 800, 500), "remaining left blank region captures tap");
        equal(0, gesture.buttons(1099), "left long press waits one second");
        equal(Controls.A, gesture.buttons(1100), "left long press holds A");
        equal(0, gesture.up(800, 500, 1100, false, false), "long release adds no A pulse");
        down(gesture, 800, 500);
        equal(Controls.A, gesture.up(800, 500, 1099, false, false), "left short tap emits A");
        down(gesture, 800, 500);
        gesture.move(831, 500);
        gesture.move(800, 500);
        check(gesture.moved(), "left movement remains marked after return");
        equal(0, gesture.buttons(1200), "left drag cannot hold A");
        equal(0, gesture.up(800, 500, 500, false, false), "left drag cannot tap A");

        check(down(gesture, 1500, 500) && gesture.right(), "right blank captures camera/tap candidate");
        check(gesture.cameraEligible(), "right blank drag can turn the camera");
        equal(Controls.A, gesture.up(1500, 500, 999, false, false), "right short tap emits A");
        down(gesture, 1500, 500);
        equal(0, gesture.up(1500, 500, 1000, false, false), "right nine-hundred-millisecond hold is not a tap");
        down(gesture, 1500, 500);
        equal(0, gesture.up(1526, 500, 200, false, false), "final position rejects missing MOVE event");
        down(gesture, 1500, 500);
        equal(0, gesture.up(1500, 500, 200, false, true), "camera gesture cannot tap A");
        down(gesture, 1500, 500);
        equal(0, gesture.up(1500, 500, 200, true, false), "cancel cannot tap A");
        check(!gesture.active(), "cancel releases gesture");
        check(gesture.down(1500, 500, 2000, 4000, 0, 2000, 1, 100), "large screen right tap");
        equal(0, gesture.up(1540, 500, 200, false, false), "forty-dp excursion rejects tap independently of screen threshold");

        RiseDshGesture second = new RiseDshGesture();
        down(gesture, 50, 300);
        gesture.move(50, 380);
        down(second, 1500, 500);
        equal(Controls.A, second.up(1500, 500, 200, false, false), "second finger taps independently");
        equal(Controls.DOWN, gesture.buttons(220), "second release preserves first direction");
        check(gesture.down(1500, 800, 2000, 1000, 100, 1900, 2, 100, true), "shortcut second-finger test");
        gesture.move(1439, 800);
        down(second, 1500, 500);
        second.cancel();
        equal(Controls.LEFT, gesture.buttons(220), "other finger release preserves moved shortcut direction");
        gesture.cancel();
        equal(0, gesture.buttons(230), "explicit cancel releases held direction");
        down(gesture, 800, 500);
        equal(0, gesture.up(800, 500, 99, false, false), "backward event time cannot tap");
        check(!gesture.down(Float.NaN, 300, 2000, 1000, 0, 2000, 1, 100), "invalid down rejected");
        check(!gesture.down(500, 300, 2000, 1000, 0, 2000, Float.NaN, 100), "invalid density rejected");
        down(gesture, 800, 500);
        equal(0, gesture.up(Float.POSITIVE_INFINITY, 500, 200, false, false), "invalid final point cancels");
        System.out.println("DSH screen gesture tests passed.");
    }
}
