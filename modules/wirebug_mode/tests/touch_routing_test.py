"""Execute TouchPad's production aggregation and state polling in a small JVM host."""
from pathlib import Path
import os
import re
import subprocess
import sys


ROOT = Path(__file__).resolve().parents[3]
JAVA = ROOT / 'android/java/io/github/iamwilmar/mhriseport'


def method(source, signature):
    start = source.index(signature)
    brace = source.index('{', start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


def main():
    classes, dependencies, output = sys.argv[1:4]
    touch_path = Path(sys.argv[4]) if len(sys.argv) > 4 else JAVA / 'TouchPad.java'
    touch = touch_path.read_text(encoding='utf-8')
    controls = (JAVA / 'Controls.java').read_text(encoding='utf-8')
    aggregate = method(touch, 'private void update(boolean moving)')
    aggregate = aggregate[:aggregate.index('        if (output.changed(')] + '        return buttons;\n    }'
    aggregate = aggregate.replace('private void update(boolean moving)', 'private long aggregate(boolean moving)', 1)
    labels = touch[touch.index('if (ctl == Ctl.WIREBUG_A'):touch.index('if (ctl == Ctl.MOD', touch.index('if (ctl == Ctl.WIREBUG_A'))]
    label = re.search(r'String text = ([^;]+);', labels)
    assert label and 'glyphs.keyLabel(c, text,' in labels, 'both wirebug render paths must use the mapped label'
    poll = method(touch, 'private void pollGameState()')
    # The optional scene hook is unrelated to this stateless module; the host config has no Android storage.
    poll = poll.replace('onGameState(cfg, next)', 'onGameState(null, next)')
    held = method(touch, 'private boolean buttonHeld(long buttons)')
    active = method(touch, 'private boolean active(Ctl c)')
    harness = r'''
package io.github.iamwilmar.mhriseport;
import io.github.iamwilmar.mhriseport.Controls.Ctl;
import static io.github.iamwilmar.mhriseport.Controls.*;
import java.lang.reflect.*;
import java.util.ArrayList;

final class SystemClock { static long uptimeMillis() { return 1000; } }
final class MotionEvent { static final int ACTION_CANCEL = 3; }
public final class WirebugTouchRoutingTest {
    static final Ctl[] CONTROLS = Ctl.values();
    static final class Config {
        boolean[] hold = new boolean[CONTROLS.length];
        long[] combo = new long[Controls.COMBOS];
        boolean autoZr;
        boolean touchOn = true;
        boolean[] shown = new boolean[CONTROLS.length];
        int imageVersion;
        RiseOptionalModules modules;
        RiseOptionalModules optional() { return modules; }
        @BUTTONS@
    }
    static final class Gesture { long buttons(long now) { return 0; } void cancel() {} }
    static final class Finger {
        int id = -1, wheelBranch = -1;
        Ctl ctl;
        long mask;
        float x, y;
        boolean wheelTapSelected, modWindow, hud, camera, radial, buttonCameraCandidate;
        Gesture gesture = new Gesture();
    }
    final Config cfg = new Config();
    final Finger[] fingers = {new Finger(), new Finger()};
    final boolean[] latched = new boolean[CONTROLS.length];
    final RiseRadialTouch radial = new RiseRadialTouch();
    final RiseButtonPulse tapInput = new RiseButtonPulse();
    final RiseAutoZr autoZr = new RiseAutoZr();
    final Gesture buttonCameraSwipe = new Gesture();
    final Runnable wheelExpiry = () -> {};
    final float[] radialGeometry = new float[5];
    boolean editing, inputActive = true, radialVisible, modsAvailable = true;
    int gameState, nextState, sticksOn, invalidated, released;
    float lx, ly, rx, ry;
    long pulse;
    final class Host {
        int gameTouchState() { return nextState; }
        boolean radialGeometry(float[] geometry) { return false; }
        void touchPoint(int action, float x, float y, long time, int w, int h) {}
        void buttonRemoved() {}
    }
    final Host host = new Host();
    void refreshContent() {}
    void publishHudLayout() {}
    boolean hiddenByPad() { return false; }
    boolean wheelCombo(Ctl control) { return false; }
    @ACTIVE@
    int wheelIndex(Ctl control) { return 0; }
    long wheelButton(int wheel, int branch) { return 0; }
    void removeCallbacks(Runnable callback) {}
    void invalidate() { invalidated++; }
    int getWidth() { return 1280; }
    int getHeight() { return 720; }
    void releaseAll() { released++; for (Finger f : fingers) f.id = -1; }
    @HELD@
    @POLL@
    @AGGREGATE@
    String label(Ctl ctl) { return @LABEL@; }

    @SuppressWarnings("unchecked")
    WirebugTouchRoutingTest() throws Exception {
        java.util.Arrays.fill(cfg.shown, true);
        Constructor<RiseOptionalModules> constructor = RiseOptionalModules.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        cfg.modules = constructor.newInstance();
        Field field = RiseOptionalModules.class.getDeclaredField("modules");
        field.setAccessible(true);
        ((ArrayList<RiseOptionalModules.Module>)field.get(cfg.modules)).add(new RiseWirebugMode());
    }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
    public static void main(String[] args) throws Exception {
        int[] states = {RiseGameState.WIREBUG_ZL, RiseGameState.WIREBUG_R, RiseGameState.WIREBUG_ZR, RiseGameState.WIREBUG_L};
        long[] modifiers = {ZL, R, ZR, L};
        for (Ctl control : new Ctl[] {Ctl.WIREBUG_A, Ctl.WIREBUG_X, Ctl.WIREBUG_XA}) {
            WirebugTouchRoutingTest pad = new WirebugTouchRoutingTest();
            Finger held = pad.fingers[0]; held.id = 1; held.ctl = control; held.mask = pad.cfg.buttons(control);
            Finger other = pad.fingers[1]; other.id = 2; other.ctl = Ctl.Y; other.mask = Y;
            long action = control == Ctl.WIREBUG_A ? A : control == Ctl.WIREBUG_X ? X : X | A;
            check(pad.active(control), "module shows its independent wirebug touch control");
            for (int i = 0; i < states.length; i++) {
                pad.nextState = RiseGameState.HUNT_HUD | states[i];
                pad.pollGameState();
                long expected = modifiers[i] | action;
                check(pad.aggregate(false) == (expected | Y), "held input switches shoulder without losing another finger");
                check(pad.buttonHeld(modifiers[i]) && pad.buttonHeld(action), "gesture guards see the same active binding");
                check(!pad.buttonHeld((L | ZL | R | ZR) & ~modifiers[i]), "old shoulder releases after mode changes");
                check(pad.label(control).equals(Controls.names(expected)), "rendered text agrees with actual output");
                check(held.mask == (ZL | action), "raw finger binding stays unchanged");
                check(pad.released == 0 && held.id == 1 && other.id == 2, "mode polling does not cancel touch owners");
            }
            for (int i = 0; i < states.length; i++) {
                pad.gameState = RiseGameState.VILLAGE | states[i];
                long expected = modifiers[i] | action;
                check(pad.aggregate(false) == (expected | Y), "village controls follow the selected operation type");
                check(pad.label(control).equals(Controls.names(expected)), "village label agrees with emitted shoulder");
            }
            check(pad.invalidated == states.length, "each mode transition refreshes retained glyphs");
            held.id = -1; other.id = -1;
            pad.cfg.hold[control.ordinal()] = pad.latched[control.ordinal()] = true;
            for (int i = 0; i < states.length; i++) {
                pad.gameState = RiseGameState.HUNT_HUD | states[i];
                check(pad.aggregate(false) == (modifiers[i] | action), "tap-to-hold switches shoulder dynamically");
                check(pad.buttonHeld(modifiers[i]), "latched gesture guard sees the new shoulder");
            }
            pad.gameState = RiseGameState.HUNT_HUD;
            check(pad.aggregate(false) == 0 && !pad.buttonHeld(~0L), "unknown mode releases latched output");
            pad.gameState |= RiseGameState.WIREBUG_L | RiseGameState.WIREBUG_R;
            check(pad.aggregate(false) == 0, "ambiguous shoulder selection is never emitted");
            pad.cfg.modules = RiseOptionalModules.EMPTY;
            check(pad.aggregate(false) == 0, "deleted module releases all latched wirebug output");
            for (Ctl removed : new Ctl[] {Ctl.WIREBUG_A, Ctl.WIREBUG_X, Ctl.WIREBUG_B, Ctl.WIREBUG_XA}) {
                check(!pad.active(removed) && pad.cfg.buttons(removed) == 0, "deleting the module hides all four controls and removes their bindings");
                pad.editing = true;
                check(!pad.active(removed), "deleted controls leave no layout editor entries");
                pad.editing = false;
            }
            pad.cfg.hold[control.ordinal()] = pad.latched[control.ordinal()] = false;
            held.id = 1; held.ctl = null; held.mask = ZL | A;
            check(pad.aggregate(false) == (ZL | A), "wheel branch raw masks remain literal");
        }
        System.out.println("Production wirebug touch routing tests passed.");
    }
}
'''
    for key, value in {'BUTTONS': method(controls, 'long buttons(Ctl c)'), 'HELD': held, 'POLL': poll,
                       'AGGREGATE': aggregate, 'LABEL': label.group(1), 'ACTIVE': active}.items():
        harness = harness.replace('@' + key + '@', value)
    output = Path(output)
    output.mkdir(parents=True, exist_ok=True)
    source = output / 'WirebugTouchRoutingTest.java'
    source.write_text(harness, encoding='utf-8')
    classpath = os.pathsep.join((str(output), classes, dependencies))
    java_bin = Path(os.environ['JAVA_HOME']) / 'bin'
    subprocess.run([str(java_bin / 'javac.exe'), '-encoding', 'UTF-8', '-cp', classpath,
                    '-d', str(output), str(source)], check=True)
    subprocess.run([str(java_bin / 'java.exe'), f'-Djava.io.tmpdir={output.resolve()}', '-cp', classpath,
                    'io.github.iamwilmar.mhriseport.WirebugTouchRoutingTest'], check=True)


if __name__ == '__main__':
    main()
