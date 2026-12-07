package dev.wareworks.core.listdesk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.ToIntFunction;

/**
 * The list a List Desk holds (issue #59, spec §5.3 to §5.6): at most {@link ListDeskLimits#MAX_ENTRIES} distinct
 * ghosts in order, each with an amount, within a byte budget.
 * <p>
 * Every edit answers with an {@link Edit}. Edits aimed at a line by index ({@link #set}, {@link #remove},
 * {@link #setAmount}) carry the key the editor saw there, and are refused as {@link Edit#STALE} when another key sits there now, so an edit sent
 * from a screen that has not seen a removal yet never hits the wrong line.
 * <p>
 * <b>Byte budget.</b> {@code bytesOf} answers the size of a key as the content layer measures it; a negative answer
 * means it cannot be measured and counts as too large. A ghost larger than {@link ListDeskLimits#MAX_GHOST_BYTES} is
 * never listed, and the sum over the list never passes {@link ListDeskLimits#MAX_LIST_BYTES}. Each listed key is
 * measured once and its answer kept while it stays listed, so {@link #bytes()} never measures again.
 *
 * @param <K> item key type
 */
public final class DeskList<K> {
    /** The answer to an edit. */
    public enum Edit {
        /** The list changed. */
        CHANGED,
        /** The edit asked for what the list already holds. */
        UNCHANGED,
        /** The key is already listed at another line. */
        ALREADY_LISTED,
        /** The list holds {@link ListDeskLimits#MAX_ENTRIES} entries. */
        FULL,
        /** The ghost alone is larger than {@link ListDeskLimits#MAX_GHOST_BYTES} or cannot be measured. */
        GHOST_TOO_LARGE,
        /** The list would pass {@link ListDeskLimits#MAX_LIST_BYTES}. */
        LIST_TOO_LARGE,
        /** No line at that index. */
        NO_SUCH_LINE,
        /** Another key than the expected one sits at that index. */
        STALE
    }

    private final ToIntFunction<K> bytesOf;
    private final List<DeskLine<K>> lines = new ArrayList<>();
    private final Map<K, Integer> measured = new HashMap<>();
    private long bytes;
    private int revision;

    /**
     * @param bytesOf the size of a key in bytes, as the content layer measures it; negative if it cannot be measured.
     *                Must never throw.
     */
    public DeskList(ToIntFunction<K> bytesOf) {
        this.bytesOf = Objects.requireNonNull(bytesOf, "bytesOf");
    }

    /** The lines in order, as an unmodifiable copy. */
    public List<DeskLine<K>> lines() {
        return List.copyOf(lines);
    }

    public int size() {
        return lines.size();
    }

    public boolean isEmpty() {
        return lines.isEmpty();
    }

