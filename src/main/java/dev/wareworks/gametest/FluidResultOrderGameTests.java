package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.ProductionMenu;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.ProductionScreenState;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.StoppedProduct;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.core.terminal.BucketFormat;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * GameTests of <b>fluid orders in the controller</b> (issue #82, ADR-096, Task 6): a pattern that makes a fluid is
 * ordered with {@code makeFluid}, its ingredients are supplied like any order's, and the order is completed only by fluid
 * a crane collected out of a Fluid Intake and landed in a bay, in millibuckets and once. A reclaim never credits, a
 * filled bucket and the fluid never credit each other, the order waits without timing out while its fluid is held back,
 * it survives a save mid carry, and a lost batch stops only that fluid. The test plays the machine: it takes the magma
 * out of the station's buffer and fills lava into the intake. The chain tests (Task 9) put a press at the item station
 * (250 mB of lava make one obsidian) whose lava is made first by the lava station.
 * <p>
 * Layout ({@code aisle_16x10x7}, aisle along +X at z = 3, six rails): right plane the lava station at 0 (one magma block
 * makes lava), an input at 1, an output at 2, an item station at 3, the intake at 4 and a terminal or a fluid output at
 * 5; left plane a magma chest at 1, an iron chest at 2, the lava bay (copper) at 3, an empty chest at 4 and a stock
 * keeper at 5.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidResultOrderGameTests {
    /** The tests that shorten the order timeout share one batch with one value ({@link ConfigOverrides}). */
    static final String TIMEOUT_BATCH = "wareworksfluidresulttimeouts";
    private static final int SHORT_ORDER_TIMEOUT = 200;

    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final int TIMEOUT_TICKS = 2400;

    private static final RackPosition STATION = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition INPUT = new RackPosition(1, 0, Side.RIGHT);
    private static final RackPosition OUTPUT = new RackPosition(2, 0, Side.RIGHT);
    private static final RackPosition ITEM_STATION = new RackPosition(3, 0, Side.RIGHT);
    private static final RackPosition INTAKE = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition FIFTH_RIGHT = new RackPosition(5, 0, Side.RIGHT);
    private static final RackPosition MAGMA_CHEST = new RackPosition(1, 0, Side.LEFT);
    private static final RackPosition IRON_CHEST = new RackPosition(2, 0, Side.LEFT);
    private static final RackPosition LAVA_BAY = new RackPosition(3, 0, Side.LEFT);
    private static final RackPosition SPARE_CHEST = new RackPosition(4, 0, Side.LEFT);
    private static final RackPosition KEEPER = new RackPosition(5, 0, Side.LEFT);

    private static final ItemKey MAGMA = ItemKey.of(Items.MAGMA_BLOCK);
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey COBBLE = ItemKey.of(Items.COBBLESTONE);
    private static final ItemKey LAVA_BUCKET = ItemKey.of(Items.LAVA_BUCKET);
    private static final ItemKey OBSIDIAN = ItemKey.of(Items.OBSIDIAN);
    private static final ItemKey EMPTY_BUCKET = ItemKey.of(Items.BUCKET);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final String LAVA_ID = "minecraft:lava";

    private FluidResultOrderGameTests() {
    }

    @AfterBatch(batch = TIMEOUT_BATCH)
    public static void restoreTimeoutConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    // --- completion ---------------------------------------------------------------------------------------------------

    /**
     * The whole loop: 1000 mB of lava ordered, the crane supplies the magma, the machine (the test) takes it and fills
     * 1000 mB into the intake, the collect lands and completes the order. Census: one magma gone, 1000 mB of lava made.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidOrderCompletesFromTheIntake(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "1000 mB of lava are made");
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrder(helper, aisle);
                    helper.assertValueEqual(order.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertValueEqual(order.resultAmount(), 1000, "of 1000 mB");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> {
                    helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 1000L, "produced 1000 mB");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), 1000, "the bay holds the lava");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "nothing stopped");
                })
                .thenSucceed();
    }

    /**
     * The bay has 3000 mB of room and a Fluid Intake already holds 1000 mB of lava no collect is planned for: an order
     * for 3000 mB is made 2000, and a second order then finds no room at all, because the first still owes its lava.
     * Without that, the second order's lava would wait at the intake for a bay that is full, for ever.
     * <p>
     * <b>Teeth:</b> drop {@code outstandingFluid} from {@code ControllerFluidSupply#roomMb}: the second order is planned
     * for 1000 mB. Drop {@code uncollectedAtIntakes}: the first is planned for 3000.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void madeFluidRoomCountsWhatIsAlreadyComing(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        AtomicLong stocked = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    FluidBayBlockEntity bay = bay(helper, aisle);
                    int lava = (int) (bay.capacity() - 3000L);
                    helper.assertValueEqual(bay.fill(new FluidStack(Fluids.LAVA, lava), false), lava,
                            "the bay keeps 3000 mB of room");
                    stocked.set(lava);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidStockIndex().count(LAVA),
                        stocked.get(), "the lava is indexed"))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB wait in the intake");
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 3000, StockAccess.PLAYER), 2000L,
                            "the intake's lava takes 1000 mB of the room");
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 0L,
                            "the first order owes the rest of the room");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "one order");
                })
                .thenSucceed();
    }

    /**
     * Two landings of 500 mB, each within the shortened timeout of the one before but together longer than it: each
     * partial landing gives the order a fresh deadline, so it completes and never times out.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void partialLandingsRefreshTheDeadline(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        AtomicLong engaged = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> engaged.set(helper.getTick()))
                .thenExecuteAfter(90, () -> fillIntake(helper, aisle, 500, census))
                .thenWaitUntil(() -> helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 500L,
                        "the first half landed"))
                .thenExecuteAfter(90, () -> fillIntake(helper, aisle, 500, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> {
                    helper.assertTrue(helper.getTick() - engaged.get() > SHORT_ORDER_TIMEOUT,
                            "longer than one timeout in all: " + (helper.getTick() - engaged.get()));
                    helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 1000L, "1000 mB in two landings");
                })
                .thenSucceed();
    }

    /**
     * Review focus 1: an item pattern "3 iron -> lava bucket" and the lava pattern in one aisle. The lava collected out
     * of the intake lands while the bucket order is still open and engaged, and completes only the fluid order; the
     * bucket that comes back through the input afterwards completes only the item order; neither stops anything.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void bucketItemOrderAndLavaFluidOrderStayApart(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        bucketPattern(helper, aisle.productionAt(ITEM_STATION));
        Census census = Census.watch(helper);
        AtomicReference<UUID> itemOrder = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    RequestResult request = aisle.controller().request(aisle.absoluteRackPos(OUTPUT), LAVA_BUCKET, 1);
                    helper.assertTrue(request.isAccepted(), "the bucket is ordered: " + request);
                    helper.assertValueEqual(request.producing(), 1, "and made");
                    itemOrder.set(aisle.controller().productionOrders().stream()
                            .filter(order -> order.makes(Made.item(LAVA_BUCKET))).findFirst().orElseThrow().id());
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "and 1000 mB of lava");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(ITEM_STATION, IRON), 3L, "the iron arrived");
                    int taken = extract(aisle.handlerAt(aisle.rackPos(ITEM_STATION)), IRON, 3);
                    helper.assertValueEqual(taken, 3, "the machine took the iron");
                    census.item(IRON, -3);
                })
                .thenWaitUntil(() -> {
                    state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT);
                    helper.assertValueEqual(order(helper, aisle, itemOrder.get()).state(),
                            ProductionOrderState.WAITING_FOR_RESULT, "the bucket order waits too");
                })
                // The lava lands first, while the bucket order is still open and engaged: neither its arrival nor
                // its stock level may take the 1000 mB of lava in a bay for a lava bucket.
                .thenExecute(() -> fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> {
                    helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 1000L, "the lava completes it");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), 1000, "the lava is in the bay");
                    bucketOrderUntouched(helper, aisle, itemOrder.get());
                })
                .thenExecuteAfter(60, () -> bucketOrderUntouched(helper, aisle, itemOrder.get()))
                .thenExecute(() -> {
                    // The machine returns one lava bucket through the input.
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), new ItemStack(Items.LAVA_BUCKET));
                    census.item(LAVA_BUCKET, 1);
                    census.fluid(LAVA, 1000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, itemOrder.get()).state(),
                        ProductionOrderState.COMPLETE, "the bucket completes the bucket order"))
                .thenExecute(() -> {
                    helper.assertValueEqual(order(helper, aisle, itemOrder.get()).produced(), 1L, "with one bucket");
                    helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 1000L,
                            "and adds nothing to the lava order");
                    helper.assertTrue(aisle.controller().stockRulePause(LAVA_BUCKET).isEmpty(), "no bucket stop");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "no lava stop");
                })
                .thenSucceed();
    }

    /** The lava bucket's item order still waits for its result, with nothing produced. */
    private static void bucketOrderUntouched(GameTestHelper helper, AisleFixture aisle, UUID id) {
        ProductionOrder<ItemKey, RackPosition> order = order(helper, aisle, id);
        helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_RESULT,
                "the bucket order still waits after the lava landed");
        helper.assertValueEqual(order.produced(), 0L, "the lava added nothing to the bucket order");
    }

    /**
     * Review focus 2: a Fluid Output gives 1000 mB of lava back by a reclaim while a lava order waits. The reclaim lands
     * in the lava bay and credits nothing; the next collect out of the intake completes the order.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void reclaimIntoTheBayCreditsNoOrder(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.fluidOutput(FIFTH_RIGHT);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = aisle.fluidOutputAt(FIFTH_RIGHT);
                    output.released().set(Optional.of(LAVA), 1000);
                    census.fluid(LAVA, 1000);
                    output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
                    helper.assertTrue(output.needsReclaim(), "the lava must go back");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), 1000, "the reclaim landed");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 0L, "a reclaim credits nothing");
                    state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT);
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> helper.assertValueEqual(bay(helper, aisle).millibuckets(), 2000, "both landed"))
                .thenSucceed();
    }

    /**
     * Review focus 3: two lava orders, 500 mB waiting for its result and 1000 mB still delivered at a second station.
     * One landing of 1000 gives 500 to each, the second landing completes the larger one with 500 and leaves 500 as
     * stock: 1500 credited in all, 2000 in the bay.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void twoOrdersShareOneCollectOnce(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 500);
        aisle.production(ITEM_STATION);
        Census census = Census.watch(helper);
        UUID small = UUID.randomUUID();
        UUID large = UUID.randomUUID();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    // The larger order's magma is still in its station, so it stays DELIVERED.
                    helper.assertTrue(aisle.productionAt(ITEM_STATION).insert(MAGMA.toStack(2), false).isEmpty(),
                            "the magma lies in the second station");
                    census.start();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.addProductionOrderForTest(handOrder(small, STATION, 500, 1,
                            ProductionOrderState.WAITING_FOR_RESULT)), "the 500 mB order");
                    helper.assertTrue(controller.addProductionOrderForTest(handOrder(large, ITEM_STATION, 1000, 2,
                            ProductionOrderState.DELIVERED)), "the 1000 mB order");
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(bay(helper, aisle).millibuckets(), 1000, "one landing"))
                .thenExecute(() -> {
                    helper.assertValueEqual(order(helper, aisle, small).produced(), 500L, "the waiting order first");
                    helper.assertValueEqual(order(helper, aisle, small).state(), ProductionOrderState.COMPLETE,
                            "and it is complete");
                    helper.assertValueEqual(order(helper, aisle, large).produced(), 500L, "the rest to the other");
                    helper.assertValueEqual(order(helper, aisle, large).state(), ProductionOrderState.DELIVERED,
                            "which is still open");
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(bay(helper, aisle).millibuckets(), 2000, "two landings"))
                .thenExecute(() -> {
                    helper.assertValueEqual(order(helper, aisle, large).produced(), 1000L, "only what was left");
                    helper.assertValueEqual(order(helper, aisle, large).state(), ProductionOrderState.COMPLETE,
                            "complete");
                    helper.assertValueEqual(order(helper, aisle, small).produced() + order(helper, aisle, large)
                            .produced(), 1500L, "1500 mB credited once, the other 500 are stock");
                })
                .thenSucceed();
    }

    // --- persistence --------------------------------------------------------------------------------------------------

    /**
     * Review focus 4: the crane carries a picked collect of 750 mB when dock and controller are saved and replaced. The
     * order reads back with nothing produced, the same job lands once and credits 750, and a second save does not
     * credit it again.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidResultCreditedOnceAfterSaveMidCarry(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        AtomicReference<UUID> orderId = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                    orderId.set(fluidOrder(helper, aisle).id());
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> fillIntake(helper, aisle, 750, census))
                .thenWaitUntil(() -> carrying(helper, aisle, 750))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    level.setBlockEntity(loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class));
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && aisle.controller() != controller, "both replaced");
                    helper.assertValueEqual(aisle.dock().currentJob().map(TransportJob::id), Optional.of(job.id()),
                            "the same job id");
                    ProductionOrder<ItemKey, RackPosition> read = order(helper, aisle, orderId.get());
                    helper.assertValueEqual(read.resultFluid(), Optional.of(LAVA_ID), "the order's fluid reads back");
                    helper.assertValueEqual(read.produced(), 0L, "nothing produced yet");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(bay(helper, aisle).millibuckets(), 750, "it landed"))
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, orderId.get()).produced(), 750L,
                        "750 mB credited"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    CompoundTag tag = controller.saveWithFullMetadata(helper.getLevel().registryAccess());
                    helper.getLevel().setBlockEntity(loadCopy(helper, controller, tag,
                            WarehouseControllerBlockEntity.class));
                })
                .thenExecuteAfter(40, () -> {
                    ProductionOrder<ItemKey, RackPosition> read = order(helper, aisle, orderId.get());
                    helper.assertValueEqual(read.produced(), 750L, "still 750 after a second save");
                    helper.assertTrue(read.isOpen(), "and still open for the rest");
                })
                .thenSucceed();
    }

    /** A saved fluid order has {@code ResultFluid} and no {@code Result}, and loads back as a fluid order. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidOrderReadsBackWithoutAResultTag(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L, "ordered");
                    CompoundTag tag = controller.saveWithFullMetadata(helper.getLevel().registryAccess());
                    ListTag orders = tag.getList("ProductionOrders", Tag.TAG_COMPOUND);
                    helper.assertValueEqual(orders.size(), 1, "one order saved");
                    CompoundTag entry = orders.getCompound(0);
                    helper.assertValueEqual(entry.getString("ResultFluid"), LAVA_ID, "its fluid");
                    helper.assertFalse(entry.contains("Result"), "and no Result tag");
                    helper.assertValueEqual(entry.getInt("ResultAmount"), 1000, "in millibuckets");
                    WarehouseControllerBlockEntity copy = loadCopy(helper, controller, tag,
                            WarehouseControllerBlockEntity.class);
                    List<ProductionOrder<ItemKey, RackPosition>> read = copy.productionOrders();
                    helper.assertValueEqual(read.size(), 1, "it reads back");
                    helper.assertValueEqual(read.getFirst().made(), Made.<ItemKey>fluid(LAVA_ID), "as a lava order");
                    helper.assertValueEqual(read.getFirst().resultAmount(), 1000, "of 1000 mB");
                    helper.assertTrue(read.getFirst().itemResult().isEmpty(), "with no item result");
                })
                .thenSucceed();
    }

    // --- planned waits ------------------------------------------------------------------------------------------------

    /**
     * The lava bay fills up after the order started: the made lava waits at the intake ({@code WAREHOUSE_FULL}) well
     * past the shortened timeout, and the order neither times out nor gets anything; with room again it completes.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidOrderWaitsWhileTheBayIsFull(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered while the bay has room");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    FluidBayBlockEntity bay = bay(helper, aisle);
                    int room = (int) bay.capacity();
                    helper.assertValueEqual(bay.fill(new FluidStack(Fluids.LAVA, room), false), room, "bay filled");
                    census.fluid(LAVA, room);
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.WAREHOUSE_FULL), "the intake waits for a bay"))
                .thenExecuteAfter(2 * SHORT_ORDER_TIMEOUT, () -> {
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrder(helper, aisle);
                    helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_RESULT,
                            "the order waits, it does not time out");
                    helper.assertValueEqual(order.produced(), 0L, "nothing produced");
                    FluidStack drained = bay(helper, aisle).drain(1000, false);
                    helper.assertValueEqual(drained.getAmount(), 1000, "room for the lava");
                    census.fluid(LAVA, -1000);
                })
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenSucceed();
    }

    /**
     * The crane's tank is taken out after the order started: the made lava waits at the intake ({@code NO_TANK_CRANE})
     * well past the shortened timeout and the order stays open; the tank fitted again completes it.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidOrderWaitsWithoutATankCrane(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> {
                    state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT);
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                })
                .thenExecute(() -> {
                    census.item(ItemKey.of(aisle.dock().fluidTankItem()), -1);
                    aisle.dock().setFluidTankItem(ItemStack.EMPTY);
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.NO_TANK_CRANE), "the intake waits for a tank crane"))
                .thenExecuteAfter(2 * SHORT_ORDER_TIMEOUT, () -> {
                    ProductionOrder<ItemKey, RackPosition> order = fluidOrder(helper, aisle);
                    helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_RESULT, "still open");
                    helper.assertValueEqual(order.produced(), 0L, "nothing produced");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
                })
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenSucceed();
    }

    // --- the paths an open fluid order must not break -----------------------------------------------------------------

    /**
     * While a lava order waits for its result: an item order for a lava bucket at another station is cancelled after its
     * iron reached the machine (the bucket's safety stop cancels its orders by item), items and a lava bucket come in
     * through the input, a stock keeper has rows on iron and the lava bucket, the terminal's rows and the station's
     * screen are built and the producible amounts read. Nothing throws, and the lava order is untouched.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void openFluidOrderSurvivesHotPaths(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        bucketPattern(helper, aisle.productionAt(ITEM_STATION));
        aisle.terminal(FIFTH_RIGHT);
        aisle.stockKeeper(KEEPER);
        AtomicReference<UUID> itemOrder = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000,
                        StockAccess.PLAYER), 1000L, "ordered"))
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, null))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    RequestResult request = aisle.controller().request(aisle.absoluteRackPos(OUTPUT), LAVA_BUCKET, 1);
                    helper.assertTrue(request.isAccepted(), "a lava bucket is ordered: " + request);
                    itemOrder.set(aisle.controller().productionOrders().stream()
                            .filter(order -> order.makes(Made.item(LAVA_BUCKET))).findFirst().orElseThrow().id());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(ITEM_STATION, IRON), 3L,
                        "its iron is at the machine"))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.controller().cancelProductionOrder(itemOrder.get()).isPresent(),
                            "the bucket order is cancelled");
                    helper.assertTrue(aisle.controller().stockRulePause(LAVA_BUCKET).isPresent(),
                            "its lost iron stops the bucket");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(),
                            "and not the lava");
                    unchanged(helper, aisle);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), COBBLE.toStack(8));
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, IRON, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 4L);
                    keeper.editRule(1, StockKeeperRules.FIELD_ITEM, LAVA_BUCKET, 0L);
                    keeper.editRule(1, StockKeeperRules.FIELD_MAXIMUM, null, 4L);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(INPUT, COBBLE),
                        0L, "the cobblestone is stored"))
                .thenExecute(() -> aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)),
                        new ItemStack(Items.LAVA_BUCKET)))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(INPUT, LAVA_BUCKET), 0L,
                            "the lava bucket is taken in");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                })
                .thenExecuteAfter(60, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    WarehouseTerminalBlockEntity terminal = aisle.terminalAt(FIFTH_RIGHT);
                    terminal.stockSnapshot();
                    helper.assertTrue(terminal.productionOrderViews().stream()
                            .anyMatch(view -> view.resultFluid().equals(Optional.of(LAVA_ID))),
                            "the terminal lists the lava order");
                    controller.terminalFluidRows();
                    controller.producibleAmounts();
                    Player player = playerAt(helper, aisle.rackPos(STATION));
                    ProductionMenu menu = ProductionMenu.create(player.containerMenu.containerId + 1,
                            player.getInventory(), aisle.productionAt(STATION));
                    menu.screenState();
                    unchanged(helper, aisle);
                })
                .thenSucceed();
    }

    /** P11: the station's fluid result is cleared while the lava order waits; the order runs on and completes. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void editedFluidResultLeavesTheOpenOrderRunning(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> helper.assertValueEqual(aisle.productionAt(STATION).editFluidResult(0,
                        Optional.empty()), WarehouseProductionBlockEntity.EditOutcome.CHANGED, "result cleared"))
                .thenExecuteAfter(40, () -> {
                    state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT);
                    fillIntake(helper, aisle, 1000, census);
                })
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenSucceed();
    }

    /**
     * A lava order cancelled after its magma reached the machine stops lava, not the lava bucket; a new lava order is
     * refused; the stop survives a save and load, and the station's resume gesture lifts it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void lostFluidBatchStopsOnlyThatFluid(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000,
                        StockAccess.PLAYER), 1000L, "ordered"))
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, null))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.cancelProductionOrder(fluidOrder(helper, aisle).id()).isPresent(),
                            "cancelled");
                    StockRulePause pause = controller.fluidProductionPause(LAVA_ID).orElse(null);
                    helper.assertTrue(pause != null, "the lava is stopped");
                    helper.assertValueEqual(pause.cause(), StockRulePause.Cause.ORDER_CANCELLED, "by a cancel");
                    helper.assertValueEqual(pause.unrecovered(), 1L, "the magma is lost");
                    helper.assertTrue(controller.stockRulePause(LAVA_BUCKET).isEmpty(), "the bucket is not stopped");
                    helper.assertValueEqual(controller.makeFluid(LAVA, 1000, StockAccess.PLAYER), 0L,
                            "a new lava order is refused");
                    List<StoppedProduct> stopped = aisle.productionAt(STATION).stoppedProducts();
                    helper.assertValueEqual(stopped.size(), 1, "the station reports one stop");
                    helper.assertTrue(stopped.getFirst().fluid(), "a fluid stop");
                    helper.assertValueEqual(stopped.getFirst().key(), LAVA_BUCKET, "named by the lava's bucket");
                    CompoundTag tag = controller.saveWithFullMetadata(helper.getLevel().registryAccess());
                    helper.assertTrue(tag.contains("FluidPauses"), "the stop is saved");
                    helper.getLevel().setBlockEntity(loadCopy(helper, controller, tag,
                            WarehouseControllerBlockEntity.class));
                })
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isPresent(),
                            "the stop survived the load");
                    List<StoppedProduct> resumed = aisle.productionAt(STATION).resumeStoppedProducts();
                    helper.assertValueEqual(resumed.size(), 1, "the station resumes it");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "lifted");
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "lava is made again");
                })
                .thenSucceed();
    }

    /** The station's screen state shows the lava order with its fluid and its amount in millibuckets. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stationScreenShowsAFluidOrder(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                    Player player = playerAt(helper, aisle.rackPos(STATION));
                    ProductionMenu menu = ProductionMenu.create(player.containerMenu.containerId + 1,
                            player.getInventory(), aisle.productionAt(STATION));
                    ProductionScreenState state = menu.screenState();
                    helper.assertValueEqual(state.orders().size(), 1, "one order line");
                    ProductionScreenState.OrderView view = state.orders().getFirst();
                    helper.assertValueEqual(view.resultFluid(), Optional.of(LAVA_ID), "it makes lava");
                    helper.assertValueEqual(view.amount(), 1000, "1000 mB");
                })
                .thenSucceed();
    }

    // --- collect priority and goggles (Task 7) ------------------------------------------------------------------------

    /**
     * The input is kept full, so the crane always has a store to do; the intake holds 1000 mB of the lava an engaged
     * order waits for. The collect is not left for an idle crane: it starts within 200 ticks of the intake filling, while
     * items still wait in the input, and the order completes.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void awaitedFluidIsCollectedBetweenItemJobs(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        AtomicBoolean feeding = new AtomicBoolean();
        feedInput(helper, aisle, feeding);
        AtomicLong filledAt = new AtomicLong(-1L);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000,
                        StockAccess.PLAYER), 1000L, "ordered"))
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, null))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> feeding.set(true))
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob()
                        .filter(job -> job.type() == JobType.STORE).isPresent(), "the crane stores items"))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB into the intake");
                    filledAt.set(helper.getTick());
                })
                .thenWaitUntil(() -> {
                    long waited = helper.getTick() - filledAt.get();
                    if (waited > 200L)
                        helper.fail("the awaited lava was not collected within 200 ticks while items were stored");
                    helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_COLLECT)
                            .isPresent(), "the crane collects the lava");
                    helper.assertTrue(inputCount(aisle) > 0L, "while items still wait in the input");
                })
                .thenExecute(() -> feeding.set(false))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenSucceed();
    }

    /**
     * The same scene without an order: lava in the intake is collected only by a crane the planner left idle (ADR-094).
     * While the input is kept full for 400 ticks the crane never collects; once the input runs dry the lava is collected.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void unawaitedIntakeStaysIdleOnly(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        AtomicBoolean feeding = new AtomicBoolean();
        feedInput(helper, aisle, feeding);
        AtomicBoolean watching = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (watching.get() && aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_COLLECT)
                    .isPresent())
                helper.fail("an intake no order waits for was collected while items were queued");
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> feeding.set(true))
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob()
                        .filter(job -> job.type() == JobType.STORE).isPresent(), "the crane stores items"))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 1000, false), 1000,
                            "1000 mB into the intake");
                    watching.set(true);
                    FluidIntakeBlockEntity intake = aisle.fluidIntakeAt(INTAKE);
                    intake.onGoggleObserved();
                    helper.assertTrue(!intake.fluidSummary().awaited(), "no order waits for this lava");
                })
                .thenExecuteAfter(400, () -> {
                    watching.set(false);
                    feeding.set(false);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(bay(helper, aisle).millibuckets(), 1000,
                        "the idle crane collected the lava"))
                .thenSucceed();
    }

    /**
     * The station's goggles: while the order waits and no intake holds lava, a progress row of 0 mB and the two hint
     * rows; with lava in the intake the hint goes and the intake says an order waits for it; after a landing of 250 mB
     * the progress row names 250 mB of 1000.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stationGogglesShowFluidProgressAndHint(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        String progress = WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_PROGRESS);
        String hint = WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_RESULT_HINT);
        String route = WareworksLang.key(WareworksLang.GOGGLES_PRODUCTION_FLUID_RESULT_ROUTE);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().makeFluid(LAVA, 1000, StockAccess.PLAYER), 1000L,
                            "ordered");
                    helper.assertValueEqual(stationGoggleKeys(aisle), List.of(progress), "only progress at first");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, null))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    helper.assertValueEqual(stationGoggleKeys(aisle), List.of(progress, hint, route),
                            "progress and the hint while no intake holds lava");
                    helper.assertValueEqual(stationGoggleArgs(helper, aisle, 0), List.of(LAVA.hoverName().getString(),
                            BucketFormat.bucketsOrMillibuckets(0L), BucketFormat.bucketsOrMillibuckets(1000L)),
                            "0 mB of 1 bucket of lava");
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, 250, false), 250,
                            "250 mB into the intake");
                    helper.assertValueEqual(stationGoggleKeys(aisle), List.of(progress),
                            "the hint goes once an intake holds lava");
                    FluidIntakeBlockEntity intake = aisle.fluidIntakeAt(INTAKE);
                    intake.onGoggleObserved();
                    helper.assertTrue(intake.fluidSummary().awaited(), "the intake says an order waits for it");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(fluidOrder(helper, aisle).produced(), 250L,
                        "the landing credited 250 mB"))
                .thenExecute(() -> {
                    helper.assertValueEqual(stationGoggleKeys(aisle), List.of(progress), "no hint after a landing");
                    helper.assertValueEqual(stationGoggleArgs(helper, aisle, 0), List.of(LAVA.hoverName().getString(),
                            BucketFormat.bucketsOrMillibuckets(250L), BucketFormat.bucketsOrMillibuckets(1000L)),
                            "250 mB of 1 bucket");
                })
                .thenSucceed();
    }

    // --- chains: a fluid cell the bays cannot pay is made first (Task 9) -----------------------------------------------

    /**
     * P9: the route of a new lava line to the press. With a tank crane, the lava pattern and an empty copper bay that
     * takes lava it is TANK although no lava is in stock; without a tank crane, with the only bay holding water, or
     * without the lava pattern (today's rule, nothing in stock) it is BUCKET.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void madeFluidLineGoesByTank(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        pressPattern(helper, aisle.productionAt(ITEM_STATION));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.TANK, "a tank crane and a bay for the made lava"))
                .thenExecute(() -> aisle.dock().setFluidTankItem(ItemStack.EMPTY))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.BUCKET, "no tank crane"))
                .thenExecute(() -> aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack()))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.TANK, "the tank fitted again"))
                .thenExecute(() -> CraneTankPlanGameTests.fill(helper, bay(helper, aisle), Fluids.WATER, 1000))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.BUCKET, "the only bay holds water"))
                .thenExecute(() -> helper.assertValueEqual(bay(helper, aisle).drain(1000, false).getAmount(), 1000,
                        "the water drained again"))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.TANK, "the bay is empty again"))
                .thenExecute(() -> helper.assertValueEqual(aisle.productionAt(STATION).editFluidResult(0,
                        Optional.empty()), WarehouseProductionBlockEntity.EditOutcome.CHANGED, "no lava pattern"))
                .thenWaitUntil(() -> route(helper, aisle, FluidRoute.BUCKET, "no pattern makes lava"))
                .thenSucceed();
    }

    /**
     * Review focus P9 and D6 on the TANK route: four obsidian at "250 mB of lava -> 1 obsidian", no lava and no empty
     * bucket in stock. The request is one chain of two orders: the lava order (1000 mB, one magma) and the press order,
     * whose lava line goes by tank. The press gets nothing until the lava order is complete from the intake; then the
     * crane pours 1000 mB into the press, the machine (the test) uses it and returns four obsidian through the input,
     * and both complete with the census exact.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void chocolateBarChainMakesChocolateFirst(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        pressPattern(helper, aisle.productionAt(ITEM_STATION));
        Census census = Census.watch(helper);
        AtomicReference<UUID> press = new AtomicReference<>();
        pressWaitsForItsLava(helper, aisle);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    RequestResult request = aisle.controller().request(aisle.absoluteRackPos(OUTPUT), OBSIDIAN, 4);
                    helper.assertTrue(request.isAccepted(), "four obsidian: " + request);
                    helper.assertValueEqual(request.producing(), 4, "all of them made");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 2, "a chain of two");
                    ProductionOrder<ItemKey, RackPosition> lava = fluidOrder(helper, aisle);
                    helper.assertValueEqual(lava.resultAmount(), 1000, "1000 mB of lava are made first");
                    ProductionOrder<ItemKey, RackPosition> root = pressOrder(helper, aisle);
                    press.set(root.id());
                    SupplyLine<ItemKey> line = CraneTankPlanGameTests.fluidLine(helper, root);
                    helper.assertValueEqual(line.route(), FluidRoute.TANK, "the press's lava goes by tank");
                    helper.assertValueEqual(line.required(), 1000, "1000 mB");
                    // The route is saved with the line.
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    WarehouseControllerBlockEntity copy = loadCopy(helper, controller,
                            controller.saveWithFullMetadata(helper.getLevel().registryAccess()),
                            WarehouseControllerBlockEntity.class);
                    ProductionOrder<ItemKey, RackPosition> saved = copy.productionOrders().stream()
                            .filter(order -> order.id().equals(root.id())).findFirst().orElseThrow();
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, saved).route(), FluidRoute.TANK,
                            "and read back as a tank line");
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 1, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> fillIntake(helper, aisle, 1000, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, order(helper, aisle, press.get()))
                            .delivered(), 1000, "the crane poured the made lava into the press");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "and is done");
                })
                .thenExecute(() -> {
                    IFluidHandler top = pressTank(helper, aisle);
                    FluidStack used = top.drain(2000, IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(LAVA.matches(used) && used.getAmount() == 1000, "the press used 1000 mB: "
                            + used);
                    census.fluid(LAVA, -1000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, press.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the press waits for its obsidian"))
                .thenExecute(() -> {
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), OBSIDIAN.toStack(4));
                    census.item(OBSIDIAN, 4);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(order(helper, aisle, press.get()).state(), ProductionOrderState.COMPLETE,
                            "the press order is complete");
                    helper.assertValueEqual(aisle.stationCount(OUTPUT, OBSIDIAN), 4L, "the obsidian was delivered");
                })
                .thenSucceed();
    }

    /**
     * The BUCKET route of a chain: the press's line is created while no crane has a tank, so it is a bucket line of
     * two buckets (eight obsidian, 2000 mB); the tank is fitted again once both orders exist, so the made lava can be
     * collected. The line stays BUCKET, the two buckets are filled only after the lava landed, the machine returns the
     * empty buckets and eight obsidian through the input, and both orders complete with the census exact.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void bucketRouteChainFillsMadeFluid(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        pressPattern(helper, aisle.productionAt(ITEM_STATION));
        aisle.insertAll(aisle.handlerAt(aisle.inventoryPos(SPARE_CHEST)), new ItemStack(Items.BUCKET, 4));
        Census census = Census.watch(helper).fills(EMPTY_BUCKET, LAVA_BUCKET);
        AtomicReference<UUID> press = new AtomicReference<>();
        pressWaitsForItsLava(helper, aisle);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().countOf(EMPTY_BUCKET), 4L,
                        "the empty buckets are indexed"))
                .thenExecute(() -> {
                    aisle.dock().setFluidTankItem(ItemStack.EMPTY);
                    RequestResult request = aisle.controller().request(aisle.absoluteRackPos(OUTPUT), OBSIDIAN, 8);
                    helper.assertTrue(request.isAccepted(), "eight obsidian: " + request);
                    helper.assertValueEqual(request.producing(), 8, "all of them made");
                    helper.assertValueEqual(fluidOrder(helper, aisle).resultAmount(), 2000, "2000 mB of lava first");
                    ProductionOrder<ItemKey, RackPosition> root = pressOrder(helper, aisle);
                    press.set(root.id());
                    SupplyLine<ItemKey> line = CraneTankPlanGameTests.fluidLine(helper, root);
                    helper.assertValueEqual(line.route(), FluidRoute.BUCKET, "no tank crane: a bucket line");
                    helper.assertValueEqual(line.required(), 2, "of two buckets");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    census.start();
                })
                .thenWaitUntil(() -> takeMagma(helper, aisle, STATION, 2, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> fillIntake(helper, aisle, 2000, census))
                .thenWaitUntil(() -> state(helper, aisle, ProductionOrderState.COMPLETE))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(ITEM_STATION, LAVA_BUCKET), 2L,
                            "two buckets filled with the made lava reached the press");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "and the crane is done");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, order(helper, aisle,
                            press.get())).route(), FluidRoute.BUCKET, "the line stayed a bucket line");
                    helper.assertValueEqual(extract(aisle.handlerAt(aisle.rackPos(ITEM_STATION)), LAVA_BUCKET, 2), 2,
                            "the machine took both buckets");
                    census.item(LAVA_BUCKET, -2);
                    census.fluid(LAVA, -2000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(order(helper, aisle, press.get()).state(),
                        ProductionOrderState.WAITING_FOR_RESULT, "the press waits for its obsidian"))
                .thenExecute(() -> {
                    IItemHandler input = aisle.handlerAt(aisle.rackPos(INPUT));
                    aisle.insertAll(input, new ItemStack(Items.BUCKET, 2));
                    aisle.insertAll(input, OBSIDIAN.toStack(8));
                    census.item(EMPTY_BUCKET, 2);
                    census.item(OBSIDIAN, 8);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(order(helper, aisle, press.get()).state(), ProductionOrderState.COMPLETE,
                            "the press order is complete");
                    helper.assertValueEqual(aisle.stationCount(OUTPUT, OBSIDIAN), 8L, "the obsidian was delivered");
                })
                .thenSucceed();
    }

    /**
     * Review fix: a chain parent blocked by its fluid step still owes its bucket line. Two empty buckets and 500 mB of
     * lava in stock, no tank crane: eight obsidian are a bucket chain (2 buckets, 500 mB from the bay, 1500 mB made).
     * While the press order waits for its lava step, neither the two empties nor the bay's 500 mB are free for anyone
     * else, and a second order of eight obsidian right away is not planned on the same buckets.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void blockedBucketParentHoldsItsBucketsAndFluid(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, 1000);
        aisle.production(ITEM_STATION);
        pressPattern(helper, aisle.productionAt(ITEM_STATION));
        aisle.insertAll(aisle.handlerAt(aisle.inventoryPos(SPARE_CHEST)), new ItemStack(Items.BUCKET, 2));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    aisle.dock().setFluidTankItem(ItemStack.EMPTY);
                    CraneTankPlanGameTests.fill(helper, bay(helper, aisle), Fluids.LAVA, 500);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.controller().countOf(EMPTY_BUCKET), 2L, "two empties indexed");
                    helper.assertValueEqual(aisle.controller().availableFluid(LAVA), 500L, "500 mB of lava indexed");
                    route(helper, aisle, FluidRoute.BUCKET, "no tank crane");
                })
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    RequestResult first = controller.request(aisle.absoluteRackPos(OUTPUT), OBSIDIAN, 8);
                    helper.assertTrue(first.isAccepted(), "eight obsidian: " + first);
                    helper.assertValueEqual(first.producing(), 8, "all of them made");
                    ProductionOrder<ItemKey, RackPosition> root = pressOrder(helper, aisle);
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, root).route(), FluidRoute.BUCKET,
                            "a bucket line");
                    helper.assertTrue(controller.productionOrders().stream().anyMatch(order -> order.makesFluid()
                            && order.isOpen()), "the press waits for its lava step");
                    helper.assertValueEqual(controller.availableStock(EMPTY_BUCKET), 0L,
                            "the blocked press still owes both empty buckets");
                    helper.assertValueEqual(controller.availableFluid(LAVA), 0L,
                            "and the bay's 500 mB of lava");
                    int orders = controller.productionOrders().size();
                    RequestResult second = controller.request(aisle.absoluteRackPos(OUTPUT), OBSIDIAN, 8);
                    helper.assertValueEqual(second.producing(), 0, "no second chain on the same buckets: " + second);
                    helper.assertValueEqual(controller.productionOrders().size(), orders, "no order was added");
                })
                .thenSucceed();
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    /** 250 mB of lava make one obsidian, the press of the chain tests. */
    private static void pressPattern(GameTestHelper helper, WarehouseProductionBlockEntity station) {
        helper.assertTrue(station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, OBSIDIAN, 1), "makes obsidian");
        helper.assertValueEqual(station.editFluidCell(0, 0, LAVA_ID, 250),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "from 250 mB of lava");
    }

    /** The route a new lava line to the press would take now. */
    private static void route(GameTestHelper helper, AisleFixture aisle, FluidRoute expected, String why) {
        helper.assertValueEqual(aisle.controller().fluidRouteForTest(LAVA_ID, ITEM_STATION), expected, why);
    }

    /**
     * Fails on any tick on which the crane fetches for the press (a fill trip, a pour, or anything bound for it) while
     * the aisle's lava order is still open: a blocked parent is handed nothing.
     */
    private static void pressWaitsForItsLava(GameTestHelper helper, AisleFixture aisle) {
        helper.onEachTick(() -> {
            Optional<WarehouseControllerBlockEntity> controller = aisle.controllerIfPresent();
            if (controller.isEmpty() || controller.get().productionOrders().stream()
                    .noneMatch(order -> order.makesFluid() && order.isOpen()))
                return;
            aisle.dock().currentJob().filter(job -> job.type() == JobType.FILL || job.type() == JobType.POUR
                    || job.target().equals(ITEM_STATION)).ifPresent(job -> helper.fail(
                            "the press was served before its lava was made: " + job));
        });
    }

    /** The press's own order: the aisle's only item order. */
    private static ProductionOrder<ItemKey, RackPosition> pressOrder(GameTestHelper helper, AisleFixture aisle) {
        List<ProductionOrder<ItemKey, RackPosition>> orders = aisle.controller().productionOrders().stream()
                .filter(order -> !order.makesFluid()).toList();
        helper.assertValueEqual(orders.size(), 1, "one press order");
        helper.assertValueEqual(orders.getFirst().made(), Made.item(OBSIDIAN), "it makes obsidian");
        return orders.getFirst();
    }

    /** The press's tank, through its top face, where a player's pump draws it. */
    private static IFluidHandler pressTank(GameTestHelper helper, AisleFixture aisle) {
        IFluidHandler top = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                aisle.absoluteRackPos(ITEM_STATION), Direction.UP);
        if (top == null) {
            helper.fail("the press has no tank on its top face");
            throw new IllegalStateException("unreachable");
        }
        return top;
    }

    /** The item census and the fluid census, asserted on every tick once {@link #start()} took them. */
    private static final class Census {
        private final GameTestHelper helper;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;
        /** Filled containers counted as their empty one in the item half (a fill trip), the fluid half exact. */
        private final Map<ItemKey, ItemKey> fills = new HashMap<>();

        private Census(GameTestHelper helper) {
            this.helper = helper;
        }

        static Census watch(GameTestHelper helper) {
            Census census = new Census(helper);
            helper.onEachTick(() -> {
                if (census.items != null)
                    census.check();
            });
            return census;
        }

        void start() {
            items = ItemCensus.take(helper);
            fluid = FluidCensus.take(helper, items);
        }

        void fluid(FluidKey key, long delta) {
            if (fluid != null)
                FluidCensus.change(fluid, key, delta);
        }

        void item(ItemKey key, long delta) {
            if (items != null)
                ItemCensus.change(items, key, delta);
        }

        /**
         * Lets a fill trip turn {@code empty} into {@code filled}: the item half counts them as one key, and the fluid
         * half, which counts the fluid inside the filled ones, keeps the fill honest.
         */
        Census fills(ItemKey empty, ItemKey filled) {
            fills.put(filled, empty);
            return this;
        }

        private Map<ItemKey, Long> merged(Map<ItemKey, Long> counts) {
            if (fills.isEmpty())
                return counts;
            Map<ItemKey, Long> merged = new HashMap<>(counts);
            fills.forEach((filled, empty) -> {
                Long moved = merged.remove(filled);
                if (moved != null && moved != 0L)
                    merged.merge(empty, moved, Long::sum);
            });
            merged.values().removeIf(count -> count == 0L);
            return merged;
        }

        private void check() {
            Map<ItemKey, Long> actualItems = ItemCensus.take(helper);
            Map<FluidKey, Long> actualFluid = FluidCensus.take(helper, actualItems);
            if (!merged(actualItems).equals(merged(items)) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(actualItems) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }
    }

    /**
     * The aisle: a tank crane (or not), the lava station whose pattern makes {@code lavaPerRun} mB of lava from one
     * magma block, the intake, an input and an output, 4 magma and 16 iron in stock and an empty copper lava bay.
     */
    private static AisleFixture warehouse(GameTestHelper helper, boolean tank, int lavaPerRun) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        helper.setBlock(aisle.rackPos(LAVA_BAY), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, aisle.sideDirection(LAVA_BAY)));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
        aisle.storage(MAGMA_CHEST, MAGMA.toStack(4));
        aisle.storage(IRON_CHEST, IRON.toStack(16));
        aisle.storage(SPARE_CHEST);
        aisle.input(INPUT);
        aisle.output(OUTPUT);
        aisle.production(STATION);
        aisle.fluidIntake(INTAKE);
        WarehouseProductionBlockEntity station = aisle.productionAt(STATION);
        helper.assertTrue(station.setPatternEntry(0, 0, MAGMA, 1), "one magma block");
        helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(LAVA_ID, lavaPerRun))),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes " + lavaPerRun + " mB of lava");
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    /** Three iron ingots make one lava bucket, an item result. */
    private static void bucketPattern(GameTestHelper helper, WarehouseProductionBlockEntity station) {
        helper.assertTrue(station.setPatternEntry(0, 0, IRON, 3), "three iron");
        helper.assertTrue(station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, LAVA_BUCKET, 1),
                "make a lava bucket");
    }

    private static void ready(GameTestHelper helper, AisleFixture aisle) {
        CraneTankPlanGameTests.ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().fluidInputStations().size(), 1, "the intake joined");
    }

    private static FluidBayBlockEntity bay(GameTestHelper helper, AisleFixture aisle) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, LAVA_BAY);
    }

    /** The machine takes {@code count} magma out of the station at {@code rack} once the crane brought it. */
    private static void takeMagma(GameTestHelper helper, AisleFixture aisle, RackPosition rack, int count,
            Census census) {
        helper.assertValueEqual(aisle.stationCount(rack, MAGMA), (long) count, "the magma arrived");
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is done");
        int taken = extract(aisle.handlerAt(aisle.rackPos(rack)), MAGMA, count);
        helper.assertValueEqual(taken, count, "the machine took the magma");
        if (census != null)
            census.item(MAGMA, -count);
    }

    private static int extract(IItemHandler handler, ItemKey key, int count) {
        int taken = 0;
        for (int slot = 0; slot < handler.getSlots() && taken < count; slot++) {
            if (key.matches(handler.getStackInSlot(slot)))
                taken += handler.extractItem(slot, count - taken, false).getCount();
        }
        return taken;
    }

    /** The machine pumps {@code mb} of lava into the intake through its back face. */
    private static void fillIntake(GameTestHelper helper, AisleFixture aisle, int mb, Census census) {
        helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fill(LAVA, mb, false), mb,
                mb + " mB into the intake");
        census.fluid(LAVA, mb);
    }

    /** The crane has pumped: it carries {@code mb} of lava on a collect to a bay. */
    private static void carrying(GameTestHelper helper, AisleFixture aisle, int mb) {
        StackerCraneBlockEntity dock = aisle.dock();
        helper.assertTrue(dock.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.heldAmount() == mb).isPresent() && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET,
                "the crane carries " + mb + " mB to a bay: " + dock.currentJob() + " " + dock.craneState().phase());
    }

    /** Keeps the input topped up with cobblestone while {@code feeding} is set, so the crane always has a store. */
    private static void feedInput(GameTestHelper helper, AisleFixture aisle, AtomicBoolean feeding) {
        helper.onEachTick(() -> {
            if (!feeding.get())
                return;
            IItemHandler input = aisle.handlerAt(aisle.rackPos(INPUT));
            if (inputCount(aisle) < 128L)
                ItemHandlerHelper.insertItem(input, COBBLE.toStack(64), false);
        });
    }

    private static long inputCount(AisleFixture aisle) {
        IItemHandler input = aisle.handlerAt(aisle.rackPos(INPUT));
        long count = 0L;
        for (int slot = 0; slot < input.getSlots(); slot++)
            count += input.getStackInSlot(slot).getCount();
        return count;
    }

    /** The lang keys of the lava station's fluid order goggle rows, observed now. */
    private static List<String> stationGoggleKeys(AisleFixture aisle) {
        WarehouseProductionBlockEntity station = aisle.productionAt(STATION);
        station.onGoggleObserved();
        List<String> keys = new ArrayList<>();
        for (LangBuilder row : station.fluidOrderGoggleRows()) {
            Component component = row.component();
            keys.add(component.getContents() instanceof TranslatableContents translatable ? translatable.getKey()
                    : "<literal> " + component.getString());
        }
        return keys;
    }

    /** The arguments of the station's fluid order goggle row at {@code index}, as plain strings. */
    private static List<String> stationGoggleArgs(GameTestHelper helper, AisleFixture aisle, int index) {
        List<LangBuilder> rows = aisle.productionAt(STATION).fluidOrderGoggleRows();
        if (index >= rows.size() || !(rows.get(index).component().getContents() instanceof TranslatableContents row)) {
            helper.fail("no translated fluid order goggle row " + index);
            throw new IllegalStateException("unreachable");
        }
        List<String> args = new ArrayList<>();
        for (Object arg : row.getArgs())
            args.add(arg instanceof Component component ? component.getString() : String.valueOf(arg));
        return args;
    }

    /** The aisle's only fluid order. */
    private static ProductionOrder<ItemKey, RackPosition> fluidOrder(GameTestHelper helper, AisleFixture aisle) {
        List<ProductionOrder<ItemKey, RackPosition>> orders = aisle.controller().productionOrders().stream()
                .filter(ProductionOrder::makesFluid).toList();
        if (orders.size() != 1) {
            helper.fail("expected exactly one fluid order, found " + orders);
            throw new IllegalStateException("unreachable");
        }
        return orders.getFirst();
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

    private static void state(GameTestHelper helper, AisleFixture aisle, ProductionOrderState expected) {
        helper.assertValueEqual(fluidOrder(helper, aisle).state(), expected, "the lava order's state");
    }

    /** The lava order waits for its result with nothing produced. */
    private static void unchanged(GameTestHelper helper, AisleFixture aisle) {
        ProductionOrder<ItemKey, RackPosition> order = fluidOrder(helper, aisle);
        helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_RESULT, "the lava order still waits");
        helper.assertValueEqual(order.produced(), 0L, "with nothing produced");
    }

    /** A lava order made by hand at {@code station}: {@code magma} magma all delivered, {@code mb} of lava expected. */
    private static ProductionOrder<ItemKey, RackPosition> handOrder(UUID id, RackPosition station, int mb, int magma,
            ProductionOrderState state) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, magma, magma));
        return new ProductionOrder<ItemKey, RackPosition>(id, station, null, mb, lines, state, Long.MAX_VALUE / 2, 0L,
                0L, Optional.empty(), 0L, false, Optional.empty(), Optional.empty(), 0, Optional.of(LAVA_ID));
    }

    private static Player playerAt(GameTestHelper helper, BlockPos pos) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 center = Vec3.atCenterOf(helper.absolutePos(pos));
        player.moveTo(center.x, center.y, center.z);
        return player;
    }

    private static <T extends BlockEntity> T loadCopy(GameTestHelper helper, T live, CompoundTag tag, Class<T> type) {
        BlockEntity loaded = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag,
                helper.getLevel().registryAccess());
        if (!type.isInstance(loaded)) {
            helper.fail("a saved " + type.getSimpleName() + " must load again as one");
            return live;
        }
        return type.cast(loaded);
    }
}
