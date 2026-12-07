package io.github.iamwilmar.mhriseport;

public final class PowerHudCalculationTest {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        require(RisePowerHudModule.estimateMilliwatts(-2_000_000, 4_000) == 8_000,
                "Discharge should be positive battery power");
        require(RisePowerHudModule.estimateMilliwatts(2_000_000, 4_000) == -8_000,
                "Charging should be negative battery power");
        require(RisePowerHudModule.estimateMilliwatts(Integer.MIN_VALUE, 4_000) == Integer.MIN_VALUE,
                "Unsupported current must remain unavailable");
        require(RisePowerHudModule.estimateMilliwatts(1_000_000, 0) == Integer.MIN_VALUE,
                "Missing voltage must remain unavailable");
    }
}
