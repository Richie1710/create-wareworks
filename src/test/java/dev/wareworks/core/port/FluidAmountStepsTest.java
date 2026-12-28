package dev.wareworks.core.port;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link FluidAmountSteps}: the fluid output's amount board (issue #77, ADR-094). */
class FluidAmountStepsTest {
    @Test
    void defaultIsOneBucket() {
        assertArrayEquals(new int[] {2, 10}, FluidAmountSteps.settingsOf(FluidAmountSteps.DEFAULT_MB));
        assertEquals(1000, FluidAmountSteps.mbOf(2, 10));
    }

    @Test
    void everyRowMapsBack() {
        assertEquals(7, FluidAmountSteps.mbOf(0, 7));
        assertEquals(250, FluidAmountSteps.mbOf(1, 10));
        assertEquals(4000, FluidAmountSteps.mbOf(2, 40));
        assertEquals(1, FluidAmountSteps.mbOf(0, 0), "column 0 counts as 1");
        for (int row = 0; row < FluidAmountSteps.ROW_MULTIPLIERS.length; row++) {
            for (int column = 1; column <= FluidAmountSteps.MAX_COLUMN; column++) {
                int mb = FluidAmountSteps.mbOf(row, column);
                int[] cell = FluidAmountSteps.settingsOf(mb);
                assertEquals(mb, FluidAmountSteps.mbOf(cell[0], cell[1]), row + "/" + column);
            }
        }
    }

    @Test
    void unalignedValuesShowOnRowZero() {
        assertEquals(0, FluidAmountSteps.settingsOf(1013)[0]);
        assertEquals(FluidAmountSteps.MAX_COLUMN, FluidAmountSteps.settingsOf(1013)[1]);
        assertArrayEquals(new int[] {1, 10}, FluidAmountSteps.settingsOf(250));
    }

    @Test
    void clamped() {
        assertEquals(4000, FluidAmountSteps.mbOf(2, 41));
        assertEquals(1, FluidAmountSteps.mbOf(0, -3));
        assertArrayEquals(new int[] {2, 40}, FluidAmountSteps.settingsOf(9999));
        assertArrayEquals(new int[] {0, 1}, FluidAmountSteps.settingsOf(0));
    }
}
