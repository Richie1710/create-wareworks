package dev.wareworks.client.render;

/**
 * The timing of the fluid filling station's fill cycle as the client draws it (ADR-095 R8), kept apart from the
 * renderer so it can be tested without a game.
 * <p>
 * A crane's pour fills its containers on the server in one call; the station then sends one fill record (the game time
 * of the pour, how many containers it filled, one empty and one filled container, the fluid). The client plays that
 * record back with no ticker of its own: {@code count} cycles of {@value #CYCLE_TICKS} ticks from the pour, each with
 * the empty container under a stream for ticks 0 to {@value #STREAM_TICKS} - 1 and the filled one for the rest, like a
 * Spout's cycle ({@code SpoutBlockEntity#FILLING_TIME}). Outside that window the input slot's next container stands on
 * the grate, or nothing when the slot is empty. Since the frame is a function of the game time alone, a missed or late
 * packet never leaves a stream running.
 * <p>
 * The item type is a parameter, so the timing never touches an item stack.
 */
public final class FillAnimation {
    /** Ticks of one container's cycle, a Spout's filling time. */
    public static final int CYCLE_TICKS = 20;
    /** Ticks of each cycle the stream runs into the empty container; the filled one shows for the rest. */
    public static final int STREAM_TICKS = 15;
    /** The stream's widest point in model pixels, a Spout's stream. */
    public static final float STREAM_MAX_WIDTH_PX = 1.0F;

    private FillAnimation() {
    }

    /**
     * What stands on the grate at one moment.
     *
     * @param shown           the container drawn, {@code null} or an empty stack for none
     * @param streaming       whether the stream runs into it
     * @param streamProgress  how far the stream is through its {@value #STREAM_TICKS} ticks, 0 to below 1; 0 when
     *                        no stream runs
     * @param <T>             the item type
     */
    public record Frame<T>(T shown, boolean streaming, float streamProgress) {
    }

    /** How long the playback of {@code count} filled containers lasts, in ticks. */
    public static long durationTicks(int count) {
        return count <= 0 ? 0L : (long) count * CYCLE_TICKS;
    }

    /**
     * The frame at {@code gameTime} plus {@code partialTick} for a fill of {@code count} containers at {@code start}.
     *
     * @param start       the game time of the pour
     * @param count       containers it filled
     * @param emptyItem   one container as it went in
     * @param filledItem  one container as it came out
     * @param input       the input slot's next container, shown outside the playback ({@code null} or empty for none)
     * @param gameTime    the client's game time
     * @param partialTick the frame's partial tick
     */
    public static <T> Frame<T> frame(long start, int count, T emptyItem, T filledItem, T input, long gameTime,
                                     float partialTick) {
        long ticks = gameTime - start;
        if (count <= 0 || ticks < 0L || ticks >= durationTicks(count))
            return new Frame<>(input, false, 0.0F);
        float inCycle = (float) (ticks % CYCLE_TICKS) + partialTick;
        if (inCycle < STREAM_TICKS)
            return new Frame<>(emptyItem, true, inCycle / STREAM_TICKS);
        return new Frame<>(filledItem, false, 0.0F);
    }

    /**
     * The stream's width at {@code progress}, in model pixels: it swells from nothing to {@value #STREAM_MAX_WIDTH_PX}
     * px half way and thins out again, the curve of Create's {@code SpoutRenderer}. Nothing outside 0..1.
     */
    public static float streamWidthPx(float progress) {
        if (progress <= 0.0F || progress >= 1.0F)
            return 0.0F;
        float centred = 2.0F * progress - 1.0F;
        return STREAM_MAX_WIDTH_PX * (1.0F - centred * centred);
    }
}
