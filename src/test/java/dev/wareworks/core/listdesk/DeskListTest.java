package dev.wareworks.core.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.listdesk.DeskList.Edit;

/** The List Desk's list (issue #59): every edit rule, the 128-entry cap and the byte budget. */
class DeskListTest {
    private final Map<String, Integer> sizes = new HashMap<>();
    private final Map<String, Integer> measured = new HashMap<>();
    private final DeskList<String> list = new DeskList<>(key -> {
        measured.merge(key, 1, Integer::sum);
        return sizes.getOrDefault(key, 10);
    });

    private void fill(String... keys) {
        for (String key : keys) {
            assertEquals(Edit.CHANGED, list.add(key));
        }
    }

    @Test
    void addAppendsWithAmountOne() {
        assertTrue(list.isEmpty());
        assertEquals(Edit.CHANGED, list.add("iron"));
        assertEquals(List.of(new DeskLine<>("iron", 1)), list.lines());
        assertEquals(1, list.size());
        assertFalse(list.isEmpty());
    }

    @Test
    void aDuplicateIsRefusedAndKeepsItsLine() {
        fill("iron", "glass");
        assertEquals(Edit.ALREADY_LISTED, list.add("iron"));
        assertEquals(Edit.ALREADY_LISTED, list.set(1, "glass", "iron"));
        assertEquals(Edit.UNCHANGED, list.set(0, "iron", "iron"));
        assertEquals(0, list.indexOf("iron"));
        assertEquals(-1, list.indexOf("coal"));
        assertEquals(2, list.size());
    }

    @Test
    void setReplacesTheGhostWithAmountOne() {
        fill("iron");
        assertEquals(Edit.CHANGED, list.setAmount(0, "iron", 64));
        assertEquals(Edit.CHANGED, list.set(0, "iron", "glass"));
        assertEquals(List.of(new DeskLine<>("glass", 1)), list.lines());
        assertEquals(Edit.UNCHANGED, list.set(0, "glass", "glass"));
        assertEquals(1, list.lines().get(0).amount());
    }

    @Test
    void removeClosesTheGap() {
        fill("a", "b", "c");
        assertEquals(Edit.CHANGED, list.remove(1, "b"));
        assertEquals(List.of(new DeskLine<>("a", 1), new DeskLine<>("c", 1)), list.lines());
        assertEquals(Edit.NO_SUCH_LINE, list.remove(2, "c"));
    }

    @Test
    void staleEditsAreRefused() {
        fill("a", "b", "c");
        List<DeskLine<String>> before = list.lines();
        int revision = list.revision();
        assertEquals(Edit.STALE, list.remove(1, "c"));
        assertEquals(Edit.STALE, list.setAmount(1, "a", 5));
        assertEquals(Edit.STALE, list.set(1, "c", "x"));
        assertEquals(Edit.STALE, list.set(1, "a", "c"));
        assertEquals(before, list.lines());
        assertEquals(revision, list.revision());
    }

    @Test
    void amountsAreClampedToOneAndAMillion() {
        fill("iron");
        list.setAmount(0, "iron", 0);
        assertEquals(1, list.lines().get(0).amount());
        list.setAmount(0, "iron", -5);
        assertEquals(1, list.lines().get(0).amount());
        list.setAmount(0, "iron", 1_000_001);
        assertEquals(1_000_000, list.lines().get(0).amount());
        list.setAmount(0, "iron", Long.MAX_VALUE);
        assertEquals(1_000_000, list.lines().get(0).amount());
        list.setAmount(0, "iron", 64);
        assertEquals(64, list.lines().get(0).amount());
        assertEquals(Edit.UNCHANGED, list.setAmount(0, "iron", 64));
    }

    @Test
    void outOfRangeIndicesChangeNothing() {
        fill("a", "b");
        int revision = list.revision();
        assertEquals(Edit.NO_SUCH_LINE, list.set(-1, "a", "x"));
        assertEquals(Edit.NO_SUCH_LINE, list.set(list.size(), "a", "x"));
        assertEquals(Edit.NO_SUCH_LINE, list.setAmount(128, "a", 5));
        assertEquals(Edit.NO_SUCH_LINE, list.remove(-1, "a"));
        assertEquals(revision, list.revision());
        assertEquals(2, list.size());
    }

    @Test
    void theListHoldsAt128Entries() {
        for (int i = 0; i < 128; i++) {
            assertEquals(Edit.CHANGED, list.add("k" + i));
        }
        assertEquals(Edit.FULL, list.add("k128"));
        assertEquals(128, list.size());
    }

