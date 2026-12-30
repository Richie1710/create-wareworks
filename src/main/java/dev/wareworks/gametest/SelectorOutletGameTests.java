package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.Optional;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.belt.item.BeltConnectorItem;
import com.simibubi.create.content.logistics.funnel.BeltFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;

import dev.wareworks.Wareworks;
import dev.wareworks.content.selector.SelectorOutlet;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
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

    private static SelectorOutlet resolve(GameTestHelper helper, BlockPos pos) {
        Optional<SelectorOutlet> outlet = SelectorOutlet.resolve(helper.getLevel(), helper.absolutePos(pos));
        if (outlet.isEmpty()) {
            helper.fail("no selector outlet at " + pos, pos);
            throw new IllegalStateException("unreachable");
        }
        return outlet.get();
    }
}
