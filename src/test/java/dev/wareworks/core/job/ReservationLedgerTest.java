package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.warehouse.LocationKind;

class ReservationLedgerTest {
    private static final String DIAMOND = "diamond";
    private static final String IRON = "iron";
    private static final String A = "chest-a";
    private static final String B = "chest-b";
    private static final String IN = "input";
    private static final String OUT = "output";
    private static final UUID JOB1 = id(1);
    private static final UUID JOB2 = id(2);
    private static final UUID JOB3 = id(3);
    private static final UUID REQ1 = id(101);
    private static final UUID REQ2 = id(102);

    private final ReservationLedger<String, String> ledger = new ReservationLedger<>();

    private static UUID id(long n) {
        return new UUID(0L, n);
    }

    private static Reservation<String, String> reservation(UUID job, Reservation.Kind kind, String location, String key,
            int amount, UUID request) {
        return new Reservation<>(job, kind, location, key, amount, Optional.ofNullable(request));
    }

    @Test
    void emptyLedger() {
        assertTrue(ledger.isEmpty());
        assertEquals(0, ledger.size());
        assertEquals(0, ledger.reservedCapacity(A));
        assertEquals(0, ledger.reservedCapacity(A, DIAMOND));
        assertEquals(0, ledger.reservedCapacityFor(DIAMOND));
        assertEquals(0, ledger.reservedStock(A, DIAMOND));
        assertEquals(0, ledger.reservedStock(DIAMOND));
        assertEquals(0, ledger.reservedStockNotBackingRequests(DIAMOND));
        assertEquals(0, ledger.inTransit(DIAMOND));
        assertEquals(0, ledger.committedToRequest(REQ1));
        assertEquals(List.of(), ledger.reservations());
        assertEquals(List.of(), ledger.reservationsOf(JOB1));
        assertEquals(Set.of(), ledger.jobIds());
    }

    @Test
    void capacityAggregatesPerLocationAndKey() {
        ledger.reserveCapacity(JOB1, A, DIAMOND, 10);
        ledger.reserveCapacity(JOB2, A, IRON, 5);
        ledger.reserveCapacity(JOB3, B, DIAMOND, 7);
        assertEquals(15, ledger.reservedCapacity(A));
        assertEquals(10, ledger.reservedCapacity(A, DIAMOND));
        assertEquals(5, ledger.reservedCapacity(A, IRON));
        assertEquals(7, ledger.reservedCapacity(B));
        // Per key over all locations: what is on its way into the warehouse, the number a stock rule's maximum is
        // measured against (M15, issue #3).
        assertEquals(17, ledger.reservedCapacityFor(DIAMOND));
        assertEquals(5, ledger.reservedCapacityFor(IRON));
        assertEquals(0, ledger.reservedCapacityFor("gold"));
        assertEquals(22, ledger.totalReservedCapacity());
        assertEquals(0, ledger.totalReservedStock());
        assertEquals(List.of(JOB1, JOB2, JOB3), List.copyOf(ledger.jobIds()));
    }

