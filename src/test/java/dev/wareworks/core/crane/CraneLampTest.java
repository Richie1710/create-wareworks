package dev.wareworks.core.crane;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.crane.CraneLamp.Power;

class CraneLampTest {
    @Test
    void noPowerIsDarkEvenWithAJob() {
        assertEquals(CraneLampState.DARK,
                CraneLamp.of(Power.NO_POWER, false, false, true, CranePhase.TRAVEL_TO_SOURCE, false));
    }

    @Test
    void faultBeatsWork() {
        assertEquals(CraneLampState.FAULT,
                CraneLamp.of(Power.FAULT, false, false, true, CranePhase.TRAVEL_TO_SOURCE, false));
    }

    @Test
    void stuckIsFault() {
        assertEquals(CraneLampState.FAULT, CraneLamp.of(Power.RUNNING, true, false, true, CranePhase.PICK, true));
    }

    @Test
    void strandedIsFault() {
        assertEquals(CraneLampState.FAULT, CraneLamp.of(Power.RUNNING, false, true, false, CranePhase.IDLE, true));
    }

    @Test
    void idleAtTargetIsReady() {
        assertEquals(CraneLampState.READY, CraneLamp.of(Power.RUNNING, false, false, false, CranePhase.IDLE, true));
    }

    @Test
    void drivingHomeIsWorking() {
        assertEquals(CraneLampState.WORKING,
                CraneLamp.of(Power.RUNNING, false, false, false, CranePhase.IDLE, false));
    }

    @Test
    void showClientPoseCarryingIsWorking() {
        assertEquals(CraneLampState.WORKING, CraneLamp.of(Power.RUNNING, false, false, false, CranePhase.PICK, true));
    }

    @Test
    void waitingForTargetIsWorking() {
        assertEquals(CraneLampState.WORKING,
                CraneLamp.of(Power.RUNNING, false, false, false, CranePhase.WAITING_FOR_TARGET, true));
    }

    @Test
    void rerouteIsWorking() {
        assertEquals(CraneLampState.WORKING,
                CraneLamp.of(Power.RUNNING, false, false, false, CranePhase.REROUTE, true));
    }
}
