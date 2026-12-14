package dev.wareworks.core.job;

/**
 * The sizes of the crane fluid tank route (issue #70, ADR-093): how much one pour trip carries and how much of a
 * station compartment's leftover fluid a new line may count as delivered. All amounts are millibuckets and never rounded
 * to buckets.
 */
public final class TankTrip {
    /** What one crane's tank holds. */
    public static final int CRANE_TANK_MB = 4000;
    /** What one of a production station's two tank compartments holds. */
    public static final int STATION_COMPARTMENT_MB = 2000;

    private TankTrip() {
    }

    /**
     * The millibuckets of one pour trip: the smallest of the crane tank, the room of the station's matching compartment,
     * the line's open remainder and the bay's fluid, clamped to {@code 0..}{@link #CRANE_TANK_MB}.
     *
     * @param stationRoomMb the compartment's free room net of the pours already on their way to it
     * @param lineOpenMb    what the line still needs net of what is in flight for it
     * @param bayFluidMb    the fluid the bay holds net of every reservation
     */
    public static int size(long stationRoomMb, long lineOpenMb, long bayFluidMb) {
        long size = Math.min(CRANE_TANK_MB, Math.min(stationRoomMb, Math.min(lineOpenMb, bayFluidMb)));
        return (int) Math.max(0L, size);
    }

    /**
     * How much of a compartment's fluid a new line of the same fluid may count as already delivered: what the
     * compartment holds beyond what the open lines were delivered and still have to use, clamped to
     * {@code 0..requiredMb}.
     *
     * @param compartmentMb          what the station's compartment holds of the fluid
     * @param deliveredToOpenLinesMb what pours delivered there for lines still open
     * @param requiredMb             what the new line needs
     */
    public static int residueCredit(long compartmentMb, long deliveredToOpenLinesMb, int requiredMb) {
        long residue = compartmentMb - Math.max(0L, deliveredToOpenLinesMb);
        return (int) Math.max(0L, Math.min(Math.max(0, requiredMb), residue));
    }
}
