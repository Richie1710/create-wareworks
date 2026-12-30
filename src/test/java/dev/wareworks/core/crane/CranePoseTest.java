package dev.wareworks.core.crane;

import static dev.wareworks.core.crane.CranePose.DEFAULT_SIDE;
import static dev.wareworks.core.crane.CranePose.RETRACTED;
import static dev.wareworks.core.crane.CranePose.sameAxisOppositeSense;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The same-axis rule a resting crane keeps its yaw by (issue #76, ADR-100). */
class CranePoseTest {
    @Test
    void halfTurnOnWholeQuartersIsOppositeSense() {
        assertTrue(sameAxisOppositeSense(0, 2));
        assertTrue(sameAxisOppositeSense(1, 3));
        assertTrue(sameAxisOppositeSense(3, 1));
        assertTrue(sameAxisOppositeSense(2, 0));
    }

    @Test
    void quarterTurnsAndEqualYawsAreNot() {
        assertFalse(sameAxisOppositeSense(0, 1));
        assertFalse(sameAxisOppositeSense(0, 3));
        assertFalse(sameAxisOppositeSense(2, 2));
        assertFalse(sameAxisOppositeSense(1, 1));
    }

    @Test
    void midTurnYawsNeverMatch() {
        assertFalse(sameAxisOppositeSense(0.5, 2.5));
        assertFalse(sameAxisOppositeSense(0.0, 2.0005 + 0.01));
        assertFalse(sameAxisOppositeSense(1.2, 3.2));
    }

    @Test
    void keepingSenseKeepsTheYawOnTheSameMachineBlock() {
        CranePose home = new CranePose(0, 0.0, 0.0, RETRACTED, DEFAULT_SIDE, 2.0);
        CranePose current = new CranePose(0, 0.0, 3.0, RETRACTED, DEFAULT_SIDE, 0.0);
        assertEquals(home.withYaw(0.0), home.keepingSenseOf(current));
    }

    @Test
    void keepingSenseOnAnotherBlockOrBranchReturnsHome() {
        CranePose home = new CranePose(0, 0.0, 0.0, RETRACTED, DEFAULT_SIDE, 2.0);
        assertEquals(home, home.keepingSenseOf(new CranePose(0, 1.0, 0.0, RETRACTED, DEFAULT_SIDE, 0.0)));
        assertEquals(home, home.keepingSenseOf(new CranePose(1, 0.0, 0.0, RETRACTED, DEFAULT_SIDE, 0.0)));
        assertEquals(home, home.keepingSenseOf(new CranePose(0, 0.0, 0.0, RETRACTED, DEFAULT_SIDE, 1.0)));
        assertEquals(home, home.keepingSenseOf(new CranePose(0, 0.0, 0.0, RETRACTED, DEFAULT_SIDE, 2.5)));
    }
}
