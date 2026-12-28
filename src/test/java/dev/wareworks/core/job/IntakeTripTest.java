package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link IntakeTrip}: the sizes of an intake collect trip (issue #77, ADR-094). */
class IntakeTripTest {
    private static final long MAX = Long.MAX_VALUE;

    @Test
    void ceilingIsTheSmallestLimit() {
        assertEquals(4000, IntakeTrip.ceiling(4000, 64000, MAX), "the buffer");
        assertEquals(1500, IntakeTrip.ceiling(1500, 64000, MAX), "the crane tank's room");
        assertEquals(700, IntakeTrip.ceiling(4000, 700, MAX), "the bay's room");
        assertEquals(300, IntakeTrip.ceiling(4000, 64000, 300), "the keeper headroom");
        assertEquals(0, IntakeTrip.ceiling(-5, 10, 10), "never negative");
        assertEquals(IntakeTrip.BUFFER_MB, TankTrip.CRANE_TANK_MB);
    }

    @Test
    void pumpTakesWhatIsThereUpToTheCeiling() {
        assertEquals(600, IntakeTrip.pumpAmount(600, 4000, 4000), "a partial pick");
        assertEquals(2500, IntakeTrip.pumpAmount(3900, 2500, 4000), "never more than planned");
        assertEquals(100, IntakeTrip.pumpAmount(3900, 4000, 100), "never more than the tank takes");
        assertEquals(0, IntakeTrip.pumpAmount(0, 4000, 4000), "an empty buffer");
    }
}
