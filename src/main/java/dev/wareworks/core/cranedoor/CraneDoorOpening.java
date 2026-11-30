package dev.wareworks.core.cranedoor;

import java.util.List;

/**
 * How far open a crane door stack looks (design §5.3). Pure functions: the door is always a closed block for the
 * game, so nothing here is saved or sent.
 * <p>
 * {@link #required} is the fixed rule (a crane on the door's line within one block means fully open) and is computed
 * every frame from the exact drawn position. {@link #desired} adds a look-ahead so the door has rolled up before the
 * rule needs it, and {@link #displayed} never shows the door less open than {@link #required}.
 */
public final class CraneDoorOpening {
    /** Along-axis distance in blocks up to which a crane on the line means a fully open door. */
    public static final double FULL_OPEN_DISTANCE = 1.0;
    /** Tolerance against floating point rounding of a crane standing on a neighbour cell's centre. */
    public static final double EPSILON = 1e-6;
    /** Half width of the door's line across the travel axis. */
    public static final double LINE_HALF_WIDTH = 0.5;
    /** Client ticks a closed door takes to open fully. */
    public static final int OPEN_TICKS = 8;
    /** Client ticks an open door takes to close fully. */
    public static final int CLOSE_TICKS = 12;
    /** Smallest look-ahead of an approaching crane, in blocks. */
    public static final double MIN_LEAD_BLOCKS = 1.0;
    /** Along-axis distance within which a crane's mast height is remembered for the height warning. */
    public static final double MAST_MEMO_DISTANCE = 2.0;

    private CraneDoorOpening() {
    }

    /** The crane is on the door's line: within half a block across and its mast column meets the stack. */
    static boolean onLine(DoorCrane crane, int stackHeight) {
        return Math.abs(crane.across()) < LINE_HALF_WIDTH && crane.base() <= stackHeight - 1
                && crane.base() + crane.mastHeight() >= 0;
    }

    /** {@code 1.0} if a crane on the line is within {@link #FULL_OPEN_DISTANCE}, else {@code 0.0}. */
    public static double required(List<DoorCrane> cranes, int stackHeight) {
        if (stackHeight < 1)
            return 0.0;
        for (DoorCrane crane : cranes)
            if (onLine(crane, stackHeight) && Math.abs(crane.along()) <= FULL_OPEN_DISTANCE + EPSILON)
                return 1.0;
        return 0.0;
    }

    /**
     * {@link #required}, or {@code 1.0} for a crane on the line approaching the door within its look-ahead. A crane
     * crossing the door cell sideways (a side branch, which the goggles warn about) gets no lead and the door jumps
     * open; the design accepts that.
     */
    public static double desired(List<DoorCrane> cranes, int stackHeight) {
        if (stackHeight < 1)
            return 0.0;
        if (required(cranes, stackHeight) >= 1.0)
            return 1.0;
        for (DoorCrane crane : cranes) {
            if (!onLine(crane, stackHeight) || !(crane.along() * crane.alongVelocity() < 0))
                continue;
            double lead = Math.max(MIN_LEAD_BLOCKS, Math.abs(crane.alongVelocity()) * OPEN_TICKS);
            if (Math.abs(crane.along()) <= FULL_OPEN_DISTANCE + EPSILON + lead)
                return 1.0;
        }
        return 0.0;
    }

    /** One client tick of the animation towards {@code desired}: up by 1/OPEN_TICKS, down by 1/CLOSE_TICKS. */
    public static double step(double animated, double desired) {
        double next;
        if (animated < desired)
            next = Math.min(desired, animated + 1.0 / OPEN_TICKS);
        else if (animated > desired)
            next = Math.max(desired, animated - 1.0 / CLOSE_TICKS);
        else
            next = animated;
        return Math.max(0.0, Math.min(1.0, next));
    }

    /** What the renderer draws: never less open than the rule requires this frame. */
    public static double displayed(double animatedThisFrame, double requiredThisFrame) {
        return Math.max(animatedThisFrame, requiredThisFrame);
    }

    /** Stack height that reaches the mast top: rail cell counted for a sill, one less over a plain rail. */
    public static int neededHeight(DoorCrane crane) {
        return crane.base() + crane.mastHeight() + 1;
    }

    /** The client's memo for the height warning: the highest need of any crane on the line near the door. */
    public static int highestNeed(List<DoorCrane> cranes, int stackHeight, int remembered) {
        if (stackHeight < 1)
            return remembered;
        int highest = remembered;
        for (DoorCrane crane : cranes)
            if (onLine(crane, stackHeight) && Math.abs(crane.along()) <= MAST_MEMO_DISTANCE)
                highest = Math.max(highest, neededHeight(crane));
        return highest;
    }
}
