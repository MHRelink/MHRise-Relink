package io.github.iamwilmar.mhriseport;

public final class RiseWheelRetentionTest {
    private static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    public static void main(String[] args) {
        RiseWheelRetention retention = new RiseWheelRetention();
        check(!retention.wheelOpen(0, 100), "initially closed");
        retention.wheelReleased(0, 100);
        check(retention.wheelOpen(0, 4099), "full four seconds");
        check(!retention.wheelOpen(0, 4100), "expires exactly");
        retention.wheelUsed(0, 3000);
        check(retention.wheelOpen(0, 6999), "branch tap renews timeout");
        retention.wheelReleased(1, 3100);
        check(retention.nextWheelExpiry(3200) == 7000, "earliest wheel timeout");
        retention.wheelOpened(0, 4000);
        check(!retention.wheelOpen(0, 4000), "held owner resets stale retained timer");
        check(retention.wheelOpen(1, 4000), "independent wheels");
        retention.reset();
        check(!retention.wheelOpen(1, 4000), "pause/cancel clears wheel");
        retention.wheelReleased(-1, 0); retention.wheelUsed(20, 0);
        check(retention.nextWheelExpiry(0) == Long.MAX_VALUE, "invalid wheels ignored");
        retention.setEnabled(false); retention.wheelReleased(0, 100);
        check(!retention.wheelOpen(0, 101), "disable restores close-on-release");
        RiseButtonPulse pulse = new RiseButtonPulse();
        retention.setEnabled(true); retention.wheelReleased(1, 100);
        pulse.add(Controls.ZR | Controls.A, 200);
        retention.wheelUsed(1, 200);
        check((pulse.buttons(200) & (Controls.ZR | Controls.A)) == (Controls.ZR | Controls.A), "single finger pulse survives owner release");
        check(retention.runButtons(true, RiseGameState.CAN_RUN, true, 1, 0, 0) == 0, "UI retention never holds input");
        System.out.println("Wheel retention tests passed");
    }
}
