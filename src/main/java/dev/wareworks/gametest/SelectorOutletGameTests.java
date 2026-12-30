package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.RecipeSelectorStatus;
import dev.wareworks.content.selector.SelectorOutlet;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseProductionBlockEntity.OutletRegistration;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.registry.WareworksBlocks;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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

    private static SelectorOutlet resolve(GameTestHelper helper, BlockPos pos) {
        Optional<SelectorOutlet> outlet = SelectorOutlet.resolve(helper.getLevel(), helper.absolutePos(pos));
        if (outlet.isEmpty()) {
            helper.fail("no selector outlet at " + pos, pos);
            throw new IllegalStateException("unreachable");
        }
        return outlet.get();
    }
}