    @Test
    void reservationsAtALocation() {
        ledger.reserveCapacity(JOB1, A, DIAMOND, 10);
        ledger.reserveStock(JOB2, A, IRON, 4, REQ1);
        ledger.reserveCapacity(JOB3, B, IRON, 7);
        ledger.reserveTransit(JOB3, OUT, IRON, 3, REQ2);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, A, DIAMOND, 10, null),
                reservation(JOB2, Reservation.Kind.STOCK, A, IRON, 4, REQ1)), ledger.reservationsAt(A));
        assertEquals(List.of(reservation(JOB3, Reservation.Kind.CAPACITY, B, IRON, 7, null)), ledger.reservationsAt(B));
        assertEquals(List.of(reservation(JOB3, Reservation.Kind.TRANSIT, OUT, IRON, 3, REQ2)),
                ledger.readOnlyView().reservationsAt(OUT), "the read-only view delegates");
        assertEquals(List.of(), ledger.reservationsAt(IN));
        ledger.releaseJob(JOB1);
        assertEquals(List.of(reservation(JOB2, Reservation.Kind.STOCK, A, IRON, 4, REQ1)), ledger.reservationsAt(A));
        assertThrows(UnsupportedOperationException.class, () -> ledger.reservationsAt(A).clear());
    }

    @Test
    void reservingReplacesTheReservationOfTheSameKind() {
        ledger.reserveCapacity(JOB1, A, DIAMOND, 10);
        ledger.reserveCapacity(JOB1, B, DIAMOND, 4);
        assertEquals(0, ledger.reservedCapacity(A), "the old target is released");
        assertEquals(4, ledger.reservedCapacity(B));
        ledger.reserveStock(JOB1, A, DIAMOND, 3);
        assertEquals(2, ledger.size());
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, DIAMOND, 4, null),
                reservation(JOB1, Reservation.Kind.STOCK, A, DIAMOND, 3, null)), ledger.reservationsOf(JOB1));
        ledger.reserveCapacity(JOB1, B, DIAMOND, 0);
        assertEquals(0, ledger.reservedCapacity(B), "an amount of 0 releases");
        assertEquals(3, ledger.reservedStock(DIAMOND));
    }

    @Test
    void releasingTwiceIsHarmless() {
        ledger.reserveStock(JOB1, A, DIAMOND, 8, REQ1);
        ledger.reserveCapacity(JOB1, B, DIAMOND, 8);
        ledger.reserveCapacity(JOB2, B, IRON, 2);
        assertTrue(ledger.releaseJob(JOB1));
        assertFalse(ledger.releaseJob(JOB1));
        assertFalse(ledger.releaseJob(id(999)));
        assertEquals(0, ledger.release(JOB1, Reservation.Kind.STOCK));
        assertEquals(2, ledger.release(JOB2, Reservation.Kind.CAPACITY));
        assertEquals(0, ledger.release(JOB2, Reservation.Kind.CAPACITY));
        assertTrue(ledger.isEmpty());
        assertEquals(0, ledger.totalReservedCapacity());
        assertEquals(0, ledger.totalReservedStock());
        assertEquals(0, ledger.committedToRequest(REQ1));
    }

    @Test
    void adjustSetsEveryReservationOfTheJob() {
        ledger.reserveCapacity(JOB1, A, DIAMOND, 32);
        ledger.reserveStock(JOB1, B, DIAMOND, 32, REQ1);
        assertTrue(ledger.adjust(JOB1, 20));
        assertEquals(20, ledger.reservedCapacity(A));
        assertEquals(20, ledger.reservedStock(B, DIAMOND));
        assertEquals(20, ledger.committedToRequest(REQ1));
        assertTrue(ledger.adjust(JOB1, 0));
        assertTrue(ledger.isEmpty());
        assertFalse(ledger.adjust(JOB1, 5), "unknown jobs are not created");
        assertThrows(IllegalArgumentException.class, () -> ledger.adjust(JOB1, -1));
    }

    @Test
    void invalidReservationsAreRejectedWithoutChanges() {
        assertThrows(IllegalArgumentException.class, () -> ledger.reserveCapacity(JOB1, A, DIAMOND, -1));
        assertThrows(NullPointerException.class, () -> ledger.reserveStock(JOB1, null, DIAMOND, 1));
        assertTrue(ledger.isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> reservation(JOB1, Reservation.Kind.CAPACITY, A, DIAMOND, 1, REQ1));
        assertThrows(IllegalArgumentException.class, () -> reservation(JOB1, Reservation.Kind.STOCK, A, DIAMOND, 0, null));
    }

    @Test
    void stockViewsSeparateRequestBackedReservations() {
        ledger.reserveStock(JOB1, A, DIAMOND, 10, REQ1);
        ledger.reserveStock(JOB2, B, DIAMOND, 4);
        ledger.reserveTransit(JOB3, OUT, DIAMOND, 6, REQ2);
        assertEquals(14, ledger.reservedStock(DIAMOND));
        assertEquals(10, ledger.reservedStock(A, DIAMOND));
        assertEquals(4, ledger.reservedStockNotBackingRequests(DIAMOND));
        assertEquals(6, ledger.inTransit(DIAMOND));
        assertEquals(6, ledger.inTransitBackingRequests(DIAMOND));
        assertEquals(10, ledger.committedToRequest(REQ1));
        assertEquals(6, ledger.committedToRequest(REQ2));
        assertEquals(6, ledger.totalInTransit());
    }

    /** M2 note: a reservation backing an open request is inside the request's remaining amount already. */
    @Test
    void availableStockNeverSubtractsARequestTwice() {
        long indexed = 64;
        assertEquals(32, ledger.availableStock(DIAMOND, indexed, 32), "the request alone promises 32");

        TransportJob<String, String> job = TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 32, REQ1);
        ledger.track(job);
        assertEquals(32, ledger.reservedStock(DIAMOND));
        assertEquals(32, ledger.availableStock(DIAMOND, indexed, 32),
                "a naive index - reserved - remaining would report 0 here");

        job = job.withPicked(32);
        ledger.track(job);
        indexed = 32; // the source was re-snapshotted after the pick
        assertEquals(32, ledger.availableStock(DIAMOND, indexed, 32), "items in the head are not owed from storage");

        job = job.plusDelivered(32);
        ledger.track(job);
        assertEquals(32, ledger.availableStock(DIAMOND, indexed, 0), "request finished");

        ledger.reserveStock(JOB2, A, DIAMOND, 10);
        assertEquals(22, ledger.availableStock(DIAMOND, indexed, 0), "reservations without request are subtracted");
        assertEquals(0, ledger.availableStock(DIAMOND, 5, 100), "never negative");
    }

    @Test
    void partialPickKeepsAvailabilityCorrect() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 32, REQ1);
        ledger.track(job);
        assertEquals(32, ledger.availableStock(DIAMOND, 64, 32));
        job = job.withPicked(20);
        ledger.track(job);
        assertEquals(20, ledger.committedToRequest(REQ1));
        assertEquals(0, ledger.reservedStock(DIAMOND));
        assertEquals(32, ledger.availableStock(DIAMOND, 44, 32));
        job = job.plusDelivered(20);
        ledger.track(job);
        assertEquals(32, ledger.availableStock(DIAMOND, 44, 12));
        assertTrue(ledger.isEmpty());
    }

    @Test
    void trackFollowsTheStoreLifecycleAndReroutes() {
        TransportJob<String, String> job = TransportJob.store(JOB2, IN, A, IRON, 64);
        ledger.track(job);
        // Since issue #14 the buffered items it will pick are reserved too, so a second crane never plans them.
        assertEquals(List.of(reservation(JOB2, Reservation.Kind.CAPACITY, A, IRON, 64, null),
                reservation(JOB2, Reservation.Kind.BUFFER, IN, IRON, 64, null)), ledger.reservationsOf(JOB2));
        assertEquals(64, ledger.reservedCapacityFor(IRON), "on its way into the warehouse, wherever it is going");
        job = job.withPicked(40);
        ledger.track(job);
        assertEquals(40, ledger.reservedCapacity(A));
        assertEquals(40, ledger.reservedCapacityFor(IRON));
        job = job.plusDelivered(30);
        ledger.track(job);
        assertEquals(10, ledger.reservedCapacity(A));
        job = job.withTarget(B, LocationKind.STORAGE);
        ledger.track(job);
        assertEquals(0, ledger.reservedCapacity(A));
        assertEquals(10, ledger.reservedCapacity(B));
        assertEquals(10, ledger.reservedCapacityFor(IRON), "a reroute moves it, it does not double it");
        job = job.withTarget(IN, LocationKind.INPUT);
        ledger.track(job);
        assertEquals(10, ledger.reservedCapacity(IN));
        ledger.track(job.plusDelivered(10));
        assertTrue(ledger.isEmpty());
        assertEquals(0, ledger.reservedCapacityFor(IRON));
    }

    /**
     * A store job into an accepting warehouse port reserves <b>capacity</b> at the port, before and after the pick (M17,
     * issue #12). Its target is an {@link LocationKind#OUTPUT}, so the plain "is a delivery target" rule would have made
     * it transit — but transit means "left the indexed stock and is owed to whoever asked", and these items were never
     * indexed and nobody asked for them. Capacity is also what stops two jobs from planning into the same port slots.
     */
    @Test
    void storeIntoAnAcceptingPortReservesCapacityAtThePort() {
        TransportJob<String, String> job = TransportJob.storeToPort(JOB2, IN, OUT, IRON, 20);
        ledger.track(job);
        assertEquals(List.of(reservation(JOB2, Reservation.Kind.CAPACITY, OUT, IRON, 20, null),
                reservation(JOB2, Reservation.Kind.BUFFER, IN, IRON, 20, null)), ledger.reservationsOf(JOB2));
        assertEquals(20, ledger.reservedCapacity(OUT), "room promised at the port bounds the next plan");
        assertEquals(0, ledger.inTransit(IRON), "nothing is owed to anybody");

        job = job.withPicked(20).plusDelivered(5);
        ledger.track(job);
        assertEquals(List.of(reservation(JOB2, Reservation.Kind.CAPACITY, OUT, IRON, 15, null)),
                ledger.reservationsOf(JOB2));
        assertEquals(0, ledger.inTransit(IRON), "still capacity after the pick, never transit");

        // The leftovers going back into an input are capacity there, exactly as for a store into storage.
        job = job.withTarget(IN, LocationKind.INPUT);
        ledger.track(job);
        assertEquals(15, ledger.reservedCapacity(IN));
        assertEquals(0, ledger.reservedCapacity(OUT));
    }

    /** A retrieve to an output is unchanged: its items left the stock and are owed to the request that asked. */
    @Test
    void retrieveToAnOutputStillReservesTransit() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 16, REQ1).withPicked(16);
        ledger.track(job);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.TRANSIT, OUT, DIAMOND, 16, REQ1)),
                ledger.reservationsOf(JOB1));
        assertEquals(16, ledger.inTransit(DIAMOND));
        assertEquals(16, ledger.committedToRequest(REQ1));
        assertEquals(0, ledger.reservedCapacity(OUT));
    }

    @Test
    void retrieveLeftoversRoutedToStorageReserveCapacity() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 16, REQ1).withPicked(16)
                .withTarget(B, LocationKind.STORAGE).withoutRequest();
        ledger.track(job);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, DIAMOND, 16, null)),
                ledger.reservationsOf(JOB1));
        assertEquals(0, ledger.inTransit(DIAMOND));
        assertEquals(0, ledger.committedToRequest(REQ1));
    }

    @Test
    void detachRequestTurnsReservationsIntoUnbackedOnes() {
        ledger.reserveStock(JOB1, A, DIAMOND, 10, REQ1);
        ledger.reserveTransit(JOB2, OUT, DIAMOND, 5, REQ1);
        ledger.reserveStock(JOB3, B, DIAMOND, 3, REQ2);
        assertEquals(2, ledger.detachRequest(REQ1));
        assertEquals(0, ledger.committedToRequest(REQ1));
        assertEquals(3, ledger.committedToRequest(REQ2));
        assertEquals(10, ledger.reservedStockNotBackingRequests(DIAMOND));
        assertEquals(0, ledger.inTransitBackingRequests(DIAMOND));
        assertEquals(5, ledger.inTransit(DIAMOND));
        assertEquals(90, ledger.availableStock(DIAMOND, 100, 0));
        assertEquals(0, ledger.detachRequest(REQ1));
        assertTrue(ledger.releaseJob(JOB1), "an aborted job releases its detached reservation");
        assertEquals(0, ledger.reservedStockNotBackingRequests(DIAMOND));
    }

    /**
     * A collect job (M18, issue #13) holds <b>capacity at its target</b> and nothing else, in both stages: the planned
     * amount before the pick and the held amount while it carries them.
     * <p>
     * It never reserves {@code STOCK}, because the inventory behind the port is not indexed stock and nothing may reserve
     * a player's machine, and it never reserves {@code TRANSIT}, because transit means "left the indexed stock and owed to
     * whoever asked" and nobody asked for collected items. Since issue #14 it does hold a {@code BUFFER} entry at the port
     * until the pick, which is no stock either: it only keeps a second crane from planning the same items.
     */
    @Test
    void aCollectJobReservesCapacityAtItsTargetAndNothingElse() {
        TransportJob<String, String> planned = TransportJob.collect(JOB1, OUT, B, IRON, 24);
        ledger.track(planned);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, IRON, 24, null),
                reservation(JOB1, Reservation.Kind.BUFFER, OUT, IRON, 24, null)), ledger.reservationsOf(JOB1));
        assertEquals(24, ledger.reservedCapacity(B));
        assertEquals(0, ledger.reservedStock(OUT, IRON), "a machine's inventory is never reserved");
        assertEquals(0, ledger.inTransit(IRON));

        TransportJob<String, String> held = planned.withPicked(10);
        ledger.track(held);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, IRON, 10, null)),
                ledger.reservationsOf(JOB1), "the held amount, still capacity");
        assertEquals(0, ledger.totalReservedStock());
        assertEquals(0, ledger.totalInTransit());

        // Rerouted into an input buffer: still capacity, now promised there.
        ledger.track(held.withTarget(IN, LocationKind.INPUT));
        assertEquals(10, ledger.reservedCapacity(IN));
        assertEquals(0, ledger.reservedCapacity(B));

        // And a zero pick holds nothing at all, so an aborted collect leaves the ledger empty.
        ledger.track(planned.withPicked(0));
        assertTrue(ledger.isEmpty(), "a zero pick releases the capacity reservation");
    }

    /** The ledger is never saved, so a collect job has to rebuild its reservation from the crane's job like any other. */
    @Test
    void restoreRebuildsACollectJobsReservation() {
        TransportJob<String, String> collect = TransportJob.collect(JOB1, OUT, B, IRON, 16).withPicked(6);
        assertEquals(1, ledger.restoreFrom(List.of(collect)));
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, IRON, 6, null)),
                ledger.reservationsOf(JOB1));
        assertEquals(6, ledger.totalReservedCapacity());
        assertEquals(0, ledger.totalReservedStock());
        assertEquals(0, ledger.totalInTransit());
    }

    @Test
    void restoreFromJobsRebuildsEverything() {
        ledger.reserveCapacity(id(99), B, IRON, 1);
        TransportJob<String, String> retrieve = TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 12, REQ1);
        TransportJob<String, String> store = TransportJob.store(JOB2, IN, B, IRON, 30).withPicked(10);
        TransportJob<String, String> finished = TransportJob.store(JOB3, IN, B, IRON, 5).withPicked(5).plusDelivered(5);
        TransportJob<String, String> duplicate = TransportJob.retrieve(JOB1, B, OUT, DIAMOND, 1, null);
        assertEquals(2, ledger.restoreFrom(Arrays.asList(retrieve, null, store, finished, duplicate)));
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.STOCK, A, DIAMOND, 12, REQ1)),
                ledger.reservationsOf(JOB1), "the first entry of a repeated id wins");
        assertEquals(10, ledger.reservedCapacity(B));
        assertEquals(List.of(), ledger.reservationsOf(JOB3));
        assertEquals(List.of(), ledger.reservationsOf(id(99)), "restore replaces the old content");
    }

    @Test
    void readOnlyViewReflectsTheLedger() {
        ReservationView<String, String> view = ledger.readOnlyView();
        assertFalse(view instanceof ReservationLedger);
        ledger.reserveStock(JOB1, A, DIAMOND, 3, REQ1);
        ledger.reserveCapacity(JOB2, B, IRON, 4);
        assertEquals(4, view.reservedCapacityFor(IRON));
        assertEquals(3, view.reservedStock(A, DIAMOND));
        assertEquals(3, view.committedToRequest(REQ1));
        assertEquals(ledger.reservations(), view.reservations());
        assertEquals(32, view.availableStock(DIAMOND, 35, 3) + 0, "the default method works through the view");
    }

    @Test
    void randomOperationsKeepAggregatesConsistent() {
        Random random = new Random(20260915L);
        List<String> locations = List.of(A, B, IN, OUT);
        List<String> keys = List.of(DIAMOND, IRON);
        List<UUID> requests = List.of(REQ1, REQ2);
        for (int step = 0; step < 20_000; step++) {
            UUID job = id(random.nextInt(12));
            String location = locations.get(random.nextInt(locations.size()));
            String key = keys.get(random.nextInt(keys.size()));
            UUID request = random.nextBoolean() ? requests.get(random.nextInt(requests.size())) : null;
            int amount = random.nextInt(40);
            switch (random.nextInt(8)) {
                case 0 -> ledger.reserveCapacity(job, location, key, amount);
                case 1 -> ledger.reserveStock(job, location, key, amount, request);
                case 2 -> ledger.reserveTransit(job, location, key, amount, request);
                case 3 -> ledger.releaseJob(job);
                case 4 -> ledger.release(job, Reservation.Kind.values()[random.nextInt(Reservation.Kind.values().length)]);
                case 5 -> ledger.adjust(job, amount);
                case 6 -> ledger.detachRequest(requests.get(random.nextInt(requests.size())));
                default -> {
                    if (random.nextInt(50) == 0)
                        ledger.clear();
                }
            }
            if (step % 97 == 0)
                assertMatchesRecomputation(locations, keys, requests);
        }
        assertMatchesRecomputation(locations, keys, requests);
    }

    private void assertMatchesRecomputation(List<String> locations, List<String> keys, List<UUID> requests) {
        Map<String, Long> expected = new HashMap<>();
        long capacity = 0;
        long stock = 0;
        long transit = 0;
        for (Reservation<String, String> r : ledger.reservations()) {
            assertTrue(r.amount() > 0);
            switch (r.kind()) {
                case CAPACITY -> {
                    capacity += r.amount();
                    expected.merge("cap|" + r.location(), (long) r.amount(), Long::sum);
                    expected.merge("cap|" + r.location() + "|" + r.key(), (long) r.amount(), Long::sum);
                    expected.merge("capKey|" + r.key(), (long) r.amount(), Long::sum);
                }
                case STOCK -> {
                    stock += r.amount();
                    expected.merge("stock|" + r.location() + "|" + r.key(), (long) r.amount(), Long::sum);
                    expected.merge("stock|" + r.key(), (long) r.amount(), Long::sum);
                    if (r.backsRequest())
                        expected.merge("req|" + r.requestId().get(), (long) r.amount(), Long::sum);
                    else
                        expected.merge("free|" + r.key(), (long) r.amount(), Long::sum);
                }
                case TRANSIT -> {
                    transit += r.amount();
                    expected.merge("transit|" + r.key(), (long) r.amount(), Long::sum);
                    if (r.backsRequest()) {
                        expected.merge("transitReq|" + r.key(), (long) r.amount(), Long::sum);
                        expected.merge("req|" + r.requestId().get(), (long) r.amount(), Long::sum);
                    }
                }
            }
        }
        assertEquals(capacity, ledger.totalReservedCapacity());
        assertEquals(stock, ledger.totalReservedStock());
        assertEquals(transit, ledger.totalInTransit());
        for (String location : locations) {
            assertEquals(expected.getOrDefault("cap|" + location, 0L), ledger.reservedCapacity(location));
            for (String key : keys) {
                assertEquals(expected.getOrDefault("cap|" + location + "|" + key, 0L),
                        ledger.reservedCapacity(location, key));
                assertEquals(expected.getOrDefault("stock|" + location + "|" + key, 0L),
                        ledger.reservedStock(location, key));
            }
        }
        for (String key : keys) {
            assertEquals(expected.getOrDefault("capKey|" + key, 0L), ledger.reservedCapacityFor(key));
            assertEquals(expected.getOrDefault("stock|" + key, 0L), ledger.reservedStock(key));
            assertEquals(expected.getOrDefault("free|" + key, 0L), ledger.reservedStockNotBackingRequests(key));
            assertEquals(expected.getOrDefault("transit|" + key, 0L), ledger.inTransit(key));
            assertEquals(expected.getOrDefault("transitReq|" + key, 0L), ledger.inTransitBackingRequests(key));
        }
        for (UUID request : requests)
            assertEquals(expected.getOrDefault("req|" + request, 0L), ledger.committedToRequest(request));
        assertEquals(ledger.reservations().size(), ledger.size());
        assertEquals(ledger.isEmpty(), ledger.jobIds().isEmpty());
    }

    // --- the fill trip (M31, issue #21, ADR-073) ---------------------------------------------------------------------

    /**
     * A fill trip reserves its empties as stock at the rack before the pick, and afterwards counts its containers —
     * empty or filled — towards its request and towards <b>no</b> per-key total, so neither an item's availability nor
     * a location's room changes by the trip in flight.
     */
    @Test
    void aFillTripCountsTowardsItsRequestAndNoKey() {
        TransportJob<String, String> planned = TransportJob.fill(JOB1, A, "bay", "bucket", 2, REQ1);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.STOCK, A, "bucket", 2, REQ1)),
                ReservationLedger.reservationsFor(planned));

        TransportJob<String, String> picked = planned.withPicked(2);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.FILLING, "bay", "bucket", 2, REQ1)),
                ReservationLedger.reservationsFor(picked));
        ledger.track(picked);
        assertEquals(2, ledger.committedToRequest(REQ1));
        assertEquals(0, ledger.inTransit("bucket"));
        assertEquals(0, ledger.inTransitBackingRequests("bucket"));
        assertEquals(0, ledger.reservedStock("bucket"));
        assertEquals(0, ledger.reservedCapacity("bay"));
        assertEquals(0, ledger.reservedCapacityFor("bucket"));
        assertEquals(0, ledger.totalInTransit());

        TransportJob<String, String> filled = picked.filledFor("lava_bucket", OUT, LocationKind.OUTPUT);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.FILLING, OUT, "lava_bucket", 2, REQ1)),
                ReservationLedger.reservationsFor(filled));
        ledger.track(filled);
        assertEquals(2, ledger.committedToRequest(REQ1));
        assertEquals(0, ledger.inTransit("lava_bucket"), "a filled container on its way is no item transit");
        assertEquals(0, ledger.inTransitBackingRequests("lava_bucket"));
        assertEquals(2, ledger.reservedInbound(OUT), "another crane sees the filled containers coming (issue #14)");

        ledger.track(filled.plusDelivered(1));
        assertEquals(1, ledger.committedToRequest(REQ1));
        ledger.track(filled.plusDelivered(2));
        assertTrue(ledger.isEmpty());
    }

    /** Detached from its request (rerouted, cancelled), a fill trip's carry is capacity at its new target. */
    @Test
    void aDetachedFillTripReservesCapacity() {
        TransportJob<String, String> rerouted = TransportJob.fill(JOB1, A, "bay", "bucket", 1, REQ1).withPicked(1)
                .withTarget(B, LocationKind.STORAGE).withoutRequest();
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, "bucket", 1, null)),
                ReservationLedger.reservationsFor(rerouted));
        ledger.track(TransportJob.fill(JOB2, A, "bay", "bucket", 1, REQ2).withPicked(1));
        assertEquals(1, ledger.detachRequest(REQ2));
        assertEquals(0, ledger.committedToRequest(REQ2), "a detached FILLING entry counts towards nothing");
    }

    /**
     * A pour trip reserves no items at all (issue #70): its amounts are millibuckets, which the pour ledger books, so
     * neither before nor after the pick does it change an item's stock, transit or a location's room.
     */
    @Test
    void pourReservesNoItems() {
        TransportJob<String, String> planned = TransportJob.pour(JOB1, "bay", "station", "water_bucket", 2000, REQ1);
        assertEquals(List.of(), ReservationLedger.reservationsFor(planned));
        TransportJob<String, String> picked = planned.withPicked(2000);
        assertEquals(List.of(), ReservationLedger.reservationsFor(picked));
        assertEquals(List.of(), ReservationLedger.reservationsFor(picked.withTarget("bay-b", LocationKind.STORAGE)
                .withoutRequest()));
        ledger.track(planned);
        ledger.track(picked);
        assertTrue(ledger.isEmpty());
        assertEquals(0, ledger.committedToRequest(REQ1));
    }

    // --- several cranes (issue #14, ADR-075 section 9) ---------------------------------------------------------------

    /**
     * Buffered items a store or collect job will pick are their own aggregate and never stock: the stock index
     * arithmetic and every availability answer are exactly what they were, and the entry ends at the pick.
     */
    @Test
    void bufferedItemsAreReservedButNeverCountedAsStock() {
        TransportJob<String, String> store = TransportJob.store(JOB1, IN, A, IRON, 40);
        TransportJob<String, String> collect = TransportJob.collect(JOB2, OUT, B, IRON, 8);
        ledger.track(store);
        ledger.track(collect);
        assertEquals(40, ledger.reservedBuffer(IN, IRON));
        assertEquals(8, ledger.reservedBuffer(OUT, IRON));
        assertEquals(0, ledger.reservedBuffer(IN, DIAMOND));
        assertEquals(0, ledger.reservedStock(IRON));
        assertEquals(0, ledger.totalReservedStock());
        assertEquals(50, ledger.availableStock(IRON, 50, 0), "availability is untouched");
        assertEquals(40, ledger.readOnlyView().reservedBuffer(IN, IRON));

        ledger.track(store.withPicked(40));
        assertEquals(0, ledger.reservedBuffer(IN, IRON), "released at the pick, like a stock reservation");
        ledger.releaseJob(JOB2);
        assertEquals(0, ledger.reservedBuffer(OUT, IRON));
        assertThrows(IllegalArgumentException.class,
                () -> reservation(JOB1, Reservation.Kind.BUFFER, IN, IRON, 1, REQ1), "nobody asked for buffered items");
    }

    /** What other jobs are already bringing to a target: capacity reserved there plus items in transit to it. */
    @Test
    void inboundIsTheRoomOtherJobsAlreadyHoldAtATarget() {
        assertEquals(0, ledger.reservedInbound(OUT));
        ledger.track(TransportJob.retrieve(JOB1, A, OUT, DIAMOND, 16, REQ1).withPicked(16));
        ledger.track(TransportJob.storeToPort(JOB2, IN, OUT, IRON, 20));
        ledger.track(TransportJob.store(JOB3, IN, B, IRON, 5));
        assertEquals(36, ledger.reservedInbound(OUT), "sixteen in transit and twenty of room promised");
        assertEquals(5, ledger.reservedInbound(B));
        assertEquals(36, ledger.readOnlyView().reservedInbound(OUT));
        ledger.releaseJob(JOB1);
        assertEquals(20, ledger.reservedInbound(OUT));
        ledger.clear();
        assertEquals(0, ledger.reservedInbound(OUT));
        assertEquals(0, ledger.reservedBuffer(IN, IRON));
    }

    /**
     * A relocation (issue #46, ADR-079) holds the stock at its source and the room at its target until the pick, then
     * the room of what the crane holds, and nothing once it is put down. Its stock backs no request.
     */
    @Test
    void aRelocationHoldsStockAndRoomUntilThePickThenRoom() {
        TransportJob<String, String> relocate = TransportJob.relocate(JOB1, A, B, IRON, 30);
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.STOCK, A, IRON, 30, null),
                reservation(JOB1, Reservation.Kind.CAPACITY, B, IRON, 30, null)),
                ReservationLedger.reservationsFor(relocate));
        ledger.track(relocate);
        assertEquals(30, ledger.reservedStock(A, IRON));
        assertEquals(30, ledger.reservedStockNotBackingRequests(IRON), "it serves nobody");
        assertEquals(30, ledger.reservedCapacity(B), "nobody else is planned into its room");
        assertEquals(30, ledger.reservedCapacityFor(IRON), "a maximum errs on the safe side for one approach");
        assertEquals(0, ledger.inTransit(IRON));

        TransportJob<String, String> picked = relocate.withPicked(28);
        ledger.track(picked);
        assertEquals(0, ledger.reservedStock(A, IRON), "the picked items left the source");
        assertEquals(28, ledger.reservedCapacity(B, IRON));
        assertEquals(List.of(reservation(JOB1, Reservation.Kind.CAPACITY, B, IRON, 28, null)),
                ledger.reservationsOf(JOB1));

        ledger.track(picked.plusDelivered(28));
        assertTrue(ledger.isEmpty(), "put down: nothing is held for it any more");
    }

    /** The tank trips of issue #77 reserve no items either, planned or picked. */
    @Test
    void tankJobsReserveNoItems() {
        List<TransportJob<String, String>> jobs = List.of(
                TransportJob.tankCollect(JOB1, "intake", "bay", "water_bucket", 2000),
                TransportJob.tankDeliver(JOB2, "bay", "output", "water_bucket", 1000, REQ1),
                TransportJob.tankReclaim(JOB3, "output", "bay", "water_bucket", 4000));
        for (TransportJob<String, String> job : jobs) {
            assertEquals(List.of(), ReservationLedger.reservationsFor(job), job.type() + " planned");
            assertEquals(List.of(), ReservationLedger.reservationsFor(job.withPicked(500)), job.type() + " picked");
            ledger.track(job);
            ledger.track(job.withPicked(500));
        }
        assertTrue(ledger.isEmpty());
        assertEquals(0, ledger.committedToRequest(REQ1));
    }
}
