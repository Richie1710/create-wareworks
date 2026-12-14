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
    /**
     * {@link #pouredMb}'s room while the server has sent no preview of the pour (its target could not be asked yet):
     * the level holds until the preview arrives ({@link #startsPourLate}).
     */
    public static final int UNKNOWN_ROOM = -1;

    private TankFillAnimation() {
    }

    /**
     * The millibuckets a pour really moves, the {@code jobMb} to pass to {@link #shownMb} while pouring: the pour puts
     * in what fits and keeps the rest ({@code CraneExecution#performPour}), so a station with room for 200 of 750 lowers
     * the drawn level by 200, not by 750, and the level never jumps back up when the 550 left are synced.
     *
     * @param heldMb what the tank holds before the pour
     * @param roomMb what the target takes of the fluid, or {@link #UNKNOWN_ROOM} (any negative value): nothing yet
     */
    public static int pouredMb(int heldMb, int roomMb) {
        return roomMb < 0 ? 0 : Math.min(Math.max(0, heldMb), roomMb);
    }

    /**
     * Whether a client packet brings the first preview of a pour whose phase is already running: in the {@code DROP}
     * phase, when the client had none. The server sends the phase without one when it could not ask the target on the
     * phase's first tick; the level then holds, and once the preview arrives the pour runs from where the level stood
     * over the ticks the phase has left ({@link #shownMb(int, int, boolean, boolean, int, int, int, float)} with the
     * phase's ticks at that packet as {@code startTicks}), so it neither jumps down at the start nor at the end, where
     * the server still pours on the phase's last tick. (A phase change starts the phase's clock by itself.)
     *
     * @param dropPhase       the crane is in the {@code DROP} phase after the packet
     * @param previousPreview the preview the client had, or {@link #UNKNOWN_ROOM}
     * @param preview         the packet's preview, or {@link #UNKNOWN_ROOM}
     */
    public static boolean startsPourLate(boolean dropPhase, int previousPreview, int preview) {
        return dropPhase && previousPreview < 0 && preview >= 0;
    }

    /**
     * The millibuckets to draw, for a transfer that runs over the whole phase.
     *
     * @see #shownMb(int, int, boolean, boolean, int, int, int, float)
     */
    public static int shownMb(int savedMb, int jobMb, boolean pumping, boolean pouring, int phaseTicks,
            int transferTicks, float partialTick) {
        return shownMb(savedMb, jobMb, pumping, pouring, phaseTicks, 0, transferTicks, partialTick);
    }

    /**
     * The millibuckets to draw.
     *
     * @param savedMb       what the tank holds as last synced (before the transfer while the phase runs)
     * @param jobMb         what the phase moves: the planned pump, or what the pour moves ({@link #pouredMb})
     * @param pumping       the crane is in the {@code PICK} phase of a pour trip
     * @param pouring       the crane is in the {@code DROP} phase of a pour trip
     * @param phaseTicks    ticks the phase has run
     * @param startTicks    the phase's ticks when the drawn transfer began: 0, or later for a pour whose preview came
     *                      late ({@link #startsPourLate}); the transfer still ends with the phase
     * @param transferTicks ticks a transfer takes; 0 or less shows the end at once
     * @param partialTick   the frame's share of the next tick, 0..1
     * @return the amount, clamped to {@code 0..}{@link TankTrip#CRANE_TANK_MB}
     */
    public static int shownMb(int savedMb, int jobMb, boolean pumping, boolean pouring, int phaseTicks,
            int startTicks, int transferTicks, float partialTick) {
        double shown = savedMb;
        if (pumping != pouring) {
            int start = Math.max(0, startTicks);
            int span = transferTicks - start;
            double progress = span <= 0 ? 1.0
                    : Math.max(0.0, Math.min(1.0, (phaseTicks - start + (double) partialTick) / span));
            shown += (pumping ? 1.0 : -1.0) * jobMb * progress;
        }
        return (int) Math.max(0L, Math.min(TankTrip.CRANE_TANK_MB, Math.round(shown)));
    }
}
