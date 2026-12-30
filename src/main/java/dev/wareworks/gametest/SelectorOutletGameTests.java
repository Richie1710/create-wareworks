package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.fluids.drain.ItemDrainBlockEntity;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.processing.basin.BasinBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;

import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueBoxTransform;
import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.filtering.FilteringBehaviour;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.fluid.FluidResults;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.RecipeSelectorBlock;
import dev.wareworks.content.selector.RecipeSelectorBlockEntity;
import dev.wareworks.content.selector.RecipeSelectorGoggleSummary;
import dev.wareworks.content.selector.RecipeSelectorStatus;
import dev.wareworks.content.selector.SelectorOutlet;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorRole;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.WarehouseProductionBlockEntity.OutletRegistration;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SelectorWait;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestSequence;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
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
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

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
    private static final String KEPT_COUNT = "KeptCount";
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
     * has none; a garbage entry farther away than any placement allows is dropped at load and never blocks the line.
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
                            "an entry no placement can have made is dropped at load");
                })
                .thenSucceed();
    }

    /**
     * D9 (review fix): the selector range is a rule of the placement only. A station saved with an output selector
     * that lies beyond a range lowered since then keeps it at load, links back to it and writes it at the next switch;
     * a dropped entry would leave the old filter in the funnel with no fault.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletBeyondLoweredRangeIsKeptAtLoad(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        int far = 6;
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    WarehouseProductionBlockEntity station = rig.line.station();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(far, station);
                    int lowered = WareworksConfig.MIN_SELECTOR_LOCAL_RANGE;
                    double distance = station.getBlockPos().getCenter()
                            .distanceTo(outlet.getBlockPos().getCenter());
                    helper.assertTrue(distance > lowered, "the output selector stands beyond the lowered range of "
                            + lowered + ", distance " + distance);
                    CompoundTag tag = station.saveWithFullMetadata(helper.getLevel().registryAccess());
                    // In memory only (ConfigValue#set writes no file) and put back before this step ends, so no
                    // other test ever reads the lowered range.
                    int configured = WareworksConfig.SERVER.selectorLocalRange.get();
                    WareworksConfig.SERVER.selectorLocalRange.set(lowered);
                    try {
                        helper.assertValueEqual(WareworksConfig.selectorLocalRange(), lowered, "the range is lowered");
                        station.loadWithComponents(tag, helper.getLevel().registryAccess());
                    } finally {
                        WareworksConfig.SERVER.selectorLocalRange.set(configured);
                    }
                    helper.assertValueEqual(station.selectorOutlets(), listOf(rig, far),
                            "the load keeps an entry beyond the lowered range");
                    helper.assertTrue(outlet.linksBackAsOutlet(), "and the station still links back");
                    helper.assertValueEqual(rig.pass(STAIRS, true), Optional.empty(), "stairs armed");
                    helper.assertTrue(rig.funnelFilterItem(far) == Items.DEEPSLATE_TILE_STAIRS,
                            "the kept output selector is still written");
                    helper.assertValueEqual(outlet.status(), RecipeSelectorStatus.SET, "the output is set");
                })
                .thenSucceed();
    }

    /**
     * D9, R9 (review fix): a saved {@code KeptCount} below 1 is not an amount. 0 means "any amount" in Create's
     * {@code FilteringBehaviour}, so it loads as "not known yet" and the first write takes the funnel's own amount.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void selectorOutletKeptCountBelowOneIsIgnoredAtLoad(GameTestHelper helper) {
        OutletRig rig = new OutletRig(helper);
        helper.startSequence()
                .thenWaitUntil(rig.line::assertReady)
                .thenExecute(() -> {
                    rig.placeMachineSelector();
                    RecipeSelectorBlockEntity outlet = rig.linkOutlet(0, rig.line.station());
                    CompoundTag tag = outlet.saveWithFullMetadata(helper.getLevel().registryAccess());
                    CompoundTag state = tag.getCompound(RecipeSelectorBlockEntity.STATE_TAG);
                    state.putInt(KEPT_COUNT, 0);
                    helper.assertValueEqual(loadCopy(helper, outlet, tag, RecipeSelectorBlockEntity.class).keptCount(),
                            OptionalInt.empty(), "a kept count of 0 is not known");
                    state.putInt(KEPT_COUNT, -3);
                    helper.assertValueEqual(loadCopy(helper, outlet, tag, RecipeSelectorBlockEntity.class).keptCount(),
                            OptionalInt.empty(), "a negative kept count is not known");
                    state.putInt(KEPT_COUNT, 5);
                    helper.assertValueEqual(loadCopy(helper, outlet, tag, RecipeSelectorBlockEntity.class).keptCount(),
                            OptionalInt.of(5), "a kept count of 5 is kept");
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
                    helper.assertValueEqual(translationKey(outlet[0].createSummary().statusText()),
                            WareworksLang.key(SelectorRole.OUTLET_STATUS_FILTER_ITEM),
                            "the goggles name the funnel or pipe, not a machine");
                    helper.assertValueEqual(translationKey(rig.line.selector().createSummary().statusText()),
                            WareworksLang.key(rig.line.selector().status().langKey()),
                            "the machine selector keeps the machine's wording");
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
                    clicker.refused(rig.funnelPos(0), Direction.EAST, WareworksLang.SELECTOR_REFUSED_OUTLET_TAKEN);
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

    /** The translation key of {@code text}, a line built by {@code WareworksLang#translateDirect}. */
    private static String translationKey(Component text) {
        return text.getContents() instanceof TranslatableContents contents ? contents.getKey() : text.getString();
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

    // --- a real Basin with a real spout route (Task 9: Goal 3, R5, R6, R9) ------------------------------------------

    private static final int SPOUT_TIMEOUT_TICKS = 7200;
    private static final ItemKey ALLOY = SelectorFluidGameTests.ALLOY;
    private static final ItemKey SUGAR = SelectorFluidGameTests.SUGAR;
    private static final ItemKey COCOA = SelectorFluidGameTests.COCOA;
    private static final ItemKey ANDESITE = SelectorFluidGameTests.ANDESITE;
    private static final ItemKey IRON_NUGGET = SelectorFluidGameTests.IRON_NUGGET;

    /**
     * The Basin aisle of {@link SelectorFluidGameTests.BasinRig} (chocolate and andesite alloy on one heated Basin, the
     * machine selector on its west face) with the spout route of the {@code selectorfluid} scenario on the Basin's east
     * side: an Item Drain under the cell east of the Basin, a brass belt funnel on the drain (pulling, facing west) into
     * a chest behind it, and a free-standing Smart Fluid Pipe a few blocks away. The output selectors go on the funnel's
     * and the pipe's tops by real sneak-clicks.
     * <p>
     * What Create 6.0.10 does here (checked in its sources):
     * <ul>
     * <li>The Basin turns its spout towards the last horizontal side whose neighbour cell has no collision shape (or is
     * a funnel not facing that side) and whose cell below has a {@code DirectBeltInputBehaviour} taking items from that
     * side ({@code BasinBlock#canOutputTo}, {@code BasinBlockEntity#updateSpoutput}). The machine selector's plate
     * closes the west side, north and south have nothing below that takes items, so the spout faces east, over the
     * drain; the belt funnel on the drain faces west, not east, so it keeps the side open.</li>
     * <li>With the spout facing east every output goes into the spout buffers, never into the Basin's output
     * inventory or tank ({@code BasinBlockEntity#acceptOutputsInner}): items through the drain's item handler on its
     * west face, fluids into its tank by {@code forceFill}, so the drain's tank takes the chocolate although it
     * forbids insertion ({@code tryClearingSpoutputOverflow}).</li>
     * <li>The drain carries an item that holds no fluid on in the direction it came (east) and, at the end of its
     * way, offers it only to a pulling belt funnel on top of it facing back (west): {@code
     * DirectBeltInputBehaviour#tryExportingToBeltFunnel}, which goes through {@code AbstractFunnelBlock#tryInsert} and
     * so through the funnel's filter. An item the filter refuses stays on the drain, and while the drain holds an item
     * it takes no other one ({@code ItemDrainBlockEntity#tryInsertingFromSide}), so a stale funnel filter keeps the
     * spout buffer full ({@code canContinueProcessing} false). A plain brass funnel east of the drain would not do:
     * a funnel takes belt input only facing up in insert mode ({@code FunnelBlockEntity#supportsDirectBeltInput}).</li>
     * <li>A held item does not block the fluid way into the drain's tank: {@code forceFill} never looks at the item
     * (R6: a stray item stays, the chocolate still flows).</li>
     * <li>A powered belt funnel returns the item unchanged ({@code tryExportingToBeltFunnel}), which the R6 test uses to
     * hold a stray item on the drain across the switch.</li>
     * </ul>
     * The rig carries by hand from the route's ends, as {@code BasinRig} does: the sugar, cocoa and milk out of the
     * station into the Basin, the chocolate out of the drain's tank into the bound intake, the alloy out of the chest
     * into the return input. The pipe is connected to nothing: the pipe tests pin its filter predicate, the real flow is
     * the {@code selectoroutlet} scenario's.
     */
    static final class SpoutRig {
        static final BlockPos BASIN = SelectorFluidGameTests.BASIN;
        /** The spout's target: below the cell east of the Basin, in the floor layer. */
        static final BlockPos SPOUT_DRAIN = BASIN.east().below();
        /** On the drain, pulling, facing west: what leaves the drain eastwards goes into the chest behind it. */
        static final BlockPos SPOUT_FUNNEL = BASIN.east();
        static final BlockPos SPOUT_CHEST = BASIN.east(2);
        static final BlockPos PIPE = BASIN.east(3).north();
        /** Beside the funnel only: a redstone block here powers it. */
        static final BlockPos FUNNEL_POWER = SPOUT_FUNNEL.north();

        final GameTestHelper helper;
        final SelectorFluidGameTests.BasinRig basin;
        RecipeSelectorBlockEntity funnelOutlet;
        RecipeSelectorBlockEntity pipeOutlet;

        SpoutRig(GameTestHelper helper) {
            this.helper = helper;
            basin = new SelectorFluidGameTests.BasinRig(helper, BASIN);
            for (BlockPos free : List.of(SPOUT_FUNNEL, SPOUT_FUNNEL.above(), SPOUT_CHEST, SPOUT_CHEST.above(), PIPE,
                    PIPE.above(), FUNNEL_POWER))
                helper.assertTrue(helper.getBlockState(free).isAir(), "the rig's cell " + free + " is free");
            helper.setBlock(SPOUT_DRAIN, AllBlocks.ITEM_DRAIN.getDefaultState());
            helper.setBlock(SPOUT_CHEST, Blocks.CHEST);
            helper.setBlock(SPOUT_FUNNEL, AllBlocks.BRASS_BELT_FUNNEL.getDefaultState()
                    .setValue(BeltFunnelBlock.HORIZONTAL_FACING, Direction.WEST)
                    .setValue(BeltFunnelBlock.SHAPE, BeltFunnelBlock.Shape.PULLING));
            helper.setBlock(PIPE, AllBlocks.SMART_FLUID_PIPE.getDefaultState());
        }

        /** The Basin rig's start, then the spout faces the drain and the funnel still stands on it. */
        GameTestSequence start() {
            return basin.start().thenWaitUntil(() -> {
                helper.assertValueEqual(helper.getBlockState(BASIN).getValue(BasinBlock.FACING), Direction.EAST,
                        "the Basin's spout faces the drain");
                helper.assertTrue(AllBlocks.BRASS_BELT_FUNNEL.has(helper.getBlockState(SPOUT_FUNNEL)),
                        "a brass belt funnel on the drain");
                helper.assertValueEqual(helper.getBlockState(SPOUT_FUNNEL).getValue(BeltFunnelBlock.SHAPE),
                        BeltFunnelBlock.Shape.PULLING, "pulling");
            });
        }

        /** Links a fresh selector stack to the Basin's station and places output selectors on the funnel and the pipe. */
        void placeOutlets() {
            RecipeSelectorBlockGameTests.Clicker clicker = linkedClicker(2);
            funnelOutlet = placeOutlet(helper, clicker, SPOUT_FUNNEL, Direction.UP);
            pipeOutlet = placeOutlet(helper, clicker, PIPE, Direction.UP);
            helper.assertValueEqual(funnelOutlet.outletKind(), Optional.of(SelectorOutlet.Kind.FUNNEL), "a funnel");
            helper.assertValueEqual(pipeOutlet.outletKind(), Optional.of(SelectorOutlet.Kind.SMART_PIPE), "a pipe");
            helper.assertValueEqual(basin.station().selectorOutlets(), List.of(
                    helper.absolutePos(SPOUT_FUNNEL.above()), helper.absolutePos(PIPE.above())),
                    "the Basin's station lists both");
        }

        RecipeSelectorBlockGameTests.Clicker linkedClicker(int items) {
            RecipeSelectorBlockGameTests.Clicker clicker = new RecipeSelectorBlockGameTests.Clicker(helper, items);
            clicker.click(basin.aisle.rackPos(SelectorFluidGameTests.STATION_A), Direction.UP, true);
            clicker.assertTold(WareworksLang.SELECTOR_LINKED_STATION);
            return clicker;
        }

        ItemKey bucket() {
            return ItemKey.of(basin.chocolateBucket());
        }

        FilteringBehaviour filterAt(BlockPos pos) {
            FilteringBehaviour filter = BlockEntityBehaviour.get(helper.getLevel(), helper.absolutePos(pos),
                    FilteringBehaviour.TYPE);
            if (filter == null)
                helper.fail("no filter", pos);
            return filter;
        }

        /** 250 mB of chocolate ordered for the bound intake; returns the new order. */
        UUID orderChocolate() {
            Set<UUID> before = orderIds();
            helper.assertValueEqual(basin.controller().makeFluid(basin.chocolate(), 250, StockAccess.PLAYER), 250L,
                    "250 mB of chocolate ordered");
            UUID id = newOrder(before);
            helper.assertTrue(basin.order(id).selectorBound(), "bound to the line");
            return id;
        }

        /** One andesite alloy ordered into the output; returns the new order. */
        UUID orderAlloy() {
            Set<UUID> before = orderIds();
            RequestResult alloy = basin.controller().request(basin.abs(SelectorFluidGameTests.BASIN_OUTPUT), ALLOY, 1);
            helper.assertTrue(alloy.isAccepted(), "the alloy order is accepted: " + alloy);
            helper.assertValueEqual(alloy.producing(), 1, "and made");
            return newOrder(before);
        }

        private Set<UUID> orderIds() {
            Set<UUID> ids = new HashSet<>();
            for (ProductionOrder<ItemKey, RackPosition> order : basin.controller().productionOrders())
                ids.add(order.id());
            return ids;
        }

        private UUID newOrder(Set<UUID> before) {
            List<UUID> found = new ArrayList<>();
            for (ProductionOrder<ItemKey, RackPosition> order : basin.controller().productionOrders()) {
                if (!before.contains(order.id()))
                    found.add(order.id());
            }
            if (found.size() != 1) {
                helper.fail("expected exactly one new production order, found " + found);
                throw new IllegalStateException("unreachable");
            }
            return found.getFirst();
        }

        void assertComplete(UUID id) {
            helper.assertValueEqual(basin.order(id).state(), ProductionOrderState.COMPLETE, "order " + id + " complete");
        }

        /** The Basin is on chocolate and the crane brought one run: sugar, cocoa and 250 mB of milk. */
        void assertChocolateRunAtStation() {
            helper.assertValueEqual(basin.basinFilter(), basin.chocolateBucket(), "the Basin is set to chocolate");
            helper.assertValueEqual(basin.stationCount(SUGAR), 1, "the sugar is at the station");
            helper.assertValueEqual(basin.stationCount(COCOA), 1, "the cocoa is at the station");
            helper.assertValueEqual(basin.stationTank().drain(1000, IFluidHandler.FluidAction.SIMULATE).getAmount(),
                    250, "250 mB of milk poured into the station");
        }

        /** The Basin is on alloy and the crane brought one run: andesite and an iron nugget. */
        void assertAlloyRunAtStation() {
            helper.assertValueEqual(basin.basinFilter(), ALLOY.getItem(), "the Basin is set to alloy");
            helper.assertValueEqual(basin.stationCount(ANDESITE), 1, "the andesite is at the station");
            helper.assertValueEqual(basin.stationCount(IRON_NUGGET), 1, "the nugget is at the station");
        }

        /** The player's machine: the chocolate run out of the station into the Basin. */
        void feedChocolate() {
            basin.carryIntoBasin(SUGAR, COCOA);
            FluidStack milk = basin.stationTank().drain(250, IFluidHandler.FluidAction.EXECUTE);
            helper.assertValueEqual(milk.getAmount(), 250, "the milk out of the station");
            helper.assertValueEqual(basin.basin().getTanks().getFirst().getCapability().fill(milk,
                    IFluidHandler.FluidAction.EXECUTE), 250, "into the Basin");
            basin.basin().notifyChangeOfContents();
        }

        void feedAlloy() {
            basin.carryIntoBasin(ANDESITE, IRON_NUGGET);
        }

        ItemDrainBlockEntity drain() {
            if (helper.getBlockEntity(SPOUT_DRAIN) instanceof ItemDrainBlockEntity drain)
                return drain;
            helper.fail("no Item Drain", SPOUT_DRAIN);
            throw new IllegalStateException("unreachable");
        }

        /** The drain's tank through its west face, where the Basin's spout fills it. */
        IFluidHandler drainTank() {
            IFluidHandler tank = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                    helper.absolutePos(SPOUT_DRAIN), Direction.WEST);
            if (tank == null) {
                helper.fail("the drain has no tank on its west face", SPOUT_DRAIN);
                throw new IllegalStateException("unreachable");
            }
            return tank;
        }

        int drainMb(FluidKey fluid) {
            FluidStack held = drainTank().getFluidInTank(0);
            return fluid.matches(held) ? held.getAmount() : 0;
        }

        boolean drainEmpty() {
            return drain().getHeldItemStack().isEmpty() && drainTank().getFluidInTank(0).isEmpty();
        }

        /** The player's pump: the 250 mB of chocolate out of the drain's tank into the bound intake. */
        void carryChocolateToIntake() {
            FluidStack made = drainTank().drain(250, IFluidHandler.FluidAction.EXECUTE);
            helper.assertValueEqual(made.getAmount(), 250, "the chocolate out of the drain");
            helper.assertTrue(basin.chocolate().matches(made), "and it is chocolate");
            basin.fillIntake(250);
        }

        int chestCount(ItemKey key) {
            IItemHandler chest = basin.aisle.handlerAt(SPOUT_CHEST);
            int total = 0;
            for (int slot = 0; slot < chest.getSlots(); slot++) {
                if (key.matches(chest.getStackInSlot(slot)))
                    total += chest.getStackInSlot(slot).getCount();
            }
            return total;
        }

        /** The player's hopper: the alloy out of the chest into the station's return input. */
        void carryAlloyToReturn() {
            int taken = basin.extractAll(basin.aisle.handlerAt(SPOUT_CHEST), ALLOY);
            helper.assertValueEqual(taken, 1, "one alloy out of the chest");
            basin.aisle.insertAll(basin.aisle.handlerAt(basin.aisle.rackPos(SelectorFluidGameTests.RETURN_A)),
                    ALLOY.toStack(taken));
        }

        /**
         * One arm pass of the Basin station, called directly (as {@code SelectorStations#run} does it): the arm step,
         * then the switch and the armed state. For the bucket the line names the chocolate.
         */
        Optional<SelectorWait> pass(ItemKey target, boolean switching) {
            WarehouseProductionBlockEntity station = basin.station();
            Optional<SelectorWait> fault = station.armLocalSelector(target, switching);
            if (fault.isEmpty()) {
                if (switching) {
                    Optional<String> fluid = target.equals(bucket()) ? Optional.of(SelectorFluidGameTests.CHOCOLATE_ID)
                            : Optional.empty();
                    station.selectorSwitched(target, fluid, helper.getLevel().getGameTime());
                }
                station.setSelectorArmed(true, Optional.empty(), switching);
            } else {
                station.setSelectorArmed(false, fault, switching);
            }
            return fault;
        }

        /**
         * Everything in the rig against what came in: four each of sugar, cocoa, andesite and nuggets in stock and
         * 1000 mB of milk, plus {@code stray} alloy the test put on the drain itself. Nothing may be left anywhere
         * between the station and the warehouse but the stray on the drain.
         */
        void assertCensus(int chocolateRuns, int alloyRuns, int stray) {
            WarehouseControllerBlockEntity controller = basin.controller();
            helper.assertValueEqual(controller.countOf(SUGAR), 4L - chocolateRuns, "sugar in stock");
            helper.assertValueEqual(controller.countOf(COCOA), 4L - chocolateRuns, "cocoa in stock");
            helper.assertValueEqual(controller.countOf(ANDESITE), 4L - alloyRuns, "andesite in stock");
            helper.assertValueEqual(controller.countOf(IRON_NUGGET), 4L - alloyRuns, "nuggets in stock");
            for (ItemKey key : List.of(SUGAR, COCOA, ANDESITE, IRON_NUGGET, ALLOY)) {
                helper.assertValueEqual(basin.stationCount(key), 0, key + " left at the station");
                helper.assertValueEqual(basin.basinItems(key), 0, key + " left in the Basin");
                helper.assertValueEqual(chestCount(key), 0, key + " left in the chest");
            }
            helper.assertTrue(basin.basin().isEmpty() && basin.basin().canContinueProcessing(),
                    "the Basin and its spout are empty");
            helper.assertValueEqual(basin.aisle.stationCount(SelectorFluidGameTests.BASIN_OUTPUT, ALLOY),
                    (long) alloyRuns, "the alloy at the output");
            ItemStack held = drain().getHeldItemStack();
            helper.assertTrue(stray == 0 ? held.isEmpty() : ALLOY.matches(held) && held.getCount() == stray,
                    "on the drain only the " + stray + " stray alloy, got " + held);
            helper.assertTrue(drainTank().getFluidInTank(0).isEmpty(), "the drain's tank is empty");
            helper.assertTrue(basin.aisle.fluidIntakeAt(SelectorFluidGameTests.INTAKE).buffer().isEmpty(),
                    "the intake is empty");
            helper.assertValueEqual(basin.bay(SelectorFluidGameTests.MILK_BAY).millibuckets(),
                    1000 - 250 * chocolateRuns, "milk in its bay");
            helper.assertValueEqual(basin.bay(SelectorFluidGameTests.MADE_BAY).millibuckets(), 250 * chocolateRuns,
                    "chocolate in its bay");
        }
    }

    /**
     * The filter rule of the real-spout tests, checked on every tick (and by the test right after it changes a block):
     * the Basin's filter runs through {@code sequence} (after AIR) and nothing else; every change after the first
     * happens only in a tick whose tick before saw the Basin idle ({@link SelectorMachine#idle()}) and both its
     * tanks empty (and, if asked, the drain empty), with every order of the line before complete and the spout buffers
     * empty in the switch tick (the controller may complete the last order and switch in one pass). An output's filter changes only in the tick the Basin's changes, to the same
     * item, or as a change the test declared; at the end of every armed tick each output reads the Basin's filter.
     */
    static final class OutletSwitchWatch {
        final SpoutRig rig;
        final List<Item> sequence;
        final boolean requireEmptyDrain;
        final List<BlockPos> outlets = new ArrayList<>();
        final List<Item> outletFilters = new ArrayList<>();
        final List<Integer> outletSwitches = new ArrayList<>();
        final Map<UUID, Item> orders = new HashMap<>();
        final Set<UUID> complete = new HashSet<>();
        Item filter = Items.AIR;
        boolean idle;
        boolean tanksEmpty;
        boolean drainEmpty;
        int switches;
        int allowed;
        /** Whether the drain held an item in the tick of the last switch. */
        boolean drainHeldAtSwitch;

        OutletSwitchWatch(SpoutRig rig, List<Item> sequence, boolean requireEmptyDrain, BlockPos... outletBlocks) {
            this.rig = rig;
            this.sequence = List.copyOf(sequence);
            this.requireEmptyDrain = requireEmptyDrain;
            for (BlockPos pos : outletBlocks) {
                outlets.add(pos);
                outletFilters.add(rig.filterAt(pos).getFilter().getItem());
                outletSwitches.add(0);
            }
            filter = rig.basin.basinFilter();
            observe();
            rig.helper.onEachTick(this::observe);
        }

        /** {@code id} is an order of the line keyed by {@code line}. */
        void order(UUID id, Item line) {
            orders.put(id, line);
        }

        /** The next {@code n} output filter changes outside a switch are the test's own. */
        void allow(int n) {
            allowed += n;
        }

        int outletSwitches(BlockPos pos) {
            return outletSwitches.get(outlets.indexOf(pos));
        }

        void observe() {
            GameTestHelper helper = rig.helper;
            SelectorMachine machine = rig.basin.machine();
            BasinBlockEntity basin = rig.basin.basin();
            Item now = machine.currentFilter().getItem();
            // The controller may complete the line's last order and switch in the same pass, so completion is read in
            // the switch tick itself; it never goes back.
            for (Map.Entry<UUID, Item> entry : orders.entrySet()) {
                if (rig.basin.controller().productionOrder(entry.getKey())
                        .map(order -> order.state() == ProductionOrderState.COMPLETE).orElse(false))
                    complete.add(entry.getKey());
            }
            boolean lineComplete = true;
            for (Map.Entry<UUID, Item> entry : orders.entrySet()) {
                if (entry.getValue() == filter && !complete.contains(entry.getKey()))
                    lineComplete = false;
            }
            boolean switched = now != filter;
            if (switched) {
                if (switches >= sequence.size() || now != sequence.get(switches))
                    helper.fail("the Basin's filter went from " + filter + " to " + now + ", expected "
                            + (switches < sequence.size() ? sequence.get(switches) : "no more switches"));
                if (filter != Items.AIR && (!idle || !tanksEmpty || !lineComplete || requireEmptyDrain && !drainEmpty))
                    helper.fail("the filter left " + filter + " after a tick with idle=" + idle + ", tanks empty="
                            + tanksEmpty + ", line complete=" + lineComplete + ", drain empty=" + drainEmpty);
                if (!basin.canContinueProcessing())
                    helper.fail("the filter switched to " + now + " with the spout buffers full");
                drainHeldAtSwitch = !rig.drain().getHeldItemStack().isEmpty();
                switches++;
            }
            for (int i = 0; i < outlets.size(); i++) {
                Item outlet = rig.filterAt(outlets.get(i)).getFilter().getItem();
                if (outlet != outletFilters.get(i)) {
                    if (switched && outlet == now) {
                        outletSwitches.set(i, outletSwitches.get(i) + 1);
                    } else if (allowed > 0) {
                        allowed--;
                    } else {
                        helper.fail("output " + outlets.get(i) + " went from " + outletFilters.get(i) + " to "
                                + outlet + " outside a switch (Basin " + filter + " -> " + now + ")");
                    }
                    outletFilters.set(i, outlet);
                }
                if (rig.basin.station().selectorArmed() && now != Items.AIR && outlet != now)
                    helper.fail("output " + outlets.get(i) + " reads " + outlet + " while the armed Basin reads " + now);
            }
            filter = now;
            idle = machine.idle();
            tanksEmpty = basin.getTanks().getFirst().isEmpty() && basin.getTanks().getSecond().isEmpty();
            drainEmpty = rig.drainEmpty();
        }
    }

    /**
     * Goal 2 and 3 on a real Basin with a real spout route: chocolate, then alloy, then chocolate again. The funnel
     * and the pipe on the spout route follow the Basin's filter in the very tick it changes, and it changes only after
     * an idle, empty Basin with the line before complete; the alloy leaves the Basin by its spout, over the drain and
     * through the funnel into the chest (never carried out of the Basin), and the census is exact at the end.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletFunnelAndPipeFollowRealBasinSwitches(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        UUID[] ids = new UUID[3];
        OutletSwitchWatch[] watch = new OutletSwitchWatch[1];
        rig.start()
                .thenExecute(() -> {
                    rig.placeOutlets();
                    helper.assertTrue(rig.filterAt(SpoutRig.SPOUT_FUNNEL).getFilter().isEmpty(),
                            "no line yet: the funnel is left alone");
                    Item bucket = rig.basin.chocolateBucket();
                    watch[0] = new OutletSwitchWatch(rig, List.of(bucket, ALLOY.getItem(), bucket), true,
                            SpoutRig.SPOUT_FUNNEL, SpoutRig.PIPE);
                    ids[0] = rig.orderChocolate();
                    ids[1] = rig.orderAlloy();
                    watch[0].order(ids[0], bucket);
                    watch[0].order(ids[1], ALLOY.getItem());
                })
                .thenWaitUntil(rig::assertChocolateRunAtStation)
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.basin.stationCount(ANDESITE), 0, "no alloy ingredient yet");
                    rig.feedChocolate();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.drainMb(rig.basin.chocolate()), 250,
                        "the Basin's spout poured 250 mB of chocolate into the drain"))
                .thenExecute(() -> {
                    helper.assertValueEqual(rig.basin.basinOutputMb(rig.basin.chocolate()), 0,
                            "none stayed in the Basin");
                    rig.carryChocolateToIntake();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> rig.assertComplete(ids[0]))
                .thenWaitUntil(rig::assertAlloyRunAtStation)
                .thenExecute(() -> {
                    rig.feedAlloy();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.chestCount(ALLOY), 1,
                        "the alloy left by the spout, over the drain and through the funnel"))
                .thenExecute(() -> {
                    helper.assertTrue(rig.drain().getHeldItemStack().isEmpty(), "the drain passed it on");
                    rig.carryAlloyToReturn();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> {
                    rig.assertComplete(ids[1]);
                    helper.assertValueEqual(rig.basin.aisle.stationCount(SelectorFluidGameTests.BASIN_OUTPUT, ALLOY),
                            1L, "the alloy reached the output");
                })
                .thenExecute(() -> {
                    ids[2] = rig.orderChocolate();
                    watch[0].order(ids[2], rig.basin.chocolateBucket());
                })
                .thenWaitUntil(rig::assertChocolateRunAtStation)
                .thenExecute(() -> {
                    rig.feedChocolate();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.drainMb(rig.basin.chocolate()), 250,
                        "the second 250 mB in the drain"))
                .thenExecute(() -> {
                    rig.carryChocolateToIntake();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> {
                    rig.assertComplete(ids[2]);
                    helper.assertValueEqual(rig.basin.bay(SelectorFluidGameTests.MADE_BAY).millibuckets(), 500,
                            "both runs of chocolate are stored");
                })
                .thenExecute(() -> {
                    OutletSwitchWatch done = watch[0];
                    helper.assertValueEqual(done.switches, 3, "the Basin: chocolate, alloy, chocolate");
                    helper.assertValueEqual(done.outletSwitches(SpoutRig.SPOUT_FUNNEL), 3, "the funnel with it");
                    helper.assertValueEqual(done.outletSwitches(SpoutRig.PIPE), 3, "and the pipe");
                    helper.assertValueEqual(rig.funnelOutlet.setBackCount(), 0, "nothing set back at the funnel");
                    helper.assertValueEqual(rig.pipeOutlet.setBackCount(), 0, "nor at the pipe");
                    helper.assertValueEqual(rig.funnelOutlet.status(), RecipeSelectorStatus.SET, "the funnel is set");
                    helper.assertValueEqual(rig.pipeOutlet.status(), RecipeSelectorStatus.SET, "the pipe is set");
                    for (UUID id : ids)
                        helper.assertTrue(rig.basin.order(id).produced() > 0, "order " + id + " credited");
                    helper.assertTrue(rig.basin.station().selectorHold().isEmpty(), "the station never holds");
                    rig.assertCensus(2, 1, 0);
                })
                .thenSucceed();
    }

    /**
     * D3: a Smart Fluid Pipe on an item line reads the item, which no fluid is: it lets neither the milk nor the
     * chocolate through; on the chocolate line it lets the chocolate through and still not the milk. The filter
     * predicate only (see {@link SpoutRig}).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletPipeOnItemLinePassesNoMilk(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        rig.start()
                .thenExecute(() -> {
                    rig.placeOutlets();
                    helper.assertValueEqual(rig.pass(ALLOY, true), Optional.empty(), "the alloy line armed");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FluidStack milk = new FluidStack(rig.basin.milk(), 250);
                    FluidStack chocolate = new FluidStack(
                            PatternFluids.resolve(SelectorFluidGameTests.CHOCOLATE_ID).orElseThrow(), 250);
                    FilteringBehaviour pipe = rig.filterAt(SpoutRig.PIPE);
                    helper.assertTrue(pipe.getFilter().getItem() == ALLOY.getItem(), "the pipe reads the alloy");
                    helper.assertFalse(pipe.test(milk), "no milk passes the alloy line's pipe");
                    helper.assertFalse(pipe.test(chocolate), "nor chocolate");
                    helper.assertValueEqual(rig.pass(rig.bucket(), true), Optional.empty(), "the chocolate line");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FluidStack milk = new FluidStack(rig.basin.milk(), 250);
                    FluidStack chocolate = new FluidStack(
                            PatternFluids.resolve(SelectorFluidGameTests.CHOCOLATE_ID).orElseThrow(), 250);
                    FilteringBehaviour pipe = rig.filterAt(SpoutRig.PIPE);
                    helper.assertTrue(pipe.getFilter().getItem() == rig.basin.chocolateBucket(),
                            "the pipe reads the chocolate bucket");
                    helper.assertTrue(pipe.test(chocolate), "chocolate passes");
                    helper.assertFalse(pipe.test(milk), "milk does not");
                    helper.assertValueEqual(rig.pipeOutlet.status(), RecipeSelectorStatus.SET, "the pipe is set");
                })
                .thenSucceed();
    }

    /**
     * Review focus 4: the funnel behind the spout's drain was left on cobblestone by a hand before the output selector
     * came (no line then, so it is left alone). The first arm pass of the alloy line writes the alloy into it together
     * with the Basin, before the Mixer runs, so the drain passes the alloy on and the spout clears; the alloy order
     * completes and the line switches back to chocolate in time, with empty spout buffers at every switch.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletSpoutFunnelNeverDeadlocks(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        UUID[] ids = new UUID[2];
        OutletSwitchWatch[] watch = new OutletSwitchWatch[1];
        rig.start()
                .thenExecute(() -> {
                    rig.filterAt(SpoutRig.SPOUT_FUNNEL).setFilter(new ItemStack(Items.COBBLESTONE));
                    rig.placeOutlets();
                    helper.assertTrue(rig.filterAt(SpoutRig.SPOUT_FUNNEL).getFilter().getItem() == Items.COBBLESTONE,
                            "the stale filter stays while there is no line");
                    watch[0] = new OutletSwitchWatch(rig, List.of(ALLOY.getItem(), rig.basin.chocolateBucket()), true,
                            SpoutRig.SPOUT_FUNNEL, SpoutRig.PIPE);
                    ids[0] = rig.orderAlloy();
                    watch[0].order(ids[0], ALLOY.getItem());
                })
                .thenWaitUntil(rig::assertAlloyRunAtStation)
                .thenExecute(() -> {
                    helper.assertTrue(rig.filterAt(SpoutRig.SPOUT_FUNNEL).getFilter().getItem() == ALLOY.getItem(),
                            "the funnel was written with the Basin, before the Mixer runs");
                    rig.feedAlloy();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.chestCount(ALLOY), 1,
                        "the drain passed the alloy on"))
                .thenExecute(() -> {
                    helper.assertTrue(rig.basin.basin().canContinueProcessing(), "the spout is clear");
                    rig.carryAlloyToReturn();
                })
                .thenWaitUntil(() -> rig.assertComplete(ids[0]))
                .thenExecute(() -> {
                    ids[1] = rig.orderChocolate();
                    watch[0].order(ids[1], rig.basin.chocolateBucket());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basin.basinFilter(), rig.basin.chocolateBucket(),
                        "the line switched back to chocolate"))
                .thenExecute(() -> {
                    helper.assertValueEqual(watch[0].switches, 2, "alloy, then chocolate");
                    helper.assertValueEqual(watch[0].outletSwitches(SpoutRig.SPOUT_FUNNEL), 2, "the funnel with it");
                    helper.assertValueEqual(rig.funnelOutlet.setBackCount(), 0, "nothing set back");
                })
                .thenSucceed();
    }

    /**
     * R6: an old-line item already downstream at a switch stays where it is. After the alloy order, one stray alloy
     * lies on the drain (held there by a powered funnel); the switch to chocolate still happens, since the switch rule
     * reads the machine, not the spout target; unpowered, the funnel now reads the chocolate bucket and refuses the
     * stray, which stays on the drain while the chocolate still flows into the drain's tank. Nothing is lost.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletStrayOldLineItemStays(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        UUID[] ids = new UUID[2];
        OutletSwitchWatch[] watch = new OutletSwitchWatch[1];
        rig.start()
                .thenExecute(() -> {
                    rig.placeOutlets();
                    watch[0] = new OutletSwitchWatch(rig, List.of(ALLOY.getItem(), rig.basin.chocolateBucket()), false,
                            SpoutRig.SPOUT_FUNNEL, SpoutRig.PIPE);
                    ids[0] = rig.orderAlloy();
                    watch[0].order(ids[0], ALLOY.getItem());
                })
                .thenWaitUntil(rig::assertAlloyRunAtStation)
                .thenExecute(() -> {
                    rig.feedAlloy();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.chestCount(ALLOY), 1, "the alloy in the chest"))
                .thenExecute(rig::carryAlloyToReturn)
                .thenWaitUntil(() -> rig.assertComplete(ids[0]))
                .thenExecute(() -> {
                    helper.setBlock(SpoutRig.FUNNEL_POWER, Blocks.REDSTONE_BLOCK);
                })
                // The funnel reads its power in a block tick one tick later (AbstractFunnelBlock#neighborChanged).
                .thenWaitUntil(() -> helper.assertTrue(helper.getBlockState(SpoutRig.SPOUT_FUNNEL)
                        .getValue(BeltFunnelBlock.POWERED), "the funnel is powered"))
                .thenExecute(() -> {
                    IItemHandler drainSide = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK,
                            helper.absolutePos(SpoutRig.SPOUT_DRAIN), Direction.WEST);
                    helper.assertTrue(drainSide != null, "the drain takes items on its west face");
                    rig.basin.aisle.insertAll(drainSide, ALLOY.toStack(1));
                    ids[1] = rig.orderChocolate();
                    watch[0].order(ids[1], rig.basin.chocolateBucket());
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basin.basinFilter(), rig.basin.chocolateBucket(),
                        "the line switched to chocolate"))
                .thenExecute(() -> {
                    helper.assertTrue(watch[0].drainHeldAtSwitch, "the stray lay on the drain at the switch");
                    helper.setBlock(SpoutRig.FUNNEL_POWER, Blocks.AIR);
                })
                .thenWaitUntil(() -> helper.assertFalse(helper.getBlockState(SpoutRig.SPOUT_FUNNEL)
                        .getValue(BeltFunnelBlock.POWERED), "the funnel is no longer powered"))
                .thenWaitUntil(rig::assertChocolateRunAtStation)
                .thenExecute(() -> {
                    helper.assertTrue(ALLOY.matches(rig.drain().getHeldItemStack()),
                            "the chocolate funnel refused the stray");
                    rig.feedChocolate();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.drainMb(rig.basin.chocolate()), 250,
                        "the chocolate flows into the drain's tank beside the stray"))
                .thenExecute(() -> {
                    rig.carryChocolateToIntake();
                    watch[0].observe();
                })
                .thenWaitUntil(() -> rig.assertComplete(ids[1]))
                .thenExecuteAfter(20, () -> {
                    helper.assertTrue(ALLOY.matches(rig.drain().getHeldItemStack()), "the stray is still on the drain");
                    helper.assertValueEqual(rig.chestCount(ALLOY), 0, "the funnel never took it");
                    helper.assertValueEqual(watch[0].switches, 2, "alloy, then chocolate");
                    rig.assertCensus(1, 1, 1);
                })
                .thenSucceed();
    }

    /**
     * R5: a Basin set later beside a placed output selector's plate would turn that Basin's spout down: the next switch
     * waits with OUTLET_BLOCKS_SPOUT and writes nothing, the machine included; with that Basin gone the switch runs and
     * writes the machine and both outputs in one tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletPlateBesideABasinIsAnArmFault(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        BlockPos otherBasin = SpoutRig.SPOUT_FUNNEL.above().east();
        OutletSwitchWatch[] watch = new OutletSwitchWatch[1];
        rig.start()
                .thenExecute(() -> {
                    rig.placeOutlets();
                    helper.setBlock(otherBasin, AllBlocks.BASIN.getDefaultState());
                    helper.assertTrue(SelectorOutlet.besideABasin(helper.getLevel(),
                            helper.absolutePos(SpoutRig.SPOUT_FUNNEL.above())), "the plate stands beside a Basin now");
                    watch[0] = new OutletSwitchWatch(rig, List.of(rig.basin.chocolateBucket()), true,
                            SpoutRig.SPOUT_FUNNEL, SpoutRig.PIPE);
                    watch[0].order(rig.orderChocolate(), rig.basin.chocolateBucket());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basin.station().selectorArmFault(),
                        Optional.of(SelectorWait.OUTLET_BLOCKS_SPOUT), "the station waits for the output"))
                .thenIdle(20)
                .thenExecute(() -> {
                    helper.assertTrue(rig.basin.basinFilter() == Items.AIR, "the Basin is not written");
                    helper.assertTrue(rig.filterAt(SpoutRig.SPOUT_FUNNEL).getFilter().isEmpty(), "nor the funnel");
                    helper.assertTrue(rig.filterAt(SpoutRig.PIPE).getFilter().isEmpty(), "nor the pipe");
                    helper.assertValueEqual(rig.basin.station().selection(), Optional.empty(), "no line");
                    helper.setBlock(otherBasin, Blocks.AIR);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(rig.basin.basinFilter(), rig.basin.chocolateBucket(),
                        "the switch runs once the Basin is gone"))
                .thenExecute(() -> {
                    helper.assertValueEqual(watch[0].outletSwitches(SpoutRig.SPOUT_FUNNEL), 1, "the funnel with it");
                    helper.assertValueEqual(watch[0].outletSwitches(SpoutRig.PIPE), 1, "and the pipe");
                    helper.assertValueEqual(rig.basin.station().selectorArmFault(), Optional.empty(), "no fault");
                })
                .thenSucceed();
    }

    /**
     * Review focus 5, R9: an extracting brass funnel on the spout's chest at "exactly 16" keeps the player's amount
     * across the chocolate line, whose bucket stacks to 1: 1 on chocolate, 16 again on alloy; a hand change of the
     * amount to 8 on the alloy line is the new amount, also across a save and load of the selector. The switches are
     * arm passes called directly on the real, empty Basin. The belt funnel on the drain is not used here: a pulling belt
     * funnel off a belt shows no amount ({@code FunnelBlockEntity#supportsAmountOnFilter}).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = SPOUT_TIMEOUT_TICKS)
    public static void selectorOutletKeepsFunnelAmountAcrossAFluidLine(GameTestHelper helper) {
        SpoutRig rig = new SpoutRig(helper);
        BlockPos extractor = SpoutRig.SPOUT_CHEST.above();
        RecipeSelectorBlockEntity[] outlet = new RecipeSelectorBlockEntity[1];
        RecipeSelectorBlockGameTests.Clicker[] clicker = new RecipeSelectorBlockGameTests.Clicker[1];
        rig.start()
                .thenExecute(() -> {
                    helper.setBlock(extractor, AllBlocks.BRASS_FUNNEL.getDefaultState()
                            .setValue(FunnelBlock.FACING, Direction.UP).setValue(FunnelBlock.EXTRACTING, true));
                    clicker[0] = rig.linkedClicker(1);
                    outlet[0] = placeOutlet(helper, clicker[0], extractor, Direction.UP);
                    helper.assertValueEqual(rig.pass(ALLOY, true), Optional.empty(), "the alloy line armed");
                    FilteringBehaviour filter = rig.filterAt(extractor);
                    helper.assertTrue(filter.getFilter().getItem() == ALLOY.getItem(), "the funnel on alloy");
                    filter.setValueSettings(clicker[0].player, new ValueSettingsBehaviour.ValueSettings(1, 16), false);
                    helper.assertTrue(!filter.upTo && filter.count == 16, "exactly 16, set like a player");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FilteringBehaviour filter = rig.filterAt(extractor);
                    helper.assertValueEqual(rig.pass(rig.bucket(), true), Optional.empty(), "the chocolate line");
                    helper.assertTrue(filter.getFilter().getItem() == rig.basin.chocolateBucket(), "on the bucket");
                    helper.assertValueEqual(filter.count, 1, "a bucket stacks to 1");
                    helper.assertValueEqual(outlet[0].keptCount(), OptionalInt.of(16), "16 kept");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FilteringBehaviour filter = rig.filterAt(extractor);
                    helper.assertValueEqual(rig.pass(ALLOY, true), Optional.empty(), "back to alloy");
                    helper.assertValueEqual(filter.count, 16, "exactly 16 again");
                    filter.setValueSettings(clicker[0].player, new ValueSettingsBehaviour.ValueSettings(1, 8), false);
                    helper.assertValueEqual(filter.count, 8, "the hand sets 8");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FilteringBehaviour filter = rig.filterAt(extractor);
                    helper.assertValueEqual(rig.pass(rig.bucket(), true), Optional.empty(), "chocolate again");
                    helper.assertValueEqual(filter.count, 1, "1 on the bucket");
                    helper.assertValueEqual(outlet[0].keptCount(), OptionalInt.of(8), "the player's 8 taken over");
                    CompoundTag tag = outlet[0].saveWithFullMetadata(helper.getLevel().registryAccess());
                    RecipeSelectorBlockEntity loaded = loadCopy(helper, outlet[0], tag,
                            RecipeSelectorBlockEntity.class);
                    helper.assertValueEqual(loaded.keptCount(), OptionalInt.of(8), "8 kept across a save and load");
                })
                .thenIdle(1)
                .thenExecute(() -> {
                    FilteringBehaviour filter = rig.filterAt(extractor);
                    helper.assertValueEqual(rig.pass(ALLOY, true), Optional.empty(), "alloy again");
                    helper.assertValueEqual(filter.count, 8, "exactly 8 on alloy");
                    helper.assertFalse(filter.upTo, "still exactly");
                    helper.assertValueEqual(outlet[0].setBackCount(), 0, "nothing was set back");
                })
                .thenSucceed();
    }
}
