package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.List;
import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRuleStatus;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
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

    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);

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

    private static StockRuleEvaluation<ItemKey> row(GameTestHelper helper, AisleFixture aisle, int index) {
        List<StockRuleEvaluation<ItemKey>> views = aisle.controller().stockRuleViewsAt(
                aisle.absoluteRackPos(FluidResultOrderGameTests.KEEPER));
        helper.assertTrue(views.size() > index, "the keeper's row " + index + " is judged: " + views);
        return views.get(index);
    }
}
