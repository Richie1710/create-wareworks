package dev.wareworks.gametest;

import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.BAY;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.FAR_BAY;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.KEEPER;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.OUTPUT;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.TIMEOUT_TICKS;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.bayAt;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.carrying;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.delivered;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.fillBay;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.indexed;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.output;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.pulse;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.ready;
import static dev.wareworks.gametest.FluidOutputDeliveryGameTests.warehouse;
import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneTankContent;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.FluidOutputFilterBehaviour;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.Clearable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the fluid output's <b>stock tank</b> and of <b>reclaim trips</b> (issue #77, ADR-094, Task 7). A Crane
 * Fluid Tank clicked on an output is fitted as its stock tank (once; a filled tank must match the filter, and without a
 * filter it sets it), also through the filter slot; the crane keeps the stock full, and a pulse is served from it at
 * once. A wrench takes the tank out with its stock, a break drops it, a schematic never carries it. After a filter
 * change (or a cleared filter) the old fluid goes back into a bay by {@code TANK_RECLAIM} trips, whatever a stock
 * keeper's maximum says, before any trip of the new fluid; a reclaim planned before the filter was set back picks
 * nothing, and one with no bay to go to waits with {@code WAREHOUSE_FULL}.
 * <p>
 * The aisle tests use the layout of {@link FluidOutputDeliveryGameTests} (output at rack 3 level 1 on the right, a
 * copper water bay at 1 on the left, a lava bay at 5 on the left where needed) and watch both censuses on every tick.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidOutputStockGameTests {
    private static final BlockPos LONE = new BlockPos(3, BASE_Y, 3);
    private static final BlockPos STAND = new BlockPos(3, BASE_Y, 5);
    private static final BlockPos PRINTED = new BlockPos(1, BASE_Y, 1);
    private static final RackPosition SECOND_BAY = new RackPosition(2, 0, Side.LEFT);
    private static final int RETRY_TICKS = 100;
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final ItemKey LAVA_BUCKET = ItemKey.of(Items.LAVA_BUCKET);

    private FluidOutputStockGameTests() {
    }

    // --- fitting, taking out, breaking ------------------------------------------------------------------------------

    /**
     * A real click with a Crane Fluid Tank on the output fits it as the stock tank and uses up the item; a second tank
     * is refused and kept. The crane then fills the stock with 4000 mB of water within 600 ticks.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankFitsOnceAndFillsTheStock(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        AtomicLong fitted = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    FluidOutputBlockEntity output = output(aisle);
                    ClickingPlayer player = behind(helper, aisle);
                    player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_FLUID_TANK.asStack(2));
                    InteractionResult first = click(helper, player, backHit(output));
                    helper.assertTrue(first.consumesAction(), "the tank is fitted: " + first);
                    helper.assertTrue(output.stockFitted(), "the output has a stock tank");
                    helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "one tank was used up");
                    census.item(ItemKey.of(output.fittedTankItem()), 1);
                    InteractionResult second = click(helper, player, backHit(output));
                    helper.assertTrue(second == InteractionResult.FAIL, "a second tank is refused: " + second);
                    helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "and kept");
                    helper.assertTrue(player.toldKeys().contains(
                            WareworksLang.key(WareworksLang.FLUID_OUTPUT_TANK_ALREADY_FITTED)),
                            "the player is told why: " + player.toldKeys());
                    fitted.set(helper.getTick());
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(output(aisle).stock().millibuckets(), 4000, "the stock is full");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty() && aisle.dock().tank().isEmpty(),
                            "the crane is idle with an empty tank");
                })
                .thenExecute(() -> {
                    long took = helper.getTick() - fitted.get();
                    helper.assertTrue(took <= 600, "filled within 600 ticks, took " + took);
                    helper.assertValueEqual(output(aisle).stock().fluid(), Optional.of(WATER), "with water");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 4000, "out of the bay");
                })
                .thenSucceed();
    }

    /**
     * A full stock of 4000 mB serves a pulse of 1000 in the same tick: nothing is pending and no delivery is needed for
     * it. The crane then refills the stock by exactly 1000.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseIsServedFromTheStockAtOnce(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        AtomicLong deliversBefore = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    fitFilled(helper, output(aisle), census, WATER, 4000);
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(delivers.count(), 0, "a full stock wants nothing: " + delivers.all());
                    pulse(aisle);
                    helper.assertValueEqual(output.released().millibuckets(), 1000, "released at once");
                    helper.assertValueEqual(output.stock().millibuckets(), 3000, "out of the stock");
                    helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(aisle.controller().pourLedger().owedFluid(WATER), 0L, "nothing owed");
                    deliversBefore.set(delivers.count());
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(output(aisle).stock().millibuckets(), 4000, "the stock is full again");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty() && aisle.dock().tank().isEmpty(),
                            "the crane is idle with an empty tank");
                })
                .thenExecute(() -> {
                    int total = 0;
                    for (TransportJob<ItemKey, RackPosition> job : delivers.all())
                        total += job.plannedAmount();
                    helper.assertValueEqual(total, 1000, "one refill of 1000 mB: " + delivers.all());
                    helper.assertValueEqual(deliversBefore.get(), 0L, "no delivery for the pulse itself");
                    helper.assertValueEqual(output(aisle).released().millibuckets(), 1000, "released unchanged");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "the bay lost 1000");
                })
                .thenSucceed();
    }

    /** Filter water, a tank holding 500 mB of lava: refused in the action bar, the hand keeps the tank and its lava. */
    @GameTest(template = EMPTY_7X5X7)
    public static void filledTankWithAnotherFluidIsRefused(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        ItemStack tank = CraneFluidTankItem.withContent(Optional.of(LAVA), 500);
        player.setItemInHand(InteractionHand.MAIN_HAND, tank);
        Map<ItemKey, Long> items = ItemCensus.take(helper, player);
        InteractionResult result = click(helper, player, backHit(output));
        helper.assertTrue(result == InteractionResult.FAIL, "refused: " + result);
        helper.assertFalse(output.stockFitted(), "nothing is fitted");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the hand keeps the tank");
        helper.assertValueEqual(CraneFluidTankItem.content(player.getMainHandItem()).map(CraneTankContent::millibuckets),
                Optional.of(500), "with its lava");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.FLUID_OUTPUT_TANK_WRONG_FLUID)),
                "the player is told why: " + player.toldKeys());
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "the filter stays water");
        ItemCensus.assertEquals(helper, items, "after the refusal", player);
        helper.succeed();
    }

    /** No filter, a tank holding 1500 mB of water: fitted, the filter becomes water, the stock holds the 1500. */
    @GameTest(template = EMPTY_7X5X7)
    public static void filledTankWithoutFilterSetsTheFilter(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, CraneFluidTankItem.withContent(Optional.of(WATER), 1500));
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, ItemCensus.take(helper, player));
        InteractionResult result = click(helper, player, backHit(output));
        helper.assertTrue(result.consumesAction(), "fitted: " + result);
        helper.assertTrue(output.stockFitted(), "the output has a stock tank");
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "the tank's fluid set the filter");
        helper.assertValueEqual(output.stock().fluid(), Optional.of(WATER), "the stock holds water");
        helper.assertValueEqual(output.stock().millibuckets(), 1500, "1500 mB of it");
        helper.assertTrue(player.getMainHandItem().isEmpty(), "the hand is empty");
        helper.assertTrue(CraneFluidTankItem.content(output.fittedTankItem()).isEmpty(),
                "the fitted item keeps nothing itself");
        helper.assertFalse(output.needsReclaim(), "nothing must go back");
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "the fluid census is unchanged");
        helper.succeed();
    }

    /**
     * A click on the filter slot with a lava bucket sets the filter (the hit is the slot's); the same hit with a Crane
     * Fluid Tank in hand fits the tank and leaves the filter alone, because the slot lets the tank through.
     * <p>
     * Since the slot has a hold board (issue #84), Create cancels a real player's click on the server and leaves the short
     * click to the client's release, whose {@code ValueSettingsPacket} calls {@code onShortInteract} on the server: the
     * bucket half therefore checks that the server click is taken, that the hit is the slot's ({@code testHit}), and then
     * runs that packet's server side. The tank half stays a real server click: {@code bypassesInput} is asked before the
     * board.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankClickOnTheFilterSlotFitsTheTank(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        BlockHitResult slot = filterSlotHit(output);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
        InteractionResult bucket = click(helper, player, slot);
        helper.assertTrue(bucket.consumesAction(), "the bucket click answers: " + bucket);
        FluidOutputFilterBehaviour filter = output.filterBehaviour();
        ((ValueBoxTransform.Sided) filter.getSlotPositioning()).fromSide(slot.getDirection());
        helper.assertTrue(filter.testHit(slot.getLocation()), "the hit is on the filter slot");
        filter.onShortInteract(player, InteractionHand.MAIN_HAND, slot.getDirection(), slot);
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the release sets the filter");
        helper.assertFalse(output.stockFitted(), "no tank yet");
        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_FLUID_TANK.asStack());
        InteractionResult tank = click(helper, player, slot);
        helper.assertTrue(tank.consumesAction(), "the tank click answers: " + tank);
        helper.assertTrue(output.stockFitted(), "the tank is fitted");
        helper.assertTrue(player.getMainHandItem().isEmpty(), "out of the hand");
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the filter is unchanged");
        helper.assertFalse(WareworksItems.CRANE_FLUID_TANK.isIn(output.filterBehaviour().getFilter()),
                "the tank did not become the filter");
        helper.succeed();
    }

    /** A wrench takes the stock tank out as one item keeping its 2500 mB of water; both censuses stay the same. */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchTakesTheTankWithItsStock(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        helper.assertTrue(output.fitTank(CraneFluidTankItem.withContent(Optional.of(WATER), 2500), null)
                .consumesAction(), "fitted with 2500 mB");
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        Map<ItemKey, Long> items = ItemCensus.take(helper, player);
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, items);
        Direction facing = output.getBlockState().getValue(FluidOutputBlock.FACING);
        UUID demand = output.demandId();
        InteractionResult result = click(helper, player, topHit(output));
        helper.assertTrue(result.consumesAction(), "the wrench answers: " + result);
        helper.assertFalse(output.stockFitted(), "the tank came out");
        helper.assertTrue(output.stock().isEmpty(), "with the stock");
        helper.assertValueEqual(output.getBlockState().getValue(FluidOutputBlock.FACING), facing, "no turn");
        helper.assertFalse(output.demandId().equals(demand), "the output now orders under a new demand id");
        ItemStack taken = ItemStack.EMPTY;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            if (WareworksItems.CRANE_FLUID_TANK.isIn(player.getInventory().getItem(slot)))
                taken = player.getInventory().getItem(slot);
        helper.assertValueEqual(CraneFluidTankItem.content(taken).flatMap(CraneTankContent::fluidKey),
                Optional.of(WATER), "the item keeps water");
        helper.assertValueEqual(CraneFluidTankItem.content(taken).map(CraneTankContent::millibuckets),
                Optional.of(2500), "2500 mB of it");
        // The plain fitted tank became the player's tank keeping the water: one item for one, the water inside it.
        ItemCensus.change(items, ItemKey.of(WareworksItems.CRANE_FLUID_TANK.asStack()), -1);
        ItemCensus.change(items, ItemKey.of(taken), 1);
        ItemCensus.assertEquals(helper, items, "after the wrench", player);
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "the fluid census is unchanged");
        helper.succeed();
    }

    /**
     * Breaking an output with a stock tank of 2500 mB drops the tank as one item keeping the water: the item census
     * swaps the plain fitted tank for the filled one, and the fluid census is unchanged.
     */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void breakingDropsTheTankWithItsStock(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.fitTank(CraneFluidTankItem.withContent(Optional.of(WATER), 2500), null);
        Map<ItemKey, Long> items = ItemCensus.take(helper);
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, items);
        ItemKey plain = ItemKey.of(output.fittedTankItem());
        helper.assertTrue(helper.getLevel().destroyBlock(helper.absolutePos(LONE), false), "the output is broken");
        helper.runAfterDelay(2, () -> {
            ItemCensus.change(items, plain, -1);
            ItemCensus.change(items, ItemKey.of(CraneFluidTankItem.withContent(Optional.of(WATER), 2500)), 1);
            ItemCensus.assertEquals(helper, items, "the tank dropped with its water");
            helper.assertValueEqual(FluidCensus.take(helper), fluid, "the fluid census is unchanged");
            helper.succeed();
        });
    }

    /**
     * The filter went from water to lava while the stock still holds 3000 mB of water (a reclaim is due), and a
     * protection mod cancels the break of a sneaking wrench: the tank goes back in with its water although a fit of
     * that tank would be refused, nothing reaches the player, and both censuses are unchanged.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void cancelledSneakWrenchKeepsTheTankWithOldStock(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        helper.assertTrue(output.fitTank(CraneFluidTankItem.withContent(Optional.of(WATER), 3000), null)
                .consumesAction(), "fitted with 3000 mB of water");
        output.filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
        helper.assertTrue(output.needsReclaim(), "the water must go back");
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        Map<ItemKey, Long> items = ItemCensus.take(helper, player);
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, items);
        BlockPos protectedPos = output.getBlockPos();
        Consumer<BlockEvent.BreakEvent> claim = event -> {
            if (event.getPos().equals(protectedPos))
                event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.BreakEvent.class, claim);
        InteractionResult result;
        try {
            result = click(helper, player, topHit(output));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertTrue(result.consumesAction(), "the wrench answers: " + result);
        helper.assertBlockPresent(WareworksBlocks.FLUID_OUTPUT.get(), LONE);
        helper.assertTrue(helper.getLevel().getBlockEntity(protectedPos) == output, "the same output stands");
        helper.assertTrue(output.stockFitted(), "the tank is back in");
        helper.assertValueEqual(output.stock().fluid(), Optional.of(WATER), "the stock holds the old water");
        helper.assertValueEqual(output.stock().millibuckets(), 3000, "all 3000 mB of it");
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the filter stays lava");
        helper.assertTrue(output.needsReclaim(), "the water still waits for its reclaim");
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++)
            helper.assertFalse(WareworksItems.CRANE_FLUID_TANK.isIn(player.getInventory().getItem(slot)),
                    "the player got no tank");
        ItemCensus.assertEquals(helper, items, "after the cancelled break", player);
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "the fluid census is unchanged");
        helper.succeed();
    }

    /**
     * No filter, 1000 mB of water in the released tank; a lava tank of 4000 mB is fitted (the filter becomes lava) and
     * a pulse comes while the water waits for its reclaim. The reclaim's last drain serves the pulse from the stock at
     * once: 1000 mB of lava in the released tank, nothing pending, 3000 left in the stock, no fluid made or lost.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void pulseDuringReclaimIsServedWhenTheReclaimEnds(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        output.released().set(Optional.of(WATER), 1000);
        helper.assertTrue(output.fitTank(CraneFluidTankItem.withContent(Optional.of(LAVA), 4000), null)
                .consumesAction(), "fitted with 4000 mB of lava");
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the tank set the filter");
        helper.assertTrue(output.needsReclaim(), "the water must go back");
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.pendingMb(), 1000, "the pulse is counted");
        helper.assertValueEqual(output.released().fluid(), Optional.of(WATER), "nothing moves during the reclaim");
        helper.assertValueEqual(output.craneDrain(WATER, 600, false), 600, "a first reclaim drain");
        helper.assertValueEqual(output.pendingMb(), 1000, "still pending while water is left");
        helper.assertValueEqual(output.craneDrain(WATER, 1000, false), 400, "the last reclaim drain");
        helper.assertFalse(output.needsReclaim(), "the reclaim is over");
        helper.assertValueEqual(output.released().fluid(), Optional.of(LAVA), "the pulse was served from the stock");
        helper.assertValueEqual(output.released().millibuckets(), 1000, "all 1000 mB of it");
        helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
        helper.assertValueEqual(output.stock().millibuckets(), 3000, "3000 mB of lava left in the stock");
        helper.succeed();
    }

    /**
     * A schematic of a fitted output carries neither the tank nor any fluid, asks the cannon for no tank, and a print
     * onto an empty position gives an output without a stock tank.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicCarriesNoTank(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, LONE);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.fitTank(CraneFluidTankItem.withContent(Optional.of(WATER), 2500), null);
        CompoundTag safe = new CompoundTag();
        output.writeSafe(safe, registries);
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.FITTED_TANK_TAG), "no fitted tank in the schematic");
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.STOCK_TANK_TAG), "no stock");
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.RELEASED_TANK_TAG), "no released fluid");
        CompoundTag full = output.saveWithFullMetadata(registries);
        helper.assertTrue(full.contains(FluidOutputBlockEntity.FITTED_TANK_TAG), "a full save keeps the tank");
        for (ItemRequirement.StackRequirement required : output.getRequiredItems(output.getBlockState())
                .getRequiredItems())
            helper.assertFalse(WareworksItems.CRANE_FLUID_TANK.isIn(required.stack), "the cannon is asked for no tank");
        FluidOutputBlockEntity printed = place(helper, PRINTED);
        printed.loadWithComponents(safe, registries);
        helper.assertFalse(printed.stockFitted(), "the print has no stock tank");
        helper.assertTrue(printed.stock().isEmpty(), "and no stock");
        helper.assertValueEqual(printed.filterFluid(), Optional.of(WATER), "but the filter");
        helper.succeed();
    }

    // --- the stock in a warehouse -----------------------------------------------------------------------------------

    /**
     * A stock tank with 1000 mB is being refilled (the crane carries the other 3000) when it is wrenched out: the
     * output orders under a new demand id, the crane pours the 3000 back into the bay instead of waiting, and the
     * wrenched item holds the old 1000.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stockTankTakenOutWhileRefilling(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        AtomicReference<UUID> demand = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    fitFilled(helper, output(aisle), census, WATER, 1000);
                    demand.set(output(aisle).demandId());
                })
                .thenWaitUntil(() -> carryingDeliver(helper, aisle, 3000))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    census.item(ItemKey.of(output.fittedTankItem()), -1);
                    ItemStack taken = output.takeTank();
                    // The wrenched item leaves the census box: what it keeps leaves with it.
                    census.fluid(WATER, -1000);
                    helper.assertValueEqual(CraneFluidTankItem.content(taken).map(CraneTankContent::millibuckets),
                            Optional.of(1000), "the item keeps the old stock");
                    helper.assertFalse(output.stockFitted(), "no stock tank");
                    helper.assertFalse(output.demandId().equals(demand.get()), "a new demand id");
                    helper.assertFalse(aisle.controller().hasOpenJobOwner(demand.get()), "the old demand is over");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000, "the 3000 mB came back");
                })
                .thenExecute(() -> {
                    helper.assertTrue(output(aisle).released().isEmpty(), "nothing was poured");
                    helper.assertFalse(aisle.controller().hasFluidOutputWork(), "and nothing is wanted");
                })
                .thenSucceed();
    }

    /**
     * The crane's own tank is taken out before and after the pump of a delivery: the empty trip ends, the carrying
     * trip ends with the 1000 mB lost (one log line), the output's pulse stays pending both times and the next trip
     * serves it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void craneTankRemovedMidDeliver(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        AtomicReference<UUID> first = new AtomicReference<>();
        AtomicReference<UUID> second = new AtomicReference<>();
        AtomicReference<LogCapture> log = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type()
                        == JobType.TANK_DELIVER && !job.picked()).isPresent() && aisle.dock().craneState().phase()
                        == CranePhase.TRAVEL_TO_SOURCE, "the crane drives to the bay"))
                .thenExecute(() -> {
                    first.set(aisle.dock().currentJob().orElseThrow().id());
                    removeCraneTank(aisle, census);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(first.get()::equals).isPresent(), "the empty trip ends"))
                .thenExecuteAfter(20, () -> {
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pulse is still pending");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000, "the bay is untouched");
                    fitCraneTank(aisle, census);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    second.set(aisle.dock().currentJob().orElseThrow().id());
                    log.set(LogCapture.ofInfo());
                    removeCraneTank(aisle, census);
                    census.fluid(WATER, -1000); // the water went with the tank, which nobody was given
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(second.get()::equals).isPresent(), "the carrying trip ends"))
                .thenIdle(5)
                .thenExecute(() -> {
                    List<String> recorded = log.get().closeAndTake();
                    helper.assertTrue(recorded.stream().anyMatch(line -> line.contains("1000 mB")
                            && line.contains("minecraft:water")), "a log line names the lost water: " + recorded);
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pulse is still pending");
                    helper.assertTrue(output(aisle).released().isEmpty(), "nothing was poured");
                    fitCraneTank(aisle, census);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "the next trip served it");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 6000, "two buckets left the bay");
                })
                .thenSucceed();
    }

    // --- reclaims ----------------------------------------------------------------------------------------------------

    /**
     * A water maximum of 1000 mB, already reached by the bay, and an output holding 1500 mB of water whose filter is
     * changed to lava: one reclaim takes all 1500 into the water bay, whatever the maximum says.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void reclaimIgnoresTheKeeperMaximum(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.stockKeeper(KEEPER);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        Jobs reclaims = Jobs.on(helper, aisle, JobType.TANK_RECLAIM);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 1000);
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, ItemKey.of(Items.WATER_BUCKET), 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MAXIMUM, null, 1000L);
                })
                .thenWaitUntil(() -> {
                    indexed(helper, aisle, 1000);
                    helper.assertValueEqual(aisle.controller().fluidKeeperHeadroom(WATER), 0L, "at the maximum");
                })
                .thenExecute(() -> {
                    census.start();
                    holdReleased(output(aisle), census, WATER, 1500);
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                    helper.assertTrue(output(aisle).needsReclaim(), "the water must go back");
                })
                .thenWaitUntil(() -> reclaimed(helper, aisle, BAY, 2500))
                .thenExecute(() -> {
                    helper.assertValueEqual(reclaims.count(), 1, "one reclaim: " + reclaims.all());
                    helper.assertValueEqual(reclaims.all().getFirst().pickedAmount(), 1500, "of all 1500 mB");
                    helper.assertFalse(output(aisle).needsReclaim(), "nothing old is left");
                })
                .thenSucceed();
    }

    /**
     * A reclaim is planned after the filter changed from water to lava; before the crane pumps, the filter is set back
     * to water. The pump finds the output's own filter fluid, takes nothing, the water stays, and a pulse afterwards is
     * delivered as usual.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void staleReclaimPicksNothing(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        AtomicReference<UUID> reclaim = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    holdReleased(output(aisle), census, WATER, 1500);
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type()
                        == JobType.TANK_RECLAIM && !job.picked()).isPresent(), "a reclaim is planned"))
                .thenExecute(() -> {
                    reclaim.set(aisle.dock().currentJob().orElseThrow().id());
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
                    helper.assertFalse(output(aisle).needsReclaim(), "water is wanted again");
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(reclaim.get()::equals).isPresent(), "the stale reclaim ends"))
                .thenExecute(() -> {
                    helper.assertValueEqual(output(aisle).released().millibuckets(), 1500, "the water stays");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000, "nothing reached the bay");
                    pulse(aisle);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 2500))
                .thenExecute(() -> {
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "the pulse is served");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "out of the bay");
                })
                .thenSucceed();
    }

    /**
     * Stock 3000 mB of water, 500 released, and the crane carrying the 1000 mB refill when the filter is set to lava:
     * the carrying crane pours its 1000 back into the water bay, reclaims empty released and stock into it, no lava trip
     * is planned while old water is in the output, the pulses for water are dropped, and then lava comes (a pulse of
     * lava counted during the reclaim, and the stock).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void filterChangeReclaimsThenDeliversTheNewFluid(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, FAR_BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        Jobs reclaims = Jobs.on(helper, aisle, JobType.TANK_RECLAIM);
        AtomicBoolean changed = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!changed.get())
                return;
            FluidOutputBlockEntity output = output(aisle);
            aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_DELIVER && job.key().equals(LAVA_BUCKET))
                    .ifPresent(job -> helper.assertFalse(output.needsReclaim(),
                            "a lava trip while old water is in the output: " + job));
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 4000);
                    CraneTankPlanGameTests.fill(helper, bayAt(helper, aisle, FAR_BAY), Fluids.LAVA, 8000);
                })
                .thenWaitUntil(() -> indexed(helper, aisle, 4000))
                .thenExecute(() -> {
                    census.start();
                    FluidOutputBlockEntity output = output(aisle);
                    fitFilled(helper, output, census, WATER, 3000);
                    holdReleased(output, census, WATER, 500);
                })
                .thenWaitUntil(() -> carryingDeliver(helper, aisle, 1000))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    UUID old = output.demandId();
                    output.filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                    changed.set(true);
                    helper.assertValueEqual(output.pendingMb(), 0, "the water pulses are dropped");
                    helper.assertFalse(aisle.controller().hasOpenJobOwner(old), "the water demand is over");
                    helper.assertTrue(output.needsReclaim(), "the water must go back");
                    pulse(aisle);
                    helper.assertValueEqual(output.pendingMb(), 1000, "a lava pulse waits for the reclaim");
                    helper.assertValueEqual(output.released().millibuckets(), 500, "and moves nothing");
                })
                .thenWaitUntil(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(output.stock().fluid(), Optional.of(LAVA), "lava in the stock");
                    helper.assertValueEqual(output.stock().millibuckets(), 4000, "a full stock");
                    helper.assertValueEqual(output.released().fluid(), Optional.of(LAVA), "lava released");
                    helper.assertValueEqual(output.released().millibuckets(), 1000, "the lava pulse");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty() && aisle.dock().tank().isEmpty(),
                            "the crane is idle with an empty tank");
                })
                .thenExecute(() -> {
                    helper.assertTrue(reclaims.count() >= 1, "reclaimed: " + reclaims.all());
                    int back = 0;
                    for (TransportJob<ItemKey, RackPosition> job : reclaims.all())
                        back += job.pickedAmount();
                    helper.assertValueEqual(back, 3500, "the reclaims took 500 released and 3000 stock");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7500,
                            "the water bay got the refill and the reclaims back");
                    helper.assertValueEqual(bayAt(helper, aisle, FAR_BAY).millibuckets(), 3000, "5000 mB of lava out");
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                })
                .thenSucceed();
    }

    /** A cleared filter: the 1500 mB of water in the released tank go back into the bay, and nothing comes. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void clearingTheFilterReclaims(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    holdReleased(output(aisle), census, WATER, 1500);
                    output(aisle).filterBehaviour().setFilter(ItemStack.EMPTY);
                    helper.assertValueEqual(output(aisle).filterFluid(), Optional.empty(), "no filter");
                    helper.assertTrue(output(aisle).needsReclaim(), "the water must go back");
                })
                .thenWaitUntil(() -> reclaimed(helper, aisle, BAY, 9500))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(output(aisle).released().isEmpty(), "the output is empty");
                    helper.assertValueEqual(delivers.count(), 0, "nothing was delivered: " + delivers.all());
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "and nothing else happens");
                })
                .thenSucceed();
    }

    /**
     * The water bay is full when the filter changes: the output waits with {@code WAREHOUSE_FULL} (its goggles say
     * so), no job is given, and once a second bay stands the reclaim goes there within the retry.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void reclaimWithoutBayRoomWaits(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        FluidOutputDeliveryGameTests.Census census = FluidOutputDeliveryGameTests.Census.watch(helper);
        AtomicLong placed = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, (int) bayAt(helper, aisle, BAY).capacity()))
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().availableFluid(WATER) > 0, "indexed"))
                .thenExecute(() -> {
                    census.start();
                    holdReleased(output(aisle), census, WATER, 1500);
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                        Optional.of(NoJobReason.WAREHOUSE_FULL), "the output waits for a bay"))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().waiting(), Optional.of(NoJobReason.WAREHOUSE_FULL),
                            "its goggles say so");
                })
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job is given");
                    helper.setBlock(aisle.rackPos(SECOND_BAY), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                            .setValue(FluidBayBlock.FACING, aisle.sideDirection(SECOND_BAY)));
                    placed.set(helper.getTick());
                })
                .thenWaitUntil(() -> reclaimed(helper, aisle, SECOND_BAY, 1500))
                .thenExecute(() -> {
                    long waited = helper.getTick() - placed.get();
                    helper.assertTrue(waited <= RETRY_TICKS + 200, "reclaimed after " + waited + " ticks");
                    helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT), Optional.empty(),
                            "the reason is gone");
                })
                .thenSucceed();
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    /** Every job of one type the crane held, latest state by id. */
    private static final class Jobs {
        private final Map<UUID, TransportJob<ItemKey, RackPosition>> jobs = new LinkedHashMap<>();

        static Jobs on(GameTestHelper helper, AisleFixture aisle, JobType type) {
            Jobs jobs = new Jobs();
            helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> aisle.dock().currentJob()
                    .filter(job -> job.type() == type).ifPresent(job -> jobs.jobs.put(job.id(), job))));
            return jobs;
        }

        int count() {
            return jobs.size();
        }

        List<TransportJob<ItemKey, RackPosition>> all() {
            return new ArrayList<>(jobs.values());
        }
    }

    /** Fits a tank keeping {@code mb} of {@code fluid} into {@code output}; the census learns the item and the fluid. */
    private static void fitFilled(GameTestHelper helper, FluidOutputBlockEntity output,
            FluidOutputDeliveryGameTests.Census census, FluidKey fluid, int mb) {
        helper.assertTrue(output.fitTank(CraneFluidTankItem.withContent(Optional.of(fluid), mb), null)
                .consumesAction(), "a tank with " + mb + " mB is fitted");
        census.item(ItemKey.of(output.fittedTankItem()), 1);
        census.fluid(fluid, mb);
    }

    /** Puts {@code mb} of {@code fluid} into the output's released tank; the census learns it. */
    private static void holdReleased(FluidOutputBlockEntity output, FluidOutputDeliveryGameTests.Census census,
            FluidKey fluid, int mb) {
        output.released().set(Optional.of(fluid), mb);
        census.fluid(fluid, mb);
    }

    /** The crane has pumped: it carries {@code mb} on a delivery to the output (a refill or a pulse). */
    private static void carryingDeliver(GameTestHelper helper, AisleFixture aisle, int mb) {
        StackerCraneBlockEntity dock = aisle.dock();
        helper.assertTrue(dock.currentJob().filter(job -> job.type() == JobType.TANK_DELIVER && job.picked()
                && job.heldAmount() == mb).isPresent() && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET,
                "the crane carries " + mb + " mB to the output: " + dock.currentJob());
    }

    /** A reclaim landed: {@code rack} holds {@code mb}, the output holds nothing old, the crane is idle and empty. */
    private static void reclaimed(GameTestHelper helper, AisleFixture aisle, RackPosition rack, int mb) {
        helper.assertValueEqual(bayAt(helper, aisle, rack).millibuckets(), mb, "the bay at " + rack + " holds " + mb);
        helper.assertFalse(output(aisle).needsReclaim(), "nothing old is left in the output");
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
    }

    private static void removeCraneTank(AisleFixture aisle, FluidOutputDeliveryGameTests.Census census) {
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), -1);
        aisle.dock().setFluidTankItem(ItemStack.EMPTY);
    }

    private static void fitCraneTank(AisleFixture aisle, FluidOutputDeliveryGameTests.Census census) {
        aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
    }

    /** A lone output at {@code pos} facing north (its aisle face), so its back is the south face. */
    private static FluidOutputBlockEntity place(GameTestHelper helper, BlockPos pos) {
        Clearable.tryClear(helper.getLevel().getBlockEntity(helper.absolutePos(pos)));
        helper.setBlock(pos, Blocks.AIR);
        helper.setBlock(pos, WareworksBlocks.FLUID_OUTPUT.getDefaultState()
                .setValue(FluidOutputBlock.FACING, Direction.NORTH));
        FluidOutputBlockEntity be = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(helper.getLevel(),
                helper.absolutePos(pos));
        if (be == null)
            throw new AssertionError("no fluid output at " + pos);
        return be;
    }

    /** A player standing right behind the output in the aisle test, on the face away from the aisle. */
    private static ClickingPlayer behind(GameTestHelper helper, AisleFixture aisle) {
        FluidOutputBlockEntity output = output(aisle);
        Direction back = output.getBlockState().getValue(FluidOutputBlock.FACING).getOpposite();
        return ClickingPlayer.in(helper.getLevel(), Vec3.atBottomCenterOf(output.getBlockPos().relative(back)));
    }

    /** A hit on the centre of the output's back face (the face away from the aisle). */
    private static BlockHitResult backHit(FluidOutputBlockEntity output) {
        Direction back = output.getBlockState().getValue(FluidOutputBlock.FACING).getOpposite();
        BlockPos pos = output.getBlockPos();
        return new BlockHitResult(Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(back.getNormal()).scale(0.5)), back,
                pos, false);
    }

    /** A hit on the filter slot of the output's back face: 5.5 px up, centred, on the face. */
    private static BlockHitResult filterSlotHit(FluidOutputBlockEntity output) {
        Direction back = output.getBlockState().getValue(FluidOutputBlock.FACING).getOpposite();
        BlockPos pos = output.getBlockPos();
        Vec3 face = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(back.getNormal()).scale(0.5));
        return new BlockHitResult(new Vec3(face.x, pos.getY() + 5.5 / 16.0, face.z), back, pos, false);
    }

    /** A hit on the centre of the output's top face. */
    private static BlockHitResult topHit(FluidOutputBlockEntity output) {
        BlockPos pos = output.getBlockPos();
        return new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false);
    }

    private static InteractionResult click(GameTestHelper helper, ClickingPlayer player, BlockHitResult hit) {
        return player.gameMode.useItemOn(player, helper.getLevel(), player.getItemInHand(InteractionHand.MAIN_HAND),
                InteractionHand.MAIN_HAND, hit);
    }
}
