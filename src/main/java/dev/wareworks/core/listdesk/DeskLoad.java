package dev.wareworks.core.listdesk;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;

import dev.wareworks.core.terminal.ListEntry;

/**
 * Reads a clipboard's entries into List Desk lines (issue #59, spec §5.5), in one pass in clipboard order.
 * <p>
 * Only the icon and the amount count, never the text. An entry without an icon is skipped silently; an entry asking
 * for nothing is skipped and counted ({@link Report#skippedDone()}); a ticked entry asking for something comes back
 * unticked. A key seen again adds its amount at its first place. A new key whose ghost is too large, or that would
 * pass the list's byte budget, is counted once in {@link Report#tooLarge()}; one past
 * {@link ListDeskLimits#MAX_ENTRIES} distinct keys once in {@link Report#cutOff()}. Amounts are clamped at the end.
 */
public final class DeskLoad {
    /**
     * What a clipboard gave.
     *
     * @param lines       the lines in clipboard order, distinct and clamped
     * @param skippedDone entries with an icon that asked for nothing (per entry)
     * @param cutOff      distinct keys left out past {@link ListDeskLimits#MAX_ENTRIES}
     * @param tooLarge    distinct keys left out for the byte budget
     * @param <K>         item key type
     */
    public record Report<K>(List<DeskLine<K>> lines, int skippedDone, int cutOff, int tooLarge) {
        public Report {
            lines = List.copyOf(lines);
        }
    }

    private DeskLoad() {
    }

    /** Reads {@code entries}; {@code bytesOf} as for {@link DeskList}, called at most once per distinct key. */
    public static <K> Report<K> read(List<ListEntry<K>> entries, ToIntFunction<K> bytesOf) {
        Objects.requireNonNull(entries, "entries");
        Objects.requireNonNull(bytesOf, "bytesOf");
        Map<K, Long> taken = new LinkedHashMap<>();
        Set<K> refused = new HashSet<>();
        long bytes = 0;
        int skippedDone = 0;
        int cutOff = 0;
        int tooLarge = 0;
        for (ListEntry<K> entry : entries) {
            if (entry.key().isEmpty()) {
                continue;
            }
            if (entry.amount() <= 0) {
                skippedDone++;
                continue;
            }
            K key = entry.key().get();
            Long sum = taken.get(key);
            if (sum != null) {
                taken.put(key, sum + entry.amount());
                continue;
            }
            if (refused.contains(key)) {
                continue;
            }
            int size = bytesOf.applyAsInt(key);
            if (size < 0 || size > ListDeskLimits.MAX_GHOST_BYTES || bytes + size > ListDeskLimits.MAX_LIST_BYTES) {
                refused.add(key);
                tooLarge++;
            } else if (taken.size() >= ListDeskLimits.MAX_ENTRIES) {
                refused.add(key);
                cutOff++;
            } else {
                taken.put(key, (long) entry.amount());
                bytes += size;
            }
        }
        List<DeskLine<K>> lines = new ArrayList<>(taken.size());
        taken.forEach((key, amount) -> lines.add(new DeskLine<>(key, ListDeskLimits.clampAmount(amount))));
        return new Report<>(lines, skippedDone, cutOff, tooLarge);
    }
}
