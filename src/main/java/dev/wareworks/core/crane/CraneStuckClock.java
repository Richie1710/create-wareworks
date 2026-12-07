package dev.wareworks.core.crane;

/** Counts ticks without progress and reports a crane as stuck after {@link #STUCK_TICKS}. Never saved. */
public final class CraneStuckClock {
    /** Consecutive counting ticks after which the crane is stuck. */
    public static final int STUCK_TICKS = 100;

    /** One tick's observations. */
    public record Input(boolean paused, boolean hasJob, CranePhase phase, boolean poseChanged, boolean trafficHeld,
            boolean delivered) {
    }

    private int count;

    /** Advances the clock by one tick; returns true when {@link #stuck()} changed. */
    public boolean tick(Input in) {
        boolean before = stuck();
        boolean counts = !in.delivered() && !in.paused()
                && ((in.hasJob() && in.phase().isMotion() && !in.poseChanged())
                        || in.phase() == CranePhase.HOLDING
                        || (in.phase() == CranePhase.REROUTE && !in.delivered())
                        || in.trafficHeld());
        if (counts) {
            if (count < STUCK_TICKS) {
                count++;
            }
        } else {
            count = 0;
        }
        return before != stuck();
    }

    /** Whether the count reached {@link #STUCK_TICKS}. */
    public boolean stuck() {
        return count >= STUCK_TICKS;
    }

    /** Resets the count. */
    public void reset() {
        count = 0;
    }
}
