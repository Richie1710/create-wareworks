package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import com.simibubi.create.AllFluids;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidDemandStation;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidFillingMenu;
import dev.wareworks.content.station.FluidFillingScreenState;
import dev.wareworks.content.station.FluidFillingStationBlock;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.network.FluidFillingSelectPayload;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * GameTests of the fluid filling station (ADR-095, Task 3): it joins an aisle as a {@code FLUID_OUTPUT} through the
 * shared delivery interface, its input takes only containers the selected fluid fills whole from one crane tank, a
 * tank crane fills buckets and bottles from a fluid bay (several containers per trip, at most one tank), a full output
 * slot owes nothing, a container taken out or a new selection while the crane carries sends the fluid back into a
 * bay, it waits for a tank crane with a reason, and its slots, selection and demand survive a save, a break and a
 * schematic print as they should.
 * <p>
 * Tank items (ADR-095 D5 amendment) are tested with the dev-only test tank of {@link GameTestComponents#testTank()}:
 * a nautilus shell that holds {@value GameTestComponents#TEST_TANK_MB} mB of any fluid in any partial amount. It is
 * filled over several pours and stays in the input until full, one at a time, and survives a save half filled.
 * <p>
 * Every crane test watches the item census and the fluid census on every tick ({@link Ledger}); each filled container
 * that appears in the output slot is declared in the same check (one empty container less, one filled more, and for a
 * glass bottle the 250 mB of water a census cannot see in a water bottle).
 * <p>
 * Layout ({@code aisle_16x10x7}, aisle along +X at z = 3, six rails): the station at rack 3 level 1 on the right,
 * copper bays at 1 (and 5) on the left.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidFillingStationGameTests {
    private static final BlockPos LONE = new BlockPos(3, BASE_Y, 3);
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final int TIMEOUT_TICKS = FluidOutputDeliveryGameTests.TIMEOUT_TICKS;
    private static final int LONG_TIMEOUT_TICKS = 4800;
    private static final int LOG_TICKS = 3;

    private static final RackPosition STATION = new RackPosition(3, 1, Side.RIGHT);
    private static final RackPosition BAY = new RackPosition(1, 0, Side.LEFT);
    private static final RackPosition BAY_2 = new RackPosition(5, 0, Side.LEFT);
    private static final RackPosition BAY_3 = new RackPosition(3, 0, Side.LEFT);
    private static final double MOVED_AWAY = 16.0;

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final ItemKey BUCKET = ItemKey.of(Items.BUCKET);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final ItemKey BOTTLE = ItemKey.of(Items.GLASS_BOTTLE);
    private static final ItemKey WATER_BOTTLE = ItemKey.of(PotionContents.createItemStack(Items.POTION,
            Potions.WATER));

    private FluidFillingStationGameTests() {
    }

    // --- the block ----------------------------------------------------------------------------------------------------

    /** An aligned station joins the aisle as a fluid output with a live demand, and leaves it when it is broken. */
    @GameTest(template = AISLE_16X10X7)
    public static void stationJoinsAsFluidOutput(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(false);
        aisle.fillingStation(STATION);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    CraneTankPlanGameTests.ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 1, "one fluid output");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidOutputStations().getFirst().position(), STATION,
                            "at its rack position");
                    FluidFillingStationBlockEntity station = aisle.fillingStationAt(STATION);
                    helper.assertValueEqual(station.locationKind(), LocationKind.FLUID_OUTPUT, "of kind FLUID_OUTPUT");
                    helper.assertTrue(station instanceof FluidDemandStation, "reached through the delivery interface");
                    helper.assertTrue(aisle.controller().isLiveFluidDemand(station.demandId()), "its demand is live");
                    helper.assertValueEqual(aisle.controller().outputStations().size(), 0, "and no item output");
                    aisle.breakBlock(aisle.rackPos(STATION));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 0,
                        "the broken station left the aisle"))
                .thenSucceed();
    }

    /**
     * With honey selected a glass bottle is refused (only water fills a bottle), and so is stone; a bucket is
     * accepted. With water selected a glass bottle goes in. Nothing goes in at the aisle face, nothing comes out of the
     * input, and a fluid without a bucket cannot be selected.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void insertRefusesUnfillableContainers(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        IItemHandler view = viewAt(helper, Direction.UP);
        helper.assertTrue(view != null, "the top face has an item view");
        helper.assertTrue(viewAt(helper, Direction.NORTH) == null, "the aisle face has none");
        FluidKey honey = FluidKey.of(AllFluids.HONEY.get().getSource());
        helper.assertTrue(station.select(Optional.of(honey)), "honey is selected");
        helper.assertFalse(station.select(Optional.of(FluidKey.of(AllFluids.TEA.get().getSource()))),
                "tea has no bucket and cannot be selected");
        helper.assertValueEqual(station.selectedFluid(), Optional.of(honey), "honey stays selected");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT,
                new ItemStack(Items.GLASS_BOTTLE), false).getCount(), 1, "a glass bottle cannot take honey");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.STONE),
                false).getCount(), 1, "stone is no container");
        helper.assertTrue(view.insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET), false)
                .isEmpty(), "a bucket is accepted");
        helper.assertValueEqual(station.pendingMb(), 1000, "and owes a bucket of honey");
        helper.assertTrue(view.extractItem(FluidFillingStationBlockEntity.INPUT, 1, false).isEmpty(),
                "the input gives nothing back to automation");
        helper.assertTrue(view.insertItem(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.WATER_BUCKET),
                false).getCount() == 1, "nothing is inserted into the output");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.INPUT, ItemStack.EMPTY);
        helper.assertTrue(station.select(Optional.of(WATER)), "water is selected");
        helper.assertTrue(view.insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.GLASS_BOTTLE, 4),
                false).isEmpty(), "glass bottles take water");
        helper.assertValueEqual(station.pendingMb(), 1000, "four bottles owe 1000 mB");
        helper.succeed();
    }

    /**
     * With no fluid selected a container goes in if it can be filled at all and needs at most one crane tank (of
     * water); stone does not, and nothing is owed until a fluid is selected.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void noSelectionTakesContainersWithinOneTank(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        IItemHandler view = viewAt(helper, Direction.UP);
        helper.assertValueEqual(station.selectedFluid(), Optional.empty(), "nothing selected");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.STONE),
                false).getCount(), 1, "stone is no container");
        helper.assertTrue(view.insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET, 2), false)
                .isEmpty(), "buckets go in");
        helper.assertValueEqual(station.pendingMb(), 0, "nothing owed without a selection");
        helper.assertValueEqual(station.portionMb(), 1, "and no portion");
        helper.assertTrue(station.select(Optional.of(WATER)), "water is selected");
        helper.assertValueEqual(station.pendingMb(), 2000, "two buckets owed");
        helper.assertValueEqual(station.portionMb(), 1000, "a bucket at a time");
        helper.succeed();
    }

    /**
     * The output slot decides what is owed: another item in it owes nothing (and a crane's delivery is refused), room
     * for one water bucket owes one bucket, a full slot owes nothing, an empty one a whole tank.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void outputFullOwesNothing(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET, 4), false);
        helper.assertValueEqual(station.pendingMb(), 4000, "four buckets owe 4000 mB");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.STONE));
        helper.assertValueEqual(station.pendingMb(), 0, "stone in the output: nothing owed");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER), "and no delivery wanted");
        helper.assertValueEqual(station.cranePour(WATER, 1000, true), 0, "nor a pour");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.WATER_BUCKET, 63));
        helper.assertValueEqual(station.pendingMb(), 1000, "room for one water bucket owes one bucket");
        helper.assertValueEqual(station.cranePour(WATER, 4000, true), 1000, "and a pour fills just that");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT,
                new ItemStack(Items.WATER_BUCKET, FluidFillingStationBlockEntity.OUTPUT_LIMIT));
        helper.assertValueEqual(station.pendingMb(), 0, "a full output owes nothing");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, ItemStack.EMPTY);
        helper.assertValueEqual(station.pendingMb(), 4000, "an empty output owes the four again");
        helper.assertValueEqual(station.cranePour(LAVA, 4000, true), 0, "another fluid is never poured");
        helper.assertTrue(station.acceptsDelivery(station.demandId(), WATER, 2500), "2500 mB fill two buckets");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER, 999), "999 mB fill none");
        helper.assertFalse(station.acceptsDelivery(UUID.randomUUID(), WATER, 1000), "another demand is refused");
        helper.succeed();
    }

    /** Slots, selection and demand id load back exactly; what is owed is worked out again. */
    @GameTest(template = EMPTY_7X5X7)
    public static void stationSurvivesSaveAndLoad(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET, 3), false);
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.WATER_BUCKET, 20));
        CompoundTag saved = station.saveWithFullMetadata(registries);
        FluidFillingStationBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        helper.assertValueEqual(loaded.selectedFluid(), Optional.of(WATER), "the selection loads");
        helper.assertValueEqual(loaded.demandId(), station.demandId(), "the demand id loads");
        helper.assertTrue(ItemStack.matches(loaded.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT),
                new ItemStack(Items.BUCKET, 3)), "three buckets in the input");
        helper.assertTrue(ItemStack.matches(loaded.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT),
                new ItemStack(Items.WATER_BUCKET, 20)), "twenty water buckets in the output");
        helper.assertValueEqual(loaded.pendingMb(), 3000, "and 3000 mB owed");
        helper.succeed();
    }

    /** Breaking the station drops both slots (an oversized output stack as stacks the item allows) and itself. */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void breakingDropsTheContainers(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET, 3), false);
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.WATER_BUCKET, 2));
        Map<ItemKey, Long> items = ItemCensus.of(BUCKET, 3L, WATER_BUCKET, 2L);
        ItemCensus.assertEquals(helper, items, "before the break");
        FluidCensus.assertEquals(helper, FluidCensus.of(WATER, 2000), "two water buckets of water");
        helper.assertTrue(helper.getLevel().destroyBlock(helper.absolutePos(LONE), true), "the station is broken");
        helper.runAfterDelay(LOG_TICKS, () -> {
            ItemCensus.change(items, ItemKey.of(WareworksBlocks.FLUID_FILLING_STATION.asItem()), 1);
            ItemCensus.assertEquals(helper, items, "everything dropped, the station too");
            FluidCensus.assertEquals(helper, FluidCensus.of(WATER, 2000), "no water lost");
            helper.succeed();
        });
    }

    /**
     * A schematic carries only the selection: a fresh station hands a print nothing, a configured one its selected
     * fluid. A print onto a standing station keeps its slots and demand; a print naming another fluid selects it and
     * renews the demand; a print without a selection leaves the standing one's alone.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicPrintKeepsOnlyTheSelection(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag empty = new CompoundTag();
        station.writeSafe(empty, registries);
        helper.assertTrue(empty.isEmpty(), "a fresh station hands a print nothing: " + empty);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, new ItemStack(Items.BUCKET, 2), false);
        UUID demand = station.demandId();
        CompoundTag safe = new CompoundTag();
        station.writeSafe(safe, registries);
        helper.assertTrue(safe.contains(FluidFillingStationBlockEntity.SELECTED_TAG), "the selection travels");
        helper.assertFalse(safe.contains(FluidFillingStationBlockEntity.SLOTS_TAG), "the slots do not");
        helper.assertFalse(safe.contains(FluidFillingStationBlockEntity.DEMAND_TAG), "nor the demand id");
        station.loadWithComponents(safe, registries);
        helper.assertValueEqual(station.selectedFluid(), Optional.of(WATER), "the print kept the selection");
        helper.assertValueEqual(station.demandId(), demand, "and the demand");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).getCount(), 2,
                "and the buckets");
        station.loadWithComponents(new CompoundTag(), registries);
        helper.assertValueEqual(station.selectedFluid(), Optional.of(WATER), "a print without a selection keeps it");
        CompoundTag lava = new CompoundTag();
        LAVA.saveTo(lava, FluidFillingStationBlockEntity.SELECTED_TAG, registries);
        station.loadWithComponents(lava, registries);
        helper.assertValueEqual(station.selectedFluid(), Optional.of(LAVA), "a print naming lava selects it");
        helper.assertFalse(station.demandId().equals(demand), "and renews the demand");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).getCount(), 2,
                "the buckets stay");
        helper.succeed();
    }

    // --- the crane ----------------------------------------------------------------------------------------------------

    /** One empty bucket: one trip of 1000 mB for the station's demand, one water bucket in the output. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void bucketIsFilledFromTheBay(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> filled(helper, aisle, Items.WATER_BUCKET, 1))
                .thenExecute(() -> {
                    FluidFillingStationBlockEntity station = station(aisle);
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    TransportJob<ItemKey, RackPosition> job = delivers.all().getFirst();
                    helper.assertValueEqual(job.plannedAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(job.requestId(), Optional.of(station.demandId()), "for the demand id");
                    helper.assertTrue(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).isEmpty(),
                            "the input is empty");
                    helper.assertValueEqual(station.pendingMb(), 0, "nothing owed");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "the bay lost 1000");
                    helper.assertValueEqual(station.lastFill().count(), 1, "the fill is recorded");
                })
                .thenSucceed();
    }

    /** Four glass bottles: one trip of 1000 mB, four water bottles; the 1000 mB leave the fluid count. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void bottlesTakeWater(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BOTTLE, WATER_BOTTLE, 250);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.GLASS_BOTTLE, 4), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> filled(helper, aisle, Items.POTION, 4))
                .thenExecute(() -> {
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 1000, "of 1000 mB");
                    helper.assertTrue(ItemKey.of(station(aisle).slots().getStackInSlot(
                            FluidFillingStationBlockEntity.OUTPUT)).equals(WATER_BOTTLE), "water bottles");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "the bay lost 1000");
                    helper.assertValueEqual(ledger.vanished(), 1000L, "1000 mB went into the bottles");
                })
                .thenSucceed();
    }

    /** Sixteen empty buckets: exactly four trips of 4000 mB, sixteen water buckets, the two bays empty. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = LONG_TIMEOUT_TICKS)
    public static void sixteenBucketsInFourTrips(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, BAY_2);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 8000);
                    fillBay(helper, aisle, BAY_2, 8000);
                })
                .thenWaitUntil(() -> indexed(helper, aisle, 16000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET, 16), false);
                    helper.assertValueEqual(station(aisle).pendingMb(), 4000, "one tank owed at a time");
                    ledger.start();
                })
                .thenWaitUntil(() -> filled(helper, aisle, Items.WATER_BUCKET, 16))
                .thenExecuteAfter(40, () -> {
                    helper.assertValueEqual(delivers.count(), 4, "four trips: " + delivers.all());
                    for (TransportJob<ItemKey, RackPosition> job : delivers.all())
                        helper.assertValueEqual(job.plannedAmount(), 4000, "each of 4000 mB: " + job);
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets()
                            + bayAt(helper, aisle, BAY_2).millibuckets(), 0, "both bays are empty");
                    helper.assertValueEqual(station(aisle).pendingMb(), 0, "nothing owed");
                })
                .thenSucceed();
    }

    /**
     * 500 mB of water for one bucket: less than one container is no need, so no trip is planned (a trip of 500 would be
     * refused at the station and poured back, again and again); the station waits with {@code NOT_IN_STOCK}.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void lessThanOneContainerMakesNoTrip(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 500))
                .thenWaitUntil(() -> indexed(helper, aisle, 500))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(STATION),
                        Optional.of(NoJobReason.NOT_IN_STOCK), "the station waits for stock"))
                .thenExecuteAfter(200, () -> {
                    helper.assertValueEqual(delivers.count(), 0, "no trip: " + delivers.all());
                    helper.assertTrue(aisle.controller().fluidOutputNeeds().isEmpty(), "no need is planned");
                    helper.assertFalse(aisle.controller().hasFluidOutputWork(), "and no work kept awake");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 500, "the bay is untouched");
                    helper.assertValueEqual(station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT)
                            .getCount(), 1, "the bucket still waits");
                })
                .thenSucceed();
    }

    /**
     * 2500 mB of water for four buckets: one trip of 2000 fills two, the 500 left are no trip, and nothing is rerouted
     * back into the bay.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void partialStockFillsWholeContainersOnly(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 2500))
                .thenWaitUntil(() -> indexed(helper, aisle, 2500))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET, 4), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> filled(helper, aisle, Items.WATER_BUCKET, 2))
                .thenExecuteAfter(200, () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    helper.assertValueEqual(delivers.all().getFirst().plannedAmount(), 2000, "of 2000 mB");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 500, "500 stay in the bay");
                    helper.assertValueEqual(station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT)
                            .getCount(), 2, "two water buckets");
                    helper.assertValueEqual(station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT)
                            .getCount(), 2, "two buckets wait");
                    helper.assertValueEqual(aisle.controller().outputWaitReason(STATION),
                            Optional.of(NoJobReason.NOT_IN_STOCK), "for stock");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                })
                .thenSucceed();
    }

    /** The bucket is taken out while the crane carries its 1000 mB: the crane pours them back into the bay. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void containerTakenOutMidTripReroutes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> FluidOutputDeliveryGameTests.carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    ItemStack taken = station(aisle).slots().extractItem(FluidFillingStationBlockEntity.INPUT, 1,
                            false);
                    helper.assertValueEqual(taken.getCount(), 1, "the bucket is taken out");
                    ledger.item(BUCKET, -1);
                    helper.assertValueEqual(station(aisle).pendingMb(), 0, "nothing is owed any more");
                })
                .thenWaitUntil(() -> idleWithBay(helper, aisle, 8000))
                .thenExecute(() -> helper.assertTrue(station(aisle).slots().getStackInSlot(
                        FluidFillingStationBlockEntity.OUTPUT).isEmpty(), "nothing was filled"))
                .thenSucceed();
    }

    /** The selection changes to lava while the crane carries water: the demand ends and the water goes back. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectionChangeMidTripReroutes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> FluidOutputDeliveryGameTests.carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    FluidFillingStationBlockEntity station = station(aisle);
                    UUID old = station.demandId();
                    helper.assertTrue(station.select(Optional.of(LAVA)), "lava is selected");
                    helper.assertFalse(aisle.controller().hasOpenJobOwner(old), "the old demand is over");
                })
                .thenWaitUntil(() -> idleWithBay(helper, aisle, 8000))
                .thenExecuteAfter(40, () -> {
                    FluidFillingStationBlockEntity station = station(aisle);
                    helper.assertTrue(station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).isEmpty(),
                            "no bucket was filled with the old fluid");
                    helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT)
                            .getCount(), 1, "the bucket still waits");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no lava trip without lava in stock");
                })
                .thenSucceed();
    }

    /** No crane has a tank: the bucket waits with {@code NO_TANK_CRANE}; a tank fitted fills it. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noTankCraneWaitsWithReason(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, false, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(STATION),
                        Optional.of(NoJobReason.NO_TANK_CRANE), "the station waits for a tank crane"))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    ledger.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
                })
                .thenWaitUntil(() -> filled(helper, aisle, Items.WATER_BUCKET, 1))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(STATION),
                        Optional.empty(), "the reason is gone"))
                .thenSucceed();
    }

    /**
     * Dock, station and controller saved and loaded while the crane carries 1000 mB: the same job and demand id, the
     * reloaded controller learns the demand again, and the bucket is filled once.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void deliverSurvivesSaveMidTrip(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> FluidOutputDeliveryGameTests.carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    FluidFillingStationBlockEntity station = station(aisle);
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    UUID demand = station.demandId();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag stationTag = station.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    StackerCraneBlockEntity dockCopy = loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class);
                    helper.assertValueEqual(dockCopy.currentJob().orElse(null), job, "the job reads back");
                    FluidFillingStationBlockEntity stationCopy = loadCopy(helper, station, stationTag,
                            FluidFillingStationBlockEntity.class);
                    helper.assertValueEqual(stationCopy.demandId(), demand, "the demand id reads back");
                    helper.assertValueEqual(stationCopy.pendingMb(), 1000, "and the bucket's need");
                    level.setBlockEntity(dockCopy);
                    // An unload, not a removal: the old station must not end its demand.
                    station.onChunkUnloaded();
                    level.setBlockEntity(stationCopy);
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && station(aisle) != station
                            && aisle.controller() != controller, "all three replaced");
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().isLiveFluidDemand(station(aisle).demandId()),
                        "the reloaded controller knows the demand"))
                .thenWaitUntil(() -> filled(helper, aisle, Items.WATER_BUCKET, 1))
                .thenExecuteAfter(60, () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "filled once");
                    helper.assertValueEqual(station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT)
                            .getCount(), 1, "one water bucket");
                })
                .thenSucceed();
    }

    // --- tank items over several trips (ADR-095 D5 amendment) -----------------------------------------------------------

    /**
     * An empty test tank (16000 mB) with water selected is accepted, owes one crane tank at a time with a portion of 1,
     * and four pours of 4000 fill it: after pours 1 to 3 it stays in the input holding 4000, 8000 and 12000, the last
     * moves it into the output holding 16000, and nothing is left over.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankItemIsFilledOverFourPours(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        IItemHandler view = viewAt(helper, Direction.UP);
        helper.assertTrue(view.insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.testTank(), false)
                .isEmpty(), "the empty test tank is accepted");
        helper.assertTrue(station.queue().tankItem(), "as a tank item");
        helper.assertValueEqual(station.pendingMb(), 4000, "it owes one crane tank");
        helper.assertValueEqual(station.pourRoomMb(), 4000, "and takes one");
        helper.assertValueEqual(station.portionMb(), 1, "in any amount");
        int poured = 0;
        for (int pour = 1; pour <= 4; pour++) {
            int in = station.cranePour(WATER, 4000, false);
            helper.assertValueEqual(in, 4000, "pour " + pour + " goes in whole");
            poured += in;
            if (pour < 4) {
                ItemStack input = station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT);
                helper.assertTrue(input.is(Items.NAUTILUS_SHELL) && input.getCount() == 1,
                        "after pour " + pour + " the tank stays in the input: " + input);
                helper.assertValueEqual(waterIn(input), pour * 4000, "holding " + pour * 4000 + " mB");
                helper.assertTrue(station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).isEmpty(),
                        "the output is still empty");
                helper.assertValueEqual(station.lastFill().count(), 1, "the partial pour is recorded");
                helper.assertTrue(ItemStack.isSameItemSameComponents(station.lastFill().filledItem(), input),
                        "with the tank as it came out");
                helper.assertValueEqual(station.pendingMb(), 4000, "and owes another tank");
            }
        }
        helper.assertTrue(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).isEmpty(),
                "the full tank left the input");
        ItemStack output = station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
        helper.assertTrue(output.is(Items.NAUTILUS_SHELL) && output.getCount() == 1, "it is in the output: " + output);
        helper.assertValueEqual(waterIn(output), GameTestComponents.TEST_TANK_MB, "full");
        helper.assertValueEqual(poured, GameTestComponents.TEST_TANK_MB, "everything poured is in the tank");
        helper.assertValueEqual(station.pendingMb(), 0, "nothing owed");
        helper.succeed();
    }

    /**
     * A pour smaller than a crane tank goes wholly into the tank item; a crane holding 1 mB is wanted, one holding more
     * than is owed keeps the rest, and lava is never poured while water is selected.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankItemTakesAnyAmount(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.testTank(), false);
        helper.assertTrue(station.acceptsDelivery(station.demandId(), WATER, 1), "1 mB is wanted");
        helper.assertTrue(station.acceptsDelivery(station.demandId(), WATER, 1500), "1500 mB are wanted");
        helper.assertFalse(station.acceptsDelivery(UUID.randomUUID(), WATER, 1500), "another demand is refused");
        helper.assertValueEqual(station.cranePour(LAVA, 1500, true), 0, "lava is never poured");
        helper.assertValueEqual(station.cranePour(WATER, 9000, true), 4000, "a crane keeps what is over one tank");
        helper.assertValueEqual(station.cranePour(WATER, 1500, false), 1500, "1500 go in");
        ItemStack input = station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT);
        helper.assertValueEqual(waterIn(input), 1500, "the tank holds 1500");
        helper.assertValueEqual(station.pendingMb(), 4000, "14500 of room left: one more tank owed");
        helper.assertValueEqual(station.portionMb(), 1, "still in any amount");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.STONE));
        helper.assertValueEqual(station.pendingMb(), 0, "stone in the output: no room for the full tank, nothing owed");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER, 1000), "and no delivery wanted");
        helper.succeed();
    }

    /**
     * One tank item at a time: two test tanks inserted give one, a second insert is refused while one waits, a
     * shift-click moves none, and the menu's input slot takes at most one tank item (but a stack of buckets).
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void oneTankItemAtATime(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        IItemHandler view = viewAt(helper, Direction.UP);
        Player player = playerAt(helper);
        FluidFillingMenu menu = openMenu(player, station);
        helper.assertValueEqual(menu.getSlot(FluidFillingMenu.INPUT_SLOT).getMaxStackSize(
                GameTestComponents.testTank().copyWithCount(5)), 1, "the menu slot takes one tank item");
        helper.assertValueEqual(menu.getSlot(FluidFillingMenu.INPUT_SLOT).getMaxStackSize(
                new ItemStack(Items.BUCKET, 16)), 16, "but a stack of buckets");
        ItemStack rest = view.insertItem(FluidFillingStationBlockEntity.INPUT,
                GameTestComponents.testTank().copyWithCount(2), false);
        helper.assertValueEqual(rest.getCount(), 1, "of two test tanks one goes in");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).getCount(), 1,
                "the input holds one");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.testTank(),
                false).getCount(), 1, "a second is refused while one waits");
        helper.assertValueEqual(station.slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                GameTestComponents.testTank(), false).getCount(), 1, "also through the slots");
        player.getInventory().setItem(9, GameTestComponents.testTank().copyWithCount(3));
        menu.quickMoveStack(player, 2);
        helper.assertValueEqual(player.getInventory().getItem(9).getCount(), 3, "a shift-click moves none");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).getCount(), 1,
                "the input still holds one");
        helper.succeed();
    }

    /**
     * A test tank already holding 13000 mB needs 3000: an ordinary whole container, filled in one pour and moved into
     * the output; a crane holding less than 3000 is refused.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void nearlyFullTankItemIsAWholeContainer(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, testTankHolding(13000), false);
        helper.assertFalse(station.queue().tankItem(), "no tank item: at most one tank of room left");
        helper.assertValueEqual(station.pendingMb(), 3000, "it owes 3000");
        helper.assertValueEqual(station.portionMb(), 3000, "in one piece");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER, 2999), "2999 mB fill nothing");
        helper.assertValueEqual(station.cranePour(WATER, 4000, false), 3000, "one pour of 3000");
        helper.assertTrue(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).isEmpty(),
                "the input is empty");
        ItemStack output = station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
        helper.assertTrue(output.is(Items.NAUTILUS_SHELL), "the tank is in the output: " + output);
        helper.assertValueEqual(waterIn(output), GameTestComponents.TEST_TANK_MB, "full");
        helper.succeed();
    }

    /** A half filled tank item in the input survives a save and load: its contents and what is owed. */
    @GameTest(template = EMPTY_7X5X7)
    public static void halfFilledTankItemSurvivesSaveAndLoad(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.testTank(), false);
        station.cranePour(WATER, 4000, false);
        station.cranePour(WATER, 2000, false);
        ItemStack half = station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).copy();
        helper.assertValueEqual(waterIn(half), 6000, "6000 mB poured");
        CompoundTag saved = station.saveWithFullMetadata(registries);
        FluidFillingStationBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        ItemStack input = loaded.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT);
        helper.assertTrue(ItemStack.matches(input, half), "the half filled tank loads: " + input);
        helper.assertValueEqual(waterIn(input), 6000, "with its 6000 mB");
        helper.assertTrue(loaded.queue().tankItem(), "still a tank item");
        helper.assertValueEqual(loaded.queue().needMb(), 10000, "with 10000 mB of room");
        helper.assertValueEqual(loaded.pendingMb(), 4000, "owing one tank");
        helper.succeed();
    }

    /**
     * With no fluid selected an empty test tank (more than one crane tank of water) goes in, one at a time; once water
     * is selected it is a tank item owing one crane tank.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void noSelectionTakesOneTankItem(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        IItemHandler view = viewAt(helper, Direction.UP);
        helper.assertValueEqual(station.selectedFluid(), Optional.empty(), "nothing selected");
        helper.assertTrue(station.acceptsContainer(GameTestComponents.testTank()), "the empty test tank is accepted");
        helper.assertValueEqual(station.inputLimit(GameTestComponents.testTank().copyWithCount(3)), 1,
                "one at a time");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT,
                GameTestComponents.testTank().copyWithCount(2), false).getCount(), 1, "of two one goes in");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.testTank(),
                false).getCount(), 1, "a second is refused while one waits");
        helper.assertValueEqual(station.pendingMb(), 0, "nothing owed without a selection");
        helper.assertTrue(station.select(Optional.of(WATER)), "water is selected");
        helper.assertTrue(station.queue().tankItem(), "the test tank is a tank item");
        helper.assertValueEqual(station.pendingMb(), 4000, "owing one crane tank");
        helper.succeed();
    }

    /**
     * A test tank already holding lava takes no water: refused at the input, and forced into the slot it owes
     * nothing and no pour goes in.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankItemHoldingAnotherFluidIsRefused(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        IItemHandler view = viewAt(helper, Direction.UP);
        ItemStack lava = testTankHolding(Fluids.LAVA, 1000);
        helper.assertFalse(station.acceptsContainer(lava), "a tank of lava takes no water");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, lava.copy(), false).getCount(),
                1, "it is refused");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.INPUT, lava.copy());
        helper.assertValueEqual(station.pendingMb(), 0, "forced in, it owes nothing");
        helper.assertFalse(station.queue().fillableContainer(), "it is unfillable");
        helper.assertValueEqual(station.cranePour(WATER, 4000, false), 0, "no water goes in");
        helper.assertTrue(ItemStack.matches(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT),
                lava), "the lava tank is unchanged");
        helper.succeed();
    }

    /**
     * A tank whose handler answers a fill in full but stores only whole buckets of it: it is a tank item (a pour of
     * 4000 is exact), but a crane holding 1500 is refused, so it pours that back into a bay instead of waiting here
     * forever, and a pour of 1500 changes nothing.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void roundingTankRefusesWhatItCannotTakeExactly(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        station.slots().insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.roundingTank(), false);
        helper.assertTrue(station.queue().tankItem(), "a tank item");
        helper.assertValueEqual(station.pendingMb(), 4000, "owing one crane tank");
        helper.assertTrue(station.acceptsDelivery(station.demandId(), WATER, 4000), "4000 mB are wanted");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER, 1500),
                "1500 mB are refused: the tank would not store them exactly");
        ItemStack before = station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).copy();
        helper.assertValueEqual(station.cranePour(WATER, 1500, false), 0, "a pour of 1500 puts nothing in");
        helper.assertTrue(ItemStack.matches(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT),
                before), "the tank is unchanged");
        helper.assertValueEqual(station.cranePour(WATER, 4000, false), 4000, "a pour of 4000 goes in");
        helper.assertValueEqual(waterIn(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT)), 4000,
                "the tank holds 4000");
        helper.succeed();
    }

    /**
     * A tank whose handler passes a fill to the brim but loses 1 mB of every partial fill is never owed anything:
     * refused at the input, and forced into the slot it is unfillable and no crane is wanted.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void lossyTankIsNeverOwed(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        IItemHandler view = viewAt(helper, Direction.UP);
        helper.assertFalse(station.acceptsContainer(GameTestComponents.lossyTank()), "the lossy tank is refused");
        helper.assertValueEqual(view.insertItem(FluidFillingStationBlockEntity.INPUT, GameTestComponents.lossyTank(),
                false).getCount(), 1, "at the input");
        station.slots().setStackInSlot(FluidFillingStationBlockEntity.INPUT, GameTestComponents.lossyTank());
        helper.assertFalse(station.queue().tankItem(), "forced in, it is no tank item");
        helper.assertValueEqual(station.pendingMb(), 0, "it owes nothing");
        helper.assertFalse(station.queue().fillableContainer(), "it is unfillable");
        helper.assertFalse(station.acceptsDelivery(station.demandId(), WATER, 4000), "no crane is wanted");
        helper.assertValueEqual(station.cranePour(WATER, 4000, false), 0, "no pour goes in");
        helper.succeed();
    }

    /**
     * The real crane fills an empty test tank from two bays of 8000 mB over four trips of 4000: the tank stays in the
     * input at 4000, 8000 and 12000, lands full in the output, the bays are empty, and on every tick the water is
     * conserved (out of the bays, the crane, into the tank) and exactly one test tank exists, all else unchanged.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = LONG_TIMEOUT_TICKS)
    public static void testTankIsFilledOverSeveralTrips(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, BAY_2);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        TankLedger ledger = TankLedger.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 8000);
                    fillBay(helper, aisle, BAY_2, 8000);
                })
                .thenWaitUntil(() -> indexed(helper, aisle, 16000))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            GameTestComponents.testTank(), false);
                    helper.assertValueEqual(station(aisle).pendingMb(), 4000, "one tank owed");
                    ledger.start();
                })
                .thenWaitUntil(() -> inputHolds(helper, aisle, 4000))
                .thenWaitUntil(() -> inputHolds(helper, aisle, 8000))
                .thenWaitUntil(() -> inputHolds(helper, aisle, 12000))
                .thenWaitUntil(() -> filled(helper, aisle, Items.NAUTILUS_SHELL, 1))
                .thenExecuteAfter(40, () -> {
                    ItemStack output = station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
                    helper.assertValueEqual(waterIn(output), GameTestComponents.TEST_TANK_MB, "the tank is full");
                    helper.assertTrue(station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT)
                            .isEmpty(), "the input is empty");
                    helper.assertValueEqual(delivers.count(), 4, "four trips: " + delivers.all());
                    for (TransportJob<ItemKey, RackPosition> job : delivers.all())
                        helper.assertValueEqual(job.plannedAmount(), 4000, "each of 4000 mB: " + job);
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets()
                            + bayAt(helper, aisle, BAY_2).millibuckets(), 0, "the bays gave all 16000 mB");
                    helper.assertValueEqual(station(aisle).pendingMb(), 0, "nothing owed");
                    helper.assertValueEqual(ledger.checks() > 0, true, "the ledger watched every tick");
                })
                .thenSucceed();
    }

    /** The input holds one test tank with exactly {@code mb} of water. */
    private static void inputHolds(GameTestHelper helper, AisleFixture aisle, int mb) {
        ItemStack input = station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT);
        helper.assertTrue(input.is(Items.NAUTILUS_SHELL) && input.getCount() == 1, "the tank waits in the input: "
                + input);
        helper.assertValueEqual(waterIn(input), mb, "it holds " + mb + " mB");
    }

    /** Millibuckets of water in one item of {@code stack}, 0 for none. */
    private static int waterIn(ItemStack stack) {
        return dev.wareworks.content.fluid.FluidContainers.contentsOf(stack)
                .filter(contents -> contents.fluid().equals(WATER))
                .map(dev.wareworks.content.fluid.FluidContainers.Contents::millibuckets).orElse(0);
    }

    /** A test tank already holding {@code mb} of water. */
    private static ItemStack testTankHolding(int mb) {
        return testTankHolding(Fluids.WATER, mb);
    }

    /** A test tank already holding {@code mb} of {@code fluid}. */
    private static ItemStack testTankHolding(net.minecraft.world.level.material.Fluid fluid, int mb) {
        ItemStack tank = GameTestComponents.testTank();
        tank.set(GameTestComponents.FLUID_CONTENT.get(), SimpleFluidContent.copyOf(new FluidStack(fluid, mb)));
        return tank;
    }

    /**
     * The census while a test tank fills: the fluid census is constant on every tick (a partly filled tank is a
     * container the census sees into), and the item census is constant once all test tanks are counted as one key,
     * since every pour gives the tank new components.
     */
    private static final class TankLedger {
        private final GameTestHelper helper;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;
        private int checks;

        private TankLedger(GameTestHelper helper) {
            this.helper = helper;
        }

        static TankLedger watch(GameTestHelper helper) {
            TankLedger ledger = new TankLedger(helper);
            helper.onEachTick(() -> {
                if (ledger.items != null)
                    ledger.check();
            });
            return ledger;
        }

        void start() {
            Map<ItemKey, Long> taken = ItemCensus.take(helper);
            fluid = FluidCensus.take(helper, taken);
            items = folded(taken);
        }

        int checks() {
            return checks;
        }

        private static Map<ItemKey, Long> folded(Map<ItemKey, Long> census) {
            Map<ItemKey, Long> result = new HashMap<>();
            ItemKey tank = ItemKey.of(GameTestComponents.testTank());
            census.forEach((key, count) -> result.merge(key.getItem() == Items.NAUTILUS_SHELL ? tank : key, count,
                    Long::sum));
            return result;
        }

        private void check() {
            Map<ItemKey, Long> actualItems = ItemCensus.take(helper);
            Map<FluidKey, Long> actualFluid = FluidCensus.take(helper, actualItems);
            Map<ItemKey, Long> actualFolded = folded(actualItems);
            checks++;
            if (!actualFolded.equals(items) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(actualFolded) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    // --- the screen (Task 4) ------------------------------------------------------------------------------------------

    /**
     * The select payload is resolved against the menu the player really has open: water is selected, a fluid without a
     * bucket (tea) is refused, another menu id, no player, another player's menu and a closed menu do nothing, a player
     * out of reach is refused, an empty fluid clears the selection, the budget is eight selections a tick, and a
     * payload with an empty stack decodes as "clear" instead of throwing. Without a warehouse the screen says so.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectPacketIsValidated(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        Player player = playerAt(helper);
        FluidKey tea = FluidKey.of(new FluidStack(AllFluids.TEA.get().getSource(), 1000));
        FluidFillingMenu[] menu = {openMenu(player, station)};
        helper.startSequence().thenExecute(() -> {
            int id = menu[0].containerId;
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, id, Optional.of(WATER)), Optional.of(true),
                    "water is selected");
            helper.assertValueEqual(station.selectedFluid(), Optional.of(WATER), "the station fills with water");
            UUID demand = station.demandId();
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, id, Optional.of(tea)), Optional.of(false),
                    "tea has no bucket and is refused");
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, id + 1, Optional.of(LAVA)),
                    Optional.empty(), "another menu id does nothing");
            helper.assertValueEqual(FluidFillingMenu.submitSelect(null, id, Optional.of(LAVA)), Optional.empty(),
                    "no player does nothing");
            helper.assertValueEqual(FluidFillingMenu.submitSelect(playerAt(helper), id, Optional.of(LAVA)),
                    Optional.empty(), "another player's menu does nothing");
            helper.assertValueEqual(station.selectedFluid(), Optional.of(WATER), "water is still selected");
            helper.assertValueEqual(station.demandId(), demand, "and the demand is the same");
            helper.assertValueEqual(station.screenState().status(), FluidFillingScreenState.Status.NO_WAREHOUSE,
                    "a lone station says it is no member of a warehouse");
            helper.assertTrue(station.screenState().rows().isEmpty(), "and lists no fluid");
            player.containerMenu = player.inventoryMenu;
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, id, Optional.of(LAVA)), Optional.empty(),
                    "a closed menu does nothing");
            menu[0] = openMenu(player, station);
            Vec3 away = Vec3.atCenterOf(helper.absolutePos(LONE)).add(MOVED_AWAY, 0.0, 0.0);
            player.moveTo(away.x, away.y, away.z);
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, menu[0].containerId, Optional.of(LAVA)),
                    Optional.of(false), "out of reach is refused");
            Vec3 back = Vec3.atCenterOf(helper.absolutePos(LONE));
            player.moveTo(back.x, back.y, back.z);
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, menu[0].containerId, Optional.empty()),
                    Optional.of(true), "an empty fluid clears the selection");
            helper.assertTrue(station.selectedFluid().isEmpty(), "nothing is selected");
            helper.assertFalse(station.demandId().equals(demand), "the old demand is over");
            assertSelectPayloadDecodesAnEmptyStack(helper);
        }).thenIdle(1).thenExecute(() -> {
            int id = menu[0].containerId;
            for (int i = 0; i < FluidFillingMenu.MAX_SELECTIONS_PER_TICK; i++)
                helper.assertTrue(FluidFillingMenu.submitSelect(player, id, Optional.of(i % 2 == 0 ? LAVA : WATER))
                        .isPresent(), "selection " + i + " is answered");
            helper.assertValueEqual(FluidFillingMenu.submitSelect(player, id, Optional.of(LAVA)), Optional.empty(),
                    "the ninth selection in a tick is dropped");
            helper.assertValueEqual(station.selectedFluid(), Optional.of(WATER), "the eighth stands");
        }).thenSucceed();
    }

    /**
     * The menu's slots: a shift-click moves a container the station takes from the inventory into the input and leaves
     * stone where it is, and the output's 16 water buckets leave one per move (a shift-click, a number-key swap into
     * an empty hotbar slot) and never into a filled hotbar slot, so no oversized stack reaches the player.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void menuSlotsMoveOneStackAtATime(GameTestHelper helper) {
        FluidFillingStationBlockEntity station = place(helper, Direction.NORTH);
        station.select(Optional.of(WATER));
        Player player = playerAt(helper);
        FluidFillingMenu menu = openMenu(player, station);
        int firstPlayerSlot = 2;
        player.getInventory().setItem(9, new ItemStack(Items.BUCKET, 3));
        player.getInventory().setItem(10, new ItemStack(Items.STONE, 5));
        menu.quickMoveStack(player, firstPlayerSlot);
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.INPUT).getCount(), 3,
                "three buckets went into the input");
        helper.assertTrue(player.getInventory().getItem(9).isEmpty(), "and left the inventory");
        helper.assertValueEqual(station.queue().count(), 3, "the queue counts them");
        menu.quickMoveStack(player, firstPlayerSlot + 1);
        helper.assertValueEqual(player.getInventory().getItem(10).getCount(), 5, "stone stays in the inventory");

        station.slots().setStackInSlot(FluidFillingStationBlockEntity.OUTPUT, new ItemStack(Items.WATER_BUCKET, 16));
        ItemStack moved = menu.quickMoveStack(player, FluidFillingMenu.OUTPUT_SLOT);
        helper.assertValueEqual(moved.getCount(), 1, "a shift-click moves one water bucket");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).getCount(), 15,
                "fifteen are left");
        player.getInventory().setItem(0, ItemStack.EMPTY);
        menu.clicked(FluidFillingMenu.OUTPUT_SLOT, 0, ClickType.SWAP, player);
        helper.assertValueEqual(player.getInventory().getItem(0).getCount(), 1, "a swap takes one into the hotbar");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).getCount(), 14,
                "fourteen are left");
        menu.clicked(FluidFillingMenu.OUTPUT_SLOT, 0, ClickType.SWAP, player);
        helper.assertValueEqual(player.getInventory().getItem(0).getCount(), 1, "a filled hotbar slot takes none");
        helper.assertValueEqual(station.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT).getCount(), 14,
                "fourteen stay");
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            helper.assertTrue(stack.getCount() <= stack.getMaxStackSize(), "no oversized stack in slot " + slot);
        }
        helper.succeed();
    }

    /**
     * Three bays of 500 mB water hold 1500 together, but a bucket's trip comes out of one bay: no trip, the reason is
     * {@code NOT_IN_STOCK}, no work is kept awake, and the screen lists 1500 mB of water and says the same.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void baysEachBelowOneContainerAreNotInStock(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, BAY_2, BAY_3);
        Ledger ledger = Ledger.watch(helper, aisle, BUCKET, WATER_BUCKET, 0);
        FluidOutputDeliveryGameTests.Delivers delivers = FluidOutputDeliveryGameTests.Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 500);
                    fillBay(helper, aisle, BAY_2, 500);
                    fillBay(helper, aisle, BAY_3, 500);
                })
                .thenWaitUntil(() -> indexed(helper, aisle, 1500))
                .thenExecute(() -> {
                    station(aisle).slots().insertItem(FluidFillingStationBlockEntity.INPUT,
                            new ItemStack(Items.BUCKET), false);
                    ledger.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(STATION),
                        Optional.of(NoJobReason.NOT_IN_STOCK), "the station waits for stock"))
                .thenExecuteAfter(200, () -> {
                    helper.assertValueEqual(delivers.count(), 0, "no trip: " + delivers.all());
                    helper.assertTrue(aisle.controller().fluidOutputNeeds().isEmpty(), "no need is planned");
                    helper.assertFalse(aisle.controller().hasFluidOutputWork(), "and no work kept awake");
                    FluidFillingScreenState state = station(aisle).screenState();
                    helper.assertValueEqual(state.status(), FluidFillingScreenState.Status.NOT_IN_STOCK,
                            "the screen names the reason");
                    helper.assertValueEqual(state.rowOf(WATER).map(FluidFillingScreenState.Row::storedMb),
                            Optional.of(1500L), "and lists the water the bays hold");
                    for (RackPosition bay : new RackPosition[] {BAY, BAY_2, BAY_3})
                        helper.assertValueEqual(bayAt(helper, aisle, bay).millibuckets(), 500, "bay " + bay);
                })
                .thenSucceed();
    }

    private static void assertSelectPayloadDecodesAnEmptyStack(GameTestHelper helper) {
        RegistryFriendlyByteBuf buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),
                helper.getLevel().registryAccess());
        try {
            FluidFillingSelectPayload.STREAM_CODEC.encode(buffer, new FluidFillingSelectPayload(7, Optional.of(WATER)));
            FluidFillingSelectPayload read = FluidFillingSelectPayload.STREAM_CODEC.decode(buffer);
            helper.assertValueEqual(read.containerId(), 7, "the menu id");
            helper.assertValueEqual(read.fluid(), Optional.of(WATER), "water reads as water");
            helper.assertValueEqual(buffer.readableBytes(), 0, "and reads the whole buffer");
            buffer.clear();
            buffer.writeVarInt(7);
            FluidStack.OPTIONAL_STREAM_CODEC.encode(buffer, FluidStack.EMPTY);
            FluidFillingSelectPayload empty = FluidFillingSelectPayload.STREAM_CODEC.decode(buffer);
            helper.assertTrue(empty.fluid().isEmpty(), "an empty stack reads as a cleared selection");
            helper.assertValueEqual(buffer.readableBytes(), 0, "and reads the whole buffer too");
        } finally {
            buffer.release();
        }
    }

    private static Player playerAt(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        Vec3 center = Vec3.atCenterOf(helper.absolutePos(LONE));
        player.moveTo(center.x, center.y, center.z);
        return player;
    }

    /** The menu a player has open, as {@code FluidFillingStationBlockEntity#openScreen} builds it on the server. */
    private static FluidFillingMenu openMenu(Player player, FluidFillingStationBlockEntity station) {
        FluidFillingMenu menu = FluidFillingMenu.create(player.containerMenu.containerId + 1, player.getInventory(),
                station);
        player.containerMenu = menu;
        return menu;
    }

    private static FluidFillingStationBlockEntity place(GameTestHelper helper, Direction facing) {
        Clearable.tryClear(helper.getLevel().getBlockEntity(helper.absolutePos(LONE)));
        helper.setBlock(LONE, Blocks.AIR);
        helper.setBlock(LONE, WareworksBlocks.FLUID_FILLING_STATION.getDefaultState()
                .setValue(FluidFillingStationBlock.FACING, facing));
        FluidFillingStationBlockEntity be = WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(
                helper.getLevel(), helper.absolutePos(LONE));
        if (be == null)
            throw new AssertionError("no fluid filling station at " + LONE);
        return be;
    }

    private static FluidFillingStationBlockEntity fresh(GameTestHelper helper) {
        return new FluidFillingStationBlockEntity(WareworksBlockEntityTypes.FLUID_FILLING_STATION.get(),
                helper.absolutePos(LONE), helper.getBlockState(LONE));
    }

    private static IItemHandler viewAt(GameTestHelper helper, Direction side) {
        return helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, helper.absolutePos(LONE), side);
    }

    /** A warehouse with a tank crane (or not), copper bays at {@code bays} and a water station at {@link #STATION}. */
    private static AisleFixture warehouse(GameTestHelper helper, boolean tank, RackPosition... bays) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        for (RackPosition bay : bays)
            helper.setBlock(aisle.rackPos(bay), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, aisle.sideDirection(bay)));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
        aisle.fillingStation(STATION);
        aisle.fillingStationAt(STATION).select(Optional.of(WATER));
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    private static void ready(GameTestHelper helper, AisleFixture aisle) {
        CraneTankPlanGameTests.ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 1, "the station joined");
        helper.assertTrue(aisle.controller().isLiveFluidDemand(station(aisle).demandId()), "its demand is live");
    }

    private static void indexed(GameTestHelper helper, AisleFixture aisle, long mb) {
        helper.assertValueEqual(aisle.controller().availableFluid(WATER), mb, "the water is indexed");
    }

    private static FluidFillingStationBlockEntity station(AisleFixture aisle) {
        return aisle.fillingStationAt(STATION);
    }

    private static dev.wareworks.content.storage.FluidBayBlockEntity bayAt(GameTestHelper helper, AisleFixture aisle,
            RackPosition rack) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, rack);
    }

    private static void fillBay(GameTestHelper helper, AisleFixture aisle, RackPosition rack, int mb) {
        CraneTankPlanGameTests.fill(helper, bayAt(helper, aisle, rack), Fluids.WATER, mb);
    }

    /** The output holds {@code count} of {@code item}, and the crane is idle with an empty tank. */
    private static void filled(GameTestHelper helper, AisleFixture aisle, net.minecraft.world.item.Item item,
            int count) {
        ItemStack output = station(aisle).slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
        helper.assertTrue(output.is(item) && output.getCount() == count, "the output holds " + count + " " + item
                + ": " + output);
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
    }

    /** The crane is idle with an empty tank and the bay holds {@code mb} again. */
    private static void idleWithBay(GameTestHelper helper, AisleFixture aisle, int mb) {
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
        helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), mb, "the fluid came back");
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

    /**
     * The item census and the fluid census, checked on every tick once {@link #start()} took them. Each filled
     * container that appears in the station's output slot is declared before the check in the same tick: one
     * {@code empty} less, one {@code filled} more, and {@code vanishMb} of water less for a container a fluid census
     * cannot see into (a water bottle).
     */
    private static final class Ledger {
        private final GameTestHelper helper;
        private final Supplier<FluidFillingStationBlockEntity> station;
        private final ItemKey empty;
        private final ItemKey filled;
        private final int vanishMb;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;
        private int seen;
        private long vanished;

        private Ledger(GameTestHelper helper, Supplier<FluidFillingStationBlockEntity> station, ItemKey empty,
                ItemKey filled, int vanishMb) {
            this.helper = helper;
            this.station = station;
            this.empty = empty;
            this.filled = filled;
            this.vanishMb = vanishMb;
        }

        static Ledger watch(GameTestHelper helper, AisleFixture aisle, ItemKey empty, ItemKey filled, int vanishMb) {
            Ledger ledger = new Ledger(helper, () -> WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(
                    helper.getLevel(), aisle.absoluteRackPos(STATION)), empty, filled, vanishMb);
            helper.onEachTick(() -> {
                if (ledger.items != null)
                    ledger.check();
            });
            return ledger;
        }

        void start() {
            items = ItemCensus.take(helper);
            fluid = FluidCensus.take(helper, items);
            seen = outputCount();
        }

        void item(ItemKey key, long delta) {
            if (items != null)
                ItemCensus.change(items, key, delta);
        }

        long vanished() {
            return vanished;
        }

        private int outputCount() {
            FluidFillingStationBlockEntity be = station.get();
            if (be == null)
                return seen;
            ItemStack output = be.slots().getStackInSlot(FluidFillingStationBlockEntity.OUTPUT);
            return filled.matches(output) ? output.getCount() : 0;
        }

        private void check() {
            int now = outputCount();
            if (now != seen) {
                int delta = now - seen;
                ItemCensus.change(items, empty, -delta);
                ItemCensus.change(items, filled, delta);
                if (vanishMb > 0) {
                    FluidCensus.change(fluid, WATER, -(long) vanishMb * delta);
                    vanished += (long) vanishMb * delta;
                }
                seen = now;
            }
            Map<ItemKey, Long> actualItems = ItemCensus.take(helper);
            Map<FluidKey, Long> actualFluid = FluidCensus.take(helper, actualItems);
            if (!actualItems.equals(items) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(actualItems) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }
    }
}