    /** The index of {@code key}'s line, -1 if it is not listed. */
    public int indexOf(K key) {
        Objects.requireNonNull(key, "key");
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).key().equals(key)) {
                return i;
            }
        }
        return -1;
    }

    /** Appends {@code key} with amount 1. */
    public Edit add(K key) {
        Objects.requireNonNull(key, "key");
        if (indexOf(key) >= 0) {
            return Edit.ALREADY_LISTED;
        }
        if (lines.size() >= ListDeskLimits.MAX_ENTRIES) {
            return Edit.FULL;
        }
        int size = measure(key);
        Edit budget = budget(size, 0);
        if (budget != null) {
            return budget;
        }
        lines.add(new DeskLine<>(key, 1));
        keep(key, size);
        revision++;
        return Edit.CHANGED;
    }

    /**
     * Puts {@code key} at {@code index} in place of the ghost there, if that line still shows {@code expected}; a new
     * key starts with amount 1.
     */
    public Edit set(int index, K expected, K key) {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(key, "key");
        if (index < 0 || index >= lines.size()) {
            return Edit.NO_SUCH_LINE;
        }
        K old = lines.get(index).key();
        if (!old.equals(expected)) {
            return Edit.STALE;
        }
        if (old.equals(key)) {
            return Edit.UNCHANGED;
        }
        if (indexOf(key) >= 0) {
            return Edit.ALREADY_LISTED;
        }
        int size = measure(key);
        Edit budget = budget(size, measured.get(old));
        if (budget != null) {
            return budget;
        }
        lines.set(index, new DeskLine<>(key, 1));
        forget(old);
        keep(key, size);
        revision++;
        return Edit.CHANGED;
    }

    /** Removes the line at {@code index} if it still shows {@code expected}; the lines after it move up. */
    public Edit remove(int index, K expected) {
        Objects.requireNonNull(expected, "expected");
        if (index < 0 || index >= lines.size()) {
            return Edit.NO_SUCH_LINE;
        }
        if (!lines.get(index).key().equals(expected)) {
            return Edit.STALE;
        }
        lines.remove(index);
        forget(expected);
        revision++;
        return Edit.CHANGED;
    }

    /** Sets the amount of the line at {@code index}, clamped, if it still shows {@code expected}. */
    public Edit setAmount(int index, K expected, long amount) {
        Objects.requireNonNull(expected, "expected");
        if (index < 0 || index >= lines.size()) {
            return Edit.NO_SUCH_LINE;
        }
        DeskLine<K> line = lines.get(index);
        if (!line.key().equals(expected)) {
            return Edit.STALE;
        }
        int clamped = ListDeskLimits.clampAmount(amount);
        if (line.amount() == clamped) {
            return Edit.UNCHANGED;
        }
        lines.set(index, new DeskLine<>(expected, clamped));
        revision++;
        return Edit.CHANGED;
    }

    /** Empties the list; true if there was anything to clear. */
    public boolean clear() {
        if (lines.isEmpty()) {
            return false;
        }
        lines.clear();
        measured.clear();
        bytes = 0;
        revision++;
        return true;
    }

    /**
     * Replaces the whole list (a load, or the saved list read back). Duplicates after the first occurrence are dropped,
     * a line whose ghost cannot be measured or is larger than {@link ListDeskLimits#MAX_GHOST_BYTES} is dropped,
     * adding stops once the byte total would pass {@link ListDeskLimits#MAX_LIST_BYTES}, and the list is cut at
     * {@link ListDeskLimits#MAX_ENTRIES}. Amounts are clamped again. Always counts as a change.
     */
    public void replace(List<DeskLine<K>> replacement) {
        Objects.requireNonNull(replacement, "replacement");
        Map<K, Integer> known = new HashMap<>(measured);
        lines.clear();
        measured.clear();
        bytes = 0;
        Set<K> seen = new HashSet<>();
        for (DeskLine<K> line : replacement) {
            if (lines.size() >= ListDeskLimits.MAX_ENTRIES) {
                break;
            }
            K key = Objects.requireNonNull(line, "line").key();
            if (!seen.add(key)) {
                continue;
            }
            Integer cached = known.get(key);
            int size = cached != null ? cached : bytesOf.applyAsInt(key);
            if (size < 0 || size > ListDeskLimits.MAX_GHOST_BYTES) {
                continue;
            }
            if (bytes + size > ListDeskLimits.MAX_LIST_BYTES) {
                break;
            }
            lines.add(new DeskLine<>(key, ListDeskLimits.clampAmount(line.amount())));
            keep(key, size);
        }
        revision++;
    }

    /** The sum of the measured sizes of the listed ghosts. */
    public long bytes() {
        return bytes;
    }

    /** Grows with every change; a screen compares it to know whether it has to be told. */
    public int revision() {
        return revision;
    }

    private int measure(K key) {
        Integer cached = measured.get(key);
        return cached != null ? cached : bytesOf.applyAsInt(key);
    }

    /** The refusal for adding a ghost of {@code size} in place of one of {@code replaced} bytes, null if it fits. */
    private Edit budget(int size, Integer replaced) {
        if (size < 0 || size > ListDeskLimits.MAX_GHOST_BYTES) {
            return Edit.GHOST_TOO_LARGE;
        }
        long total = bytes - (replaced == null ? 0 : replaced) + size;
        return total > ListDeskLimits.MAX_LIST_BYTES ? Edit.LIST_TOO_LARGE : null;
    }

    private void keep(K key, int size) {
        measured.put(key, size);
        bytes += size;
    }

    private void forget(K key) {
        Integer size = measured.remove(key);
        if (size != null) {
            bytes -= size;
        }
    }
}
