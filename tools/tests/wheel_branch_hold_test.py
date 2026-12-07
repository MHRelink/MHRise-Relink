"""Run extracted production wheel routing with a small JVM host (no Android device)."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]
JAVA = ROOT / "android/java/io/github/iamwilmar/mhriseport"


def method(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def jdk_tool(name):
    home = Path(os.environ.get("JAVA_HOME", ""))
    candidate = home / "bin" / (name + (".exe" if os.name == "nt" else ""))
    found = str(candidate) if candidate.is_file() else shutil.which(name)
    if not found:
        raise SystemExit(f"JDK tool is missing: {name}")
    return found


def main():
    touch = (JAVA / "TouchPad.java").read_text(encoding="utf-8")
    controls = (JAVA / "Controls.java").read_text(encoding="utf-8")
    declarations = re.search(r"static final long A\s*=[\s\S]*?;", controls).group()
    sizes = ", ".join(f"{name} = " + re.search(r"\b" + name + r"\s*=\s*(\d+)", controls).group(1)
                      for name in ("WHEELS", "WHEEL_BUTTONS", "COMBOS"))
    methods = "\n".join(method(touch, signature) for signature in (
        "private int wheelIndex(", "private boolean isWheel(", "private boolean wheelOpen(",
        "private long wheelButton(", "private int wheelBranchAt(", "private boolean wheelTapDown(",
        "private void press(", "private boolean moveWheel(", "private void releaseButtonCamera(",
        "private void swipe(", "private static float clamp(", "private boolean buttonHeld()",
        "private boolean buttonHeld(long"))
    wheel_controls = re.search(r"private static final Ctl\[\] WHEEL_CONTROLS\s*=[^;]+;", touch).group()
    # Keep the scratch array's production name without replacing any routing logic.
    scratch = re.search(r"RiseTouchWheel\.slot\([\s\S]*?,\s*(\w+)\s*\);", methods).group(1)
    harness = r'''
package io.github.iamwilmar.mhriseport;
import io.github.iamwilmar.mhriseport.Controls.Ctl;

final class Controls {
    @DECLARATIONS@
    static final int @SIZES@;
    enum Ctl { A, X, ZL, ZR, LSTICK, RSTICK, DPAD, MENU, MOD, AUTO_ZR, DPAD_TOGGLE, PALAMUTE, AUTO_RUN_R }
}
final class SystemClock {
    static long now = 1000;
    static long uptimeMillis() { return now; }
}
public final class WheelBranchHoldTest {
    static final class Finger {
        int id = -1, dirs, wheelBranch = -1, wheelTapBranch = -1;
        float x, y, x0, y0, lastX, lastY;
        long down, lastT;
        long mask;
        Ctl ctl, wheelOwner, wheelTapOwner;
        boolean wheelTapSelected, buttonCameraCandidate, camera;
    }
    static final class Optional {
        boolean retained = true;
        final boolean[] camera = new boolean[Controls.WHEELS];
        int used = -1;
        boolean wheelOpen(int wheel, long now) { return retained; }
        void wheelUsed(int wheel, long now) { used = wheel; }
        boolean wheelCameraSwipe(int wheel) { return wheel >= 0 && wheel < camera.length && camera[wheel]; }
        long controlButtons(Ctl control, int state, long buttons) { return buttons; }
    }
    static final class Config {
        final boolean[] wheelEnabled = new boolean[Controls.WHEELS];
        final int[][] wheelCombo = new int[Controls.WHEELS][Controls.WHEEL_BUTTONS];
        final long[] combo = new long[Controls.COMBOS];
        final boolean[] hold = new boolean[Ctl.values().length];
        int swipeSpeed = 100;
        final Optional optional = new Optional();
        Optional optional() { return optional; }
        long buttons(Ctl control) { return control == Ctl.X ? Controls.X : control == Ctl.A ? Controls.A : control == Ctl.ZR ? Controls.ZR : 0; }
    }
    static final class Host { int ticks; void tick() { ticks++; } }
    @WHEEL_CONTROLS@
    final Config cfg = new Config();
    final Finger[] fingers = {new Finger(), new Finger()};
    final boolean[] latched = new boolean[Ctl.values().length];
    final long[] wheelOpenedAt = {0, 0, 0};
    final float[] @SCRATCH@ = new float[3];
    final Host host = new Host();
    static final Ctl[] CONTROLS = Ctl.values();
    final RiseButtonCameraSwipe buttonCameraSwipe = new RiseButtonCameraSwipe();
    final Runnable cameraStop = () -> {};
    float rx, ry;
    int gameState;
    boolean visible = true, editing;
    int width = 600, height = 400;
    final float[] centerX = {100, 300, 500}, centerY = {200, 200, 200}, radii = {40, 40, 40};
    Ctl primaryHit;
    WheelBranchHoldTest() {
        cfg.wheelEnabled[1] = true;
        cfg.combo[0] = Controls.ZR | Controls.A;
        cfg.wheelCombo[1][0] = 1;
    }
    boolean active(Ctl control) { return visible; }
    float cx(Ctl control) { return centerX[wheelIndex(control)]; }
    float cy(Ctl control) { return centerY[wheelIndex(control)]; }
    float radius(Ctl control) { return radii[wheelIndex(control)]; }
    Ctl hit(float x, float y) { return primaryHit; }
    int getWidth() { return width; }
    int getHeight() { return height; }
    void scheduleWheelExpiry() {}
    void invalidate() {}
    void removeCallbacks(Runnable callback) {}
    void postDelayed(Runnable callback, long delay) { check(delay == 70, "existing camera stop delay"); }
    void stickTo(Finger f) { throw new AssertionError("unexpected stick route"); }
    int dpadDirs(Finger f) { throw new AssertionError("unexpected D-pad route"); }
    long dirMask(int dirs) { throw new AssertionError("unexpected D-pad mask"); }
    @METHODS@
    Finger branchFinger(int finger, int branch) {
        float[] slot = new float[3];
        RiseTouchWheel.slot(cx(Ctl.X), cy(Ctl.X), radius(Ctl.X), branch,
                getWidth(), getHeight(), RiseTouchWheel.expansion(SystemClock.now, wheelOpenedAt[1]), slot);
        Finger f = fingers[finger];
        f.id = finger + 1;
        f.x = slot[0]; f.y = slot[1];
        return f;
    }
    Finger mainFinger(int finger, Ctl control) {
        Finger f = fingers[finger];
        f.id = finger + 1; f.ctl = f.wheelOwner = control;
        f.x = f.x0 = cx(control); f.y = f.y0 = cy(control); f.down = 1000;
        press(f, true);
        f.buttonCameraCandidate = buttonCameraSwipe.down(f.id, buttonHeld(), f.x, f.y, getHeight());
        return f;
    }
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    static void cameraRouting() {
        int[][] directions = {{0, -80}, {80, 0}, {0, 80}, {-80, 0}};
        for (int wheel = 0; wheel < WHEEL_CONTROLS.length; wheel++) {
            Ctl control = WHEEL_CONTROLS[wheel];
            for (int direction = 0; direction < directions.length; direction++) {
                WheelBranchHoldTest view = new WheelBranchHoldTest();
                view.cfg.wheelEnabled[wheel] = true;
                view.cfg.optional.camera[wheel] = true;
                for (int branch = 0; branch < 4; branch++) view.cfg.wheelCombo[wheel][branch] = 1;
                Finger main = view.mainFinger(0, control);
                long primary = view.cfg.buttons(control);
                main.x += 10;
                check(view.moveWheel(main, 1010) && !main.camera && main.mask == primary,
                        "below slop stays on the primary without sliding to another key");
                main.x = main.x0 + directions[direction][0]; main.y = main.y0 + directions[direction][1];
                check(view.moveWheel(main, 1050) && main.camera, "enabled primary starts camera in every direction");
                check(main.mask == primary && main.wheelBranch == -1 && main.wheelOwner == control,
                        "camera keeps the primary and wheel ownership without emitting a branch");
                check(view.rx != 0 || view.ry != 0, "real production swipe generates a right-stick axis");
                view.cfg.optional.camera[wheel] = false;
                main.x += 2;
                check(view.moveWheel(main, 1060) && main.camera && main.wheelBranch == -1,
                        "an active camera gesture retains ownership until release");
                view.releaseButtonCamera(main);
                check(!main.camera && !main.buttonCameraCandidate && !view.buttonCameraSwipe.owns(main.id)
                                && view.rx == 0 && view.ry == 0,
                        "production UP cleanup releases camera ownership and both axes");

                WheelBranchHoldTest original = new WheelBranchHoldTest();
                original.cfg.wheelEnabled[wheel] = true;
                original.cfg.wheelCombo[wheel][direction] = 1;
                main = original.mainFinger(0, control);
                main.x += directions[direction][0]; main.y += directions[direction][1];
                check(original.moveWheel(main, 1050) && !main.camera && main.wheelBranch == direction
                                && main.mask == (Controls.ZR | Controls.A),
                        "disabled or absent module preserves all four original drag-to-branch routes");
            }
        }
        for (boolean hold : new boolean[] {false, true}) {
            WheelBranchHoldTest together = new WheelBranchHoldTest();
            together.cfg.optional.camera[1] = true;
            together.cfg.hold[Ctl.X.ordinal()] = hold;
            Finger main = together.mainFinger(0, Ctl.X);
            main.x += 35;
            check(together.moveWheel(main, 1050) && main.camera, "main or latched main starts camera");
            Finger branch = together.branchFinger(1, 0);
            check(together.wheelTapDown(branch), "branches remain clickable while the primary turns the camera");
            check(main.wheelTapSelected && main.mask == 0 && !main.camera && !main.buttonCameraCandidate
                            && !together.buttonCameraSwipe.owns(main.id) && together.rx == 0 && together.ry == 0,
                    "branch DOWN immediately stops the primary camera and button");
            check(branch.mask == (Controls.ZR | Controls.A) && !together.latched[Ctl.X.ordinal()],
                    "branch output and tap-to-hold suppression remain unchanged");
            main.x += 40;
            together.moveWheel(main, 1100);
            check(main.mask == 0 && !main.camera, "suppressed primary cannot restart its camera after branch selection");
        }
        WheelBranchHoldTest multi = new WheelBranchHoldTest();
        multi.cfg.optional.camera[0] = multi.cfg.optional.camera[1] = true;
        Finger first = multi.mainFinger(0, Ctl.A), second = multi.mainFinger(1, Ctl.X);
        first.x += 35; second.x += 35;
        multi.moveWheel(first, 1050); multi.moveWheel(second, 1050);
        check(first.camera && !second.camera, "existing camera recognizer allows only one owner");
        multi.releaseButtonCamera(first);
        multi.moveWheel(second, 1080);
        check(second.camera, "another primary can turn the camera after its owner releases");
        multi.releaseButtonCamera(second);
        multi.editing = true;
        check(!multi.moveWheel(first, 1100), "layout editing bypasses runtime wheel gestures");
        first.wheelOwner = null;
        multi.editing = false;
        check(!multi.moveWheel(first, 1100), "ordinary keys and blank-area gestures keep their original path");
        System.out.println("Production wheel single-button camera routing checks passed.");
    }
    public static void main(String[] args) {
        long command = Controls.ZR | Controls.A;
        check(command == 0x201, "production button constants match Npad ZR+A");
        for (int[] screen : new int[][] {{1280, 720}, {1920, 1080}, {2560, 1440}}) {
            WheelBranchHoldTest edge = new WheelBranchHoldTest();
            edge.width = screen[0]; edge.height = screen[1];
            edge.centerX[2] = edge.width * .95f; edge.centerY[2] = edge.height * .21f;
            edge.radii[2] = edge.height * .06f;
            edge.cfg.wheelEnabled[1] = false; edge.cfg.wheelEnabled[2] = true;
            edge.cfg.wheelCombo[2][1] = 1;
            edge.primaryHit = Ctl.ZR;
            float[] slot = new float[3];
            RiseTouchWheel.slot(edge.cx(Ctl.ZR), edge.cy(Ctl.ZR), edge.radius(Ctl.ZR), 1,
                    edge.width, edge.height, 1, slot);
            check(RiseTouchWheel.contains(edge.cx(Ctl.ZR), edge.cy(Ctl.ZR), slot),
                    "default clamped right branch overlaps the ZR center");
            Finger main = edge.fingers[0]; main.id = 1;
            main.x = edge.cx(Ctl.ZR); main.y = edge.cy(Ctl.ZR);
            check(!edge.wheelTapDown(main), "retained branch must not steal ZR main-button DOWN");
            main.ctl = main.wheelOwner = Ctl.ZR;
            edge.press(main, true);
            check(main.mask == Controls.ZR, "ZR main emits ZR immediately on DOWN");
            main.id = -1; main.mask = 0;
            Finger branch = edge.fingers[1]; branch.id = 2;
            branch.x = slot[0]; branch.y = slot[1];
            check(edge.wheelTapDown(branch) && branch.mask == command,
                    "clamped branch center stays clickable even inside the main hit region");
            float boundary = edge.cx(Ctl.ZR) + (slot[0] - edge.cx(Ctl.ZR)) * edge.radius(Ctl.ZR)
                    / (edge.radius(Ctl.ZR) + slot[2]);
            branch.x = boundary - .25f;
            check(!edge.wheelTapDown(branch), "overlap nearer main is routed to main");
            branch.x = boundary + .25f;
            check(edge.wheelTapDown(branch), "overlap nearer branch is routed to branch");
        }
        WheelBranchHoldTest cross = new WheelBranchHoldTest();
        cross.cfg.wheelEnabled[2] = true;
        float[] overlap = new float[3];
        RiseTouchWheel.slot(cross.cx(Ctl.X), cross.cy(Ctl.X), cross.radius(Ctl.X), 0,
                cross.width, cross.height, 1, overlap);
        cross.centerX[2] = overlap[0]; cross.centerY[2] = overlap[1]; cross.primaryHit = Ctl.ZR;
        Finger center = cross.fingers[0]; center.id = 1; center.x = overlap[0]; center.y = overlap[1];
        check(!cross.wheelTapDown(center), "another wheel cannot steal a primary center, including equal-distance ties");
        WheelBranchHoldTest single = new WheelBranchHoldTest();
        Finger tap = single.branchFinger(0, 0);
        check(single.wheelTapDown(tap), "single pointer hits retained X branch");
        check(tap.mask == command, "ZR+A starts on DOWN rather than UP");
        check(tap.wheelTapOwner == Ctl.X && tap.wheelTapBranch == 0, "branch pointer stays owned");
        single.cfg.optional.retained = false;
        SystemClock.now += 500;
        check(tap.mask == command && single.wheelOpen(1), "single pointer holds beyond a short pulse and timeout");

        WheelBranchHoldTest together = new WheelBranchHoldTest();
        Finger owner = together.fingers[0];
        owner.id = 1; owner.ctl = owner.wheelOwner = Ctl.X; owner.mask = Controls.X;
        owner.wheelBranch = 1;
        together.latched[Ctl.X.ordinal()] = true;
        tap = together.branchFinger(1, 0);
        check(together.wheelTapDown(tap), "second pointer selects branch while X is down");
        check(owner.mask == 0 && owner.wheelTapSelected, "branch immediately suppresses the X owner");
        check(owner.wheelBranch == -1, "branch discards the owner's old drag selection");
        check(!together.latched[Ctl.X.ordinal()], "branch clears the owner's old tap-to-hold latch");
        check((owner.mask | tap.mask) == command, "combined fingers output only ZR+A");
        check(RiseTouchWheel.commandOrPrimary(Controls.X, 0, owner.wheelTapSelected) == 0,
                "selected owner stays suppressed after branch release");
        check(RiseTouchWheel.commandOrPrimary(Controls.X, Controls.Y, owner.wheelTapSelected) == 0,
                "selected owner cannot add another command on MOVE");

        for (boolean hold : new boolean[] {false, true}) {
            WheelBranchHoldTest reverse = new WheelBranchHoldTest();
            tap = reverse.branchFinger(0, 0);
            check(reverse.wheelTapDown(tap), "branch can start before its main-button pointer");
            owner = reverse.fingers[1];
            owner.id = 2; owner.ctl = owner.wheelOwner = Ctl.X;
            reverse.cfg.hold[Ctl.X.ordinal()] = hold;
            reverse.press(owner, true);
            check(owner.mask == 0 && owner.wheelTapSelected, "later main-button DOWN stays suppressed");
            check(!reverse.latched[Ctl.X.ordinal()], "suppressed DOWN cannot turn on a hold latch");
            reverse.press(owner, false);
            check((owner.mask | tap.mask) == command, "later main-button slide cannot contaminate ZR+A");
            check(!reverse.latched[Ctl.X.ordinal()], "suppressed slide keeps hold latch clear");
        }

        WheelBranchHoldTest empty = new WheelBranchHoldTest();
        empty.cfg.wheelCombo[1][0] = 0;
        check(!empty.wheelTapDown(empty.branchFinger(0, 0)), "empty branch emits nothing");
        check(empty.fingers[0].mask == 0, "empty branch leaves the pointer clear");
        WheelBranchHoldTest disabled = new WheelBranchHoldTest();
        disabled.cfg.wheelEnabled[1] = false;
        check(!disabled.wheelTapDown(disabled.branchFinger(0, 0)), "disabled wheel cannot catch a branch");
        WheelBranchHoldTest hidden = new WheelBranchHoldTest();
        hidden.visible = false;
        check(!hidden.wheelTapDown(hidden.branchFinger(0, 0)), "hidden owner cannot catch a branch");
        for (int branch = 0; branch < Controls.WHEEL_BUTTONS; branch++) {
            WheelBranchHoldTest geometry = new WheelBranchHoldTest();
            geometry.cfg.wheelCombo[1][branch] = 1;
            Finger point = geometry.branchFinger(0, branch);
            check(geometry.wheelBranchAt(1, point.x, point.y) == branch,
                    "branch hit uses the same slot geometry as drawing: " + branch);
        }
        System.out.println("Production wheel branch DOWN/hold/owner/geometry checks passed.");
        cameraRouting();
    }
}
'''
    for key, value in {"DECLARATIONS": declarations, "SIZES": sizes, "WHEEL_CONTROLS": wheel_controls,
                       "SCRATCH": scratch, "METHODS": methods}.items():
        harness = harness.replace("@" + key + "@", value)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/mhrise-wheel-141-20261204/branch-hold-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "WheelBranchHoldTest.java"
    source.write_text(harness, encoding="utf-8")
    wheel = run / "RiseTouchWheel.java"
    wheel.write_text((JAVA / "RiseTouchWheel.java").read_text(encoding="utf-8"), encoding="utf-8")
    camera = run / "RiseButtonCameraSwipe.java"
    camera.write_text((JAVA / "RiseButtonCameraSwipe.java").read_text(encoding="utf-8"), encoding="utf-8")
    subprocess.run([jdk_tool("javac"), "-encoding", "UTF-8", "--release", "11", "-d", str(run),
                    str(source), str(wheel), str(camera)], check=True)
    subprocess.run([jdk_tool("java"), "-cp", str(run), "io.github.iamwilmar.mhriseport.WheelBranchHoldTest"], check=True)


if __name__ == "__main__":
    main()
