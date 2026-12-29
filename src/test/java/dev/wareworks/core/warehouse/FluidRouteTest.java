package dev.wareworks.core.warehouse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;

/** {@link FluidRoute#forNewLine}: the route rule of a new fluid line (issue #70, issue #82). */
class FluidRouteTest {
    @Test
    void stockATankCraneReachesGoesByTank() {
        assertEquals(FluidRoute.TANK, FluidRoute.forNewLine(true, true, false, () -> false));
        assertEquals(FluidRoute.TANK, FluidRoute.forNewLine(true, true, true, () -> false));
    }

    @Test
    void madeFluidWithoutStockGoesByTankWhenATankCraneCanPourIt() {
        assertEquals(FluidRoute.TANK, FluidRoute.forNewLine(false, false, true, () -> true));
        assertEquals(FluidRoute.BUCKET, FluidRoute.forNewLine(false, false, true, () -> false));
    }

    @Test
    void fluidNoPatternMakesKeepsTheStockRule() {
        AtomicBoolean asked = new AtomicBoolean();
        assertEquals(FluidRoute.BUCKET, FluidRoute.forNewLine(false, false, false, () -> {
            asked.set(true);
            return true;
        }));
        assertFalse(asked.get(), "the made-fluid reach is not asked for a fluid no pattern makes");
    }

    /**
     * Review fix: lava in a bay no tank crane reaches, a lava pattern, and a tank crane that reaches the station and an
     * empty bay. The planner counts that stock and makes no lava, so a tank line would owe fluid no tank crane can pump;
     * the line stays a bucket line, which a crane without a tank can fill there.
     */
    @Test
    void stockOutOfTankReachStaysBucketEvenWhenTheFluidIsMade() {
        assertEquals(FluidRoute.BUCKET, FluidRoute.forNewLine(false, true, true, () -> true));
    }
}
