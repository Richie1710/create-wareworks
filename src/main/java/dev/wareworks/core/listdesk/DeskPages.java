package dev.wareworks.core.listdesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Lays List Desk lines out as clipboard pages by the Schematicannon's rule ({@code MaterialChecklist
 * #createWrittenClipboard}, issue #59, spec §5.4): before the 8th, 15th, ... entry the current page gets a trailing
 * {@code ">>>"} separator and a new page starts; the last page never ends with one; no lines, no pages.
 */
public final class DeskPages {
    private DeskPages() {
    }

    /** The pages; {@link Optional#empty()} is the {@code ">>>"} separator. */
    public static <K> List<List<Optional<DeskLine<K>>>> layout(List<DeskLine<K>> lines) {
        Objects.requireNonNull(lines, "lines");
        List<List<Optional<DeskLine<K>>>> pages = new ArrayList<>();
        List<Optional<DeskLine<K>>> page = new ArrayList<>();
        int written = 0;
        for (DeskLine<K> line : lines) {
            if (written == ListDeskLimits.ENTRIES_PER_PAGE) {
                written = 0;
                page.add(Optional.empty());
                pages.add(List.copyOf(page));
                page = new ArrayList<>();
            }
            written++;
            page.add(Optional.of(Objects.requireNonNull(line, "line")));
        }
        if (!page.isEmpty()) {
            pages.add(List.copyOf(page));
        }
        return List.copyOf(pages);
    }
}
