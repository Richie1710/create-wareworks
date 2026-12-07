package dev.wareworks.core.listdesk;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The List Desk's list sent to an open window (issue #59, spec §6): on opening the whole list in chunks, after that
 * only from the first changed line on.
 */
public final class DeskSync {
    /**
     * One packet's worth of lines.
     *
     * @param size  the list's whole size after this change
     * @param first the index of the first line in {@code lines}
     * @param lines the lines from {@code first} on, at most one chunk; may be empty when only the size changed
     * @param <T>   line type
     */
    public record Chunk<T>(int size, int first, List<T> lines) {
        public Chunk {
            if (size < 0 || first < 0 || first + lines.size() > size) {
                throw new IllegalArgumentException("chunk " + first + "+" + lines.size() + " of " + size);
            }
            lines = List.copyOf(lines);
        }
    }

    private DeskSync() {
    }

    /** The whole list {@code now}, as if nothing had been sent; always at least one chunk. */
    public static <T> List<Chunk<T>> full(List<T> now, int chunkSize) {
        return chunks(now, 0, chunkSize);
    }

    /** What turns {@code before} into {@code after}: nothing if they are equal, else everything from the first change. */
    public static <T> List<Chunk<T>> changes(List<T> before, List<T> after, int chunkSize) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        if (before.equals(after)) {
            return List.of();
        }
        int shorter = Math.min(before.size(), after.size());
        int first = 0;
        while (first < shorter && Objects.equals(before.get(first), after.get(first))) {
            first++;
        }
        return chunks(after, first, chunkSize);
    }

    /**
     * {@code shown} with {@code chunk} applied: cut to the chunk's size, then its lines written from its first index
     * on (appended where the list ends). Chunks of one change applied in order rebuild the list without gaps.
     *
     * @throws IllegalArgumentException if the chunk starts past the end of {@code shown}, i.e. a chunk was missed
     */
    public static <T> List<T> apply(List<T> shown, Chunk<T> chunk) {
        Objects.requireNonNull(shown, "shown");
        Objects.requireNonNull(chunk, "chunk");
        List<T> result = new ArrayList<>(shown.subList(0, Math.min(shown.size(), chunk.size())));
        if (chunk.first() > result.size()) {
            throw new IllegalArgumentException("chunk starts at " + chunk.first() + " past " + result.size());
        }
        for (int i = 0; i < chunk.lines().size(); i++) {
            int index = chunk.first() + i;
            if (index < result.size()) {
                result.set(index, chunk.lines().get(i));
            } else {
                result.add(chunk.lines().get(i));
            }
        }
        return List.copyOf(result);
    }

    private static <T> List<Chunk<T>> chunks(List<T> after, int first, int chunkSize) {
        Objects.requireNonNull(after, "after");
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize " + chunkSize);
        }
        int size = after.size();
        if (first >= size) {
            return List.of(new Chunk<>(size, size, List.of()));
        }
        List<Chunk<T>> chunks = new ArrayList<>();
        for (int start = first; start < size; start += chunkSize) {
            int end = Math.min(size, start + chunkSize);
            chunks.add(new Chunk<>(size, start, after.subList(start, end)));
        }
        return List.copyOf(chunks);
    }
}