    @Test
    void theByteBudgetHolds() {
        int ghost = ListDeskLimits.MAX_GHOST_BYTES;
        int fit = ListDeskLimits.MAX_LIST_BYTES / ghost;
        assertTrue(fit >= 2 && fit < ListDeskLimits.MAX_ENTRIES, "the budget, not the entry cap, ends this list");
        sizes.put("huge", ghost + 1);
        sizes.put("broken", -1);
        assertEquals(Edit.GHOST_TOO_LARGE, list.add("huge"));
        sizes.put("big", ghost);
        assertEquals(Edit.CHANGED, list.add("big"));
        assertTrue(list.clear());

        for (int i = 0; i <= fit; i++) {
            sizes.put("b" + i, ghost);
        }
        for (int i = 0; i < fit; i++) {
            assertEquals(Edit.CHANGED, list.add("b" + i));
        }
        long full = (long) fit * ghost;
        assertTrue(full <= ListDeskLimits.MAX_LIST_BYTES && full + ghost > ListDeskLimits.MAX_LIST_BYTES);
        assertEquals(full, list.bytes());
        assertEquals(Edit.LIST_TOO_LARGE, list.add("b" + fit));
        assertEquals(Edit.GHOST_TOO_LARGE, list.add("broken"));
        assertEquals(Edit.CHANGED, list.set(5, "b5", "b" + fit));
        assertEquals(full, list.bytes());
        assertEquals(fit, list.size());
    }

    @Test
    void theLimitsStayAsDecided() {
        assertEquals(2 * 1024, ListDeskLimits.MAX_GHOST_BYTES);
        assertEquals(128 * 1024, ListDeskLimits.MAX_LIST_BYTES);
    }

    @Test
    void clearEmptiesTheList() {
        fill("a", "b");
        int revision = list.revision();
        assertTrue(list.clear());
        assertFalse(list.clear());
        assertTrue(list.isEmpty());
        assertEquals(0L, list.bytes());
        assertEquals(revision + 1, list.revision());
    }

    @Test
    void replaceDropsDuplicatesAndCuts() {
        List<DeskLine<String>> lines = new ArrayList<>();
        for (int i = 0; i < 130; i++) {
            lines.add(i == 5 ? new DeskLine<>("k0", 99) : new DeskLine<>("k" + i, i + 1));
        }
        int revision = list.revision();
        list.replace(lines);
        assertEquals(128, list.size());
        assertEquals(new DeskLine<>("k0", 1), list.lines().get(0));
        assertEquals(new DeskLine<>("k6", 7), list.lines().get(5));
        assertEquals(new DeskLine<>("k128", 129), list.lines().get(127));
        assertEquals(-1, list.indexOf("k129"));
        assertEquals(revision + 1, list.revision());
    }

    @Test
    void replaceKeepsTheByteBudget() {
        List<DeskLine<String>> lines = new ArrayList<>();
        int size = ListDeskLimits.MAX_GHOST_BYTES * 7 / 8;
        int kept = ListDeskLimits.MAX_LIST_BYTES / size;
        int offered = kept + 4;
        assertTrue(offered < ListDeskLimits.MAX_ENTRIES, "the budget, not the entry cap, cuts this list");
        sizes.put("huge", ListDeskLimits.MAX_GHOST_BYTES + 1);
        sizes.put("broken", -1);
        lines.add(new DeskLine<>("huge", 1));
        lines.add(new DeskLine<>("broken", 1));
        List<String> mid = new ArrayList<>();
        for (int i = 0; i < offered; i++) {
            sizes.put("m" + i, size);
            mid.add("m" + i);
            lines.add(new DeskLine<>("m" + i, 2));
        }
        list.replace(lines);
        assertEquals(mid.subList(0, kept), list.lines().stream().map(DeskLine::key).toList());
        assertTrue(list.bytes() <= ListDeskLimits.MAX_LIST_BYTES);
        assertEquals((long) kept * size, list.bytes());
        list.bytes();
        list.lines();
        measured.values().forEach(count -> assertEquals(1, count));
    }

    @Test
    void anUnknownKeyIsNeverMeasuredTwiceWhileListed() {
        fill("a", "b");
        list.bytes();
        list.setAmount(1, "b", 7);
        list.bytes();
        assertEquals(Map.of("a", 1, "b", 1), measured);
    }
}
