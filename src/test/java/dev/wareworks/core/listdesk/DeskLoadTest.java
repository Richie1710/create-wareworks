package dev.wareworks.core.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.ToIntFunction;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.terminal.ListEntry;

/** Reading a clipboard into the List Desk (issue #59): open lines in order, duplicates summed, bounded. */
class DeskLoadTest {
    private final Map<String, Integer> sizes = new HashMap<>();
    private final ToIntFunction<String> bytesOf = key -> sizes.getOrDefault(key, 10);

    private DeskLoad.Report<String> read(List<ListEntry<String>> entries) {
        return DeskLoad.read(entries, bytesOf);
    }

    private static void assertNoCounts(DeskLoad.Report<String> report) {
        assertEquals(0, report.skippedDone());
        assertEquals(0, report.cutOff());
        assertEquals(0, report.tooLarge());
    }

    @Test
    void linesWithoutAnItemAreSkippedSilently() {
        DeskLoad.Report<String> report = read(List.of(ListEntry.separator(0, 0),
                new ListEntry<>(0, 1, Optional.empty(), 5, true), ListEntry.of(0, 2, "iron", 3),
                new ListEntry<>(0, 3, Optional.empty(), 0, false)));
        assertEquals(List.of(new DeskLine<>("iron", 3)), report.lines());
        assertNoCounts(report);
    }

    @Test
    void tickedLinesComeBackUnticked() {
        DeskLoad.Report<String> report = read(List.of(ListEntry.checked(0, 0, "iron", 5)));
        assertEquals(List.of(new DeskLine<>("iron", 5)), report.lines());
        assertNoCounts(report);
    }

    @Test
    void amountZeroLinesAreSkippedAndCounted() {
        DeskLoad.Report<String> report = read(List.of(ListEntry.checked(0, 0, "a", 0),
                ListEntry.checked(0, 1, "b", 0), ListEntry.checked(0, 2, "c", 0), ListEntry.of(0, 3, "d", 0)));
        assertTrue(report.lines().isEmpty());
        assertEquals(4, report.skippedDone());
        assertEquals(0, report.cutOff());
        assertEquals(0, report.tooLarge());
    }

    @Test
    void duplicatesAreSummedAtTheirFirstPlaceThenClamped() {
        DeskLoad.Report<String> report = read(List.of(ListEntry.of(0, 0, "iron", 600_000),
                ListEntry.of(0, 1, "glass", 3), ListEntry.of(0, 2, "iron", 600_000)));
        assertEquals(List.of(new DeskLine<>("iron", 1_000_000), new DeskLine<>("glass", 3)), report.lines());
        assertNoCounts(report);
    }

    @Test
    void past128DistinctEntriesTheRestIsCounted() {
        List<ListEntry<String>> entries = new ArrayList<>();
        for (int i = 0; i < 130; i++) {
            entries.add(ListEntry.of(i / 7, i % 7, "k" + i, 1));
        }
        entries.add(ListEntry.of(20, 0, "k0", 4));
        entries.add(ListEntry.of(20, 1, "k129", 4));
        DeskLoad.Report<String> report = read(entries);
        assertEquals(128, report.lines().size());
        assertEquals(new DeskLine<>("k0", 5), report.lines().get(0));
        assertEquals(new DeskLine<>("k127", 1), report.lines().get(127));
        assertEquals(2, report.cutOff());
        assertEquals(0, report.skippedDone());
        assertEquals(0, report.tooLarge());
    }

    @Test
    void tooLargeGhostsAreCounted() {
        sizes.put("huge", ListDeskLimits.MAX_GHOST_BYTES + 1);
        DeskLoad.Report<String> one = read(List.of(ListEntry.of(0, 0, "huge", 1), ListEntry.of(0, 1, "huge", 2),
                ListEntry.of(0, 2, "iron", 1)));
        assertEquals(1, one.tooLarge());
        assertEquals(List.of(new DeskLine<>("iron", 1)), one.lines());

        int size = ListDeskLimits.MAX_GHOST_BYTES * 7 / 8;
        int kept = ListDeskLimits.MAX_LIST_BYTES / size;
        int offered = kept + 3;
        assertTrue(offered < ListDeskLimits.MAX_ENTRIES, "the budget, not the entry cap, ends this load");
        List<ListEntry<String>> entries = new ArrayList<>();
        for (int i = 0; i < offered; i++) {
            sizes.put("m" + i, size);
            entries.add(ListEntry.of(i / 7, i % 7, "m" + i, 1));
        }
        DeskLoad.Report<String> many = read(entries);
        assertEquals(kept, many.lines().size());
        assertEquals("m" + (kept - 1), many.lines().get(kept - 1).key());
        assertEquals(3, many.tooLarge());
        assertEquals(0, many.cutOff());
        assertFalse(many.lines().stream().anyMatch(line -> line.key().equals("m" + kept)));
    }

    @Test
    void aMaterialListLoadsOnlyItsOpenLines() {
        List<ListEntry<String>> entries = new ArrayList<>();
        entries.add(new ListEntry<>(0, 0, Optional.empty(), 0, false));
        for (int i = 0; i < 9; i++) {
            if (i == 6) {
                entries.add(ListEntry.separator(0, 7));
            }
            entries.add(ListEntry.of(i < 6 ? 0 : 1, i, "open" + i, i + 1));
        }
        for (int i = 0; i < 6; i++) {
            if (i == 5) {
                entries.add(new ListEntry<>(1, 9, Optional.empty(), 0, true));
            }
            entries.add(ListEntry.checked(1, 3 + i, "done" + i, 0));
        }
        DeskLoad.Report<String> report = read(entries);
        List<DeskLine<String>> expected = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            expected.add(new DeskLine<>("open" + i, i + 1));
        }
        assertEquals(expected, report.lines());
        assertEquals(6, report.skippedDone());
        assertEquals(0, report.cutOff());
        assertEquals(0, report.tooLarge());
    }
}
