package dev.wareworks.core.port;

import dev.wareworks.core.job.TankTrip;

/**
 * One input stack of a fluid filling station (ADR-095): identical empty containers, each needing {@code needMb} of the
 * selected fluid, and room for {@code outputRoom} filled ones in the output slot.
 * <p>
 * <b>Whole containers.</b> A pour fills whole containers in queue order and nothing is left over. What the station owes
 * is then a whole number of containers, at most one crane tank ({@link TankTrip#CRANE_TANK_MB}), so one trip serves
 * it. A container that cannot take the fluid at all ({@code needMb <= 0}, e.g. {@code -1} for "not fillable") owes
 * nothing and fills nothing, and so does a whole container that needs more than one tank.
 * <p>
 * <b>Tank items</b> ({@code tankItem}, ADR-095 D5 amendment): a container that needs more than one crane tank and takes
 * any partial amount (a jetpack, a portable tank) is filled over several trips. {@code needMb} is then its remaining
 * room, the queue holds exactly one of it (a slot holding more owes nothing), and each pour puts any amount up to one
 * tank into that one item, which stays in the input slot until its remaining room is at most one tank: from then on it
 * is an ordinary whole container again. What it owes is {@code min(one tank, needMb)} while the output has room for
 * the one filled item at the end; any amount above 0 serves it, so its portion is 1.
 *
 * @param needMb     millibuckets one container takes (for a tank item its remaining room), or {@code -1} (or
 *                   {@code 0}) when it cannot take the fluid
 * @param count      empty containers in the input slot
 * @param outputRoom filled containers the output slot can still take
 * @param tankItem   whether the input holds a tank item filled over several trips
 */
public record FillingQueue(int needMb, int count, int outputRoom, boolean tankItem) {
    /** The largest need a whole container may have: one crane tank. */
    public static final int MAX_NEED_MB = TankTrip.CRANE_TANK_MB;

    /** A queue of whole containers. */
    public FillingQueue(int needMb, int count, int outputRoom) {
        this(needMb, count, outputRoom, false);
    }

    /** A queue holding one tank item with {@code roomMb} of room left for the selected fluid. */
    public static FillingQueue tankItem(int roomMb, int count, int outputRoom) {
        return new FillingQueue(roomMb, count, outputRoom, true);
    }

    /**
     * Whether the queued container can be filled at all: a whole container from one crane tank, or a tank item (which
     * needs more than one tank by definition) over several.
     */
    public boolean fillableContainer() {
        if (tankItem)
            return needMb > MAX_NEED_MB;
        return needMb > 0 && needMb <= MAX_NEED_MB;
    }

    /** The most whole containers one trip may fill: bounded by the queue, the output room and one crane tank. */
    private int maxContainers() {
        if (!fillableContainer())
            return 0;
        if (tankItem)
            return count == 1 && outputRoom >= 1 ? 1 : 0;
        return Math.max(0, Math.min(Math.min(count, outputRoom), MAX_NEED_MB / needMb));
    }

    /**
     * What the station owes: the whole needs of as many containers as one trip may fill, or for a tank item up to one
     * crane tank of its remaining room.
     */
    public int demandMb() {
        if (tankItem)
            return maxContainers() > 0 ? Math.min(MAX_NEED_MB, needMb) : 0;
        return needMb * maxContainers();
    }

    /**
     * How many containers a pour of {@code mb} fills (whole containers, capped like {@link #demandMb()}), or for a tank
     * item 1 while it takes any of {@code mb}; 0 for no or negative fluid.
     */
    public int fillable(int mb) {
        if (mb <= 0 || !fillableContainer())
            return 0;
        if (tankItem)
            return maxContainers();
        return Math.min(mb / needMb, maxContainers());
    }

    /**
     * Millibuckets a pour of {@code mb} puts into the queue: the whole needs of the containers it fills, or for a tank
     * item all of it up to what is owed. A crane keeps the rest.
     */
    public int pourMb(int mb) {
        if (mb <= 0)
            return 0;
        if (tankItem)
            return Math.min(mb, demandMb());
        return fillable(mb) * needMb;
    }

    /** Whether a crane holding {@code heldMb} can put anything in: fill the first queued container, or any of a tank item. */
    public boolean fits(int heldMb) {
        return pourMb(heldMb) > 0;
    }

    /**
     * The unit a trip must come in: one container's need for whole containers (a trip of less, or not a multiple of it,
     * would be refused at the station), 1 for a tank item (any amount serves) and while nothing is fillable.
     */
    public int portionMb() {
        return !tankItem && fillableContainer() ? needMb : 1;
    }
}
