package dev.wareworks.core.crane;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TankFillAnimationTest {
    private static final int TRANSFER = 20;

    @Test
    void risesEvenlyWhilePumping() {
        assertEquals(0, TankFillAnimation.shownMb(0, 1000, true, false, 0, TRANSFER, 0.0F), "nothing at the start");
        assertEquals(500, TankFillAnimation.shownMb(0, 1000, true, false, 10, TRANSFER, 0.0F), "half at half");
        assertEquals(525, TankFillAnimation.shownMb(0, 1000, true, false, 10, TRANSFER, 0.5F), "the partial tick counts");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, TRANSFER, TRANSFER, 0.0F), "full at the end");
    }

    @Test
    void fallsWhilePouring() {
        assertEquals(1250, TankFillAnimation.shownMb(1250, 750, false, true, 0, TRANSFER, 0.0F), "all at the start");
        assertEquals(875, TankFillAnimation.shownMb(1250, 750, false, true, 10, TRANSFER, 0.0F), "half poured");
        assertEquals(500, TankFillAnimation.shownMb(1250, 750, false, true, TRANSFER, TRANSFER, 0.0F),
                "the rest at the end");
    }

    @Test
    void idleShowsTheSavedAmount() {
        assertEquals(1250, TankFillAnimation.shownMb(1250, 750, false, false, 10, TRANSFER, 0.5F), "no transfer");
        assertEquals(0, TankFillAnimation.shownMb(0, 0, false, false, 0, TRANSFER, 0.0F), "an empty tank");
    }

    @Test
    void neverLeavesTheTank() {
        assertEquals(4000, TankFillAnimation.shownMb(3500, 1000, true, false, TRANSFER, TRANSFER, 0.0F),
                "never above the capacity");
        assertEquals(0, TankFillAnimation.shownMb(200, 750, false, true, TRANSFER, TRANSFER, 0.0F), "never below 0");
        assertEquals(4000, TankFillAnimation.shownMb(9000, 0, false, false, 0, TRANSFER, 0.0F),
                "a saved amount out of range is clamped");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, TRANSFER + 5, TRANSFER, 0.9F),
                "progress past the phase stays at the end");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, 3, 0, 0.0F),
                "a zero transfer time shows the end at once");
    }

    @Test
    void endOfPhaseMatchesTheSyncedResult() {
        // Pumping 750 onto 500: the last frame of the phase and the first idle frame with the synced 1250 agree.
        int lastPumpFrame = TankFillAnimation.shownMb(500, 750, true, false, TRANSFER - 1, TRANSFER, 1.0F);
        int firstIdleFrame = TankFillAnimation.shownMb(1250, 0, false, false, 0, TRANSFER, 0.0F);
        assertEquals(1250, lastPumpFrame, "the pump ends at the pre-transfer amount plus the job");
        assertEquals(lastPumpFrame, firstIdleFrame, "no jump and no double count");
        // Pouring 750 out of 1250: the same for the pour.
        int lastPourFrame = TankFillAnimation.shownMb(1250, 750, false, true, TRANSFER - 1, TRANSFER, 1.0F);
        int firstPouredFrame = TankFillAnimation.shownMb(500, 0, false, false, 0, TRANSFER, 0.0F);
        assertEquals(500, lastPourFrame, "the pour ends at the pre-transfer amount minus the job");
        assertEquals(lastPourFrame, firstPouredFrame, "no jump and no double count");
    }
}
