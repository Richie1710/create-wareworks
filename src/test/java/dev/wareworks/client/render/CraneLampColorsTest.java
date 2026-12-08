package dev.wareworks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.crane.CraneLampState;

/** The colours, blink and turn of the crane's status lamp and Crane Beacon (issue #65, global constraints). */
class CraneLampColorsTest {
    private static final int BLUE = 0x3C44AA;
    private static final int DEFAULT_BEACON = 0xFFB000;
    private static final float EPSILON = 1.0E-3F;

    @Test
    void theStatusLampShowsTheStateColours() {
        assertEquals(0, CraneLampColors.statusColor(CraneLampState.DARK, 0L), "no power, no light");
        assertEquals(0x40FF40, CraneLampColors.statusColor(CraneLampState.READY, 0L));
        assertEquals(0xFFC000, CraneLampColors.statusColor(CraneLampState.WORKING, 0L));
        assertEquals(0xFF2020, CraneLampColors.statusColor(CraneLampState.FAULT, 0L));
        for (long time = 0; time < 40; time++) {
            assertEquals(0x40FF40, CraneLampColors.statusColor(CraneLampState.READY, time), "ready does not blink");
            assertEquals(0xFFC000, CraneLampColors.statusColor(CraneLampState.WORKING, time), "working does not blink");
            assertEquals(0, CraneLampColors.statusColor(CraneLampState.DARK, time), "dark stays dark");
        }
    }

    @Test
    void theFaultLampBlinksTenTicksOnAndTenOff() {
        for (long time = 0; time <= 9; time++)
            assertEquals(0xFF2020, CraneLampColors.statusColor(CraneLampState.FAULT, time), "on at " + time);
        for (long time = 10; time <= 19; time++)
            assertEquals(0, CraneLampColors.statusColor(CraneLampState.FAULT, time), "off at " + time);
        assertEquals(0xFF2020, CraneLampColors.statusColor(CraneLampState.FAULT, 20L), "on again at 20");
        assertEquals(0xFF2020, CraneLampColors.statusColor(CraneLampState.FAULT, 24_000_005L), "a late game time");
        assertEquals(0, CraneLampColors.statusColor(CraneLampState.FAULT, -5L), "a negative time is in the off half");
    }

    @Test
    void theBeaconShowsItsDyeAndRedWhenStuck() {
        assertEquals(BLUE, CraneLampColors.beaconColor(CraneLampState.WORKING, BLUE));
        assertEquals(DEFAULT_BEACON, CraneLampColors.beaconColor(CraneLampState.WORKING, DEFAULT_BEACON));
        assertEquals(0xFF2020, CraneLampColors.beaconColor(CraneLampState.FAULT, BLUE), "red regardless of the dye");
        assertEquals(0xFF2020, CraneLampColors.beaconColor(CraneLampState.FAULT, DEFAULT_BEACON));
        assertEquals(BLUE, CraneLampColors.beaconColor(CraneLampState.DARK, BLUE), "dark: its colour, unlit");
        assertFalse(CraneLampColors.beaconLit(CraneLampState.DARK));
        for (CraneLampState state : new CraneLampState[] {CraneLampState.READY, CraneLampState.WORKING,
                CraneLampState.FAULT})
            assertTrue(CraneLampColors.beaconLit(state), state + " glows");
    }

    @Test
    void aReadyBeaconGlowsAtFortyPercent() {
        assertEquals(0x664600, CraneLampColors.beaconColor(CraneLampState.READY, DEFAULT_BEACON),
                "0xFF * 40 % = 0x66, 0xB0 * 40 % = 0x46");
        assertEquals((0x3C * 40 / 100) << 16 | (0x44 * 40 / 100) << 8 | 0xAA * 40 / 100,
                CraneLampColors.beaconColor(CraneLampState.READY, BLUE));
        assertEquals(0x666666, CraneLampColors.beaconColor(CraneLampState.READY, 0xFFFFFF));
        assertEquals(0x666666, CraneLampColors.beaconColor(CraneLampState.READY, 0xFFFFFFFF), "alpha is ignored");
    }

    @Test
    void theBeaconTurnsEighteenDegreesPerTickOnlyWhileItWorksOrIsStuck() {
        for (CraneLampState state : new CraneLampState[] {CraneLampState.WORKING, CraneLampState.FAULT}) {
            assertEquals(0.0F, CraneLampColors.beaconAngle(state, 0, 0.0F), EPSILON);
            assertEquals(18.0F, CraneLampColors.beaconAngle(state, 1, 0.0F), EPSILON);
            assertEquals(9.0F, CraneLampColors.beaconAngle(state, 0, 0.5F), EPSILON, "partial ticks turn it smoothly");
            assertEquals(180.0F, CraneLampColors.beaconAngle(state, 10, 0.0F), EPSILON);
            assertEquals(18.0F, CraneLampColors.beaconAngle(state, 21, 0.0F), EPSILON, "one revolution per 20 ticks");
            float late = CraneLampColors.beaconAngle(state, 1_727_999L, 0.25F);
            assertTrue(late >= 0.0F && late < 360.0F, "stays in one revolution: " + late);
            assertEquals(CraneLampColors.beaconAngle(state, 19, 0.25F), late, EPSILON, "a whole tick count of any size");
            assertEquals(4.5F, CraneLampColors.beaconAngle(state, 1_000_000_000_000L, 0.25F), EPSILON);
            assertTrue(CraneLampColors.beamVisible(state), state + " throws the beam");
        }
        for (CraneLampState state : new CraneLampState[] {CraneLampState.READY, CraneLampState.DARK}) {
            float first = CraneLampColors.beaconAngle(state, 0, 0.0F);
            for (int time = 0; time < 40; time++)
                assertEquals(first, CraneLampColors.beaconAngle(state, time, 0.5F), EPSILON, state + " stands still");
            assertFalse(CraneLampColors.beamVisible(state), state + " throws no beam");
        }
    }
}
