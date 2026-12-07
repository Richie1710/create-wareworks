package dev.wareworks.core.listdesk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

/** The List Desk's window sync (issue #59): the whole list in chunks of 32 on open, then only from the first change. */
class DeskSyncTest {
    private static List<String> list(int count) {
        List<String> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            list.add("k" + i);
        }
        return list;
    }

    private static List<String> applyAll(List<String> shown, List<DeskSync.Chunk<String>> chunks) {
        List<String> result = shown;
        for (DeskSync.Chunk<String> chunk : chunks) {
            result = DeskSync.apply(result, chunk);
        }
        return result;
    }

    @Test
    void aFirstOpenSendsEverythingInChunksOf32() {
        List<DeskSync.Chunk<String>> chunks = DeskSync.full(list(128), ListDeskLimits.SYNC_CHUNK);
        assertEquals(4, chunks.size());
        assertEquals(List.of(0, 32, 64, 96), chunks.stream().map(DeskSync.Chunk::first).toList());
        chunks.forEach(chunk -> {
            assertEquals(128, chunk.size());
            assertEquals(32, chunk.lines().size());
        });
        assertEquals(list(128), applyAll(List.of(), chunks));
    }

    @Test
    void anEmptyListStillSendsOneChunk() {
        List<DeskSync.Chunk<String>> chunks = DeskSync.full(List.<String>of(), 32);
        assertEquals(List.of(new DeskSync.Chunk<String>(0, 0, List.of())), chunks);
        assertEquals(List.of(), applyAll(List.of("stale"), chunks));
    }

    @Test
    void anUnchangedListSendsNothing() {
        assertTrue(DeskSync.changes(list(128), list(128), 32).isEmpty());
        assertTrue(DeskSync.changes(List.<String>of(), List.<String>of(), 32).isEmpty());
    }

    @Test
    void aRemovalSendsFromTheFirstChangeOn() {
        List<String> after = list(128);
        after.remove(100);
        List<DeskSync.Chunk<String>> chunks = DeskSync.changes(list(128), after, 32);
        assertEquals(1, chunks.size());
        assertEquals(100, chunks.get(0).first());
        assertEquals(27, chunks.get(0).lines().size());
        assertEquals(127, chunks.get(0).size());
        assertEquals(after, applyAll(list(128), chunks));
    }

    @Test
    void aShrinkAtTheEndSendsOnlyTheSize() {
        List<String> after = list(128);
        after.remove(127);
        List<DeskSync.Chunk<String>> chunks = DeskSync.changes(list(128), after, 32);
        assertEquals(List.of(new DeskSync.Chunk<String>(127, 127, List.of())), chunks);
        assertEquals(after, applyAll(list(128), chunks));
    }

    @Test
    void applyingTheChangesRebuildsTheList() {
        Random random = new Random(59);
        for (int run = 0; run < 10_000; run++) {
            List<String> before = new ArrayList<>();
            int size = random.nextInt(129);
            for (int i = 0; i < size; i++) {
                before.add("v" + random.nextInt(200));
            }
            List<String> after = new ArrayList<>(before);
            int edits = random.nextInt(6);
            for (int e = 0; e < edits; e++) {
                switch (random.nextInt(4)) {
                    case 0 -> {
                        if (after.size() < 128) {
                            after.add(random.nextInt(after.size() + 1), "n" + random.nextInt(200));
                        }
                    }
                    case 1 -> {
                        if (!after.isEmpty()) {
                            after.remove(random.nextInt(after.size()));
                        }
                    }
                    case 2 -> {
                        if (!after.isEmpty()) {
                            after.set(random.nextInt(after.size()), "s" + random.nextInt(200));
                        }
                    }
                    default -> {
                        if (random.nextBoolean()) {
                            after.clear();
                        }
                    }
                }
            }
            List<DeskSync.Chunk<String>> chunks = DeskSync.changes(before, after, 32);
            assertEquals(before.equals(after), chunks.isEmpty(), "run " + run);
            assertEquals(after, applyAll(before, chunks), "run " + run);
            assertEquals(after, applyAll(List.of(), DeskSync.full(after, 32)), "run " + run);
        }
    }
}
