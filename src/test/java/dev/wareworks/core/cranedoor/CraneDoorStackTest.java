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
        assertEachDoorCellDrawnOnce(column, CAP);
        assertEachDoorCellDrawnOnce(column, 17);
        // A sill at the bottom counts as the first cell of the first stack.
        List<Cell> withSill = new ArrayList<>(Collections.nCopies(70, PART));
        withSill.set(0, SILL);
        Stack sill = new Stack(withSill, Collections.nCopies(70, Z));
        assertEquals(List.of(new Column(0, 65, OTHER), new Column(65, 5, PART)), sill.columns(CAP));
        assertEachDoorCellDrawnOnce(sill, CAP);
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

    /**
     * Fix round 2: a sill in the middle of a tall column starts a stack of its own, and a cap lead counts only above a
     * FULL stack, so no cell is drawn twice (cap 3: P0 P1 P2 P3 S4 P5 P6 P7).
     */
    @Test
    void aSillInTheMiddleOfATallColumnDrawsEveryCellOnce() {
        Stack small = stack(new Cell[] {PART, PART, PART, PART, SILL, PART, PART, PART},
                new Heading.Axis[] {Z, Z, Z, Z, Z, Z, Z, Z});
        assertEquals(List.of(new Column(0, 3, OTHER), new Column(3, 1, PART), new Column(4, 3, PART),
                new Column(7, 1, PART)), small.columns(3));
        assertEachDoorCellDrawnOnce(small, 3);

        List<Cell> tall = new ArrayList<>(Collections.nCopies(140, PART));
        tall.set(40, SILL);
        Stack big = new Stack(tall, Collections.nCopies(140, Z));
        assertEquals(List.of(new Column(0, 40, OTHER), new Column(40, 65, PART), new Column(105, 35, PART)),
                big.columns(CAP));
        assertEachDoorCellDrawnOnce(big, CAP);
        assertEachDoorCellDrawnOnce(big, 3);
        assertEachDoorCellDrawnOnce(big, 17);
    }

    @Test
    void anAxisChangeOrAnAirGapInsideATallColumnDrawsEveryCellOnce() {
        List<Cell> cells = new ArrayList<>(Collections.nCopies(100, PART));
        List<Heading.Axis> axes = new ArrayList<>(Collections.nCopies(100, Z));
        for (int index = 30; index < 70; index++)
            axes.set(index, X);
        cells.set(85, AIR);
        axes.set(85, null);
        cells.set(0, SILL);
        Stack column = new Stack(cells, axes);
        for (int cap : new int[] {2, 3, 17, 25, CAP})
            assertEachDoorCellDrawnOnce(column, cap);
        assertEquals(List.of(new Column(0, 17, OTHER), new Column(17, 13, PART), new Column(30, 17, PART),
                new Column(47, 17, PART), new Column(64, 6, PART), new Column(70, 15, PART), new Column(86, 14, AIR)),
                column.columns(17));
    }

    /** Every door cell lies in exactly one lead's stack, nothing else does, and no lead lies inside another stack. */
    private static void assertEachDoorCellDrawnOnce(Stack column, int cap) {
        int size = column.cells().size();
        int[] drawn = new int[size];
        for (Column stack : column.columns(cap)) {
            assertTrue(stack.height() >= 1 && stack.height() <= cap, "cap " + cap + ": height of " + stack);
            for (int cell = stack.leadOffset(); cell < stack.leadOffset() + stack.height(); cell++) {
                assertTrue(cell < size, "cap " + cap + ": " + stack + " reaches past the column");
                assertTrue(cell == stack.leadOffset() || drawn[cell] == 0, "cap " + cap + ": cell " + cell
                        + " of " + stack + " is already drawn");
                drawn[cell]++;
            }
        }
        for (int cell = 0; cell < size; cell++)
            assertEquals(CraneDoorStack.isDoor(column.cell(cell)) ? 1 : 0, drawn[cell],
                    "cap " + cap + ": cell " + cell + " (" + column.cell(cell) + ") is drawn " + drawn[cell]
                            + " times");
    }

    /** The run carried up cell by cell equals the run walked down from every cell, in every test column and cap. */
    @Test
    void theCarriedRunEqualsTheWalkedRun() {
        List<Cell> cells = new ArrayList<>(Collections.nCopies(140, PART));
        List<Heading.Axis> axes = new ArrayList<>(Collections.nCopies(140, Z));
        cells.set(0, SILL);
        cells.set(40, SILL);
        for (int index = 60; index < 75; index++)
            axes.set(index, X);
        cells.set(90, AIR);
        axes.set(90, null);
        cells.set(100, RAIL);
        axes.set(100, null);
        Stack column = new Stack(cells, axes);
        for (int cap : new int[] {2, 3, 17, CAP}) {
            int carried = 0;
            for (int index = 0; index < cells.size(); index++) {
                int at = index;
                int walked = CraneDoorStack.runBelow(distance -> column.cell(at - distance),
                        distance -> column.axis(at - distance), column.axis(at), cap);
                if (index > 0) {
                    Cell below = column.cell(index - 1);
                    carried = CraneDoorStack.carriedRun(below, CraneDoorStack.isDoor(below) ? column.axis(index - 1)
                            : null, column.axis(index), carried, cap);
                } else {
                    carried = walked;
                }
                assertEquals(walked, carried, "cap " + cap + ", cell " + index);
            }
            assertEachDoorCellDrawnOnce(column, cap);
        }
    }

    @Test
    void aBrokenMiddlePartSplitsTheStack() {
        Stack column = stack(new Cell[] {SILL, PART, AIR, PART}, new Heading.Axis[] {Z, Z, null, Z});
        assertEquals(List.of(new Column(0, 2, OTHER), new Column(3, 1, AIR)), column.columns());
    }
}
