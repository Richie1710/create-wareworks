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
    void aPourMovesOnlyWhatTheStationTakes() {
        assertEquals(750, TankFillAnimation.pouredMb(750, 2000), "room for all of it");
        assertEquals(200, TankFillAnimation.pouredMb(750, 200), "a full station takes only 200 of 750");
        assertEquals(0, TankFillAnimation.pouredMb(750, 0), "no room: nothing falls");
        assertEquals(0, TankFillAnimation.pouredMb(750, TankFillAnimation.UNKNOWN_ROOM),
                "no preview from the server yet: the level holds");
        assertEquals(0, TankFillAnimation.pouredMb(-5, 2000), "nothing held, nothing poured");
    }

    @Test
    void aPartialPourEndsAtWhatIsLeftInTheTank() {
        // fullstationmakesthecranewait: 750 held, the station takes 200, 550 stay in the tank.
        int poured = TankFillAnimation.pouredMb(750, 200);
        int lastPourFrame = TankFillAnimation.shownMb(750, poured, false, true, TRANSFER - 1, TRANSFER, 1.0F);
        int firstSyncedFrame = TankFillAnimation.shownMb(550, 0, false, false, 0, TRANSFER, 0.0F);
        assertEquals(550, lastPourFrame, "the level stops where the pour stops");
        assertEquals(lastPourFrame, firstSyncedFrame, "no jump back up once the 550 are synced");
        assertEquals(650, TankFillAnimation.shownMb(750, poured, false, true, TRANSFER / 2, TRANSFER, 0.0F),
                "half of the 200 at half the phase");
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

    /**
     * Task 7 review: a pour whose target the server could not ask on the first DROP tick sends the phase without a
     * preview. The level holds until the preview arrives and the pour's clock starts then, so the level never runs
     * ahead and jumps back up, nor jumps down part of the way.
     */
    @Test
    void aLatePreviewStartsThePourWithoutAJump() {
        int held = 750;
        int beforePreview = TankFillAnimation.shownMb(held, TankFillAnimation.pouredMb(held, TankFillAnimation.UNKNOWN_ROOM),
                false, true, 3, TRANSFER, 0.5F);
        assertEquals(held, beforePreview, "no preview: the level stands");
        assertEquals(true, TankFillAnimation.restartsPourClock(true, TankFillAnimation.UNKNOWN_ROOM, 200),
                "the preview arrives in the DROP phase: the pour's clock starts now");
        int firstPreviewFrame = TankFillAnimation.shownMb(held, TankFillAnimation.pouredMb(held, 200), false, true, 0,
                TRANSFER, 0.0F);
        assertEquals(beforePreview, firstPreviewFrame, "and the level goes on from where it stood");
        assertEquals(false, TankFillAnimation.restartsPourClock(true, 200, 200), "the same preview again: no restart");
        assertEquals(false, TankFillAnimation.restartsPourClock(false, TankFillAnimation.UNKNOWN_ROOM, 200),
                "outside the DROP phase the phase change itself starts the clock");
        assertEquals(false, TankFillAnimation.restartsPourClock(true, 200, TankFillAnimation.UNKNOWN_ROOM),
                "a preview that goes away starts nothing");
    }
}
