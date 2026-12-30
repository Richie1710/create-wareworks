package dev.wareworks.gametest;

import static dev.wareworks.gametest.FluidResultOrderGameTests.FIFTH_RIGHT;
import static dev.wareworks.gametest.FluidResultOrderGameTests.INPUT;
import static dev.wareworks.gametest.FluidResultOrderGameTests.ITEM_STATION;
import static dev.wareworks.gametest.FluidResultOrderGameTests.LAVA;
import static dev.wareworks.gametest.FluidResultOrderGameTests.LAVA_ID;
import static dev.wareworks.gametest.FluidResultOrderGameTests.MAGMA;
import static dev.wareworks.gametest.FluidResultOrderGameTests.MAGMA_CHEST;
import static dev.wareworks.gametest.FluidResultOrderGameTests.OUTPUT;
import static dev.wareworks.gametest.FluidResultOrderGameTests.SPARE_CHEST;
import static dev.wareworks.gametest.FluidResultOrderGameTests.STATION;
import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.FluidMakeRefusal;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.FluidStationGoggleSummary;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * A Fluid Output with "From stock, else make it" (issue #84, ADR-098): a pulse that the stock cannot serve starts one
 * production chain for the output's fluid, backed by its demand id; the made fluid is credited once on the collect and
 * served once by an ordinary {@code TANK_DELIVER}. On {@link FluidResultOrderGameTests#warehouse}: a lava station (one
 * magma block makes 1000 mB), an intake, an empty copper lava bay and a lava Fluid Output at
 * {@link FluidResultOrderGameTests#FIFTH_RIGHT}; the machine is the test.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidOutputProductionGameTests {
    private static final int TIMEOUT_TICKS = 2400;
    private static final int CHAIN_TIMEOUT_TICKS = 4800;
    /** Tests that lower the ingredient bound run in their own batch ({@link ConfigOverrides}). */
    static final String BOUND_BATCH = "wareworksfluidoutputbound";

    private static final RackPosition WATER_OUTPUT_LEFT = new RackPosition(0, 0, Side.LEFT);
    private static final RackPosition NUGGET_STATION = new RackPosition(0, 1, Side.RIGHT);
    private static final RackPosition CHAIN_STATION = new RackPosition(1, 1, Side.RIGHT);

    private static final ItemKey MAGMA_CREAM = ItemKey.of(Items.MAGMA_CREAM);
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey NUGGET = ItemKey.of(Items.IRON_NUGGET);
    private static final ItemKey CHAIN = ItemKey.of(Items.CHAIN);

    private FluidOutputProductionGameTests() {
    }

    // --- the option ---------------------------------------------------------------------------------------------------

    /** Option off (the default): the pulse waits "Not in stock" as before, and nothing is planned or ordered. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void optionOffStillWaitsNotInStock(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertFalse(output(aisle).makesFluid(), "off by default");
                    output(aisle).onRedstoneChanged(true);
                    helper.assertTrue(aisle.controller().queuedFluidOutputPulsesForTest().isEmpty(),
                            "an output with the option off queues nothing");
                })
                .thenExecuteAfter(100, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.productionOrders().isEmpty(), "no production order");
                    helper.assertValueEqual(controller.outputWaitReason(FIFTH_RIGHT),
                            Optional.of(NoJobReason.NOT_IN_STOCK), "the output waits for stock");
                    helper.assertValueEqual(controller.fluidMakePlanCountForTest(), 0, "no planner run");
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pulse is still pending");
                })
                .thenSucceed();
    }

    /** Option on, a pulse at 0 mB: within two ticks exactly one lava root of 1000 mB, backed by the demand id. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseStartsOneOrderBackedByTheOutput(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                    helper.assertValueEqual(aisle.controller().queuedFluidOutputPulsesForTest(),
                            java.util.Set.of(output(aisle).demandId()), "the pulse waits for the next tick");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(),
                            "nothing is started inside the pulse");
                })
                .thenExecuteAfter(2, () -> {
                    UUID id = output(aisle).demandId();
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, id);
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(root.backingRequest(), Optional.of(id), "backed by the output");
                    helper.assertValueEqual(root.resultAmount(), 1000, "of 1000 mB");
                    helper.assertFalse(root.isRestock(), "no restock order");
                    helper.assertValueEqual(aisle.controller().fluidMakingMbFor(id), 1000L, "1000 mB being made");
                    helper.assertTrue(aisle.controller().queuedFluidOutputPulsesForTest().isEmpty(),
                            "the queue is drained");
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(id).isEmpty(), "nothing refused");
                })
                .thenSucceed();
    }

    /** Five rule intervals with the order waiting for its magma start no second order and no second planner run. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void passesStartNoSecondOrder(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> onlyRoot(helper, aisle, output(aisle).demandId()))
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertValueEqual(root.produced(), 0L, "still waiting for its magma or its result");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * Review focus 1 (R1): 400 mB of lava in the bay, a pulse of 1000. One order for the 600 the bay lacks; while the 400
     * trip is planned, pumped and poured, while the order waits for its result and while the made lava is carried, no
     * second order (watched on every tick). Then one more delivery of 600: two deliveries in all, 1000 released, the
     * run's surplus of 400 stays in the bay.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noSecondOrderWhileADeliveryIsPlanned(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> CraneTankPlanGameTests.fill(helper, FluidResultOrderGameTests.bay(helper, aisle),
                        Fluids.LAVA, 400))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(LAVA), 400L,
                        "the 400 mB are indexed"))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertTrue(root.resultAmount() >= 600, "made for the 600 mB the bay lacks: " + root);
                    helper.assertValueEqual(root.promisedToRequest(), 600L, "promised 600 mB");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(
                        onlyRoot(helper, aisle, output(aisle).demandId()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    helper.assertValueEqual(delivers.count(), 2, "two deliveries: " + delivers.all());
                    helper.assertValueEqual(delivers.all().stream().mapToInt(job -> job.plannedAmount()).sum(), 1000,
                            "of 1000 mB together");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 400,
                            "the run's surplus stays in the bay");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /** The made lava completes the order once (1000 mB) and is served by exactly one delivery of 1000. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void madeFluidIsCreditedOnceAndDeliveredOnce(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> order.set(onlyRoot(helper, aisle, output(aisle).demandId()).id()))
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> {
                    helper.assertValueEqual(delivers.count(), 0, "nothing delivered before the lava is made");
                    FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(output(aisle).released().millibuckets(), 1000, "1000 mB released");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 0,
                            "nothing left in the bay");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /** The goggle summary carries "being made" while the order is open, nothing refused, and 0 once it is served. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void gogglesShowWhatIsBeingMade(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    FluidStationGoggleSummary summary = output.fluidSummary();
                    helper.assertValueEqual(summary.makingMb(), 1000L, "1000 mB being made");
                    helper.assertTrue(summary.makeRefused().isEmpty(), "nothing refused");
                    helper.assertValueEqual(summary.waiting(), Optional.of(NoJobReason.NOT_IN_STOCK),
                            "and still not in stock");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(onlyRoot(helper, aisle, output(aisle).demandId())
                        .state(), ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().makingMb(), 0L, "nothing being made any more");
                    helper.assertTrue(output.fluidSummary().makeRefused().isEmpty(), "nothing refused");
                    helper.assertTrue(output.fluidSummary().waiting().isEmpty(), "nothing waits");
                })
                .thenSucceed();
    }

    // --- the plan's size ----------------------------------------------------------------------------------------------

    /**
     * D3: a lava keeper reserve larger than the empty bay's room (and no minimum, so no restock order) asks for the need
     * plus a gap that no bay could take. The planner clamps the root to what fits (bay room, four magma in stock), so a
     * pulse still starts one order backed by the output; nothing is refused as {@code NO_FLUID_BAY}.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void reserveGapLargerThanTheBayRoomStillStarts(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicLong reserve = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    long room = FluidResultOrderGameTests.bay(helper, aisle).capacity();
                    reserve.set(room + 1000L);
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.LAVA_BUCKET, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_RESERVE, null, reserve.get());
                    helper.assertValueEqual(aisle.controller().fluidStockRules().reserved(LAVA), reserve.get(),
                            "a lava reserve past the bay's room");
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    UUID id = output(aisle).demandId();
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, id);
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertTrue(root.resultAmount() >= 1000, "at least the pulse's 1000 mB: " + root);
                    helper.assertTrue(root.resultAmount() <= FluidResultOrderGameTests.bay(helper, aisle).capacity(),
                            "no more than the bay takes: " + root);
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(id).isEmpty(), "nothing refused");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = BOUND_BATCH)
    public static void restoreBoundConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /**
     * Not one run fits under the configured ingredient bound (1 item, the lava pattern takes 2 magma): as a keeper's
     * fluid row does, one run is planned once more without the bound, single level, so the pulse starts one order of
     * 1000 mB instead of being refused {@code STATION_TOO_SMALL} on every pass. One evaluation, one counted run.
     */
    @GameTest(template = AISLE_16X10X7, batch = BOUND_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void oneRunAboveTheIngredientBoundStillStarts(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.maxPlanIngredientItems, 1);
        AisleFixture aisle = fixture(helper);
        helper.assertTrue(aisle.productionAt(STATION).setPatternEntry(0, 0, MAGMA, 2), "two magma blocks a run");
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(WareworksConfig.maxPlanIngredientItems(), 1, "a bound below one run");
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    UUID id = output(aisle).demandId();
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, id);
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(root.resultAmount(), 1000, "of one run");
                    helper.assertValueEqual(root.backingRequest(), Optional.of(id), "backed by the output");
                    helper.assertValueEqual(aisle.controller().productionPlanOf(root.id()).size(), 1, "one step");
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(id).isEmpty(), "nothing refused");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "still one order");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "no second run");
                })
                .thenSucceed();
    }

    // --- planner budget -----------------------------------------------------------------------------------------------

    /**
     * Three outputs with the option on: two of water (no pattern makes water: the cheap pre-check, no planner) and the
     * lava one with the magma gone (the planner refuses). Over ten rule intervals the planner runs at most once per
     * tick and at most once per pass; the refusals read {@code NO_PATTERN} and {@code WAITING_FOR_INGREDIENTS} about
     * magma.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void passRunsAtMostOnePlanner(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.fluidOutput(ITEM_STATION);
        aisle.fluidOutputAt(ITEM_STATION).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        aisle.fluidOutput(WATER_OUTPUT_LEFT);
        aisle.fluidOutputAt(WATER_OUTPUT_LEFT).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        emptyMagmaChest(helper, aisle);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicBoolean watching = new AtomicBoolean();
        AtomicInteger last = new AtomicInteger();
        AtomicInteger start = new AtomicInteger();
        helper.onEachTick(() -> {
            if (!watching.get())
                return;
            int now = aisle.controller().fluidMakePlanCountForTest();
            helper.assertTrue(now - last.get() <= 1, "at most one planner run per tick: " + last.get() + " -> " + now);
            last.set(now);
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, aisle, 3);
                    helper.assertValueEqual(aisle.controller().countOf(MAGMA), 0L, "no magma in stock");
                })
                .thenExecute(() -> {
                    census.start();
                    for (RackPosition rack : List.of(FIFTH_RIGHT, ITEM_STATION, WATER_OUTPUT_LEFT)) {
                        helper.assertTrue(aisle.fluidOutputAt(rack).setMakesFluid(true), "make it at " + rack);
                        aisle.fluidOutputAt(rack).onRedstoneChanged(true);
                    }
                    start.set(aisle.controller().fluidMakePlanCountForTest());
                    last.set(start.get());
                    watching.set(true);
                })
                .thenExecuteAfter(10 * ruleInterval(), () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    int runs = controller.fluidMakePlanCountForTest() - start.get();
                    helper.assertTrue(runs >= 5 && runs <= 11, "about one planner run per pass: " + runs);
                    for (RackPosition rack : List.of(ITEM_STATION, WATER_OUTPUT_LEFT))
                        refusal(helper, aisle, rack, RestockOutcome.NO_PATTERN, Optional.empty());
                    refusal(helper, aisle, FIFTH_RIGHT, RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of(MAGMA));
                    helper.assertTrue(controller.productionOrders().isEmpty(), "no order");
                })
                .thenSucceed();
    }

    // --- chains -------------------------------------------------------------------------------------------------------

    /**
     * D4, Goal 2: the lava needs a magma block nobody has; four magma cream make one at a second station. One pulse is
     * one chain of two orders, the root backed by the output, the magma step feeding it; the lava station is fed only
     * after the step completed, the made lava is credited once and delivered once, never two roots for the output.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void pulseStartsATwoStepChain(GameTestHelper helper) {
        AisleFixture aisle = chainFixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> root = new AtomicReference<>();
        AtomicReference<UUID> step = new AtomicReference<>();
        rootFedOnlyAfterItsStep(helper, aisle, step);
        lavaMachines(helper, aisle, census);
        helper.startSequence()
                .thenWaitUntil(() -> chainReady(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    UUID id = output(aisle).demandId();
                    ProductionOrder<ItemKey, RackPosition> lava = onlyRoot(helper, aisle, id);
                    helper.assertValueEqual(lava.made(), Made.<ItemKey>fluid(LAVA_ID), "the root makes lava");
                    helper.assertValueEqual(lava.backingRequest(), Optional.of(id), "backed by the output");
                    List<ProductionOrder<ItemKey, RackPosition>> plan = aisle.controller().productionPlanOf(lava.id());
                    helper.assertValueEqual(plan.size(), 2, "a chain of two: " + plan);
                    ProductionOrder<ItemKey, RackPosition> magma = plan.stream()
                            .filter(order -> !order.id().equals(lava.id())).findFirst().orElseThrow();
                    helper.assertValueEqual(magma.made(), Made.item(MAGMA), "the step makes a magma block");
                    helper.assertTrue(magma.parentLine().isPresent() && lava.lines().stream()
                            .anyMatch(line -> line.id().equals(magma.parentLine().get())), "and feeds the root");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                    root.set(lava.id());
                    step.set(magma.id());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, root.get()).state(),
                        ProductionOrderState.COMPLETE, "the lava order completes"))
                .thenExecute(() -> {
                    helper.assertValueEqual(order(helper, aisle, root.get()).produced(), 1000L, "credited once");
                    helper.assertValueEqual(order(helper, aisle, step.get()).state(), ProductionOrderState.COMPLETE,
                            "after its step");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 0,
                            "nothing left in the bay");
                })
                .thenSucceed();
    }

    /**
     * Anti-goal 5 (D1): while the output-backed chain is open, an item port's own chain is not held back. The item
     * output's redstone-style request (automation) for a chain, made from an iron nugget made from iron at two more
     * stations, is accepted and produced; both chains complete.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void itemPortChainRunsBesideAnOutputChain(GameTestHelper helper) {
        AisleFixture aisle = chainFixture(helper);
        aisle.production(NUGGET_STATION);
        aisle.production(CHAIN_STATION);
        WarehouseProductionBlockEntity nuggets = aisle.productionAt(NUGGET_STATION);
        helper.assertTrue(nuggets.setPatternEntry(0, 0, IRON, 1), "one iron");
        helper.assertTrue(nuggets.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, NUGGET, 1), "makes a nugget");
        WarehouseProductionBlockEntity chains = aisle.productionAt(CHAIN_STATION);
        helper.assertTrue(chains.setPatternEntry(0, 0, NUGGET, 1), "one nugget");
        helper.assertTrue(chains.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, CHAIN, 1), "makes a chain");
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        lavaMachines(helper, aisle, census);
        machine(helper, aisle, NUGGET_STATION, IRON, 1, NUGGET, census);
        machine(helper, aisle, CHAIN_STATION, NUGGET, 1, CHAIN, census);
        AtomicReference<UUID> lava = new AtomicReference<>();
        AtomicReference<UUID> chainRoot = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> chainReady(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertValueEqual(controller.productionPlanOf(root.id()).size(), 2, "the lava chain");
                    lava.set(root.id());
                    BlockPos port = aisle.absoluteRackPos(OUTPUT);
                    helper.assertFalse(controller.hasOpenProductionPlan(port),
                            "an output-backed chain holds no item port back");
                    int before = controller.productionOrders().size();
                    RequestResult request = controller.request(port, CHAIN, 1, RequestQueue.NO_AMOUNT_LIMIT,
                            StockAccess.AUTOMATION);
                    helper.assertTrue(request.isAccepted(), "the port's request is accepted: " + request);
                    helper.assertValueEqual(request.producing(), 1, "and its chain is made");
                    helper.assertValueEqual(controller.productionOrders().size(), before + 2, "a chain of two more");
                    chainRoot.set(controller.productionOrders().stream()
                            .filter(order -> order.made().equals(Made.item(CHAIN))).findFirst().orElseThrow().id());
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(order(helper, aisle, lava.get()).state(), ProductionOrderState.COMPLETE,
                            "the lava chain completes");
                    helper.assertValueEqual(order(helper, aisle, chainRoot.get()).state(),
                            ProductionOrderState.COMPLETE, "the chain order completes");
                })
                .thenWaitUntil(() -> {
                    delivered(helper, aisle, 1000);
                    helper.assertValueEqual(aisle.stationCount(OUTPUT, CHAIN), 1L, "the chain reached the port");
                })
                .thenSucceed();
    }

    // --- one evaluation per tick --------------------------------------------------------------------------------------

    /**
     * D2, P7: a pulse given so that its queue drain and the rule pass fall in the same server tick (the lava refused,
     * magma gone): the planner runs exactly once in that tick, not twice.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseOnARuleTickEvaluatesOnce(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        emptyMagmaChest(helper, aisle);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicBoolean armed = new AtomicBoolean();
        AtomicLong pulsedAt = new AtomicLong(-1L);
        AtomicLong ruleTick = new AtomicLong();
        AtomicInteger before = new AtomicInteger();
        helper.onEachTick(() -> {
            if (!armed.get() || pulsedAt.get() >= 0L)
                return;
            WarehouseControllerBlockEntity controller = aisle.controller();
            long time = helper.getLevel().getGameTime();
            if (controller.nextStockRuleTickForTest() != time + 1)
                return;
            before.set(controller.fluidMakePlanCountForTest());
            ruleTick.set(controller.nextStockRuleTickForTest());
            output(aisle).onRedstoneChanged(true);
            pulsedAt.set(time);
        });
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().countOf(MAGMA), 0L, "no magma in stock");
                })
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 0,
                            "nothing pending, nothing planned");
                    armed.set(true);
                })
                .thenWaitUntil(() -> helper.assertTrue(pulsedAt.get() >= 0L, "the pulse was given"))
                .thenExecuteAfter(3, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.nextStockRuleTickForTest() > ruleTick.get(),
                            "the rule tick ran meanwhile");
                    helper.assertValueEqual(controller.fluidMakePlanCountForTest() - before.get(), 1,
                            "one planner run for the drain and the pass together");
                    refusal(helper, aisle, FIFTH_RIGHT, RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of(MAGMA));
                })
                .thenSucceed();
    }

    /**
     * P7: a redstone clock on a refused output (magma gone) runs no more planners than the rule pass does: over five
     * rule intervals of a pulse every four ticks at most one run per interval (six with the first), the refusal stays;
     * four magma put back through the input start one order within two rule intervals, without a new pulse.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void redstoneClockOnARefusedOutputIsThrottled(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        emptyMagmaChest(helper, aisle);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicBoolean clock = new AtomicBoolean();
        AtomicInteger ticks = new AtomicInteger();
        helper.onEachTick(() -> {
            if (!clock.get())
                return;
            int tick = ticks.getAndIncrement();
            if (tick % 2 == 0)
                output(aisle).onRedstoneChanged(tick % 4 == 0);
        });
        AtomicLong indexedAt = new AtomicLong(-1L);
        AtomicLong orderedAt = new AtomicLong(-1L);
        helper.onEachTick(() -> {
            Optional<WarehouseControllerBlockEntity> controller = aisle.controllerIfPresent();
            if (controller.isEmpty() || clock.get())
                return;
            long time = helper.getLevel().getGameTime();
            if (indexedAt.get() < 0L && orderedAt.get() < 0L && ticks.get() > 0
                    && controller.get().countOf(MAGMA) >= 4L)
                indexedAt.set(time);
            if (orderedAt.get() < 0L && ticks.get() > 0 && !backedRoots(aisle, output(aisle).demandId()).isEmpty())
                orderedAt.set(time);
        });
        AtomicInteger start = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().countOf(MAGMA), 0L, "no magma in stock");
                })
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    start.set(aisle.controller().fluidMakePlanCountForTest());
                    clock.set(true);
                })
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    clock.set(false);
                    output(aisle).onRedstoneChanged(false);
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    int runs = controller.fluidMakePlanCountForTest() - start.get();
                    helper.assertTrue(runs >= 1 && runs <= 6, "at most one planner run per interval: " + runs);
                    refusal(helper, aisle, FIFTH_RIGHT, RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of(MAGMA));
                    helper.assertTrue(controller.productionOrders().isEmpty(), "no order");
                    IItemHandler input = aisle.handlerAt(aisle.rackPos(INPUT));
                    aisle.insertAll(input, MAGMA.toStack(4));
                    census.item(MAGMA, 4);
                })
                .thenWaitUntil(() -> helper.assertTrue(orderedAt.get() >= 0L, "an order was started"))
                .thenExecute(() -> {
                    helper.assertTrue(indexedAt.get() >= 0L, "after the magma was stored");
                    long waited = orderedAt.get() - indexedAt.get();
                    helper.assertTrue(waited <= 2L * ruleInterval(), "within two rule intervals: " + waited);
                    onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(output(aisle).demandId()).isEmpty(),
                            "the refusal is gone");
                })
                .thenSucceed();
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    /** The lava warehouse with a tank crane and a lava Fluid Output at {@link FluidResultOrderGameTests#FIFTH_RIGHT}. */
    static AisleFixture fixture(GameTestHelper helper) {
        AisleFixture aisle = FluidResultOrderGameTests.warehouse(helper, true, 1000);
        aisle.fluidOutput(FIFTH_RIGHT);
        aisle.fluidOutputAt(FIFTH_RIGHT).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
        return aisle;
    }

    /**
     * {@link #fixture} for a chain: the magma blocks taken out of their chest, four magma cream in the spare chest and a
     * second station at {@link FluidResultOrderGameTests#ITEM_STATION} that makes one magma block from four cream.
     */
    private static AisleFixture chainFixture(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        emptyMagmaChest(helper, aisle);
        aisle.insertAll(aisle.handlerAt(aisle.inventoryPos(SPARE_CHEST)), MAGMA_CREAM.toStack(4));
        aisle.production(ITEM_STATION);
        WarehouseProductionBlockEntity cream = aisle.productionAt(ITEM_STATION);
        helper.assertTrue(cream.setPatternEntry(0, 0, MAGMA_CREAM, 4), "four magma cream");
        helper.assertTrue(cream.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, MAGMA, 1), "make a magma block");
        return aisle;
    }

    private static void chainReady(GameTestHelper helper, AisleFixture aisle) {
        ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().countOf(MAGMA), 0L, "no magma in stock");
        helper.assertValueEqual(aisle.controller().countOf(MAGMA_CREAM), 4L, "four magma cream indexed");
    }

    private static void emptyMagmaChest(GameTestHelper helper, AisleFixture aisle) {
        IItemHandler chest = aisle.handlerAt(aisle.inventoryPos(MAGMA_CHEST));
        helper.assertValueEqual(extract(chest, MAGMA, 64), 4, "the four magma blocks taken out");
    }

    static void ready(GameTestHelper helper, AisleFixture aisle) {
        ready(helper, aisle, 1);
    }

    private static void ready(GameTestHelper helper, AisleFixture aisle, int outputs) {
        FluidResultOrderGameTests.ready(helper, aisle);
        WarehouseControllerBlockEntity controller = aisle.controller();
        helper.assertValueEqual(controller.fluidOutputStations().size(), outputs, "the outputs joined");
        helper.assertTrue(controller.isLiveFluidDemand(output(aisle).demandId()), "its demand is live");
    }

    static FluidOutputBlockEntity output(AisleFixture aisle) {
        return aisle.fluidOutputAt(FIFTH_RIGHT);
    }

    private static void makeOn(GameTestHelper helper, AisleFixture aisle) {
        helper.assertTrue(output(aisle).setMakesFluid(true), "the option switched on");
    }

    private static int ruleInterval() {
        return Math.max(1, WareworksConfig.stockRuleIntervalTicks());
    }

    /** The open roots backed by {@code demandId}. */
    static List<ProductionOrder<ItemKey, RackPosition>> backedRoots(AisleFixture aisle, UUID demandId) {
        return aisle.controller().productionOrders().stream().filter(order -> order.isOpen()
                && order.parentLine().isEmpty() && order.backingRequest().filter(demandId::equals).isPresent())
                .toList();
    }

    private static ProductionOrder<ItemKey, RackPosition> onlyRoot(GameTestHelper helper, AisleFixture aisle,
            UUID demandId) {
        List<ProductionOrder<ItemKey, RackPosition>> roots = backedRoots(aisle, demandId);
        if (roots.size() != 1) {
            helper.fail("expected exactly one open root backed by the output, found " + roots);
            throw new IllegalStateException("unreachable");
        }
        return roots.getFirst();
    }

    private static ProductionOrder<ItemKey, RackPosition> order(GameTestHelper helper, AisleFixture aisle, UUID id) {
        Optional<ProductionOrder<ItemKey, RackPosition>> order = aisle.controller().productionOrders().stream()
                .filter(candidate -> candidate.id().equals(id)).findFirst();
        if (order.isEmpty()) {
            helper.fail("no order " + id);
            throw new IllegalStateException("unreachable");
        }
        return order.get();
    }

    /** Fails on any tick with two open roots backed by the output. */
    private static void atMostOneBackedRoot(GameTestHelper helper, AisleFixture aisle) {
        helper.onEachTick(() -> {
            if (aisle.controllerIfPresent().isEmpty())
                return;
            List<ProductionOrder<ItemKey, RackPosition>> roots = backedRoots(aisle, output(aisle).demandId());
            if (roots.size() > 1)
                helper.fail("two open roots backed by the output: " + roots);
        });
    }

    /** Fails on any tick on which the crane serves the lava station while the magma step {@code step} is open. */
    private static void rootFedOnlyAfterItsStep(GameTestHelper helper, AisleFixture aisle, AtomicReference<UUID> step) {
        helper.onEachTick(() -> {
            if (step.get() == null || aisle.controllerIfPresent().isEmpty())
                return;
            boolean open = aisle.controller().productionOrders().stream()
                    .anyMatch(order -> order.id().equals(step.get()) && order.isOpen());
            if (open)
                aisle.dock().currentJob().filter(job -> job.target().equals(STATION)).ifPresent(job -> helper.fail(
                        "the lava station was fed before its magma step completed: " + job));
        });
    }

    private static void refusal(GameTestHelper helper, AisleFixture aisle, RackPosition rack, RestockOutcome outcome,
            Optional<ItemKey> about) {
        Optional<FluidMakeRefusal> refusal = aisle.controller()
                .fluidMakeRefusalFor(aisle.fluidOutputAt(rack).demandId());
        helper.assertTrue(refusal.isPresent(), "a refusal at " + rack);
        helper.assertValueEqual(refusal.get().outcome(), outcome, "the outcome at " + rack);
        helper.assertValueEqual(refusal.get().about(), about, "what it names at " + rack);
    }

    /** The output's released tank holds {@code mb}, nothing is pending and the crane is idle with an empty tank. */
    private static void delivered(GameTestHelper helper, AisleFixture aisle, int mb) {
        FluidOutputBlockEntity output = output(aisle);
        helper.assertValueEqual(output.released().millibuckets(), mb, "the released tank holds " + mb);
        helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
    }

    /** The magma machine (four cream into one magma block through the input) and the lava machine, every tick. */
    private static void lavaMachines(GameTestHelper helper, AisleFixture aisle,
            FluidResultOrderGameTests.Census census) {
        machine(helper, aisle, ITEM_STATION, MAGMA_CREAM, 4, MAGMA, census);
        helper.onEachTick(() -> {
            if (aisle.controllerIfPresent().isEmpty() || aisle.stationCount(STATION, MAGMA) < 1L
                    || aisle.dock().currentJob().filter(job -> job.target().equals(STATION)).isPresent())
                return;
            helper.assertValueEqual(extract(aisle.handlerAt(aisle.rackPos(STATION)), MAGMA, 1), 1,
                    "the machine took the magma");
            census.item(MAGMA, -1);
            FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census);
        });
    }

    /** A machine at {@code rack}: {@code count} of {@code in} become one {@code out} returned through the input. */
    private static void machine(GameTestHelper helper, AisleFixture aisle, RackPosition rack, ItemKey in, int count,
            ItemKey out, FluidResultOrderGameTests.Census census) {
        helper.onEachTick(() -> {
            if (aisle.controllerIfPresent().isEmpty() || aisle.stationCount(rack, in) < count
                    || aisle.dock().currentJob().filter(job -> job.target().equals(rack)).isPresent())
                return;
            helper.assertValueEqual(extract(aisle.handlerAt(aisle.rackPos(rack)), in, count), count,
                    "the machine at " + rack + " took its ingredients");
            census.item(in, -count);
            aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), out.toStack(1));
            census.item(out, 1);
        });
    }

    private static int extract(IItemHandler handler, ItemKey key, int count) {
        int taken = 0;
        for (int slot = 0; slot < handler.getSlots() && taken < count; slot++) {
            if (key.matches(handler.getStackInSlot(slot)))
                taken += handler.extractItem(slot, count - taken, false).getCount();
        }
        return taken;
    }
}
