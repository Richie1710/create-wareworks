package dev.wareworks.core.cranedoor;

import static dev.wareworks.core.cranedoor.CraneDoorStack.Cell.AIR;
import static dev.wareworks.core.cranedoor.CraneDoorStack.Cell.OTHER;
import static dev.wareworks.core.cranedoor.CraneDoorStack.Cell.PART;
import static dev.wareworks.core.cranedoor.CraneDoorStack.Cell.RAIL;
import static dev.wareworks.core.cranedoor.CraneDoorStack.Cell.SILL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.address.Heading;
import dev.wareworks.core.cranedoor.CraneDoorStack.Cell;
import dev.wareworks.core.cranedoor.CraneDoorStack.Column;

class CraneDoorStackTest {
    /** {@code maxMastHeight + 1} on the largest allowed mast. */
    private static final int CAP = 65;
    private static final Heading.Axis Z = Heading.Axis.Z;
    private static final Heading.Axis X = Heading.Axis.X;

    /** A column from the bottom up; outside it every cell is {@link Cell#OTHER}. */
    private record Stack(List<Cell> cells, List<Heading.Axis> axes) {
        Cell cell(int index) {
            return index < 0 || index >= cells.size() ? OTHER : cells.get(index);
        }

        Heading.Axis axis(int index) {
            return index < 0 || index >= axes.size() ? null : axes.get(index);
        }

        List<Column> columns() {
            return columns(CAP);
        }

        List<Column> columns(int cap) {
            return CraneDoorStack.columns(this::cell, this::axis, cells.size(), cap);
        }
    }

    private static Stack stack(Cell[] cells, Heading.Axis[] axes) {
        return new Stack(List.of(cells), Arrays.asList(axes));
    }

    /** {@code cellBelow(1)} is the cell directly below the lead. */
    private static boolean railBelow(Cell... below) {
        return CraneDoorStack.railBelow(distance -> distance >= 1 && distance <= below.length ? below[distance - 1]
                : OTHER, CAP);
    }

    @Test
    void railBelowLooksThroughAirAndParts() {
        assertTrue(railBelow(AIR, PART, SILL), "a lead part over air, a part and a sill has a rail below");
        assertFalse(railBelow(AIR, OTHER), "over air and then a plain block there is no rail");
        assertTrue(railBelow(RAIL), "a plain open rail (or a dock) directly below counts");
        assertTrue(railBelow(AIR, AIR, RAIL));
        List<Cell> farAway = new ArrayList<>(Collections.nCopies(70, AIR));
        farAway.add(SILL);
        assertFalse(railBelow(farAway.toArray(Cell[]::new)), "the walk stops at the cap");
    }

    /** Owner's ruling 2026-11-27: a stacker crane dock below a stack counts like a rail (it is read as RAIL). */
    @Test
    void aDockBelowCountsLikeARail() {
        assertTrue(railBelow(RAIL));
        assertTrue(CraneDoorStack.isLead(PART, RAIL, null, Z), "a part on a dock leads its stack");
        Stack onDock = stack(new Cell[] {RAIL, PART, PART}, new Heading.Axis[] {null, Z, Z});
        assertEquals(List.of(new Column(1, 2, RAIL)), onDock.columns());
    }

    @Test
    void aSillIsAlwaysALead() {
        for (Cell below : Cell.values()) {
            assertTrue(CraneDoorStack.isLead(SILL, below, Z, Z), "a sill over " + below);
            assertTrue(CraneDoorStack.isLead(SILL, below, X, Z), "a sill over " + below + " with another axis");
        }
    }

    @Test
    void aPartOnASillIsNoLead() {
        assertFalse(CraneDoorStack.isLead(PART, SILL, Z, Z));
        assertFalse(CraneDoorStack.isLead(PART, PART, X, X));
        assertTrue(CraneDoorStack.isLead(PART, SILL, X, Z), "another axis starts a stack of its own");
        assertFalse(CraneDoorStack.isLead(AIR, SILL, Z, null));
        assertFalse(CraneDoorStack.isLead(OTHER, AIR, null, null));
    }

    @Test
    void aPartOnAPlainRailIsALead() {
        assertTrue(CraneDoorStack.isLead(PART, RAIL, null, Z));
        assertTrue(CraneDoorStack.isLead(PART, AIR, null, Z));
        assertTrue(CraneDoorStack.isLead(PART, OTHER, null, Z));
    }

    @Test
    void anAxisChangeEndsTheStack() {
        Stack column = stack(new Cell[] {SILL, PART, PART, PART}, new Heading.Axis[] {Z, Z, Z, X});
        assertEquals(3, CraneDoorStack.height(column::cell, column::axis, Z, CAP));
        assertEquals(List.of(new Column(0, 3, OTHER), new Column(3, 1, PART)), column.columns());
    }

    @Test
    void theWalkStopsAtTheCap() {
        List<Cell> cells = Collections.nCopies(70, PART);
        List<Heading.Axis> axes = Collections.nCopies(70, Z);
        Stack column = new Stack(cells, axes);
        assertEquals(CAP, CraneDoorStack.height(column::cell, column::axis, Z, CAP));
        assertEquals(1, CraneDoorStack.height(column::cell, column::axis, Z, 1), "the lead itself always counts");
    }

    /**
     * Fix round 1 (controller ruling (a)): a column taller than the cap is drawn as consecutive stacks of at most
     * {@code max} cells, so no part above the cap is an invisible full block; a lowered cap gives the same result.
     */
    @Test
    void aTallColumnIsDrawnAsConsecutiveStacks() {
        Stack column = new Stack(Collections.nCopies(70, PART), Collections.nCopies(70, Z));
        assertEquals(List.of(new Column(0, 65, OTHER), new Column(65, 5, PART)), column.columns(CAP));
        assertEquals(List.of(new Column(0, 17, OTHER), new Column(17, 17, PART), new Column(34, 17, PART),
                new Column(51, 17, PART), new Column(68, 2, PART)), column.columns(17));
        // A sill at the bottom counts as the first cell of the first stack.
        List<Cell> withSill = new ArrayList<>(Collections.nCopies(70, PART));
        withSill.set(0, SILL);
        Stack sill = new Stack(withSill, Collections.nCopies(70, Z));
        assertEquals(List.of(new Column(0, 65, OTHER), new Column(65, 5, PART)), sill.columns(CAP));
        // The pure lead rule the block entity uses: a full run of max cells below makes a lead only if the cell max
        // below is itself a lead.
        assertTrue(CraneDoorStack.isLead(PART, PART, Z, Z, 17, () -> true, 17));
        assertFalse(CraneDoorStack.isLead(PART, PART, Z, Z, 17, () -> false, 17));
        assertFalse(CraneDoorStack.isLead(PART, PART, Z, Z, 16, () -> true, 17));
        assertTrue(CraneDoorStack.isLead(PART, PART, X, Z, 0, () -> false, 17));
        assertEquals(17, CraneDoorStack.runBelow(distance -> PART, distance -> Z, Z, 17));
        assertEquals(2, CraneDoorStack.runBelow(distance -> distance <= 2 ? PART : SILL,
                distance -> distance <= 2 ? Z : X, Z, 17));
    }

    @Test
    void aBrokenMiddlePartSplitsTheStack() {
        Stack column = stack(new Cell[] {SILL, PART, AIR, PART}, new Heading.Axis[] {Z, Z, null, Z});
        assertEquals(List.of(new Column(0, 2, OTHER), new Column(3, 1, AIR)), column.columns());
    }
}
