package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/**
 * The size of one pour trip and the credit a station's leftover fluid gives a new line (issue #70, ADR-093): the
 * smallest of the four limits, in millibuckets, never rounded to buckets.
 */
class TankTripTest {
    @Test
    void sizeIsTheSmallestOfTheFourLimits() {
        assertEquals(750, TankTrip.size(2000, 750, 64000), "the line's open remainder");
        assertEquals(4000, TankTrip.size(5000, 9000, 64000), "the crane tank");
        assertEquals(1250, TankTrip.size(1250, 9000, 64000), "the station compartment's room");
        assertEquals(300, TankTrip.size(2000, 9000, 300), "the bay's free fluid");
    }

    @Test
    void sizeIsNeverNegative() {
        assertEquals(0, TankTrip.size(-1, 10, 10));
        assertEquals(0, TankTrip.size(10, -5, 10));
        assertEquals(0, TankTrip.size(10, 10, -5));
    }

    @Test
    void noRoundingToBuckets() {
        assertEquals(750, TankTrip.size(2000, 3 * 250, 1000));
    }

    @Test
    void residueIsCreditedOnlyBeyondOpenLines() {
        assertEquals(500, TankTrip.residueCredit(500, 0, 1000));
        assertEquals(500, TankTrip.residueCredit(1500, 1000, 1000));
        assertEquals(0, TankTrip.residueCredit(1000, 1000, 250));
        assertEquals(750, TankTrip.residueCredit(2000, 0, 750));
        assertEquals(0, TankTrip.residueCredit(500, 1000, 750), "never negative");
    }
}
