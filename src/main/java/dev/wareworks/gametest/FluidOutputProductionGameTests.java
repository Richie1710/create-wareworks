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

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.FluidMakeRefusal;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidContainers;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.FluidStationGoggleSummary;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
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
    /** The package mode refusal switches the world's package mode, in a batch of its own. */
    static final String PACKAGE_BATCH = "wareworksfluidoutputpackagemode";
    /** The queue refusal lowers the open production orders to one, in a batch of its own. */
    static final String BUSY_BATCH = "wareworksfluidoutputbusy";
    /** The keeper reserve test switches automatic restocking off, in a batch of its own. */
    static final String NO_RESTOCK_BATCH = "wareworksfluidoutputnorestock";
    /** The order timeout in {@link FluidResultOrderGameTests#TIMEOUT_BATCH}, which restores it. */
    private static final int SHORT_ORDER_TIMEOUT = 200;

    private static final RackPosition WATER_OUTPUT_LEFT = new RackPosition(0, 0, Side.LEFT);
    private static final RackPosition NUGGET_STATION = new RackPosition(0, 1, Side.RIGHT);
    private static final RackPosition CHAIN_STATION = new RackPosition(1, 1, Side.RIGHT);

    private static final ItemKey MAGMA_CREAM = ItemKey.of(Items.MAGMA_CREAM);
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey NUGGET = ItemKey.of(Items.IRON_NUGGET);
    private static final ItemKey CHAIN = ItemKey.of(Items.CHAIN);
    private static final ItemKey SWORD = ItemKey.of(Items.IRON_SWORD);
    private static final ItemKey COBBLE = FluidResultOrderGameTests.COBBLE;
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);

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

    // --- refusals and their healing (D5) ------------------------------------------------------------------------------

    /** The lava pattern's result cleared: {@code NO_PATTERN} by the cheap check, no planner; written again, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noPatternRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        WarehouseProductionBlockEntity station = aisle.productionAt(STATION);
        new Healing(helper, aisle, RestockOutcome.NO_PATTERN, Optional.empty())
                .cause(() -> helper.assertValueEqual(station.editFluidResult(0, Optional.empty()),
                        WarehouseProductionBlockEntity.EditOutcome.CHANGED, "the lava result cleared"))
                .refused(summary -> helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 0,
                        "no planner run for a fluid nothing makes"))
                .fix(() -> helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(LAVA_ID, 1000))),
                        WarehouseProductionBlockEntity.EditOutcome.CHANGED, "the lava result written again"))
                .run();
    }

    /** The magma gone: {@code WAITING_FOR_INGREDIENTS} about magma; four magma stored through the input, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void missingIngredientRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        emptyMagmaChest(helper, aisle);
        Healing healing = new Healing(helper, aisle, RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of(MAGMA));
        healing.fix(() -> {
            aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), MAGMA.toStack(4));
            healing.census.item(MAGMA, 4);
        }).fixSeen(() -> helper.assertValueEqual(aisle.controller().countOf(MAGMA), 4L, "the magma is stored"))
                .run();
    }

    /**
     * The lava pattern also needs 250 mB of water and no bay holds any: {@code WAITING_FOR_FLUID} about the water
     * bucket, named "Water" in the goggles; a copper bay placed and filled with 1000 mB of water heals it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void missingFluidIngredientRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        WarehouseProductionBlockEntity station = aisle.productionAt(STATION);
        Healing healing = new Healing(helper, aisle, RestockOutcome.WAITING_FOR_FLUID, Optional.of(WATER_BUCKET));
        healing.cause(() -> helper.assertValueEqual(station.editFluidCell(0, 0, "minecraft:water", 250),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "250 mB of water too"))
                .refused(summary -> {
                    Component named = FluidContainers.missingName(true, summary.makeAbout().orElseThrow());
                    helper.assertValueEqual(named, new FluidStack(Fluids.WATER, 1000).getHoverName(),
                            "the goggles name the water itself");
                    helper.assertFalse(named.equals(WATER_BUCKET.toStack().getHoverName()), "not the bucket");
                })
                .fix(() -> helper.setBlock(aisle.rackPos(ITEM_STATION), WareworksBlocks.FLUID_BAY_COPPER
                        .getDefaultState().setValue(FluidBayBlock.FACING, aisle.sideDirection(ITEM_STATION))))
                .fixSeen(() -> {
                    FluidResultOrderGameTests.ready(helper, aisle);
                    FluidBayBlockEntity bay = CraneTankPlanGameTests.bayAt(helper, aisle, ITEM_STATION);
                    if (bay.millibuckets() == 0) {
                        CraneTankPlanGameTests.fill(helper, bay, Fluids.WATER, 1000);
                        healing.census.fluid(WATER, 1000);
                    }
                    helper.assertValueEqual(aisle.controller().availableFluid(WATER), 1000L, "the water is indexed");
                })
                .run();
    }

    /**
     * Ten iron swords (ten stacks) and 250 mB of water per run do not fit the station's nine buffer slots:
     * {@code STATION_TOO_SMALL}, the goggles' {@code .station_too_small} line; the pattern back to one magma block heals
     * it. The planner weighs the buffer only for a pattern with a fluid cell ({@code ProductionPlanner#payFluids}, as
     * {@code FluidRestockGameTests#refusedPlanHandsTheTurnOn} does), so the water cell is part of the cause.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stationTooSmallRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        IItemHandler spare = aisle.handlerAt(aisle.inventoryPos(SPARE_CHEST));
        for (int i = 0; i < 10; i++)
            aisle.insertAll(spare, SWORD.toStack(1));
        WarehouseProductionBlockEntity station = aisle.productionAt(STATION);
        new Healing(helper, aisle, RestockOutcome.STATION_TOO_SMALL, Optional.empty())
                .cause(() -> {
                    helper.assertTrue(station.setPatternEntry(0, 0, SWORD, 10), "ten swords per run");
                    helper.assertValueEqual(station.editFluidCell(0, 0, "minecraft:water", 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "and 250 mB of water");
                })
                .causeSeen(() -> helper.assertValueEqual(aisle.controller().countOf(SWORD), 10L, "the swords stored"))
                .refused(summary -> helper.assertTrue(WareworksLang.fluidMakeReasonKey(summary.makeRefused()
                        .orElseThrow()).endsWith(".station_too_small"), "the goggles' station line"))
                .fix(() -> {
                    helper.assertTrue(station.setPatternEntry(0, 0, MAGMA, 1), "one magma block again");
                    helper.assertValueEqual(station.editFluidCell(0, 0, null, 0),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "and no water");
                })
                .run();
    }

    /** No crane has a tank: {@code NO_TANK_CRANE}; the tank fitted, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noTankCraneRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper, false);
        Healing healing = new Healing(helper, aisle, RestockOutcome.NO_TANK_CRANE, Optional.empty());
        healing.fix(() -> {
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
            healing.census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
        }).run();
    }

    /** The Fluid Intake broken: {@code NO_FLUID_INTAKE}; placed again, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noIntakeRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        new Healing(helper, aisle, RestockOutcome.NO_FLUID_INTAKE, Optional.empty())
                .cause(() -> aisle.breakBlock(aisle.rackPos(FluidResultOrderGameTests.INTAKE)))
                .causeSeen(() -> settled(helper, aisle, 0))
                .fix(() -> aisle.fluidIntake(FluidResultOrderGameTests.INTAKE))
                .fixSeen(() -> settled(helper, aisle, 1))
                .run();
    }

    /** The only lava bay broken (a chest takes no lava): {@code NO_FLUID_BAY}; placed again, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noBayRefusesAndHeals(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        BlockPos bay = aisle.rackPos(FluidResultOrderGameTests.LAVA_BAY);
        new Healing(helper, aisle, RestockOutcome.NO_FLUID_BAY, Optional.empty())
                .cause(() -> aisle.breakBlock(bay))
                .causeSeen(() -> {
                    settled(helper, aisle, 1);
                    helper.assertFalse(helper.getBlockState(bay).is(WareworksBlocks.FLUID_BAY_COPPER.get()),
                            "the bay is gone");
                })
                .fix(() -> helper.setBlock(bay, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                        .setValue(FluidBayBlock.FACING, aisle.sideDirection(FluidResultOrderGameTests.LAVA_BAY))))
                .fixSeen(() -> {
                    settled(helper, aisle, 1);
                    FluidResultOrderGameTests.bay(helper, aisle);
                })
                .run();
    }

    /** A keeper's FLUID lava row with a maximum of 500 mB (one run makes 1000): {@code NO_ROOM}; row cleared, one order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void keeperMaximumRefuses(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        new Healing(helper, aisle, RestockOutcome.NO_ROOM, Optional.empty())
                .cause(() -> {
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.LAVA_BUCKET, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MAXIMUM, null, 500L);
                })
                .fix(() -> aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER).editRule(0,
                        StockKeeperRules.FIELD_CLEAR_ROW, null, 0L))
                .run();
    }

    @AfterBatch(batch = PACKAGE_BATCH)
    public static void restorePackageMode(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /** Package mode on: {@code PACKAGE_MODE}; switched off inside the test, one order without a pulse. */
    @GameTest(template = AISLE_16X10X7, batch = PACKAGE_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void packageModeRefusesAndHeals(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.packageModeEnabled, true);
        AisleFixture aisle = fixture(helper);
        new Healing(helper, aisle, RestockOutcome.PACKAGE_MODE, Optional.empty())
                .fix(() -> {
                    ConfigOverrides.set(helper, WareworksConfig.SERVER.packageModeEnabled, false);
                    helper.assertFalse(WareworksConfig.packageModeEnabled(), "package mode is off again");
                })
                .run();
    }

    /**
     * Lava stopped by a lost batch: {@code PAUSED} across five intervals, the goggles' {@code .paused} line (it points
     * at the station); the station's own resume lifts it, and one order starts without a pulse (R6).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pausedPointsAtTheStationAndHealsAfterResume(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        new Healing(helper, aisle, RestockOutcome.PAUSED, Optional.empty())
                .cause(() -> aisle.controller().pauseFluidProductionForTest(LAVA_ID,
                        StockRulePause.Cause.ORDER_TIMED_OUT))
                .blockedFor(5)
                .refused(summary -> helper.assertTrue(WareworksLang.fluidMakeReasonKey(summary.makeRefused()
                        .orElseThrow()).endsWith(".paused"), "the goggles' paused line"))
                .fix(() -> {
                    helper.assertFalse(aisle.productionAt(STATION).resumeStoppedProducts().isEmpty(),
                            "the station's resume lifts the lava stop");
                    helper.assertFalse(aisle.controller().isFluidProductionPaused(LAVA_ID), "lifted");
                })
                .run();
    }

    @AfterBatch(batch = BUSY_BATCH)
    public static void restoreBusyConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /** One open order in a queue of one: {@code ORDERS_BUSY}; the hand order cancelled, one order. */
    @GameTest(template = AISLE_16X10X7, batch = BUSY_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void ordersBusyRefusesAndHeals(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.maxProductionOrders, 1);
        AisleFixture aisle = fixture(helper);
        UUID hand = UUID.randomUUID();
        new Healing(helper, aisle, RestockOutcome.ORDERS_BUSY, Optional.empty())
                .cause(() -> helper.assertTrue(aisle.controller().addProductionOrderForTest(new ProductionOrder<>(hand,
                        STATION, COBBLE, 1, List.of(new SupplyLine<>(UUID.randomUUID(), IRON, 1, 1)),
                        ProductionOrderState.WAITING_FOR_RESULT, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L,
                        false, Optional.empty())), "a cobblestone order by hand fills the queue"))
                .fix(() -> helper.assertTrue(aisle.controller().cancelProductionOrder(hand).isPresent(),
                        "the hand order cancelled"))
                .run();
    }

    /**
     * R9, D5: the motor stopped, so the magma never reaches the machine and the order times out with nothing lost. No
     * pause; the first rule pass after the timeout starts exactly one new order backed by the output while the motor is
     * still stopped (nothing in the evaluation looks at it). The motor on again, the new order completes and is
     * delivered once. Never two open backed orders, and two in all.
     */
    @GameTest(template = AISLE_16X10X7, batch = FluidResultOrderGameTests.TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void timeoutWithoutLostIngredientsOrdersAgain(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        Map<UUID, ProductionOrder<ItemKey, RackPosition>> seen = new LinkedHashMap<>();
        AtomicLong endedAt = new AtomicLong(-1L);
        AtomicLong orderedAgainAt = new AtomicLong(-1L);
        helper.onEachTick(() -> {
            Optional<WarehouseControllerBlockEntity> controller = aisle.controllerIfPresent();
            if (controller.isEmpty())
                return;
            UUID id = output(aisle).demandId();
            for (ProductionOrder<ItemKey, RackPosition> order : controller.get().productionOrders()) {
                if (order.parentLine().isEmpty() && order.backingRequest().filter(id::equals).isPresent())
                    seen.put(order.id(), order);
            }
            helper.assertTrue(seen.size() <= 2, "the timed-out order and one re-order at most: " + seen.keySet());
            long time = helper.getLevel().getGameTime();
            if (seen.size() >= 1 && endedAt.get() < 0L && !seen.values().iterator().next().isOpen())
                endedAt.set(time);
            if (seen.size() == 2 && orderedAgainAt.get() < 0L)
                orderedAgainAt.set(time);
        });
        lavaMachine(helper, aisle, census);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    aisle.motor().generatedSpeed.setValue(0);
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> onlyRoot(helper, aisle, output(aisle).demandId()))
                .thenWaitUntil(() -> helper.assertTrue(endedAt.get() >= 0L, "the first order ended"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> first = seen.values().iterator().next();
                    helper.assertValueEqual(first.state(), ProductionOrderState.TIMED_OUT, "it timed out");
                    helper.assertFalse(first.endedWithLostIngredients(), "with nothing lost");
                    helper.assertFalse(aisle.controller().isFluidProductionPaused(LAVA_ID), "so lava is not paused");
                })
                .thenWaitUntil(() -> helper.assertTrue(orderedAgainAt.get() >= 0L, "a second order started"))
                .thenExecute(() -> {
                    long waited = orderedAgainAt.get() - endedAt.get();
                    helper.assertTrue(waited <= 2L * ruleInterval(), "within two rule intervals: " + waited);
                    helper.assertValueEqual(aisle.motor().generatedSpeed.getValue(), 0, "while the motor is stopped");
                    helper.assertFalse(aisle.controller().isFluidProductionPaused(LAVA_ID), "still not paused");
                    aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(seen.size(), 2, "two orders in all: " + seen.keySet());
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 1000, "of 1000 mB");
                })
                .thenSucceed();
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    // --- demand id renewals and persistence (D8, D10) -----------------------------------------------------------------

    /**
     * R4: the empty stock tank is taken out while the order runs. The output keeps its pending fluid under a fresh
     * demand id, and the order follows it: still one order, backed by the new id, completed and served by one delivery
     * for the new id.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankTakenOutMidOrderRebinds(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> oldId = new AtomicReference<>();
        AtomicReference<UUID> newId = new AtomicReference<>();
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fitEmptyTank(helper, aisle);
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    oldId.set(output(aisle).demandId());
                    order.set(onlyRoot(helper, aisle, oldId.get()).id());
                })
                .thenExecute(() -> {
                    takeEmptyTank(helper, aisle, census);
                    newId.set(output(aisle).demandId());
                    helper.assertFalse(newId.get().equals(oldId.get()), "a new demand id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pending fluid is kept");
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, newId.get());
                    helper.assertValueEqual(root.id(), order.get(), "the same order");
                    helper.assertTrue(backedRoots(aisle, oldId.get()).isEmpty(), "nothing backed by the old id");
                    helper.assertValueEqual(aisle.controller().fluidMakingMbFor(newId.get()), 1000L,
                            "1000 mB being made for the new id");
                })
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    helper.assertValueEqual(onlyRoot(helper, aisle, newId.get()).id(), order.get(), "still the order");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().requestIdOrNull(), newId.get(),
                            "for the new demand id");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * D8 (review fix): the made lava is credited and the crane carries all 1000 mB to the output when the empty stock
     * tank is taken out. The carrying delivery moves to the new demand id instead of being cancelled: the crane does not
     * turn back to a bay, the made fluid keeps counting as on its way for the pending pulse, and no second order starts
     * for it (the bay is empty again and the first order already completed). One delivery of 1000, for the new id.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankTakenOutWhileCarryingKeepsTheDelivery(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> order = new AtomicReference<>();
        AtomicReference<UUID> newId = new AtomicReference<>();
        AtomicReference<UUID> job = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fitEmptyTank(helper, aisle);
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> order.set(onlyRoot(helper, aisle, output(aisle).demandId()).id()))
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(running -> running.type()
                        == JobType.TANK_DELIVER && running.picked() && running.heldAmount() == 1000).isPresent(),
                        "the crane carries the made lava to the output"))
                .thenExecute(() -> {
                    UUID oldId = output(aisle).demandId();
                    helper.assertValueEqual(order(helper, aisle, order.get()).state(), ProductionOrderState.COMPLETE,
                            "the order completed on the collect");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 0,
                            "the bay is empty again");
                    job.set(aisle.dock().currentJob().orElseThrow().id());
                    takeEmptyTank(helper, aisle, census);
                    newId.set(output(aisle).demandId());
                    helper.assertFalse(newId.get().equals(oldId), "a new demand id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pending fluid is kept");
                    var carrying = aisle.dock().currentJob().orElseThrow();
                    helper.assertValueEqual(carrying.id(), job.get(), "the same delivery");
                    helper.assertValueEqual(carrying.target(), FIFTH_RIGHT, "still bound for the output");
                    helper.assertValueEqual(carrying.requestIdOrNull(), newId.get(), "now for the new demand id");
                })
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    helper.assertTrue(backedRoots(aisle, newId.get()).isEmpty(), "no second order: "
                            + aisle.controller().productionOrders());
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().id(), job.get(), "the carried one");
                    helper.assertValueEqual(delivers.all().getFirst().requestIdOrNull(), newId.get(),
                            "landed for the new demand id");
                    helper.assertTrue(backedRoots(aisle, newId.get()).isEmpty(), "no second order");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * R4: the tank taken out and put back in one tick (a wrench break another mod cancelled) renews the id twice; the
     * order ends on the third id, and no second order starts.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void takeOutAndRestoreInOneTickRebindsOnce(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        List<UUID> ids = new java.util.ArrayList<>();
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fitEmptyTank(helper, aisle);
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    ids.add(output(aisle).demandId());
                    order.set(onlyRoot(helper, aisle, ids.getFirst()).id());
                })
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    ItemStack taken = output.takeTank();
                    ids.add(output.demandId());
                    output.restoreTankForTest(taken);
                    ids.add(output.demandId());
                    helper.assertValueEqual(java.util.Set.copyOf(ids).size(), 3, "three ids: " + ids);
                    helper.assertTrue(output.stockFitted(), "the tank is back");
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, ids.get(2));
                    helper.assertValueEqual(root.id(), order.get(), "the same order on the third id");
                    helper.assertTrue(backedRoots(aisle, ids.get(0)).isEmpty() && backedRoots(aisle, ids.get(1))
                            .isEmpty(), "nothing on the first two ids");
                    helper.assertValueEqual(aisle.controller().fluidMakingMbFor(ids.get(2)), 1000L,
                            "1000 mB being made for the third id");
                })
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    helper.assertValueEqual(onlyRoot(helper, aisle, ids.get(2)).id(), order.get(), "still the order");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * R4: a pulse queued and the tank taken out in the same tick. The queued evaluation moves to the new id and starts
     * exactly one order, backed by it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseQueuedAndTankTakenOutInOneTick(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> newId = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fitEmptyTank(helper, aisle);
                    census.start();
                    makeOn(helper, aisle);
                })
                .thenExecute(() -> {
                    UUID old = output(aisle).demandId();
                    output(aisle).onRedstoneChanged(true);
                    helper.assertValueEqual(aisle.controller().queuedFluidOutputPulsesForTest(), java.util.Set.of(old),
                            "the pulse is queued under the old id");
                    takeEmptyTank(helper, aisle, census);
                    newId.set(output(aisle).demandId());
                    helper.assertValueEqual(aisle.controller().queuedFluidOutputPulsesForTest(),
                            java.util.Set.of(newId.get()), "the queued pulse moved to the new id");
                })
                .thenExecuteAfter(2, () -> {
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, newId.get());
                    helper.assertValueEqual(root.backingRequest(), Optional.of(newId.get()), "backed by the new id");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * R4: a data merge loads another {@code DemandId} with 1000 mB still pending: the order follows the loaded id and
     * no second order starts. A second merge with nothing pending leaves the order backed by the id it had (it runs on,
     * its lava will land as stock), and nothing new is ordered.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void dataMergeKeepingPendingRebinds(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> oldId = new AtomicReference<>();
        AtomicReference<UUID> merged = new AtomicReference<>();
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    oldId.set(output(aisle).demandId());
                    order.set(onlyRoot(helper, aisle, oldId.get()).id());
                })
                .thenExecute(() -> {
                    merged.set(UUID.randomUUID());
                    merge(helper, aisle, merged.get(), 1000);
                    helper.assertValueEqual(output(aisle).demandId(), merged.get(), "the loaded id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "1000 mB pending");
                    helper.assertValueEqual(onlyRoot(helper, aisle, merged.get()).id(), order.get(),
                            "the order follows the loaded id");
                    helper.assertTrue(backedRoots(aisle, oldId.get()).isEmpty(), "nothing on the old id");
                    helper.assertValueEqual(aisle.controller().fluidMakingMbFor(merged.get()), 1000L,
                            "1000 mB being made for the loaded id");
                })
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenExecute(() -> {
                    UUID second = UUID.randomUUID();
                    merge(helper, aisle, second, 0);
                    helper.assertValueEqual(output(aisle).demandId(), second, "the second loaded id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(onlyRoot(helper, aisle, merged.get()).id(), order.get(),
                            "the order runs on, backed by the id it had");
                    helper.assertTrue(backedRoots(aisle, second).isEmpty(), "nothing on the second id");
                })
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "still one order");
                    helper.assertTrue(order(helper, aisle, order.get()).isOpen(), "and it is open");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    /**
     * D8: the filter changed to water while the lava order runs. The output's pending is dropped and its id renewed; the
     * order is not cancelled (still backed by the dead id), completes, and its lava lands in the bay. No lava is ever
     * delivered to the output.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void filterChangeMidOrderSendsTheProductToStock(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        AtomicReference<UUID> oldId = new AtomicReference<>();
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    oldId.set(output(aisle).demandId());
                    order.set(onlyRoot(helper, aisle, oldId.get()).id());
                })
                .thenExecute(() -> {
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
                    helper.assertFalse(output(aisle).demandId().equals(oldId.get()), "a new demand id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "the pending lava is dropped");
                    ProductionOrder<ItemKey, RackPosition> running = order(helper, aisle, order.get());
                    helper.assertTrue(running.isOpen(), "the order is not cancelled");
                    helper.assertValueEqual(running.backingRequest(), Optional.of(oldId.get()),
                            "still backed by the dead id");
                    helper.assertValueEqual(running.resultAmount(), 1000, "and not trimmed");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle)
                        .millibuckets(), 1000, "the lava landed in the bay"))
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 0, "nothing delivered: " + delivers.all());
                    helper.assertTrue(output(aisle).released().isEmpty(), "the released tank is empty");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 1000,
                            "the lava stays in the bay");
                })
                .thenSucceed();
    }

    /** D8: the output broken mid order. The order runs to completion and its lava lands in the bay. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void brokenOutputLeavesTheOrderRunning(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> order.set(onlyRoot(helper, aisle, output(aisle).demandId()).id()))
                .thenExecute(() -> {
                    UUID id = output(aisle).demandId();
                    helper.setBlock(aisle.rackPos(FIFTH_RIGHT), net.minecraft.world.level.block.Blocks.AIR);
                    helper.assertFalse(aisle.controller().isLiveFluidDemand(id), "the demand is over");
                    helper.assertTrue(order(helper, aisle, order.get()).isOpen(), "the order runs on");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle)
                        .millibuckets(), 1000, "the lava landed in the bay"))
                .thenExecuteAfter(2 * ruleInterval(), () -> helper.assertValueEqual(
                        aisle.controller().productionOrders().stream().filter(ProductionOrder::isOpen).count(), 0L,
                        "no order open"))
                .thenSucceed();
    }

    /**
     * Review focus 5 (D10): the crane carries the made lava when dock and controller are saved and replaced. The order
     * reads back with the same id and backing id (no load-time check drops an order whose backing id is no request), the
     * output still counts 1000 mB as being made, the landing credits once, one delivery follows, and the reloaded
     * controller plans nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void outputOrderSurvivesSaveMidCarry(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> id = new AtomicReference<>();
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    id.set(output(aisle).demandId());
                    order.set(onlyRoot(helper, aisle, id.get()).id());
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, order.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> FluidResultOrderGameTests.carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    level.setBlockEntity(FluidResultOrderGameTests.loadCopy(helper, dock, dockTag,
                            StackerCraneBlockEntity.class));
                    level.setBlockEntity(FluidResultOrderGameTests.loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && aisle.controller() != controller, "both replaced");
                    helper.assertValueEqual(aisle.dock().currentJob().map(TransportJob::id), Optional.of(job.id()),
                            "the same job id");
                    ProductionOrder<ItemKey, RackPosition> read = order(helper, aisle, order.get());
                    helper.assertTrue(read.isOpen(), "the order reads back open");
                    helper.assertValueEqual(read.backingRequest(), Optional.of(id.get()), "backed by the output");
                    helper.assertValueEqual(read.produced(), 0L, "nothing produced yet");
                })
                .thenExecuteAfter(1, () -> {
                    if (order(helper, aisle, order.get()).produced() == 0L)
                        helper.assertValueEqual(aisle.controller().fluidMakingMbFor(id.get()), 1000L,
                                "still 1000 mB being made for the output");
                })
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().requestIdOrNull(), id.get(), "for the output");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 0,
                            "the reloaded controller planned nothing");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 0,
                            "nothing left in the bay");
                })
                .thenSucceed();
    }

    /**
     * R10: a refusal stored under the old id is dropped by the rebind (right in the call, before any tick) and made
     * afresh under the new id by the next evaluation, which the goggles then show.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void rebindDropsTheRefusal(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        emptyMagmaChest(helper, aisle);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        AtomicReference<UUID> oldId = new AtomicReference<>();
        AtomicLong takenAt = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().countOf(MAGMA), 0L, "no magma"))
                .thenExecute(() -> {
                    fitEmptyTank(helper, aisle);
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    oldId.set(output(aisle).demandId());
                    refusal(helper, aisle, FIFTH_RIGHT, RestockOutcome.WAITING_FOR_INGREDIENTS, Optional.of(MAGMA));
                })
                .thenExecute(() -> {
                    takeEmptyTank(helper, aisle, census);
                    UUID now = output(aisle).demandId();
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(oldId.get()).isEmpty(),
                            "the old id's refusal is dropped");
                    helper.assertTrue(aisle.controller().fluidMakeRefusalFor(now).isEmpty(),
                            "and not carried over to the new id");
                    takenAt.set(helper.getLevel().getGameTime());
                })
                .thenWaitUntil(() -> refusal(helper, aisle, FIFTH_RIGHT, RestockOutcome.WAITING_FOR_INGREDIENTS,
                        Optional.of(MAGMA)))
                .thenExecute(() -> {
                    long waited = helper.getLevel().getGameTime() - takenAt.get();
                    helper.assertTrue(waited <= 2L * ruleInterval(), "made again within two rule intervals: " + waited);
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().makeRefused(),
                            Optional.of(RestockOutcome.WAITING_FOR_INGREDIENTS), "the goggles show it");
                    helper.assertValueEqual(output.fluidSummary().makeAbout(), Optional.of(MAGMA), "naming magma");
                    helper.assertTrue(backedRoots(aisle, output.demandId()).isEmpty(), "no order");
                })
                .thenSucceed();
    }

    /**
     * D8, P9: the option turned off while the order runs. Nothing is cancelled or trimmed (its result amount is watched
     * on every tick; its state moves on as the crane feeds the station, as for any order), the id stays, no new order
     * starts and no planner runs; the goggles still show "being made" and no refusal. The order completes, is credited
     * once and served once from stock as before.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void optionTurnedOffMidOrderRunsOn(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        AtomicReference<UUID> id = new AtomicReference<>();
        AtomicReference<ProductionOrder<ItemKey, RackPosition>> frozen = new AtomicReference<>();
        helper.onEachTick(() -> {
            if (frozen.get() == null || aisle.controllerIfPresent().isEmpty())
                return;
            ProductionOrder<ItemKey, RackPosition> now = order(helper, aisle, frozen.get().id());
            if (now.state() == ProductionOrderState.CANCELLED || now.state() == ProductionOrderState.TIMED_OUT
                    || now.resultAmount() != frozen.get().resultAmount())
                helper.fail("the order was cancelled or trimmed: " + now);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    id.set(output(aisle).demandId());
                    frozen.set(onlyRoot(helper, aisle, id.get()));
                })
                .thenExecute(() -> {
                    helper.assertTrue(output(aisle).setMakesFluid(false), "the option switched off");
                    helper.assertValueEqual(output(aisle).demandId(), id.get(), "the same demand id");
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pending is kept");
                    helper.assertValueEqual(order(helper, aisle, frozen.get().id()).backingRequest(),
                            Optional.of(id.get()), "still backed by the output");
                })
                .thenExecuteAfter(5 * ruleInterval(), () -> {
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "no new order");
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "no new planner run");
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().makingMb(), 1000L, "still being made");
                    helper.assertTrue(output.fluidSummary().makeRefused().isEmpty(), "no refusal shown");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, frozen.get().id()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the order waits for its lava"))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, frozen.get().id());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 1000L, "credited 1000 mB once");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(aisle.controller().fluidMakePlanCountForTest(), 1, "one planner run");
                })
                .thenSucceed();
    }

    // --- the keeper reserve and other users of made fluid (R3, R9) ---------------------------------------------------

    @AfterBatch(batch = NO_RESTOCK_BATCH)
    public static void restoreRestock(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /**
     * Review focus 4 (R3, D3 case e): a lava keeper row (minimum and reserve 2000 mB) with automatic restocking off, no
     * lava in stock, a pulse of 1000. The output's order is the need plus the reserve gap, 3000 mB (three runs), one
     * order only; no restock order ever. Once all three landed one delivery of 1000 (the reserve holds the rest back),
     * 2000 mB stay in the bay and nothing more is ordered.
     */
    @GameTest(template = AISLE_16X10X7, batch = NO_RESTOCK_BATCH, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void reserveWithoutRestockOrderMakesNeedAndGap(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.maxRestockOrders, 0);
        AisleFixture aisle = fixture(helper);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        Set<UUID> lavaOrders = lavaOrdersSeen(helper, aisle);
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> controller.productionOrders()
                .stream().filter(order -> order.isOpen() && order.isRestock()).findFirst()
                .ifPresent(order -> helper.fail("a restock order with restocking off: " + order))));
        lavaMachine(helper, aisle, census);
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(WareworksConfig.maxRestockOrders(), 0, "automatic restocking is off");
                    keepLava(aisle, 2000L);
                    helper.assertValueEqual(aisle.controller().fluidStockRules().reserved(LAVA), 2000L,
                            "a lava reserve of 2000 mB");
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    UUID id = output(aisle).demandId();
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, id);
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(root.resultAmount(), 3000, "the need and the reserve gap: " + root);
                    helper.assertFalse(root.isRestock(), "backed by the output, no restock order");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                    order.set(root.id());
                })
                .thenWaitUntil(() -> {
                    ProductionOrder<ItemKey, RackPosition> made = order(helper, aisle, order.get());
                    helper.assertValueEqual(made.state(), ProductionOrderState.COMPLETE, "the order is complete");
                    helper.assertValueEqual(made.produced(), 3000L, "credited 3000 mB once");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 2000,
                            "the reserve stays in the bay");
                    helper.assertValueEqual(lavaOrders.size(), 1, "no further order: " + lavaOrders);
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                })
                .thenSucceed();
    }

    /**
     * Review focus 4 (R3, D3 case c): the same row with restocking on. The keeper's own restock order of 2000 mB is open
     * before the pulse, so the output orders only its need, 1000 mB. Whichever order the landed lava is credited to,
     * one delivery of 1000 follows, 2000 mB stay in the bay and no third order starts (watched on every tick).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void openRestockOrderCoversTheReserve(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        atMostOneBackedRoot(helper, aisle);
        Set<UUID> lavaOrders = lavaOrdersSeen(helper, aisle);
        helper.onEachTick(() -> {
            if (lavaOrders.size() > 2)
                helper.fail("a third lava order: " + aisle.controller().productionOrders());
        });
        lavaMachine(helper, aisle, census);
        AtomicReference<UUID> restock = new AtomicReference<>();
        AtomicReference<UUID> backed = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    keepLava(aisle, 2000L);
                    helper.assertValueEqual(aisle.controller().fluidStockRules().reserved(LAVA), 2000L,
                            "a lava reserve of 2000 mB");
                })
                .thenWaitUntil(() -> {
                    List<ProductionOrder<ItemKey, RackPosition>> open = aisle.controller().productionOrders().stream()
                            .filter(order -> order.isOpen() && order.isRestock()).toList();
                    helper.assertValueEqual(open.size(), 1, "the keeper's restock order");
                    helper.assertValueEqual(open.getFirst().made(), Made.<ItemKey>fluid(LAVA_ID), "of lava");
                    helper.assertValueEqual(open.getFirst().resultAmount(), 2000, "of 2000 mB");
                    restock.set(open.getFirst().id());
                })
                .thenExecute(() -> {
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(root.resultAmount(), 1000, "the need only: " + root);
                    helper.assertFalse(root.isRestock(), "backed by the output");
                    backed.set(root.id());
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(order(helper, aisle, restock.get()).state(), ProductionOrderState.COMPLETE,
                            "the restock order is complete");
                    helper.assertValueEqual(order(helper, aisle, backed.get()).state(), ProductionOrderState.COMPLETE,
                            "the output's order is complete");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(3 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 2000,
                            "the reserve stays in the bay");
                    helper.assertValueEqual(lavaOrders.size(), 2, "two lava orders in all: " + lavaOrders);
                })
                .thenSucceed();
    }

    /**
     * D9 (R9): two lava outputs, the one earlier in member order with the option off, the later one with it on; both
     * pulse 1000 with no lava in stock. Only the later one orders (1000 mB); its lava goes to the earlier output first,
     * so the later one orders again. In the end both released tanks hold 1000, every delivery once, and no more is made
     * than the two pulses plus one run per order started.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void twoOutputsWithMixedOptions(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.fluidOutput(WATER_OUTPUT_LEFT);
        aisle.fluidOutputAt(WATER_OUTPUT_LEFT).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        Set<UUID> lavaOrders = lavaOrdersSeen(helper, aisle);
        AtomicLong made = new AtomicLong();
        lavaMachine(helper, aisle, census, made);
        AtomicReference<RackPosition> first = new AtomicReference<>();
        AtomicReference<RackPosition> later = new AtomicReference<>();
        helper.onEachTick(() -> {
            if (first.get() == null || aisle.controllerIfPresent().isEmpty())
                return;
            if (!backedRoots(aisle, aisle.fluidOutputAt(first.get()).demandId()).isEmpty())
                helper.fail("the output with the option off has an order");
            if (backedRoots(aisle, aisle.fluidOutputAt(later.get()).demandId()).size() > 1)
                helper.fail("two open roots for the output: " + aisle.controller().productionOrders());
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 2))
                .thenExecute(() -> {
                    census.start();
                    first.set(aisle.controller().fluidOutputStations().getFirst().position());
                    later.set(first.get().equals(FIFTH_RIGHT) ? WATER_OUTPUT_LEFT : FIFTH_RIGHT);
                    helper.assertTrue(aisle.fluidOutputAt(later.get()).setMakesFluid(true), "the later one makes");
                    aisle.fluidOutputAt(first.get()).onRedstoneChanged(true);
                    aisle.fluidOutputAt(later.get()).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    List<ProductionOrder<ItemKey, RackPosition>> roots = backedRoots(aisle,
                            aisle.fluidOutputAt(later.get()).demandId());
                    helper.assertValueEqual(roots.size(), 1, "one order for the later output");
                    helper.assertValueEqual(roots.getFirst().resultAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order in all");
                })
                .thenWaitUntil(() -> {
                    for (RackPosition rack : List.of(first.get(), later.get())) {
                        FluidOutputBlockEntity output = aisle.fluidOutputAt(rack);
                        helper.assertValueEqual(output.released().millibuckets(), 1000, "served at " + rack);
                        helper.assertValueEqual(output.pendingMb(), 0, "nothing pending at " + rack);
                    }
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                })
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(delivers.all().getFirst().target(), first.get(),
                            "the earlier output took the made lava first: " + delivers.all());
                    for (RackPosition rack : List.of(first.get(), later.get()))
                        helper.assertValueEqual(deliveredTo(delivers, rack), 1000, "delivered once to " + rack);
                    helper.assertTrue(lavaOrders.size() >= 2, "the later output ordered again: " + lavaOrders);
                    helper.assertTrue(made.get() <= 2000L + 1000L * lavaOrders.size(),
                            "made " + made.get() + " for " + lavaOrders.size() + " orders");
                    helper.assertValueEqual(aisle.fluidOutputAt(later.get()).pendingMb(), 0, "nothing more pending");
                })
                .thenSucceed();
    }

    /**
     * D9 (R9): an open production order whose tank line owes 1000 mB of lava (four obsidian at the press, made from
     * lava nobody has, so a chain) beside the output with the option on and a pulse of 1000. The tank line ranks before
     * the output and takes made lava first; the output orders again when it lost its lava. Every pour and every
     * delivery once, the press order and the output are served, and no more is made than the output's pending plus
     * the line's owed lava plus one run per order started.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = CHAIN_TIMEOUT_TICKS)
    public static void productionTankLineTakesMadeFluidFirst(GameTestHelper helper) {
        AisleFixture aisle = fixture(helper);
        aisle.production(ITEM_STATION);
        FluidResultOrderGameTests.pressPattern(helper, aisle.productionAt(ITEM_STATION));
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        Map<UUID, TransportJob<ItemKey, RackPosition>> pours = new LinkedHashMap<>();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> aisle.dock().currentJob()
                .filter(job -> job.type() == JobType.POUR).ifPresent(job -> pours.put(job.id(), job))));
        atMostOneBackedRoot(helper, aisle);
        Set<UUID> lavaOrders = lavaOrdersSeen(helper, aisle);
        AtomicLong made = new AtomicLong();
        lavaMachine(helper, aisle, census, made);
        AtomicReference<UUID> press = new AtomicReference<>();
        AtomicBoolean pressed = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (press.get() == null || pressed.get() || aisle.controllerIfPresent().isEmpty()
                    || aisle.controller().productionOrders().stream().noneMatch(order -> order.id().equals(press.get())
                            && order.state() == ProductionOrderState.WAITING_FOR_RESULT)
                    || aisle.dock().currentJob().filter(job -> job.target().equals(ITEM_STATION)).isPresent())
                return;
            IFluidHandler tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    aisle.absoluteRackPos(ITEM_STATION), Direction.UP);
            if (tank == null)
                return;
            FluidStack used = tank.drain(2000, IFluidHandler.FluidAction.EXECUTE);
            helper.assertTrue(LAVA.matches(used) && used.getAmount() == 1000, "the press used 1000 mB: " + used);
            pressed.set(true);
            census.fluid(LAVA, -1000);
            aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), FluidResultOrderGameTests.OBSIDIAN.toStack(4));
            census.item(FluidResultOrderGameTests.OBSIDIAN, 4);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    RequestResult request = controller.request(aisle.absoluteRackPos(OUTPUT),
                            FluidResultOrderGameTests.OBSIDIAN, 4);
                    helper.assertTrue(request.isAccepted(), "four obsidian: " + request);
                    helper.assertValueEqual(request.producing(), 4, "all of them made");
                    ProductionOrder<ItemKey, RackPosition> root = controller.productionOrders().stream()
                            .filter(order -> !order.makesFluid()).findFirst().orElseThrow();
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, root).required(), 1000,
                            "the press's tank line owes 1000 mB");
                    press.set(root.id());
                    makeOn(helper, aisle);
                    output(aisle).onRedstoneChanged(true);
                })
                .thenExecuteAfter(2, () -> {
                    ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, output(aisle).demandId());
                    helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(root.resultAmount(), 1000, "for the pulse's 1000 mB: " + root);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(order(helper, aisle, press.get()).state(), ProductionOrderState.COMPLETE,
                            "the press order is complete");
                    helper.assertValueEqual(aisle.stationCount(OUTPUT, FluidResultOrderGameTests.OBSIDIAN), 4L,
                            "the obsidian was delivered");
                    delivered(helper, aisle, 1000);
                })
                .thenExecuteAfter(2 * ruleInterval(), () -> {
                    helper.assertValueEqual(pours.values().stream().filter(job -> job.target().equals(ITEM_STATION))
                            .mapToInt(TransportJob::plannedAmount).sum(), 1000, "poured once: " + pours.values());
                    helper.assertValueEqual(deliveredTo(delivers, FIFTH_RIGHT), 1000, "delivered once: "
                            + delivers.all());
                    helper.assertTrue(made.get() <= 2000L + 1000L * lavaOrders.size(),
                            "made " + made.get() + " for " + lavaOrders.size() + " lava orders");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                })
                .thenSucceed();
    }

    /** A FLUID lava row at the keeper: minimum and reserve {@code mb}. */
    private static void keepLava(AisleFixture aisle, long mb) {
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        keeper.editRule(0, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.LAVA_BUCKET, 0L);
        keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, mb);
        keeper.editRule(0, StockKeeperRules.FIELD_RESERVE, null, mb);
    }

    /** Every lava order the aisle had, collected on every tick. */
    private static Set<UUID> lavaOrdersSeen(GameTestHelper helper, AisleFixture aisle) {
        Set<UUID> seen = new HashSet<>();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> controller.productionOrders()
                .stream().filter(order -> order.made().equals(Made.<ItemKey>fluid(LAVA_ID)))
                .forEach(order -> seen.add(order.id()))));
        return seen;
    }

    /** Millibuckets the crane's deliveries planned for the output at {@code rack}. */
    private static int deliveredTo(FluidOutputDeliveryGameTests.Delivers delivers, RackPosition rack) {
        return delivers.all().stream().filter(job -> job.target().equals(rack))
                .mapToInt(TransportJob::plannedAmount).sum();
    }

    /** The lava warehouse with a tank crane and a lava Fluid Output at {@link FluidResultOrderGameTests#FIFTH_RIGHT}. */
    static AisleFixture fixture(GameTestHelper helper) {
        return fixture(helper, true);
    }

    /** {@link #fixture}, the crane with a tank or without one. */
    private static AisleFixture fixture(GameTestHelper helper, boolean tank) {
        AisleFixture aisle = FluidResultOrderGameTests.warehouse(helper, tank, 1000);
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

    /** The aisle's membership is processed and {@code intakes} Fluid Intakes are members. */
    private static void settled(GameTestHelper helper, AisleFixture aisle, int intakes) {
        CraneTankPlanGameTests.ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().fluidInputStations().size(), intakes, "the intakes");
    }

    /** Fits an empty Crane Fluid Tank as the output's stock tank (no fluid: the filter and the demand id stay). */
    private static void fitEmptyTank(GameTestHelper helper, AisleFixture aisle) {
        UUID before = output(aisle).demandId();
        helper.assertValueEqual(output(aisle).fitTank(WareworksItems.CRANE_FLUID_TANK.asStack(), null),
                net.minecraft.world.InteractionResult.SUCCESS, "the stock tank is fitted");
        helper.assertValueEqual(output(aisle).demandId(), before, "fitting an empty tank keeps the demand id");
    }

    /** Takes the empty stock tank out; the item leaves the census box. */
    private static void takeEmptyTank(GameTestHelper helper, AisleFixture aisle,
            FluidResultOrderGameTests.Census census) {
        FluidOutputBlockEntity output = output(aisle);
        census.item(ItemKey.of(output.fittedTankItem()), -1);
        helper.assertFalse(output.takeTank().isEmpty(), "the tank is taken out");
    }

    /** A data merge onto the standing output: its own full save with {@code demandId} and {@code pendingMb}. */
    private static void merge(GameTestHelper helper, AisleFixture aisle, UUID demandId, int pendingMb) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        FluidOutputBlockEntity output = output(aisle);
        CompoundTag tag = output.saveWithFullMetadata(registries);
        tag.putUUID(FluidOutputBlockEntity.DEMAND_TAG, demandId);
        tag.putInt(FluidOutputBlockEntity.PENDING_TAG, pendingMb);
        output.loadWithComponents(tag, registries);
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
        helper.assertTrue(refusal.isPresent(), "a refusal at " + rack + ", orders "
                + aisle.controller().productionOrders() + ", plans " + aisle.controller().fluidMakePlanCountForTest());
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
        lavaMachine(helper, aisle, census);
    }

    /** The lava machine: one magma block at the lava station becomes 1000 mB pumped into the intake, every tick. */
    private static void lavaMachine(GameTestHelper helper, AisleFixture aisle,
            FluidResultOrderGameTests.Census census) {
        lavaMachine(helper, aisle, census, new AtomicLong());
    }

    /** {@link #lavaMachine}, adding every mB it makes to {@code made}. */
    private static void lavaMachine(GameTestHelper helper, AisleFixture aisle,
            FluidResultOrderGameTests.Census census, AtomicLong made) {
        helper.onEachTick(() -> {
            if (aisle.controllerIfPresent().isEmpty() || aisle.stationCount(STATION, MAGMA) < 1L
                    || aisle.dock().currentJob().filter(job -> job.target().equals(STATION)).isPresent())
                return;
            helper.assertValueEqual(extract(aisle.handlerAt(aisle.rackPos(STATION)), MAGMA, 1), 1,
                    "the machine took the magma");
            census.item(MAGMA, -1);
            FluidResultOrderGameTests.fillIntake(helper, aisle, 1000, census);
            made.addAndGet(1000L);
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

    /**
     * One refusal test (D5): {@link #cause} and the wait for the controller to see it, then the option on and one pulse.
     * Two ticks later the output reads the refusal (also in its goggle summary), and no order backed by it opens for
     * {@link #blockedFor} rule intervals (watched on every tick). Then {@link #fix} <b>without a pulse</b>, and once the
     * controller sees the fix ({@link #fixSeen}) one order must start within two rule intervals.
     */
    private static final class Healing {
        private final GameTestHelper helper;
        private final AisleFixture aisle;
        private final RestockOutcome outcome;
        private final Optional<ItemKey> about;
        final FluidResultOrderGameTests.Census census;
        private Runnable cause = () -> {
        };
        private Runnable causeSeen = () -> {
        };
        private Runnable fix = () -> {
        };
        private Runnable fixSeen = () -> {
        };
        private Consumer<FluidStationGoggleSummary> refused = summary -> {
        };
        private int blockedIntervals = 3;

        Healing(GameTestHelper helper, AisleFixture aisle, RestockOutcome outcome, Optional<ItemKey> about) {
            this.helper = helper;
            this.aisle = aisle;
            this.outcome = outcome;
            this.about = about;
            this.census = FluidResultOrderGameTests.Census.watch(helper);
        }

        Healing cause(Runnable cause) {
            this.cause = cause;
            return this;
        }

        Healing causeSeen(Runnable causeSeen) {
            this.causeSeen = causeSeen;
            return this;
        }

        Healing fix(Runnable fix) {
            this.fix = fix;
            return this;
        }

        Healing fixSeen(Runnable fixSeen) {
            this.fixSeen = fixSeen;
            return this;
        }

        Healing refused(Consumer<FluidStationGoggleSummary> refused) {
            this.refused = refused;
            return this;
        }

        Healing blockedFor(int intervals) {
            this.blockedIntervals = intervals;
            return this;
        }

        void run() {
            AtomicBoolean blocked = new AtomicBoolean();
            helper.onEachTick(() -> {
                if (blocked.get() && !backedRoots(aisle, output(aisle).demandId()).isEmpty())
                    helper.fail("an order started while " + outcome + ": " + aisle.controller().productionOrders());
            });
            AtomicLong seenAt = new AtomicLong();
            helper.startSequence()
                    .thenWaitUntil(() -> ready(helper, aisle))
                    .thenExecute(() -> {
                        census.start();
                        cause.run();
                    })
                    .thenWaitUntil(causeSeen::run)
                    .thenExecute(() -> {
                        makeOn(helper, aisle);
                        output(aisle).onRedstoneChanged(true);
                    })
                    .thenExecuteAfter(2, () -> {
                        refusedNow();
                        blocked.set(true);
                    })
                    .thenIdle(blockedIntervals * ruleInterval())
                    .thenExecute(() -> {
                        refusedNow();
                        blocked.set(false);
                        fix.run();
                    })
                    .thenWaitUntil(fixSeen::run)
                    .thenExecute(() -> seenAt.set(helper.getLevel().getGameTime()))
                    .thenWaitUntil(() -> helper.assertFalse(backedRoots(aisle, output(aisle).demandId()).isEmpty(),
                            "an order started after the fix"))
                    .thenExecute(() -> {
                        long waited = helper.getLevel().getGameTime() - seenAt.get();
                        helper.assertTrue(waited <= 2L * ruleInterval(), "within two rule intervals: " + waited);
                        UUID id = output(aisle).demandId();
                        ProductionOrder<ItemKey, RackPosition> root = onlyRoot(helper, aisle, id);
                        helper.assertValueEqual(root.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                        helper.assertTrue(aisle.controller().fluidMakeRefusalFor(id).isEmpty(), "the refusal is gone");
                        output(aisle).onGoggleObserved();
                        helper.assertTrue(output(aisle).fluidSummary().makeRefused().isEmpty(),
                                "and gone from the goggles");
                    })
                    .thenSucceed();
        }

        /** The output reads the refusal, in the controller and in its goggle summary, and nothing is being made. */
        private void refusedNow() {
            refusal(helper, aisle, FIFTH_RIGHT, outcome, about);
            FluidOutputBlockEntity output = output(aisle);
            output.onGoggleObserved();
            FluidStationGoggleSummary summary = output.fluidSummary();
            helper.assertValueEqual(summary.makeRefused(), Optional.of(outcome), "the goggles' refusal");
            helper.assertValueEqual(summary.makeAbout(), about, "what the goggles name");
            helper.assertValueEqual(summary.makingMb(), 0L, "nothing being made");
            helper.assertTrue(backedRoots(aisle, output.demandId()).isEmpty(), "no order");
            refused.accept(summary);
        }
    }
}
