package dev.wareworks.client.render;

import dev.wareworks.core.crane.CraneLampState;

/**
 * What the crane's status lamp and its Crane Beacon show for a {@link CraneLampState} (crane lights, issue #65). Pure
 * Java, so {@code CraneLampColorsTest} pins every colour, the blink and the turn without a client.
 * <p>
 * Colours are {@code 0xRRGGBB}. The status lamp is green when ready, yellow at work and red when stuck, blinking
 * {@value #BLINK_HALF_TICKS} ticks on and {@value #BLINK_HALF_TICKS} off by the renderer's animation ticks (Create's
 * {@code AnimationTickHolder}, the same clock as the beacon's turn, so a paused Ponder scene still blinks); it is off
 * (0) without power. The beacon turns once per {@value #TICKS_PER_TURN} ticks while the crane works or is stuck (red then,
 * whatever its dye), stands still and glows at {@value #READY_BRIGHTNESS_PERCENT} % of its colour when ready, and is
 * unlit in its own colour without power.
 */
public final class CraneLampColors {
    /** The status lamp of a ready crane. */
    public static final int GREEN = 0x40FF40;
    /** The status lamp of a working crane. */
    public static final int YELLOW = 0xFFC000;
    /** The status lamp and the beacon of a stuck crane. */
    public static final int RED = 0xFF2020;
    /** Ticks the red lamp is on, and then off. */
    public static final int BLINK_HALF_TICKS = 10;
    /** Ticks per full turn of a working beacon. */
    public static final int TICKS_PER_TURN = 20;
    /** How bright a ready beacon glows, in percent of its colour. */
    public static final int READY_BRIGHTNESS_PERCENT = 40;
    private static final float FULL_TURN_DEGREES = 360.0F;
    private static final int CHANNEL = 0xFF;
    private static final int PERCENT = 100;

    private CraneLampColors() {
    }

    /** The status lamp's colour at {@code ticks}, or 0 while it is off (no power, or the dark half of the blink). */
    public static int statusColor(CraneLampState state, long ticks) {
        return switch (state) {
            case DARK -> 0;
            case READY -> GREEN;
            case WORKING -> YELLOW;
            case FAULT -> Math.floorMod(ticks, 2L * BLINK_HALF_TICKS) < BLINK_HALF_TICKS ? RED : 0;
        };
    }

    /**
     * The colour the beacon's dome is drawn in for a beacon dyed {@code dyed}: red when stuck, dimmed when ready, its
     * own colour otherwise (unlit when {@link CraneLampState#DARK}, see {@link #beaconLit}).
     */
    public static int beaconColor(CraneLampState state, int dyed) {
        return switch (state) {
            case FAULT -> RED;
            case READY -> scaled(dyed & 0xFFFFFF, READY_BRIGHTNESS_PERCENT);
            case WORKING, DARK -> dyed & 0xFFFFFF;
        };
    }

    /** Whether the beacon glows at all: not without power, when it is drawn in the light of the world. */
    public static boolean beaconLit(CraneLampState state) {
        return state != CraneLampState.DARK;
    }

    /**
     * The beacon's turn in degrees ({@code 0..360}) at {@code ticks} whole ticks plus {@code partialTicks}: one
     * revolution per {@value #TICKS_PER_TURN} ticks while it turns, 0 otherwise. The whole ticks are reduced modulo one
     * revolution first, so a large tick count costs no float precision.
     */
    public static float beaconAngle(CraneLampState state, long ticks, float partialTicks) {
        if (!turns(state))
            return 0.0F;
        float degreesPerTick = FULL_TURN_DEGREES / TICKS_PER_TURN;
        float angle = (Math.floorMod(ticks, (long) TICKS_PER_TURN) + partialTicks) * degreesPerTick;
        angle %= FULL_TURN_DEGREES;
        return angle < 0.0F ? angle + FULL_TURN_DEGREES : angle;
    }

    /** Whether the beacon throws its turning beam: while it turns. */
    public static boolean beamVisible(CraneLampState state) {
        return turns(state);
    }

    private static boolean turns(CraneLampState state) {
        return state == CraneLampState.WORKING || state == CraneLampState.FAULT;
    }

    /** {@code rgb} with every channel at {@code percent} % (rounded down). */
    static int scaled(int rgb, int percent) {
        int red = ((rgb >> 16) & CHANNEL) * percent / PERCENT;
        int green = ((rgb >> 8) & CHANNEL) * percent / PERCENT;
        int blue = (rgb & CHANNEL) * percent / PERCENT;
        return red << 16 | green << 8 | blue;
    }
}
