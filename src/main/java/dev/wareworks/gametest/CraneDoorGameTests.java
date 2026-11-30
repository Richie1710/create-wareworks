package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;
import static dev.wareworks.gametest.WareworksGameTests.FLOOR_Y;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import com.simibubi.create.AllItems;
import com.simibubi.create.api.contraption.BlockMovementChecks;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.CraneDoorSillBlock;
import dev.wareworks.content.crane.RailNetworkScan;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.warehouse.RailGraph;
import dev.wareworks.core.warehouse.RailNetwork;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the crane door (issue #64, design §5.1, §5.2, §5.5): the sill is found as a rail, the wrench never
 * closes it, every layer is a closed full block for the game, no water gets in, the sill only fits a straight run and
 * swaps a rail in one step, a door part needs a sill or a part below, parts never fall, nothing moves the door, and a
 * crane drives through a door like through any rail.
 * <p>
 * Clicks go through {@link ItemStack#useOn} with a {@link ClickingPlayer}, which keeps what the player is told. Every
 * {@link ClickingPlayer} looks north, so a placed axis of {@code X} is never the player's look axis.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneDoorGameTests {
    private static final Direction.Axis LOOK_AXIS = Direction.Axis.Z;
    private static final int MAST_HEIGHT = 4;
    private static final int MANY_JUNCTIONS = 64;
    private static final int MAX_RAILS = 64;
    private static final int MAX_BRANCH_LENGTH = 128;
    private static final int SETTLE_TICKS = 20;
    private static final int PISTON_TICKS = 10;

    /** {@link #cranedrivesthroughadoor}: six rails, the door at position 3, the target rack at position 6. */
    private static final int AISLE_Z = 3;
    private static final int AISLE_RAILS = 6;
    private static final int DOOR_POSITION = 3;
    private static final RackPosition INPUT = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition TARGET = new RackPosition(6, 0, Side.LEFT);
    private static final int TEST_RPM = 128;
    private static final int JOB_TIMEOUT_TICKS = 1200;
    private static final int STORED_IRON = 64;
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);

    private CraneDoorGameTests() {
    }

    // --- the sill is a rail, and the wrench never closes it -------------------------------------------------------

    /** A sill between two rails is one of the dock's rails: three rails, one branch, and it is an open rail. */
    @GameTest(template = EMPTY_7X5X7)
    public static void sillisfoundasrail(GameTestHelper helper) {
        BlockPos dock = new BlockPos(1, BASE_Y, 1);
        helper.setBlock(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.EAST));
        helper.setBlock(dock.east(1), WarehouseRailBlock.along(Direction.Axis.X));
        helper.setBlock(dock.east(2), sill(Direction.Axis.X));
        helper.setBlock(dock.east(3), WarehouseRailBlock.along(Direction.Axis.X));

        RailNetwork network = scan(helper, dock);
        helper.assertValueEqual(network.rails(), 3, "rails of the network");
        helper.assertValueEqual(network.branchCount(), 1, "branches of the network");
        helper.assertValueEqual(network.firstBranchLength(), 3, "the sill is part of the aisle");
        helper.assertTrue(WarehouseRailBlock.isOpenRail(helper.getBlockState(dock.east(2))),
                "the sill is an open rail");
        helper.succeed();
    }

    /**
     * The wrench answers PASS on a sill and leaves it open (a closed sill would cut the warehouse in two); a
     * sneak-wrench removes the sill and a part like every Create block and gives them to a survival player.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void wrenchneverclosesthesill(GameTestHelper helper) {
        BlockPos sillPos = new BlockPos(3, BASE_Y, 3);
        BlockPos partPos = sillPos.above();
        helper.setBlock(sillPos, sill(Direction.Axis.X));
        helper.setBlock(partPos, part(Direction.Axis.X));
        ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(3, BASE_Y, 5));
        player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());

        BlockState before = helper.getBlockState(sillPos);
        CraneDoorSillBlock sillBlock = (CraneDoorSillBlock) before.getBlock();
        InteractionResult result = sillBlock.onWrenched(before, context(helper, player, sillPos, Direction.UP));
        helper.assertValueEqual(result, InteractionResult.PASS, "the wrench answers on a sill");
        helper.assertValueEqual(helper.getBlockState(sillPos), before, "the sill is unchanged");
        helper.assertFalse(helper.getBlockState(sillPos).getValue(WarehouseRailBlock.CLOSED), "the sill stays open");

        BlockState partState = helper.getBlockState(partPos);
        ((CraneDoorBlock) partState.getBlock()).onSneakWrenched(partState,
                context(helper, player, partPos, Direction.NORTH));
        sillBlock.onSneakWrenched(before, context(helper, player, sillPos, Direction.NORTH));
        helper.assertBlockPresent(Blocks.AIR, partPos);
        helper.assertBlockPresent(Blocks.AIR, sillPos);
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.CRANE_DOOR_SILL.asItem()), 1,
                "sills given back");
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.CRANE_DOOR.asItem()), 1,
                "door parts given back");
        helper.succeed();
    }

    /** A sill that arrives closed and waterlogged (a schematic, {@code /setblock}) is open and dry one tick later. */
    @GameTest(template = EMPTY_7X5X7)
    public static void asillarrivingclosedopens(GameTestHelper helper) {
        BlockPos pos = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(pos, sill(Direction.Axis.X).setValue(WarehouseRailBlock.CLOSED, true)
                .setValue(WarehouseRailBlock.WATERLOGGED, true));
        helper.runAfterDelay(1, () -> {
            BlockState state = helper.getBlockState(pos);
            helper.assertTrue(state.getBlock() instanceof CraneDoorSillBlock, "still a sill");
            helper.assertFalse(state.getValue(WarehouseRailBlock.CLOSED), "the sill opened");
            helper.assertFalse(state.getValue(WarehouseRailBlock.WATERLOGGED), "the sill is dry");
            helper.assertTrue(state.getFluidState().isEmpty(), "no water in the sill");
            helper.succeed();
        });
    }

    // --- a closed full block -------------------------------------------------------------------------------------

    /** Sill (both axes) and part: a full block in every respect the game asks, with light passing and no spawns. */
    @GameTest(template = EMPTY_7X5X7)
    public static void everylayerisafullblock(GameTestHelper helper) {
        List<BlockPos> cells = List.of(new BlockPos(1, BASE_Y, 1), new BlockPos(3, BASE_Y, 1), new BlockPos(5, BASE_Y,
                1));
        helper.setBlock(cells.get(0), sill(Direction.Axis.X));
        helper.setBlock(cells.get(1), sill(Direction.Axis.Z));
        helper.setBlock(cells.get(2), part(Direction.Axis.X));
        ServerLevel level = helper.getLevel();
        for (BlockPos cell : cells) {
            BlockPos pos = helper.absolutePos(cell);
            BlockState state = level.getBlockState(pos);
            String name = state + " at " + cell;
            helper.assertTrue(sameShape(state.getCollisionShape(level, pos), Shapes.block()), name + ": collision");
            helper.assertTrue(sameShape(state.getShape(level, pos), Shapes.block()), name + ": outline");
            helper.assertTrue(state.isCollisionShapeFullBlock(level, pos), name + ": full collision block");
            helper.assertTrue(state.isRedstoneConductor(level, pos), name + ": conducts redstone");
            helper.assertValueEqual(state.getShadeBrightness(level, pos), 1.0F, name + ": shade brightness");
            helper.assertValueEqual(state.getLightBlock(level, pos), 0, name + ": light block");
            helper.assertTrue(state.propagatesSkylightDown(level, pos), name + ": sky light falls through");
            for (PathComputationType type : PathComputationType.values())
                helper.assertFalse(state.isPathfindable(type), name + ": pathfindable for " + type);
            helper.assertFalse(state.isValidSpawn(level, pos, EntityType.ZOMBIE), name + ": a zombie may spawn");
            helper.assertTrue(state.is(BlockTags.PREVENT_MOB_SPAWNING_INSIDE), name + ": prevents spawning inside");
            helper.assertFalse(state.is(BlockTags.DOORS), name + ": tagged as a door");
            helper.assertFalse(state.is(BlockTags.TRAPDOORS), name + ": tagged as a trapdoor");
        }
        // No state of either block has another shape: there is no "open" on the server.
        BlockPos anywhere = helper.absolutePos(cells.get(0));
        for (BlockState state : allStates()) {
            helper.assertTrue(sameShape(state.getShape(level, anywhere), Shapes.block()), state + ": outline");
            helper.assertTrue(sameShape(state.getCollisionShape(level, anywhere), Shapes.block()), state
                    + ": collision");
        }
        helper.succeed();
    }

    /**
     * The sill refuses water (as a liquid container), the part is no liquid container at all; water beside either
     * never enters, and a water bucket emptied on the sill's top face (a part above it) leaves the sill dry.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void nowaterinthedoor(GameTestHelper helper) {
        BlockPos sillPos = new BlockPos(3, BASE_Y, 1);
        BlockPos sillWater = new BlockPos(3, BASE_Y, 2);
        BlockPos partPos = new BlockPos(3, BASE_Y, 5);
        BlockPos partWater = new BlockPos(3, BASE_Y, 4);
        helper.setBlock(sillPos, sill(Direction.Axis.X));
        helper.setBlock(sillPos.above(), part(Direction.Axis.X));
        helper.setBlock(partPos, part(Direction.Axis.X));
        // Each source is walled in on every other side, so the only way out is into the door.
        for (BlockPos wall : List.of(new BlockPos(2, BASE_Y, 2), new BlockPos(4, BASE_Y, 2), new BlockPos(3, BASE_Y, 3),
                new BlockPos(2, BASE_Y, 4), new BlockPos(4, BASE_Y, 4)))
            helper.setBlock(wall, Blocks.STONE);
        helper.setBlock(sillWater, Blocks.WATER);
        helper.setBlock(partWater, Blocks.WATER);

        ServerLevel level = helper.getLevel();
        BlockState sillState = helper.getBlockState(sillPos);
        helper.assertFalse(((CraneDoorSillBlock) sillState.getBlock()).canPlaceLiquid(null, level,
                helper.absolutePos(sillPos), sillState, Fluids.WATER), "the sill takes water");
        helper.assertFalse(WareworksBlocks.CRANE_DOOR.get() instanceof LiquidBlockContainer,
                "the part is a liquid container");

        ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(1, BASE_Y, 1));
        ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
        player.setItemInHand(InteractionHand.MAIN_HAND, bucket);
        BlockPos absoluteSill = helper.absolutePos(sillPos);
        ((BucketItem) Items.WATER_BUCKET).emptyContents(player, level, absoluteSill,
                hit(absoluteSill, Direction.UP), bucket);
        helper.assertFalse(helper.getBlockState(sillPos).getValue(WarehouseRailBlock.WATERLOGGED),
                "the bucket waterlogged the sill");

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertTrue(helper.getBlockState(sillWater).getFluidState().is(Fluids.WATER),
                    "the sill's water is there");
            helper.assertTrue(helper.getBlockState(partWater).getFluidState().is(Fluids.WATER),
                    "the part's water is there");
            BlockState sill = helper.getBlockState(sillPos);
            helper.assertTrue(sill.getBlock() instanceof CraneDoorSillBlock, "the sill stands");
            helper.assertFalse(sill.getValue(WarehouseRailBlock.WATERLOGGED), "the sill is waterlogged");
            helper.assertTrue(sill.getFluidState().isEmpty(), "water in the sill");
            BlockState part = helper.getBlockState(partPos);
            helper.assertTrue(part.getBlock() instanceof CraneDoorBlock, "the part stands");
            helper.assertTrue(part.getFluidState().isEmpty(), "water in the part");
            helper.assertTrue(helper.getBlockState(sillPos.above()).getFluidState().isEmpty(), "water above the sill");
            helper.succeed();
        });
    }

    // --- placement -----------------------------------------------------------------------------------------------

    /**
     * The sill only fits a straight run: refused at an L corner and a T junction (also when swapping a corner rail),
     * placed along the run although the player looks across it, still straight beside a closed rail and a dock facing
     * away (only what really connects counts), and a lone sill follows the look direction.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void sillonlyinastraightrun(GameTestHelper helper) {
        Direction.Axis x = Direction.Axis.X;
        // L corner at (0,0): rails east and south of it.
        BlockPos corner = new BlockPos(0, BASE_Y, 0);
        helper.setBlock(new BlockPos(1, BASE_Y, 0), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(0, BASE_Y, 1), WarehouseRailBlock.along(Direction.Axis.Z));
        // T junction at (4,0): rails west, east and south of it.
        BlockPos junction = new BlockPos(4, BASE_Y, 0);
        helper.setBlock(new BlockPos(3, BASE_Y, 0), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(5, BASE_Y, 0), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(4, BASE_Y, 1), WarehouseRailBlock.along(Direction.Axis.Z));
        // A plain straight run along X at (1,3).
        BlockPos straight = new BlockPos(1, BASE_Y, 3);
        helper.setBlock(new BlockPos(0, BASE_Y, 3), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(2, BASE_Y, 3), WarehouseRailBlock.along(x));
        // A straight run along X at (5,3) with a closed rail north of it and a dock south of it facing away.
        BlockPos besideClosed = new BlockPos(5, BASE_Y, 3);
        helper.setBlock(new BlockPos(4, BASE_Y, 3), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(6, BASE_Y, 3), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(5, BASE_Y, 2), WarehouseRailBlock.along(Direction.Axis.Z)
                .setValue(WarehouseRailBlock.CLOSED, true));
        helper.setBlock(new BlockPos(5, BASE_Y, 4), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.SOUTH));
        // A lone cell without any rail beside it.
        BlockPos lone = new BlockPos(2, BASE_Y, 6);
        // A corner rail at (6,6) with rails west and north of it: a swap there is refused too.
        BlockPos cornerRail = new BlockPos(6, BASE_Y, 6);
        helper.setBlock(new BlockPos(5, BASE_Y, 6), WarehouseRailBlock.along(x));
        helper.setBlock(new BlockPos(6, BASE_Y, 5), WarehouseRailBlock.along(Direction.Axis.Z));
        helper.setBlock(cornerRail, WarehouseRailBlock.along(x));

        for (BlockPos refused : List.of(corner, junction)) {
            ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
            clickFloor(helper, player, refused);
            assertTold(helper, player, WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
            helper.assertBlockPresent(Blocks.AIR, refused);
            helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the refused sill stays in the hand");
        }

        BlockState cornerBefore = helper.getBlockState(cornerRail);
        ClickingPlayer swapper = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        click(helper, swapper, cornerRail, Direction.UP);
        assertTold(helper, swapper, WareworksLang.CRANE_DOOR_SILL_NOT_STRAIGHT);
        helper.assertValueEqual(helper.getBlockState(cornerRail), cornerBefore, "the corner rail is unchanged");
        helper.assertBlockPresent(Blocks.AIR, cornerRail.above());
        helper.assertValueEqual(swapper.getMainHandItem().getCount(), 1, "the refused sill stays in the hand");

        for (BlockPos run : List.of(straight, besideClosed)) {
            ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
            clickFloor(helper, player, run);
            assertSill(helper, run, x);
        }
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        clickFloor(helper, player, lone);
        assertSill(helper, lone, LOOK_AXIS);
        helper.succeed();
    }

    /**
     * A sill used on the middle rail of an aisle (waterlogged) replaces it in the same tick: the network keeps its
     * rails, the player gets the rail back and has one sill fewer, the parts above stay, and the sill is dry.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void swappingarailleavesnogap(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, 5).build(false);
        BlockPos middle = aisle.dockPos().east(3);
        List<BlockPos> parts = List.of(middle.above(), middle.above(2));
        for (BlockPos part : parts)
            helper.setBlock(part, part(Direction.Axis.X));
        List<BlockState> partsBefore = states(helper, parts);
        int railsBefore = scan(helper, aisle.dockPos()).rails();
        helper.setBlock(middle, helper.getBlockState(middle).setValue(WarehouseRailBlock.WATERLOGGED, true));

        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 2);
        InteractionResult result = click(helper, player, middle, Direction.UP);
        helper.assertTrue(result.consumesAction(), "the swap was taken: " + result);
        assertSill(helper, middle, Direction.Axis.X);
        helper.assertFalse(helper.getBlockState(middle).getValue(WarehouseRailBlock.WATERLOGGED), "the sill is dry");
        helper.assertValueEqual(scan(helper, aisle.dockPos()).rails(), railsBefore, "rails of the network");
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.CRANE_DOOR_SILL.asItem()), 1,
                "one sill was used");
        helper.assertValueEqual(states(helper, parts), partsBefore, "the parts above");

        // The rail comes back in a server task after the placement event (it must not if a mod cancels the swap).
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 1,
                    "the rail came back");
            assertSill(helper, middle, Direction.Axis.X);
            for (Direction side : Direction.values())
                helper.assertTrue(helper.getBlockState(middle.relative(side)).getFluidState().isEmpty(),
                        "water beside the sill on its " + side + " side");
            helper.assertTrue(helper.getBlockState(middle).getFluidState().isEmpty(), "water in the sill");
            helper.succeed();
        });
    }

    /** A sill used on a closed rail is refused: the rail stays as it was and the sill stays in the hand. */
    @GameTest(template = EMPTY_7X5X7)
    public static void aclosedrailisnotswapped(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(rail.west(), WarehouseRailBlock.along(Direction.Axis.X));
        helper.setBlock(rail, WarehouseRailBlock.along(Direction.Axis.X).setValue(WarehouseRailBlock.CLOSED, true));
        helper.setBlock(rail.east(), WarehouseRailBlock.along(Direction.Axis.X));
        BlockState before = helper.getBlockState(rail);

        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        InteractionResult result = click(helper, player, rail, Direction.UP);
        helper.assertFalse(result.consumesAction(), "the click was taken: " + result);
        assertTold(helper, player, WareworksLang.CRANE_DOOR_SILL_CLOSED_RAIL);
        helper.assertValueEqual(helper.getBlockState(rail), before, "the closed rail is unchanged");
        helper.assertBlockPresent(Blocks.AIR, rail.above());
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the sill stays in the hand");
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                "no rail given");
        helper.succeed();
    }

    /**
     * A swap a protection mod cancels ({@code EntityPlaceEvent}, posted by NeoForge after the item's {@code useOn})
     * gives nothing: the cell is the rail again, the sill stack is unchanged and no rail turns up, also not after the
     * server's tasks ran.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void acancelledswapgivesnothing(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        for (int dx = -1; dx <= 1; dx++)
            helper.setBlock(rail.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        BlockState before = helper.getBlockState(rail);
        BlockPos refused = helper.absolutePos(rail);
        Consumer<BlockEvent.EntityPlaceEvent> claim = event -> {
            if (event.getPos().equals(refused))
                event.setCanceled(true);
        };
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        InteractionResult result;
        try {
            result = click(helper, player, rail, Direction.UP);
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertFalse(result.consumesAction(), "a cancelled swap was taken: " + result);
        helper.assertValueEqual(helper.getBlockState(rail), before, "the rail is back");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the sill stays in the hand");
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                "a rail was given for a cancelled swap");
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertValueEqual(helper.getBlockState(rail), before, "the rail stays");
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                    "a rail was given later for a cancelled swap");
            helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the sill stays in the hand");
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
            helper.succeed();
        });
    }

    /**
     * A sill set over a rail by other means ({@code setBlock}, a schematic) pays no rail, also at a cell where a swap
     * was cancelled in the same tick (the restore's {@code onRemove} forgot that swap's payout): nothing turns up in
     * the player's inventory or in the world.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void asillsetoverarailgivesnothing(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        for (int dx = -1; dx <= 1; dx++)
            helper.setBlock(rail.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        BlockPos refused = helper.absolutePos(rail);
        Consumer<BlockEvent.EntityPlaceEvent> claim = event -> {
            if (event.getPos().equals(refused))
                event.setCanceled(true);
        };
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        NeoForge.EVENT_BUS.addListener(BlockEvent.EntityPlaceEvent.class, claim);
        try {
            click(helper, player, rail, Direction.UP);
        } finally {
            NeoForge.EVENT_BUS.unregister(claim);
        }
        helper.assertBlockPresent(WareworksBlocks.WAREHOUSE_RAIL.get(), rail);
        // Same tick, same cell: a sill set over the restored rail must not collect the cancelled swap's rail.
        helper.setBlock(rail, sill(Direction.Axis.X));
        assertSill(helper, rail, Direction.Axis.X);
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                "a rail given in the tick of the cancelled swap");
        helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "items dropped in the tick of the cancel");
        BlockPos plain = new BlockPos(3, BASE_Y, 5);
        helper.setBlock(plain, WarehouseRailBlock.along(Direction.Axis.X));

        helper.startSequence()
                .thenIdle(2)
                .thenExecute(() -> {
                    helper.setBlock(plain, sill(Direction.Axis.X));
                    assertSill(helper, plain, Direction.Axis.X);
                })
                .thenIdle(SETTLE_TICKS)
                .thenExecute(() -> {
                    helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                            "rails given for sills set by command");
                    helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(),
                            "items dropped for sills set by command");
                })
                .thenSucceed();
    }

    /**
     * A swap outside NeoForge's capturing hook (the item's own {@code useOn}, as a mod or a Deployer path may call it)
     * pays the rail exactly once, at once.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void aswapoutsidethehookpaysonce(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        for (int dx = -1; dx <= 1; dx++)
            helper.setBlock(rail.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 2);
        InteractionResult result = WareworksBlocks.CRANE_DOOR_SILL.asItem()
                .useOn(context(helper, player, rail, Direction.UP));
        helper.assertTrue(result.consumesAction(), "the swap was taken: " + result);
        assertSill(helper, rail, Direction.Axis.X);
        helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 1,
                "the rail came back at once");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "one sill was used");
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 1,
                    "the rail came back once");
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
            helper.succeed();
        });
    }

    /** A dead player's swap pops the rail into the world instead of an inventory that is already gone. */
    @GameTest(template = EMPTY_7X5X7)
    public static void adeadplayersrailispopped(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        for (int dx = -1; dx <= 1; dx++)
            helper.setBlock(rail.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        player.setHealth(0.0F);
        helper.assertFalse(player.isAlive(), "the player is dead");
        InteractionResult result = click(helper, player, rail, Direction.UP);
        helper.assertTrue(result.consumesAction(), "the swap was taken: " + result);
        assertSill(helper, rail, Direction.Axis.X);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                    "a rail went into a dead player's inventory");
            helper.assertValueEqual(dropped(helper, WareworksBlocks.WAREHOUSE_RAIL.asItem()), 1, "rails popped");
            helper.succeed();
        });
    }

    /** A creative player's swap costs no sill and gives no rail. */
    @GameTest(template = EMPTY_7X5X7)
    public static void acreativeswapcostsnothing(GameTestHelper helper) {
        BlockPos rail = new BlockPos(3, BASE_Y, 3);
        for (int dx = -1; dx <= 1; dx++)
            helper.setBlock(rail.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        player.setGameMode(GameType.CREATIVE);
        InteractionResult result = click(helper, player, rail, Direction.UP);
        helper.assertTrue(result.consumesAction(), "the swap was taken: " + result);
        assertSill(helper, rail, Direction.Axis.X);
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            assertSill(helper, rail, Direction.Axis.X);
            helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the creative sill stack");
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                    "a rail was given to a creative player");
            helper.assertTrue(helper.getEntities(EntityType.ITEM).isEmpty(), "nothing was dropped");
            helper.succeed();
        });
    }

    /**
     * A sneak-click with the sill on a rail does not swap: it places beside the rail like any block, so a player can
     * extend a run, and the sill takes the run's axis.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void sneakingextendsarun(GameTestHelper helper) {
        BlockPos end = new BlockPos(3, BASE_Y, 3);
        for (int dx = -2; dx <= 0; dx++)
            helper.setBlock(end.east(dx), WarehouseRailBlock.along(Direction.Axis.X));
        BlockState endBefore = helper.getBlockState(end);
        ClickingPlayer player = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 2);
        player.setShiftKeyDown(true);
        InteractionResult result = click(helper, player, end, Direction.EAST);
        helper.assertTrue(result.consumesAction(), "the placement was taken: " + result);
        assertSill(helper, end.east(), Direction.Axis.X);
        helper.assertTrue(helper.getBlockState(end).getBlock() == WareworksBlocks.WAREHOUSE_RAIL.get(),
                "the clicked rail is still a rail");
        helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "one sill was used");
        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertValueEqual(helper.getBlockState(end).getBlock(), WareworksBlocks.WAREHOUSE_RAIL.get(),
                    "the clicked rail stays a rail");
            helper.assertTrue(helper.getBlockState(end).getValue(WarehouseRailBlock.EAST), "and joins the sill");
            helper.assertValueEqual(helper.getBlockState(end).getValue(WarehouseRailBlock.AXIS),
                    endBefore.getValue(WarehouseRailBlock.AXIS), "axis of the clicked rail");
            helper.assertValueEqual(player.getInventory().countItem(WareworksBlocks.WAREHOUSE_RAIL.asItem()), 0,
                    "a rail was given for a placement");
            helper.succeed();
        });
    }

    /**
     * A click into a cell that cannot take a block says nothing: no straight-run refusal for the sill beside a corner,
     * no support refusal for the part.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void aclickintoanoccupiedcellsaysnothing(GameTestHelper helper) {
        BlockPos sillCell = new BlockPos(1, BASE_Y, 5);
        helper.setBlock(sillCell, Blocks.STONE);
        helper.setBlock(sillCell.east(), WarehouseRailBlock.along(Direction.Axis.X));
        helper.setBlock(sillCell.north(), WarehouseRailBlock.along(Direction.Axis.Z));
        BlockPos partCell = new BlockPos(5, BASE_Y, 1);
        helper.setBlock(partCell, Blocks.STONE);

        ClickingPlayer sill = holding(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem(), 1);
        helper.assertFalse(clickFloor(helper, sill, sillCell).consumesAction(), "a sill went into stone");
        ClickingPlayer part = holding(helper, WareworksBlocks.CRANE_DOOR.asItem(), 1);
        helper.assertFalse(clickFloor(helper, part, partCell).consumesAction(), "a part went into stone");
        for (ClickingPlayer player : List.of(sill, part)) {
            helper.assertTrue(player.toldKeys().isEmpty(), "told about an occupied cell: " + player.toldKeys());
            helper.assertValueEqual(player.getMainHandItem().getCount(), 1, "the item stays in the hand");
        }
        helper.assertBlockPresent(Blocks.STONE, sillCell);
        helper.assertBlockPresent(Blocks.STONE, partCell);
        helper.succeed();
    }

    /** A part on the floor is refused; on a sill it takes the sill's axis, on a part the part's. */
    @GameTest(template = EMPTY_7X5X7)
    public static void doorpartneedssupport(GameTestHelper helper) {
        BlockPos floorCell = new BlockPos(5, BASE_Y, 5);
        ClickingPlayer refused = holding(helper, WareworksBlocks.CRANE_DOOR.asItem(), 1);
        clickFloor(helper, refused, floorCell);
        assertTold(helper, refused, WareworksLang.CRANE_DOOR_NEEDS_SUPPORT);
        helper.assertBlockPresent(Blocks.AIR, floorCell);
        helper.assertValueEqual(refused.getMainHandItem().getCount(), 1, "the refused part stays in the hand");

        BlockPos sillPos = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(sillPos, sill(Direction.Axis.X));
        ClickingPlayer onSill = holding(helper, WareworksBlocks.CRANE_DOOR.asItem(), 2);
        click(helper, onSill, sillPos, Direction.UP);
        assertPart(helper, sillPos.above(), Direction.Axis.X);
        click(helper, onSill, sillPos.above(), Direction.UP);
        assertPart(helper, sillPos.above(2), Direction.Axis.X);

        BlockPos lonePart = new BlockPos(1, BASE_Y, 1);
        helper.setBlock(lonePart, part(Direction.Axis.X));
        ClickingPlayer onPart = holding(helper, WareworksBlocks.CRANE_DOOR.asItem(), 1);
        click(helper, onPart, lonePart, Direction.UP);
        assertPart(helper, lonePart.above(), Direction.Axis.X);
        helper.succeed();
    }

    // --- breaking, turning and moving ----------------------------------------------------------------------------

    /** A broken sill drops itself and leaves an empty cell; the parts above it stay where they are. */
    @GameTest(template = EMPTY_7X5X7)
    public static void partsneverfall(GameTestHelper helper) {
        BlockPos sillPos = new BlockPos(3, BASE_Y, 3);
        helper.setBlock(sillPos, sill(Direction.Axis.X));
        List<BlockPos> parts = List.of(sillPos.above(), sillPos.above(2));
        for (BlockPos part : parts)
            helper.setBlock(part, part(Direction.Axis.X));
        List<BlockState> partsBefore = states(helper, parts);
        helper.getLevel().destroyBlock(helper.absolutePos(sillPos), true);

        helper.runAfterDelay(SETTLE_TICKS, () -> {
            helper.assertBlockPresent(Blocks.AIR, sillPos);
            helper.assertValueEqual(states(helper, parts), partsBefore, "the parts above the broken sill");
            helper.assertValueEqual(dropped(helper, WareworksBlocks.CRANE_DOOR_SILL.asItem()), 1, "sills dropped");
            helper.assertValueEqual(dropped(helper, WareworksBlocks.CRANE_DOOR.asItem()), 0, "parts dropped");
            helper.succeed();
        });
    }

    /** A quarter turn swaps the axis of sill and part; a mirror keeps it. */
    @GameTest(template = EMPTY_7X5X7)
    public static void rotateandmirrorcarrytheaxis(GameTestHelper helper) {
        for (Direction.Axis axis : List.of(Direction.Axis.X, Direction.Axis.Z)) {
            Direction.Axis other = axis == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
            helper.assertValueEqual(sill(axis).rotate(Rotation.CLOCKWISE_90).getValue(WarehouseRailBlock.AXIS), other,
                    "a turned sill along " + axis);
            helper.assertValueEqual(part(axis).rotate(Rotation.CLOCKWISE_90).getValue(CraneDoorBlock.AXIS), other,
                    "a turned part along " + axis);
            helper.assertValueEqual(sill(axis).mirror(Mirror.LEFT_RIGHT).getValue(WarehouseRailBlock.AXIS), axis,
                    "a mirrored sill along " + axis);
            helper.assertValueEqual(part(axis).mirror(Mirror.LEFT_RIGHT).getValue(CraneDoorBlock.AXIS), axis,
                    "a mirrored part along " + axis);
        }
        helper.succeed();
    }

    /** Neither contraptions nor pistons move a sill or a part; a powered piston beside a part does not push it. */
    @GameTest(template = EMPTY_7X5X7)
    public static void nothingmovesthedoor(GameTestHelper helper) {
        BlockPos partPos = new BlockPos(3, BASE_Y, 3);
        BlockPos sillPos = new BlockPos(3, BASE_Y, 5);
        BlockPos piston = partPos.west();
        helper.setBlock(partPos, part(Direction.Axis.X));
        helper.setBlock(sillPos, sill(Direction.Axis.X));
        ServerLevel level = helper.getLevel();
        for (BlockPos cell : List.of(partPos, sillPos)) {
            BlockPos pos = helper.absolutePos(cell);
            BlockState state = level.getBlockState(pos);
            helper.assertFalse(BlockMovementChecks.isMovementAllowed(state, level, pos), state
                    + ": a contraption takes it");
            helper.assertFalse(PistonBaseBlock.isPushable(state, level, pos, Direction.EAST, false, Direction.EAST),
                    state + ": a piston pushes it");
        }
        BlockState partBefore = helper.getBlockState(partPos);
        helper.setBlock(piston, Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
        helper.setBlock(piston.west(), Blocks.REDSTONE_BLOCK);

        helper.runAfterDelay(PISTON_TICKS, () -> {
            helper.assertValueEqual(helper.getBlockState(partPos), partBefore, "the part beside the piston");
            helper.assertBlockPresent(Blocks.AIR, partPos.east());
            helper.assertFalse(helper.getBlockState(piston).getValue(PistonBaseBlock.EXTENDED), "the piston extended");
            helper.succeed();
        });
    }

    // --- a crane drives through --------------------------------------------------------------------------------

    /**
     * A sill with four parts above it (mast height 4) at position 3 of a six-rail aisle: a stack stored from the input
     * at position 0 into a rack at position 6 goes through the door; the job completes, the census is exact on every
     * tick and the door blocks are unchanged.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = JOB_TIMEOUT_TICKS)
    public static void cranedrivesthroughadoor(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, AISLE_RAILS).build(true);
        BlockPos sillPos = aisle.dockPos().relative(AisleFixture.AISLE, DOOR_POSITION);
        helper.setBlock(sillPos, sill(AisleFixture.AISLE.getAxis()));
        List<BlockPos> door = new ArrayList<>(List.of(sillPos));
        for (int y = 1; y <= MAST_HEIGHT; y++) {
            helper.setBlock(sillPos.above(y), part(AisleFixture.AISLE.getAxis()));
            door.add(sillPos.above(y));
        }
        List<BlockState> doorBefore = states(helper, door);
        aisle.storage(TARGET);
        aisle.input(INPUT);
        Map<ItemKey, Long> expected = ItemCensus.of(IRON, STORED_IRON);
        AtomicBoolean fed = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (fed.get())
                ItemCensus.assertEquals(helper, expected, "crane through a door");
        });

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 1, 0))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.dock().mastHeight(), MAST_HEIGHT, "mast height");
                    aisle.motor().generatedSpeed.setValue(TEST_RPM);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), IRON.toStack(STORED_IRON));
                    fed.set(true);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().isPresent(), "store job assigned"))
                .thenExecute(() -> helper.assertValueEqual(aisle.dock().currentJob().orElseThrow().target(), TARGET,
                        "the job goes through the door"))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.storedAt(TARGET, IRON), (long) STORED_IRON, "iron stored");
                    aisle.assertIdleAndEmpty();
                })
                .thenExecute(() -> {
                    ItemCensus.assertEquals(helper, expected, "after the job");
                    helper.assertValueEqual(states(helper, door), doorBefore, "the door blocks");
                })
                .thenSucceed();
    }

    // --- helpers -------------------------------------------------------------------------------------------------

    private static BlockState sill(Direction.Axis axis) {
        return WareworksBlocks.CRANE_DOOR_SILL.getDefaultState().setValue(WarehouseRailBlock.AXIS, axis);
    }

    private static BlockState part(Direction.Axis axis) {
        return WareworksBlocks.CRANE_DOOR.getDefaultState().setValue(CraneDoorBlock.AXIS, axis);
    }

    private static List<BlockState> allStates() {
        List<BlockState> states = new ArrayList<>(
                WareworksBlocks.CRANE_DOOR_SILL.get().getStateDefinition().getPossibleStates());
        states.addAll(WareworksBlocks.CRANE_DOOR.get().getStateDefinition().getPossibleStates());
        return states;
    }

    private static boolean sameShape(VoxelShape a, VoxelShape b) {
        return !Shapes.joinIsNotEmpty(a, b, BooleanOp.NOT_SAME);
    }

    private static RailNetwork scan(GameTestHelper helper, BlockPos dock) {
        return RailNetworkScan.scan(helper.getLevel(), helper.absolutePos(dock), Direction.EAST,
                new RailGraph.Limits(MAX_RAILS, RackPosition.MAX_BRANCH + 1, MANY_JUNCTIONS, MAX_BRANCH_LENGTH,
                        MAST_HEIGHT));
    }

    /** A survival player looking north with {@code count} of {@code item} in the main hand. */
    private static ClickingPlayer holding(GameTestHelper helper, Item item, int count) {
        ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(3, BASE_Y, 6));
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, count));
        return player;
    }

    /** A click with the main hand item on {@code face} of the test-relative {@code pos}. */
    private static InteractionResult click(GameTestHelper helper, ClickingPlayer player, BlockPos pos, Direction face) {
        return player.getMainHandItem().useOn(context(helper, player, pos, face));
    }

    /** A click on the top face of the floor below the test-relative {@code cell}: places into {@code cell}. */
    private static InteractionResult clickFloor(GameTestHelper helper, ClickingPlayer player, BlockPos cell) {
        return click(helper, player, new BlockPos(cell.getX(), FLOOR_Y, cell.getZ()), Direction.UP);
    }

    private static UseOnContext context(GameTestHelper helper, ClickingPlayer player, BlockPos pos, Direction face) {
        return new UseOnContext(player, InteractionHand.MAIN_HAND, hit(helper.absolutePos(pos), face));
    }

    private static BlockHitResult hit(BlockPos absolute, Direction face) {
        Vec3 hit = Vec3.atCenterOf(absolute).add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
        return new BlockHitResult(hit, face, absolute, false);
    }

    private static void assertTold(GameTestHelper helper, ClickingPlayer player, String relativeKey) {
        helper.assertTrue(player.toldKeys().contains(WareworksLang.key(relativeKey)),
                "the player was not told " + relativeKey + ": " + player.toldKeys());
    }

    private static void assertSill(GameTestHelper helper, BlockPos pos, Direction.Axis axis) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof CraneDoorSillBlock, "a sill at " + pos + ", found " + state);
        helper.assertValueEqual(state.getValue(WarehouseRailBlock.AXIS), axis, "axis of the sill at " + pos);
        helper.assertFalse(state.getValue(WarehouseRailBlock.CLOSED), "the sill at " + pos + " is closed");
    }

    private static void assertPart(GameTestHelper helper, BlockPos pos, Direction.Axis axis) {
        BlockState state = helper.getBlockState(pos);
        helper.assertTrue(state.getBlock() instanceof CraneDoorBlock, "a door part at " + pos + ", found " + state);
        helper.assertValueEqual(state.getValue(CraneDoorBlock.AXIS), axis, "axis of the part at " + pos);
    }

    private static List<BlockState> states(GameTestHelper helper, List<BlockPos> cells) {
        return cells.stream().map(helper::getBlockState).toList();
    }

    private static int dropped(GameTestHelper helper, Item item) {
        int total = 0;
        for (ItemEntity entity : helper.getEntities(EntityType.ITEM))
            if (entity.getItem().is(item))
                total += entity.getItem().getCount();
        return total;
    }
}
