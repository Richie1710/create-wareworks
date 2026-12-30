package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * The production order state machine ({@code docs/warehouse-system.md} §3.5, ADR-024): collecting ingredients,
 * handing them to the machine, counting what comes back, and the two ways an order can end without producing
 * anything.
 */
class ProductionOrderTest {
    private static final String LOG = "log";
    private static final String NAIL = "nail";
    private static final String PLANK = "plank";
    private static final String STATION = "station";
    private static final long TIMEOUT = 100L;
    private static final long START = 1000L;

    private final Supplier<UUID> lineIds = sequentialIds();

    private static Supplier<UUID> sequentialIds() {
        long[] next = {1};
        return () -> new UUID(0L, next[0]++);
    }

    private ProductionOrder<String, String> order(ProductionPattern<String> pattern, int runs, long stockNow) {
        return ProductionOrder.start(UUID.randomUUID(), STATION, pattern, runs, lineIds, START, TIMEOUT, stockNow,
                null);
    }

    private static ProductionPattern<String> planks() {
        return ProductionPattern.of(LOG, 1, PLANK, 4);
    }

    private static ProductionPattern<String> twoIngredients() {
        return new ProductionPattern<>(List.of(new ProductionEntry<>(LOG, 2), new ProductionEntry<>(NAIL, 3)),
                new ProductionEntry<>(PLANK, 1));
    }

    @Test
    void aNewOrderOwesItsIngredientsAndWaitsForThem() {
        ProductionOrder<String, String> order = order(planks(), 3, 0L);
        assertEquals(ProductionOrderState.WAITING_FOR_INGREDIENTS, order.state());
        assertTrue(order.isOpen());
        assertEquals(12, order.resultAmount(), "3 runs of 4 planks");
        assertEquals(3, order.outstanding(LOG), "3 runs of one log");
        assertEquals(3, order.outstandingIngredients());
        assertEquals(12L, order.outstandingResult());
        assertEquals(12L, order.unproducedAmount());
        assertFalse(order.allIngredientsDelivered());
    }

    @Test
    void everyIngredientLineHasItsOwnId() {
        ProductionOrder<String, String> order = order(twoIngredients(), 2, 0L);
        assertEquals(2, order.lines().size());
        SupplyLine<String> logs = order.lines().getFirst();
        SupplyLine<String> nails = order.lines().get(1);
        assertFalse(logs.id().equals(nails.id()), "one id per ingredient, so each is tracked on its own");
        assertEquals(4, logs.required(), "2 runs of 2 logs");
        assertEquals(6, nails.required(), "2 runs of 3 nails");
        assertEquals(Optional.of(logs), order.line(logs.id()));
        assertTrue(order.line(UUID.randomUUID()).isEmpty());
    }

    @Test
    void deliveriesCountDownPerLineAndCompleteTheDelivery() {
        ProductionOrder<String, String> order = order(twoIngredients(), 1, 0L);
        UUID logs = order.lines().getFirst().id();
        UUID nails = order.lines().get(1).id();

        order = order.withDelivered(logs, 1, START, TIMEOUT);
        assertEquals(ProductionOrderState.WAITING_FOR_INGREDIENTS, order.state());
        assertEquals(1, order.outstanding(LOG));
        assertEquals(4, order.outstandingIngredients());

        order = order.withDelivered(logs, 1, START, TIMEOUT);
        order = order.withDelivered(nails, 3, START, TIMEOUT);
        assertEquals(ProductionOrderState.DELIVERED, order.state(), "every line is served");
        assertTrue(order.allIngredientsDelivered());
        assertEquals(0, order.outstandingIngredients());
    }

