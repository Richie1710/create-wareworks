package dev.wareworks.core.production;

/**
 * The room a new fluid order may plan into (issue #82, ADR-096): what the bays can still take of the fluid, less what
 * the warehouse already expects to land there. A bay's room counts only what is in it and what a crane is carrying to
 * it; fluid that open fluid orders still owe and fluid that waits in a Fluid Intake with no collect trip planned yet
 * would land in the same room. Without taking them off, two clicks could each plan the whole room, and the second
 * order's fluid would wait at the intake with no bay to go to.
 * <p>
 * Neither part can tell which order an intake's fluid belongs to, so both are taken off in full: a made fluid that is
 * already in an intake counts twice until its collect trip is planned. That only ever refuses a plan, never strands
 * fluid.
 */
public final class MadeFluidRoom {
    private MadeFluidRoom() {
    }

    /**
     * @param bayRoomMb        what the bays still take of the fluid, less what cranes carry to them; at least 0
     * @param keeperHeadroomMb what a stock keeper's maximum still lets in; {@link Long#MAX_VALUE} without one
     * @param outstandingMb    what open fluid orders still expect to be produced of the fluid
     * @param atIntakesMb      what the Fluid Intakes hold of the fluid that no collect trip has been planned for
     * @return the millibuckets a new order may make, at least 0
     */
    public static long roomMb(long bayRoomMb, long keeperHeadroomMb, long outstandingMb, long atIntakesMb) {
        long room = Math.min(Math.max(0L, bayRoomMb), Math.max(0L, keeperHeadroomMb));
        long expected = Math.max(0L, outstandingMb);
        expected = expected > Long.MAX_VALUE - Math.max(0L, atIntakesMb) ? Long.MAX_VALUE
                : expected + Math.max(0L, atIntakesMb);
        return Math.max(0L, room - expected);
    }
}
