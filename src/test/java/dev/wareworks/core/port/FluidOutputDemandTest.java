package dev.wareworks.core.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

/** {@link FluidOutputDemand}: what pulses, pours and the stock tank of a fluid output move (issue #77, ADR-094). */
class FluidOutputDemandTest {
    private static final Optional<String> WATER = Optional.of("water");
    private static final Optional<String> LAVA = Optional.of("lava");
    private static final Optional<String> NONE = Optional.empty();

    /** A water output: pending, released tank, stock tank (fitted when {@code stock >= 0}). */
    private static FluidOutputDemand.View<String> water(int pending, int released, int stock) {
        boolean fitted = stock >= 0;
        return new FluidOutputDemand.View<>(pending, WATER, released > 0 ? WATER : NONE, released,
                fitted && stock > 0 ? WATER : NONE, Math.max(0, stock), fitted);
    }

    /** Applies a pulse result as the block entity would. */
    private static FluidOutputDemand.View<String> after(FluidOutputDemand.View<String> v, FluidOutputDemand.Pulse p) {
        return water(p.newPendingMb(), v.releasedMb() + p.stockToReleased(),
                v.stockFitted() ? v.stockMb() - p.stockToReleased() : -1);
    }

    @Test
    void pulseAddsTheAmount() {
        FluidOutputDemand.Pulse pulse = FluidOutputDemand.pulse(water(0, 0, -1), 1000, 2);
        assertEquals(new FluidOutputDemand.Pulse(0, 1000), pulse);
    }

    @Test
    void pulsesAreCappedAtMaxOpen() {
        FluidOutputDemand.View<String> v = water(0, 0, -1);
        for (int i = 0; i < 3; i++)
            v = after(v, FluidOutputDemand.pulse(v, 1000, 2));
        assertEquals(2000, v.pendingMb());
    }

    @Test
    void pulseIsServedFromStockFirst() {
        FluidOutputDemand.View<String> v = water(0, 0, 3000);
        FluidOutputDemand.Pulse pulse = FluidOutputDemand.pulse(v, 1000, 2);
        assertEquals(new FluidOutputDemand.Pulse(1000, 0), pulse);
        FluidOutputDemand.View<String> now = after(v, pulse);
        assertEquals(1000, now.releasedMb());
        assertEquals(2000, now.stockMb());
        assertEquals(0, now.pendingMb());
    }

    @Test
    void shortStockOrdersTheRemainder() {
        FluidOutputDemand.View<String> now = after(water(0, 0, 300),
                FluidOutputDemand.pulse(water(0, 0, 300), 1000, 2));
        assertEquals(300, now.releasedMb());
        assertEquals(0, now.stockMb());
        assertEquals(700, now.pendingMb());
    }

    @Test
    void releasedRoomLimitsTheRelease() {
        FluidOutputDemand.Pulse pulse = FluidOutputDemand.pulse(water(0, 3500, 4000), 1000, 2);
        assertEquals(new FluidOutputDemand.Pulse(500, 500), pulse);
    }

    @Test
    void settleMovesStockOnceThePipeDrains() {
        assertEquals(new FluidOutputDemand.Settle(0, 500), FluidOutputDemand.settle(water(500, 4000, 4000)),
                "the released tank is full");
        assertEquals(new FluidOutputDemand.Settle(500, 0), FluidOutputDemand.settle(water(500, 3000, 4000)),
                "the pipe drained 1000");
    }

    @Test
    void pourFillsPendingFirstThenStock() {
        assertEquals(new FluidOutputDemand.Split(700, 1300, 0), FluidOutputDemand.pour(water(700, 0, 0), 2000));
    }

    @Test
    void pourWithoutATankTakesOnlyThePending() {
        assertEquals(new FluidOutputDemand.Split(700, 0, 0), FluidOutputDemand.pour(water(700, 0, -1), 2000));
        assertEquals(700L, FluidOutputDemand.pourRoom(water(700, 0, -1)));
    }

    @Test
    void pourIntoAFullReleasedTankKeepsPending() {
        FluidOutputDemand.View<String> v = water(1000, 3800, 0);
        FluidOutputDemand.Split split = FluidOutputDemand.pour(v, 1000);
        assertEquals(new FluidOutputDemand.Split(200, 800, 800), split);
        // The player's pump draws 1000 out of the released tank.
        FluidOutputDemand.View<String> drained = water(split.newPendingMb(), 3800 + 200 - 1000, 800);
        assertEquals(new FluidOutputDemand.Settle(800, 0), FluidOutputDemand.settle(drained));
    }

    @Test
    void releasedDemandIsOnlyThePending() {
        assertEquals(700L, FluidOutputDemand.releasedDemandMb(water(700, 0, -1)));
        assertEquals(0L, FluidOutputDemand.stockRefillMb(water(700, 0, -1)), "no tank, no refill");
        assertEquals(700L, FluidOutputDemand.releasedDemandMb(water(700, 0, 1000)));
        assertEquals(3000L, FluidOutputDemand.stockRefillMb(water(700, 0, 1000)));
        assertEquals(3700L, FluidOutputDemand.pourRoom(water(700, 0, 1000)));
    }

    @Test
    void oldFluidNeverMovesToThePipes() {
        FluidOutputDemand.View<String> v = new FluidOutputDemand.View<>(1000, LAVA, NONE, 0, WATER, 3000, true);
        assertTrue(FluidOutputDemand.needsReclaim(v));
        FluidOutputDemand.Pulse pulse = FluidOutputDemand.pulse(v, 1000, 2);
        assertEquals(0, pulse.stockToReleased(), "no water reaches the lava pipes");
        assertEquals(2000, pulse.newPendingMb(), "the pulse is still counted");
        assertEquals(new FluidOutputDemand.Settle(0, 1000), FluidOutputDemand.settle(v));
        assertEquals(new FluidOutputDemand.Split(0, 0, 1000), FluidOutputDemand.pour(v, 1000));
        assertTrue(FluidOutputDemand.needsReclaim(
                new FluidOutputDemand.View<>(0, NONE, WATER, 500, NONE, 0, false)), "no filter, fluid in the tank");
        assertTrue(FluidOutputDemand.needsReclaim(
                new FluidOutputDemand.View<>(0, LAVA, WATER, 500, NONE, 0, false)), "the released tank too");
        assertFalse(FluidOutputDemand.needsReclaim(
                new FluidOutputDemand.View<>(0, NONE, NONE, 0, NONE, 0, true)), "empty without a filter");
        assertFalse(FluidOutputDemand.needsReclaim(water(500, 500, 500)));
    }

    @Test
    void pulseKeepsEarlierPulsesWhenTheCapShrinks() {
        assertEquals(new FluidOutputDemand.Pulse(0, 3000), FluidOutputDemand.pulse(water(3000, 0, -1), 500, 2));
    }

    @Test
    void noFilterOrdersNothing() {
        FluidOutputDemand.View<String> v = new FluidOutputDemand.View<>(0, NONE, NONE, 0, NONE, 0, false);
        assertEquals(new FluidOutputDemand.Pulse(0, 0), FluidOutputDemand.pulse(v, 1000, 2));
        assertEquals(new FluidOutputDemand.Split(0, 0, 0), FluidOutputDemand.pour(v, 1000));
    }
}
