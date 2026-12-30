package dev.wareworks.core.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * What a Fluid Output whose option "From stock, else make it" is on still needs made (issue #84, ADR-098 D3):
 * {@code need = P - max(A', I) - M} with {@code A' = min(net, max(0, net + R - reserved))}, and the keeper reserve's
 * gap made in the same order.
 */
class FluidOutputNeedTest {

    /** A 1000 mB pulse, 400 mB in the bay and a 400 mB trip planned but not pumped: the trip is counted once. */
    @Test
    void plannedButNotPumpedTripCountsOnce() {
        FluidOutputNeed n = FluidOutputNeed.of(1000, 400, 400, 0, 0, 0);
        assertEquals(600, n.need());
        assertEquals(0, n.reserveGap());
        assertTrue(n.starts());
        assertEquals(600, n.planMb());
    }

    /** The same trip pumped into the crane's tank (stock 0, held 400, so net 400): still 600. */
    @Test
    void heldTripCountsOnce() {
        FluidOutputNeed n = FluidOutputNeed.of(1000, 400, 400, 0, 0, 0);
        assertEquals(600, n.need());
        assertEquals(600, n.planMb());
    }

    /** Reserve 2000, an open restock order of 2000, nothing stocked: only the pulse is made. */
    @Test
    void openRestockOrderFillsTheReserve() {
        FluidOutputNeed n = FluidOutputNeed.of(1000, 0, 0, 2000, 2000, 0);
        assertEquals(1000, n.need());
        assertEquals(0, n.reserveGap());
        assertEquals(1000, n.planMb());
    }

    /** The output's 1000 mB landed first, credited to its own order or to the restock order: nothing more starts. */
    @Test
    void landedFluidCreditedToEitherOrderStartsNothing() {
        FluidOutputNeed toOutput = FluidOutputNeed.of(1000, 0, 1000, 2000, 2000, 0);
        assertFalse(toOutput.starts());
        assertEquals(0, toOutput.planMb());
        FluidOutputNeed toRestock = FluidOutputNeed.of(1000, 0, 1000, 1000, 2000, 1000);
        assertFalse(toRestock.starts());
        assertEquals(0, toRestock.planMb());
    }

    /** Reserve 2000 with no restock order: the pulse and the reserve gap are made in one order. */
    @Test
    void reserveWithoutRestockOrderIsMadeToo() {
        FluidOutputNeed n = FluidOutputNeed.of(1000, 0, 0, 0, 2000, 0);
        assertEquals(1000, n.need());
        assertEquals(2000, n.reserveGap());
        assertEquals(3000, n.planMb());
    }

    /** Open orders backed by the output that cover its pending start nothing. */
    @Test
    void ordersCoveringThePendingStartNothing() {
        assertEquals(0, FluidOutputNeed.of(1000, 0, 0, 0, 0, 1000).need());
        FluidOutputNeed over = FluidOutputNeed.of(1000, 0, 0, 0, 0, 1500);
        assertTrue(over.need() < 1);
        assertFalse(over.starts());
        assertEquals(0, over.planMb());
    }

    /** Without a reserve the formula is pending minus today's available amount. */
    @Test
    void withoutReserveItIsTodaysAvailableAmount() {
        assertEquals(1800, FluidOutputNeed.of(3000, 0, 1200, 0, 0, 0).need());
    }

    /** The reserve clamp leaves A' below what is in flight: the in-flight amount counts. */
    @Test
    void reserveClampBelowInFlightUsesInFlight() {
        assertEquals(500, FluidOutputNeed.of(1000, 500, 600, 0, 400, 0).need());
    }

    /** Others owe more than the bays hold: the whole pending is made and the gap is never negative. */
    @Test
    void negativeNetOrdersThePendingAndNoNegativeGap() {
        FluidOutputNeed n = FluidOutputNeed.of(1000, 0, -300, 0, 0, 0);
        assertEquals(1000, n.need());
        assertEquals(0, n.reserveGap());
    }

    /** Huge numbers saturate instead of wrapping. */
    @Test
    void hugeNumbersSaturate() {
        assertEquals(Long.MAX_VALUE, FluidOutputNeed.of(Long.MAX_VALUE, 0, 0, 0, Long.MAX_VALUE, 0).planMb());
    }
}
