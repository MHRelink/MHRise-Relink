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
        "private void press("))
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
        float x, y;
        long mask;
        Ctl ctl, wheelOwner, wheelTapOwner;
        boolean wheelTapSelected;
    }
    static final class Optional {
        boolean retained = true;
        int used = -1;
        boolean wheelOpen(int wheel, long now) { return retained; }
        void wheelUsed(int wheel, long now) { used = wheel; }
    }
    static final class Config {
        final boolean[] wheelEnabled = new boolean[Controls.WHEELS];
        final int[][] wheelCombo = new int[Controls.WHEELS][Controls.WHEEL_BUTTONS];
        final long[] combo = new long[Controls.COMBOS];
        final boolean[] hold = new boolean[Ctl.values().length];
        final Optional optional = new Optional();
        Optional optional() { return optional; }
        long buttons(Ctl control) { return control == Ctl.X ? Controls.X : control == Ctl.A ? Controls.A : 0; }
    }
    static final class Host { int ticks; void tick() { ticks++; } }
    @WHEEL_CONTROLS@
    final Config cfg = new Config();
    final Finger[] fingers = {new Finger(), new Finger()};
    final boolean[] latched = new boolean[Ctl.values().length];
    final long[] wheelOpenedAt = {0, 0, 0};
    final float[] @SCRATCH@ = new float[3];
    final Host host = new Host();
    boolean visible = true;
    WheelBranchHoldTest() {
        cfg.wheelEnabled[1] = true;
        cfg.combo[0] = Controls.ZR | Controls.A;
        cfg.wheelCombo[1][0] = 1;
    }
    boolean active(Ctl control) { return visible; }
    float cx(Ctl control) { return control == Ctl.X ? 300 : control == Ctl.A ? 100 : 500; }
    float cy(Ctl control) { return 200; }
    float radius(Ctl control) { return 40; }
    int getWidth() { return 600; }
    int getHeight() { return 400; }
    void scheduleWheelExpiry() {}
    void invalidate() {}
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
    static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        long command = Controls.ZR | Controls.A;
        check(command == 0x201, "production button constants match Npad ZR+A");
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
    }
}
'''
    for key, value in {"DECLARATIONS": declarations, "SIZES": sizes, "WHEEL_CONTROLS": wheel_controls,
                       "SCRATCH": scratch, "METHODS": methods}.items():
        harness = harness.replace("@" + key + "@", value)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("D:/Temp/Codex/mhrise-wheel-141-20261204/branch-hold-test")
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "WheelBranchHoldTest.java"
    source.write_text(harness, encoding="utf-8")
    wheel = run / "RiseTouchWheel.java"
    wheel.write_text((JAVA / "RiseTouchWheel.java").read_text(encoding="utf-8"), encoding="utf-8")
    subprocess.run([jdk_tool("javac"), "-encoding", "UTF-8", "--release", "11", "-d", str(run),
                    str(source), str(wheel)], check=True)
    subprocess.run([jdk_tool("java"), "-cp", str(run), "io.github.iamwilmar.mhriseport.WheelBranchHoldTest"], check=True)


if __name__ == "__main__":
    main()
