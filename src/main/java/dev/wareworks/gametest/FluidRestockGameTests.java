package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperScreenState;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockRuleAdjustment;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRulePause;
import dev.wareworks.core.stock.StockRuleStatus;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Stock Keeper restock through patterns that use fluids (issue #83, ADR-097).
 * <p>
 * Layout: {@link FluidResultOrderGameTests#warehouse} (the lava station at right 0, an item station at right 3, the
 * intake at right 4; magma, iron and a spare chest, the lava bay and the keeper at left 5), or
 * {@link CraneTankPlanGameTests#warehouse} with a keeper at its free left 4 where a test says so.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidRestockGameTests {
    private static final int TIMEOUT_TICKS = 2400;
    /** Its own batch: one restock order per aisle ({@code maxRestockOrders} 1), restored after it. */
    static final String CAP_BATCH = "wareworksfluidrestockcap";
    private static final ItemKey MAGMA = FluidResultOrderGameTests.MAGMA;
    private static final FluidKey LAVA = FluidResultOrderGameTests.LAVA;
    private static final String LAVA_ID = FluidResultOrderGameTests.LAVA_ID;

    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final ItemKey BUCKET = ItemKey.of(Items.BUCKET);
    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final String WATER_ID = "minecraft:water";
    /** The keeper's place in {@link CraneTankPlanGameTests#warehouse}: its free left 4. */
    private static final RackPosition MUD_KEEPER = CraneTankPlanGameTests.LAVA_BAY_RACK;
    /** A spare chest in {@link CraneTankPlanGameTests#warehouse}: its free left 5. */
    private static final RackPosition MUD_SPARE = new RackPosition(5, 0, Side.LEFT);
    private static final RackPosition MUD_STATION = CraneTankPlanGameTests.STATION_RACK;

    private FluidRestockGameTests() {
    }

    /**
     * B1: a FLUID lava row (minimum 4000 mB) beside an item pattern "3 iron -> 1 lava bucket" and one that consumes lava
     * buckets. The row is never read as items: no lava bucket order is made from its mB shortfall, the item outcome of
     * the lava bucket stays {@link RestockOutcome#NOT_GOVERNING}, and an obsidian row below it orders through the
     * bucket-consuming pattern, because the fluid row does not call for lava buckets.
     * <p>
     * <b>Teeth:</b> let {@code tickRestocking} read the merged evaluations again: the lava bucket is ordered from iron.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowIsNeverReadAsItems(GameTestHelper helper) {
        AisleFixture aisle = FluidResultOrderGameTests.warehouse(helper, false, 1000);
        aisle.production(FluidResultOrderGameTests.ITEM_STATION);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity items = aisle.productionAt(FluidResultOrderGameTests.ITEM_STATION);
                    FluidResultOrderGameTests.bucketPattern(helper, items);
                    helper.assertTrue(items.setPatternEntry(1, 0, FluidResultOrderGameTests.LAVA_BUCKET, 1),
                            "a lava bucket");
                    helper.assertTrue(items.setPatternEntry(1, ProductionPatterns.RESULT_ENTRY,
                            FluidResultOrderGameTests.OBSIDIAN, 1), "makes obsidian");
                    for (int i = 0; i < 4; i++)
                        aisle.insertAll(aisle.handlerAt(aisle.inventoryPos(FluidResultOrderGameTests.SPARE_CHEST)),
                                new ItemStack(Items.LAVA_BUCKET));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(
                        aisle.controller().countOf(FluidResultOrderGameTests.LAVA_BUCKET), 4L, "the buckets are counted"))
                .thenExecute(() -> {
                    census.start();
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.LAVA_BUCKET, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 4000L);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(row(helper, aisle, 0).status(), StockRuleStatus.BELOW_MINIMUM,
                        "the lava row is short"))
                .thenIdle(interval * 3 + 20)
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.restockOutcomeOf(FluidResultOrderGameTests.LAVA_BUCKET),
                            RestockOutcome.NOT_GOVERNING, "the lava row is no lava bucket rule");
                    helper.assertTrue(controller.productionOrders().stream().noneMatch(order -> order.makes(
                            Made.item(FluidResultOrderGameTests.LAVA_BUCKET))), "no lava bucket is ordered");
                    helper.assertTrue(controller.productionOrders().isEmpty(), "nothing is ordered");
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
                    keeper.editRule(1, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.OBSIDIAN, 0L);
                    keeper.editRule(1, StockKeeperRules.FIELD_MINIMUM, null, 1L);
                })
                .thenWaitUntil(() -> {
                    List<ProductionOrder<ItemKey, RackPosition>> orders = aisle.controller().productionOrders();
                    helper.assertValueEqual(orders.size(), 1, "one order: " + orders);
                    helper.assertTrue(orders.get(0).makes(Made.item(FluidResultOrderGameTests.OBSIDIAN)),
                            "for obsidian, through the lava buckets: " + orders);
                })
                .thenExecute(() -> helper.assertValueEqual(
                        aisle.controller().restockOutcomeOf(FluidResultOrderGameTests.LAVA_BUCKET),
                        RestockOutcome.NOT_GOVERNING, "still no lava bucket rule"))
                .thenSucceed();
    }

    /**
     * A water bucket row switched to counting items is an item rule: it reads {@link RestockOutcome#NO_PATTERN}
     * (nothing makes water buckets), the aisle holds no fluid rule and nothing is ordered.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void waterBucketItemsRowStaysAnItemRule(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, false);
        RackPosition keeperRack = CraneTankPlanGameTests.LAVA_BAY_RACK; // free in this layout
        aisle.stockKeeper(keeperRack);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(keeperRack);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, WATER_BUCKET, 0L);
                    helper.assertTrue(keeper.editRule(0, StockKeeperRules.FIELD_UNIT, null, 0L).changed(),
                            "the row counts water buckets");
                    keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 1L);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().restockOutcomeOf(WATER_BUCKET),
                        RestockOutcome.NO_PATTERN, "an item rule with no pattern"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(WATER), RestockOutcome.NOT_GOVERNING,
                            "no fluid outcome");
                    helper.assertTrue(controller.stockRules().governsKey(WATER_BUCKET), "the item rule governs");
                    helper.assertTrue(controller.fluidStockRules().isEmpty(), "and no fluid rule exists");
                    helper.assertTrue(controller.productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    // --- item rows through patterns with a fluid cell (D2, D9) ----------------------------------------------------

    /**
     * A mud row (minimum 4) through the mud pattern (1 dirt + 250 mB water) without a tank crane: one restock order
     * whose water line is one bucket (4 x 250 mB). The test plays the machine: it takes the dirt and the filled bucket
     * out of the station and puts 4 mud and the empty bucket into the input. The order completes and the row is met.
     * Item census (a water bucket counted as its empty) and fluid census exact on every tick.
     * <p>
     * <b>Teeth:</b> leave patterns with a fluid cell out of the item decision again and nothing is ordered.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void itemRowRestocksByBucketRoute(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, false);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper).fills(BUCKET,
                WATER_BUCKET);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> waterIn(helper, aisle))
                .thenWaitUntil(() -> waterIndexed(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    keep(aisle, 0, MUD, 4L);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "the rule orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertTrue(order.makes(Made.item(MUD)), "for mud");
                    SupplyLine<ItemKey> water = CraneTankPlanGameTests.fluidLine(helper, order);
                    helper.assertValueEqual(water.route(), FluidRoute.BUCKET, "no tank crane: by bucket");
                    helper.assertValueEqual(water.required(), 1, "4 x 250 mB is one bucket");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(MUD_STATION, WATER_BUCKET), 1L, "the bucket arrived");
                    helper.assertValueEqual(aisle.stationCount(MUD_STATION, DIRT), 4L, "and the dirt");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is done");
                })
                .thenExecute(() -> {
                    // The player's machine: the water and the dirt go in, the mud and the empty bucket come back.
                    IItemHandler station = aisle.handlerAt(aisle.rackPos(MUD_STATION));
                    helper.assertValueEqual(extract(station, WATER_BUCKET, 1), 1, "the machine took the bucket");
                    helper.assertValueEqual(extract(station, DIRT, 4), 4, "and the dirt");
                    census.item(WATER_BUCKET, -1);
                    census.fluid(WATER, -1000);
                    census.item(DIRT, -4);
                    IItemHandler input = aisle.handlerAt(aisle.rackPos(CraneTankPlanGameTests.INPUT_RACK));
                    aisle.insertAll(input, BUCKET.toStack(1));
                    aisle.insertAll(input, MUD.toStack(4));
                    census.item(BUCKET, 1);
                    census.item(MUD, 4);
                })
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.countOf(MUD), 4L, "the mud is stored");
                    helper.assertTrue(controller.openProductionOrders().isEmpty(), "the order completed");
                    helper.assertValueEqual(controller.restockOutcomeOf(MUD), RestockOutcome.NOT_GOVERNING,
                            "the row says nothing any more");
                    helper.assertValueEqual(row(helper, aisle, MUD_KEEPER, 0).status(), StockRuleStatus.SATISFIED,
                            "the row is met");
                })
                .thenSucceed();
    }

    /**
     * The same row without empty buckets and without a tank crane: the bucket route cannot carry the water, so the row
     * waits naming the empty Bucket, and nothing is ordered for three rule intervals.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void itemRowWaitsNamingTheEmptyBucket(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    waterIn(helper, aisle);
                    IItemHandler buckets = aisle.handlerAt(aisle.inventoryPos(CraneTankPlanGameTests.BUCKET_RACK));
                    helper.assertValueEqual(extract(buckets, BUCKET, 16), 16, "the empties are taken away");
                })
                .thenWaitUntil(() -> {
                    waterIndexed(helper, aisle);
                    helper.assertValueEqual(aisle.controller().countOf(BUCKET), 0L, "no empty bucket is left");
                })
                .thenExecute(() -> keep(aisle, 0, MUD, 4L))
                .thenWaitUntil(() -> assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_INGREDIENTS, BUCKET))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_INGREDIENTS, BUCKET);
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * One run that does not fit the station's buffer (default 9 slots): 9 different items of one each and a water cell
     * by bucket need 10 slots. The decision would order; the plan refuses {@code BUFFER_TOO_SMALL}, the row reads
     * {@link RestockOutcome#STATION_TOO_SMALL} and nothing is ordered for three rule intervals.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stationTooSmallForOneRun(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, false);
        List<ItemKey> more = List.of(ItemKey.of(Items.COBBLESTONE), ItemKey.of(Items.SAND), ItemKey.of(Items.GRAVEL),
                ItemKey.of(Items.CLAY_BALL), ItemKey.of(Items.FLINT), ItemKey.of(Items.STICK), ItemKey.of(Items.STRING),
                ItemKey.of(Items.BONE));
        aisle.storage(MUD_SPARE);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    waterIn(helper, aisle);
                    WarehouseProductionBlockEntity station = aisle.productionAt(MUD_STATION);
                    IItemHandler spare = aisle.handlerAt(aisle.inventoryPos(MUD_SPARE));
                    for (int cell = 0; cell < more.size(); cell++) {
                        helper.assertTrue(station.setPatternEntry(0, cell + 1, more.get(cell), 1),
                                "one " + more.get(cell));
                        aisle.insertAll(spare, more.get(cell).toStack(4));
                    }
                })
                .thenWaitUntil(() -> {
                    waterIndexed(helper, aisle);
                    for (ItemKey key : more)
                        helper.assertValueEqual(aisle.controller().countOf(key), 4L, key + " is in stock");
                })
                .thenExecute(() -> keep(aisle, 0, MUD, 1L))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().restockOutcomeOf(MUD),
                        RestockOutcome.STATION_TOO_SMALL, "one run does not fit the buffer"))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().restockOutcomeOf(MUD), RestockOutcome.STATION_TOO_SMALL,
                            "and stays so");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * D4, "one run is always allowed": one run of 65 dirt and 250 mB of water by tank costs 66 ingredient items, above
     * the default bound of 64. The first plan is refused; the plan for one run without the bound is accepted: one
     * restock order of one run, its dirt line 65, its water line 250 mB by tank. The row never reads
     * {@link RestockOutcome#STATION_TOO_SMALL}.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void itemRowOneRunAboveTheIngredientCapIsOrdered(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, true);
        aisle.storage(MUD_SPARE, DIRT.toStack(1));
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> helper.assertFalse(
                controller.restockOutcomeOf(MUD) == RestockOutcome.STATION_TOO_SMALL, "one run is always allowed")));
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    waterIn(helper, aisle);
                    WarehouseProductionBlockEntity station = aisle.productionAt(MUD_STATION);
                    helper.assertTrue(station.setPatternEntry(0, 0, DIRT, 64), "64 dirt");
                    helper.assertTrue(station.setPatternEntry(0, 1, DIRT, 1), "and one more");
                })
                .thenWaitUntil(() -> {
                    waterIndexed(helper, aisle);
                    helper.assertValueEqual(aisle.controller().countOf(DIRT), 65L, "65 dirt in stock");
                })
                .thenExecute(() -> keep(aisle, 0, MUD, 1L))
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "the rule orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertValueEqual(order.resultAmount(), 1, "of one run");
                    SupplyLine<ItemKey> dirt = order.lines().stream().filter(line -> !line.isFluid()).findFirst()
                            .orElseThrow();
                    helper.assertValueEqual(dirt.key(), DIRT, "its item line is dirt");
                    helper.assertValueEqual(dirt.required(), 65, "65 of it");
                    SupplyLine<ItemKey> water = CraneTankPlanGameTests.fluidLine(helper, order);
                    helper.assertValueEqual(water.route(), FluidRoute.TANK, "the water by tank");
                    helper.assertValueEqual(water.required(), 250, "250 mB");
                })
                .thenSucceed();
    }

    /**
     * The fluid lines count against the ingredient bound too, so a decision bounded by item cells alone is cut to the
     * most runs the plan accepts, not to one run: the mud pattern with 100 mB of water by tank and a minimum of 64 mud.
     * The decision orders 64 runs (64 dirt, the bound of 64 by item cells); 64 runs cost 64 + 7 (6400 mB as tank
     * buckets), while 58 runs cost 58 + 6 = 64. The planner shortens the plan to those 58 instead of refusing it, so
     * the order is not cut to the one run of D4: one restock order of 58 mud, its dirt line 58, its water line 5800 mB
     * by tank.
     * <p>
     * <b>Teeth:</b> let the planner refuse a whole order above the bound instead of shortening it
     * ({@code ProductionPlanner#largestThatFits}) and the order is of one run.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void itemRowAboveTheIngredientCapOrdersTheMostRunsThatFit(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    waterIn(helper, aisle);
                    helper.assertValueEqual(aisle.productionAt(MUD_STATION).editFluidCell(0, 0, "minecraft:water", 100),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "100 mB of water per mud");
                })
                .thenWaitUntil(() -> {
                    waterIndexed(helper, aisle);
                    helper.assertValueEqual(aisle.controller().countOf(DIRT), 64L, "64 dirt in stock");
                })
                .thenExecute(() -> keep(aisle, 0, MUD, 64L))
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "the rule orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock() && order.makes(Made.item(MUD)), "a mud restock order");
                    helper.assertValueEqual(order.resultAmount(), 58, "of the 58 runs that fit the bound");
                    SupplyLine<ItemKey> dirt = order.lines().stream().filter(line -> !line.isFluid()).findFirst()
                            .orElseThrow();
                    helper.assertValueEqual(dirt.required(), 58, "58 dirt");
                    SupplyLine<ItemKey> water = CraneTankPlanGameTests.fluidLine(helper, order);
                    helper.assertValueEqual(water.route(), FluidRoute.TANK, "the water by tank");
                    helper.assertValueEqual(water.required(), 5800, "5800 mB");
                })
                .thenSucceed();
    }

    /**
     * D9 for containers (builder check 13): an empty Bucket row short of its minimum holds the empties back, so the mud
     * row waits naming Bucket while the water would go by bucket; once a tank crane is fitted it orders by tank, which
     * needs no empties.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void emptyBucketRowBlocksBucketRouteButNotTank(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> waterIn(helper, aisle))
                .thenWaitUntil(() -> waterIndexed(helper, aisle))
                .thenExecute(() -> {
                    keep(aisle, 0, BUCKET, 64L);
                    keep(aisle, 1, MUD, 4L);
                })
                .thenWaitUntil(() -> assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_INGREDIENTS, BUCKET))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_INGREDIENTS, BUCKET);
                    helper.assertValueEqual(controller.restockOutcomeOf(BUCKET), RestockOutcome.NO_PATTERN,
                            "nothing makes empty buckets");
                    helper.assertTrue(controller.productionOrders().isEmpty(), "nothing is ordered");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "with a tank crane the mud row orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock() && order.makes(Made.item(MUD)), "a mud restock order");
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper, order).route(), FluidRoute.TANK,
                            "by tank");
                })
                .thenSucceed();
    }

    /**
     * D9 across units: a FLUID water row short of its minimum (64 000 mB, nothing makes water) holds the water back, so
     * the mud row waits naming Water ({@link RestockOutcome#WAITING_FOR_FLUID}) and nothing is ordered for three rule
     * intervals; a terminal order of 4 mud is still accepted, because called-for binds restock only.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void calledForFluidBlocksTheItemRow(GameTestHelper helper) {
        AisleFixture aisle = mudWarehouse(helper, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> waterIn(helper, aisle))
                .thenWaitUntil(() -> waterIndexed(helper, aisle))
                .thenExecute(() -> {
                    keep(aisle, 0, WATER_BUCKET, 64_000L);
                    keep(aisle, 1, MUD, 4L);
                })
                .thenWaitUntil(() -> assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    assertWaiting(helper, aisle, MUD, RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET);
                    helper.assertFalse(aisle.controller().fluidStockRules().isEmpty(), "the water row is a fluid rule");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 4);
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertFalse(order.isRestock(), "the player's order is no restock order");
                })
                .thenSucceed();
    }

    /**
     * D9 is judged on the pipeline, as ADR-027 for items: a FLUID lava row (minimum 2000 mB, 1000 mB stocked) calls
     * for lava only while stocked + inbound + expected is short. With the lava pattern taken off (the row reads
     * {@link RestockOutcome#NO_PATTERN} and stays short) an obsidian row whose pattern pours 250 mB of lava waits naming
     * Lava for three rule intervals although 1000 mB lie in the bay. Once an open lava order of 1000 mB covers the
     * minimum, the lava row calls for nothing and the obsidian row orders, spending stocked lava the open order will
     * make up.
     * <p>
     * <b>Teeth:</b> let {@code RestockRows.calledForFluids} judge the stocked amount alone: the obsidian row keeps
     * waiting.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void openFluidOrderEndsTheCalledFor(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, true);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity lavaStation = aisle.productionAt(FluidResultOrderGameTests.STATION);
                    helper.assertValueEqual(lavaStation.editFluidResult(0, Optional.empty()),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "the lava pattern makes nothing now");
                    cobblePattern(helper, aisle);
                    WarehouseProductionBlockEntity items = aisle.productionAt(FluidResultOrderGameTests.ITEM_STATION);
                    helper.assertTrue(items.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY,
                            FluidResultOrderGameTests.OBSIDIAN, 1), "makes obsidian");
                    helper.assertValueEqual(items.editFluidCell(0, 0, LAVA_ID, 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "from 250 mB of lava too");
                    CraneTankPlanGameTests.fill(helper, FluidResultOrderGameTests.bay(helper, aisle), Fluids.LAVA,
                            1000);
                })
                .thenWaitUntil(() -> lavaIndexed(helper, aisle, 1000L))
                .thenExecute(() -> {
                    keepLava(aisle, 0, 2000L);
                    keepItem(aisle, 1, FluidResultOrderGameTests.OBSIDIAN, 1L);
                })
                .thenWaitUntil(() -> assertWaiting(helper, aisle, FluidResultOrderGameTests.OBSIDIAN,
                        RestockOutcome.WAITING_FOR_FLUID, FluidResultOrderGameTests.LAVA_BUCKET))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    assertWaiting(helper, aisle, FluidResultOrderGameTests.OBSIDIAN, RestockOutcome.WAITING_FOR_FLUID,
                            FluidResultOrderGameTests.LAVA_BUCKET);
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), RestockOutcome.NO_PATTERN,
                            "the lava row has no pattern and stays short");
                    helper.assertTrue(controller.productionOrders().isEmpty(), "nothing is ordered");
                    helper.assertValueEqual(aisle.productionAt(FluidResultOrderGameTests.STATION).editFluidResult(0,
                            Optional.of(new FluidCell(LAVA_ID, 1000))), WarehouseProductionBlockEntity.EditOutcome.CHANGED,
                            "the lava pattern again");
                    helper.assertTrue(controller.addProductionOrderForTest(handLavaOrder(
                            FluidResultOrderGameTests.STATION, 1000)), "an open lava order of 1000 mB");
                    helper.assertValueEqual(controller.fluidStockLevelsOf(LAVA).pipeline(), 2000L,
                            "covers the minimum in the pipeline");
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().productionOrders().stream().anyMatch(
                        order -> order.isRestock() && order.makes(Made.item(FluidResultOrderGameTests.OBSIDIAN))),
                        "the obsidian row orders"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(lavaOrders(aisle).size(), 1, "the lava row orders nothing more");
                    helper.assertFalse(controller.productionOrders().stream().anyMatch(order -> order.isRestock()
                            && order.makesFluid()), "no lava restock order");
                })
                .thenSucceed();
    }

    // --- fluid rows through fluid-result patterns (D3, D4, D5, D9) -----------------------------------------------

    /**
     * B2 and the whole loop: a FLUID lava row (minimum 2000 mB) through the lava pattern (1 magma -> 1000 mB). One
     * restock order of 2000 mB; the keeper's row reads {@link RestockOutcome#ORDERED} in the pass that starts it. The
     * test plays the machine: it takes the two magma and pumps 2000 mB into the intake. While the crane carries it, the
     * row is {@link RestockOutcome#ORDER_OPEN} and the pipeline expects 2000 mB; after the landing the order is
     * complete, the bay holds 2000 mB and the row is met. Never more than one open lava order; census exact.
     * <p>
     * <b>Teeth:</b> let the fluid pipeline leave out the open order ({@code fluidStockLevelsOf}'s expected 0): a second
     * order starts while the first waits for its result.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void fluidRowRestocksThroughAFluidResultPattern(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        oneLavaOrderAtMost(helper, aisle);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    keepLava(aisle, 0, 2000L);
                })
                .thenWaitUntil(() -> helper.assertFalse(lavaOrders(aisle).isEmpty(), "the lava row orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = onlyLavaOrder(helper, aisle);
                    helper.assertValueEqual(order.made(), Made.<ItemKey>fluid(LAVA_ID), "a lava order");
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertValueEqual(order.resultAmount(), 2000, "of 2000 mB");
                    helper.assertValueEqual(lavaRow(aisle).restock(), RestockOutcome.ORDERED,
                            "the keeper says it ordered, in the pass that ordered");
                })
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, FluidResultOrderGameTests.STATION,
                        2, census))
                .thenWaitUntil(() -> lavaState(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> FluidResultOrderGameTests.fillIntake(helper, aisle, 2000, census))
                .thenWaitUntil(() -> FluidResultOrderGameTests.carrying(helper, aisle, 2000))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.fluidStockLevelsOf(LAVA).expected(), 2000L,
                            "the open order is in the pipeline");
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), RestockOutcome.ORDER_OPEN,
                            "the row's order is open");
                })
                .thenWaitUntil(() -> lavaState(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> {
                    helper.assertValueEqual(onlyLavaOrder(helper, aisle).produced(), 2000L, "produced 2000 mB");
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 2000,
                            "the bay holds the lava");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(lavaRow(aisle).status(), StockRuleStatus.SATISFIED,
                        "the row is met"))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(lavaOrders(aisle).size(), 1, "no second order");
                    helper.assertValueEqual(lavaRow(aisle).status(), StockRuleStatus.SATISFIED, "still met");
                })
                .thenSucceed();
    }

    /** No crane has a tank: made lava could never be collected, so the row waits for one and orders nothing. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowWithoutATankCraneOrdersNothing(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, false, false);
        blockedLavaRow(helper, aisle, RestockOutcome.NO_TANK_CRANE, () -> {
        });
    }

    /** The Fluid Intake is broken before the rule is set: no tank crane could ever collect the lava. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowWithoutAFluidIntakeOrdersNothing(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> aisle.breakBlock(aisle.rackPos(FluidResultOrderGameTests.INTAKE)))
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().fluidInputStations().isEmpty(),
                        "the intake left the aisle"))
                .thenExecute(() -> keepLava(aisle, 0, 1000L))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA),
                        RestockOutcome.NO_FLUID_INTAKE, "no intake a tank crane reaches"))
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA),
                            RestockOutcome.NO_FLUID_INTAKE, "and stays so");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * The only bay is full of water and no other bay takes lava; the row has no maximum, so it reads
     * {@link RestockOutcome#NO_FLUID_BAY}, never {@link RestockOutcome#NO_ROOM}, and orders nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowWithAFullBayReadsNoFluidBay(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> helper.assertFalse(
                controller.fluidRestockOutcomeOf(LAVA) == RestockOutcome.NO_ROOM, "the row has no maximum")));
        blockedLavaRow(helper, aisle, RestockOutcome.NO_FLUID_BAY, () -> {
            FluidBayBlockEntity bay = FluidResultOrderGameTests.bay(helper, aisle);
            CraneTankPlanGameTests.fill(helper, bay, Fluids.WATER, (int) bay.capacity());
        });
    }

    /** Minimum 2000, maximum 2500, 1600 mB of lava stored: 900 mB of room is less than one run of 1000 mB. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowAtItsMaximumReadsNoRoom(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> CraneTankPlanGameTests.fill(helper, FluidResultOrderGameTests.bay(helper, aisle),
                        Fluids.LAVA, 1600))
                .thenWaitUntil(() -> lavaIndexed(helper, aisle, 1600L))
                .thenExecute(() -> {
                    keepLava(aisle, 0, 2000L);
                    aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER).editRule(0, StockKeeperRules.FIELD_MAXIMUM,
                            null, 2500L);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA),
                        RestockOutcome.NO_ROOM, "no room for one run under the maximum"))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA), RestockOutcome.NO_ROOM,
                            "and stays so");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * P12: the maximum is measured over the whole pipeline. Minimum 3000, maximum 3200, 1600 mB stored and an open
     * terminal make of 1000 mB: the shortfall is 400, but 3200 - 2600 = 600 mB of room is less than one run, so the row
     * reads {@link RestockOutcome#NO_ROOM} (never {@link RestockOutcome#NO_FLUID_BAY}) and no restock order is added.
     * <p>
     * <b>Teeth:</b> use {@code rule.headroom(levels)}, which counts the open order as an allowance: 2600 mB of room,
     * and the row orders.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowNearItsMaximumWithAnOpenOrderReadsNoRoom(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> helper.assertFalse(
                controller.fluidRestockOutcomeOf(LAVA) == RestockOutcome.NO_FLUID_BAY, "the bays have room")));
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> CraneTankPlanGameTests.fill(helper, FluidResultOrderGameTests.bay(helper, aisle),
                        Fluids.LAVA, 1600))
                .thenWaitUntil(() -> lavaIndexed(helper, aisle, 1600L))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.controller().addProductionOrderForTest(handLavaOrder(
                            FluidResultOrderGameTests.STATION, 1000)), "an open terminal make of 1000 mB");
                    helper.assertValueEqual(aisle.controller().fluidStockLevelsOf(LAVA).expected(), 1000L,
                            "is in the pipeline");
                    keepLava(aisle, 0, 3000L);
                    aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER).editRule(0, StockKeeperRules.FIELD_MAXIMUM,
                            null, 3200L);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA),
                        RestockOutcome.NO_ROOM, "600 mB of room under the maximum"))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA), RestockOutcome.NO_ROOM,
                            "and stays so");
                    List<ProductionOrder<ItemKey, RackPosition>> orders = aisle.controller().productionOrders();
                    helper.assertValueEqual(orders.size(), 1, "only the terminal's order: " + orders);
                    helper.assertFalse(orders.getFirst().isRestock(), "which is no restock order");
                })
                .thenSucceed();
    }

    /** D5: a lava row above an item row that would order too: the lava order starts and the item row is deferred. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowAboveAnItemRowOrdersFirst(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, true);
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    cobblePattern(helper, aisle);
                    keepLava(aisle, 0, 1000L);
                    keepItem(aisle, 1, FluidResultOrderGameTests.COBBLE, 1L);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "a row orders"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.makes(Made.fluid(LAVA_ID)) && order.isRestock(), "the lava row's order");
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), RestockOutcome.ORDERED,
                            "the lava row ordered");
                    helper.assertValueEqual(controller.restockOutcomeOf(FluidResultOrderGameTests.COBBLE),
                            RestockOutcome.DEFERRED, "the item row below waits its turn");
                })
                .thenSucceed();
    }

    /** The same rows swapped: the item row orders, the lava row is deferred and never planned in that pass. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void deferredFluidRowIsNotPlanned(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, true);
        AtomicInteger plansBefore = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    cobblePattern(helper, aisle);
                    plansBefore.set(aisle.controller().restockFluidPlanCountForTest());
                    keepItem(aisle, 0, FluidResultOrderGameTests.COBBLE, 1L);
                    keepLava(aisle, 1, 1000L);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "a row orders"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.makes(Made.item(FluidResultOrderGameTests.COBBLE)) && order.isRestock(),
                            "the item row's order");
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), RestockOutcome.DEFERRED,
                            "the lava row below waits its turn");
                    helper.assertValueEqual(controller.restockFluidPlanCountForTest(), plansBefore.get(),
                            "and was never planned");
                })
                .thenSucceed();
    }

    /**
     * A refused plan hands the turn on (D5, P13): a stone row whose pattern needs 10 Iron Swords (10 stacks) and 250 mB
     * of water by tank does not fit the station's 9 buffer slots: it reads {@link RestockOutcome#STATION_TOO_SMALL}, and
     * the lava row below it orders in the same pass.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void refusedPlanHandsTheTurnOn(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, true, true);
        ItemKey sword = ItemKey.of(Items.IRON_SWORD);
        ItemKey stone = ItemKey.of(Items.STONE);
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    CraneTankPlanGameTests.fill(helper, CraneTankPlanGameTests.bayAt(helper, aisle,
                            FluidResultOrderGameTests.SPARE_CHEST), Fluids.WATER, 4000);
                    IItemHandler chest = aisle.handlerAt(aisle.inventoryPos(FluidResultOrderGameTests.IRON_CHEST));
                    for (int i = 0; i < 10; i++)
                        aisle.insertAll(chest, sword.toStack(1));
                    WarehouseProductionBlockEntity items = aisle.productionAt(FluidResultOrderGameTests.ITEM_STATION);
                    helper.assertTrue(items.setPatternEntry(0, 0, sword, 10), "ten swords");
                    helper.assertTrue(items.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, stone, 1),
                            "make stone");
                    helper.assertValueEqual(items.editFluidCell(0, 0, "minecraft:water", 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "with 250 mB of water");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.controller().countOf(sword), 10L, "the swords are counted");
                    helper.assertValueEqual(aisle.controller().availableFluid(WATER), 4000L, "the water is indexed");
                })
                .thenExecute(() -> {
                    keepItem(aisle, 0, stone, 1L);
                    keepLava(aisle, 1, 1000L);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "a row orders"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.makes(Made.fluid(LAVA_ID)) && order.isRestock(), "the lava row's order");
                    helper.assertValueEqual(controller.restockOutcomeOf(stone), RestockOutcome.STATION_TOO_SMALL,
                            "the stone row's plan was refused");
                    helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), RestockOutcome.ORDERED,
                            "and the lava row got the turn");
                })
                .thenSucceed();
    }

    /**
     * D4, "one run is always allowed": one run of 65 magma (cells of 64 and 1) is above the default bound of 64; the
     * plan for one run without the bound is accepted: one restock order of 1000 mB, its magma line 65.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRowOneRunAboveTheIngredientCapIsOrdered(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> helper.assertFalse(
                controller.fluidRestockOutcomeOf(LAVA) == RestockOutcome.STATION_TOO_SMALL,
                "one run is always allowed")));
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(FluidResultOrderGameTests.STATION);
                    helper.assertTrue(station.setPatternEntry(0, 0, MAGMA, 64), "64 magma");
                    helper.assertTrue(station.setPatternEntry(0, 1, MAGMA, 1), "and one more");
                    IItemHandler chest = aisle.handlerAt(aisle.inventoryPos(FluidResultOrderGameTests.SPARE_CHEST));
                    aisle.insertAll(chest, MAGMA.toStack(61));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().countOf(MAGMA), 65L,
                        "65 magma in stock"))
                .thenExecute(() -> keepLava(aisle, 0, 1000L))
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "the row orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock() && order.makes(Made.fluid(LAVA_ID)), "a lava restock order");
                    helper.assertValueEqual(order.resultAmount(), 1000, "of one run");
                    SupplyLine<ItemKey> magma = order.lines().stream().filter(line -> !line.isFluid()).findFirst()
                            .orElseThrow();
                    helper.assertValueEqual(magma.key(), MAGMA, "its line is magma");
                    helper.assertValueEqual(magma.required(), 65, "65 of it");
                })
                .thenSucceed();
    }

    @AfterBatch(batch = CAP_BATCH)
    public static void restoreCapConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /**
     * D5: a fluid restock order counts against the aisle's cap. With one restock order per aisle, the lava order is
     * open and the cobblestone row below reads {@link RestockOutcome#ORDERS_BUSY} on every pass, with no item order.
     */
    @GameTest(template = AISLE_16X10X7, batch = CAP_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidRestockOrdersCountAgainstTheAisleCap(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.maxRestockOrders, 1);
        AisleFixture aisle = lavaWarehouse(helper, true, true);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        AtomicBoolean watching = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!watching.get())
                return;
            WarehouseControllerBlockEntity controller = aisle.controller();
            helper.assertTrue(controller.productionOrders().stream()
                    .noneMatch(order -> order.makes(Made.item(FluidResultOrderGameTests.COBBLE))), "no item order");
            helper.assertValueEqual(controller.restockOutcomeOf(FluidResultOrderGameTests.COBBLE),
                    RestockOutcome.ORDERS_BUSY, "the item row waits for the aisle's cap");
        });
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    cobblePattern(helper, aisle);
                    keepLava(aisle, 0, 1000L);
                    keepItem(aisle, 1, FluidResultOrderGameTests.COBBLE, 1L);
                })
                .thenWaitUntil(() -> helper.assertFalse(lavaOrders(aisle).isEmpty(), "the lava row orders"))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().restockOutcomeOf(
                        FluidResultOrderGameTests.COBBLE), RestockOutcome.ORDERS_BUSY, "the next pass"))
                .thenExecute(() -> watching.set(true))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    watching.set(false);
                    long open = aisle.controller().openProductionOrders().stream()
                            .filter(ProductionOrder::isRestock).count();
                    helper.assertValueEqual(open, 1L, "one restock order open");
                })
                .thenSucceed();
    }

    /** D9: a magma row short of its minimum holds the magma back, so the lava row waits naming Magma Block. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void calledForItemBlocksTheFluidRow(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        int interval = WareworksConfig.stockRuleIntervalTicks();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    keepItem(aisle, 0, MAGMA, 64L);
                    keepLava(aisle, 1, 1000L);
                })
                .thenWaitUntil(() -> assertLavaWaiting(helper, aisle, RestockOutcome.WAITING_FOR_INGREDIENTS, MAGMA))
                .thenIdle(interval * 3)
                .thenExecute(() -> {
                    assertLavaWaiting(helper, aisle, RestockOutcome.WAITING_FOR_INGREDIENTS, MAGMA);
                    helper.assertValueEqual(aisle.controller().restockOutcomeOf(MAGMA), RestockOutcome.NO_PATTERN,
                            "nothing makes magma");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * The lava pattern also needs 250 mB of water, there is none, and the water is stopped: the row waits naming Water
     * ({@link RestockOutcome#WAITING_FOR_FLUID}), never reads {@link RestockOutcome#PAUSED}, because resuming the lava
     * row could not fix it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pausedIngredientFluidReadsWaitingForFluid(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.productionAt(FluidResultOrderGameTests.STATION).editFluidCell(0, 0,
                            "minecraft:water", 250), WarehouseProductionBlockEntity.EditOutcome.CHANGED,
                            "250 mB of water too");
                    aisle.controller().pauseFluidProductionForTest("minecraft:water", StockRulePause.Cause.CANCELLED);
                    keepLava(aisle, 0, 1000L);
                })
                .thenWaitUntil(() -> assertLavaWaiting(helper, aisle, RestockOutcome.WAITING_FOR_FLUID, WATER_BUCKET))
                .thenExecute(() -> {
                    StockKeeperScreenState.RowView row = lavaRow(aisle);
                    helper.assertFalse(row.status().isPaused(), "the lava row is not paused");
                    helper.assertFalse(row.restock() == RestockOutcome.PAUSED, "nor says so");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    /**
     * An open fluid restock order is saved and loaded with its flag, and credited once: saved while it waits for its
     * result, the loaded order has the same id, is still a restock order and has produced nothing; the landing credits
     * 2000 mB, and a second save and load after it completed credits nothing again. One lava order in all.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void openFluidRestockOrderSurvivesAReload(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        FluidResultOrderGameTests.Census census = FluidResultOrderGameTests.Census.watch(helper);
        Set<UUID> seen = new HashSet<>();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> {
            for (ProductionOrder<ItemKey, RackPosition> order : controller.productionOrders()) {
                if (order.makes(Made.fluid(LAVA_ID)))
                    seen.add(order.id());
            }
            helper.assertTrue(seen.size() <= 1, "one lava order in all: " + seen);
        }));
        AtomicReference<UUID> orderId = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    keepLava(aisle, 0, 2000L);
                })
                .thenWaitUntil(() -> helper.assertFalse(lavaOrders(aisle).isEmpty(), "the lava row orders"))
                .thenExecute(() -> orderId.set(onlyLavaOrder(helper, aisle).id()))
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, FluidResultOrderGameTests.STATION,
                        2, census))
                .thenWaitUntil(() -> lavaState(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    reloadController(helper, aisle);
                    ProductionOrder<ItemKey, RackPosition> read = onlyLavaOrder(helper, aisle);
                    helper.assertValueEqual(read.id(), orderId.get(), "the same order");
                    helper.assertTrue(read.isRestock(), "still a restock order");
                    helper.assertValueEqual(read.produced(), 0L, "nothing produced yet");
                    FluidResultOrderGameTests.fillIntake(helper, aisle, 2000, census);
                })
                .thenWaitUntil(() -> lavaState(helper, aisle, ProductionOrderState.COMPLETE))
                .thenExecute(() -> {
                    helper.assertValueEqual(onlyLavaOrder(helper, aisle).produced(), 2000L, "2000 mB credited");
                    reloadController(helper, aisle);
                })
                .thenExecuteAfter(40, () -> {
                    helper.assertValueEqual(FluidResultOrderGameTests.bay(helper, aisle).millibuckets(), 2000,
                            "the bay holds the lava once");
                    lavaOrders(aisle).forEach(order -> helper.assertValueEqual(order.produced(), 2000L,
                            "nothing credited again"));
                    helper.assertValueEqual(seen.size(), 1, "one lava order in all");
                })
                .thenSucceed();
    }

    /**
     * A lost fluid restock batch stops lava as a rule-born pause (D8): the lava row orders 2000 mB, the machine takes
     * the two magma, the order is cancelled. The pause is rule-born, the row reads paused with the two lost magma, the
     * aisle counts one stopped product (P15; a player-born water stop added beside it does not count), nothing is
     * ordered for three intervals, and the row's resume click lifts the stop, after which the row orders again.
     * <p>
     * <b>Teeth:</b> let {@code resumeRule} ask the item rules for a FLUID row (the placeholder governs nothing): the
     * click lifts nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void lostFluidRestockBatchPausesAndResumes(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        pausedLava(helper, aisle)
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    StockKeeperScreenState.RowView row = lavaRow(aisle);
                    helper.assertValueEqual(row.unrecovered(), 2L, "the two magma are lost");
                    helper.assertValueEqual(controller.pausedStockRuleCount(), 1, "one stopped product");
                    controller.pauseFluidProductionForTest(WATER_ID, StockRulePause.Cause.ORDER_CANCELLED);
                    helper.assertValueEqual(controller.pausedStockRuleCount(), 1,
                            "a player-born stop is not a rule's");
                })
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(openLavaOrders(aisle), 0L, "nothing ordered while paused");
                    helper.assertTrue(lavaRow(aisle).status().isPaused(), "still paused");
                    StockKeeperRules.Edit edit = keeper.editRule(0, StockKeeperRules.FIELD_RESUME, null, 0L);
                    helper.assertTrue(edit.changed() && edit.resumed(), "the row's click resumes it");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "lifted");
                    helper.assertValueEqual(aisle.controller().pausedStockRuleCount(), 0, "no stopped product");
                    helper.assertTrue(aisle.controller().fluidProductionPause(WATER_ID).isPresent(),
                            "the water stop is not touched");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(openLavaOrders(aisle), 1L, "the row orders again"))
                .thenSucceed();
    }

    /**
     * A rule-born fluid pause with no item row anywhere: the pass stays alive (builder check 6), the row still reads
     * paused after three intervals, and deleting the row forgets the pause at once; a player-born stop of another
     * fluid stays.
     * <p>
     * <b>Teeth:</b> let {@code pruneStockPauses} return early while {@code stockPauses} is empty: the lava stop outlives
     * its row.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void fluidRestockPauseIsPrunedWithItsRow(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        pausedLava(helper, aisle)
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.stockRulePause(FluidResultOrderGameTests.LAVA_BUCKET).isEmpty(),
                            "no item stop");
                    controller.pauseFluidProductionForTest(WATER_ID, StockRulePause.Cause.ORDER_CANCELLED);
                })
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() * 3)
                .thenExecute(() -> {
                    helper.assertTrue(lavaRow(aisle).status().isPaused(), "the row still reads paused");
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA), RestockOutcome.PAUSED,
                            "and its outcome says so");
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, null, 0L);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(),
                        "the lava stop went with its row"))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.controller().fluidProductionPause(WATER_ID).isPresent(),
                            "a player-born stop stays");
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA),
                            RestockOutcome.NOT_GOVERNING, "no outcome is left for lava");
                })
                .thenSucceed();
    }

    /** A rule-born fluid pause is saved and loaded with its cause, and the row reads paused again after the load. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void fluidRestockPauseSurvivesAReload(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        pausedLava(helper, aisle)
                .thenExecute(() -> reloadController(helper, aisle))
                .thenExecute(() -> {
                    StockRulePause pause = aisle.controller().fluidProductionPause(LAVA_ID).orElse(null);
                    helper.assertTrue(pause != null, "the lava stop survived the load");
                    helper.assertValueEqual(pause.cause(), StockRulePause.Cause.CANCELLED, "with its cause");
                    helper.assertValueEqual(pause.unrecovered(), 2L, "and its loss");
                })
                .thenWaitUntil(() -> helper.assertTrue(lavaRow(aisle).status().isPaused(), "the row reads paused"))
                .thenExecute(() -> {
                    helper.assertValueEqual(lavaRow(aisle).restock(), RestockOutcome.PAUSED, "paused outcome");
                    helper.assertValueEqual(openLavaOrders(aisle), 0L, "nothing ordered");
                })
                .thenSucceed();
    }

    /**
     * Editing a paused FLUID row's minimum lifts its rule-born stop, as for an item row (builder check 11); a
     * player-born lava stop is not lifted by an edit, the row still reads paused, and its resume click lifts it.
     * <p>
     * <b>Teeth:</b> drop the fluid branch of {@code editRule}: the edit lifts nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void editingAPausedFluidRowLiftsItsPause(GameTestHelper helper) {
        AisleFixture aisle = lavaWarehouse(helper, true, false);
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        pausedLava(helper, aisle)
                .thenExecute(() -> {
                    StockKeeperRules.Edit edit = keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 3000L);
                    helper.assertTrue(edit.changed(), "the minimum changed");
                    helper.assertTrue(edit.resumed(), "the edit lifted the rule-born stop");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "lifted");
                    // At once, before a pass could order: a player's stop of the same fluid.
                    aisle.controller().pauseFluidProductionForTest(LAVA_ID, StockRulePause.Cause.ORDER_CANCELLED);
                })
                .thenWaitUntil(() -> helper.assertTrue(lavaRow(aisle).status().isPaused(), "paused again"))
                .thenExecute(() -> {
                    StockKeeperRules.Edit edit = keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 4000L);
                    helper.assertTrue(edit.changed(), "the minimum changed");
                    helper.assertFalse(edit.resumed(), "an edit does not lift a player's stop");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isPresent(), "still stopped");
                })
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() + 1)
                .thenExecute(() -> {
                    helper.assertTrue(lavaRow(aisle).status().isPaused(), "the row still reads paused");
                    StockKeeperRules.Edit edit = keeper.editRule(0, StockKeeperRules.FIELD_RESUME, null, 0L);
                    helper.assertTrue(edit.resumed(), "the resume click lifts it");
                    helper.assertTrue(aisle.controller().fluidProductionPause(LAVA_ID).isEmpty(), "lifted");
                })
                .thenSucceed();
    }

    /**
     * The lava row orders 2000 mB, the machine takes the two magma, and the order is cancelled at the station: a
     * rule-born lava stop, and the row reads paused.
     */
    private static GameTestSequence pausedLava(GameTestHelper helper, AisleFixture aisle) {
        return helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(() -> keepLava(aisle, 0, 2000L))
                .thenWaitUntil(() -> helper.assertFalse(lavaOrders(aisle).isEmpty(), "the lava row orders"))
                .thenWaitUntil(() -> FluidResultOrderGameTests.takeMagma(helper, aisle, FluidResultOrderGameTests.STATION,
                        2, null))
                .thenWaitUntil(() -> lavaState(helper, aisle, ProductionOrderState.WAITING_FOR_RESULT))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    ProductionOrder<ItemKey, RackPosition> order = onlyLavaOrder(helper, aisle);
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertTrue(controller.cancelProductionOrder(order.id()).isPresent(), "cancelled");
                    StockRulePause pause = controller.fluidProductionPause(LAVA_ID).orElse(null);
                    helper.assertTrue(pause != null, "the lava is stopped");
                    helper.assertTrue(pause.cause().isRuleBorn(), "by the rule's own order");
                })
                .thenWaitUntil(() -> helper.assertTrue(lavaRow(aisle).status().isPaused(), "the row reads paused"));
    }

    private static long openLavaOrders(AisleFixture aisle) {
        return aisle.controller().openProductionOrders().stream().filter(order -> order.makes(Made.fluid(LAVA_ID)))
                .count();
    }

    // --- fluid row helpers ----------------------------------------------------------------------------------------

    private static AisleFixture lavaWarehouse(GameTestHelper helper, boolean tank, boolean itemStation) {
        return lavaWarehouse(helper, tank, itemStation, false);
    }

    /**
     * {@link FluidResultOrderGameTests#warehouse} (the lava station, the intake, 4 magma, an empty copper lava bay) with
     * the keeper at its left 5, the item station at right 3 when {@code itemStation}, and an empty copper bay instead
     * of the spare chest at left 4 when {@code waterBay}.
     */
    private static AisleFixture lavaWarehouse(GameTestHelper helper, boolean tank, boolean itemStation,
            boolean waterBay) {
        AisleFixture aisle = new AisleFixture(helper, 3, 6);
        helper.setBlock(aisle.rackPos(FluidResultOrderGameTests.LAVA_BAY), copperBay(aisle,
                FluidResultOrderGameTests.LAVA_BAY));
        if (waterBay)
            helper.setBlock(aisle.rackPos(FluidResultOrderGameTests.SPARE_CHEST), copperBay(aisle,
                    FluidResultOrderGameTests.SPARE_CHEST));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
        aisle.storage(FluidResultOrderGameTests.MAGMA_CHEST, MAGMA.toStack(4));
        aisle.storage(FluidResultOrderGameTests.IRON_CHEST, FluidResultOrderGameTests.IRON.toStack(16));
        if (!waterBay)
            aisle.storage(FluidResultOrderGameTests.SPARE_CHEST);
        aisle.input(FluidResultOrderGameTests.INPUT);
        aisle.output(FluidResultOrderGameTests.OUTPUT);
        aisle.production(FluidResultOrderGameTests.STATION);
        aisle.fluidIntake(FluidResultOrderGameTests.INTAKE);
        if (itemStation)
            aisle.production(FluidResultOrderGameTests.ITEM_STATION);
        aisle.stockKeeper(FluidResultOrderGameTests.KEEPER);
        WarehouseProductionBlockEntity station = aisle.productionAt(FluidResultOrderGameTests.STATION);
        helper.assertTrue(station.setPatternEntry(0, 0, MAGMA, 1), "one magma block");
        helper.assertValueEqual(station.editFluidResult(0, Optional.of(new FluidCell(LAVA_ID, 1000))),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "makes 1000 mB of lava");
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    private static BlockState copperBay(AisleFixture aisle, RackPosition rack) {
        return WareworksBlocks.FLUID_BAY_COPPER.getDefaultState().setValue(FluidBayBlock.FACING,
                aisle.sideDirection(rack));
    }

    /** One iron ingot makes one cobblestone at the item station. */
    private static void cobblePattern(GameTestHelper helper, AisleFixture aisle) {
        WarehouseProductionBlockEntity items = aisle.productionAt(FluidResultOrderGameTests.ITEM_STATION);
        helper.assertTrue(items.setPatternEntry(0, 0, FluidResultOrderGameTests.IRON, 1), "one iron");
        helper.assertTrue(items.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, FluidResultOrderGameTests.COBBLE,
                1), "makes cobblestone");
    }

    /** A FLUID row of lava: the lava bucket's row counts millibuckets from the start. */
    private static void keepLava(AisleFixture aisle, int row, long minimumMb) {
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        keeper.editRule(row, StockKeeperRules.FIELD_ITEM, FluidResultOrderGameTests.LAVA_BUCKET, 0L);
        keeper.editRule(row, StockKeeperRules.FIELD_MINIMUM, null, minimumMb);
    }

    private static void keepItem(AisleFixture aisle, int row, ItemKey key, long minimum) {
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER);
        keeper.editRule(row, StockKeeperRules.FIELD_ITEM, key, 0L);
        keeper.editRule(row, StockKeeperRules.FIELD_MINIMUM, null, minimum);
    }

    /** Sets the rule after {@code before} and requires the lava row to read {@code blocked} for three intervals. */
    private static void blockedLavaRow(GameTestHelper helper, AisleFixture aisle, RestockOutcome blocked,
            Runnable before) {
        helper.startSequence()
                .thenWaitUntil(() -> FluidResultOrderGameTests.ready(helper, aisle))
                .thenExecute(before)
                .thenExecute(() -> keepLava(aisle, 0, 1000L))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA), blocked,
                        "the lava row"))
                .thenIdle(WareworksConfig.stockRuleIntervalTicks() * 3)
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidRestockOutcomeOf(LAVA), blocked, "and stays so");
                    helper.assertTrue(aisle.controller().productionOrders().isEmpty(), "nothing is ordered");
                })
                .thenSucceed();
    }

    private static void lavaIndexed(GameTestHelper helper, AisleFixture aisle, long mb) {
        helper.assertValueEqual(aisle.controller().fluidStockIndex().count(LAVA), mb, "the lava is indexed");
    }

    private static void assertLavaWaiting(GameTestHelper helper, AisleFixture aisle, RestockOutcome outcome,
            ItemKey missing) {
        WarehouseControllerBlockEntity controller = aisle.controller();
        helper.assertValueEqual(controller.fluidRestockOutcomeOf(LAVA), outcome, "the lava row waits");
        helper.assertValueEqual(controller.fluidRestockMissing(LAVA), Optional.of(missing), "naming " + missing);
    }

    /** Fails the test as soon as more than one lava order is open. */
    private static void oneLavaOrderAtMost(GameTestHelper helper, AisleFixture aisle) {
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> {
            long open = controller.openProductionOrders().stream().filter(order -> order.makes(Made.fluid(LAVA_ID)))
                    .count();
            helper.assertTrue(open <= 1L, "never more than one open lava order: " + open);
        }));
    }

    private static List<ProductionOrder<ItemKey, RackPosition>> lavaOrders(AisleFixture aisle) {
        return aisle.controller().productionOrders().stream().filter(order -> order.makes(Made.fluid(LAVA_ID)))
                .toList();
    }

    private static ProductionOrder<ItemKey, RackPosition> onlyLavaOrder(GameTestHelper helper, AisleFixture aisle) {
        List<ProductionOrder<ItemKey, RackPosition>> orders = lavaOrders(aisle);
        helper.assertValueEqual(orders.size(), 1, "exactly one lava order");
        return orders.getFirst();
    }

    private static void lavaState(GameTestHelper helper, AisleFixture aisle, ProductionOrderState expected) {
        helper.assertValueEqual(onlyLavaOrder(helper, aisle).state(), expected, "the lava order's state");
    }

    /** Row 0 of the lava keeper, as its screen shows it. */
    private static StockKeeperScreenState.RowView lavaRow(AisleFixture aisle) {
        return aisle.stockKeeperAt(FluidResultOrderGameTests.KEEPER)
                .screenState(StockRuleAdjustment.NONE, StockKeeperScreenState.NO_ROW).rows().get(0);
    }

    /** A lava make order at {@code station} made by hand, magma delivered, waiting for its {@code mb}; no restock. */
    private static ProductionOrder<ItemKey, RackPosition> handLavaOrder(RackPosition station, int mb) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), MAGMA, 1, 1));
        return new ProductionOrder<ItemKey, RackPosition>(UUID.randomUUID(), station, null, mb, lines,
                ProductionOrderState.WAITING_FOR_RESULT, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.empty(), 0, Optional.of(LAVA_ID));
    }

    /** Saves the controller and puts a fresh copy loaded from that tag in its place. */
    private static void reloadController(GameTestHelper helper, AisleFixture aisle) {
        WarehouseControllerBlockEntity live = aisle.controller();
        CompoundTag tag = live.saveWithFullMetadata(helper.getLevel().registryAccess());
        BlockEntity loaded = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag,
                helper.getLevel().registryAccess());
        if (!(loaded instanceof WarehouseControllerBlockEntity)) {
            helper.fail("a saved controller must load again as one");
            return;
        }
        helper.getLevel().setBlockEntity(loaded);
        helper.assertTrue(aisle.controller() != live, "the controller was replaced");
    }

    /**
     * {@link CraneTankPlanGameTests#warehouse} (the mud station, dirt, 16 empty buckets, an empty copper bay) with a
     * keeper at its free left 4.
     */
    private static AisleFixture mudWarehouse(GameTestHelper helper, boolean tank) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, tank);
        aisle.stockKeeper(MUD_KEEPER);
        return aisle;
    }

    private static void waterIn(GameTestHelper helper, AisleFixture aisle) {
        CraneTankPlanGameTests.fill(helper, CraneTankPlanGameTests.bayAt(helper, aisle,
                CraneTankPlanGameTests.BAY_RACK), Fluids.WATER, 8000);
    }

    private static void waterIndexed(GameTestHelper helper, AisleFixture aisle) {
        helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L, "the water is indexed");
    }

    /** Row {@code row} of the mud keeper keeps {@code minimum} of {@code key}, in the unit the key starts in. */
    private static void keep(AisleFixture aisle, int row, ItemKey key, long minimum) {
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(MUD_KEEPER);
        keeper.editRule(row, StockKeeperRules.FIELD_ITEM, key, 0L);
        keeper.editRule(row, StockKeeperRules.FIELD_MINIMUM, null, minimum);
    }

    private static void assertWaiting(GameTestHelper helper, AisleFixture aisle, ItemKey key, RestockOutcome outcome,
            ItemKey missing) {
        WarehouseControllerBlockEntity controller = aisle.controller();
        helper.assertValueEqual(controller.restockOutcomeOf(key), outcome, key + " waits");
        helper.assertValueEqual(controller.restockMissingIngredient(key), Optional.of(missing), "naming " + missing);
    }

    private static int extract(IItemHandler handler, ItemKey key, int count) {
        int taken = 0;
        for (int slot = 0; slot < handler.getSlots() && taken < count; slot++) {
            if (!key.matches(handler.getStackInSlot(slot)))
                continue;
            taken += handler.extractItem(slot, count - taken, false).getCount();
        }
        return taken;
    }

    private static StockRuleEvaluation<ItemKey> row(GameTestHelper helper, AisleFixture aisle, RackPosition keeper,
            int index) {
        List<StockRuleEvaluation<ItemKey>> views = aisle.controller().stockRuleViewsAt(aisle.absoluteRackPos(keeper));
        helper.assertTrue(views.size() > index, "the keeper's row " + index + " is judged: " + views);
        return views.get(index);
    }

    private static StockRuleEvaluation<ItemKey> row(GameTestHelper helper, AisleFixture aisle, int index) {
        List<StockRuleEvaluation<ItemKey>> views = aisle.controller().stockRuleViewsAt(
                aisle.absoluteRackPos(FluidResultOrderGameTests.KEEPER));
        helper.assertTrue(views.size() > index, "the keeper's row " + index + " is judged: " + views);
        return views.get(index);
    }
}
