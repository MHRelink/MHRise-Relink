package io.github.iamwilmar.mhriseport;

public final class RisePalamuteRideTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static void equal(long expected, long actual, String message) {
        if (expected != actual) throw new AssertionError(message + ": " + actual);
    }
    public static void main(String[] args) {
        int village = RiseGameState.VILLAGE | RiseGameState.CAN_RUN | RiseGameState.HUNT_HUD;
        int hunt = RiseGameState.CAN_RUN | RiseGameState.HUNT_HUD;
        RisePalamuteRide ride = new RisePalamuteRide();
        check(!RisePalamuteRide.canRide(hunt), "ride button is disabled during a hunt");
        check(!RisePalamuteRide.canRide(village | RiseGameState.MENU), "menus cannot start riding");
        check(!RisePalamuteRide.canRide(village | RiseGameState.ITEM_POUCH), "item pouch cannot start riding");
        check(!RisePalamuteRide.canRide(RiseGameState.VILLAGE), "drawn weapon cannot start riding");
        check(RisePalamuteRide.canRide(village), "ride button is available in the village");
        check(ride.tap(true, false, village), "one tap on the dedicated ride control requests a ride");
        check(!ride.tap(false, false, village) && !ride.tap(true, true, village),
                "cancel and drag do not request a ride");
        check(!ride.tap(true, false, hunt), "the dedicated ride button stays separate from hunt controls");

        equal(Controls.A, ride.interactionButtons(Controls.A, village, 10000), "village A still starts an interaction");
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 10099), "short interaction is preserved");
        equal(0, ride.interactionButtons(Controls.A, village, 10100), "held village A becomes released");
        equal(0, ride.interactionButtons(Controls.A, village, 12000), "continued hold cannot trigger riding");
        equal(Controls.B, ride.interactionButtons(Controls.A | Controls.B, village, 12001), "other touch bits are preserved");
        equal(0, ride.interactionButtons(0, village, 12010), "lifting A resets the interaction");
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 12020), "a second tap can interact again");
        equal(Controls.A, ride.interactionButtons(Controls.A, hunt, 15000), "hunt A is unchanged");
        equal(Controls.A, ride.interactionButtons(Controls.A, village | RiseGameState.MENU, 15001), "menu A is unchanged");
        ride.cancel();
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 16001), "cancellation resets interaction timing");
        System.out.println("Palamute ride module tests passed.");
    }
}
