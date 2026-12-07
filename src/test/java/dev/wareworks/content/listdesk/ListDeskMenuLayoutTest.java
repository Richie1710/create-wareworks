package dev.wareworks.content.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.wareworks.content.listdesk.ListDeskMenuLayout.Box;

/** Where the List Desk window puts its parts (issue #59, spec §5.2): inside the smallest screen, nothing on another. */
class ListDeskMenuLayoutTest {
    private final ListDeskMenuLayout layout = new ListDeskMenuLayout();

    @Test
    void theWindowFitsTheSmallestScreen() {
        assertEquals(230, ListDeskMenuLayout.WIDTH);
        assertTrue(ListDeskMenuLayout.WIDTH <= 320, "width " + ListDeskMenuLayout.WIDTH);
        assertTrue(layout.height() <= 240, "height " + layout.height());
    }

    @Test
    void theGridHasSevenColumnsOnePagePerRow() {
        assertEquals(7, ListDeskMenuLayout.COLUMNS);
        for (int row = 0; row < ListDeskMenuLayout.VISIBLE_ROWS; row++) {
            for (int column = 0; column < ListDeskMenuLayout.COLUMNS; column++) {
                Box cell = layout.cell(row, column);
                assertEquals(layout.cell(row, 0).y(), cell.y(), "cells of one row share y");
                assertEquals(ListDeskMenuLayout.SLOT, cell.width());
                if (column > 0)
                    assertEquals(18, cell.x() - layout.cell(row, column - 1).x(), "neighbours 18 apart");
            }
            if (row > 0)
                assertEquals(18, layout.cell(row, 0).y() - layout.cell(row - 1, 0).y(), "rows 18 apart");
        }
    }

    @Test
    void nothingOverlaps() {
        Map<String, Box> parts = new LinkedHashMap<>();
        for (int row = 0; row < ListDeskMenuLayout.VISIBLE_ROWS; row++)
            for (int column = 0; column < ListDeskMenuLayout.COLUMNS; column++)
                parts.put("cell " + row + "/" + column, layout.cell(row, column));
        parts.put("pageLabels", layout.pageLabels());
        parts.put("scrollBar", layout.scrollBar());
        parts.put("title", layout.title());
        parts.put("clipboardSlot", layout.clipboardSlot());
        for (ListDeskButton button : ListDeskButton.values())
            parts.put("button " + button, layout.button(button));
        parts.put("detailLine", layout.detailLine());
        parts.put("statusLine", layout.statusLine());
        parts.put("playerLabel", new Box(layout.playerSlotsX(), layout.playerLabelY(), 9 * 18,
                ListDeskMenuLayout.LABEL_HEIGHT));
        parts.put("playerSlots", new Box(layout.playerSlotsX(), layout.playerSlotsY(), 162, 76));

        List<String> problems = new ArrayList<>();
        Box window = new Box(0, 0, ListDeskMenuLayout.WIDTH, layout.height());
        for (Map.Entry<String, Box> part : parts.entrySet())
            if (!inside(part.getValue(), window))
                problems.add(part.getKey() + " leaves the window: " + part.getValue());
        List<Map.Entry<String, Box>> list = new ArrayList<>(parts.entrySet());
        for (int i = 0; i < list.size(); i++)
            for (int j = i + 1; j < list.size(); j++)
                if (list.get(i).getValue().overlaps(list.get(j).getValue()))
                    problems.add(list.get(i).getKey() + " overlaps " + list.get(j).getKey());
        // The amount field lies inside its detail line and on nothing else.
        Box field = layout.amountField();
        if (!inside(field, layout.detailLine()))
            problems.add("the amount field leaves the detail line: " + field);
        for (Map.Entry<String, Box> part : parts.entrySet())
            if (!part.getKey().equals("detailLine") && field.overlaps(part.getValue()))
                problems.add("the amount field overlaps " + part.getKey());
        // The name before the field and the stacks after it stay inside the line, off the field.
        Box name = layout.detailName();
        Box stacks = layout.detailStacks();
        for (Box text : List.of(name, stacks)) {
            if (!inside(text, layout.detailLine()))
                problems.add("a detail text leaves the line: " + text);
            if (text.overlaps(field))
                problems.add("a detail text overlaps the field: " + text);
        }
        if (!problems.isEmpty())
            fail(String.join("\n", problems));
    }

    @Test
    void theButtonsShareOneRow() {
        Box load = layout.button(ListDeskButton.LOAD);
        Box write = layout.button(ListDeskButton.WRITE);
        Box clear = layout.button(ListDeskButton.CLEAR);
        assertEquals(load.y(), write.y());
        assertEquals(load.y(), clear.y());
        assertTrue(load.x() < write.x() && write.x() < clear.x(), "Load, Write, Clear from left to right");
    }

    @Test
    void theScrollReachesTheLastPage() {
        assertEquals(1, ListDeskMenuLayout.gridRows(0));
        assertEquals(1, ListDeskMenuLayout.gridRows(6));
        assertEquals(2, ListDeskMenuLayout.gridRows(7));
        assertEquals(19, ListDeskMenuLayout.gridRows(127));
        assertEquals(19, ListDeskMenuLayout.gridRows(128));
        assertEquals(14, ListDeskMenuLayout.maxScroll(128));
    }

    private static boolean inside(Box inner, Box outer) {
        return inner.x() >= outer.x() && inner.y() >= outer.y() && inner.x() + inner.width() <= outer.x() + outer.width()
                && inner.y() + inner.height() <= outer.y() + outer.height();
    }
}
