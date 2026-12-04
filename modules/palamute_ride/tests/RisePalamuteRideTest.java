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
        check(ride.rideVisible(village, false), "sheathed village controls show the ride button");
        check(ride.rideVisible(hunt, false), "sheathed hunt controls show the ride button");
        check(!ride.rideVisible(0, false), "unknown state hides the ride button");
        equal(0, ride.rideButtons(true, 0), "unknown state cannot hold ride A");
        for (int state : new int[] {village, hunt}) {
            equal(Controls.A, ride.rideButtons(true, state), "dedicated ride button holds A");
            equal(Controls.A, ride.rideButtons(true, state), "continued hold preserves A");
            equal(0, ride.rideButtons(false, state), "lifting immediately releases ride A");
            equal(0, ride.rideButtons(false, state), "release has no automatic extension");
            int drawn = state & ~RiseGameState.CAN_RUN;
            check(!ride.rideVisible(drawn, false), "drawn weapon hides the ride button");
            equal(0, ride.rideButtons(true, drawn), "drawn weapon blocks ride A");
            for (int blocked : new int[] {RiseGameState.MENU, RiseGameState.ITEM_POUCH, RiseGameState.LOADING}) {
                int masked = state | blocked;
                check(!ride.rideVisible(masked, false), "blocked state hides the ride button");
                equal(0, ride.rideButtons(true, masked), "blocked state releases ride A");
                check(ride.rideVisible(masked, true), "editing keeps the ride button selectable");
            }
        }
        check(ride.rideVisible(0, true), "editing can position the button before game state is known");

        equal(Controls.A, ride.interactionButtons(Controls.A, village, 10000), "village A still starts an interaction");
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 10099), "short interaction is preserved");
        equal(0, ride.interactionButtons(Controls.A, village, 10100), "held village A becomes released");
        equal(0, ride.interactionButtons(Controls.A, village, 12000), "continued hold cannot trigger riding");
        equal(Controls.A, ride.rideButtons(true, village), "dedicated ride A bypasses the village interaction limit");
        equal(0, ride.rideButtons(false, village), "dedicated ride A still releases immediately");
        equal(Controls.B, ride.interactionButtons(Controls.A | Controls.B, village, 12001), "other touch bits are preserved");
        equal(0, ride.interactionButtons(0, village, 12010), "lifting A resets the interaction");
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 12020), "a second tap can interact again");
        equal(Controls.A, ride.interactionButtons(Controls.A, hunt, 15000), "hunt A is unchanged");
        equal(Controls.A, ride.interactionButtons(Controls.A, hunt, 15500), "held hunt A is unchanged");
        equal(Controls.A, ride.interactionButtons(Controls.A, village | RiseGameState.MENU, 15501), "menu A is unchanged");
        equal(Controls.A, ride.interactionButtons(Controls.A, village | RiseGameState.ITEM_POUCH, 15502), "pouch A is unchanged");
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 16000), "village interaction restarts after a menu");
        equal(0, ride.interactionButtons(Controls.A, village, 16100), "village interaction limit still applies");
        ride.reset();
        equal(Controls.A, ride.interactionButtons(Controls.A, village, 16101), "reset clears interaction timing");
        System.out.println("Palamute ride module tests passed.");
    }
}
