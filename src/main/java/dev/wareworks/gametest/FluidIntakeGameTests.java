package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.simibubi.create.AllFluids;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Clearable;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the fluid intake block (issue #77, ADR-094, Task 3): it joins an aisle as a {@code FLUID_INPUT}, pipes
 * fill it on every face but the aisle and drain it on none, it holds one fluid at a time and only one that travels
 * through its own bucket, its buffer survives a save and a schematic print, and a break loses exactly the buffer with
 * a log line. The fluid census follows every step.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidIntakeGameTests {
    private static final BlockPos LONE = new BlockPos(3, BASE_Y, 3);
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final RackPosition INTAKE_RACK = new RackPosition(3, 1, Side.RIGHT);
    /** Ticks a test waits before reading {@link LogCapture}: log4j may deliver an event on another thread. */
    private static final int LOG_TICKS = 3;
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);

    private FluidIntakeGameTests() {
    }

    /** An aligned intake joins the aisle as a fluid input, and leaves it when it is broken. */
    @GameTest(template = AISLE_16X10X7)
    public static void intakeJoinsAsFluidInput(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(false);
        aisle.fluidIntake(INTAKE_RACK);
        helper.startSequence()
                .thenWaitUntil(() -> {
                    CraneTankPlanGameTests.ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().fluidInputStations().size(), 1, "one fluid input");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().fluidInputStations().getFirst().position(), INTAKE_RACK,
                            "at its rack position");
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE_RACK).locationKind(), LocationKind.FLUID_INPUT,
                            "of kind FLUID_INPUT");
                    helper.assertValueEqual(aisle.controller().inputStations().size(), 0, "and no item input");
                    aisle.breakBlock(aisle.rackPos(INTAKE_RACK));
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().fluidInputStations().size(), 0,
                        "the broken intake left the aisle"))
                .thenSucceed();
    }

    /**
     * Every face but the aisle takes water from a pipe, 1000 mB at a time up to the 4000 mB buffer; the aisle face has
     * no handler, and the {@code null} view a census reads fills nothing.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void pipeFillsOnlyFromTheBack(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        helper.assertTrue(handlerAt(helper, Direction.NORTH) == null, "the aisle face answers no fluid handler");
        IFluidHandler census = handlerAt(helper, null);
        helper.assertTrue(census != null, "a null query answers, so a census sees the buffer");
        helper.assertValueEqual(census.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 0,
                "the null view fills nothing");
        int total = 0;
        for (Direction side : new Direction[] { Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP }) {
            IFluidHandler handler = handlerAt(helper, side);
            helper.assertTrue(handler != null, "a pipe at " + side + " has a handler");
            helper.assertValueEqual(handler.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 1000,
                    "1000 mB in at " + side);
            total += 1000;
            helper.assertValueEqual(intake.buffer().millibuckets(), total, "the buffer after " + side);
        }
        IFluidHandler bottom = handlerAt(helper, Direction.DOWN);
        helper.assertTrue(bottom != null, "the bottom face has a handler too");
        helper.assertValueEqual(bottom.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 0,
                "a full buffer takes nothing more");
        helper.assertValueEqual(intake.buffer().millibuckets(), FluidIntakeBlockEntity.CAPACITY, "4000 mB held");
        FluidCensus.assertEquals(helper, FluidCensus.of(WATER, 4000), "the census sees the buffer");
        helper.succeed();
    }

    /** No face and no {@code null} query lets a pipe or a pump take fluid out of the intake. */
    @GameTest(template = EMPTY_7X5X7)
    public static void pipesCannotDrainTheIntake(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        helper.assertValueEqual(intake.buffer().fill(WATER, 2000, false), 2000, "2000 mB of water in");
        Map<FluidKey, Long> expected = FluidCensus.of(WATER, 2000);
        for (Direction side : new Direction[] { null, Direction.SOUTH, Direction.EAST, Direction.WEST, Direction.UP,
                Direction.DOWN }) {
            IFluidHandler handler = handlerAt(helper, side);
            helper.assertTrue(handler != null, "a handler at " + side);
            helper.assertTrue(handler.drain(1000, FluidAction.EXECUTE).isEmpty(), "nothing drained at " + side);
            helper.assertTrue(handler.drain(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE).isEmpty(),
                    "no water drained at " + side);
        }
        helper.assertValueEqual(intake.buffer().millibuckets(), 2000, "the buffer is untouched");
        FluidCensus.assertEquals(helper, expected, "nothing left the intake");
        helper.succeed();
    }

    /** While water is in the buffer a pipe of lava is refused; once the crane has pumped it empty, lava gets in. */
    @GameTest(template = EMPTY_7X5X7)
    public static void secondFluidIsRefusedAtThePipe(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        IFluidHandler back = handlerAt(helper, Direction.SOUTH);
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.WATER, 500), FluidAction.EXECUTE), 500, "water in");
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.SIMULATE), 0,
                "lava is refused while water is held (simulated)");
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.EXECUTE), 0,
                "and for real");
        helper.assertValueEqual(intake.craneDrain(LAVA, 500, false), 0, "the crane gets no lava out of water");
        helper.assertValueEqual(intake.craneDrain(WATER, 500, false), 500, "the crane pumps the water");
        helper.assertTrue(intake.buffer().isEmpty() && intake.buffer().fluid().isEmpty(),
                "the empty buffer forgets its fluid");
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.LAVA, 1000), FluidAction.EXECUTE), 1000,
                "now the lava gets in");
        helper.assertValueEqual(intake.buffer().fluid(), Optional.of(LAVA), "the buffer holds lava");
        helper.assertValueEqual(intake.cranePour(LAVA, 500, false), 0, "a crane never pours into an intake");
        FluidCensus.assertEquals(helper, FluidCensus.of(LAVA, 1000), "only the lava is left");
        helper.succeed();
    }

    /**
     * Create's tea has no bucket ({@code VirtualFluid#getBucket} is air), so a crane job could never name it: the pipe
     * is refused, and the goggles name the fluid.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void fluidWithoutABucketIsRefused(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        FluidStack tea = new FluidStack(AllFluids.TEA.get().getSource(), 1000);
        IFluidHandler back = handlerAt(helper, Direction.SOUTH);
        helper.assertFalse(back.isFluidValid(0, tea), "tea is no valid fluid here");
        helper.assertValueEqual(back.fill(tea, FluidAction.EXECUTE), 0, "the pipe of tea is refused");
        helper.assertTrue(intake.buffer().isEmpty(), "nothing got in");
        intake.onGoggleObserved();
        helper.assertValueEqual(intake.fluidSummary().refusedFluid(), "create:tea", "the goggles name the tea");
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 1000,
                "water with a bucket gets in");
        intake.onGoggleObserved();
        helper.assertValueEqual(intake.fluidSummary().refusedFluid(), "", "and the refusal is over");
        helper.succeed();
    }

    /**
     * Water carrying a data component a plain water bucket does not carry would never come back out of its bucket: it is
     * refused. Plain water is taken.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void fluidWithComponentsIsRefused(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        FluidStack named = new FluidStack(Fluids.WATER, 1000);
        named.set(DataComponents.CUSTOM_NAME, Component.literal("Holy Water"));
        IFluidHandler back = handlerAt(helper, Direction.SOUTH);
        helper.assertValueEqual(back.fill(named, FluidAction.EXECUTE), 0, "named water is refused");
        helper.assertTrue(intake.buffer().isEmpty(), "nothing got in");
        helper.assertValueEqual(back.fill(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE), 1000,
                "plain water is taken");
        helper.assertValueEqual(back.fill(named, FluidAction.EXECUTE), 0, "and named water is no water beside it");
        FluidCensus.assertEquals(helper, FluidCensus.of(WATER, 1000), "only the plain water");
        helper.succeed();
    }

    /**
     * A schematic print hands a standing intake only the safe settings tag: the buffer stays. Emptying the block for a
     * command ({@code clearContent}) removes exactly the buffer, as a test may do on purpose.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void schematicPrintKeepsTheBuffer(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        helper.assertValueEqual(intake.buffer().fill(WATER, 2500, false), 2500, "2500 mB of water");
        Map<FluidKey, Long> expected = FluidCensus.of(WATER, 2500);
        CompoundTag safe = new CompoundTag();
        intake.writeSafe(safe, registries);
        helper.assertFalse(safe.contains(FluidIntakeBlockEntity.INTAKE_TANK_TAG), "a schematic carries no fluid");
        intake.loadWithComponents(safe, registries);
        helper.assertValueEqual(intake.buffer().millibuckets(), 2500, "the print kept the buffer");
        FluidCensus.assertEquals(helper, expected, "after the print");
        intake.clearContent();
        helper.assertTrue(intake.buffer().isEmpty(), "cleared");
        FluidCensus.change(expected, WATER, -2500);
        FluidCensus.assertEquals(helper, expected, "the census dropped by exactly the buffer");
        helper.succeed();
    }

    /**
     * The buffer is saved and loaded as it was; an amount beyond the buffer is clamped, a full save without the key is
     * an empty buffer, and a fluid this game does not know loads empty with one warning naming it.
     */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void bufferSurvivesSaveAndLoad(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        helper.assertFalse(intake.saveWithFullMetadata(registries).contains(FluidIntakeBlockEntity.INTAKE_TANK_TAG),
                "an empty buffer writes nothing");
        intake.buffer().fill(WATER, 2500, false);
        CompoundTag saved = intake.saveWithFullMetadata(registries);
        FluidIntakeBlockEntity loaded = fresh(helper);
        loaded.loadWithComponents(saved, registries);
        helper.assertValueEqual(loaded.buffer().fluid(), Optional.of(WATER), "water loads");
        helper.assertValueEqual(loaded.buffer().millibuckets(), 2500, "2500 mB load");

        CompoundTag tooMuch = saved.copy();
        tooMuch.getCompound(FluidIntakeBlockEntity.INTAKE_TANK_TAG).putInt("Amount", 9999);
        loaded.loadWithComponents(tooMuch, registries);
        helper.assertValueEqual(loaded.buffer().millibuckets(), FluidIntakeBlockEntity.CAPACITY, "clamped to 4000");

        CompoundTag empty = saved.copy();
        empty.remove(FluidIntakeBlockEntity.INTAKE_TANK_TAG);
        loaded.loadWithComponents(empty, registries);
        helper.assertTrue(loaded.buffer().isEmpty(), "a full save without the key empties the buffer");

        CompoundTag unknown = saved.copy();
        unknown.getCompound(FluidIntakeBlockEntity.INTAKE_TANK_TAG).getCompound("Fluid")
                .putString("id", "wareworks:no_such_fluid");
        // The capture is closed before any assertion, so a failing one never leaves its appender on the root logger.
        LogCapture log = LogCapture.ofWarnings();
        try {
            loaded.loadWithComponents(unknown, registries);
        } catch (RuntimeException | Error thrown) {
            log.closeAndTake();
            throw thrown;
        }
        helper.runAfterDelay(LOG_TICKS, () -> {
            List<String> recorded = log.closeAndTake();
            helper.assertTrue(loaded.buffer().isEmpty(), "the unknown fluid loads as an empty buffer");
            long warnings = recorded.stream().filter(message -> message.contains("wareworks:no_such_fluid")).count();
            helper.assertValueEqual(warnings, 1L, "exactly one warning names the unknown fluid: " + recorded);
            helper.succeed();
        });
    }

    /** Breaking a filled intake loses exactly its buffer, with one log line naming fluid and millibuckets. */
    @GameTest(template = EMPTY_7X5X7, timeoutTicks = 40)
    public static void breakingLosesTheBufferWithALogLine(GameTestHelper helper) {
        FluidIntakeBlockEntity intake = place(helper, Direction.NORTH);
        intake.buffer().fill(WATER, 1500, false);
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
            helper.assertTrue(broken, "the intake is broken");
            helper.assertTrue(LogCapture.firstContaining(recorded, "fluid intake", "minecraft:water", "1500") != null,
                    "a log line names the water and its millibuckets: " + recorded);
            FluidCensus.change(expected, WATER, -1500);
            FluidCensus.assertEquals(helper, expected, "the census dropped by exactly the logged loss");
            helper.succeed();
        });
    }

    /** Neither a funnel nor a hopper nor a chute finds an item handler on the intake, on any face. */
    @GameTest(template = EMPTY_7X5X7)
    public static void itemPipesCannotReachTheIntake(GameTestHelper helper) {
        place(helper, Direction.NORTH);
        BlockPos pos = helper.absolutePos(LONE);
        helper.assertTrue(helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, pos, null) == null,
                "no item handler for a null query");
        for (Direction side : Direction.values())
            helper.assertTrue(helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, pos, side) == null,
                    "no item handler at " + side);
        helper.succeed();
    }

    // --- helpers ----------------------------------------------------------------------------------------------------

    private static FluidIntakeBlockEntity place(GameTestHelper helper, Direction facing) {
        Clearable.tryClear(helper.getLevel().getBlockEntity(helper.absolutePos(LONE)));
        helper.setBlock(LONE, Blocks.AIR);
        helper.setBlock(LONE, WareworksBlocks.FLUID_INTAKE.getDefaultState().setValue(FluidIntakeBlock.FACING, facing));
        FluidIntakeBlockEntity be = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(helper.getLevel(),
                helper.absolutePos(LONE));
        if (be == null)
            throw new AssertionError("no fluid intake at " + LONE);
        return be;
    }

    private static FluidIntakeBlockEntity fresh(GameTestHelper helper) {
        return new FluidIntakeBlockEntity(WareworksBlockEntityTypes.FLUID_INTAKE.get(), helper.absolutePos(LONE),
                helper.getBlockState(LONE));
    }

    private static IFluidHandler handlerAt(GameTestHelper helper, Direction side) {
        return helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK, helper.absolutePos(LONE), side);
    }
}
