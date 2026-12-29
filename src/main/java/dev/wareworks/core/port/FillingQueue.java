package dev.wareworks.core.port;

import dev.wareworks.core.job.TankTrip;

/**
 * One input stack of a fluid filling station (ADR-095): identical empty containers, each needing {@code needMb} of the
 * selected fluid, and room for {@code outputRoom} filled ones in the output slot.
 * <p>
 * A station never fills part of a container: a pour fills whole containers in queue order and nothing is left over.
 * What the station owes is therefore a whole number of containers, at most one crane tank
 * ({@link TankTrip#CRANE_TANK_MB}), so one trip serves it. A container that needs more than one tank, or cannot take the
 * fluid at all ({@code needMb <= 0}, e.g. {@code -1} for "not fillable"), owes nothing and fills nothing.
 *
 * @param needMb     millibuckets one container takes, or {@code -1} (or {@code 0}) when it cannot take the fluid
 * @param count      empty containers in the input slot
 * @param outputRoom filled containers the output slot can still take
 */
public record FillingQueue(int needMb, int count, int outputRoom) {
    /** The largest need a container may have: one crane tank. */
    public static final int MAX_NEED_MB = TankTrip.CRANE_TANK_MB;

    /** Whether one container can be filled at all from one crane tank. */
    public boolean fillableContainer() {
        return needMb > 0 && needMb <= MAX_NEED_MB;
    }

    /** The most containers one trip may fill: bounded by the queue, the output room and one crane tank. */
    private int maxContainers() {
        if (!fillableContainer())
            return 0;
        return Math.max(0, Math.min(Math.min(count, outputRoom), MAX_NEED_MB / needMb));
    }

    /** What the station owes: the whole needs of as many containers as one trip may fill. */
    public int demandMb() {
        return needMb * maxContainers();
    }

    /** How many whole containers {@code mb} fills, capped like {@link #demandMb()}; 0 for no or negative fluid. */
    public int fillable(int mb) {
        if (mb <= 0 || !fillableContainer())
            return 0;
        return Math.min(mb / needMb, maxContainers());
    }

    /** Whether a crane holding {@code heldMb} can fill at least the first queued container. */
    public boolean fits(int heldMb) {
        return fillable(heldMb) > 0;
    }
}
