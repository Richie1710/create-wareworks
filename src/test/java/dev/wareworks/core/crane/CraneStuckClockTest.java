package dev.wareworks.core.crane;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.crane.CraneStuckClock.Input;

class CraneStuckClockTest {
    private static Input motion(boolean poseChanged) {
        return new Input(false, true, CranePhase.TRAVEL_TO_TARGET, poseChanged, false, false);
    }

    private static Input phase(CranePhase p) {
        return new Input(false, true, p, false, false, false);
    }

    @Test
    void normalJobNeverGetsStuck() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 1000; i++) {
            clock.tick(motion(i % 2 == 0));
            assertFalse(clock.stuck());
        }
        for (int i = 0; i < 60; i++) {
            clock.tick(phase(CranePhase.PICK));
        }
        for (int i = 0; i < 60; i++) {
            clock.tick(phase(CranePhase.DROP));
        }
        assertFalse(clock.stuck());
    }

    @Test
    void motionWithoutProgressGetsStuckAt100() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 99; i++) {
            assertFalse(clock.tick(motion(false)));
            assertFalse(clock.stuck());
        }
        assertTrue(clock.tick(motion(false)));
        assertTrue(clock.stuck());
        for (int i = 0; i < 50; i++) {
            assertFalse(clock.tick(motion(false)));
        }
        assertTrue(clock.stuck());
    }

    @Test
    void holdingAndRerouteShareTheClock() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 100; i++) {
            CranePhase p = (i / 20) % 2 == 0 ? CranePhase.HOLDING : CranePhase.REROUTE;
            clock.tick(phase(p));
        }
        assertTrue(clock.stuck());
    }

    @Test
    void deliveredResets() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 100; i++) {
            clock.tick(motion(false));
        }
        assertTrue(clock.stuck());
        assertTrue(clock.tick(new Input(false, true, CranePhase.REROUTE, false, false, true)));
        assertFalse(clock.stuck());
        for (int i = 0; i < 99; i++) {
            clock.tick(motion(false));
        }
        assertFalse(clock.stuck());
    }

    @Test
    void waitingForTargetNeverCounts() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 2000; i++) {
            clock.tick(phase(CranePhase.WAITING_FOR_TARGET));
        }
        assertFalse(clock.stuck());
    }

    @Test
    void pausedNeverCounts() {
        CraneStuckClock clock = new CraneStuckClock();
        for (int i = 0; i < 500; i++) {
            clock.tick(new Input(true, true, CranePhase.TRAVEL_TO_TARGET, false, true, false));
        }
        assertFalse(clock.stuck());
    }

    @Test
    void trafficHeldCountsAndShortHoldsDoNot() {
        CraneStuckClock clock = new CraneStuckClock();
        Input held = new Input(false, true, CranePhase.TRAVEL_TO_TARGET, true, true, false);
        for (int i = 0; i < 60; i++) {
            clock.tick(held);
        }
        clock.tick(motion(true));
        for (int i = 0; i < 60; i++) {
            clock.tick(held);
        }
        assertFalse(clock.stuck());
        for (int i = 0; i < 100; i++) {
            clock.tick(held);
        }
        assertTrue(clock.stuck());
    }
}
