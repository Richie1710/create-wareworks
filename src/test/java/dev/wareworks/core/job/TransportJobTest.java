package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.warehouse.LocationKind;

class TransportJobTest {
    private static final UUID JOB = new UUID(0L, 1L);
    private static final UUID REQUEST = new UUID(0L, 2L);
    private static final String ORE = "ore";

    @Test
    void factoriesCreateUnpickedJobs() {
        TransportJob<String, String> store = TransportJob.store(JOB, "in", "chest", ORE, 16);
        assertEquals(JobType.STORE, store.type());
        assertEquals(LocationKind.INPUT, store.sourceKind());
        assertEquals(LocationKind.STORAGE, store.targetKind());
        assertEquals(Optional.empty(), store.requestId());
        assertNull(store.requestIdOrNull());
        assertFalse(store.picked());
        assertEquals(0, store.heldAmount());
        assertFalse(store.isFinished());

        TransportJob<String, String> retrieve = TransportJob.retrieve(JOB, "chest", "out", ORE, 8, REQUEST);
        assertEquals(LocationKind.STORAGE, retrieve.sourceKind());
        assertEquals(LocationKind.OUTPUT, retrieve.targetKind());
        assertEquals(REQUEST, retrieve.requestIdOrNull());
        assertEquals(Optional.empty(), TransportJob.retrieve(JOB, "chest", "out", ORE, 8, null).requestId());
    }

