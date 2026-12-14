package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.content.fluids.transfer.GenericItemEmptying;
import com.simibubi.create.content.fluids.transfer.GenericItemFilling;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.schematics.requirement.ItemRequirement;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.crane.CraneTank;
import dev.wareworks.content.crane.CraneTankContent;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksDataComponents;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.advancements.critereon.BlockPredicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.AdventureModePredicate;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * The Crane Fluid Tank and the dock's upgrade slot holding a beacon and a tank together (issue #70, ADR-093): fitted
 * with a click through the server's real dispatch ({@link ClickingPlayer}), taken out with a wrench last fitted first,
 * the fluid kept in the item when it comes out or drops, saved and synced beside the slot, printed empty by a
 * schematic, and seen by a fluid census through a read-only {@code null} view that no pipe ever gets.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneTankGameTests {
    private static final BlockPos DOCK = new BlockPos(3, BASE_Y, 3);
    private static final BlockPos OTHER_DOCK = new BlockPos(1, BASE_Y, 1);
    private static final BlockPos STAND = new BlockPos(3, BASE_Y, 5);
    private static final Direction FACING = Direction.NORTH;
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final int HELD_MB = 750;
    private static final int LOG_TICKS = 3;
    private static final int DRAIN_TICKS = 60;

    private CraneTankGameTests() {
    }

    /** A tank fits beside a beacon, uses up one item each, and a second tank is refused and kept. */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankFitsOnceBesideABeacon(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_BEACON.asStack(2));
        helper.assertTrue(click(helper, player, sideHit(helper, DOCK)).consumesAction(), "the beacon is fitted");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "one beacon was used up");

        player.setItemInHand(InteractionHand.MAIN_HAND, WareworksItems.CRANE_FLUID_TANK.asStack());
        player.getInventory().add(WareworksItems.CRANE_FLUID_TANK.asStack());
        Map<ItemKey, Long> census = ItemCensus.take(helper, player);
        InteractionResult fitted = click(helper, player, sideHit(helper, DOCK));
        helper.assertTrue(fitted.consumesAction(), "the tank is fitted: " + fitted);
        helper.assertTrue(dock.hasTank(), "the dock has a tank");
        helper.assertTrue(WareworksItems.CRANE_FLUID_TANK.isIn(dock.fluidTankItem()), "it is the tank item");
        helper.assertFalse(dock.beacon().isEmpty(), "the beacon is still fitted beside it");
        helper.assertTrue(player.getMainHandItem().isEmpty(), "one tank was used up");
        helper.assertTrue(dock.tank().isEmpty(), "an empty tank item fits an empty tank");
        ItemCensus.assertEquals(helper, census, "after fitting", player);

        player.setItemInHand(InteractionHand.MAIN_HAND, takeTank(player));
        player.told.clear();
        InteractionResult refused = click(helper, player, sideHit(helper, DOCK));
        helper.assertTrue(refused == InteractionResult.FAIL, "a second tank is refused: " + refused);
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the refused tank is kept");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_ALREADY_FITTED)),
                "the player is told why: " + player.toldKeys());
        ItemCensus.assertEquals(helper, census, "after the refusal", player);
        helper.succeed();
    }

    /**
     * An {@code Upgrades} list written before the tank (one beacon) loads as a beacon and no tank; a list with a tank
     * keeps it, with the order of the list.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void oldUpgradesListLoads(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
        CompoundTag old = dock.saveWithFullMetadata(registries);
        helper.assertValueEqual(old.getList(StackerCraneBlockEntity.UPGRADES_TAG, Tag.TAG_COMPOUND).size(), 1,
                "a beacon alone is one entry, as before the tank");
        StackerCraneBlockEntity loaded = fresh(helper, DOCK);
        loaded.loadWithComponents(old, registries);
        helper.assertTrue(WareworksItems.CRANE_BEACON.isIn(loaded.beacon()), "the beacon loads");
        helper.assertFalse(loaded.hasTank(), "and no tank");

        dock.setFluidTankItem(CraneFluidTankItem.withContent(Optional.of(WATER), HELD_MB));
        CompoundTag both = dock.saveWithFullMetadata(registries);
        ListTag upgrades = both.getList(StackerCraneBlockEntity.UPGRADES_TAG, Tag.TAG_COMPOUND);
        helper.assertValueEqual(upgrades.size(), 2, "a beacon and a tank are two entries");
        StackerCraneBlockEntity again = fresh(helper, DOCK);
        again.loadWithComponents(both, registries);
        helper.assertTrue(again.hasTank(), "the tank is kept");
        helper.assertTrue(WareworksItems.CRANE_BEACON.isIn(again.beacon()), "beside the beacon");
        assertTank(helper, again, WATER, HELD_MB);
        helper.succeed();
    }

    /** With a beacon and then a tank fitted, a wrench takes the tank out first, then the beacon, then turns the aisle. */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchTakesTheLastFittedFirst(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());

        helper.assertTrue(click(helper, player, topHit(helper, DOCK)).consumesAction(), "the first wrench answers");
        helper.assertFalse(dock.hasTank(), "the tank, fitted last, came out first");
        helper.assertFalse(dock.beacon().isEmpty(), "the beacon is still fitted");
        helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()), 1,
                "the player got the tank");
        helper.assertValueEqual(facing(helper, DOCK), FACING, "the aisle did not turn");

        helper.assertTrue(click(helper, player, topHit(helper, DOCK)).consumesAction(), "the second wrench answers");
        helper.assertTrue(dock.beacon().isEmpty(), "then the beacon came out");
        helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 1,
                "the player got the beacon");
        helper.assertValueEqual(facing(helper, DOCK), FACING, "the aisle still did not turn");

        // The other order: tank first, then beacon, so the beacon comes out first.
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
        click(helper, player, topHit(helper, DOCK));
        helper.assertTrue(dock.beacon().isEmpty() && dock.hasTank(), "the beacon, fitted last, came out first");
        click(helper, player, topHit(helper, DOCK));
        helper.assertFalse(dock.hasTank(), "then the tank");

        click(helper, player, topHit(helper, DOCK));
        helper.assertTrue(facing(helper, DOCK) != FACING, "an empty slot lets the wrench turn the aisle again");
        helper.succeed();
    }

    /**
     * A tank holding 750 mB of water comes out with a wrench as one item that keeps the water; fitted into another
     * dock, that crane holds the 750 mB.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchKeepsTheFluidInTheItem(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        StackerCraneBlockEntity other = placeDock(helper, OTHER_DOCK);
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, ItemCensus.take(helper, player));
        helper.assertValueEqual(fluid, FluidCensus.of(WATER, HELD_MB), "the census sees the crane's water");

        helper.assertTrue(click(helper, player, topHit(helper, DOCK)).consumesAction(), "the wrench answers");
        helper.assertFalse(dock.hasTank(), "the tank is out");
        ItemStack taken = takeTank(player);
        helper.assertValueEqual(taken.getCount(), 1, "one tank item came back");
        CraneTankContent content = CraneFluidTankItem.content(taken).orElse(null);
        helper.assertTrue(content != null && content.fluidKey().equals(Optional.of(WATER))
                && content.millibuckets() == HELD_MB, "the item keeps the water: " + content);
        player.getInventory().add(taken.copy());
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "the census sees the water in the item");

        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, taken);
        helper.assertTrue(click(helper, player, sideHit(helper, OTHER_DOCK)).consumesAction(), "fitted again");
        helper.assertTrue(other.hasTank(), "the other dock has the tank");
        assertTank(helper, other, WATER, HELD_MB);
        helper.assertTrue(other.fluidTankItem().get(WareworksDataComponents.CRANE_TANK_CONTENT.get()) == null,
                "the fitted item keeps nothing itself: the fluid is in the crane");
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "and the census sees it there");
        helper.succeed();
    }

    /** Breaking the dock drops one tank item carrying the water; the fluid census does not change. */
    @GameTest(template = EMPTY_7X5X7)
    public static void breakingDropsTheTankWithItsFluid(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        Map<FluidKey, Long> fluid = FluidCensus.take(helper);
        helper.assertValueEqual(fluid, FluidCensus.of(WATER, HELD_MB), "the census sees the crane's water");
        helper.getLevel().destroyBlock(helper.absolutePos(DOCK), true);
        helper.runAfterDelay(1, () -> {
            int tanks = 0;
            for (ItemEntity entity : helper.getEntities(EntityType.ITEM)) {
                ItemStack stack = entity.getItem();
                if (!WareworksItems.CRANE_FLUID_TANK.isIn(stack))
                    continue;
                tanks += stack.getCount();
                CraneTankContent content = CraneFluidTankItem.content(stack).orElse(null);
                helper.assertTrue(content != null && content.millibuckets() == HELD_MB
                        && content.fluidKey().equals(Optional.of(WATER)), "the dropped tank keeps its water");
            }
            helper.assertValueEqual(tanks, 1, "exactly one tank was dropped");
            FluidCensus.assertEquals(helper, fluid, "after the break");
            helper.succeed();
        });
    }

    /**
     * The tank item has no fluid handler: an Item Drain does not empty it, a Spout does not fill it, and Create's own
     * checks say so.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void itemDrainCannotEmptyTheTankItem(GameTestHelper helper) {
        ItemStack full = CraneFluidTankItem.withContent(Optional.of(WATER), HELD_MB);
        helper.assertTrue(full.getCapability(Capabilities.FluidHandler.ITEM) == null, "no item fluid handler");
        helper.assertFalse(GenericItemEmptying.canItemBeEmptied(helper.getLevel(), full), "Create cannot empty it");
        helper.assertFalse(GenericItemFilling.canItemBeFilled(helper.getLevel(), full), "nor fill it");
        helper.assertFalse(GenericItemFilling.canItemBeFilled(helper.getLevel(), WareworksItems.CRANE_FLUID_TANK
                .asStack()), "nor an empty one");

        BlockPos drain = new BlockPos(1, BASE_Y, 1);
        BlockPos depot = new BlockPos(5, BASE_Y, 1);
        BlockPos spout = depot.above(2);
        helper.setBlock(drain, AllBlocks.ITEM_DRAIN.getDefaultState());
        helper.setBlock(depot, AllBlocks.DEPOT.getDefaultState());
        helper.setBlock(spout, AllBlocks.SPOUT.getDefaultState());
        int[] lava = new int[1];
        helper.startSequence().thenIdle(1).thenExecute(() -> {
            IFluidHandler spoutTank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    helper.absolutePos(spout), null);
            lava[0] = spoutTank == null ? 0 : spoutTank.fill(LAVA.toStack(1000), IFluidHandler.FluidAction.EXECUTE);
            helper.assertTrue(lava[0] > 0, "the spout holds lava");
            // An Item Drain takes items from its sides only.
            insert(helper, drain, Direction.NORTH, full.copy());
            insert(helper, depot, Direction.UP, full.copy());
        }).thenExecuteAfter(DRAIN_TICKS, () -> {
            Map<FluidKey, Long> census = FluidCensus.take(helper);
            // The drain holds the stack it works on outside any item capability a null query reaches.
            if (helper.getBlockEntity(drain) instanceof ItemDrainBlockEntity drainBe)
                CraneFluidTankItem.content(drainBe.getHeldItemStack()).ifPresent(content -> FluidCensus.change(census,
                        WATER, content.millibuckets()));
            helper.assertValueEqual(census.getOrDefault(LAVA, 0L), (long) lava[0],
                    "the spout poured nothing into the tank: " + census);
            helper.assertValueEqual(census.getOrDefault(WATER, 0L), 2L * HELD_MB,
                    "both tank items still keep their water, and the drain holds none: " + census);
            IFluidHandler drainTank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    helper.absolutePos(drain), null);
            helper.assertTrue(drainTank != null && drainTank.getFluidInTank(0).isEmpty(), "the drain is dry");
        }).thenSucceed();
    }

    /** A dock printed from a schematic of a dock whose tank holds water gets an empty tank. */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicPrintsAnEmptyTank(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        String file = SchematicPrint.save(helper, "crane_tank", DOCK, DOCK);
        SchematicPrint.Result printed = SchematicPrint.print(helper, file, OTHER_DOCK, false);
        SchematicPrint.Printed block = printed.at(helper, helper.absolutePos(OTHER_DOCK));
        helper.assertTrue(block.data() != null && !block.data().contains(StackerCraneBlockEntity.CRANE_TANK_TAG),
                "the printer hands the dock no fluid: " + block.data());
        if (!(helper.getBlockEntity(OTHER_DOCK) instanceof StackerCraneBlockEntity copy)) {
            helper.fail("no printed dock", OTHER_DOCK);
            return;
        }
        helper.assertTrue(copy.hasTank(), "the printed dock has a tank");
        helper.assertTrue(copy.tank().isEmpty(), "an empty one: " + copy.tank().millibuckets());
        long tanks = block.requirement().getRequiredItems().stream()
                .filter(entry -> WareworksItems.CRANE_FLUID_TANK.isIn(entry.stack)).count();
        helper.assertValueEqual(tanks, 1L, "the material list asks for one tank");
        assertTank(helper, dock, WATER, HELD_MB);
        helper.succeed();
    }

    /** A sneaking wrench takes the dock and gives the tank back once, with its water, as its own item. */
    @GameTest(template = EMPTY_7X5X7)
    public static void sneakWrenchReturnsTheTankOnce(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        player.setShiftKeyDown(true);
        click(helper, player, sideHit(helper, DOCK));
        helper.assertBlockNotPresent(WareworksBlocks.STACKER_CRANE.get(), DOCK);
        helper.runAfterDelay(1, () -> {
            helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()), 1,
                    "the player got the tank back once");
            helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 1,
                    "and the beacon");
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.STACKER_CRANE.asItem()), 1,
                    "and the dock");
            ItemStack tank = takeTank(player);
            helper.assertValueEqual(CraneFluidTankItem.content(tank).map(CraneTankContent::millibuckets).orElse(0),
                    HELD_MB, "the tank keeps its water");
            for (ItemEntity entity : helper.getEntities(EntityType.ITEM))
                helper.assertFalse(WareworksItems.CRANE_FLUID_TANK.isIn(entity.getItem()), "no tank on the floor");
            helper.succeed();
        });
    }

    /**
     * A wrench leaves the tank of a crane that has a pour job, says why in the action bar, and does not turn the
     * aisle. (Task 6 checks the same with the trip really under way.)
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 200)
    public static void wrenchRefusesABusyTank(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, 3, 6).build(true);
        RackPosition bay = new RackPosition(3, 0, Side.LEFT);
        RackPosition station = new RackPosition(5, 0, Side.RIGHT);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().canAcceptJob(), "the crane is ready"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    TransportJob<ItemKey, RackPosition> pour = TransportJob.pour(UUID.randomUUID(), bay, station,
                            ItemKey.of(new ItemStack(Items.WATER_BUCKET)), 1000, UUID.randomUUID());
                    helper.assertTrue(dock.assignJob(pour), "the crane took the pour job");
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.dockPos().relative(Direction.NORTH));
                    player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
                    BlockState before = helper.getBlockState(aisle.dockPos());
                    InteractionResult refused = click(helper, player, topHit(helper, aisle.dockPos()));
                    helper.assertTrue(refused == InteractionResult.FAIL, "the wrench is refused: " + refused);
                    helper.assertTrue(dock.hasTank(), "the tank stays");
                    helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()), 0,
                            "the player got no tank");
                    helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY)),
                            "the player is told why: " + player.toldKeys());
                    helper.assertValueEqual(helper.getBlockState(aisle.dockPos()), before, "the aisle did not turn");

                    // A player the protection keeps away from this dock hears nothing about the tank's job.
                    player.told.clear();
                    BlockPos absolute = helper.absolutePos(aisle.dockPos());
                    Consumer<BlockEvent.EntityPlaceEvent> claim = event -> {
                        if (event.getPos().equals(absolute))
                            event.setCanceled(true);
                    };
                    NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
                    try {
                        refused = click(helper, player, topHit(helper, aisle.dockPos()));
                    } finally {
                        NeoForge.EVENT_BUS.unregister(claim);
                    }
                    helper.assertTrue(refused == InteractionResult.FAIL, "a protected dock refuses: " + refused);
                    helper.assertTrue(dock.hasTank(), "the tank stays");
                    helper.assertTrue(player.toldKeys().contains(
                            WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)), "told it is not allowed: "
                            + player.toldKeys());
                    helper.assertFalse(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY)),
                            "and nothing about the busy tank: " + player.toldKeys());
                    dock.cancelJob(pour.id());
                })
                .thenSucceed();
    }

    /**
     * A busy tank fitted last is skipped for the beacon: the beacon comes out, the tank stays, the player is told why
     * the tank stayed and the aisle does not turn. With the beacon fitted last it simply comes out, and nothing is
     * said about the tank.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 200)
    public static void wrenchTakesTheBeaconBesideABusyTank(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, 3, 6).build(true);
        RackPosition bay = new RackPosition(3, 0, Side.LEFT);
        RackPosition station = new RackPosition(5, 0, Side.RIGHT);
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().canAcceptJob(), "the crane is ready"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
                    dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    TransportJob<ItemKey, RackPosition> pour = TransportJob.pour(UUID.randomUUID(), bay, station,
                            ItemKey.of(new ItemStack(Items.WATER_BUCKET)), 1000, UUID.randomUUID());
                    helper.assertTrue(dock.assignJob(pour), "the crane took the pour job");
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.dockPos().relative(Direction.NORTH));
                    player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
                    BlockState before = helper.getBlockState(aisle.dockPos());

                    InteractionResult taken = click(helper, player, topHit(helper, aisle.dockPos()));
                    helper.assertTrue(taken.consumesAction(), "the wrench takes the beacon: " + taken);
                    helper.assertTrue(dock.beacon().isEmpty(), "the beacon is out");
                    helper.assertTrue(dock.hasTank(), "the busy tank stays");
                    helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_BEACON.get()), 1,
                            "the player got the beacon");
                    helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()), 0,
                            "the player got no tank");
                    helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY)),
                            "the player is told why the tank stayed: " + player.toldKeys());
                    helper.assertValueEqual(helper.getBlockState(aisle.dockPos()), before, "the aisle did not turn");

                    player.told.clear();
                    player.getInventory().clearContent();
                    player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
                    dock.setBeacon(WareworksItems.CRANE_BEACON.asStack());
                    taken = click(helper, player, topHit(helper, aisle.dockPos()));
                    helper.assertTrue(taken.consumesAction(), "the beacon fitted last comes out: " + taken);
                    helper.assertTrue(dock.beacon().isEmpty() && dock.hasTank(), "the beacon is out, the tank stays");
                    helper.assertFalse(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY)),
                            "nothing is said about the tank: " + player.toldKeys());
                    helper.assertValueEqual(helper.getBlockState(aisle.dockPos()), before, "the aisle did not turn");
                    dock.cancelJob(pour.id());
                })
                .thenSucceed();
    }

    /**
     * A fluid with data components keeps them through the item: wrenched out, saved and loaded as an item stack and
     * fitted into another dock, it is still the same fluid key, so the fluid census does not change.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankItemKeepsTheFluidsComponents(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        StackerCraneBlockEntity other = placeDock(helper, OTHER_DOCK);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        FluidStack named = new FluidStack(Fluids.WATER, 1);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Tea"));
        FluidKey tea = FluidKey.of(named);
        helper.assertFalse(tea.equals(WATER), "the named water is its own fluid key");
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(tea), HELD_MB);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
        Map<FluidKey, Long> fluid = FluidCensus.take(helper, ItemCensus.take(helper, player));
        helper.assertValueEqual(fluid, FluidCensus.of(tea, HELD_MB), "the census sees the named water");

        helper.assertTrue(click(helper, player, topHit(helper, DOCK)).consumesAction(), "the wrench answers");
        ItemStack taken = takeTank(player);
        CraneTankContent content = CraneFluidTankItem.content(taken).orElse(null);
        helper.assertTrue(content != null && content.fluidKey().equals(Optional.of(tea))
                && content.millibuckets() == HELD_MB, "the item keeps the named water: " + content);
        ItemStack reloaded = ItemStack.parseOptional(registries, (CompoundTag) taken.save(registries));
        helper.assertTrue(ItemStack.isSameItemSameComponents(reloaded, taken), "the item survives a save and load");
        player.getInventory().add(reloaded.copy());
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "the census sees the named water in the item");

        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND, reloaded);
        helper.assertTrue(click(helper, player, sideHit(helper, OTHER_DOCK)).consumesAction(), "fitted again");
        assertTank(helper, other, tea, HELD_MB);
        helper.assertValueEqual(FluidCensus.take(helper, ItemCensus.take(helper, player)), fluid,
                "and the census sees it in the other crane");
        helper.succeed();
    }

    /**
     * An adventure player, and a place event another mod cancels, fit no tank: the item stays in the hand with its
     * fluid and the player is told why.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankFitRespectsProtection(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        ClickingPlayer player = ClickingPlayer.at(helper, STAND);
        player.setGameMode(GameType.ADVENTURE);
        ItemStack placing = CraneFluidTankItem.withContent(Optional.of(WATER), HELD_MB);
        placing.set(DataComponents.CAN_PLACE_ON, new AdventureModePredicate(List.of(BlockPredicate.Builder.block()
                .of(WareworksBlocks.STACKER_CRANE.get()).build()), true));
        ItemStack before = placing.copy();
        player.setItemInHand(InteractionHand.MAIN_HAND, placing);
        InteractionResult refused = click(helper, player, sideHit(helper, DOCK));
        helper.assertTrue(refused == InteractionResult.FAIL, "an adventure player is refused: " + refused);
        helper.assertFalse(dock.hasTank(), "nothing is fitted");
        helper.assertTrue(ItemStack.matches(player.getMainHandItem(), before), "the hand stack is unchanged");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)),
                "the player is told why: " + player.toldKeys());

        player.setGameMode(GameType.SURVIVAL);
        player.told.clear();
        ItemStack plain = CraneFluidTankItem.withContent(Optional.of(WATER), HELD_MB);
        player.setItemInHand(InteractionHand.MAIN_HAND, plain.copy());
        BlockPos absolute = helper.absolutePos(DOCK);
        Consumer<BlockEvent.EntityPlaceEvent> claim = event -> {
            if (event.getPos().equals(absolute))
                event.setCanceled(true);
        };
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        try {
            refused = click(helper, player, sideHit(helper, DOCK));
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertTrue(refused == InteractionResult.FAIL, "a cancelled place event refuses: " + refused);
        helper.assertFalse(dock.hasTank(), "nothing is fitted");
        helper.assertTrue(ItemStack.matches(player.getMainHandItem(), plain), "the hand stack is unchanged");
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_BEACON_NOT_ALLOWED)),
                "the player is told why: " + player.toldKeys());
        helper.succeed();
    }

    /**
     * The tank's fluid survives a save and load and reaches a client; an amount above the capacity is clamped, and an
     * unknown fluid loads as an empty tank with one warning naming it.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankContentSurvivesSaveAndLoad(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        CompoundTag saved = dock.saveWithFullMetadata(registries);
        helper.assertTrue(saved.contains(StackerCraneBlockEntity.CRANE_TANK_TAG), "the save carries the fluid");
        StackerCraneBlockEntity loaded = fresh(helper, DOCK);
        loaded.loadWithComponents(saved, registries);
        assertTank(helper, loaded, WATER, HELD_MB);

        StackerCraneBlockEntity client = fresh(helper, DOCK);
        client.handleUpdateTag(dock.getUpdateTag(registries), registries);
        helper.assertTrue(client.hasTank(), "the client sees the tank");
        assertTank(helper, client, WATER, HELD_MB);
        dock.setTankContent(Optional.empty(), 0);
        CompoundTag emptied = dock.getUpdateTag(registries);
        helper.assertFalse(emptied.contains(StackerCraneBlockEntity.CRANE_TANK_TAG), "an empty tank writes nothing");
        client.handleUpdateTag(emptied, registries);
        helper.assertTrue(client.hasTank() && client.tank().isEmpty(), "the client sees it emptied");

        CompoundTag tooMuch = saved.copy();
        tooMuch.getCompound(StackerCraneBlockEntity.CRANE_TANK_TAG).putInt("Amount", 9000);
        loaded.loadWithComponents(tooMuch, registries);
        assertTank(helper, loaded, WATER, CraneTank.CAPACITY_MB);

        CompoundTag unknown = saved.copy();
        unknown.getCompound(StackerCraneBlockEntity.CRANE_TANK_TAG).getCompound("Fluid")
                .putString("id", "wareworks:no_such_fluid");
        // Water whose component patch does not read: a known fluid, told apart from an unknown one.
        CompoundTag unreadable = saved.copy();
        CompoundTag badComponents = new CompoundTag();
        badComponents.putString("minecraft:max_stack_size", "not a number");
        unreadable.getCompound(StackerCraneBlockEntity.CRANE_TANK_TAG).getCompound("Fluid")
                .put("components", badComponents);
        StackerCraneBlockEntity other = fresh(helper, DOCK);
        LogCapture log = LogCapture.ofWarnings();
        try {
            loaded.loadWithComponents(unknown, registries);
            other.loadWithComponents(unreadable, registries);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertTrue(loaded.hasTank(), "the tank itself loads");
            helper.assertTrue(loaded.tank().isEmpty(), "the unknown fluid loads as an empty tank");
            helper.assertTrue(other.hasTank() && other.tank().isEmpty(), "the unreadable fluid loads as an empty tank");
            long naming = recorded.stream().filter(line -> line.contains("wareworks:no_such_fluid")).count();
            helper.assertValueEqual(naming, 1L, "warning lines naming the unknown fluid: " + recorded);
            long unread = recorded.stream().filter(line -> line.contains("Could not read the crane tank fluid")
                    && line.contains("minecraft:water")).count();
            helper.assertValueEqual(unread, 1L, "warning lines naming the unreadable water: " + recorded);
            helper.succeed();
        });
    }

    /**
     * A schematic carries the fitted tank but never its fluid, and asks the Schematicannon for one empty tank, which a
     * tank holding fluid does not satisfy.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicCarriesTheTankButNoFluid(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        CompoundTag safe = new CompoundTag();
        dock.writeSafe(safe, registries);
        helper.assertFalse(safe.contains(StackerCraneBlockEntity.CRANE_TANK_TAG), "no fluid in a schematic");
        ListTag upgrades = safe.getList(StackerCraneBlockEntity.UPGRADES_TAG, Tag.TAG_COMPOUND);
        helper.assertValueEqual(upgrades.size(), 1, "the tank is in the upgrade list");
        ItemStack listed = ItemStack.parseOptional(registries, upgrades.getCompound(0));
        helper.assertTrue(WareworksItems.CRANE_FLUID_TANK.isIn(listed), "it is the tank: " + listed);
        helper.assertTrue(CraneFluidTankItem.content(listed).isEmpty(), "an empty one");

        ItemRequirement required = dock.getRequiredItems(helper.getBlockState(DOCK));
        List<ItemRequirement.StackRequirement> tanks = required.getRequiredItems().stream()
                .filter(entry -> WareworksItems.CRANE_FLUID_TANK.isIn(entry.stack)).toList();
        helper.assertValueEqual(tanks.size(), 1, "one tank is required");
        helper.assertTrue(tanks.get(0).matches(WareworksItems.CRANE_FLUID_TANK.asStack()), "an empty tank does");
        helper.assertFalse(tanks.get(0).matches(CraneFluidTankItem.withContent(Optional.of(WATER), HELD_MB)),
                "a tank holding water does not");
        assertTank(helper, dock, WATER, HELD_MB);
        helper.succeed();
    }

    /** The fluid census counts the crane tank through the dock's {@code null} view; no face answers a handler. */
    @GameTest(template = EMPTY_7X5X7)
    public static void censusSeesTheCraneTank(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        BlockPos absolute = helper.absolutePos(DOCK);
        helper.assertTrue(helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, absolute, null) == null,
                "a dock without a tank answers no fluid handler");
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        helper.assertValueEqual(FluidCensus.take(helper), FluidCensus.of(WATER, HELD_MB), "the census sees 750 mB");
        for (Direction side : Direction.values())
            helper.assertTrue(helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, absolute, side) == null,
                    "no handler on " + side);
        helper.succeed();
    }

    /** The {@code null} view neither fills nor drains: nothing moves through it. */
    @GameTest(template = EMPTY_7X5X7)
    public static void pipesCannotTouchTheCraneTank(GameTestHelper helper) {
        StackerCraneBlockEntity dock = placeDock(helper, DOCK);
        dock.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        dock.setTankContent(Optional.of(WATER), HELD_MB);
        IFluidHandler view = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(DOCK), null);
        if (view == null) {
            helper.fail("the dock with a tank answers a null query", DOCK);
            return;
        }
        helper.assertValueEqual(view.getTanks(), 1, "one tank");
        helper.assertValueEqual(view.getTankCapacity(0), CraneTank.CAPACITY_MB, "of 4000 mB");
        helper.assertValueEqual(view.fill(WATER.toStack(100), IFluidHandler.FluidAction.EXECUTE), 0, "fills nothing");
        helper.assertTrue(view.drain(100, IFluidHandler.FluidAction.EXECUTE).isEmpty(), "drains nothing");
        helper.assertTrue(view.drain(WATER.toStack(100), IFluidHandler.FluidAction.EXECUTE).isEmpty(),
                "drains no water");
        helper.assertFalse(view.isFluidValid(0, WATER.toStack(1)), "takes no fluid");
        assertTank(helper, dock, WATER, HELD_MB);
        helper.succeed();
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private static StackerCraneBlockEntity placeDock(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, FACING));
        if (!(helper.getBlockEntity(pos) instanceof StackerCraneBlockEntity dock)) {
            helper.fail("no dock at " + pos, pos);
            throw new IllegalStateException("unreachable");
        }
        return dock;
    }

    private static StackerCraneBlockEntity fresh(GameTestHelper helper, BlockPos pos) {
        return new StackerCraneBlockEntity(WareworksBlockEntityTypes.STACKER_CRANE.get(), helper.absolutePos(pos),
                helper.getBlockState(pos));
    }

    private static void assertTank(GameTestHelper helper, StackerCraneBlockEntity dock, FluidKey fluid, int mb) {
        helper.assertValueEqual(dock.tank().fluid(), Optional.of(fluid), "the tank's fluid");
        helper.assertValueEqual(dock.tank().millibuckets(), mb, "the tank's millibuckets");
    }

    /** Takes the one tank item out of the player's inventory and answers it (empty when there is none). */
    private static ItemStack takeTank(ClickingPlayer player) {
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (WareworksItems.CRANE_FLUID_TANK.isIn(stack)) {
                player.getInventory().setItem(slot, ItemStack.EMPTY);
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    private static void insert(GameTestHelper helper, BlockPos pos, Direction side, ItemStack stack) {
        IItemHandler handler = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(pos),
                side);
        helper.assertTrue(handler != null, "an item handler at " + pos);
        ItemStack left = stack;
        for (int slot = 0; slot < handler.getSlots() && !left.isEmpty(); slot++)
            left = handler.insertItem(slot, left, false);
        helper.assertTrue(left.isEmpty(), "the tank item went in at " + pos);
    }

    private static Direction facing(GameTestHelper helper, BlockPos pos) {
        return helper.getBlockState(pos).getValue(HorizontalKineticBlock.HORIZONTAL_FACING);
    }

    /** A hit on the dock's south face, away from the mast height value box on top. */
    private static BlockHitResult sideHit(GameTestHelper helper, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(absolute).add(0, -0.4, 0.5), Direction.SOUTH, absolute, false);
    }

    /** A hit on the centre of the dock's top face, as {@code AisleFixture#wrenchTopFace} turns a dock. */
    private static BlockHitResult topHit(GameTestHelper helper, BlockPos pos) {
        BlockPos absolute = helper.absolutePos(pos);
        return new BlockHitResult(Vec3.atCenterOf(absolute).add(0, 0.5, 0), Direction.UP, absolute, false);
    }

    private static InteractionResult click(GameTestHelper helper, ClickingPlayer player, BlockHitResult hit) {
        return player.gameMode.useItemOn(player, helper.getLevel(), player.getItemInHand(InteractionHand.MAIN_HAND),
                InteractionHand.MAIN_HAND, hit);
    }
}
