package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.RecipeSelectorGoggleSummary;
import dev.wareworks.content.selector.RecipeSelectorStatus;
import dev.wareworks.content.selector.SelectorOutlet;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseProductionBlockEntity.OutletRegistration;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * The Recipe Selector on a station's outputs (issue #88, ADR-101): brass funnels, brass belt funnels and Smart Fluid
 * Pipes next to a selector station's machine, whose filter the selector sets to the station's line key.
 * <p>
 * The resolution tests use the {@code empty_7x5x7} floor and set their blocks directly: no warehouse is needed to tell
 * what a block is.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class SelectorOutletGameTests {
    private SelectorOutletGameTests() {
    }

    /** A brass funnel and a brass belt funnel (on a real belt) are funnel outlets with an active filter. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorOutletResolvesBrassFunnels(GameTestHelper helper) {
        BlockPos funnel = new BlockPos(1, BASE_Y, 1);
        helper.setBlock(funnel, AllBlocks.BRASS_FUNNEL.getDefaultState().setValue(FunnelBlock.FACING, Direction.UP));
        BlockPos beltStart = new BlockPos(3, BASE_Y, 1);
        BlockPos beltEnd = new BlockPos(3, BASE_Y, 3);
        BeltConnectorItem.createBelts(helper.getLevel(), helper.absolutePos(beltStart), helper.absolutePos(beltEnd));
        helper.assertTrue(AllBlocks.BELT.has(helper.getBlockState(beltStart.south())), "a belt under the belt funnel");
        BlockPos beltFunnel = beltStart.south().above();
        helper.setBlock(beltFunnel, AllBlocks.BRASS_BELT_FUNNEL.getDefaultState()
                .setValue(BeltFunnelBlock.HORIZONTAL_FACING, Direction.EAST));

        helper.runAfterDelay(2, () -> {
            assertFunnel(helper, funnel, AllBlocks.BRASS_FUNNEL.getDefaultState());
            helper.assertTrue(AllBlocks.BRASS_BELT_FUNNEL.has(helper.getBlockState(beltFunnel)),
                    "the belt funnel stays a belt funnel");
            assertFunnel(helper, beltFunnel, helper.getBlockState(beltFunnel));
            helper.succeed();
        });
    }

    private static void assertFunnel(GameTestHelper helper, BlockPos pos, BlockState state) {
        SelectorOutlet outlet = resolve(helper, pos);
        helper.assertValueEqual(outlet.kind(), SelectorOutlet.Kind.FUNNEL, "a funnel outlet at " + pos);
        helper.assertTrue(outlet.filter() != null, "the funnel at " + pos + " has a filter");
        helper.assertTrue(outlet.filter().isActive(), "the funnel's filter at " + pos + " is active");
        helper.assertValueEqual(outlet.filterPos(), helper.absolutePos(pos), "the filter is the funnel itself");
        helper.assertValueEqual(outlet.name().getString(), state.getBlock().getName().getString(),
                "the outlet's name is the block's");
    }

    /** A Smart Fluid Pipe is a pipe outlet. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorOutletResolvesASmartPipe(GameTestHelper helper) {
        BlockPos pipe = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(pipe, AllBlocks.SMART_FLUID_PIPE.getDefaultState());
        SelectorOutlet outlet = resolve(helper, pipe);
        helper.assertValueEqual(outlet.kind(), SelectorOutlet.Kind.SMART_PIPE, "a smart pipe outlet");
        helper.assertTrue(outlet.filter() != null && outlet.filter().isActive(), "the pipe's filter is active");
        helper.assertValueEqual(outlet.name().getString(),
                AllBlocks.SMART_FLUID_PIPE.get().getName().getString(), "the outlet's name is the pipe's");
        helper.assertValueEqual(SelectorOutlet.Kind.byName("smart_pipe"), Optional.of(SelectorOutlet.Kind.SMART_PIPE),
                "the kind is read back from its saved name");
        helper.assertValueEqual(SelectorOutlet.Kind.byName("nonsense"), Optional.empty(), "an unknown kind is none");
        helper.succeed();
    }

    /** Andesite funnels have no filter and are refused as such; anything else is no outlet at all. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorOutletRefusesAndesiteFunnels(GameTestHelper helper) {
        BlockPos funnel = new BlockPos(1, BASE_Y, 1);
        helper.setBlock(funnel, AllBlocks.ANDESITE_FUNNEL.getDefaultState().setValue(FunnelBlock.FACING, Direction.UP));
        BlockPos beltStart = new BlockPos(3, BASE_Y, 1);
        BlockPos beltEnd = new BlockPos(3, BASE_Y, 3);
        BeltConnectorItem.createBelts(helper.getLevel(), helper.absolutePos(beltStart), helper.absolutePos(beltEnd));
        BlockPos beltFunnel = beltStart.south().above();
        helper.setBlock(beltFunnel, AllBlocks.ANDESITE_BELT_FUNNEL.getDefaultState()
                .setValue(BeltFunnelBlock.HORIZONTAL_FACING, Direction.EAST));
        BlockPos chest = new BlockPos(5, BASE_Y, 1);
        helper.setBlock(chest, Blocks.CHEST);
        BlockPos pipe = new BlockPos(5, BASE_Y, 3);
        helper.setBlock(pipe, AllBlocks.FLUID_PIPE.getDefaultState());
        BlockPos air = new BlockPos(5, BASE_Y, 5);

        helper.runAfterDelay(2, () -> {
            helper.assertTrue(AllBlocks.ANDESITE_BELT_FUNNEL.has(helper.getBlockState(beltFunnel)),
                    "the andesite belt funnel stays a belt funnel");
            for (BlockPos pos : new BlockPos[] { funnel, beltFunnel }) {
                helper.assertValueEqual(SelectorOutlet.resolve(helper.getLevel(), helper.absolutePos(pos)),
                        Optional.empty(), "no outlet at " + pos);
                helper.assertValueEqual(SelectorOutlet.refusalAt(helper.getLevel(), helper.absolutePos(pos)),
                        SelectorOutlet.Refusal.NOT_FILTERING, "an andesite funnel filters nothing at " + pos);
            }
            for (BlockPos pos : new BlockPos[] { chest, pipe, air }) {
                helper.assertValueEqual(SelectorOutlet.resolve(helper.getLevel(), helper.absolutePos(pos)),
                        Optional.empty(), "no outlet at " + pos);
                helper.assertValueEqual(SelectorOutlet.refusalAt(helper.getLevel(), helper.absolutePos(pos)),
                        SelectorOutlet.Refusal.NO_OUTLET, "nothing an outlet at " + pos);
            }
            helper.succeed();
        });
    }

    /** A funnel feeds a machine when it inserts into the block it is attached to and that block is the machine. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorOutletSeesAFunnelFeedingTheMachine(GameTestHelper helper) {
        BlockPos basin = new BlockPos(2, BASE_Y, 3);
        helper.setBlock(basin, AllBlocks.BASIN.getDefaultState());
        BlockPos funnel = basin.above();
        BlockState inserting = AllBlocks.BRASS_FUNNEL.getDefaultState().setValue(FunnelBlock.FACING, Direction.UP)
                .setValue(FunnelBlock.EXTRACTING, false);
        helper.setBlock(funnel, inserting);
        helper.assertTrue(resolve(helper, funnel).feeds(helper.absolutePos(basin)),
                "an inserting funnel on the Basin's top face feeds it");
        helper.assertTrue(!resolve(helper, funnel).feeds(helper.absolutePos(basin.east())),
                "and no other block");

        helper.setBlock(funnel, inserting.setValue(FunnelBlock.EXTRACTING, true));
        helper.assertTrue(!resolve(helper, funnel).feeds(helper.absolutePos(basin)),
                "an extracting funnel takes out of the Basin, it does not feed it");

        BlockPos chest = new BlockPos(5, BASE_Y, 3);
        helper.setBlock(chest, Blocks.CHEST);
        BlockPos chestFunnel = chest.above();
        helper.setBlock(chestFunnel, inserting);
        helper.assertTrue(!resolve(helper, chestFunnel).feeds(helper.absolutePos(basin)),
                "a funnel on a chest feeds the chest, not the Basin");
        helper.assertTrue(resolve(helper, chestFunnel).feeds(helper.absolutePos(chest)), "it feeds the chest");
        helper.succeed();
    }

    /** A plate cell beside a Basin is one of its four horizontal neighbours, nothing above or farther away. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorOutletSeesAPlateBesideABasin(GameTestHelper helper) {
        BlockPos basin = new BlockPos(2, BASE_Y, 3);
        helper.setBlock(basin, AllBlocks.BASIN.getDefaultState());
        for (Direction side : Direction.Plane.HORIZONTAL)
            helper.assertTrue(SelectorOutlet.besideABasin(helper.getLevel(), helper.absolutePos(basin.relative(side))),
                    "the cell " + side + " of the Basin is beside it");
        helper.assertTrue(!SelectorOutlet.besideABasin(helper.getLevel(), helper.absolutePos(basin.east().above())),
                "the cell above that is not");
        helper.assertTrue(!SelectorOutlet.besideABasin(helper.getLevel(), helper.absolutePos(basin.east(2))),
                "two blocks away is not");
        helper.assertTrue(!SelectorOutlet.besideABasin(helper.getLevel(), helper.absolutePos(basin.above())),
                "the cell on top of the Basin is not beside it");
        helper.succeed();
    }

    // --- the station's list of output selectors (Task 3: D6, D9, R4, R7) -------------------------------------------

    private static final int TIMEOUT_TICKS = 2400;
    /** The saw line's second station (its {@code SECOND_STATION}): no machine of its own. */
    private static final RackPosition SECOND_STATION = new RackPosition(1, 0, Side.RIGHT);
    /** NBT keys the saves are checked against (spec D9). */
    private static final String OUTLETS = "Outlets";
    private static final String ROLE = "Role";
    private static final String MODE = "Mode";

    /**
     * The saw line of {@link RecipeSelectorBlockGameTests} with its machine selector placed by a real click, plus up to
     * six brass funnels in the air on the template's far row ({@code z = 6}), each with a Recipe Selector plate on top
     * facing down into it. The plates are set directly; {@link RecipeSelectorBlockEntity#linkAsOutlet} links them,
     * so these tests see the station's list and nothing of the item's placement rules.
     */
    private static final class OutletRig {
        final GameTestHelper helper;
        final RecipeSelectorBlockGameTests.SawLine line;
        final RecipeSelectorBlockGameTests.Clicker clicker;

        OutletRig(GameTestHelper helper) {
            this.helper = helper;
            line = new RecipeSelectorBlockGameTests.SawLine(helper, 8, true);
            clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 2);
        }

        /** Places the machine selector on the saw by a real click (link on the station, sneak-placement). */
        void placeMachineSelector() {
            line.place(clicker);
        }

        BlockPos funnelPos(int i) {
            return new BlockPos(8 + i, BASE_Y + 2, 6);
        }

        BlockPos platePos(int i) {
            return funnelPos(i).above();
        }

        BlockPos absPlate(int i) {
            return helper.absolutePos(platePos(i));
        }

        /** A brass funnel at slot {@code i} and a selector plate on it, facing down into the funnel; not linked. */
        RecipeSelectorBlockEntity setOutletBlocks(int i) {
            helper.setBlock(funnelPos(i), AllBlocks.BRASS_FUNNEL.getDefaultState()
                    .setValue(FunnelBlock.FACING, Direction.UP));
            helper.setBlock(platePos(i), WareworksBlocks.RECIPE_SELECTOR.getDefaultState()
                    .setValue(RecipeSelectorBlock.FACING, Direction.DOWN));
            return outlet(i);
        }

        /** {@link #setOutletBlocks} and a link to {@code station} that must be taken. */
        RecipeSelectorBlockEntity linkOutlet(int i, WarehouseProductionBlockEntity station) {
            RecipeSelectorBlockEntity outlet = setOutletBlocks(i);
            helper.assertTrue(outlet.linkAsOutlet(station.getBlockPos()), "output selector " + i + " is linked");
            return outlet;
        }

        RecipeSelectorBlockEntity outlet(int i) {
            if (helper.getBlockEntity(platePos(i)) instanceof RecipeSelectorBlockEntity selector)
                return selector;
            helper.fail("no Recipe Selector", platePos(i));
            throw new IllegalStateException("unreachable");
        }

        FilteringBehaviour funnelFilter(int i) {
            FilteringBehaviour filter = BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(funnelPos(i)),
                    FilteringBehaviour.TYPE);
            if (filter == null)
                helper.fail("the funnel has no filter", funnelPos(i));
            return filter;
        }

        Item funnelFilterItem(int i) {
            return funnelFilter(i).getFilter().getItem();
        }

        /** Binds the saw line's return input with the rig's second selector item (link click, then the input). */
        void bindReturn() {
            clicker.click(line.stationPos(), Direction.UP, true);
            clicker.click(line.aisle.rackPos(RETURN), Direction.UP, true);
            clicker.assertTold(WareworksLang.SELECTOR_BOUND_RETURN_INPUT);
        }

        /**
         * One arm pass of the station's controller, called directly (as {@code SelectorStations#run} does it): the arm
         * step, then the switch and the armed state. Deterministic: nothing else runs between the steps.
         */
        Optional<SelectorWait> pass(ItemKey target, boolean switching) {
            WarehouseProductionBlockEntity station = line.station();
            Optional<SelectorWait> fault = station.armLocalSelector(target, switching);
            if (fault.isEmpty()) {
                if (switching)
                    station.selectorSwitched(target, Optional.empty(), helper.getLevel().getGameTime());
                station.setSelectorArmed(true, Optional.empty(), switching);
            } else {
                station.setSelectorArmed(false, fault, switching);
            }
            return fault;
        }

        /** A hand change of funnel {@code i}'s filter, the way Create's value box sets it. */
        void handChange(int i, Item item) {
            funnelFilter(i).setFilter(new ItemStack(item));
        }

        /**
         * Makes output selector {@code i} stale the way a selector broken while its station was unloaded would be:
         * Create's {@code SmartBlockEntity#setRemoved} skips {@code remove()} after a chunk unload, so the station is
         * never told; the plate is then gone.
         */
        void breakUnseen(int i) {
            outlet(i).onChunkUnloaded();
            helper.setBlock(platePos(i), Blocks.STONE);
        }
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

    private static List<BlockPos> listOf(OutletRig rig, int... slots) {
        List<BlockPos> list = new ArrayList<>();
        for (int slot : slots)
            list.add(rig.absPlate(slot));
        return list;
    }

    /** D9: an output selector is listed by its station and both keep the link across a full save and load. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRegistersAndSaves(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, station);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0), "the station lists it");
                    helper.assertValueEqual(outlet.role(), SelectorRole.OUTLET, "an output selector");
                    helper.assertValueEqual(outlet.outletKind(), Optional.of(SelectorOutlet.Kind.FUNNEL),
                            "on a funnel");
                    helper.assertValueEqual(outlet.linkedStation(), Optional.of(station.getBlockPos()),
                            "linked to the station");
                    helper.assertTrue(outlet.linksBackAsOutlet(), "and the station links back");
                    helper.assertValueEqual(outlet.selection(), Optional.empty(), "no selection yet");
                    helper.assertValueEqual(outlet.status(), RecipeSelectorStatus.IDLE, "idle");
                    helper.assertValueEqual(rig.line.selector().role(), SelectorRole.MACHINE,
                            "the machine selector stays one");

                    ServerLevel level = helper.getLevel();
                    CompoundTag stationTag = station.saveWithFullMetadata(level.registryAccess());
                    helper.assertTrue(stationTag.getCompound(WarehouseProductionBlockEntity.RECIPE_SELECTOR_TAG)
                            .contains(OUTLETS, Tag.TAG_LONG_ARRAY), "the station saves a long array of outlets");
                    WarehouseProductionBlockEntity loadedStation = loadCopy(helper, station, stationTag,
                            WarehouseProductionBlockEntity.class);
                    helper.assertValueEqual(loadedStation.selectorOutlets(), listOf(rig, 0),
                            "the loaded station lists it");
                    helper.assertValueEqual(loadedStation.selectorMode(), SelectorMode.LOCAL, "still local");

                    CompoundTag selectorTag = outlet.saveWithFullMetadata(level.registryAccess());
                    RecipeSelectorBlockEntity loadedOutlet = loadCopy(helper, outlet, selectorTag,
                            RecipeSelectorBlockEntity.class);
                    helper.assertValueEqual(loadedOutlet.role(), SelectorRole.OUTLET, "the role is saved");
                    helper.assertValueEqual(loadedOutlet.outletKind(), Optional.of(SelectorOutlet.Kind.FUNNEL),
                            "the kind is saved");
                    helper.assertValueEqual(loadedOutlet.linkedStation(), Optional.of(station.getBlockPos()),
                            "the station is saved");
                })
                .thenSucceed();
    }

    /**
     * D9: an older save loads unchanged: a selector without a role is a machine selector, a station without outlets
     * has none; a garbage or far-away entry is dropped at load and never blocks the line.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletOldSaveLoadsAsMachine(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, station);
                    ServerLevel level = helper.getLevel();

                    CompoundTag selectorTag = outlet.saveWithFullMetadata(level.registryAccess());
                    CompoundTag state = selectorTag.getCompound(RecipeSelectorBlockEntity.STATE_TAG);
                    helper.assertTrue(state.contains(ROLE, Tag.TAG_STRING), "the role is saved");
                    state.remove(ROLE);
                    helper.assertValueEqual(loadCopy(helper, outlet, selectorTag, RecipeSelectorBlockEntity.class)
                            .role(), SelectorRole.MACHINE, "a save without a role is a machine selector");
                    CompoundTag machineTag = rig.line.selector().saveWithFullMetadata(level.registryAccess());
                    helper.assertFalse(machineTag.getCompound(RecipeSelectorBlockEntity.STATE_TAG).contains(ROLE),
                            "a machine selector writes no role");

                    CompoundTag stationTag = station.saveWithFullMetadata(level.registryAccess());
                    CompoundTag selector = stationTag.getCompound(WarehouseProductionBlockEntity.RECIPE_SELECTOR_TAG);
                    selector.remove(OUTLETS);
                    helper.assertValueEqual(loadCopy(helper, station, stationTag,
                            WarehouseProductionBlockEntity.class).selectorOutlets(), List.of(),
                            "a save without outlets has none");
                    selector.putLongArray(OUTLETS, new long[] { rig.absPlate(0).asLong(), Long.MAX_VALUE });
                    helper.assertValueEqual(loadCopy(helper, station, stationTag,
                            WarehouseProductionBlockEntity.class).selectorOutlets(), listOf(rig, 0),
                            "an entry out of range is dropped at load");
                })
                .thenSucceed();
    }

    /**
     * R7.1, R7.2: switching the selector off lets go of every output selector (selection forgotten, filter left alone)
     * and drops the list; a slip station takes no outputs. A station still local whose machine selector is broken
     * refuses slips and keeps its outputs.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletsDroppedOnSwitchOffThenSlips(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, station);
                    rig.funnelFilter(0).setFilter(new ItemStack(Items.STONE));
                    helper.assertValueEqual(station.switchSelectorOff(),
                            WarehouseProductionBlockEntity.SelectorSwitchOff.SWITCHED_OFF, "switched off");
                    helper.assertValueEqual(station.selectorOutlets(), List.of(), "the outlets are dropped");
                    helper.assertValueEqual(outlet.status(), RecipeSelectorStatus.STATION_SWITCHED_OFF,
                            "the output selector is let go");
                    helper.assertValueEqual(outlet.selection(), Optional.empty(), "and has no selection");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.STONE, "the funnel's filter is left alone");
                    helper.assertFalse(outlet.linksBackAsOutlet(), "the station no longer lists it");

                    helper.assertValueEqual(station.setSelectorMode(SelectorMode.SLIPS, Optional.empty()),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "slips now");
                    helper.assertValueEqual(station.selectorOutlets(), List.of(), "still no outlets");
                    helper.assertValueEqual(station.outletRegistrationRefusal(rig.absPlate(1)),
                            Optional.of(OutletRegistration.REFUSED_SLIPS), "a slip station takes no outputs");

                    // A second station, local with a machine selector that is gone again.
                    WarehouseProductionBlockEntity second = rig.line.aisle.productionAt(SECOND_STATION);
                    BlockPos fakeSelector = helper.absolutePos(new BlockPos(14, BASE_Y, 6));
                    helper.assertValueEqual(second.registerSelector(fakeSelector, Optional.empty()),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "a machine selector");
                    rig.linkOutlet(1, second);
                    second.selectorRemoved(fakeSelector);
                    helper.assertValueEqual(second.selectorMode(), SelectorMode.LOCAL, "it stays local");
                    helper.assertValueEqual(second.setSelectorMode(SelectorMode.SLIPS, Optional.empty()),
                            WarehouseProductionBlockEntity.SelectorModeChange.REFUSED_OTHER_MODE,
                            "a local station refuses slips");
                    helper.assertValueEqual(second.selectorOutlets(), listOf(rig, 1), "and keeps its outlets");
                })
                .thenSucceed();
    }

    /** R7.3: a broken station lets go of its output selectors; their filters stay as they are. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletsClearedOnStationRemoval(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, rig.line.station());
                    rig.funnelFilter(0).setFilter(new ItemStack(Items.STONE));
                    rig.line.aisle.breakBlock(rig.line.stationPos());
                    helper.assertValueEqual(outlet.status(), RecipeSelectorStatus.STATION_SWITCHED_OFF,
                            "the output selector is let go");
                    helper.assertValueEqual(outlet.selection(), Optional.empty(), "and has no selection");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.STONE, "the funnel's filter is left alone");
                })
                .thenSucceed();
    }

    /** R7.4: a station loaded in a mode that does not select keeps no outlets, whatever its save lists. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletsClearedOnNonSelectingLoad(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    rig.linkOutlet(0, station);
                    CompoundTag stationTag = station.saveWithFullMetadata(helper.getLevel().registryAccess());
                    CompoundTag selector = stationTag.getCompound(WarehouseProductionBlockEntity.RECIPE_SELECTOR_TAG);
                    helper.assertTrue(selector.getLongArray(OUTLETS).length == 1, "one outlet saved");
                    selector.putString(MODE, SelectorMode.NONE.name());
                    helper.assertValueEqual(loadCopy(helper, station, stationTag,
                            WarehouseProductionBlockEntity.class).selectorOutlets(), List.of(),
                            "a station that does not select keeps no outlets");
                })
                .thenSucceed();
    }

    /** R7.5: a new machine selector takes over the outputs that are already there. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletsKeptOnMachineReRegistration(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, station);
                    rig.line.aisle.breakBlock(rig.line.selectorPos());
                    helper.assertValueEqual(station.linkedSelector(), Optional.empty(), "the machine selector is gone");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0), "the outlets stay");
                    helper.assertTrue(outlet.linksBackAsOutlet(), "and still link back");
                    rig.placeMachineSelector();
                    helper.assertValueEqual(station.linkedSelector(),
                            Optional.of(helper.absolutePos(rig.line.selectorPos())), "a new machine selector");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0), "the outlets are kept");
                    helper.assertTrue(outlet.linksBackAsOutlet(), "and link back");
                })
                .thenSucceed();
    }

    /**
     * R4: an entry whose plate is gone (broken while the station did not see it) is pruned, and a stale entry never
     * takes one of the {@value WarehouseProductionBlockEntity#MAX_SELECTOR_OUTLETS} places.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletPruneDropsABrokenEntry(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    rig.linkOutlet(0, station);
                    rig.linkOutlet(1, station);
                    rig.breakUnseen(0);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1),
                            "the station did not see the plate go");
                    helper.assertTrue(station.pruneOutlets(), "the prune drops an entry");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 1), "the other stays");
                    helper.assertFalse(station.pruneOutlets(), "a second prune drops nothing");

                    for (int i = 2; i <= 4; i++)
                        rig.linkOutlet(i, station);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 1, 2, 3, 4), "four outlets");
                    rig.setOutletBlocks(5);
                    helper.assertValueEqual(station.outletRegistrationRefusal(rig.absPlate(5)),
                            Optional.of(OutletRegistration.REFUSED_LIMIT), "a fifth is refused");
                    helper.assertValueEqual(station.registerOutlet(rig.absPlate(1)), OutletRegistration.ACCEPTED,
                            "a listed one registering again is taken");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 1, 2, 3, 4), "without a duplicate");
                    rig.breakUnseen(4);
                    helper.assertValueEqual(station.outletRegistrationRefusal(rig.absPlate(5)), Optional.empty(),
                            "the stale place is freed");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 1, 2, 3),
                            "the refusal check pruned first");
                })
                .thenSucceed();
    }

    // --- the commit point: outputs written with the machine, set-back (Task 4: D4, D5, R1, R12) -------------------

    private static final int LONG_TIMEOUT_TICKS = 6000;
    /** The saw line's return input (its {@code RETURN}). */
    private static final RackPosition RETURN = new RackPosition(2, 0, Side.RIGHT);
    private static final ItemKey STAIRS = ItemKey.of(Items.DEEPSLATE_TILE_STAIRS);
    private static final ItemKey SLAB = ItemKey.of(Items.DEEPSLATE_TILE_SLAB);
    private static final ItemKey WALL = ItemKey.of(Items.DEEPSLATE_TILE_WALL);

    /**
     * Watches the saw's filter and funnel 0's filter on every tick: they change only together, in one tick, to the same
     * item, and only while the saw is empty (the switch rule: the machine idle and empty).
     */
    private static final class OutletWatch {
        final OutletRig rig;
        boolean running;
        boolean feed;
        Item lastSaw;
        Item lastFunnel;
        int switches;

        OutletWatch(OutletRig rig, boolean feed) {
            this.rig = rig;
            this.feed = feed;
            rig.helper.onEachTick(this::tick);
        }

        void start() {
            lastSaw = rig.line.sawFilter();
            lastFunnel = rig.funnelFilterItem(0);
            running = true;
        }

        private void tick() {
            if (!running)
                return;
            GameTestHelper helper = rig.helper;
            Item saw = rig.line.sawFilter();
            Item funnel = rig.funnelFilterItem(0);
            boolean sawChanged = saw != lastSaw;
            boolean funnelChanged = funnel != lastFunnel;
            if (sawChanged || funnelChanged) {
                helper.assertTrue(sawChanged && funnelChanged, "the saw (" + lastSaw + " -> " + saw
                        + ") and the funnel (" + lastFunnel + " -> " + funnel + ") change in the same tick");
                helper.assertTrue(saw == funnel, "the funnel reads the saw's new result " + saw + ", got " + funnel);
                helper.assertTrue(rig.line.saw().inventory.isEmpty(), "the filters changed to " + saw
                        + " while the saw was not empty");
                switches++;
            }
            lastSaw = saw;
            lastFunnel = funnel;
            if (feed)
                rig.line.feedSaw();
        }
    }

    /**
     * D4: three switches back to back; the funnel's filter follows the saw's in the very tick the saw's changes, only
     * after an idle saw, and never in another tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = LONG_TIMEOUT_TICKS)
    public static void selectorOutletFollowsSawSwitchesInTheSameTick(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        OutletWatch watch = new OutletWatch(rig, true);
        UUID[] ids = new UUID[3];
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.AIR, "no line yet: the funnel is left alone");
                    ids[0] = rig.line.order(STAIRS, 2);
                    ids[1] = rig.line.order(SLAB, 2);
                    ids[2] = rig.line.order(WALL, 2);
                    watch.start();
                })
                .thenWaitUntil(() -> {
                    for (UUID id : ids)
                        rig.line.assertState(id, ProductionOrderState.COMPLETE);
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(watch.switches, 3, "three switches, the funnel with the saw each time");
                    helper.assertValueEqual(outlet[0].setBackCount(), 0, "nothing was ever set back");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.SET, "the output is set");
                })
                .thenSucceed();
    }

    /**
     * Review focus 1, R1: the switch write notifies the output selector inside {@code setFilter} while the station
     * still names the old line; the write is not set back to it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletSwitchWriteIsNotSetBack(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    helper.assertValueEqual(rig.pass(STAIRS, true), Optional.empty(), "stairs armed");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_STAIRS, "the funnel on stairs");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = rig.line.station();
                    helper.assertValueEqual(station.armLocalSelector(SLAB, true), Optional.empty(), "slab armed");
                    // The controller commits the switch only after the arm step: the station still names stairs here.
                    helper.assertValueEqual(station.selection(), Optional.of(STAIRS), "the station still on stairs");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                            "the funnel reads the slab after the write");
                    helper.assertValueEqual(outlet[0].selection(), Optional.of(SLAB), "the output's own selection");
                    station.selectorSwitched(SLAB, Optional.empty(), helper.getLevel().getGameTime());
                    station.setSelectorArmed(true, Optional.empty(), true);
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_SLAB, "the saw on slabs");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB, "the funnel on slabs");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.SET, "set, not set back");
                    helper.assertValueEqual(outlet[0].setBackCount(), 0, "nothing set back");
                })
                .thenSucceed();
    }

    /**
     * D5: a hand change of the funnel's filter is set back in the same call; the cap of four per tick leaves the fifth;
     * the next arm pass answers OUTLET_CONTESTED once and writes nothing, the pass after it writes the funnel again.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletHandChangeSetBackCapped(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "slab armed");
                    rig.handChange(0, Items.COBBLESTONE);
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                            "the hand change is set back in the same call");
                    helper.assertValueEqual(outlet[0].setBackCount(), 1, "counted once");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.SET_BACK, "status");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    for (int change = 0; change < RecipeSelectorBlockEntity.MAX_SET_BACKS_PER_TICK; change++) {
                        rig.handChange(0, Items.COBBLESTONE);
                        helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB, "set back " + change);
                    }
                    rig.handChange(0, Items.COBBLESTONE);
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.COBBLESTONE, "the fifth in a tick stays");
                    helper.assertValueEqual(outlet[0].setBackCount(),
                            1 + RecipeSelectorBlockEntity.MAX_SET_BACKS_PER_TICK, "four more set-backs");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.CONTESTED, "capped");
                    helper.assertValueEqual(rig.pass(STAIRS, true), Optional.of(SelectorWait.OUTLET_CONTESTED),
                            "the next arm pass says it once");
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_SLAB, "the saw is not written");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.COBBLESTONE, "nor the funnel");
                    helper.assertValueEqual(rig.line.station().selection(), Optional.of(SLAB), "no switch");
                    helper.assertValueEqual(rig.pass(SLAB, false), Optional.empty(), "the pass after it arms");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB, "the funnel again");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.SET, "set");
                })
                .thenSucceed();
    }

    /**
     * R9: the funnel's "exactly N" amount is the player's, across a line whose item stacks to 1 and across a hand change
     * of the item. Create's {@code setFilter} keeps the clamped count of the item before, so a hand change to another
     * item must never be taken for a new amount; a hand change of the amount on the selection is.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletKeepsFunnelAmountAcrossAHandChange(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        ItemKey bucket = ItemKey.of(Items.WATER_BUCKET);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, rig.line.station());
                    FilteringBehaviour filter = rig.funnelFilter(0);
                    filter.setFilter(new ItemStack(Items.STONE));
                    filter.upTo = false;
                    filter.count = 16;

                    helper.assertValueEqual(outlet.writeOutlet(SLAB), Optional.empty(), "slab written");
                    helper.assertValueEqual(outlet.keptCount(), OptionalInt.of(16), "the player's 16 taken over");
                    helper.assertValueEqual(filter.count, 16, "exactly 16 on the slab");

                    helper.assertValueEqual(outlet.writeOutlet(bucket), Optional.empty(), "bucket written");
                    helper.assertValueEqual(filter.count, 1, "a bucket stacks to 1");
                    helper.assertValueEqual(outlet.keptCount(), OptionalInt.of(16), "16 kept");

                    rig.handChange(0, Items.COBBLESTONE);
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.WATER_BUCKET, "the hand change is set back");
                    helper.assertValueEqual(outlet.setBackCount(), 1, "set back once");
                    helper.assertValueEqual(outlet.keptCount(), OptionalInt.of(16),
                            "a hand change of the item is no new amount");

                    helper.assertValueEqual(outlet.writeOutlet(SLAB), Optional.empty(), "slab again");
                    helper.assertValueEqual(filter.count, 16, "exactly 16 again");

                    filter.count = 8;
                    helper.assertValueEqual(outlet.writeOutlet(WALL), Optional.empty(), "wall written");
                    helper.assertValueEqual(outlet.keptCount(), OptionalInt.of(8), "the player's 8 taken over");
                    helper.assertValueEqual(filter.count, 8, "exactly 8 on the wall");
                })
                .thenSucceed();
    }

    /**
     * D4, I6: a List Filter in the funnel is never overwritten; the switch waits with OUTLET_FILTER_ITEM and writes
     * nothing, the machine included, and the order says so.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletFilterItemFailsClosed(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        UUID[] id = new UUID[1];
        ItemStack listFilter = AllItems.FILTER.asStack();
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    helper.assertValueEqual(rig.pass(STAIRS, true), Optional.empty(), "stairs armed");
                    rig.funnelFilter(0).setFilter(listFilter.copy());
                    helper.assertTrue(ItemStack.matches(rig.funnelFilter(0).getFilter(), listFilter),
                            "the List Filter went in");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.FILTER_ITEM, "the output says so");
                    id[0] = rig.line.order(SLAB, 2);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(rig.line.station().selectorArmFault(),
                            Optional.of(SelectorWait.OUTLET_FILTER_ITEM), "the station waits for the output");
                    helper.assertValueEqual(rig.line.controller().waitsForSelector(
                            rig.line.controller().productionOrder(id[0]).orElseThrow()),
                            SelectorWait.OUTLET_FILTER_ITEM, "and the order says so");
                })
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_STAIRS, "the saw is not switched");
                    helper.assertValueEqual(rig.line.station().selection(), Optional.of(STAIRS), "still stairs");
                    helper.assertTrue(ItemStack.matches(rig.funnelFilter(0).getFilter(), listFilter),
                            "the List Filter is unchanged, nothing lost");
                    helper.assertValueEqual(outlet[0].setBackCount(), 0, "nothing set back");
                })
                .thenSucceed();
    }

    /**
     * D4: the output's funnel gone, the switch waits with OUTLET_MISSING and leaves the saw; a funnel placed back lets
     * the switch run, the saw and the funnel on the new result in one tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletMissingBlockFailsClosed(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        long[] sawOnSlab = { -1L };
        long[] funnelOnSlab = { -1L };
        boolean[] watching = new boolean[1];
        helper.onEachTick(() -> {
            if (!watching[0])
                return;
            long now = helper.getLevel().getGameTime();
            if (sawOnSlab[0] < 0 && rig.line.sawFilter() == Items.DEEPSLATE_TILE_SLAB)
                sawOnSlab[0] = now;
            if (funnelOnSlab[0] < 0 && helper.getBlockState(rig.funnelPos(0)).is(AllBlocks.BRASS_FUNNEL.get())
                    && rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB)
                funnelOnSlab[0] = now;
        });
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    helper.assertValueEqual(rig.pass(STAIRS, true), Optional.empty(), "stairs armed");
                    helper.setBlock(rig.funnelPos(0), Blocks.AIR);
                    rig.line.order(SLAB, 2);
                    watching[0] = true;
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.line.station().selectorArmFault(),
                        Optional.of(SelectorWait.OUTLET_MISSING), "the station waits for the output"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_STAIRS, "the saw is not switched");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.NO_OUTLET, "no output");
                    helper.setBlock(rig.funnelPos(0), AllBlocks.BRASS_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.UP));
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(sawOnSlab[0] >= 0, "the saw switched to slabs");
                    helper.assertTrue(funnelOnSlab[0] >= 0, "the funnel switched to slabs");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(funnelOnSlab[0], sawOnSlab[0], "both in one tick");
                    helper.assertValueEqual(rig.line.station().selectorArmFault(), Optional.empty(), "no fault");
                })
                .thenSucceed();
    }

    /**
     * D4: a stale funnel filter (left by a hand while the output was latched contested) is written again on a
     * non-switching pass with an open order; the saw is never written in that pass.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletStaleFilterRewrittenWithoutSwitch(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        boolean[] watching = new boolean[1];
        boolean[] sawContested = new boolean[1];
        helper.onEachTick(() -> {
            if (!watching[0])
                return;
            helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_SLAB, "the saw is never written");
            helper.assertValueEqual(rig.line.station().selection(), Optional.of(SLAB), "no switch");
            if (rig.line.station().selectorArmFault().equals(Optional.of(SelectorWait.OUTLET_CONTESTED)))
                sawContested[0] = true;
        });
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    outlet[0] = rig.linkOutlet(0, rig.line.station());
                    rig.line.order(SLAB, 2);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(rig.line.station().selection(), Optional.of(SLAB), "the line on slabs");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB, "the funnel on slabs");
                })
                .thenExecute(() -> {
                    for (int change = 0; change <= RecipeSelectorBlockEntity.MAX_SET_BACKS_PER_TICK; change++)
                        rig.handChange(0, Items.COBBLESTONE);
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.COBBLESTONE, "the latched output left it");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.CONTESTED, "latched");
                    watching[0] = true;
                })
                .thenWaitUntil(() -> helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                        "the funnel reads the line again"))
                .thenExecute(() -> {
                    helper.assertTrue(sawContested[0], "one pass said OUTLET_CONTESTED first");
                    helper.assertValueEqual(rig.line.station().selectorArmFault(), Optional.empty(), "no fault now");
                })
                .thenSucceed();
    }

    /** D4, placement: a new output gets the station's line at once; without a line its filter is left alone. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletWritesTheLineAtPlacement(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    rig.setOutletBlocks(0);
                    rig.funnelFilter(0).setFilter(new ItemStack(Items.STONE));
                    RecipeSelectorBlockEntity first = rig.outlet(0);
                    helper.assertTrue(first.linkAsOutlet(station.getBlockPos()), "output selector 0 is linked");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.STONE, "no line: the filter is untouched");
                    helper.assertValueEqual(first.selection(), Optional.empty(), "and nothing selected");

                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the line on slabs");
                    rig.setOutletBlocks(1);
                    rig.funnelFilter(1).setFilter(new ItemStack(Items.STONE));
                    RecipeSelectorBlockEntity second = rig.outlet(1);
                    helper.assertTrue(second.linkAsOutlet(station.getBlockPos()), "output selector 1 is linked");
                    helper.assertTrue(rig.funnelFilterItem(1) == Items.DEEPSLATE_TILE_SLAB,
                            "a new output reads the line at once");
                    helper.assertValueEqual(second.selection(), Optional.of(SLAB), "its selection");
                    helper.assertValueEqual(second.status(), RecipeSelectorStatus.SET, "set");
                    helper.assertValueEqual(second.setBackCount(), 0, "nothing set back");
                })
                .thenSucceed();
    }

    // --- output faults clear before the gate (Task 5: R3, D4 step 0) ------------------------------------------------

    /**
     * Review focus 3, R3: the first switch of a station with a List Filter in its output funnel waits with
     * OUTLET_FILTER_ITEM; the gate gives no switch while that fault is stored and the station has no selection, so the
     * fault is re-checked before the gate. The List Filter taken out, the line arms within two passes, the saw and the
     * funnel on the stairs in the same tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletFilterItemFaultClearsOnFirstSwitch(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        OutletWatch watch = new OutletWatch(rig, false);
        ItemStack listFilter = AllItems.FILTER.asStack();
        ItemStack[] takenOut = { ItemStack.EMPTY };
        long[] clearedAt = { -1L };
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    rig.linkOutlet(0, rig.line.station());
                    rig.funnelFilter(0).setFilter(listFilter.copy());
                    helper.assertValueEqual(rig.line.station().selection(), Optional.empty(), "no line yet");
                    rig.line.order(STAIRS, 2);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.line.station().selectorArmFault(),
                        Optional.of(SelectorWait.OUTLET_FILTER_ITEM), "the first switch waits for the output"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(rig.line.sawFilter() != Items.DEEPSLATE_TILE_STAIRS, "the saw is not switched");
                    helper.assertValueEqual(rig.line.station().selection(), Optional.empty(), "still no line");
                    helper.assertValueEqual(rig.line.station().selectorArmFault(),
                            Optional.of(SelectorWait.OUTLET_FILTER_ITEM), "the fault stays while the filter is in");
                    takenOut[0] = rig.funnelFilter(0).getFilter().copy();
                    rig.funnelFilter(0).setFilter(ItemStack.EMPTY);
                    helper.assertTrue(ItemStack.matches(takenOut[0], listFilter), "the List Filter is taken out whole");
                    clearedAt[0] = helper.getTick();
                    watch.start();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_STAIRS, "the saw on stairs");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_STAIRS, "the funnel on stairs");
                })
                .thenExecute(() -> {
                    long waited = helper.getTick() - clearedAt[0];
                    helper.assertTrue(waited <= 40, "armed within two passes, took " + waited + " ticks");
                    helper.assertValueEqual(watch.switches, 1, "one switch, the saw and the funnel in one tick");
                    helper.assertValueEqual(rig.line.station().selectorArmFault(), Optional.empty(), "no fault");
                    helper.assertValueEqual(rig.line.station().selection(), Optional.of(STAIRS), "the line on stairs");
                })
                .thenSucceed();
    }

    /**
     * R3: the first switch of a station whose output faces air waits with OUTLET_MISSING; a brass funnel placed lets
     * the line arm within two passes, the saw and the funnel on the stairs in one tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletMissingFunnelFaultClearsWhenPlaced(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        long[] sawOnStairs = { -1L };
        long[] funnelOnStairs = { -1L };
        long[] placedAt = { -1L };
        helper.onEachTick(() -> {
            if (placedAt[0] < 0)
                return;
            long now = helper.getTick();
            if (sawOnStairs[0] < 0 && rig.line.sawFilter() == Items.DEEPSLATE_TILE_STAIRS)
                sawOnStairs[0] = now;
            if (funnelOnStairs[0] < 0 && helper.getBlockState(rig.funnelPos(0)).is(AllBlocks.BRASS_FUNNEL.get())
                    && rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_STAIRS)
                funnelOnStairs[0] = now;
        });
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    rig.linkOutlet(0, rig.line.station());
                    helper.setBlock(rig.funnelPos(0), Blocks.AIR);
                    rig.line.order(STAIRS, 2);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.line.station().selectorArmFault(),
                        Optional.of(SelectorWait.OUTLET_MISSING), "the first switch waits for the output"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(rig.line.sawFilter() != Items.DEEPSLATE_TILE_STAIRS, "the saw is not switched");
                    helper.assertValueEqual(rig.line.station().selection(), Optional.empty(), "still no line");
                    helper.setBlock(rig.funnelPos(0), AllBlocks.BRASS_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.UP));
                    placedAt[0] = helper.getTick();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(sawOnStairs[0] >= 0, "the saw switched to stairs");
                    helper.assertTrue(funnelOnStairs[0] >= 0, "the funnel switched to stairs");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(funnelOnStairs[0], sawOnStairs[0], "both in one tick");
                    helper.assertTrue(sawOnStairs[0] - placedAt[0] <= 40,
                            "armed within two passes, took " + (sawOnStairs[0] - placedAt[0]) + " ticks");
                    helper.assertValueEqual(rig.line.station().selectorArmFault(), Optional.empty(), "no fault");
                })
                .thenSucceed();
    }

    /**
     * Spec D4 step 0: a station prunes its loaded output entries once in its first controller pass after a load, with
     * no order open, so a plate broken while the station did not see it never stays listed until the next order.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletStaleEntryPrunedOnFirstPassAfterLoad(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        long[] loadedAt = { -1L };
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    rig.linkOutlet(0, station);
                    rig.linkOutlet(1, station);
                    // The fresh station's own first pass after its load; taken here, so only the test's load is left.
                    station.pruneOutletsAfterLoad();
                    helper.assertFalse(station.pruneOutletsAfterLoad(), "once per load");
                    rig.breakUnseen(0);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1),
                            "the station did not see the plate go");
                })
                // Passes before the load drop nothing: no order is open, so no arm step runs.
                .thenIdle(40)
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = rig.line.station();
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1),
                            "no arm step without an order");
                    CompoundTag tag = station.saveWithFullMetadata(helper.getLevel().registryAccess());
                    station.loadWithComponents(tag, helper.getLevel().registryAccess());
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1),
                            "the load keeps an in-range entry");
                    loadedAt[0] = helper.getTick();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.line.station().selectorOutlets(), listOf(rig, 1),
                        "the first pass after the load pruned the stale entry"))
                .thenExecute(() -> {
                    long waited = helper.getTick() - loadedAt[0];
                    helper.assertTrue(waited <= 40, "pruned within two passes, took " + waited + " ticks");
                })
                .thenSucceed();
    }

    // --- sneak-placement on funnels and pipes (Task 6: D1, D2, D6, R4, R5, R10) ------------------------------------

    /** A clicker of its own whose {@code items} selectors are linked to the saw line's station by a real sneak-click. */
    private static RecipeSelectorBlockGameTests.Clicker linkedClicker(OutletRig rig, int items) {
        RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(rig.helper, items);
        clicker.click(rig.line.stationPos(), Direction.UP, true);
        clicker.assertTold(WareworksLang.SELECTOR_LINKED_STATION);
        return clicker;
    }

    /** A brass funnel at the rig's slot {@code i}, facing up, with nothing on it. */
    private static void setBrassFunnel(OutletRig rig, int i) {
        rig.helper.setBlock(rig.funnelPos(i), AllBlocks.BRASS_FUNNEL.getDefaultState()
                .setValue(FunnelBlock.FACING, Direction.UP));
    }

    /**
     * A sneak-click on {@code face} of the block at {@code pos} that must place an output selector: told so, one item
     * used, the plate in front of that face. Returns the placed selector.
     */
    private static RecipeSelectorBlockEntity placeOutlet(GameTestHelper helper,
            RecipeSelectorBlockGameTests.Clicker clicker, BlockPos pos, Direction face) {
        int before = clicker.hand().getCount();
        helper.assertTrue(clicker.click(pos, face, true).consumesAction(), "a selector is placed on " + pos);
        clicker.assertTold(WareworksLang.SELECTOR_PLACED_OUTLET);
        helper.assertValueEqual(clicker.hand().getCount(), before - 1, "the placement used one item");
        BlockPos plate = pos.relative(face);
        if (helper.getBlockEntity(plate) instanceof RecipeSelectorBlockEntity selector)
            return selector;
        helper.fail("no Recipe Selector", plate);
        throw new IllegalStateException("unreachable");
    }

    /** {@code outlet} is an output selector of {@code kind}, linked to the saw line's station and listed by it. */
    private static void assertOutletOf(OutletRig rig, RecipeSelectorBlockEntity outlet, SelectorOutlet.Kind kind) {
        GameTestHelper helper = rig.helper;
        WarehouseProductionBlockEntity station = rig.line.station();
        helper.assertValueEqual(outlet.role(), SelectorRole.OUTLET, "an output selector");
        helper.assertValueEqual(outlet.outletKind(), Optional.of(kind), "of the kind " + kind);
        helper.assertValueEqual(outlet.linkedStation(), Optional.of(station.getBlockPos()), "linked to the station");
        helper.assertTrue(station.selectorOutlets().contains(outlet.getBlockPos()), "the station lists it");
        helper.assertTrue(outlet.linksBackAsOutlet(), "and the station links back");
    }

    /** What the filter of the block at the test-relative {@code pos} names. */
    private static Item filterItemAt(GameTestHelper helper, BlockPos pos) {
        FilteringBehaviour filter = BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(pos),
                FilteringBehaviour.TYPE);
        if (filter == null)
            helper.fail("no filter", pos);
        return filter.getFilter().getItem();
    }

    /**
     * D1, D2: a sneak-click on a brass funnel's side places an output selector; with the station on the slab line the
     * funnel reads the slab at once.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletSneakPlacedOnBrassFunnel(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    setBrassFunnel(rig, 0);
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    RecipeSelectorBlockEntity outlet = placeOutlet(helper, clicker, rig.funnelPos(0), Direction.EAST);
                    assertOutletOf(rig, outlet, SelectorOutlet.Kind.FUNNEL);
                    helper.assertValueEqual(rig.line.station().selectorOutlets(),
                            List.of(helper.absolutePos(rig.funnelPos(0).east())), "the only output");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                            "the funnel reads the slab at once");
                    helper.assertValueEqual(rig.line.selector().role(), SelectorRole.MACHINE,
                            "the machine selector stays one");
                })
                .thenSucceed();
    }

    /** D2: a brass belt funnel on a real belt takes an output selector on its side. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletSneakPlacedOnBrassBeltFunnel(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        BlockPos beltStart = new BlockPos(10, BASE_Y, 4);
        BlockPos beltEnd = new BlockPos(10, BASE_Y, 6);
        BlockPos beltFunnel = beltStart.south().above();
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    BeltConnectorItem.createBelts(helper.getLevel(), helper.absolutePos(beltStart),
                            helper.absolutePos(beltEnd));
                    helper.setBlock(beltFunnel, AllBlocks.BRASS_BELT_FUNNEL.getDefaultState()
                            .setValue(BeltFunnelBlock.HORIZONTAL_FACING, Direction.EAST));
                })
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.assertTrue(AllBlocks.BRASS_BELT_FUNNEL.has(helper.getBlockState(beltFunnel)),
                            "a brass belt funnel on the belt");
                    rig.placeMachineSelector();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    RecipeSelectorBlockEntity outlet = placeOutlet(helper, clicker, beltFunnel, Direction.EAST);
                    assertOutletOf(rig, outlet, SelectorOutlet.Kind.FUNNEL);
                    helper.assertTrue(filterItemAt(helper, beltFunnel) == Items.DEEPSLATE_TILE_SLAB,
                            "the belt funnel reads the slab at once");
                })
                .thenSucceed();
    }

    /** D2: a Smart Fluid Pipe takes an output selector on its top; on the slab line it reads the slab, which no fluid is. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletSneakPlacedOnSmartPipe(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    BlockPos pipe = rig.funnelPos(0);
                    helper.setBlock(pipe, AllBlocks.SMART_FLUID_PIPE.getDefaultState());
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    RecipeSelectorBlockEntity outlet = placeOutlet(helper, clicker, pipe, Direction.UP);
                    assertOutletOf(rig, outlet, SelectorOutlet.Kind.SMART_PIPE);
                    helper.assertTrue(filterItemAt(helper, pipe) == Items.DEEPSLATE_TILE_SLAB,
                            "the pipe reads the slab item at once");
                })
                .thenSucceed();
    }

    /** D2: an andesite funnel has no filter: refused with its own reason, nothing placed, the item kept. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedOnAndesiteFunnel(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    helper.setBlock(rig.funnelPos(0), AllBlocks.ANDESITE_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.UP));
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    clicker.refused(rig.funnelPos(0), Direction.UP, WareworksLang.SELECTOR_REFUSED_OUTLET_NOT_FILTERING);
                    helper.assertValueEqual(rig.line.station().selectorOutlets(), List.of(), "nothing listed");
                })
                .thenSucceed();
    }

    /** D6: a station without a machine selector refuses an output selector; so does a slip station. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedWithoutMachineSelector(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    setBrassFunnel(rig, 0);
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    clicker.refused(rig.funnelPos(0), Direction.UP, WareworksLang.SELECTOR_REFUSED_OUTLET_NO_MACHINE);
                    WarehouseProductionBlockEntity station = rig.line.station();
                    helper.assertValueEqual(station.setSelectorMode(SelectorMode.SLIPS, Optional.empty()),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "a slip station");
                    clicker.refused(rig.funnelPos(0), Direction.UP, WareworksLang.SELECTOR_REFUSED_SLIPS_ACTIVE);
                    helper.assertValueEqual(station.selectorOutlets(), List.of(), "nothing listed");
                })
                .thenSucceed();
    }

    /** D2: the Ender Recipe Selector never drives a funnel or pipe. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedForEnderTier(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    setBrassFunnel(rig, 0);
                    BlockPos pipe = rig.funnelPos(2);
                    helper.setBlock(pipe, AllBlocks.SMART_FLUID_PIPE.getDefaultState());
                    RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 1);
                    clicker.player.setItemInHand(InteractionHand.MAIN_HAND,
                            new ItemStack(WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem(), 2));
                    clicker.refused(rig.funnelPos(0), Direction.UP, WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET);
                    clicker.refused(pipe, Direction.UP, WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET);
                    helper.assertFalse(helper.getBlockState(rig.platePos(0))
                            .is(WareworksBlocks.ENDER_RECIPE_SELECTOR.get()), "no Ender selector on the funnel");
                    helper.assertFalse(helper.getBlockState(pipe.above())
                            .is(WareworksBlocks.ENDER_RECIPE_SELECTOR.get()), "no Ender selector on the pipe");
                })
                .thenSucceed();
    }

    /**
     * D2, R4: four output selectors per station; a fifth is refused, and a stale entry the station never heard of is
     * pruned before the cap is tested, so the fifth then takes its place.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedOverTheLimitCountsOnlyLiveEntries(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 8);
                    for (int i = 0; i <= 4; i++)
                        setBrassFunnel(rig, i);
                    for (int i = 0; i < WarehouseProductionBlockEntity.MAX_SELECTOR_OUTLETS; i++)
                        placeOutlet(helper, clicker, rig.funnelPos(i), Direction.UP);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1, 2, 3), "four outputs");
                    clicker.refused(rig.funnelPos(4), Direction.UP, WareworksLang.SELECTOR_REFUSED_OUTLET_LIMIT);
                    rig.breakUnseen(0);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0, 1, 2, 3),
                            "the station did not hear of the broken one");
                    placeOutlet(helper, clicker, rig.funnelPos(4), Direction.UP);
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 1, 2, 3, 4),
                            "the stale entry was pruned and the fifth took its place");
                })
                .thenSucceed();
    }

    /** D2, I8: one writer per filter: a second selector on another face of the same funnel is refused. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedForASecondWriter(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    setBrassFunnel(rig, 0);
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 4);
                    placeOutlet(helper, clicker, rig.funnelPos(0), Direction.UP);
                    clicker.refused(rig.funnelPos(0), Direction.EAST, WareworksLang.SELECTOR_REFUSED_MACHINE_TAKEN);
                    helper.assertValueEqual(rig.line.station().selectorOutlets(), listOf(rig, 0), "one output");
                })
                .thenSucceed();
    }

    /**
     * R10: a brass funnel that inserts into the station's machine feeds it and is refused; the same funnel extracting
     * takes the machine's output and is accepted.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedOnAFunnelFeedingTheMachine(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    // Attached to the saw's west face: it faces west, so the block it hangs on is the saw.
                    BlockPos funnel = rig.line.sawPos().west();
                    BlockState inserting = AllBlocks.BRASS_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.WEST).setValue(FunnelBlock.EXTRACTING, false);
                    helper.setBlock(funnel, inserting);
                    RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(rig, 2);
                    clicker.refused(funnel, Direction.UP, WareworksLang.SELECTOR_REFUSED_OUTLET_FEEDS_MACHINE);
                    helper.setBlock(funnel, inserting.setValue(FunnelBlock.EXTRACTING, true));
                    RecipeSelectorBlockEntity outlet = placeOutlet(helper, clicker, funnel, Direction.UP);
                    assertOutletOf(rig, outlet, SelectorOutlet.Kind.FUNNEL);
                })
                .thenSucceed();
    }

    /**
     * R5 (review focus 4): an output selector whose plate would stand beside a Basin is refused, since a plate there
     * turns the Basin's spout down; on another face of the same funnel, away from the Basin, it is placed. The rig's
     * blocks only: no item moves here.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletRefusedWhenThePlateBlocksTheSpout(GameTestHelper helper) {
        SelectorFluidGameTests.BasinRig rig = new SelectorFluidGameTests.BasinRig(helper);
        BlockPos basin = rig.basinPos;
        // Below the Basin's east neighbour: y 1 is the floor layer and may be replaced; the burner is under the Basin.
        BlockPos funnel = basin.east().below();
        rig.start()
                .thenExecute(() -> {
                    helper.setBlock(funnel, AllBlocks.BRASS_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.EAST).setValue(FunnelBlock.EXTRACTING, true));
                    helper.setBlock(funnel.east(), Blocks.AIR);
                    RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 2);
                    clicker.click(rig.aisle.rackPos(SelectorFluidGameTests.STATION_A), Direction.UP, true);
                    clicker.assertTold(WareworksLang.SELECTOR_LINKED_STATION);
                    // On top of the funnel the plate stands at the Basin's east side, where its spout may turn.
                    clicker.refused(funnel, Direction.UP, WareworksLang.SELECTOR_REFUSED_OUTLET_BLOCKS_SPOUT);
                    RecipeSelectorBlockEntity outlet = placeOutlet(helper, clicker, funnel, Direction.EAST);
                    helper.assertValueEqual(outlet.role(), SelectorRole.OUTLET, "an output selector");
                    helper.assertValueEqual(rig.station().selectorOutlets(),
                            List.of(helper.absolutePos(funnel.east())), "listed by the Basin's station");
                })
                .thenSucceed();
    }

    /** D6: a broken output selector leaves its station's list; the funnel keeps the filter it was given. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletBrokenUnregistersKeepsFilter(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    setBrassFunnel(rig, 0);
                    placeOutlet(helper, linkedClicker(rig, 2), rig.funnelPos(0), Direction.UP);
                    helper.assertValueEqual(rig.line.station().selectorOutlets(), listOf(rig, 0), "listed");
                    helper.destroyBlock(rig.platePos(0));
                    helper.assertValueEqual(rig.line.station().selectorOutlets(), List.of(), "the list is empty");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                            "the funnel keeps its filter");
                })
                .thenSucceed();
    }

    /**
     * D6: with the machine selector broken the output selectors stay listed and wait for it, writing nothing; a new
     * machine selector picks them up, and the next switch writes the saw and the funnel in one tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = LONG_TIMEOUT_TICKS)
    public static void selectorMachineSelectorBrokenOutletsWait(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        OutletWatch watch = new OutletWatch(rig, false);
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    rig.bindReturn();
                    setBrassFunnel(rig, 0);
                    outlet[0] = placeOutlet(helper, linkedClicker(rig, 2), rig.funnelPos(0), Direction.UP);
                    helper.destroyBlock(rig.line.selectorPos());
                    WarehouseProductionBlockEntity station = rig.line.station();
                    helper.assertValueEqual(station.linkedSelector(), Optional.empty(), "the machine selector is gone");
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, 0), "the output stays listed");
                    watch.start();
                    rig.line.order(STAIRS, 2);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(outlet[0] != null, "the output selector was placed");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.WAITS_FOR_MACHINE_SELECTOR,
                            "the output waits for the machine selector");
                })
                .thenExecute(() -> {
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.AIR, "the funnel was not written");
                    helper.assertTrue(rig.line.sawFilter() == Items.AIR, "nor the saw");
                    rig.placeMachineSelector();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(rig.line.sawFilter() == Items.DEEPSLATE_TILE_STAIRS, "the saw on stairs");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_STAIRS, "the funnel on stairs");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(watch.switches, 1, "one switch, the saw and the funnel together");
                    helper.assertValueEqual(outlet[0].status(), RecipeSelectorStatus.SET, "the output is set");
                })
                .thenSucceed();
    }

    // --- plain clicks caught before Create (Task 7: D7, R2) ---------------------------------------------------------

    /**
     * The hit at the centre of the filter box on {@code face} of the block at the test-relative {@code pos}, computed
     * from Create's own {@code ValueBoxTransform}; fails unless Create's {@code testHit} takes it, so the click is the
     * one {@code ValueSettingsInputHandler} would take.
     */
    private static BlockHitResult filterBoxHit(GameTestHelper helper, BlockPos pos, Direction face) {
        BlockPos absolute = helper.absolutePos(pos);
        FilteringBehaviour filter = BlockEntityBehaviour.get(helper.getLevel(), absolute, FilteringBehaviour.TYPE);
        if (filter == null)
            helper.fail("no filter", pos);
        ValueBoxTransform slot = filter.getSlotPositioning();
        if (slot instanceof ValueBoxTransform.Sided sided)
            sided.fromSide(face);
        Vec3 offset = slot.getLocalOffset(helper.getLevel(), absolute, helper.getBlockState(pos));
        helper.assertTrue(offset != null, "the filter box is shown on " + face);
        Vec3 hit = Vec3.atLowerCornerOf(absolute).add(offset);
        helper.assertTrue(filter.testHit(hit), "Create's testHit takes the click on the filter box at " + pos);
        return new BlockHitResult(hit, face, absolute, false);
    }

    /** A plain (not sneaking) main-hand click with {@code hit}, the only packet a client sends for it. */
    private static InteractionResult plainClick(GameTestHelper helper, RecipeSelectorBlockGameTests.Clicker clicker,
            BlockHitResult hit) {
        clicker.player.setShiftKeyDown(false);
        return clicker.player.gameMode.useItemOn(clicker.player, helper.getLevel(),
                clicker.player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
    }

    /** A brass funnel in insert mode facing up at the test-relative {@code pos}: Create applies a short click at once. */
    private static void setCollectingBrassFunnel(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, AllBlocks.BRASS_FUNNEL.getDefaultState().setValue(FunnelBlock.FACING, Direction.UP)
                .setValue(FunnelBlock.EXTRACTING, false));
    }

    /**
     * R2 (review focus 2): selector in the main hand, an iron ingot in the off hand, a plain main-hand click on a brass
     * funnel's filter box: caught with FAIL (so a client never tries the off hand), the filter unchanged, both hands
     * kept, the player told to sneak.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorPlainClickWithOtherOffHandItemIsCaught(GameTestHelper helper) {
        BlockPos funnel = new BlockPos(3, BASE_Y + 1, 3);
        setCollectingBrassFunnel(helper, funnel);
        RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 2);
        clicker.player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.IRON_INGOT, 5));
        InteractionResult result = plainClick(helper, clicker, filterBoxHit(helper, funnel, Direction.EAST));
        helper.assertValueEqual(result, InteractionResult.FAIL, "the plain click is caught");
        helper.assertTrue(filterItemAt(helper, funnel) == Items.AIR, "the funnel's filter stays empty");
        helper.assertTrue(clicker.hand().is(WareworksBlocks.RECIPE_SELECTOR.asItem()) && clicker.hand().getCount() == 2,
                "the selector stays in the main hand");
        ItemStack offHand = clicker.player.getOffhandItem();
        helper.assertTrue(offHand.is(Items.IRON_INGOT) && offHand.getCount() == 5, "the ingot stays in the off hand");
        clicker.assertTold(WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET);
        helper.succeed();
    }

    /**
     * R2 (review focus 2): with an empty main hand and the selector in the off hand, the main-hand click on an armed
     * output's filter box is Create's empty-hand click: it clears the filter and the output sets it back in the same
     * call; the selector stays in the off hand.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorEmptyMainHandClickIsSetBack(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, rig.line.station());
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "slab armed");
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB, "the funnel reads the slab");
                    RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 1);
                    clicker.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    clicker.player.setItemInHand(InteractionHand.OFF_HAND,
                            new ItemStack(WareworksBlocks.RECIPE_SELECTOR.asItem(), 3));
                    plainClick(helper, clicker, filterBoxHit(helper, rig.funnelPos(0), Direction.EAST));
                    helper.assertTrue(rig.funnelFilterItem(0) == Items.DEEPSLATE_TILE_SLAB,
                            "Create cleared the filter and the output set it back");
                    helper.assertValueEqual(outlet.setBackCount(), 1, "set back once");
                    helper.assertValueEqual(outlet.status(), RecipeSelectorStatus.SET_BACK, "status");
                    ItemStack offHand = clicker.player.getOffhandItem();
                    helper.assertTrue(offHand.is(WareworksBlocks.RECIPE_SELECTOR.asItem()) && offHand.getCount() == 3,
                            "the selector stays in the off hand");
                })
                .thenSucceed();
    }

    /** D7: a plain click with the selector on a Smart Fluid Pipe's filter box is caught the same way. */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorPlainClickOnSmartPipeIsCaught(GameTestHelper helper) {
        BlockPos pipe = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(pipe, AllBlocks.SMART_FLUID_PIPE.getDefaultState());
        RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 2);
        InteractionResult result = plainClick(helper, clicker, filterBoxHit(helper, pipe, Direction.UP));
        helper.assertValueEqual(result, InteractionResult.FAIL, "the plain click is caught");
        helper.assertTrue(filterItemAt(helper, pipe) == Items.AIR, "the pipe's filter stays empty");
        helper.assertValueEqual(clicker.hand().getCount(), 2, "the selector stays in the hand");
        clicker.assertTold(WareworksLang.SELECTOR_SNEAK_TO_PLACE_OUTLET);
        helper.succeed();
    }

    /**
     * D7: a plain click on a collecting brass funnel's open face, where Create's funnel would take the held stack into
     * the chest behind it: caught, the selector stays in the hand, the chest stays empty.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void selectorPlainClickOnCollectingFunnelKeepsItem(GameTestHelper helper) {
        BlockPos chest = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(chest, Blocks.CHEST);
        BlockPos funnel = chest.above();
        setCollectingBrassFunnel(helper, funnel);
        RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 2);
        BlockPos absolute = helper.absolutePos(funnel);
        BlockHitResult open = new BlockHitResult(Vec3.atCenterOf(absolute).relative(Direction.UP, 0.5), Direction.UP,
                absolute, false);
        InteractionResult result = plainClick(helper, clicker, open);
        helper.assertValueEqual(result, InteractionResult.FAIL, "the plain click is caught");
        helper.assertValueEqual(clicker.hand().getCount(), 2, "the selector stays in the hand");
        if (!(helper.getBlockEntity(chest) instanceof Container container))
            throw new IllegalStateException("no chest");
        helper.assertTrue(container.isEmpty(), "nothing went into the chest");
        helper.assertTrue(filterItemAt(helper, funnel) == Items.AIR, "the funnel's filter stays empty");
        helper.succeed();
    }

    /** D7: the Ender Recipe Selector's plain click on a brass funnel is caught with its own refusal. */
    @GameTest(template = EMPTY_7X5X7)
    public static void enderPlainClickOnFunnelSaysEnderRefusal(GameTestHelper helper) {
        BlockPos funnel = new BlockPos(3, BASE_Y + 1, 3);
        setCollectingBrassFunnel(helper, funnel);
        RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, 1);
        clicker.player.setItemInHand(InteractionHand.MAIN_HAND,
                new ItemStack(WareworksBlocks.ENDER_RECIPE_SELECTOR.asItem(), 2));
        InteractionResult result = plainClick(helper, clicker, filterBoxHit(helper, funnel, Direction.EAST));
        helper.assertValueEqual(result, InteractionResult.FAIL, "the plain click is caught");
        helper.assertTrue(filterItemAt(helper, funnel) == Items.AIR, "the funnel's filter stays empty");
        helper.assertValueEqual(clicker.hand().getCount(), 2, "the Ender selector stays in the hand");
        clicker.assertTold(WareworksLang.SELECTOR_REFUSED_ENDER_OUTLET);
        helper.succeed();
    }

    // --- goggles of output and machine selectors (Task 8: D8) -------------------------------------------------------

    /**
     * The summary a client would get for {@code selector} once a player looks at it (server side here). The goggle lines
     * themselves need the client font ({@code LangBuilder#forGoggles}), so these tests pin the summary's line decisions,
     * which {@code addToGoggleTooltip} reads; the drawn lines are shot in the {@code selectoroutlet} scenario.
     */
    private static RecipeSelectorGoggleSummary observed(RecipeSelectorBlockEntity selector) {
        selector.onGoggleObserved();
        return selector.summary();
    }

    private static RecipeSelectorGoggleSummary roundTrip(GameTestHelper helper, RecipeSelectorGoggleSummary summary) {
        CompoundTag tag = new CompoundTag();
        summary.write(tag, helper.getLevel().registryAccess());
        return RecipeSelectorGoggleSummary.read(tag, helper.getLevel().registryAccess());
    }

    /** A Smart Fluid Pipe at the rig's slot {@code i} with a selector plate on it facing down, linked to the station. */
    private static RecipeSelectorBlockEntity linkPipeOutlet(OutletRig rig, int i) {
        rig.helper.setBlock(rig.funnelPos(i), AllBlocks.SMART_FLUID_PIPE.getDefaultState());
        rig.helper.setBlock(rig.platePos(i), WareworksBlocks.RECIPE_SELECTOR.getDefaultState()
                .setValue(RecipeSelectorBlock.FACING, Direction.DOWN));
        RecipeSelectorBlockEntity outlet = rig.outlet(i);
        rig.helper.assertTrue(outlet.linkAsOutlet(rig.line.station().getBlockPos()), "pipe selector " + i + " linked");
        return outlet;
    }

    /**
     * D8: an output selector's goggles name its role and block, the station and the value it holds, and no machine
     * line; the summary reaches the client unchanged.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletGogglesNameRoleStationAndValue(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, rig.line.station());
                    RecipeSelectorGoggleSummary summary = outlet.createSummary();
                    helper.assertValueEqual(summary.role(), SelectorRole.OUTLET, "the output role");
                    helper.assertValueEqual(summary.outletKind(), Optional.of(SelectorOutlet.Kind.FUNNEL), "a funnel");
                    helper.assertValueEqual(summary.filter(),
                            Optional.of(BuiltInRegistries.ITEM.getKey(Items.DEEPSLATE_TILE_SLAB)), "the slab held");
                    helper.assertTrue(summary.filterKnown(), "the funnel was read");
                    helper.assertTrue(summary.machine().isEmpty(), "no machine for an output");
                    helper.assertTrue(summary.kind().isEmpty(), "no machine kind for an output");
                    helper.assertTrue(!summary.closed(), "an item line passes a funnel");
                    helper.assertValueEqual(summary.outlets(), 0, "an output counts no outputs");
                    Component name = AllBlocks.BRASS_FUNNEL.get().getName();
                    helper.assertValueEqual(summary.outletName(), Optional.of(name), "the block's name");
                    helper.assertTrue(summary.station().isPresent(), "the station named");

                    RecipeSelectorGoggleSummary shown = observed(outlet);
                    helper.assertValueEqual(shown, summary, "the observed summary is the one built");
                    String role = WareworksLang.translateDirect(WareworksLang.SELECTOR_GOGGLES_OUTLET_ROLE, name)
                            .getString();
                    helper.assertValueEqual(shown.roleLine().map(Component::getString), Optional.of(role),
                            "the role line");
                    helper.assertTrue(!shown.showsMachineLine(), "no machine line for an output");
                    helper.assertTrue(!shown.showsClosedLine(), "not closed");
                    helper.assertTrue(!shown.showsOutletCount(), "no count line at an output");
                    helper.assertValueEqual(roundTrip(helper, summary), summary, "the client reads the same summary");
                })
                .thenSucceed();
    }

    /**
     * D8: an output of the other kind says it is closed: a Smart Fluid Pipe on an item line, a funnel on a fluid line
     * (whose bucket it shows as the fluid).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletGogglesSayClosedOnTheOtherKind(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    helper.assertValueEqual(rig.pass(SLAB, true), Optional.empty(), "the station on the slab line");
                    RecipeSelectorBlockEntity pipe = linkPipeOutlet(rig, 1);
                    RecipeSelectorGoggleSummary pipeSummary = pipe.createSummary();
                    helper.assertValueEqual(pipeSummary.outletKind(), Optional.of(SelectorOutlet.Kind.SMART_PIPE),
                            "a pipe");
                    helper.assertTrue(pipeSummary.closed(), "an item line never passes a pipe");
                    helper.assertTrue(observed(pipe).showsClosedLine(), "the closed line at the pipe");

                    RecipeSelectorBlockEntity funnel = rig.linkOutlet(0, station);
                    helper.assertTrue(!funnel.createSummary().closed(), "the funnel passes the slab line");
                    ItemKey chocolate = FluidResults.bucketOf("create:chocolate").orElseThrow();
                    station.selectorSwitched(chocolate, Optional.of("create:chocolate"),
                            helper.getLevel().getGameTime());
                    helper.assertValueEqual(funnel.writeOutlet(chocolate), Optional.empty(), "the bucket written");
                    RecipeSelectorGoggleSummary funnelSummary = funnel.createSummary();
                    helper.assertTrue(funnelSummary.closed(), "a fluid line never passes a funnel");
                    helper.assertValueEqual(funnelSummary.filterFluid(), Optional.of("create:chocolate"),
                            "the bucket shown as its fluid");
                    helper.assertTrue(!pipe.createSummary().closed(), "the pipe passes the fluid line");
                    helper.assertTrue(observed(funnel).showsClosedLine(), "the closed line at the funnel");
                })
                .thenSucceed();
    }

    /** D8: the machine selector's goggles count its outputs, and an old summary reads as a machine with none. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorMachineGogglesCountOutlets(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    RecipeSelectorBlockEntity machine = rig.line.selector();
                    RecipeSelectorGoggleSummary none = machine.createSummary();
                    helper.assertValueEqual(none.role(), SelectorRole.MACHINE, "the machine role");
                    helper.assertValueEqual(none.outlets(), 0, "no outputs yet");
                    helper.assertTrue(!observed(machine).showsOutletCount(), "no count line without outputs");
                    helper.assertTrue(none.showsMachineLine() && none.roleLine().isEmpty(),
                            "the machine line, no role line");

                    rig.linkOutlet(0, rig.line.station());
                    rig.linkOutlet(1, rig.line.station());
                    RecipeSelectorGoggleSummary two = machine.createSummary();
                    helper.assertValueEqual(two.outlets(), 2, "two outputs");
                    helper.assertTrue(observed(machine).showsOutletCount(), "the count line");
                    helper.assertValueEqual(roundTrip(helper, two), two, "the client reads the same summary");

                    CompoundTag old = new CompoundTag();
                    two.write(old, helper.getLevel().registryAccess());
                    for (String key : List.of("Role", "OutletKind", "OutletName", "Closed", "Outlets"))
                        old.remove(key);
                    RecipeSelectorGoggleSummary read = RecipeSelectorGoggleSummary.read(old,
                            helper.getLevel().registryAccess());
                    helper.assertValueEqual(read.role(), SelectorRole.MACHINE, "an old summary is a machine's");
                    helper.assertValueEqual(read.outlets(), 0, "with no outputs");
                    helper.assertTrue(read.outletKind().isEmpty() && read.outletName().isEmpty() && !read.closed(),
                            "and nothing of an output");
                })
                .thenSucceed();
    }

    private static SelectorOutlet resolve(GameTestHelper helper, BlockPos pos) {
        Optional<SelectorOutlet> outlet = SelectorOutlet.resolve(helper.getLevel(), helper.absolutePos(pos));
        if (outlet.isEmpty()) {
            helper.fail("no selector outlet at " + pos, pos);
            throw new IllegalStateException("unreachable");
        }
        return outlet.get();
    }
}
