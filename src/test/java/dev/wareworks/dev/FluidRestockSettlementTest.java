package dev.wareworks.dev;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/**
 * {@link FluidRestockSettlement}: the {@code fluidrestock} scenario's chocolate settles for every order of the crane,
 * not only when the bar row reorders before the chocolate row (Task 11 review).
 */
class FluidRestockSettlementTest {
    private static final long RUN = 1000L;
    private static final long BAR = 250L;
    private static final UUID FIRST = new UUID(0L, 1L);
    private static final UUID SECOND = new UUID(0L, 2L);

    private static Map<UUID, Long> of(long first, long second) {
        Map<UUID, Long> map = new LinkedHashMap<>();
        map.put(FIRST, first);
        map.put(SECOND, second);
        return map;
    }

    @Test
    void theLoggedOrderSettlesExactly() {
        // 2000 mB first, the bars take 1000, the chocolate row reorders 1000: no surplus, the bay at 2000.
        assertEquals(Optional.empty(), FluidRestockSettlement.problem(of(2000, 1000), of(2000, 1000), 3000, RUN, 2000,
                0, 4 * BAR));
    }

    @Test
    void aReorderOfHalfARunLeavesItsSurplusInTheBay() {
        // The review's timing: the first bar order (2 bars, 500 mB) is open when the first chocolate order completes,
        // the chocolate row reorders a 500 mB shortfall, the mixer runs a whole 1000 mB run and the crane lands it.
        // Credited 2500, landed 3000; the bars take 1000 in all, so the bay holds 2000.
        assertEquals(Optional.empty(), FluidRestockSettlement.problem(of(2000, 500), of(2000, 500), 3000, RUN, 2000,
                0, 4 * BAR));
    }

    @Test
    void anOrderCountedShortOfWhatItAskedFails() {
        assertTrue(FluidRestockSettlement.problem(of(2000, 1000), of(2000, 500), 3000, RUN, 2000, 0, 4 * BAR)
                .isPresent());
    }

    @Test
    void moreCreditedThanLandedFails() {
        assertTrue(FluidRestockSettlement.problem(of(2000, 1000), of(2000, 1000), 2000, RUN, 1000, 0, 4 * BAR)
                .isPresent());
    }

    @Test
    void aWholeRunBeyondTheCreditsPerOrderFails() {
        // Two orders may each overshoot by less than a run; 2000 mB beyond the credits is a run made for nothing.
        assertTrue(FluidRestockSettlement.problem(of(2000, 500), of(2000, 500), 4500, RUN, 3500, 0, 4 * BAR)
                .isPresent());
    }

    @Test
    void aSurplusMissingFromTheBayFails() {
        assertTrue(FluidRestockSettlement.problem(of(2000, 500), of(2000, 500), 3000, RUN, 1500, 0, 4 * BAR)
                .isPresent());
    }

    @Test
    void anOrderWithoutACreditFails() {
        Map<UUID, Long> produced = new LinkedHashMap<>();
        produced.put(FIRST, 2000L);
        assertTrue(FluidRestockSettlement.problem(of(2000, 1000), produced, 3000, RUN, 2000, 0, 4 * BAR).isPresent());
    }
}
