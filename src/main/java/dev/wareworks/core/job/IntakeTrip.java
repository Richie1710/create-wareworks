package dev.wareworks.core.job;

/**
 * The sizes of an <b>intake collect trip</b> (issue #77, ADR-094): how much a crane with a fluid tank may plan to take
 * out of a fluid intake's buffer, and how much it really pumps there. All amounts are millibuckets and never rounded to
 * buckets.
 */
public final class IntakeTrip {
    /** What a fluid intake's buffer holds: one crane tank. */
    public static final int BUFFER_MB = TankTrip.CRANE_TANK_MB;

    private IntakeTrip() {
    }

    /**
     * The planned ceiling of one collect (or reclaim) trip: the smallest of the buffer size, the crane tank's room for the
     * fluid, the target bay's room net of what is already on its way there, and the keeper headroom for the fluid,
     * clamped to {@code 0..}{@link #BUFFER_MB}.
     *
     * @param craneRoomMb       the crane tank's room for the fluid
     * @param bayRoomMb         the target bay's room net of the fluid inbound to it
     * @param keeperHeadroomMb  how much more of the fluid a stock rule's maximum allows; {@link Long#MAX_VALUE} without
     *                          a maximum, and always for a reclaim
     */
    public static int ceiling(long craneRoomMb, long bayRoomMb, long keeperHeadroomMb) {
        long ceiling = Math.min(BUFFER_MB, Math.min(craneRoomMb, Math.min(bayRoomMb, keeperHeadroomMb)));
        return (int) Math.max(0L, ceiling);
    }

    /**
     * What the crane really pumps at the intake: what the buffer holds now, up to the planned ceiling and the tank's
     * room. A partial pick is allowed; 0 means the buffer is empty (or holds another fluid) and the pick yields nothing.
     *
     * @param presentMb   what the buffer holds of the job's fluid right now
     * @param ceilingMb   the job's planned ceiling
     * @param craneRoomMb the crane tank's room for the fluid
     */
    public static int pumpAmount(long presentMb, int ceilingMb, long craneRoomMb) {
        long amount = Math.min(presentMb, Math.min(ceilingMb, craneRoomMb));
        return (int) Math.max(0L, amount);
    }
}
