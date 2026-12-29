package dev.wareworks.core.port;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** How much fluid a filling station owes for one input stack, and how many containers a pour fills (ADR-095). */
class FillingQueueTest {
    @Test
    void demandOfSixteenBucketsIsFourThousand() {
        assertEquals(4000, new FillingQueue(1000, 16, 16).demandMb(), "one crane tank, four buckets per trip");
    }

    @Test
    void bottlesFillSixteenPerTrip() {
        FillingQueue bottles = new FillingQueue(250, 64, 64);
        assertEquals(4000, bottles.demandMb());
        assertEquals(16, bottles.fillable(4000));
    }

    @Test
    void outputRoomCaps() {
        assertEquals(2000, new FillingQueue(1000, 16, 2).demandMb());
        assertEquals(2, new FillingQueue(1000, 16, 2).fillable(4000));
        assertEquals(0, new FillingQueue(1000, 16, 0).demandMb(), "a full output slot owes nothing");
        assertEquals(1000, new FillingQueue(1000, 1, 16).demandMb(), "one container in the input");
        assertEquals(0, new FillingQueue(1000, 0, 16).demandMb(), "an empty input owes nothing");
    }

    @Test
    void tooBigNeedIsZero() {
        FillingQueue tank = new FillingQueue(5000, 1, 1);
        assertEquals(0, tank.demandMb());
        assertEquals(0, tank.fillable(Integer.MAX_VALUE));
        assertFalse(tank.fits(4000));
        assertEquals(4000, new FillingQueue(4000, 2, 2).demandMb(), "exactly one crane tank still fits");
    }

    @Test
    void unfillableIsZero() {
        FillingQueue unfillable = new FillingQueue(-1, 4, 4);
        assertEquals(0, unfillable.demandMb());
        assertEquals(0, unfillable.fillable(4000));
        assertFalse(unfillable.fits(4000));
        assertEquals(0, new FillingQueue(0, 4, 4).demandMb());
        assertEquals(0, new FillingQueue(0, 4, 4).fillable(4000));
    }

    @Test
    void fillableCountsWholeContainersOnly() {
        FillingQueue buckets = new FillingQueue(1000, 4, 4);
        assertEquals(2, buckets.fillable(2500));
        assertFalse(buckets.fits(999));
        assertTrue(buckets.fits(1000));
        assertEquals(4, buckets.fillable(9000), "never more than the queue holds");
        assertEquals(0, buckets.fillable(0));
        assertEquals(0, buckets.fillable(-1000));
    }
}
