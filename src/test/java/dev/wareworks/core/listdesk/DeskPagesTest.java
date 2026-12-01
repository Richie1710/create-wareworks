package dev.wareworks.core.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** The List Desk's lines laid out as clipboard pages, by the Schematicannon's rule (issue #59). */
class DeskPagesTest {
    private static List<DeskLine<String>> lines(int count) {
        List<DeskLine<String>> lines = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            lines.add(new DeskLine<>("k" + i, i + 1));
        }
        return lines;
    }

    @Test
    void sevenEntriesMakeOnePageWithoutSeparator() {
        List<List<Optional<DeskLine<String>>>> pages = DeskPages.layout(lines(7));
        assertEquals(1, pages.size());
        assertEquals(7, pages.get(0).size());
        assertTrue(pages.get(0).stream().allMatch(Optional::isPresent));
        assertEquals(1, ListDeskLimits.pages(7));
    }

    @Test
    void theEighthEntryOpensAPageAfterASeparator() {
        List<List<Optional<DeskLine<String>>>> pages = DeskPages.layout(lines(8));
        assertEquals(List.of(8, 1), pages.stream().map(List::size).toList());
        assertEquals(Optional.empty(), pages.get(0).get(7));
        assertEquals(Optional.of(new DeskLine<>("k7", 8)), pages.get(1).get(0));
        assertEquals(2, ListDeskLimits.pages(8));
    }

    @Test
    void aFullListIs19Pages() {
        List<List<Optional<DeskLine<String>>>> pages = DeskPages.layout(lines(128));
        assertEquals(19, pages.size());
        long separators = pages.stream().flatMap(List::stream).filter(Optional::isEmpty).count();
        assertEquals(18, separators);
        assertEquals(2, pages.get(18).size());
        assertTrue(pages.get(18).get(1).isPresent());
        assertEquals(19, ListDeskLimits.pages(128));
    }

    @Test
    void noLinesNoPages() {
        assertTrue(DeskPages.layout(List.<DeskLine<String>>of()).isEmpty());
        assertEquals(0, ListDeskLimits.pages(0));
    }
}
