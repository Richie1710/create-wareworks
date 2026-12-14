package dev.wareworks.core.crane;

import dev.wareworks.core.job.TankTrip;

/**
 * The fill level a crane's tank is <b>drawn</b> with while it pumps at a fluid bay or pours into a production station
 * (issue #70, ADR-093). Pure, so the renderer and the JUnit tests share one rule.
 * <p>
 * <b>The transfer happens at the end of the phase.</b> {@code CraneExecution} pumps or pours on the last tick of the
 * {@code PICK} or {@code DROP} phase, where an item crane picks or drops, so during the phase the synced amount is still
 * the one from before the transfer. The drawn level therefore rises from {@code savedMb} to {@code savedMb + jobMb}
 * while pumping and falls from {@code savedMb} to {@code savedMb - jobMb} while pouring, and the amount synced after the
 * transfer is exactly the animation's end value: no jump and nothing counted twice.
 */
public final class TankFillAnimation {
    private TankFillAnimation() {
    }

    /**
     * The millibuckets to draw.
     *
     * @param savedMb       what the tank holds as last synced (before the transfer while the phase runs)
     * @param jobMb         what the phase moves: the planned pump, or the held amount being poured
     * @param pumping       the crane is in the {@code PICK} phase of a pour trip
     * @param pouring       the crane is in the {@code DROP} phase of a pour trip
     * @param phaseTicks    ticks the phase has run
     * @param transferTicks ticks a transfer takes; 0 or less shows the end at once
     * @param partialTick   the frame's share of the next tick, 0..1
     * @return the amount, clamped to {@code 0..}{@link TankTrip#CRANE_TANK_MB}
     */
    public static int shownMb(int savedMb, int jobMb, boolean pumping, boolean pouring, int phaseTicks,
            int transferTicks, float partialTick) {
        double shown = savedMb;
        if (pumping != pouring) {
            double progress = transferTicks <= 0 ? 1.0
                    : Math.max(0.0, Math.min(1.0, (phaseTicks + (double) partialTick) / transferTicks));
            shown += (pumping ? 1.0 : -1.0) * jobMb * progress;
        }
        return (int) Math.max(0L, Math.min(TankTrip.CRANE_TANK_MB, Math.round(shown)));
    }
}
