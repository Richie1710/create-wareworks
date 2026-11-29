package dev.wareworks.core.cranedoor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

class CraneDoorOpeningTest {
    private static DoorCrane at(double along, double v) {
        return new DoorCrane(along, 0, 0, 4, v);
    }

    private static double required(DoorCrane c) {
        return CraneDoorOpening.required(List.of(c), 5);
    }

    private static double desired(DoorCrane c) {
        return CraneDoorOpening.desired(List.of(c), 5);
    }

    @Test
    void aCraneInTheDoorCellOpensFully() {
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0.0, 0, 0, 4, 0)), 5));
    }

    @Test
    void aCraneStandingInTheNeighbourCellOpensFully() {
        assertEquals(1.0, required(at(1.0, 0)));
        assertEquals(1.0, required(at(-1.0, 0)));
        assertEquals(1.0, required(at(1.0 + 1e-9, 0)));
        assertEquals(0.0, required(at(1.001, 0)));
        assertEquals(0.0, required(at(-1.001, 0)));
    }

    @Test
    void aCraneTwoCellsAwayIsNotRequiredButDesiredWhenApproaching() {
        assertEquals(0.0, required(at(2.0, -0.33)));
        assertEquals(1.0, desired(at(2.0, -0.33)));
        assertEquals(0.0, desired(at(2.0, 0.33)));
    }

    @Test
    void bothDirections() {
        assertEquals(0.0, required(at(-2.0, 0.33)));
        assertEquals(1.0, desired(at(-2.0, 0.33)));
        assertEquals(0.0, desired(at(-2.0, -0.33)));
    }

    @Test
    void theLeadGrowsWithSpeed() {
        assertEquals(1.0, desired(at(4.5, -0.5)));
        assertEquals(0.0, desired(at(4.5, -0.1)));
    }

    @Test
    void aTurningCraneBesideTheDoorKeepsItOpen() {
        assertEquals(1.0, required(at(1.0, 0)));
    }

    @Test
    void twoCranesTakeTheMaximum() {
        assertEquals(1.0, CraneDoorOpening.required(List.of(at(5.0, 0), at(0.5, 0)), 5));
        assertEquals(0.0, CraneDoorOpening.required(List.of(at(5.0, 0), at(5.0, 0)), 5));
    }

    @Test
    void aCraneOnAParallelAisleDoesNotOpen() {
        assertEquals(0.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 1.0, 0, 4, 0)), 5));
        assertEquals(0.0, CraneDoorOpening.desired(List.of(new DoorCrane(0, 1.0, 0, 4, 0)), 5));
    }

    @Test
    void aCraneBelowTheStackDoesNotOpen() {
        assertEquals(0.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, -3, 1, 0)), 5));
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, -1, 4, 0)), 5));
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, -3, 4, 0)), 1));
    }

    @Test
    void anEmptyStackIsNeverOpen() {
        assertEquals(0.0, CraneDoorOpening.required(List.of(at(0, 0)), 0));
    }

    @Test
    void theDisplayedDoorIsNeverLessOpenThanRequired() {
        Random random = new Random(64);
        for (int run = 0; run < 10_000; run++) {
            double animated = 0.0;
            for (int tick = 0; tick < 40; tick++) {
                double desired = random.nextBoolean() ? 1.0 : 0.0;
                double required = random.nextInt(4) == 0 ? 1.0 : 0.0;
                double wanted = Math.max(desired, required);
                animated = CraneDoorOpening.step(animated, wanted);
                double shown = CraneDoorOpening.displayed(animated, required);
                assertTrue(shown >= required, "shown " + shown + " required " + required);
                assertTrue(shown >= 0.0 && shown <= 1.0);
            }
        }
    }

    @Test
    void anApproachIsFullyOpenBeforeTheRuleNeedsIt() {
        for (double v : new double[] {0.125, 0.25, 0.5, 1.0, 4.0}) {
            double along = 40.0;
            double animated = 0.0;
            boolean reached = false;
            while (along > -2.0) {
                DoorCrane crane = at(along, -v);
                animated = CraneDoorOpening.step(animated, CraneDoorOpening.desired(List.of(crane), 5));
                if (Math.abs(along) <= CraneDoorOpening.FULL_OPEN_DISTANCE) {
                    assertEquals(1.0, animated, "v=" + v + " along=" + along);
                    reached = true;
                    break;
                }
                along -= v;
            }
            assertTrue(reached, "v=" + v);
        }
    }

    @Test
    void stepRates() {
        double a = 0.0;
        for (int i = 0; i < CraneDoorOpening.OPEN_TICKS - 1; i++) a = CraneDoorOpening.step(a, 1.0);
        assertTrue(a < 1.0);
        a = CraneDoorOpening.step(a, 1.0);
        assertEquals(1.0, a, 1e-12);
        a = 1.0;
        for (int i = 0; i < CraneDoorOpening.CLOSE_TICKS - 1; i++) a = CraneDoorOpening.step(a, 0.0);
        assertTrue(a > 1e-9);
        a = CraneDoorOpening.step(a, 0.0);
        assertEquals(0.0, a, 1e-12);
        assertEquals(0.0, CraneDoorOpening.step(0.0, 0.0));
        assertEquals(0.5, CraneDoorOpening.step(0.5, 0.5));
    }

    @Test
    void theHeightMemoKeepsTheHighestNeed() {
        int memo = CraneDoorOpening.highestNeed(List.of(new DoorCrane(1.5, 0, 0, 6, 0)), 10, 5);
        assertEquals(7, memo);
        memo = CraneDoorOpening.highestNeed(List.of(new DoorCrane(1.5, 0, 0, 2, 0)), 10, memo);
        assertEquals(7, memo);
        memo = CraneDoorOpening.highestNeed(List.of(new DoorCrane(3.0, 0, 0, 20, 0)), 10, memo);
        assertEquals(7, memo);
        assertEquals(4, CraneDoorOpening.neededHeight(new DoorCrane(0, 0, -1, 4, 0)));
    }

    @Test
    void theHeightMemoIgnoresAnEmptyStack() {
        assertEquals(3, CraneDoorOpening.highestNeed(List.of(new DoorCrane(0, 0, 0, 6, 0)), 0, 3));
    }

    @Test
    void theLineHasItsEdges() {
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0.49, 0, 4, 0)), 5));
        assertEquals(0.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0.5, 0, 4, 0)), 5));
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, -4, 4, 0)), 5));
        assertEquals(0.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, -5, 4, 0)), 5));
        assertEquals(1.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, 4, 1, 0)), 5));
        assertEquals(0.0, CraneDoorOpening.required(List.of(new DoorCrane(0, 0, 5, 1, 0)), 5));
    }

    @Test
    void invalidCranesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> new DoorCrane(Double.NaN, 0, 0, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> new DoorCrane(0, Double.POSITIVE_INFINITY, 0, 4, 0));
        assertThrows(IllegalArgumentException.class, () -> new DoorCrane(0, 0, 0, 4, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new DoorCrane(0, 0, 0, 0, 0));
    }
}
