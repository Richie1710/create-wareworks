package dev.wareworks.core.crane;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TankFillAnimationTest {
    private static final int TRANSFER = 20;

    @Test
    void risesEvenlyWhilePumping() {
        assertEquals(0, TankFillAnimation.shownMb(0, 1000, true, false, 0, 0, TRANSFER, 0.0F), "nothing at the start");
        assertEquals(500, TankFillAnimation.shownMb(0, 1000, true, false, 10, 0, TRANSFER, 0.0F), "half at half");
        assertEquals(525, TankFillAnimation.shownMb(0, 1000, true, false, 10, 0, TRANSFER, 0.5F),
                "the partial tick counts");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, TRANSFER, 0, TRANSFER, 0.0F),
                "full at the end");
    }

    @Test
    void fallsWhilePouring() {
        assertEquals(1250, TankFillAnimation.shownMb(1250, 750, false, true, 0, 0, TRANSFER, 0.0F), "all at the start");
        assertEquals(875, TankFillAnimation.shownMb(1250, 750, false, true, 10, 0, TRANSFER, 0.0F), "half poured");
        assertEquals(500, TankFillAnimation.shownMb(1250, 750, false, true, TRANSFER, 0, TRANSFER, 0.0F),
                "the rest at the end");
    }

    @Test
    void idleShowsTheSavedAmount() {
        assertEquals(1250, TankFillAnimation.shownMb(1250, 750, false, false, 10, 0, TRANSFER, 0.5F), "no transfer");
        assertEquals(0, TankFillAnimation.shownMb(0, 0, false, false, 0, 0, TRANSFER, 0.0F), "an empty tank");
    }

    @Test
    void neverLeavesTheTank() {
        assertEquals(4000, TankFillAnimation.shownMb(3500, 1000, true, false, TRANSFER, 0, TRANSFER, 0.0F),
                "never above the capacity");
        assertEquals(0, TankFillAnimation.shownMb(200, 750, false, true, TRANSFER, 0, TRANSFER, 0.0F), "never below 0");
        assertEquals(4000, TankFillAnimation.shownMb(9000, 0, false, false, 0, 0, TRANSFER, 0.0F),
                "a saved amount out of range is clamped");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, TRANSFER + 5, 0, TRANSFER, 0.9F),
                "progress past the phase stays at the end");
        assertEquals(1000, TankFillAnimation.shownMb(0, 1000, true, false, 3, 0, 0, 0.0F),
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
        int lastPourFrame = TankFillAnimation.shownMb(750, poured, false, true, TRANSFER - 1, 0, TRANSFER, 1.0F);
        int firstSyncedFrame = TankFillAnimation.shownMb(550, 0, false, false, 0, 0, TRANSFER, 0.0F);
        assertEquals(550, lastPourFrame, "the level stops where the pour stops");
        assertEquals(lastPourFrame, firstSyncedFrame, "no jump back up once the 550 are synced");
        assertEquals(650, TankFillAnimation.shownMb(750, poured, false, true, TRANSFER / 2, 0, TRANSFER, 0.0F),
                "half of the 200 at half the phase");
    }

    @Test
    void endOfPhaseMatchesTheSyncedResult() {
        // Pumping 750 onto 500: the last frame of the phase and the first idle frame with the synced 1250 agree.
        int lastPumpFrame = TankFillAnimation.shownMb(500, 750, true, false, TRANSFER - 1, 0, TRANSFER, 1.0F);
        int firstIdleFrame = TankFillAnimation.shownMb(1250, 0, false, false, 0, 0, TRANSFER, 0.0F);
        assertEquals(1250, lastPumpFrame, "the pump ends at the pre-transfer amount plus the job");
        assertEquals(lastPumpFrame, firstIdleFrame, "no jump and no double count");
        // Pouring 750 out of 1250: the same for the pour.
        int lastPourFrame = TankFillAnimation.shownMb(1250, 750, false, true, TRANSFER - 1, 0, TRANSFER, 1.0F);
        int firstPouredFrame = TankFillAnimation.shownMb(500, 0, false, false, 0, 0, TRANSFER, 0.0F);
        assertEquals(500, lastPourFrame, "the pour ends at the pre-transfer amount minus the job");
        assertEquals(lastPourFrame, firstPouredFrame, "no jump and no double count");
    }

    /**
     * Task 7 review: a pour whose target the server could not ask on the first DROP tick sends the phase without a
     * preview. The level holds until the preview arrives; then the pour runs from where it stood over the ticks the
     * phase has left, so it neither jumps down at the start nor at the end, where the server pours and syncs the rest.
     */
    @Test
    void aLatePreviewStartsThePourWithoutAJump() {
        int held = 750;
        int late = 3;
        int beforePreview = TankFillAnimation.shownMb(held, TankFillAnimation.pouredMb(held, TankFillAnimation.UNKNOWN_ROOM),
                false, true, late - 1, 0, TRANSFER, 0.5F);
        assertEquals(held, beforePreview, "no preview: the level stands");
        assertTrue(TankFillAnimation.startsPourLate(true, TankFillAnimation.UNKNOWN_ROOM, 200),
                "the preview arrives in the DROP phase: the pour starts late");
        int poured = TankFillAnimation.pouredMb(held, 200);
        int firstPreviewFrame = TankFillAnimation.shownMb(held, poured, false, true, late, late, TRANSFER, 0.0F);
        assertEquals(beforePreview, firstPreviewFrame, "the level goes on from where it stood");
        assertEquals(650, TankFillAnimation.shownMb(held, poured, false, true, late + (TRANSFER - late) / 2, late,
                TRANSFER, 0.5F), "half of the 200 over half the ticks left");
        int lastPourFrame = TankFillAnimation.shownMb(held, poured, false, true, TRANSFER - 1, late, TRANSFER, 1.0F);
        int firstSyncedFrame = TankFillAnimation.shownMb(held - poured, 0, false, false, 0, 0, TRANSFER, 0.0F);
        assertEquals(550, lastPourFrame, "the late pour still ends with the phase");
        assertEquals(lastPourFrame, firstSyncedFrame, "no jump down when the server's pour is synced");
        assertFalse(TankFillAnimation.startsPourLate(true, 200, 200), "the same preview again: nothing new");
        assertFalse(TankFillAnimation.startsPourLate(false, TankFillAnimation.UNKNOWN_ROOM, 200),
                "outside the DROP phase the phase change itself starts the clock");
        assertFalse(TankFillAnimation.startsPourLate(true, 200, TankFillAnimation.UNKNOWN_ROOM),
                "a preview that goes away starts nothing");
        assertEquals(held - poured, TankFillAnimation.shownMb(held, poured, false, true, TRANSFER + 2, TRANSFER + 1,
                TRANSFER, 0.0F), "a preview after the phase's time shows the end at once");
    }
}