    /**
     * A warehouse rebuilt under a working crane renames the two places its job names, and nothing else: the same job,
     * the same items, the same request, the same progress (M21 review fix, ADR-033).
     */
    @Test
    void relabellingMovesOnlyTheTwoNames() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB, "chest", "out", ORE, 32, REQUEST)
                .withPicked(20).plusDelivered(5);
        TransportJob<String, String> moved = job.relabelled("chest-b", "out-b");
        assertEquals("chest-b", moved.source());
        assertEquals("out-b", moved.target());
        assertEquals(job.id(), moved.id());
        assertEquals(job.type(), moved.type());
        assertEquals(job.targetKind(), moved.targetKind());
        assertEquals(job.key(), moved.key());
        assertEquals(job.plannedAmount(), moved.plannedAmount());
        assertEquals(job.requestId(), moved.requestId());
        assertTrue(moved.picked());
        assertEquals(job.pickedAmount(), moved.pickedAmount());
        assertEquals(job.deliveredAmount(), moved.deliveredAmount());
        assertEquals(job.heldAmount(), moved.heldAmount());
        assertSame(job, job.relabelled("chest", "out"), "a rebuild that moved neither place changes nothing");
        assertThrows(NullPointerException.class, () -> job.relabelled(null, "out"));
        assertThrows(NullPointerException.class, () -> job.relabelled("chest", null));
    }

    @Test
    void progressIsTrackedByCopies() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB, "chest", "out", ORE, 32, REQUEST);
        TransportJob<String, String> picked = job.withPicked(20);
        assertTrue(picked.picked());
        assertEquals(20, picked.heldAmount());
        assertEquals(JOB, picked.id());
        assertThrows(IllegalStateException.class, () -> picked.withPicked(1), "a job is picked once");

        TransportJob<String, String> partly = picked.plusDelivered(5);
        assertEquals(15, partly.heldAmount());
        assertEquals(5, partly.deliveredAmount());
        assertThrows(IllegalArgumentException.class, () -> partly.plusDelivered(16));
        assertThrows(IllegalArgumentException.class, () -> partly.plusDelivered(-1));
        assertTrue(partly.plusDelivered(15).isFinished());
        assertTrue(job.withPicked(0).isFinished(), "a zero pick holds nothing");
        assertThrows(IllegalStateException.class, () -> job.plusDelivered(0));
    }

    @Test
    void rerouteAndRequestDetaching() {
        TransportJob<String, String> retrieve = TransportJob.retrieve(JOB, "chest", "out", ORE, 32, REQUEST)
                .withPicked(10);
        TransportJob<String, String> back = retrieve.withTarget("other chest", LocationKind.STORAGE).withoutRequest();
        assertEquals("other chest", back.target());
        assertEquals(LocationKind.STORAGE, back.targetKind());
        assertEquals(Optional.empty(), back.requestId());
        assertSame(back, back.withoutRequest());
        assertThrows(IllegalArgumentException.class, () -> retrieve.withTarget("in", LocationKind.INPUT));

        TransportJob<String, String> store = TransportJob.store(JOB, "in", "chest", ORE, 16).withPicked(16);
        assertEquals(LocationKind.INPUT, store.withTarget("in", LocationKind.INPUT).targetKind());
        // Since M17 store leftovers may also go to an accepting warehouse port, which is an OUTPUT; a production station
        // stays forbidden, because nobody ordered those items (ADR-024).
        assertEquals(LocationKind.OUTPUT, store.withTarget("port", LocationKind.OUTPUT).targetKind());
        assertThrows(IllegalArgumentException.class, () -> store.withTarget("machine", LocationKind.PRODUCTION));
    }

    /** Issue #84 (ADR-098 D8): a job moves to its owner's new id and keeps everything else; a job of nobody refuses. */
    @Test
    void withRequestMovesTheJobToTheNewId() {
        UUID now = new UUID(0L, 3L);
        TransportJob<String, String> carrying = TransportJob.tankDeliver(JOB, "bay", "output", "lava_bucket", 1000,
                REQUEST).withPicked(1000);
        TransportJob<String, String> moved = carrying.withRequest(now);
        assertEquals(Optional.of(now), moved.requestId());
        assertEquals(carrying.withoutRequest(), moved.withoutRequest(), "nothing else changes");
        assertTrue(moved.picked());
        assertEquals(1000, moved.heldAmount());
        assertSame(moved, moved.withRequest(now), "moving to the same id is a no-op");
        assertThrows(IllegalStateException.class, () -> TransportJob.store(JOB, "in", "chest", ORE, 4)
                .withRequest(now), "a job of nobody has no request to move");
    }

    @Test
    void invalidJobsAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> TransportJob.store(JOB, "in", "chest", ORE, 0));
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.STORE, "in", "chest",
                LocationKind.STORAGE, ORE, 4, Optional.of(REQUEST), false, 0, 0), "store jobs serve no request");
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.STORE, "in", "machine",
                LocationKind.PRODUCTION, ORE, 4, Optional.empty(), false, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.RETRIEVE, "chest", "out",
                LocationKind.OUTPUT, ORE, 4, Optional.empty(), false, 2, 0), "unpicked jobs hold nothing");
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.RETRIEVE, "chest", "out",
                LocationKind.OUTPUT, ORE, 4, Optional.empty(), true, 5, 0), "picked more than planned");
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.RETRIEVE, "chest", "out",
                LocationKind.OUTPUT, ORE, 4, Optional.empty(), true, 3, 4), "delivered more than picked");
        assertThrows(NullPointerException.class, () -> TransportJob.store(JOB, null, "chest", ORE, 1));
    }

    /**
     * A collect job (M18, issue #13): it picks at a <b>collecting</b> warehouse port, stores what it fetched, and can
     * never drop at a port — which is the churn loop of §5 answered by the constructor rather than by a rule.
     */
    @Test
    void aCollectJobPicksAtAPortAndStores() {
        TransportJob<String, String> collect = TransportJob.collect(JOB, "port", "chest", ORE, 12);
        assertEquals(JobType.COLLECT, collect.type());
        assertEquals(LocationKind.OUTPUT, collect.sourceKind(), "the source is the port itself");
        assertEquals(LocationKind.STORAGE, collect.targetKind());
        assertEquals(Optional.empty(), collect.requestId(), "nobody asked for collected items");
        assertFalse(collect.picked());
        assertFalse(JobType.COLLECT.reservesSourceStock(), "a machine's inventory is not indexed stock");
    }

    /** The loop answer, structural: a collect job may store or go back into an input, and nowhere else. */
    @Test
    void aCollectJobCannotDropAtAnOutput() {
        assertTrue(JobType.COLLECT.allowsTarget(LocationKind.STORAGE));
        assertTrue(JobType.COLLECT.allowsTarget(LocationKind.INPUT));
        assertFalse(JobType.COLLECT.allowsTarget(LocationKind.OUTPUT), "a collected item is never exported");
        assertFalse(JobType.COLLECT.allowsTarget(LocationKind.PRODUCTION));
        assertFalse(JobType.COLLECT.allowsTarget(LocationKind.KEEPER));
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.COLLECT, "port", "other port",
                LocationKind.OUTPUT, ORE, 4, Optional.empty(), false, 0, 0));

        TransportJob<String, String> held = TransportJob.collect(JOB, "port", "chest", ORE, 12).withPicked(12);
        assertEquals(LocationKind.INPUT, held.withTarget("in", LocationKind.INPUT).targetKind(),
                "leftovers may go back into an input buffer");
        assertThrows(IllegalArgumentException.class, () -> held.withTarget("port", LocationKind.OUTPUT));
        assertThrows(IllegalArgumentException.class, () -> held.withTarget("machine", LocationKind.PRODUCTION));
    }

    /**
     * A container exchange (M30, issue #21): the same trip continues under another key, with the carry starting again
     * from it. The job that comes out must satisfy the one invariant every reader relies on —
     * {@code heldAmount()} is what the handling head really carries — which is why the planned and the picked amount
     * are both the amount that was held and nothing is delivered yet.
     */
    @Test
    void exchangingTheCarriedKeyContinuesTheSameTrip() {
        TransportJob<String, String> job = TransportJob.store(JOB, "in", "bay", "lava_bucket", 4)
                .withPicked(3).plusDelivered(1);
        TransportJob<String, String> exchanged = job.exchangedFor("bucket");
        assertEquals(job.id(), exchanged.id(), "the same trip, so the same id");
        assertEquals(job.type(), exchanged.type());
        assertEquals(job.source(), exchanged.source());
        assertEquals(job.target(), exchanged.target(), "the bay stays the target until the reroute moves it");
        assertEquals(job.targetKind(), exchanged.targetKind());
        assertEquals("bucket", exchanged.key());
        assertTrue(exchanged.picked());
        assertEquals(2, exchanged.heldAmount(), "the two containers that were held");
        assertEquals(2, exchanged.pickedAmount());
        assertEquals(2, exchanged.plannedAmount());
        assertEquals(0, exchanged.deliveredAmount());
        assertFalse(exchanged.isFinished());
    }

    /**
     * The exchange drops the request: what the head holds now is not what the request's station was promised.
     */
    @Test
    void exchangingDropsTheRequest() {
        TransportJob<String, String> job = TransportJob.retrieve(JOB, "chest", "out", "lava_bucket", 2, REQUEST)
                .withPicked(2);
        assertEquals(Optional.of(REQUEST), job.requestId());
        TransportJob<String, String> exchanged = job.exchangedFor("bucket");
        assertEquals(Optional.empty(), exchanged.requestId());
        assertNull(exchanged.requestIdOrNull());
        assertSame(exchanged, exchanged.withoutRequest(), "and detaching it again is a no-op");
    }

    /** What {@code exchangedFor} refuses, each because accepting it would lose track of real items. */
    @Test
    void exchangingRefusesWhatWouldLoseTrack() {
        TransportJob<String, String> unpicked = TransportJob.store(JOB, "in", "bay", "lava_bucket", 1);
        assertThrows(IllegalStateException.class, () -> unpicked.exchangedFor("bucket"),
                "nothing is in the head before the pick");
        assertThrows(IllegalStateException.class, () -> unpicked.withPicked(0).exchangedFor("bucket"),
                "nor after a pick of nothing");
        TransportJob<String, String> done = TransportJob.store(JOB, "in", "bay", "lava_bucket", 1)
                .withPicked(1).plusDelivered(1);
        assertThrows(IllegalStateException.class, () -> done.exchangedFor("bucket"),
                "nor once everything has been delivered");
        TransportJob<String, String> held = unpicked.withPicked(1);
        assertThrows(IllegalArgumentException.class, () -> held.exchangedFor("lava_bucket"),
                "an exchange is a swap, never a key for itself");
        assertThrows(NullPointerException.class, () -> held.exchangedFor(null));
    }

    /** Nobody asked for collected items, so a collect job can carry no request id at all. */
    @Test
    void aCollectJobServesNobody() {
        assertFalse(JobType.COLLECT.mayCarryRequestId());
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.COLLECT, "port", "chest",
                LocationKind.STORAGE, ORE, 4, Optional.of(REQUEST), false, 0, 0));
    }

    /**
     * The two questions the pre-M18 code asked as {@code type != STORE}, now positive: which types bring items <b>in</b>
     * (so a real drop into storage may complete a production order) and which ones <b>wait</b> at a full delivery target.
     */
    @Test
    void theTwoPositiveTypeQuestions() {
        assertTrue(JobType.STORE.bringsItemsIn());
        assertTrue(JobType.COLLECT.bringsItemsIn());
        assertFalse(JobType.RETRIEVE.bringsItemsIn());
        assertFalse(JobType.SUPPLY.bringsItemsIn());

        assertTrue(JobType.RETRIEVE.waitsAtAFullTarget());
        assertTrue(JobType.SUPPLY.waitsAtAFullTarget());
        assertFalse(JobType.STORE.waitsAtAFullTarget(), "a store into a full port must not park the crane");
        assertFalse(JobType.COLLECT.waitsAtAFullTarget(), "and a collect has no delivery target at all");

        // Every type answers exactly one of the two: there is no type that both brings items in and waits for somebody.
        for (JobType type : JobType.values())
            assertFalse(type.bringsItemsIn() && type.waitsAtAFullTarget(), type + " cannot be both");
    }

    @Test
    void jobTypeEndpoints() {
        assertTrue(JobType.STORE.allowsTarget(LocationKind.STORAGE));
        assertTrue(JobType.STORE.allowsTarget(LocationKind.INPUT));
        // An accepting warehouse port is an OUTPUT, and a store job may drop there since M17 (issue #12).
        assertTrue(JobType.STORE.allowsTarget(LocationKind.OUTPUT));
        assertFalse(JobType.STORE.allowsTarget(LocationKind.PRODUCTION));
        assertFalse(JobType.STORE.allowsTarget(LocationKind.KEEPER));
        assertTrue(JobType.RETRIEVE.allowsTarget(LocationKind.OUTPUT));
        assertTrue(JobType.RETRIEVE.allowsTarget(LocationKind.STORAGE));
        assertFalse(JobType.RETRIEVE.allowsTarget(LocationKind.INPUT));
        assertFalse(JobType.RETRIEVE.allowsTarget(LocationKind.PRODUCTION));
        assertTrue(JobType.SUPPLY.allowsTarget(LocationKind.PRODUCTION));
        assertTrue(JobType.SUPPLY.allowsTarget(LocationKind.STORAGE));
        assertFalse(JobType.SUPPLY.allowsTarget(LocationKind.OUTPUT));
        assertEquals(LocationKind.INPUT, JobType.STORE.fallbackTargetKind());
        assertEquals(LocationKind.STORAGE, JobType.RETRIEVE.fallbackTargetKind());
        assertEquals(LocationKind.OUTPUT, JobType.COLLECT.sourceKind());
        assertEquals(LocationKind.STORAGE, JobType.COLLECT.plannedTargetKind());
        assertEquals(LocationKind.INPUT, JobType.COLLECT.fallbackTargetKind());
        assertEquals(Optional.of(JobType.COLLECT), JobType.byName("COLLECT"), "the stable save name");
        assertEquals(Optional.of(JobType.RETRIEVE), JobType.byName("RETRIEVE"));
        assertEquals(Optional.empty(), JobType.byName("retrieve"));
        assertEquals(Optional.empty(), JobType.byName(null));
        // A relocation (issue #46) goes from storage to storage and nowhere else.
        assertEquals(LocationKind.STORAGE, JobType.RELOCATE.sourceKind());
        assertEquals(LocationKind.STORAGE, JobType.RELOCATE.plannedTargetKind());
        assertEquals(LocationKind.STORAGE, JobType.RELOCATE.fallbackTargetKind());
        for (LocationKind kind : LocationKind.values())
            assertEquals(kind == LocationKind.STORAGE, JobType.RELOCATE.allowsTarget(kind), kind.name());
        assertEquals(Optional.of(JobType.RELOCATE), JobType.byName("RELOCATE"));
        // The members without a buffer are never where a job goes (M15, M21, issue #46).
        for (JobType type : JobType.values()) {
            assertFalse(type.allowsTarget(LocationKind.KEEPER), type.name());
            assertFalse(type.allowsTarget(LocationKind.HOME), type.name());
            assertFalse(type.allowsTarget(LocationKind.OPTIMIZER), type.name());
        }
    }

    // --- the relocation (issue #46, ADR-079) --------------------------------------------------------------------------

    @Test
    void aRelocationServesNobodyAndNeverLeavesTheWarehouse() {
        TransportJob<String, String> relocate = TransportJob.relocate(JOB, "overflow", "rack", ORE, 30);
        assertEquals(JobType.RELOCATE, relocate.type());
        assertEquals("overflow", relocate.source());
        assertEquals("rack", relocate.target());
        assertEquals(LocationKind.STORAGE, relocate.sourceKind());
        assertEquals(LocationKind.STORAGE, relocate.targetKind());
        assertEquals(30, relocate.plannedAmount());
        assertNull(relocate.requestIdOrNull());
        assertFalse(relocate.picked());
        assertTrue(JobType.RELOCATE.reservesSourceStock(), "its items are indexed stock until the pick");
        assertFalse(JobType.RELOCATE.mayCarryRequestId(), "nobody asked for them");
        assertFalse(JobType.RELOCATE.bringsItemsIn(), "so no production order is ever credited with them");
        assertFalse(JobType.RELOCATE.waitsAtAFullTarget(), "a full rack is rerouted, never waited at");
        assertThrows(IllegalArgumentException.class, () -> relocate.withTarget("output", LocationKind.OUTPUT),
                "a relocated item can never be exported");
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.RELOCATE, "overflow",
                "rack", LocationKind.STORAGE, ORE, 30, Optional.of(REQUEST), false, 0, 0));
        assertEquals("other", relocate.withTarget("other", LocationKind.STORAGE).target(), "storage stays allowed");
    }

    // --- the fill trip (M31, issue #21, ADR-073) ---------------------------------------------------------------------

    @Test
    void aFillTripPicksEmptiesAndTargetsTheBay() {
        TransportJob<String, String> fill = TransportJob.fill(JOB, "rack", "bay", "bucket", 1, REQUEST);
        assertEquals(JobType.FILL, fill.type());
        assertEquals(LocationKind.STORAGE, fill.sourceKind());
        assertEquals(LocationKind.STORAGE, fill.targetKind(), "the bay is the planned target");
        assertEquals("bucket", fill.key());
        assertEquals(REQUEST, fill.requestIdOrNull());
        assertFalse(fill.picked());
        assertTrue(JobType.FILL.reservesSourceStock(), "the empties are reserved as stock at the rack");
        assertTrue(JobType.FILL.mayCarryRequestId());
        assertTrue(JobType.FILL.waitsAtAFullTarget(), "a filled container is waited with, like a retrieve");
        assertFalse(JobType.FILL.bringsItemsIn());
        assertTrue(JobType.FILL.allowsTarget(LocationKind.OUTPUT));
        assertTrue(JobType.FILL.allowsTarget(LocationKind.STORAGE));
        assertFalse(JobType.FILL.allowsTarget(LocationKind.INPUT));
        // Since issue #55 (ADR-089) the fill trip of a fluid line of a production order ends at its production station.
        assertTrue(JobType.FILL.allowsTarget(LocationKind.PRODUCTION));
        assertEquals(Optional.of(JobType.FILL), JobType.byName("FILL"), "the stable save name");
    }

    /**
     * The fill keeps the request and goes on to the station, which is the whole difference from a drain: a filled
     * container is exactly what the fill request asked for.
     */
    @Test
    void theFillKeepsTheRequestAndRetargetsToTheStation() {
        TransportJob<String, String> picked = TransportJob.fill(JOB, "rack", "bay", "bucket", 2, REQUEST).withPicked(2);
        TransportJob<String, String> filled = picked.filledFor("lava_bucket", "terminal", LocationKind.OUTPUT);
        assertEquals(JOB, filled.id(), "the same trip");
        assertEquals(JobType.FILL, filled.type());
        assertEquals("rack", filled.source());
        assertEquals("terminal", filled.target());
        assertEquals(LocationKind.OUTPUT, filled.targetKind());
        assertEquals("lava_bucket", filled.key());
        assertEquals(Optional.of(REQUEST), filled.requestId(), "the request is kept");
        assertEquals(2, filled.plannedAmount());
        assertEquals(2, filled.heldAmount());
        assertEquals(0, filled.deliveredAmount());
        assertTrue(filled.picked());

        TransportJob<String, String> drained = picked.exchangedFor("lava_bucket");
        assertEquals(Optional.empty(), drained.requestId(), "a drain drops it, as before");
        assertEquals("bay", drained.target());
    }

    @Test
    void aFillRefusesWhatWouldLoseTrack() {
        TransportJob<String, String> fill = TransportJob.fill(JOB, "rack", "bay", "bucket", 1, REQUEST);
        assertThrows(IllegalStateException.class, () -> fill.filledFor("lava_bucket", "terminal", LocationKind.OUTPUT),
                "nothing is in the head before the pick");
        assertThrows(IllegalStateException.class, () -> fill.withPicked(0)
                .filledFor("lava_bucket", "terminal", LocationKind.OUTPUT), "a pick of nothing fills nothing");
        TransportJob<String, String> picked = fill.withPicked(1);
        assertThrows(IllegalArgumentException.class, () -> picked.filledFor("bucket", "terminal", LocationKind.OUTPUT),
                "a key filled into itself is no fill");
        assertThrows(IllegalArgumentException.class,
                () -> picked.filledFor("lava_bucket", "machine", LocationKind.INPUT),
                "a fill trip never drops at an input");
        TransportJob<String, String> retrieve = TransportJob.retrieve(JOB, "chest", "out", ORE, 1, REQUEST)
                .withPicked(1);
        assertThrows(IllegalStateException.class,
                () -> retrieve.filledFor("lava_bucket", "terminal", LocationKind.OUTPUT), "only a fill trip fills");
    }

    /**
     * A pour trip (issue #70, ADR-093): from a fluid bay to a production station, serving one fluid line in
     * millibuckets. Its leftovers go back into a bay, never to an output.
     */
    @Test
    void pourCarriesALineAndDropsAtAStationOrABay() {
        TransportJob<String, String> pour = TransportJob.pour(JOB, "bay", "station", "water_bucket", 750, REQUEST);
        assertEquals(JobType.POUR, pour.type());
        assertEquals(LocationKind.STORAGE, pour.sourceKind());
        assertEquals(LocationKind.PRODUCTION, pour.targetKind());
        assertEquals(750, pour.plannedAmount());
        assertEquals(REQUEST, pour.requestIdOrNull());
        assertTrue(pour.type().carriesFluid());
        assertTrue(pour.type().mayCarryRequestId());
        assertTrue(pour.type().waitsAtAFullTarget());
        assertEquals(LocationKind.STORAGE, pour.withPicked(750).withTarget("bay-b", LocationKind.STORAGE).targetKind());
        assertThrows(IllegalArgumentException.class, () -> pour.withTarget("out", LocationKind.OUTPUT));
        assertThrows(IllegalArgumentException.class, () -> pour.withTarget("in", LocationKind.INPUT));
        assertThrows(NullPointerException.class, () -> TransportJob.pour(JOB, "bay", "station", "water_bucket", 750,
                null));
        for (JobType type : JobType.values())
            assertEquals(type == JobType.POUR || type.name().startsWith("TANK_"), type.carriesFluid(),
                    type + " carries fluid (the pour and the tank trips of issue #77)");
    }

    /** Final review fix: fluid in a free crane's tank goes back into a bay on a trip that pumps nothing. */
    @Test
    void tankReturnTakesTheTanksFluidBackIntoOneBay() {
        TransportJob<String, String> back = TransportJob.tankReturn(JOB, "bay", "lava_bucket", 750);
        assertEquals(JobType.POUR, back.type());
        assertEquals("bay", back.source());
        assertEquals("bay", back.target());
        assertEquals(LocationKind.STORAGE, back.targetKind());
        assertTrue(back.requestId().isEmpty(), "it serves nobody");
        assertTrue(back.isTankReturn());
        assertFalse(back.withPicked(750).isTankReturn(), "after the pick it is a pour into a bay like any other");
        assertFalse(TransportJob.pour(JOB, "bay", "station", "water_bucket", 750, REQUEST).isTankReturn());
        assertFalse(TransportJob.pour(JOB, "bay", "station", "water_bucket", 750, REQUEST).withPicked(750)
                .withTarget("bay-b", LocationKind.STORAGE).isTankReturn(), "a rerouted pour has pumped already");
    }

    /** An intake collect trip (issue #77) goes from a fluid intake into storage only and serves nobody. */
    @Test
    void tankCollectGoesFromAnIntakeIntoStorageOnly() {
        TransportJob<String, String> collect = TransportJob.tankCollect(JOB, "intake", "bay", "water_bucket", 2500);
        assertEquals(JobType.TANK_COLLECT, collect.type());
        assertEquals(LocationKind.FLUID_INPUT, collect.sourceKind());
        assertEquals(LocationKind.STORAGE, collect.targetKind());
        assertEquals(2500, collect.plannedAmount());
        assertTrue(collect.requestId().isEmpty());
        assertFalse(collect.isTankReturn());
        assertThrows(IllegalArgumentException.class, () -> collect.withTarget("port", LocationKind.OUTPUT));
        assertThrows(IllegalArgumentException.class, () -> collect.withTarget("out", LocationKind.FLUID_OUTPUT));
        assertThrows(IllegalArgumentException.class, () -> new TransportJob<>(JOB, JobType.TANK_COLLECT, "intake",
                "bay", LocationKind.STORAGE, "water_bucket", 2500, Optional.of(REQUEST), false, 0, 0),
                "a collect trip serves nobody");
        assertEquals(1200, collect.withPicked(1200).heldAmount(), "a partial pick is allowed");
    }

    /** A delivery trip (issue #77) carries the output's demand id and may fall back into a bay. */
    @Test
    void tankDeliverCarriesTheDemandAndFallsBackToStorage() {
        TransportJob<String, String> deliver = TransportJob.tankDeliver(JOB, "bay", "output", "water_bucket", 1000,
                REQUEST);
        assertEquals(JobType.TANK_DELIVER, deliver.type());
        assertEquals(LocationKind.STORAGE, deliver.sourceKind());
        assertEquals(LocationKind.FLUID_OUTPUT, deliver.targetKind());
        assertEquals(Optional.of(REQUEST), deliver.requestId());
        TransportJob<String, String> back = deliver.withPicked(1000).withTarget("other_bay", LocationKind.STORAGE);
        assertEquals(LocationKind.STORAGE, back.targetKind());
        assertEquals(Optional.of(REQUEST), back.requestId(), "a reroute keeps the request until it is detached");
        assertThrows(IllegalArgumentException.class, () -> deliver.withTarget("port", LocationKind.OUTPUT));
        assertThrows(NullPointerException.class,
                () -> TransportJob.tankDeliver(JOB, "bay", "output", "water_bucket", 1000, null));
        assertFalse(deliver.isTankReturn());
    }

    /** A reclaim trip (issue #77) takes fluid out of a fluid output and may only drop it into a bay. */
    @Test
    void tankReclaimLeavesAnOutputForStorage() {
        TransportJob<String, String> reclaim = TransportJob.tankReclaim(JOB, "output", "bay", "lava_bucket", 4000);
        assertEquals(JobType.TANK_RECLAIM, reclaim.type());
        assertEquals(LocationKind.FLUID_OUTPUT, reclaim.sourceKind());
        assertEquals(LocationKind.STORAGE, reclaim.targetKind());
        assertTrue(reclaim.requestId().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> reclaim.withTarget("output", LocationKind.FLUID_OUTPUT));
        assertFalse(reclaim.isTankReturn());
    }

    /** Only a POUR into a bay before its pump is a tank return; the tank trips of issue #77 never are. */
    @Test
    void onlyPourIsATankReturn() {
        assertTrue(TransportJob.tankReturn(JOB, "bay", "lava_bucket", 750).isTankReturn());
        assertFalse(TransportJob.pour(JOB, "bay", "station", "lava_bucket", 750, REQUEST).isTankReturn());
        assertFalse(TransportJob.tankCollect(JOB, "intake", "bay", "lava_bucket", 750).isTankReturn());
        assertFalse(TransportJob.tankReclaim(JOB, "output", "bay", "lava_bucket", 750).isTankReturn());
        assertFalse(TransportJob.tankDeliver(JOB, "bay", "output", "lava_bucket", 750, REQUEST)
                .withPicked(750).withTarget("bay", LocationKind.STORAGE).isTankReturn());
    }
}
