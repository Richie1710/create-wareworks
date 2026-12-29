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

    // --- tank items over several trips (ADR-095 D5 amendment) ---------------------------------------------------------

    @Test
    void emptyTankItemOwesOneCraneTankWithPortionOne() {
        FillingQueue tank = FillingQueue.tankItem(16000, 1, 64);
        assertTrue(tank.tankItem());
        assertTrue(tank.fillableContainer(), "a tank item over one tank is fillable");
        assertEquals(4000, tank.demandMb(), "one crane tank at a time");
        assertEquals(1, tank.portionMb(), "any amount serves");
        assertEquals(4000, tank.pourMb(9000), "a pour above one tank puts in one tank");
        assertEquals(1500, tank.pourMb(1500), "a smaller pour goes in whole");
        assertEquals(1, tank.fillable(1), "one item takes it");
        assertTrue(tank.fits(1), "a crane holding 1 mB is wanted");
        assertFalse(tank.fits(0));
        assertEquals(0, tank.pourMb(-5));
    }

    @Test
    void tankItemDemandFollowsItsRoom() {
        assertEquals(4000, FillingQueue.tankItem(4001, 1, 1).demandMb(), "4001 left: one more tank");
        assertEquals(4000, FillingQueue.tankItem(12000, 1, 1).demandMb(), "12000 left: one tank");
    }

    @Test
    void tankItemNeedsOutputRoomAndAnItem() {
        assertEquals(0, FillingQueue.tankItem(16000, 1, 0).demandMb(), "no room for the filled item at the end");
        assertEquals(0, FillingQueue.tankItem(16000, 1, 0).pourMb(4000));
        assertFalse(FillingQueue.tankItem(16000, 1, 0).fits(4000));
        assertEquals(0, FillingQueue.tankItem(16000, 0, 64).demandMb(), "an empty input owes nothing");
    }

    @Test
    void tankItemNeedsExactlyOneInTheSlot() {
        FillingQueue two = FillingQueue.tankItem(16000, 2, 64);
        assertEquals(0, two.demandMb(), "a slot holding two tank items is unfillable (ADR-095)");
        assertEquals(0, two.fillable(8000));
        assertFalse(two.fits(4000));
        assertEquals(4000, FillingQueue.tankItem(16000, 1, 64).demandMb());
    }

    @Test
    void tankItemWithinOneTankIsNotATankItem() {
        assertFalse(FillingQueue.tankItem(4000, 1, 1).fillableContainer(),
                "at most one tank left is a whole container, never a tank item");
        assertEquals(0, FillingQueue.tankItem(-1, 1, 1).demandMb());
        assertEquals(1, FillingQueue.tankItem(-1, 1, 1).portionMb());
    }

    @Test
    void wholeContainersKeepTheirPortionAndPour() {
        FillingQueue buckets = new FillingQueue(1000, 4, 4);
        assertFalse(buckets.tankItem());
        assertEquals(1000, buckets.portionMb());
        assertEquals(2000, buckets.pourMb(2500), "whole containers only, the rest stays in the crane");
        assertEquals(0, buckets.pourMb(999));
        assertEquals(1, new FillingQueue(5000, 1, 1).portionMb(), "a whole container over one tank has no portion");
        assertEquals(1, new FillingQueue(-1, 1, 1).portionMb());
    }
}
