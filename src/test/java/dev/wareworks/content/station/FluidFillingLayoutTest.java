package dev.wareworks.content.station;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import dev.wareworks.content.station.FluidFillingLayout.Box;

/**
 * The fluid filling station's window (ADR-095): five cells to a grid row, four rows shown, the hit test agrees with the
 * cell areas at every scroll, the parts overlap nothing and the window fits the 240 px every GUI scale keeps.
 */
class FluidFillingLayoutTest {
    private final FluidFillingLayout layout = new FluidFillingLayout();

    @Test
    void gridRowsAndScrollFollowTheFluids() {
        assertEquals(1, FluidFillingLayout.gridRows(0));
        assertEquals(1, FluidFillingLayout.gridRows(5));
        assertEquals(2, FluidFillingLayout.gridRows(6));
        assertEquals(0, FluidFillingLayout.maxScroll(20));
        assertEquals(1, FluidFillingLayout.maxScroll(21));
        assertEquals(3, FluidFillingLayout.maxScroll(32));
        assertEquals(0, FluidFillingLayout.clampScroll(-4, 32));
        assertEquals(3, FluidFillingLayout.clampScroll(9, 32));
        assertEquals(0, FluidFillingLayout.clampScroll(2, 7));
    }

    @Test
    void theHitTestFindsEveryShownCellAtEveryScroll() {
        int entries = 32;
        for (int scroll = 0; scroll <= FluidFillingLayout.maxScroll(entries); scroll++) {
            int shown = 0;
            for (int index = 0; index < entries; index++) {
                Box cell = layout.cellOf(index, scroll, entries);
                if (cell == null) {
                    int row = index / FluidFillingLayout.COLUMNS;
                    assertTrue(row < scroll || row >= scroll + FluidFillingLayout.VISIBLE_ROWS,
                            "fluid " + index + " is hidden only outside the window at scroll " + scroll);
                    continue;
                }
                shown++;
                double x = cell.x() + cell.width() / 2.0;
                double y = cell.y() + cell.height() / 2.0;
                assertEquals(index, layout.cellAt(x, y, scroll, entries), "centre of fluid " + index);
                assertEquals(index, layout.cellAt(cell.x(), cell.y(), scroll, entries), "corner of fluid " + index);
                assertTrue(layout.grid().contains(x, y), "fluid " + index + " lies in the grid");
            }
            assertEquals(Math.min(FluidFillingLayout.COLUMNS * FluidFillingLayout.VISIBLE_ROWS,
                    entries - scroll * FluidFillingLayout.COLUMNS), shown, "cells shown at scroll " + scroll);
        }
    }

    @Test
    void aCellWithoutAFluidAndThePointsOutsideAreNoCell() {
        Box last = layout.cell(0, 4);
        assertEquals(FluidFillingLayout.NO_CELL, layout.cellAt(last.x() + 1, last.y() + 1, 0, 3),
                "the fifth cell of three fluids holds nothing");
        assertEquals(2, layout.cellAt(layout.cell(0, 2).x() + 1, layout.cell(0, 2).y() + 1, 0, 3));
        Box grid = layout.grid();
        assertEquals(FluidFillingLayout.NO_CELL, layout.cellAt(grid.x() - 1, grid.y(), 0, 32), "left of the grid");
        assertEquals(FluidFillingLayout.NO_CELL, layout.cellAt(grid.x(), grid.y() + grid.height(), 0, 32),
                "below the grid");
        assertEquals(FluidFillingLayout.NO_CELL, layout.cellAt(grid.x() + grid.width(), grid.y(), 0, 32),
                "right of the grid");
        assertNull(layout.cellOf(-1, 0, 32));
        assertNull(layout.cellOf(32, 0, 32));
        assertNotNull(layout.cellOf(31, 9, 32), "a scroll beyond the end is clamped");
    }

    @Test
    void thePartsOverlapNothingAndFitTheWindow() {
        List<Box> parts = List.of(layout.title(), layout.searchField(), layout.grid(), layout.scrollBar(),
                layout.selectedLine(), layout.inputSlot(), layout.nozzle(), layout.outputSlot(), layout.reasonLine(),
                layout.playerSlots());
        for (int a = 0; a < parts.size(); a++) {
            Box box = parts.get(a);
            assertTrue(box.x() >= FluidFillingLayout.MARGIN - 1 && box.y() >= FluidFillingLayout.TOP - 1
                    && box.x() + box.width() <= FluidFillingLayout.WIDTH - FluidFillingLayout.MARGIN + 1
                    && box.y() + box.height() <= layout.height(), "part " + a + " lies in the window: " + box);
            for (int b = a + 1; b < parts.size(); b++)
                assertFalse(box.overlaps(parts.get(b)), "part " + a + " overlaps part " + b);
        }
        assertTrue(layout.panel().x() >= layout.scrollBar().x() + layout.scrollBar().width(),
                "the panel stands right of the grid");
        assertTrue(layout.height() <= FluidFillingLayout.MAX_HEIGHT, "the window fits 240 px: " + layout.height());
        assertTrue(layout.inputSlot().x() < layout.nozzle().x() && layout.nozzle().x() < layout.outputSlot().x(),
                "input, nozzle, output from left to right");
        assertTrue(layout.title().y() < layout.searchField().y() && layout.searchField().y() < layout.grid().y(),
                "title, search, grid from top to bottom");
    }
}