    @Test
    void aDeliveryNeverPushesALinePastItsTotal() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        UUID logs = order.lines().getFirst().id();
        order = order.withDelivered(logs, 99, START, TIMEOUT);
        assertEquals(1, order.lines().getFirst().delivered(), "only what the line asked for is counted");
        assertEquals(ProductionOrderState.DELIVERED, order.state());
    }

    @Test
    void anUnknownLineOrAZeroDeliveryChangesNothing() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        assertSame(order, order.withDelivered(UUID.randomUUID(), 1, START, TIMEOUT));
        assertSame(order, order.withDelivered(order.lines().getFirst().id(), 0, START, TIMEOUT));
        ProductionOrder<String, String> cancelled = order.cancelled(START);
        assertSame(cancelled, cancelled.withDelivered(UUID.randomUUID(), 1, START, TIMEOUT),
                "an unknown line changes nothing, finished or not");
    }

    /**
     * A drop that was already in the crane's grabber when the order ended still counts. Those items really are in the
     * station, and {@code deliveredIngredients} is the number the screen prints as "not recovered" — leaving them
     * uncounted would report that nothing was handed over while they lie in the buffer (§3.5.4).
     */
    @Test
    void aFinishedOrderStillCountsADeliveryThatReachesIt() {
        ProductionOrder<String, String> order = order(twoIngredients(), 1, 0L);
        UUID logs = order.lines().getFirst().id();
        ProductionOrder<String, String> cancelled = order.cancelled(START);
        assertEquals(0, cancelled.deliveredIngredients());

        ProductionOrder<String, String> landed = cancelled.withDelivered(logs, 2, START + 5, TIMEOUT);
        assertEquals(2, landed.deliveredIngredients(), "the items really are in the station");
        assertEquals(ProductionOrderState.CANCELLED, landed.state(), "but the order stays finished");
        assertEquals(START, landed.deadlineTick(), "and its retention still runs from the moment it ended");
        assertEquals(0, landed.outstandingIngredients(), "it promises nothing any more");
    }

    @Test
    void theMachineTakingTheIngredientsMovesTheOrderOn() {
        ProductionOrder<String, String> order = delivered(planks(), 1);
        assertEquals(ProductionOrderState.DELIVERED, order.state());
        order = order.withIngredientsTaken(START, TIMEOUT);
        assertEquals(ProductionOrderState.WAITING_FOR_RESULT, order.state());
        // Only a delivered order moves on: a still-collecting one is untouched.
        ProductionOrder<String, String> collecting = order(planks(), 1, 0L);
        assertSame(collecting, collecting.withIngredientsTaken(START, TIMEOUT));
    }

    @Test
    void onlyIncreasesOfTheResultStockCount() {
        ProductionOrder<String, String> order = delivered(planks(), 2).withIngredientsTaken(START, TIMEOUT);
        assertEquals(8, order.resultAmount());

        order = order.withResultStock(5L, START, TIMEOUT);
        assertEquals(5L, order.produced());
        assertEquals(ProductionOrderState.WAITING_FOR_RESULT, order.state());

        // The crane serves a request out of the same stock: the level falls, which says nothing about production.
        order = order.withResultStock(1L, START, TIMEOUT);
        assertEquals(5L, order.produced(), "a falling stock level never lowers what was produced");

        order = order.withResultStock(4L, START, TIMEOUT);
        assertEquals(8L, order.produced(), "three more arrived on top of the lowered baseline");
        assertEquals(ProductionOrderState.COMPLETE, order.state());
        assertEquals(0L, order.outstandingResult());
        assertEquals(0L, order.unproducedAmount());
        assertFalse(order.isOpen());
    }

    @Test
    void aBaselineAboveZeroIsNotCountedAsProduced() {
        ProductionOrder<String, String> order = order(planks(), 1, 64L);
        order = order.withResultStock(64L, START, TIMEOUT);
        assertEquals(0L, order.produced(), "what was already there is not this order's doing");
        order = order.withResultStock(68L, START, TIMEOUT);
        assertEquals(4L, order.produced());
        assertEquals(ProductionOrderState.COMPLETE, order.state());
    }

    /** A player who puts the product in by hand has satisfied the order just as well. */
    @Test
    void anOrderCanCompleteBeforeItsIngredientsMoved() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L).withResultStock(4L, START, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, order.state());
        assertEquals(0, order.outstanding(LOG), "a finished order promises nothing any more");
    }

    @Test
    void anOpenOrderTimesOutOnlyAtItsDeadline() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        assertSame(order, order.timedOutAt(START + TIMEOUT - 1), "before the deadline nothing happens");
        ProductionOrder<String, String> timedOut = order.timedOutAt(START + TIMEOUT);
        assertEquals(ProductionOrderState.TIMED_OUT, timedOut.state());
        assertFalse(timedOut.isOpen());
        assertEquals(4L, timedOut.unproducedAmount(), "what it never made is what its request gets back");
        assertEquals(0L, timedOut.outstandingResult(), "a finished order promises nothing");
        assertSame(timedOut, timedOut.timedOutAt(START + 10 * TIMEOUT));
    }

    @Test
    void progressPushesTheDeadlineOut() {
        ProductionOrder<String, String> order = order(twoIngredients(), 1, 0L);
        long later = START + TIMEOUT - 1;
        order = order.withDelivered(order.lines().getFirst().id(), 2, later, TIMEOUT);
        assertEquals(later + TIMEOUT, order.deadlineTick());
        assertSame(order, order.timedOutAt(START + TIMEOUT), "a slow machine that is making progress is not killed");
    }

    @Test
    void arrivingResultsPushTheDeadlineOutTooButNothingElseDoes() {
        ProductionOrder<String, String> order = delivered(planks(), 2).withIngredientsTaken(START, TIMEOUT);
        long deadline = order.deadlineTick();
        ProductionOrder<String, String> unchangedStock = order.withResultStock(0L, START + 5, TIMEOUT);
        assertEquals(deadline, unchangedStock.deadlineTick(), "observing the same stock is no progress");
        ProductionOrder<String, String> gained = order.withResultStock(1L, START + 5, TIMEOUT);
        assertEquals(START + 5 + TIMEOUT, gained.deadlineTick());
    }

    @Test
    void cancellingEndsAnOpenOrderAndLeavesAFinishedOneAlone() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        ProductionOrder<String, String> cancelled = order.cancelled(START);
        assertEquals(ProductionOrderState.CANCELLED, cancelled.state());
        assertEquals(0, cancelled.outstandingIngredients());
        assertSame(cancelled, cancelled.cancelled(START));
        assertEquals(START, cancelled.deadlineTick(), "a finished order's deadline is the moment it ended");
    }

    /**
     * The batching maths the planner relies on: a pattern's ingredients become <b>one line per item</b>, whatever the
     * number of runs. Ten planks are three runs of "one log to four planks", i.e. one line of three logs — one crane
     * trip, not three orders of one craft each.
     */
    @Test
    void severalRunsBecomeOneLinePerIngredient() {
        ProductionPattern<String> pattern = ProductionPattern.of(LOG, 1, PLANK, 4);
        ProductionOrder<String, String> order = order(pattern, pattern.runsFor(10), 0L);
        assertEquals(1, order.lines().size(), "one line, whatever the number of runs");
        assertEquals(3, order.lines().getFirst().required(), "three runs of one log");
        assertEquals(12, order.resultAmount(), "and three runs make twelve planks");
        assertEquals(3, order.outstanding(LOG));
    }

    /** A grid that names one item in several cells is one line as well, with the merged count times the runs. */
    @Test
    void mergedGridCellsBecomeOneLine() {
        ProductionPattern<String> pattern = ProductionPattern.fromGrid(
                List.of(new ProductionEntry<>(PLANK, 1), new ProductionEntry<>(PLANK, 1),
                        new ProductionEntry<>(PLANK, 1), new ProductionEntry<>(NAIL, 2)),
                new ProductionEntry<>(LOG, 1));
        ProductionOrder<String, String> order = order(pattern, 5, 0L);
        assertEquals(2, order.lines().size(), "planks and nails, not four lines");
        assertEquals(15, order.lines().getFirst().required(), "three planks per run, five runs");
        assertEquals(10, order.lines().get(1).required());
        assertEquals(25, order.outstandingIngredients());
    }

    /**
     * What a cancelled or timed-out order leaves behind. Items the crane already dropped into the station are gone
     * from the warehouse's point of view — the machine may have swallowed them — and the order says so, which is what
     * the screen and the docs report ({@code warehouse-system.md} §3.5).
     */
    @Test
    void anEndedOrderSaysHowManyIngredientsItHandedOver() {
        ProductionOrder<String, String> order = order(twoIngredients(), 1, 0L);
        assertEquals(0, order.deliveredIngredients());
        order = order.withDelivered(order.lines().getFirst().id(), 2, START, TIMEOUT);
        assertEquals(2, order.deliveredIngredients());
        ProductionOrder<String, String> cancelled = order.cancelled(START + 1);
        assertEquals(2, cancelled.deliveredIngredients(), "a finished order still answers");
        assertEquals(0, cancelled.outstandingIngredients(), "but it promises nothing any more");
        assertEquals(1L, cancelled.unproducedAmount(), "and its request gets that amount back");
    }

    /**
     * The boundary the design is explicit about: once the machine has the ingredients, ending the order cannot get
     * them back. The state says so, so the goggles and the docs can say so too.
     */
    @Test
    void theStateSaysWhetherIngredientsWereHandedOver() {
        assertFalse(ProductionOrderState.WAITING_FOR_INGREDIENTS.handedIngredientsOver());
        assertTrue(ProductionOrderState.DELIVERED.handedIngredientsOver());
        assertTrue(ProductionOrderState.WAITING_FOR_RESULT.handedIngredientsOver());
        assertTrue(ProductionOrderState.COMPLETE.handedIngredientsOver());
        assertFalse(ProductionOrderState.TIMED_OUT.handedIngredientsOver());
        assertFalse(ProductionOrderState.CANCELLED.handedIngredientsOver());
        assertTrue(ProductionOrderState.WAITING_FOR_INGREDIENTS.isOpen());
        assertTrue(ProductionOrderState.TIMED_OUT.isFinished());
    }

    @Test
    void theBackingRequestCanBeDetached() {
        UUID request = UUID.randomUUID();
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, planks(), 1, lineIds,
                START, TIMEOUT, 0L, request);
        assertEquals(Optional.of(request), order.backingRequest());
        ProductionOrder<String, String> detached = order.withoutBackingRequest();
        assertTrue(detached.backingRequest().isEmpty());
        assertEquals(0L, detached.promisedToRequest(), "nobody left to give anything back to");
        assertEquals(0L, detached.timedOutAt(START + TIMEOUT).unfulfilledPromise());
        assertSame(detached, detached.withoutBackingRequest());
    }

    /**
     * A pattern makes whole runs, so an order regularly yields <b>more</b> than its request asked production for. What
     * a failed order gives back is that promise, never the whole shortfall: refunding the run would take items off a
     * request that the aisle can serve out of its own stock (§3.5.3).
     */
    @Test
    void aFailedOrderGivesBackOnlyWhatItPromised() {
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, planks(), 1, lineIds,
                START, TIMEOUT, 0L, UUID.randomUUID(), 1L);
        assertEquals(4, order.resultAmount(), "one run makes four planks");
        assertEquals(1L, order.promisedToRequest(), "but only one of them was asked for");
        assertEquals(4L, order.unproducedAmount(), "the run made nothing yet");
        assertEquals(1L, order.unfulfilledPromise(), "and only the promised one is given back");
        assertEquals(1L, order.cancelled(START).unfulfilledPromise());

        ProductionOrder<String, String> made = order.withResultStock(1L, START, TIMEOUT);
        assertEquals(0L, made.unfulfilledPromise(), "the promise is kept as soon as the asked amount arrived");
        assertTrue(made.isOpen(), "although the run itself is not finished");
    }

    @Test
    void anOrderNobodyWaitsForPromisesNothing() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        assertTrue(order.backingRequest().isEmpty());
        assertEquals(0L, order.promisedToRequest());
        assertEquals(0L, order.timedOutAt(START + TIMEOUT).unfulfilledPromise());
    }

    /** The promise can never exceed what the order could make, whatever a caller or a crafted save claims. */
    @Test
    void thePromiseIsBoundedByTheRun() {
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, planks(), 1, lineIds,
                START, TIMEOUT, 0L, UUID.randomUUID(), 999L);
        assertEquals(4L, order.promisedToRequest());
    }

    /**
     * One arrival may have to be shared with another order for the same result, so an order counts the part it was
     * <b>credited</b> — but remembers the level either way, or it would see the same items again on the next
     * observation ({@code ProductionOrders#observeResult}).
     */
    @Test
    void onlyTheCreditedPartOfAnArrivalIsCounted() {
        ProductionOrder<String, String> order = order(planks(), 2, 0L);
        assertEquals(8L, order.observableGain(8L), "the whole increase is visible to it");

        ProductionOrder<String, String> partial = order.withResultStock(8L, 3L, START, TIMEOUT);
        assertEquals(3L, partial.produced(), "but only what it was credited counts as produced");
        assertEquals(8L, partial.resultStockSeen(), "the level is remembered either way");
        assertEquals(0L, partial.observableGain(8L), "so the same arrival is not seen twice");
        assertTrue(partial.isOpen());

        ProductionOrder<String, String> nothing = order.withResultStock(8L, 0L, START + 5, TIMEOUT);
        assertEquals(0L, nothing.produced(), "an arrival that went to another order is no progress of this one");
        assertEquals(order.deadlineTick(), nothing.deadlineTick(), "and does not extend its timeout");
    }

    // --- automatic orders: how their result is counted (M15 part 2) -------------------------------------------------

    /**
     * <b>The safety stop's foundation.</b> A rise of the result's stock level says nothing about where the items came
     * from, so it may never complete an automatic order: an unrelated farm, a barrel tipped into a rack or a player
     * taking the product out and putting it back would otherwise complete an order whose ingredients a machine had
     * swallowed, and the rule would go on feeding that machine for ever (M15 review fix).
     */
    @Test
    void anAutomaticOrderIsNeverCompletedByARiseOfTheStockLevel() {
        ProductionOrder<String, String> order = restocking(planks(), 1);
        assertTrue(order.isRestock());
        assertFalse(order.countsStockLevels());
        UUID logs = order.lines().getFirst().id();
        order = order.withDelivered(logs, 1, START, TIMEOUT);
        assertEquals(0L, order.observableGain(1000L), "however much of the item turns up in the aisle");
        ProductionOrder<String, String> observed = order.withResultStock(1000L, START + 5, TIMEOUT);
        assertSame(order, observed, "nothing is counted and nothing is even written");
        assertEquals(0L, observed.produced());
        // The order therefore ends as what it is: a batch handed over with nothing coming back.
        ProductionOrder<String, String> ended = observed.timedOutAt(START + TIMEOUT + 1);
        assertEquals(ProductionOrderState.TIMED_OUT, ended.state());
        assertTrue(ended.endedWithLostIngredients(), "which is exactly when a rule stops ordering");
    }

    /** An ordinary order somebody is waiting for keeps counting the level, which is a documented feature (§3.5.3). */
    @Test
    void anOrdinaryOrderStillCountsTheStockLevel() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        assertTrue(order.countsStockLevels());
        assertEquals(ProductionOrderState.COMPLETE, order.withResultStock(4L, START + 5, TIMEOUT).state());
    }

    /** What really arrived: the crane stored items out of a warehouse input, which is the machine's own route back. */
    @Test
    void anArrivalCompletesAnAutomaticOrderOnceItsIngredientsWereDelivered() {
        ProductionOrder<String, String> order = restocking(planks(), 1);
        assertFalse(order.countsArrivals(), "nothing was given to a machine yet, so nothing can have come back");
        assertSame(order, order.withStored(4L, START + 1, TIMEOUT), "and an arrival before that counts for nothing");

        order = order.withDelivered(order.lines().getFirst().id(), 1, START + 2, TIMEOUT);
        assertTrue(order.countsArrivals());
        ProductionOrder<String, String> partial = order.withStored(3L, START + 3, TIMEOUT);
        assertEquals(3L, partial.produced());
        assertTrue(partial.isOpen());
        assertEquals(START + 3 + TIMEOUT, partial.deadlineTick(), "real progress pushes the deadline out");
        ProductionOrder<String, String> done = partial.withStored(5L, START + 4, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, done.state());
        assertEquals(4L, done.produced(), "never more than the order waits for");
        assertFalse(done.endedWithLostIngredients(), "a machine that gave its batch back pauses nothing");
    }

    @Test
    void anArrivalOfNothingAndAFinishedOrderChangeNothing() {
        ProductionOrder<String, String> order = restocking(planks(), 1);
        order = order.withDelivered(order.lines().getFirst().id(), 1, START, TIMEOUT);
        assertSame(order, order.withStored(0L, START, TIMEOUT));
        assertSame(order, order.withStored(-3L, START, TIMEOUT));
        ProductionOrder<String, String> cancelled = order.cancelled(START + 1);
        assertSame(cancelled, cancelled.withStored(4L, START + 2, TIMEOUT));
    }

    @Test
    void stateNamesRoundTripForSaves() {
        for (ProductionOrderState state : ProductionOrderState.values())
            assertEquals(Optional.of(state), ProductionOrderState.byName(state.name()));
        assertTrue(ProductionOrderState.byName("NOT_A_STATE").isEmpty());
        assertTrue(ProductionOrderState.byName(null).isEmpty());
    }

    @Test
    void anOrderNeedsIngredientsAndAPositiveResult() {
        assertThrows(IllegalArgumentException.class, () -> ProductionOrder.start(UUID.randomUUID(), STATION, planks(),
                0, lineIds, START, TIMEOUT, 0L, null));
        assertThrows(IllegalArgumentException.class,
                () -> new ProductionOrder<>(UUID.randomUUID(), STATION, PLANK, 1, List.of(),
                        ProductionOrderState.WAITING_FOR_INGREDIENTS, START, 0L, 0L, Optional.empty(), 0L,
                        false, Optional.empty()));
    }

    /** An automatic order the warehouse started for itself (M15 part 2). */
    // --- steps of a plan (M20) -----------------------------------------------------------------------------------

    /** A step is an ordinary order that names the parent line it makes its product for, and promises nobody anything. */
    @Test
    void aStepNamesTheParentLineItMakesItsProductFor() {
        UUID parentLine = new UUID(7L, 7L);
        ProductionOrder<String, String> step = step(planks(), 2, parentLine);
        assertTrue(step.isStep());
        assertEquals(Optional.of(parentLine), step.parentLine());
        assertEquals(8, step.resultAmount(), "two runs of four planks, like any other order");
        assertEquals(2, step.outstanding(LOG), "and it fetches its ingredients like any other order");
        assertTrue(step.backingRequest().isEmpty(), "nobody waits for a step directly");
        assertEquals(0L, step.promisedToRequest());
        assertEquals(0L, step.resultStockSeen(), "a step keeps no stock baseline: it is counted by arrivals only");
    }

    /**
     * The safety property of a chain: a step is completed only by items the warehouse really stored, never by a rise of
     * the result's stock level. Its completion hands the <i>parent's</i> ingredients to the next machine, so a second
     * plank farm must not be able to trigger that (ADR-026, ADR-032).
     */
    @Test
    void aStepIsCompletedByArrivalsOnlyAndNeverByAStockLevel() {
        ProductionOrder<String, String> step = step(planks(), 1, new UUID(1L, 1L));
        assertFalse(step.countsStockLevels());
        assertEquals(0L, step.observableGain(64L), "a level says nothing about who made those planks");
        assertSame(step, step.withResultStock(64L, START + 1, TIMEOUT), "so it is not counted at all");
        assertFalse(step.countsArrivals(), "and nothing counts before its own ingredients were delivered");

        ProductionOrder<String, String> given = step.withDelivered(step.lines().getFirst().id(), 1, START, TIMEOUT);
        assertTrue(given.countsArrivals(), "once the machine has them, arrivals count");
        ProductionOrder<String, String> done = given.withStored(4L, START + 2, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, done.state());
        assertEquals(4L, done.produced());
    }

    /** A step is never an automatic order: save data cannot describe one that feeds a parent and pauses a rule. */
    @Test
    void aStepIsNeverAnAutomaticOrder() {
        ProductionOrder<String, String> step = step(planks(), 1, new UUID(2L, 2L));
        ProductionOrder<String, String> crafted = new ProductionOrder<>(step.id(), STATION, PLANK, 4, step.lines(),
                step.state(), START, 0L, 0L, Optional.empty(), 0L, true, step.parentLine());
        assertTrue(crafted.isStep(), "the parent link wins");
        assertFalse(crafted.isRestock(), "so no save-integrity failure can arm a rule's safety stop");
        assertFalse(step.isRestock());
        assertFalse(restocking(planks(), 1).isStep());
    }

    /**
     * Detaching a step lets it run on as an ordinary order — and does <b>not</b> hand it the whole stock of its result
     * as progress: a step kept no baseline, so the level channel has to start measuring at the next observation.
     */
    @Test
    void detachingAStepLetsItRunOnWithoutCountingTheWholeStock() {
        ProductionOrder<String, String> step = step(planks(), 1, new UUID(3L, 3L));
        step = step.withDelivered(step.lines().getFirst().id(), 1, START, TIMEOUT);
        ProductionOrder<String, String> loose = step.withoutParentLine();
        assertFalse(loose.isStep());
        assertTrue(loose.parentLine().isEmpty());
        assertTrue(loose.countsStockLevels(), "it is an ordinary order now");
        assertEquals(ProductionOrder.BASELINE_PENDING, loose.resultStockSeen(), "but without a baseline yet");
        assertEquals(0L, loose.observableGain(1000L), "so 1000 planks in the racks are not its own progress");

        ProductionOrder<String, String> baselined = loose.withResultStock(1000L, START + 1, TIMEOUT);
        assertEquals(1000L, baselined.resultStockSeen(), "the level that is really there becomes the baseline");
        assertEquals(0L, baselined.produced());
        assertTrue(baselined.isOpen());
        assertEquals(step.deadlineTick(), baselined.deadlineTick(), "adopting a baseline is no progress");
        ProductionOrder<String, String> done = baselined.withResultStock(1004L, START + 2, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, done.state(), "from then on a real rise completes it");
        assertEquals(4L, done.produced());
        assertSame(loose, loose.withoutParentLine(), "detaching twice changes nothing");
    }

    /**
     * A step that hands its ingredients over and gets nothing back reports the loss like any other order — which is what
     * arms the safety stop for the item that step was making (M20's widening of ADR-027: the stop covers a player's
     * order, a redstone one and an automatic one alike).
     */
    @Test
    void aStepThatLosesItsBatchReportsItLikeAnyOtherOrder() {
        ProductionOrder<String, String> step = step(planks(), 1, new UUID(4L, 4L));
        assertFalse(step.timedOutAt(START + TIMEOUT).endedWithLostIngredients(),
                "a step that gave up while the crane was still fetching cost nothing");

        step = step.withDelivered(step.lines().getFirst().id(), 1, START, TIMEOUT);
        ProductionOrder<String, String> lost = step.timedOutAt(step.deadlineTick());
        assertEquals(ProductionOrderState.TIMED_OUT, lost.state());
        assertTrue(lost.endedWithLostIngredients(), "its log is in a machine and nothing came back");
        assertEquals(1, lost.deliveredIngredients(), "and that is the number a player has to be told");
        assertTrue(lost.cancelled(START + 1).endedWithLostIngredients(), "cancelling it says the same");
    }

    /** A step of a plan, as {@code ProductionPlan} acceptance creates one. */
    private ProductionOrder<String, String> step(ProductionPattern<String> pattern, int runs, UUID parentLine) {
        return ProductionOrder.step(UUID.randomUUID(), STATION, pattern, runs, lineIds, START, TIMEOUT, parentLine);
    }

    private ProductionOrder<String, String> restocking(ProductionPattern<String> pattern, int runs) {
        return ProductionOrder.restock(UUID.randomUUID(), STATION, pattern, runs, lineIds, START, TIMEOUT);
    }

    /** An order with every line served, for the tests that start after the delivery. */
    private ProductionOrder<String, String> delivered(ProductionPattern<String> pattern, int runs) {
        ProductionOrder<String, String> order = order(pattern, runs, 0L);
        for (SupplyLine<String> line : order.lines())
            order = order.withDelivered(line.id(), line.required(), START, TIMEOUT);
        return order;
    }

    @Test
    void progressPushesAnOpenDeadlineOutAndNeverEarlier() {
        ProductionOrder<String, String> order = order(planks(), 1, 0L);
        long deadline = order.deadlineTick();
        ProductionOrder<String, String> later = order.withProgress(START + 50L, TIMEOUT);
        assertEquals(START + 50L + TIMEOUT, later.deadlineTick(), "a Crafter Feeder's progress (issue #34)");
        assertSame(later, later.withProgress(START + 10L, TIMEOUT), "an earlier moment never pulls it back");
        assertTrue(later.deadlineTick() > deadline);
    }

    @Test
    void progressLeavesAFinishedOrderAlone() {
        ProductionOrder<String, String> cancelled = order(planks(), 1, 0L).cancelled(START);
        assertSame(cancelled, cancelled.withProgress(START + 500L, TIMEOUT));
    }

    // --- Recipe Selector (ADR-085) -------------------------------------------------------------------------------

    @Test
    void aSelectorOrderIgnoresStockLevelRises() {
        ProductionOrder<String, String> order = order(planks(), 2, 10L).withSelector("return", 2);
        assertTrue(order.selectorBound());
        assertFalse(order.countsStockLevels(), "only its own return input may complete it");
        assertEquals(0L, order.observableGain(500L));
        assertSame(order, order.withResultStock(500L, START + 1L, TIMEOUT));
        assertSame(order, order.withStored(4L, START + 1L, TIMEOUT), "nothing handed over yet: no arrival counts");
        ProductionOrder<String, String> engaged = order.withDelivered(order.lines().getFirst().id(), 1, START,
                TIMEOUT);
        assertEquals(4L, engaged.withStored(4L, START + 1L, TIMEOUT).produced());
    }

    @Test
    void onlyAnOrderWithRunsIsSelectorBound() {
        ProductionOrder<String, String> plain = order(planks(), 2, 0L);
        assertFalse(plain.selectorBound());
        assertEquals(Optional.empty(), plain.selectorReturn());
        assertEquals(0, plain.selectorRuns());
        assertTrue(plain.countsStockLevels());
        assertSame(plain, plain.withSelectorReturn("return"), "an ordinary order has no return input");

        ProductionOrder<String, String> unbound = plain.withSelector("return", 0);
        assertFalse(unbound.selectorBound());
        assertEquals(Optional.empty(), unbound.selectorReturn(), "a return input without runs binds nothing");

        ProductionOrder<String, String> noReturnYet = plain.withSelector(null, 2);
        assertTrue(noReturnYet.selectorBound());
        assertEquals(Optional.empty(), noReturnYet.selectorReturn());
        assertEquals(Optional.of("return"), noReturnYet.withSelectorReturn("return").selectorReturn());
        assertEquals(2, noReturnYet.withSelectorReturn("return").selectorRuns());
    }

    @Test
    void engagedMeansSomethingWasHandedOver() {
        ProductionOrder<String, String> order = order(twoIngredients(), 2, 0L).withSelector("return", 2);
        assertFalse(order.engaged());
        ProductionOrder<String, String> oneNail = order.withDelivered(order.lines().get(1).id(), 1, START, TIMEOUT);
        assertTrue(oneNail.engaged());
        assertFalse(order.cancelled(START).engaged(), "a finished order that handed nothing over");
        assertTrue(oneNail.cancelled(START).engaged());
    }

    @Test
    void trimmingKeepsTheWholeRunsTheDeliveriesPayFor() {
        // 4 runs of 2 logs + 3 nails -> 1 plank. 5 logs pay for 2 runs, 9 nails for 3: two whole runs.
        ProductionOrder<String, String> order = order(twoIngredients(), 4, 0L).withSelector("return", 4);
        UUID logs = order.lines().get(0).id();
        UUID nails = order.lines().get(1).id();
        ProductionOrder<String, String> handed = order.withDelivered(logs, 5, START, TIMEOUT)
                .withDelivered(nails, 9, START, TIMEOUT);
        ProductionOrder<String, String> trimmed = handed.trimmedToDelivered(START + 50L, TIMEOUT);
        assertTrue(trimmed.isOpen(), "it waits for what is in its line");
        assertEquals(2, trimmed.resultAmount());
        assertEquals(2, trimmed.selectorRuns());
        assertEquals(5, trimmed.line(logs).orElseThrow().required());
        assertEquals(9, trimmed.line(nails).orElseThrow().required());
        assertEquals(0, trimmed.outstandingIngredients(), "nothing more is fetched");
        assertEquals(14, trimmed.deliveredIngredients());
        assertEquals(ProductionOrderState.DELIVERED, trimmed.state());
        assertEquals(START + 50L + TIMEOUT, trimmed.deadlineTick(), "a fresh deadline");
        assertEquals(trimmed, trimmed.trimmedToDelivered(START + 50L, TIMEOUT), "trimming twice changes nothing");
        assertEquals(trimmed.deadlineTick(), trimmed.trimmedToDelivered(START + 10L, 0L).deadlineTick(),
                "never earlier");
    }

    @Test
    void trimmingCompletesAtOnceWhatAlreadyCameBack() {
        ProductionOrder<String, String> order = order(planks(), 4, 0L).withSelector("return", 4);
        ProductionOrder<String, String> made = order.withDelivered(order.lines().getFirst().id(), 2, START, TIMEOUT)
                .withStored(8L, START + 10L, TIMEOUT);
        assertTrue(made.isOpen());
        ProductionOrder<String, String> trimmed = made.trimmedToDelivered(START + 20L, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, trimmed.state());
        assertEquals(8, trimmed.resultAmount());
        assertEquals(START + 20L, trimmed.deadlineTick());
        assertFalse(trimmed.endedWithLostIngredients());
    }

    @Test
    void anOrderWithoutAWholeRunHandedOverIsCancelledInstead() {
        ProductionOrder<String, String> order = order(twoIngredients(), 2, 0L).withSelector("return", 2);
        ProductionOrder<String, String> logsOnly = order.withDelivered(order.lines().get(0).id(), 2, START, TIMEOUT);
        ProductionOrder<String, String> ended = logsOnly.trimmedToDelivered(START + 5L, TIMEOUT);
        assertEquals(ProductionOrderState.CANCELLED, ended.state());
        assertTrue(ended.endedWithLostIngredients(), "what is in the line is a visible loss, never a wrong product");

        ProductionOrder<String, String> plain = order(planks(), 2, 0L);
        assertSame(plain, plain.trimmedToDelivered(START, TIMEOUT), "not selector-bound");
        assertSame(ended, ended.trimmedToDelivered(START + 6L, TIMEOUT), "finished");
    }

    @Test
    void aSixtyThreeSlabOrderWaitsForThirtyTwoRuns() {
        ProductionPattern<String> slabs = ProductionPattern.of("block", 1, "slab", 2);
        int runs = slabs.runsFor(63L);
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, slabs, runs, lineIds,
                START, TIMEOUT, 0L, UUID.randomUUID(), 63L).withSelector("return", runs);
        assertEquals(64, order.resultAmount());
        assertEquals(32, order.selectorRuns());
        assertEquals(63L, order.promisedToRequest());

        ProductionOrder<String, String> trimmed = order.withDelivered(order.lines().getFirst().id(), 10, START,
                TIMEOUT).trimmedToDelivered(START + 1L, TIMEOUT);
        assertEquals(20, trimmed.resultAmount());
        assertEquals(10, trimmed.selectorRuns());
        assertEquals(20L, trimmed.unfulfilledPromise(), "the request gets the rest back as for a cancel");
    }

    // --- fluid route (issue #70, ADR-093) ---------------------------------------------------------------------------

    /** A TANK line counts millibuckets; a delivery and a selector trim never turn it back into a bucket line. */
    /**
     * Issue #70 final review: a tank line counts whole buckets (rounded up) in the ingredient sums, never millibuckets,
     * and counts nothing towards the lost ingredients: its fluid stays in the station's compartment, so a cancelled
     * order with only fluid at its station is no safety stop.
     */
    @Test
    void tankLinesCountBucketsAndAreNeverLost() {
        ProductionPattern<String> mud = new ProductionPattern<>(List.of(new ProductionEntry<>(LOG, 1)),
                new ProductionEntry<>(PLANK, 1), java.util.Set.of(), List.of(new FluidCell("minecraft:water", 250)));
        List<NodeLine<String>> planned = List.of(NodeLine.exact(LOG, 5L),
                NodeLine.fluid("water_bucket", 1250L, "minecraft:water", FluidRoute.TANK));
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, mud, 5, planned,
                lineIds, START, TIMEOUT, 0L, null, 0L);
        SupplyLine<String> water = order.lines().get(1);
        assertEquals(5 + 2, order.outstandingIngredients(), "5 logs and 1250 mB as 2 buckets");
        ProductionOrder<String, String> credited = order.withDelivered(water.id(), 500, START, TIMEOUT);
        assertEquals(1, credited.deliveredIngredients(), "500 mB count as one bucket");
        assertEquals(5 + 1, credited.outstandingIngredients(), "750 mB still to pour count as one bucket");
        assertEquals(0, credited.lostIngredients());
        ProductionOrder<String, String> cancelled = credited.cancelled(START + 1L);
        assertFalse(cancelled.endedWithLostIngredients(), "fluid left in the compartment is not lost");
        ProductionOrder<String, String> withLog = credited.withDelivered(order.lines().get(0).id(), 2, START, TIMEOUT)
                .cancelled(START + 1L);
        assertTrue(withLog.endedWithLostIngredients());
        assertEquals(2, withLog.lostIngredients(), "only the logs, never the millibuckets");
    }

    /**
     * Issue #72: residue credited at creation is delivered, but handed over by no trip. A selector order, a restock order
     * and a step with only residue have not begun; the first item, or the first poured millibucket, begins them.
     */
    @Test
    void residueAloneDoesNotBeginAnOrder() {
        ProductionPattern<String> mud = new ProductionPattern<>(List.of(new ProductionEntry<>(LOG, 1)),
                new ProductionEntry<>(PLANK, 1), java.util.Set.of(), List.of(new FluidCell("minecraft:water", 250)));
        List<NodeLine<String>> planned = List.of(NodeLine.exact(LOG, 4L),
                NodeLine.fluid("water_bucket", 1000L, "minecraft:water", FluidRoute.TANK));
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, mud, 4, planned,
                lineIds, START, TIMEOUT, 0L, null, 0L).withSelector("return", 4);
        UUID logs = order.lines().get(0).id();
        UUID water = order.lines().get(1).id();

        ProductionOrder<String, String> credited = order.withCredited(water, 1000, START, TIMEOUT);
        assertTrue(credited.lines().get(1).isComplete(), "the residue serves the line");
        assertEquals(1000, credited.lines().get(1).credited());
        assertEquals(0, credited.lines().get(1).handedOver());
        assertFalse(credited.machineMayWork());
        assertFalse(credited.engaged(), "a selector order has not begun");
        assertFalse(credited.countsArrivals(), "and nothing can have come back");
        assertEquals(0, credited.ingredientsAtMachine(), "the screens show nothing at the machine");
        assertEquals(0, credited.cancelled(START).ingredientsAtMachine());

        ProductionOrder<String, String> begun = credited.withDelivered(logs, 2, START, TIMEOUT);
        assertTrue(begun.engaged());
        assertTrue(begun.countsArrivals());
        assertEquals(2 + 1, begun.ingredientsAtMachine(), "2 logs and 1000 mB as a bucket");
        assertEquals(2, begun.cancelled(START).ingredientsAtMachine(), "only the logs are lost");
        ProductionOrder<String, String> trimmed = begun.trimmedToDelivered(START, TIMEOUT);
        assertEquals(2, trimmed.selectorRuns(), "the residue pays for the runs the logs pay for");
        assertEquals(1000, trimmed.lines().get(1).credited(), "and stays credited");

        ProductionOrder<String, String> poured = order.withCredited(water, 500, START, TIMEOUT)
                .withDelivered(water, 250, START, TIMEOUT);
        assertEquals(750, poured.lines().get(1).delivered());
        assertEquals(250, poured.lines().get(1).handedOver());
        assertTrue(poured.engaged(), "a poured millibucket is a trip");
    }

    /**
     * Issue #72, the one exception: where every ingredient is a fluid, residue can feed the machine without any trip, so
     * the order has begun as soon as it pays for some result. Otherwise its product would never be counted.
     */
    @Test
    void residueBeginsAnOrderThatNeedsOnlyFluid() {
        ProductionPattern<String> obsidian = new ProductionPattern<>(List.of(), new ProductionEntry<>(PLANK, 1),
                java.util.Set.of(), List.of(new FluidCell("minecraft:lava", 1000)));
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, obsidian, 2,
                List.of(NodeLine.fluid("lava_bucket", 2000L, "minecraft:lava", FluidRoute.TANK)), lineIds, START,
                TIMEOUT, 0L, null, 0L).withSelector("return", 2);
        UUID lava = order.lines().getFirst().id();
        assertFalse(order.withCredited(lava, 500, START, TIMEOUT).engaged(), "half a run makes nothing");
        ProductionOrder<String, String> oneRun = order.withCredited(lava, 1000, START, TIMEOUT);
        assertTrue(oneRun.engaged());
        assertEquals(1L, oneRun.withStored(1L, START, TIMEOUT).produced(), "its product is counted");
        assertTrue(order.withCredited(lava, 2000, START, TIMEOUT).countsArrivals(), "served in full: waits for result");
    }

    @Test
    void onlyATankLineIsCredited() {
        assertThrows(IllegalArgumentException.class, () -> SupplyLine.of(UUID.randomUUID(), LOG, 4).withCredited(1));
    }

    @Test
    void linesKeepTheirRoute() {
        ProductionPattern<String> mud = new ProductionPattern<>(List.of(new ProductionEntry<>(LOG, 1)),
                new ProductionEntry<>(PLANK, 1), java.util.Set.of(), List.of(new FluidCell("minecraft:water", 250)));
        List<NodeLine<String>> planned = List.of(NodeLine.exact(LOG, 3L),
                NodeLine.fluid("water_bucket", 750L, "minecraft:water", FluidRoute.TANK));
        ProductionOrder<String, String> order = ProductionOrder.start(UUID.randomUUID(), STATION, mud, 3, planned,
                lineIds, START, TIMEOUT, 0L, null, 0L).withSelector("return", 3);
        SupplyLine<String> water = order.lines().get(1);
        assertEquals(FluidRoute.TANK, water.route());
        assertTrue(water.isTank());
        assertEquals(750, water.required(), "counted in millibuckets");
        assertFalse(order.lines().get(0).isTank());
        assertEquals(FluidRoute.BUCKET, order.lines().get(0).route());

        ProductionOrder<String, String> poured = order.withDelivered(water.id(), 250, START, TIMEOUT)
                .withDelivered(order.lines().get(0).id(), 3, START, TIMEOUT);
        SupplyLine<String> afterPour = poured.lines().get(1);
        assertEquals(250, afterPour.delivered());
        assertEquals(FluidRoute.TANK, afterPour.route(), "withDelivered keeps the route");

        ProductionOrder<String, String> trimmed = poured.trimmedToDelivered(START + 1L, TIMEOUT);
        SupplyLine<String> trimmedWater = trimmed.lines().get(1);
        assertEquals(250, trimmedWater.required(), "one run of 250 mB was poured");
        assertEquals(FluidRoute.TANK, trimmedWater.route(), "the trim keeps the route");
        assertEquals(1, trimmed.selectorRuns());
    }

    @Test
    void anItemSupplyLineIsNeverATankLine() {
        assertThrows(IllegalArgumentException.class, () -> new SupplyLine<>(UUID.randomUUID(), LOG, 1, 0,
                Optional.empty(), Optional.empty(), FluidRoute.TANK));
        assertEquals(FluidRoute.BUCKET, SupplyLine.of(UUID.randomUUID(), LOG, 1).route());
        assertEquals(FluidRoute.BUCKET, new SupplyLine<>(UUID.randomUUID(), "water_bucket", 1, 0, Optional.empty(),
                Optional.of("minecraft:water")).route());
    }

    // --- Fluid results (issue #82, ADR-096) ---

    private static final String SUGAR = "sugar";
    private static final String CHOCOLATE = "create:chocolate";

    private static ProductionPattern<String> chocolate() {
        return ProductionPattern.makingFluid(List.of(new ProductionEntry<>(SUGAR, 1)), java.util.Set.of(), List.of(),
                new FluidCell(CHOCOLATE, 250));
    }

    @Test
    void fluidOrderCountsInMillibuckets() {
        ProductionOrder<String, String> order = order(chocolate(), 4, 0L);
        assertEquals(1000, order.resultAmount(), "4 runs of 250 mB");
        assertEquals(Made.<String>fluid(CHOCOLATE), order.made());
        assertTrue(order.makesFluid());
        assertTrue(order.makes(Made.fluid(CHOCOLATE)));
        assertFalse(order.makes(Made.item(CHOCOLATE)));
        assertEquals(Optional.of(CHOCOLATE), order.resultFluid());
        assertTrue(order.itemResult().isEmpty());
        assertThrows(IllegalStateException.class, order::result);
        assertEquals(1000L, order.outstandingResult());
        assertEquals(4, order.outstanding(SUGAR));
    }

    @Test
    void fluidOrderNeverCountsStockLevels() {
        ProductionOrder<String, String> order = order(chocolate(), 2, 0L);
        assertFalse(order.countsStockLevels());
        assertFalse(order.countsArrivals(), "nothing handed over yet");
        assertEquals(0L, order.observableGain(5000L));
        assertSame(order, order.withResultStock(5000L, START, TIMEOUT));
        ProductionOrder<String, String> delivered = order.withDelivered(order.lines().getFirst().id(), 2, START,
                TIMEOUT);
        assertTrue(delivered.countsArrivals(), "handed over: arrivals count");
        assertFalse(delivered.countsStockLevels());
    }

    @Test
    void fluidRestockOrderKeepsItsFlag() {
        ProductionOrder<String, String> order = ProductionOrder.restock(UUID.randomUUID(), STATION, chocolate(), 1,
                lineIds, START, TIMEOUT);
        assertTrue(order.restock());
        assertTrue(order.isRestock());
        assertTrue(order.makesFluid());
        assertEquals(0, order.selectorRuns());
        assertFalse(order.countsStockLevels(), "a fluid restock order is counted by collected fluid only");

        ProductionOrder<String, String> planned = ProductionOrder.restock(UUID.randomUUID(), STATION, chocolate(), 2,
                List.of(new NodeLine<>(SUGAR, 2L, Optional.empty())), lineIds, START, TIMEOUT);
        assertTrue(planned.isRestock());
        assertEquals(500, planned.resultAmount());

        List<SupplyLine<String>> lines = List.of(SupplyLine.of(UUID.randomUUID(), SUGAR, 1));
        ProductionOrder<String, String> backed = new ProductionOrder<String, String>(UUID.randomUUID(), STATION, null,
                250, lines, ProductionOrderState.WAITING_FOR_INGREDIENTS, START, 0L, 0L,
                Optional.of(UUID.randomUUID()), 0L, true, Optional.empty(), Optional.of("rack"), 3,
                Optional.of(CHOCOLATE));
        assertFalse(backed.restock(), "an order somebody asked for is never automatic, fluid or not");
        assertEquals(3, backed.selectorRuns(), "a fluid order may be selector-bound (ADR-099)");
        assertEquals(Optional.of("rack"), backed.selectorReturn());
        ProductionOrder<String, String> step = new ProductionOrder<String, String>(UUID.randomUUID(), STATION, null,
                250, lines, ProductionOrderState.WAITING_FOR_INGREDIENTS, START, 0L, 0L, Optional.empty(), 0L, true,
                Optional.of(UUID.randomUUID()), Optional.empty(), 0, Optional.of(CHOCOLATE));
        assertFalse(step.restock(), "a step is never automatic, fluid or not");
    }

    @Test
    void fluidOrderMayBeSelectorBound() {
        ProductionOrder<String, String> order = order(chocolate(), 2, 0L).withSelector("intake", 2);
        assertTrue(order.selectorBound());
        assertEquals(2, order.selectorRuns());
        assertEquals(Optional.of("intake"), order.selectorReturn());
        assertEquals(Made.<String>fluid(CHOCOLATE), order.made());
    }

    @Test
    void fluidOrderWithoutSelectorRunsStaysUnbound() {
        ProductionOrder<String, String> order = new ProductionOrder<String, String>(UUID.randomUUID(), STATION, null,
                250, List.of(SupplyLine.of(UUID.randomUUID(), SUGAR, 1)), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                START, 0L, 0L, Optional.empty(), 0L, false, Optional.empty(), Optional.of("x"), 0,
                Optional.of(CHOCOLATE));
        assertFalse(order.selectorBound());
        assertTrue(order.selectorReturn().isEmpty(), "a return input without runs binds nothing (old saves)");
    }

    @Test
    void withStoredCompletesAFluidOrder() {
        ProductionOrder<String, String> order = order(chocolate(), 4, 0L);
        order = order.withDelivered(order.lines().getFirst().id(), 4, START, TIMEOUT)
                .withIngredientsTaken(START, TIMEOUT);
        assertEquals(ProductionOrderState.WAITING_FOR_RESULT, order.state());
        ProductionOrder<String, String> partial = order.withStored(250L, START + 50L, TIMEOUT);
        assertEquals(250L, partial.produced());
        assertEquals(START + 50L + TIMEOUT, partial.deadlineTick(), "a partial arrival refreshes the deadline");
        assertTrue(partial.isOpen());
        ProductionOrder<String, String> done = partial.withStored(1000L, START + 60L, TIMEOUT);
        assertEquals(ProductionOrderState.COMPLETE, done.state());
        assertEquals(1000L, done.produced(), "never more than it waits for");
    }

    @Test
    void oldConstructorMakesAnItemOrder() {
        ProductionOrder<String, String> order = new ProductionOrder<>(UUID.randomUUID(), STATION, PLANK, 4,
                List.of(SupplyLine.of(UUID.randomUUID(), LOG, 1)), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                START, 0L, 0L, Optional.empty(), 0L, false, Optional.empty(), Optional.empty(), 0);
        assertFalse(order.makesFluid());
        assertEquals(PLANK, order.result());
        assertEquals(Optional.of(PLANK), order.itemResult());
        assertEquals(Made.<String>item(PLANK), order.made());
        assertTrue(order.resultFluid().isEmpty());
    }

    @Test
    void anOrderMakesExactlyOneThing() {
        List<SupplyLine<String>> lines = List.of(SupplyLine.of(UUID.randomUUID(), LOG, 1));
        assertThrows(IllegalArgumentException.class, () -> new ProductionOrder<String, String>(UUID.randomUUID(),
                STATION, PLANK, 4, lines, ProductionOrderState.WAITING_FOR_INGREDIENTS, START, 0L, 0L,
                Optional.empty(), 0L, false, Optional.empty(), Optional.empty(), 0, Optional.of(CHOCOLATE)));
        assertThrows(IllegalArgumentException.class, () -> new ProductionOrder<String, String>(UUID.randomUUID(),
                STATION, null, 4, lines, ProductionOrderState.WAITING_FOR_INGREDIENTS, START, 0L, 0L,
                Optional.empty(), 0L, false, Optional.empty(), Optional.empty(), 0, Optional.empty()));
    }

    @Test
    void withSelectorReturnMovesABoundFluidOrder() {
        ProductionOrder<String, String> bound = order(chocolate(), 4, 0L).withSelector("a", 4);
        ProductionOrder<String, String> moved = bound.withSelectorReturn("b");
        assertEquals(Optional.of("b"), moved.selectorReturn());
        assertEquals(4, moved.selectorRuns());
        ProductionOrder<String, String> unbound = order(chocolate(), 4, 0L);
        assertSame(unbound, unbound.withSelectorReturn("b"));
        assertFalse(unbound.selectorBound());
    }

    // --- Rebinding an output's fluid demand (issue #84, ADR-098) ---

    @Test
    void withBackingRequestKeepsEverythingElse() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        ProductionOrder<String, String> started = ProductionOrder.start(UUID.randomUUID(), STATION, chocolate(), 8,
                lineIds, START, TIMEOUT, 0L, a, 2000L);
        ProductionOrder<String, String> order = started.withDelivered(started.lines().getFirst().id(), 8, START,
                TIMEOUT).withIngredientsTaken(START, TIMEOUT).withStored(500L, START + 10L, TIMEOUT);
        assertEquals(500L, order.produced());

        ProductionOrder<String, String> rebound = order.withBackingRequest(b);
        assertEquals(Optional.of(b), rebound.backingRequest());
        assertEquals(2000L, rebound.promisedToRequest());
        assertEquals(500L, rebound.produced());
        assertEquals(order.resultFluid(), rebound.resultFluid());
        assertEquals(order.state(), rebound.state());
        assertEquals(order.lines(), rebound.lines());
        assertEquals(order.deadlineTick(), rebound.deadlineTick());
        assertEquals(order.id(), rebound.id());
        assertEquals(order.resultAmount(), rebound.resultAmount());
        assertThrows(NullPointerException.class, () -> order.withBackingRequest(null));
    }
}
