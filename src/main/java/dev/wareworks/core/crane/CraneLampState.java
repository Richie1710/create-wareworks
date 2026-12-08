package dev.wareworks.core.crane;

/** What a crane's status lamp shows. */
public enum CraneLampState {
    /** The lamp is off: the crane has no power. */
    DARK,
    /** The crane is powered, idle and at its target. */
    READY,
    /** The crane has a job, is in a working phase or is driving to its target. */
    WORKING,
    /** A fault: overstressed, chunk not loaded, stuck or stranded. */
    FAULT
}
