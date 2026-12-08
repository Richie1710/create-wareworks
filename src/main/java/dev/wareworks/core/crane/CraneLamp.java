package dev.wareworks.core.crane;

/** Decides the lamp state of a crane from plain flags (no Minecraft types). */
public final class CraneLamp {
    private CraneLamp() {
    }

    /** The crane's power situation, mapped by the caller from its pause reason. */
    public enum Power {
        /** Running normally. */
        RUNNING,
        /** No rotation or a zero speed factor: the lamp is off. */
        NO_POWER,
        /** Overstressed or chunk not loaded. */
        FAULT
    }

    /**
     * The lamp state: DARK without power, then FAULT (power fault, stuck or stranded), then WORKING (a job, a phase
     * other than IDLE, or not at the target), else READY.
     */
    public static CraneLampState of(Power power, boolean stuck, boolean stranded, boolean hasJob, CranePhase phase,
            boolean atTarget) {
        if (power == Power.NO_POWER) {
            return CraneLampState.DARK;
        }
        if (power == Power.FAULT || stuck || stranded) {
            return CraneLampState.FAULT;
        }
        if (hasJob || phase != CranePhase.IDLE || !atTarget) {
            return CraneLampState.WORKING;
        }
        return CraneLampState.READY;
    }
}
