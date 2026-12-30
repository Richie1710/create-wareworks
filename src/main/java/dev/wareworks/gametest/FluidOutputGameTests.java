package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBoard;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.crane.CraneFluidTankItem;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidAmountBehaviour;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidFillingStationBlockEntity;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.FluidOutputBlock;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.FluidOutputFilterBehaviour;
import dev.wareworks.content.station.FluidStationGoggleSummary;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.Clearable;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the fluid output block (issue #77, ADR-094, Task 5): it joins an aisle as a {@code FLUID_OUTPUT}, its
 * filter takes only containers whose fluid travels through its bucket, its amount box defaults to a bucket and clamps,
 * each rising redstone edge orders the amount (capped by the configured open requests), a crane's pour reaches only the
 * released tank and only of the filter fluid, pipes only drain the released tank, a Crane Fluid Tank and a wrench
 * bypass both boxes, its state survives a save and a schematic print, and a break loses exactly the released tank with
 * a log line. Crane deliveries are Task 6's.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidOutputGameTests {
    /** The batch of the tests that override the server config (they would see each other's overrides otherwise). */
    static final String CONFIG_BATCH = "wareworksFluidOutputConfig";
    private static final BlockPos LONE = new BlockPos(3, BASE_Y, 3);
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final RackPosition OUTPUT_RACK = new RackPosition(3, 1, Side.RIGHT);
    /** Ticks a test waits before reading {@link LogCapture}: log4j may deliver an event on another thread. */
    private static final int LOG_TICKS = 3;
    /** The creative motor's speed for the drain test: fast enough to move a bucket well inside the time limit. */
    private static final int FAST_RPM = 128;
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);

    private FluidOutputGameTests() {
    }

    /** An aligned output joins the aisle as a fluid output (no item output), and leaves it when it is broken. */
    @GameTest(template = AISLE_16X10X7)
    public static void outputJoinsAsFluidOutput(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(false);
        aisle.fluidOutput(OUTPUT_RACK);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    CraneTankPlanGameTests.ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 1, "one fluid output");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidOutputStations().getFirst().position(),
                            OUTPUT_RACK, "at its rack position");
                    FluidOutputBlockEntity output = aisle.fluidOutputAt(OUTPUT_RACK);
                    helper.assertValueEqual(output.locationKind(), LocationKind.FLUID_OUTPUT, "of kind FLUID_OUTPUT");
                    helper.assertValueEqual(aisle.controller().outputStations().size(), 0, "and no item output");
                    aisle.breakBlock(aisle.rackPos(OUTPUT_RACK));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 0,
                        "the broken output left the aisle"))
                .thenSucceed();
    }

    /**
     * A water bucket is a filter and names water; a lava bucket replaces it; a stick, Create's List Filter and a Crane
     * Fluid Tank (no item fluid capability) are refused and leave the filter as it was; an empty stack clears it.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void filterTakesOnlyFluidContainers(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        FluidOutputFilterBehaviour filter = output.filterBehaviour();
        helper.assertValueEqual(output.filterFluid(), Optional.empty(), "no filter at first");
        helper.assertTrue(filter.setFilter(new ItemStack(Items.WATER_BUCKET)), "a water bucket is accepted");
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "the filter names water");
        helper.assertFalse(filter.setFilter(new ItemStack(Items.STICK)), "a stick is refused");
        helper.assertFalse(filter.setFilter(AllItems.FILTER.asStack()), "a List Filter is refused");
        helper.assertFalse(filter.setFilter(CraneFluidTankItem.withContent(Optional.of(WATER), 1000)),
                "a Crane Fluid Tank is no filter");
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "the refusals kept the water");
        helper.assertTrue(filter.setFilter(new ItemStack(Items.LAVA_BUCKET)), "a lava bucket is accepted");
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the filter names lava");
        helper.assertTrue(filter.setFilter(ItemStack.EMPTY), "an empty hand clears the filter");
        helper.assertValueEqual(output.filterFluid(), Optional.empty(), "no filter any more");
        helper.succeed();
    }

    /**
     * A fresh output orders one bucket per pulse; row 1 column 30 of the board is 750 mB and reads back as that cell; a
     * saved {@code AmountMb} of 9999 loads as 4000, a missing one as 1000.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void amountDefaultsToOneBucketAndClamps(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        FluidAmountBehaviour amount = output.amountBehaviour();
        helper.assertValueEqual(output.amountMb(), 1000, "a fresh output orders one bucket");
        helper.assertValueEqual(amount.getValueSettings(), new ValueSettings(2, 10), "shown as row 2, column 10");
        amount.setValueSettings(null, new ValueSettings(1, 30), false);
        helper.assertValueEqual(output.amountMb(), 750, "row 1 column 30 is 750 mB");
        helper.assertValueEqual(amount.getValueSettings(), new ValueSettings(1, 30), "and reads back as that cell");
        amount.setValueSettings(null, new ValueSettings(0, 7), false);
        helper.assertValueEqual(output.amountMb(), 7, "row 0 counts single millibuckets");

        CompoundTag saved = output.saveWithFullMetadata(registries);
        helper.assertValueEqual(saved.getInt(FluidAmountBehaviour.AMOUNT_TAG), 7, "saved as AmountMb");
        amount.setValueSettings(null, new ValueSettings(2, 10), false);
        helper.assertFalse(output.saveWithFullMetadata(registries).contains(FluidAmountBehaviour.AMOUNT_TAG),
                "the default amount writes nothing");
        FluidOutputBlockEntity loaded = fresh(helper);
        CompoundTag tooMuch = saved.copy();
        tooMuch.putInt(FluidAmountBehaviour.AMOUNT_TAG, 9999);
        loaded.loadWithComponents(tooMuch, registries);
        helper.assertValueEqual(loaded.amountMb(), 4000, "9999 loads as 4000");
        CompoundTag missing = saved.copy();
        missing.remove(FluidAmountBehaviour.AMOUNT_TAG);
        loaded.loadWithComponents(missing, registries);
        helper.assertValueEqual(loaded.amountMb(), 1000, "a missing amount loads as one bucket");
        helper.succeed();
    }

    /** Lever on, off, on: two pulses, 2000 mB pending; a neighbour update while the lever is held adds nothing. */
    @GameTest(template = EMPTY_7X5X7)
    public static void risingEdgeAddsOnePulse(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        BlockPos lever = LONE.east();
        helper.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
        helper.pullLever(lever);
        helper.assertValueEqual(output.pendingMb(), 1000, "the first rising edge orders a bucket");
        helper.assertTrue(helper.getBlockState(LONE).getValue(FluidOutputBlock.POWERED), "the signal is stored");
        helper.pullLever(lever);
        helper.assertValueEqual(output.pendingMb(), 1000, "the falling edge orders nothing");
        helper.pullLever(lever);
        helper.assertValueEqual(output.pendingMb(), 2000, "the second rising edge orders another bucket");
        helper.setBlock(LONE.west(), Blocks.STONE);
        helper.assertValueEqual(output.pendingMb(), 2000, "a held signal adds nothing on another update");
        FluidCensus.assertEquals(helper, Map.of(), "a pulse moves no fluid without a stock");
        helper.succeed();
    }

    /** With {@code maxOpenRequestsPerOutput} 2, five rising edges at 1000 mB leave 2000 mB pending. */
    @GameTest(template = EMPTY_7X5X7, batch = CONFIG_BATCH)
    public static void pulsesAreCapped(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.maxOpenRequestsPerOutput, 2);
        try {
            FluidOutputBlockEntity output = place(helper, Direction.NORTH);
            output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
            BlockPos lever = LONE.east();
            helper.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
            for (int edge = 0; edge < 5; edge++) {
                helper.pullLever(lever);
                helper.pullLever(lever);
            }
            helper.assertValueEqual(output.pendingMb(), 2000, "five pulses are capped at two buckets");
        } finally {
            ConfigOverrides.restoreAll();
        }
        helper.succeed();
    }

    /** Restores the config even when a test of {@link #CONFIG_BATCH} fails before its own restore. */
    @AfterBatch(batch = CONFIG_BATCH)
    public static void restoreConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    /**
     * An output placed beside a redstone block stores the signal without ordering: a later neighbour update is no edge.
     * Taking the redstone block away and back is one pulse.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void placedPoweredIsNoPulse(GameTestHelper helper) {
        BlockPos power = LONE.east();
        helper.setBlock(power, Blocks.REDSTONE_BLOCK);
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        helper.assertTrue(helper.getBlockState(LONE).getValue(FluidOutputBlock.POWERED),
                "placement stored the signal");
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        helper.setBlock(LONE.west(), Blocks.STONE);
        helper.assertValueEqual(output.pendingMb(), 0, "placed powered is no pulse");
        helper.setBlock(power, Blocks.AIR);
        helper.setBlock(power, Blocks.REDSTONE_BLOCK);
        helper.assertValueEqual(output.pendingMb(), 1000, "a real rising edge orders a bucket");
        helper.succeed();
    }

    /**
     * A crane's pour of 1000 mB for a pending bucket lands in the released tank; a real Create pump on the back draws it
     * into a Create Fluid Tank. No face fills, the aisle face has no handler, and the census holds throughout.
     */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 200)
    public static void pipesOnlyDrainTheReleasedTank(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.pendingMb(), 1000, "one bucket pending");
        helper.assertValueEqual(output.cranePour(WATER, 1000, true), 1000, "the simulated pour takes the bucket");
        helper.assertValueEqual(output.cranePour(WATER, 1000, false), 1000, "the pour takes the bucket");
        helper.assertValueEqual(output.released().millibuckets(), 1000, "into the released tank");
        helper.assertValueEqual(output.pendingMb(), 0, "nothing pending any more");
        helper.assertValueEqual(output.cranePour(WATER, 1000, false), 0, "no more without a pulse or a stock");
        Map<FluidKey, Long> expected = FluidCensus.of(WATER, 1000);
        FluidCensus.assertEquals(helper, expected, "the census sees the released tank");
        helper.assertTrue(handlerAt(helper, LONE, Direction.NORTH) == null, "the aisle face answers no handler");
        IFluidHandler census = handlerAt(helper, LONE, null);
        helper.assertTrue(census != null, "a null query answers");
        helper.assertTrue(census.drain(1000, FluidAction.SIMULATE).isEmpty(), "the null view drains nothing");
        for (Direction side : new Direction[] { null, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP,
                Direction.DOWN }) {
            IFluidHandler handler = handlerAt(helper, LONE, side);
            helper.assertValueEqual(handler.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 0,
                    "nothing fills at " + side);
        }
        BlockPos tank = placePumpLine(helper, Direction.NORTH);
        helper.succeedWhen(() -> {
            helper.assertTrue(output.released().isEmpty(), "the released tank is not empty yet");
            FluidStack inTank = createdTankContents(helper, tank);
            helper.assertTrue(inTank.is(Fluids.WATER) && inTank.getAmount() == 1000,
                    "the Create tank holds 1000 mB of water: " + inTank.getAmount());
            FluidCensus.assertEquals(helper, expected, "after the pump");
        });
    }

    /** With a water filter and a bucket pending, lava is not poured, simulated or real. */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrongFluidIsNotPoured(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.cranePour(LAVA, 500, true), 0, "no lava, simulated");
        helper.assertValueEqual(output.cranePour(LAVA, 500, false), 0, "no lava, for real");
        helper.assertTrue(output.released().isEmpty(), "nothing got in");
        helper.assertValueEqual(output.pendingMb(), 1000, "the bucket still waits");
        helper.assertFalse(output.wantsFluid(LAVA), "the output does not want lava");
        helper.assertTrue(output.wantsFluid(WATER), "it wants water");
        helper.assertFalse(output.acceptsDelivery(output.demandId(), LAVA), "no lava delivery");
        helper.assertTrue(output.acceptsDelivery(output.demandId(), WATER), "a water delivery for its demand");
        helper.assertFalse(output.acceptsDelivery(UUID.randomUUID(), WATER), "but not for another demand");
        helper.succeed();
    }

    /** Released tank, pending pulses, demand id, amount and filter load back exactly. */
    @GameTest(template = EMPTY_7X5X7)
    public static void outputSurvivesSaveAndLoad(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.amountBehaviour().setValueSettings(null, new ValueSettings(1, 30), false);
        output.setMakesFluid(true);
        output.onRedstoneChanged(true);
        output.cranePour(WATER, 500, false);
        helper.assertValueEqual(output.pendingMb(), 250, "750 ordered, 500 poured");
        CompoundTag saved = output.saveWithFullMetadata(registries);
        FluidOutputBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        helper.assertValueEqual(loaded.released().fluid(), Optional.of(WATER), "the released water loads");
        helper.assertValueEqual(loaded.released().millibuckets(), 500, "500 mB of it");
        helper.assertValueEqual(loaded.pendingMb(), 250, "the pending 250 mB load");
        helper.assertValueEqual(loaded.demandId(), output.demandId(), "the demand id loads");
        helper.assertValueEqual(loaded.amountMb(), 750, "the amount loads");
        helper.assertValueEqual(loaded.filterFluid(), Optional.of(WATER), "the filter loads");
        helper.assertTrue(loaded.makesFluid(), "the make option loads");
        helper.succeed();
    }

    /**
     * Two pulses at 1000 mB, then the amount lowered to 250 mB: the save keeps 2000 mB pending, and the load warns
     * about nothing.
     */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void loweredAmountKeepsWaitingPulses(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.pendingMb(), 2000, "two buckets pending");
        output.amountBehaviour().setValueSettings(null, new ValueSettings(1, 10), false);
        helper.assertValueEqual(output.amountMb(), 250, "the amount is 250 mB now");
        helper.assertValueEqual(output.pendingMb(), 2000, "the waiting pulses are kept");
        CompoundTag saved = output.saveWithFullMetadata(registries);
        FluidOutputBlockEntity loaded = fresh(helper);
        LogCapture log = LogCapture.ofWarnings();
        try {
            loaded.loadWithComponents(saved, registries);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertValueEqual(loaded.pendingMb(), 2000, "2000 mB pending after the load");
            helper.assertTrue(LogCapture.firstContaining(recorded, "fluid output") == null,
                    "no warning about the output: " + recorded);
            helper.succeed();
        });
    }

    /**
     * Create runs the filter callback on every accepted set. Clicking the same water bucket into the slot again (or
     * pasting the same filter from a clipboard) is no filter change: the waiting pulses and the demand id stay, so no
     * delivery under way is cancelled.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void sameFilterAgainKeepsPulses(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.pendingMb(), 2000, "two buckets pending");
        UUID demand = output.demandId();
        helper.assertTrue(output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET)), "the set is accepted");
        helper.assertValueEqual(output.pendingMb(), 2000, "the same filter again keeps the pulses");
        helper.assertValueEqual(output.demandId(), demand, "and the demand id");
        helper.assertTrue(output.filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET)), "lava is accepted");
        helper.assertValueEqual(output.pendingMb(), 0, "another fluid drops the pulses");
        helper.assertFalse(output.demandId().equals(demand), "and renews the demand id");
        helper.succeed();
    }

    /**
     * Create's {@code FilteringBehaviour#read} sets the filter without the callback. A print onto a standing output
     * with the same filter keeps its pulses ({@code schematicPrintKeepsTheOutput}); a print without a filter clears it
     * and counts as a filter change: the pulses for the old fluid are dropped and the demand id renewed.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void printWithoutAFilterDropsThePulses(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.pendingMb(), 1000, "one bucket pending");
        UUID demand = output.demandId();
        CompoundTag safe = new CompoundTag();
        output.writeSafe(safe, registries);
        safe.remove("Filter");
        output.loadWithComponents(safe, registries);
        helper.assertValueEqual(output.filterFluid(), Optional.empty(), "the print cleared the filter");
        helper.assertValueEqual(output.pendingMb(), 0, "and dropped the pulses");
        helper.assertFalse(output.demandId().equals(demand), "and renewed the demand id");
        helper.succeed();
    }

    /**
     * A schematic print hands a standing output only the safe settings tag (filter and amount): its tanks, pending
     * pulses and demand id stay. {@code clearContent} then empties the tanks and the pending pulses.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicPrintKeepsTheOutput(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.onRedstoneChanged(true);
        output.cranePour(WATER, 1000, false);
        output.amountBehaviour().setValueSettings(null, new ValueSettings(1, 30), false);
        output.onRedstoneChanged(true);
        output.setMakesFluid(true);
        UUID demand = output.demandId();
        helper.assertValueEqual(output.released().millibuckets(), 1000, "1000 mB released");
        helper.assertValueEqual(output.pendingMb(), 750, "750 mB pending");
        CompoundTag safe = new CompoundTag();
        output.writeSafe(safe, registries);
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.RELEASED_TANK_TAG), "a schematic carries no fluid");
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.STOCK_TANK_TAG), "nor a stock");
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.PENDING_TAG), "nor pulses");
        helper.assertFalse(safe.contains(FluidOutputBlockEntity.DEMAND_TAG), "nor a demand id");
        helper.assertTrue(safe.contains(FluidAmountBehaviour.AMOUNT_TAG), "but the amount");
        helper.assertTrue(safe.contains("Filter"), "and the filter");
        helper.assertTrue(safe.getBoolean(FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "and the make option");
        CompoundTag safeOff = safe.copy();
        safeOff.remove(FluidOutputFilterBehaviour.MAKE_FLUID_TAG);
        output.loadWithComponents(safe, registries);
        helper.assertValueEqual(output.released().millibuckets(), 1000, "the print kept the released tank");
        helper.assertValueEqual(output.pendingMb(), 750, "and the pulses");
        helper.assertValueEqual(output.amountMb(), 750, "and the amount");
        helper.assertValueEqual(output.demandId(), demand, "and the demand id");
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "and the filter");
        helper.assertTrue(output.makesFluid(), "and the make option");
        output.loadWithComponents(safeOff, registries);
        helper.assertFalse(output.makesFluid(), "a print from an output with the option off turns it off");
        helper.assertValueEqual(output.pendingMb(), 750, "and keeps the pulses");
        helper.assertValueEqual(output.demandId(), demand, "and the demand id");
        FluidCensus.assertEquals(helper, FluidCensus.of(WATER, 1000), "after the print");
        output.clearContent();
        helper.assertTrue(output.released().isEmpty() && output.stock().isEmpty(), "cleared tanks");
        helper.assertValueEqual(output.pendingMb(), 0, "no pulses after a clear");
        FluidCensus.assertEquals(helper, Map.of(), "the census dropped by exactly the released tank");
        helper.succeed();
    }

    /**
     * The filter refuses a fluid a crane job could not name: water carrying a data component a plain water bucket does
     * not carry, and Create's tea, which has no bucket. No item in the game hands out such a fluid through its item
     * capability, so the fluid rule the stack predicate rests on is asked directly; plain water passes.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void filterRefusesAComponentFluid(GameTestHelper helper) {
        FluidStack named = new FluidStack(Fluids.WATER, 1000);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Holy Water"));
        helper.assertFalse(FluidOutputFilterBehaviour.acceptsFluid(FluidKey.of(named)), "named water is refused");
        helper.assertFalse(FluidOutputFilterBehaviour.acceptsFluid(
                FluidKey.of(new FluidStack(AllFluids.TEA.get().getSource(), 1000))), "tea is refused");
        helper.assertTrue(FluidOutputFilterBehaviour.acceptsFluid(WATER), "plain water is accepted");
        helper.assertTrue(FluidOutputFilterBehaviour.acceptsAsFilter(new ItemStack(Items.WATER_BUCKET)),
                "and its bucket is a filter");
        helper.succeed();
    }

    /** A Crane Fluid Tank and Create's wrench bypass both boxes; a water bucket and an empty hand do not. */
    @GameTest(template = EMPTY_7X5X7)
    public static void tankAndWrenchBypassTheBoxes(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        ItemStack tank = WareworksItems.CRANE_FLUID_TANK.asStack();
        ItemStack wrench = AllItems.WRENCH.asStack();
        ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
        for (ValueSettingsBehaviour box : List.<ValueSettingsBehaviour>of(output.filterBehaviour(),
                output.amountBehaviour())) {
            String name = box.getClass().getSimpleName();
            helper.assertTrue(box.bypassesInput(tank), name + " lets the tank through");
            helper.assertTrue(box.bypassesInput(wrench), name + " lets the wrench through");
            helper.assertFalse(box.bypassesInput(bucket), name + " keeps a water bucket");
            helper.assertFalse(box.bypassesInput(ItemStack.EMPTY), name + " keeps an empty hand");
        }
        helper.succeed();
    }

    // --- the make option (issue #84, ADR-098) ------------------------------------------------------------------------

    /** An output at its defaults writes no make option anywhere and does not make; a filling station never makes. */
    @GameTest(template = EMPTY_7X5X7)
    public static void defaultOutputWritesNoMakeFluid(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        helper.assertFalse(output.makesFluid(), "off by default");
        CompoundTag saved = output.saveWithFullMetadata(registries);
        helper.assertFalse(containsKeyDeep(saved, FluidOutputFilterBehaviour.MAKE_FLUID_TAG),
                "no MakeFluid in the save: " + saved);
        CompoundTag safe = new CompoundTag();
        output.writeSafe(safe, registries);
        helper.assertFalse(containsKeyDeep(safe, FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "nor in a schematic");
        BlockPos stationPos = LONE.east(2);
        helper.setBlock(stationPos, WareworksBlocks.FLUID_FILLING_STATION.getDefaultState());
        FluidFillingStationBlockEntity station = WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(
                helper.getLevel(), helper.absolutePos(stationPos));
        if (station == null)
            throw new AssertionError("no filling station at " + stationPos);
        helper.assertFalse(station.makesFluid(), "a filling station never makes");
        helper.succeed();
    }

    /** Row 1 of the filter board turns the option on, row 0 off; the filter and Create's count stay as they were. */
    @GameTest(template = EMPTY_7X5X7)
    public static void boardRowSetsTheOption(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        FluidOutputFilterBehaviour filter = output.filterBehaviour();
        filter.setFilter(new ItemStack(Items.WATER_BUCKET));
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        int count = filter.getAmount();
        helper.assertValueEqual(filter.getValueSettings().row(), 0, "the cursor opens on row 0");
        filter.setValueSettings(player, new ValueSettings(1, 1), false);
        helper.assertTrue(output.makesFluid(), "row 1 turns the option on");
        helper.assertValueEqual(filter.getValueSettings().row(), 1, "and the cursor opens on row 1");
        helper.assertValueEqual(output.filterFluid(), Optional.of(WATER), "the filter is unchanged");
        helper.assertValueEqual(filter.getAmount(), count, "and so is Create's count");
        filter.setValueSettings(player, new ValueSettings(0, 1), false);
        helper.assertFalse(output.makesFluid(), "row 0 turns it off");
        helper.assertValueEqual(filter.getAmount(), count, "the count is still unchanged");
        ValueSettingsBoard board = filter.createBoard(player, filterSlotHit(output));
        helper.assertValueEqual(board.rows().size(), 2, "two rows");
        helper.assertValueEqual(board.maxValue(), 1, "one column");
        helper.assertTrue(filter.acceptsValueSettings(), "the board is reachable");
        helper.assertTrue(filter.isCountVisible(), "and its hint is shown");
        helper.assertValueEqual(filter.getCountLabelForValueBox().getString(), "", "no count on the box");
        helper.succeed();
    }

    /**
     * A funnel's clipboard carries Create's generic {@code Row} 1 ("exactly") and {@code Value} 16: it sets the filter
     * but never the option, neither on nor off.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void funnelClipboardLeavesTheOptionOff(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        CompoundTag funnel = new CompoundTag();
        funnel.put("Filter", new ItemStack(Items.LAVA_BUCKET).saveOptional(registries));
        funnel.putInt("Row", 1);
        funnel.putInt("Value", 16);
        helper.assertTrue(output.filterBehaviour().readFromClipboard(registries, funnel, player, Direction.SOUTH, false),
                "the paste is taken");
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the filter is lava");
        helper.assertFalse(output.makesFluid(), "the funnel's row did not switch the option on");
        output.setMakesFluid(true);
        output.filterBehaviour().readFromClipboard(registries, funnel, player, Direction.SOUTH, false);
        helper.assertTrue(output.makesFluid(), "nor off");
        helper.succeed();
    }

    /** An output's clipboard carries the option, on and off, without Create's generic pair. */
    @GameTest(template = EMPTY_7X5X7)
    public static void outputClipboardCarriesTheOption(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        FluidOutputBlockEntity a = place(helper, Direction.NORTH);
        a.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        a.setMakesFluid(true);
        CompoundTag on = new CompoundTag();
        helper.assertTrue(a.filterBehaviour().writeToClipboard(registries, on, Direction.SOUTH), "A writes");
        helper.assertTrue(on.contains(FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "with the option");
        helper.assertTrue(on.getBoolean(FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "on");
        helper.assertFalse(on.contains("Row"), "no Row");
        helper.assertFalse(on.contains("Value"), "no Value");
        a.setMakesFluid(false);
        CompoundTag off = new CompoundTag();
        a.filterBehaviour().writeToClipboard(registries, off, Direction.SOUTH);
        helper.assertTrue(off.contains(FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "off is written too");
        helper.assertFalse(off.getBoolean(FluidOutputFilterBehaviour.MAKE_FLUID_TAG), "as off");

        FluidOutputBlockEntity b = placeAt(helper, LONE.east(2), Direction.NORTH);
        helper.assertTrue(b.filterBehaviour().readFromClipboard(registries, on, player, Direction.SOUTH, false),
                "B takes the paste");
        helper.assertTrue(b.makesFluid(), "B is on");
        helper.assertValueEqual(b.filterFluid(), Optional.of(WATER), "with A's filter");
        b.filterBehaviour().readFromClipboard(registries, off, player, Direction.SOUTH, false);
        helper.assertFalse(b.makesFluid(), "an off clipboard turns B off");
        helper.succeed();
    }

    /**
     * An output's clipboard on an extracting brass funnel sets the funnel's filter, as before, and leaves its amount and
     * mode alone: the option's board row would read as "exactly" and its column as an amount of 1.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void outputClipboardLeavesAFunnelAlone(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.setMakesFluid(true);
        CompoundTag on = new CompoundTag();
        output.filterBehaviour().writeToClipboard(registries, on, Direction.SOUTH);

        BlockPos funnelPos = LONE.west(2);
        helper.setBlock(funnelPos, AllBlocks.BRASS_FUNNEL.getDefaultState().setValue(FunnelBlock.FACING, Direction.UP)
                .setValue(FunnelBlock.EXTRACTING, true));
        FilteringBehaviour funnel = BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(funnelPos),
                FilteringBehaviour.TYPE);
        if (funnel == null)
            throw new AssertionError("no funnel filter at " + funnelPos);
        funnel.setValueSettings(player, new ValueSettings(0, 16), false);
        helper.assertTrue(funnel.acceptsValueSettings(), "the funnel has an amount");
        helper.assertValueEqual(funnel.getValueSettings(), new ValueSettings(0, 16), "up to 16");
        funnel.readFromClipboard(registries, on, player, Direction.UP, false);
        helper.assertValueEqual(funnel.getAmount(), 16, "the funnel's amount is unchanged");
        helper.assertValueEqual(funnel.getValueSettings().row(), 0, "and so is its mode");
        helper.assertTrue(ItemStack.isSameItem(funnel.getFilter(), new ItemStack(Items.WATER_BUCKET)),
                "its filter became the water bucket");
        helper.succeed();
    }

    /** A player who may not interact (adventure mode) pastes nothing: neither the filter nor the option. */
    @GameTest(template = EMPTY_7X5X7)
    public static void clipboardWithoutInteractRightsChangesNothing(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        FluidOutputBlockEntity a = place(helper, Direction.NORTH);
        a.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        a.setMakesFluid(true);
        CompoundTag on = new CompoundTag();
        a.filterBehaviour().writeToClipboard(registries, on, Direction.SOUTH);
        FluidOutputBlockEntity b = placeAt(helper, LONE.east(2), Direction.NORTH);
        Player adventurer = helper.makeMockPlayer(GameType.ADVENTURE);
        GameType.ADVENTURE.updatePlayerAbilities(adventurer.getAbilities());
        helper.assertFalse(b.filterBehaviour().mayInteract(adventurer), "an adventurer may not interact");
        helper.assertFalse(b.filterBehaviour().readFromClipboard(registries, on, adventurer, Direction.SOUTH, false),
                "the paste is refused");
        helper.assertValueEqual(b.filterFluid(), Optional.empty(), "no filter");
        helper.assertFalse(b.makesFluid(), "and no option");
        helper.succeed();
    }

    /**
     * Documents how a short click reaches the filter now that the slot has a board (R5): a real player's click on the
     * server is cancelled by Create and left to the client's release, whose packet calls {@code onShortInteract}. A
     * {@code FakePlayer} (a Deployer) skips Create's hit test and reaches the amount box first, so it does not set this
     * filter, as before.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void realPlayerServerClickLeavesTheFilterToTheClient(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        BlockHitResult slot = filterSlotHit(output);
        ClickingPlayer player = ClickingPlayer.at(helper, LONE.south(2));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
        InteractionResult result = player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(),
                InteractionHand.MAIN_HAND, slot);
        helper.assertTrue(result.consumesAction(), "Create takes the click: " + result);
        helper.assertValueEqual(output.filterFluid(), Optional.empty(), "but leaves the filter to the client");
        FakePlayer deployer = FakePlayerFactory.getMinecraft(helper.getLevel());
        deployer.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.LAVA_BUCKET));
        try {
            deployer.gameMode.useItemOn(deployer, helper.getLevel(), deployer.getMainHandItem(),
                    InteractionHand.MAIN_HAND, slot);
        } finally {
            deployer.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }
        helper.assertValueEqual(output.filterFluid(), Optional.empty(), "a deployer reaches the amount box first");
        FluidOutputFilterBehaviour filter = output.filterBehaviour();
        ((ValueBoxTransform.Sided) filter.getSlotPositioning()).fromSide(slot.getDirection());
        helper.assertTrue(filter.testHit(slot.getLocation()), "the hit is on the filter slot");
        filter.onShortInteract(player, InteractionHand.MAIN_HAND, slot.getDirection(), slot);
        helper.assertValueEqual(output.filterFluid(), Optional.of(LAVA), "the client's release sets the filter");
        helper.succeed();
    }

    /** Breaking an output with 1500 mB released loses exactly that, with one log line naming fluid and amount. */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void breakingLosesTheReleasedTankWithALogLine(GameTestHelper helper) {
        FluidOutputBlockEntity output = place(helper, Direction.NORTH);
        output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        output.amountBehaviour().setValueSettings(null, new ValueSettings(2, 15), false);
        output.onRedstoneChanged(true);
        helper.assertValueEqual(output.cranePour(WATER, 1500, false), 1500, "1500 mB poured");
        Map<FluidKey, Long> expected = FluidCensus.of(WATER, 1500);
        FluidCensus.assertEquals(helper, expected, "before the break");
        LogCapture log = LogCapture.ofInfo();
        boolean broken;
        try {
            broken = helper.getLevel().destroyBlock(helper.absolutePos(LONE), true);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertTrue(broken, "the output is broken");
            helper.assertTrue(LogCapture.firstContaining(recorded, "fluid output", "minecraft:water", "1500") != null,
                    "a log line names the water and its millibuckets: " + recorded);
            FluidCensus.change(expected, WATER, -1500);
            FluidCensus.assertEquals(helper, expected, "the census dropped by exactly the logged loss");
            helper.succeed();
        });
    }

    // --- the goggle summary's make fields (issue #84, ADR-098, Task 4) ----------------------------------------------
    // Round trips need the registries for the missing item's components, which no JUnit test of this repo can build,
    // so they are GameTests.

    /** A summary of the shape before issue #84 writes none of the make tags. */
    @GameTest(template = EMPTY_7X5X7)
    public static void makeSummaryOldShapeWritesNoMakeTags(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag tag = new CompoundTag();
        new FluidStationGoggleSummary("", Optional.of(NoJobReason.NOT_IN_STOCK)).write(tag, registries);
        for (String key : List.of("Making", "MakeRefused", "MakeAbout"))
            helper.assertFalse(tag.contains(key), key + " written: " + tag);
        helper.assertTrue(FluidStationGoggleSummary.read(tag, registries)
                .equals(new FluidStationGoggleSummary("", Optional.of(NoJobReason.NOT_IN_STOCK))), "read back");
        helper.succeed();
    }

    /** Being made, the refusal and the missing item survive a write and a read. */
    @GameTest(template = EMPTY_7X5X7)
    public static void makeSummaryFieldsRoundTrip(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        FluidStationGoggleSummary summary = new FluidStationGoggleSummary("", Optional.empty()).withMaking(2000L,
                Optional.of(RestockOutcome.WAITING_FOR_INGREDIENTS), Optional.of(ItemKey.of(Items.SUGAR)));
        CompoundTag tag = new CompoundTag();
        summary.write(tag, registries);
        FluidStationGoggleSummary read = FluidStationGoggleSummary.read(tag, registries);
        helper.assertTrue(read.equals(summary), "read " + read + " from " + tag + ", wrote " + summary);
        helper.assertTrue(read.makingMb() == 2000L, "making " + read.makingMb());
        helper.succeed();
    }

    /** A missing item with data components (a water bottle) is read back with them, not as the plain potion. */
    @GameTest(template = EMPTY_7X5X7)
    public static void makeSummaryKeepsTheMissingItemsComponents(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        ItemKey waterBottle = ItemKey.of(PotionContents.createItemStack(Items.POTION, Potions.WATER));
        FluidStationGoggleSummary summary = new FluidStationGoggleSummary("", Optional.empty()).withMaking(0L,
                Optional.of(RestockOutcome.WAITING_FOR_INGREDIENTS), Optional.of(waterBottle));
        CompoundTag tag = new CompoundTag();
        summary.write(tag, registries);
        Optional<ItemKey> about = FluidStationGoggleSummary.read(tag, registries).makeAbout();
        helper.assertTrue(about.equals(Optional.of(waterBottle)), "read " + about + " from " + tag);
        helper.assertFalse(about.equals(Optional.of(ItemKey.of(Items.POTION))), "not the plain potion");
        helper.succeed();
    }

    /** A refusal this build does not know, or an unreadable missing item, reads as none and never throws. */
    @GameTest(template = EMPTY_7X5X7)
    public static void makeSummaryUnknownOutcomeReadsAsNone(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        CompoundTag tag = new CompoundTag();
        tag.putString("MakeRefused", "SOMETHING_NEW");
        tag.putString("MakeAbout", "not an item");
        tag.putLong("Making", 500L);
        FluidStationGoggleSummary read = FluidStationGoggleSummary.read(tag, registries);
        helper.assertTrue(read.makeRefused().isEmpty(), "refused " + read.makeRefused());
        helper.assertTrue(read.makeAbout().isEmpty(), "about " + read.makeAbout());
        helper.assertTrue(read.makingMb() == 500L, "making " + read.makingMb());
        helper.succeed();
    }

    /** A fluid intake and a filling station never send the make tags to clients. */
    @GameTest(template = EMPTY_7X5X7)
    public static void intakeAndFillingSummariesCarryNoMakeTags(GameTestHelper helper) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        BlockPos intakePos = LONE.west(2);
        helper.setBlock(intakePos, WareworksBlocks.FLUID_INTAKE.getDefaultState());
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(helper.getLevel(),
                helper.absolutePos(intakePos));
        BlockPos stationPos = LONE.east(2);
        helper.setBlock(stationPos, WareworksBlocks.FLUID_FILLING_STATION.getDefaultState());
        FluidFillingStationBlockEntity station = WareworksBlockEntityTypes.FLUID_FILLING_STATION.getNullable(
                helper.getLevel(), helper.absolutePos(stationPos));
        if (intake == null || station == null)
            throw new AssertionError("intake " + intake + ", station " + station);
        intake.onGoggleObserved();
        station.onGoggleObserved();
        for (CompoundTag tag : List.of(intake.getUpdateTag(registries), station.getUpdateTag(registries)))
            for (String key : List.of("Making", "MakeRefused", "MakeAbout"))
                helper.assertFalse(containsKeyDeep(tag, key), key + " in a client packet: " + tag);
        helper.succeed();
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    private static FluidOutputBlockEntity place(GameTestHelper helper, Direction facing) {
        return placeAt(helper, LONE, facing);
    }

    private static FluidOutputBlockEntity placeAt(GameTestHelper helper, BlockPos pos, Direction facing) {
        Clearable.tryClear(helper.getLevel().getBlockEntity(helper.absolutePos(pos)));
        helper.setBlock(pos, Blocks.AIR);
        helper.setBlock(pos, WareworksBlocks.FLUID_OUTPUT.getDefaultState().setValue(FluidOutputBlock.FACING, facing));
        FluidOutputBlockEntity be = WareworksBlockEntityTypes.FLUID_OUTPUT.getNullable(helper.getLevel(),
                helper.absolutePos(pos));
        if (be == null)
            throw new AssertionError("no fluid output at " + pos);
        return be;
    }

    /** A hit on the filter slot of the output's back face: 5.5 px up, centred, on the face. */
    private static BlockHitResult filterSlotHit(FluidOutputBlockEntity output) {
        Direction back = output.getBlockState().getValue(FluidOutputBlock.FACING).getOpposite();
        BlockPos pos = output.getBlockPos();
        Vec3 face = Vec3.atCenterOf(pos).add(Vec3.atLowerCornerOf(back.getNormal()).scale(0.5));
        return new BlockHitResult(new Vec3(face.x, pos.getY() + dev.wareworks.content.station.FluidAmountValueBox.FILTER_Y_PIXELS / 16.0, face.z), back,
                pos, false);
    }

    /** Whether {@code key} is anywhere in {@code tag}, nested compounds and lists included. */
    private static boolean containsKeyDeep(net.minecraft.nbt.Tag tag, String key) {
        if (tag instanceof CompoundTag compound) {
            for (String name : compound.getAllKeys())
                if (name.equals(key) || containsKeyDeep(compound.get(name), key))
                    return true;
        } else if (tag instanceof net.minecraft.nbt.ListTag list) {
            for (net.minecraft.nbt.Tag element : list)
                if (containsKeyDeep(element, key))
                    return true;
        }
        return false;
    }

    private static FluidOutputBlockEntity fresh(GameTestHelper helper) {
        return new FluidOutputBlockEntity(WareworksBlockEntityTypes.FLUID_OUTPUT.get(), helper.absolutePos(LONE),
                helper.getBlockState(LONE));
    }

    private static IFluidHandler handlerAt(GameTestHelper helper, BlockPos pos, Direction side) {
        return helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(pos), side);
    }

    private static FluidStack createdTankContents(GameTestHelper helper, BlockPos tank) {
        IFluidHandler handler = handlerAt(helper, tank, null);
        return handler == null ? FluidStack.EMPTY : handler.getFluidInTank(0);
    }

    /**
     * A Create Mechanical Pump on the output's back face pushing away from it, a pipe with exactly its two connections
     * and a Create Fluid Tank after it; a cogwheel beside the pump turned by a creative motor, placed last.
     *
     * @return the Create tank's position
     */
    private static BlockPos placePumpLine(GameTestHelper helper, Direction facing) {
        Direction away = facing.getOpposite();
        BlockPos pump = LONE.relative(away);
        BlockPos pipe = pump.relative(away);
        BlockPos tank = pipe.relative(away);
        BlockPos cog = pump.relative(facing.getClockWise());
        BlockPos motor = cog.relative(away);
        helper.setBlock(tank, AllBlocks.FLUID_TANK.getDefaultState());
        BlockState pipeState = AllBlocks.FLUID_PIPE.getDefaultState();
        for (Direction side : Direction.values())
            pipeState = pipeState.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), side.getAxis() == away.getAxis());
        helper.getLevel().setBlock(helper.absolutePos(pipe), pipeState,
                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState().setValue(BlockStateProperties.FACING, away));
        helper.setBlock(cog, AllBlocks.COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS, away.getAxis()));
        helper.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, facing));
        if (helper.getLevel().getBlockEntity(helper.absolutePos(motor)) instanceof CreativeMotorBlockEntity be)
            be.generatedSpeed.setValue(FAST_RPM);
        return tank;
    }
}
