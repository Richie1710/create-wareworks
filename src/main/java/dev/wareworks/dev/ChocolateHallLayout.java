package dev.wareworks.dev;

import java.util.ArrayList;
import java.util.List;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllFluids;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.press.MechanicalPressBlock;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.logistics.funnel.AbstractDirectionalFunnelBlock;
import com.simibubi.create.content.logistics.funnel.FunnelBlock;
import com.simibubi.create.content.processing.basin.BasinBlock;
import com.simibubi.create.content.processing.basin.BasinBlockEntity;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlock.HeatLevel;
import com.simibubi.create.content.processing.burner.BlazeBurnerBlockEntity;

import dev.wareworks.content.controller.BranchLayout;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.address.AisleGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * The chocolate hall of the scenarios {@code fluidresult} (issue #82, ADR-096) and {@code fluidrestock} (issue #83,
 * ADR-097), built once here so both stand in the same scene (plan P9): an aisle facing north with ten rails and a tank
 * crane; on the right wall a production station over a pillar whose pump drains its tank into a heated Basin under a
 * Mechanical Mixer, the Basin's spout pouring into an Item Drain and a pump from the drain into Fluid Intake C; on the
 * left wall the empties, a milk bay of 8000 mB and an empty chocolate bay, the terminal, the sugar and cocoa stores and
 * the chocolate press (a station whose pump feeds a Basin under a Mechanical Press, the Basin's spout into a Warehouse
 * Input).
 * <p>
 * Positions are relative to the dock: the right rack wall is x = 1, the left x = -1, rack position n at z = -n, level l
 * at y = l. The scenarios keep their own ledger, moments and checks.
 */
final class ChocolateHallLayout {
    static final Direction AISLE = Direction.NORTH;
    static final int RAILS = 10;
    static final int CRANE_RPM = 128;
    static final int PUMP_RPM = 128;
    static final int MIXER_RPM = 256;
    static final int PRESS_RPM = 128;

    // Rack positions: the right wall makes chocolate, the left wall stores and presses it.
    static final RackPosition INTAKE_C = RackPosition.of(2, 0, Side.RIGHT);
    static final RackPosition MAKER = RackPosition.of(5, 2, Side.RIGHT);
    static final RackPosition EMPTIES = RackPosition.of(1, 0, Side.LEFT);
    static final RackPosition MILK_BAY = RackPosition.of(2, 0, Side.LEFT);
    static final RackPosition CHOCOLATE_BAY = RackPosition.of(4, 0, Side.LEFT);
    static final RackPosition PRESS_INPUT = RackPosition.of(5, 0, Side.LEFT);
    static final RackPosition TERMINAL = RackPosition.of(6, 0, Side.LEFT);
    static final RackPosition PRESS_STATION = RackPosition.of(7, 2, Side.LEFT);
    static final RackPosition SUGAR_STORE = RackPosition.of(8, 0, Side.LEFT);
    static final RackPosition COCOA_STORE = RackPosition.of(9, 0, Side.LEFT);

    // The chocolate machine, relative to the dock. The station stands at level 2 over a pillar; its back face is east
    // (x = 2), as in cranetank.
    static final BlockPos MAKER_REL = new BlockPos(1, 2, -5);
    static final BlockPos MAKER_PILLAR = new BlockPos(1, 0, -5);
    /** Fixed to the station's south face, it drops the sugar and the cocoa beans into the Basin below it. */
    static final BlockPos FEED_FUNNEL = new BlockPos(1, 2, -4);
    static final BlockPos BASIN = new BlockPos(1, 1, -4);
    static final BlockPos BURNER = new BlockPos(1, 0, -4);
    static final BlockPos MIXER = new BlockPos(1, 3, -4);
    static final BlockPos MIXER_COG = new BlockPos(2, 3, -4);
    static final BlockPos MIXER_MOTOR = new BlockPos(2, 2, -4);
    /** On the station's back face, pushing east: it drains the station's tank into the Basin. */
    static final BlockPos MAKER_PUMP = new BlockPos(2, 2, -5);
    static final BlockPos MAKER_PUMP_COG = new BlockPos(2, 2, -6);
    static final BlockPos MAKER_PUMP_MOTOR = new BlockPos(3, 2, -6);
    static final List<BlockPos> MAKER_PIPES = List.of(new BlockPos(3, 2, -5), new BlockPos(3, 1, -5),
            new BlockPos(3, 1, -4), new BlockPos(2, 1, -4));
    /** Below the block south of the Basin: the spout's target ({@code BasinBlock#canOutputTo}). */
    static final BlockPos DRAIN = new BlockPos(1, 0, -3);
    /** Draws the drain (west of it) and pushes east, round into the intake's back face. */
    static final BlockPos PUMP_C = new BlockPos(2, 0, -3);
    static final List<BlockPos> PIPES_C = List.of(new BlockPos(3, 0, -3), new BlockPos(3, 0, -2),
            new BlockPos(2, 0, -2));
    static final BlockPos INTAKE_C_REL = new BlockPos(1, 0, -2);
    static final BlockPos COG_C = new BlockPos(2, 0, -4);
    static final BlockPos MOTOR_C = new BlockPos(3, 0, -4);

    // The chocolate press of the showcase (left wall, x = -1, back faces west).
    static final BlockPos PRESS_STATION_REL = new BlockPos(-1, 2, -7);
    static final BlockPos PRESS_PILLAR = new BlockPos(-1, 0, -7);
    static final BlockPos PRESS_BASIN = new BlockPos(-1, 1, -6);
    static final BlockPos PRESS = new BlockPos(-1, 3, -6);
    static final BlockPos PRESS_MOTOR = new BlockPos(-1, 3, -5);
    static final BlockPos PRESS_INPUT_REL = new BlockPos(-1, 0, -5);
    static final BlockPos PRESS_PUMP = new BlockPos(-2, 2, -7);
    static final BlockPos PRESS_PUMP_COG = new BlockPos(-2, 2, -6);
    static final BlockPos PRESS_PUMP_MOTOR = new BlockPos(-3, 2, -6);
    static final List<BlockPos> PRESS_PIPES = List.of(new BlockPos(-3, 2, -7), new BlockPos(-3, 1, -7),
            new BlockPos(-3, 1, -6), new BlockPos(-2, 1, -6));

    static final String CHOCOLATE_ID = "create:chocolate";
    static final int MILK_MB = 8000;
    static final int STOCK_ITEMS = 64;
    static final int EMPTY_BUCKETS = 8;
    /** One run of the chocolate pattern: four recipes of Create's {@code mixing/chocolate}. */
    static final int RUN_MB = 1000;
    static final int PER_RUN_ITEMS = 4;
    static final int PER_RECIPE_MB = 250;
    /** The press's pattern: this much chocolate makes one Bar of Chocolate ({@code compacting/chocolate}). */
    static final int PER_BAR_MB = 250;

    static final int CLEAR_MARGIN = 6;
    static final int CLEAR_HEIGHT = 8;

    private ChocolateHallLayout() {
    }

    // --- build (server thread) ---------------------------------------------------------------------------------------

    /**
     * Sets the scene origin (the dock on the surface at x = z = 0), clears the area and places the creative motors.
     *
     * @return the dock
     */
    static BlockPos clearAndPlaceMotors(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos column = new BlockPos(0, level.getMinBuildHeight(), 0);
        if (!level.isLoaded(column))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos dock = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(dock);
        for (BlockPos pos : BlockPos.betweenClosed(dock.offset(-CLEAR_MARGIN, 0, CLEAR_MARGIN),
                dock.offset(CLEAR_MARGIN, CLEAR_HEIGHT, -(RAILS + CLEAR_MARGIN))))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        motorAt(level, dock.below(), Direction.UP);
        motorAt(level, dock.offset(MIXER_MOTOR), Direction.UP);
        motorAt(level, dock.offset(MAKER_PUMP_MOTOR), Direction.WEST);
        motorAt(level, dock.offset(MOTOR_C), Direction.WEST);
        motorAt(level, dock.offset(PRESS_MOTOR), Direction.NORTH);
        motorAt(level, dock.offset(PRESS_PUMP_MOTOR), Direction.EAST);
        return dock;
    }

    /** The box the item and fluid censuses of the hall count. */
    static AABB censusBox(BlockPos dock) {
        return AABB.encapsulatingFullBlocks(dock.offset(-5, -3, 3), dock.offset(5, 6, -(RAILS + 3)));
    }

    static void motorAt(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING,
                facing));
    }

    /** Builds the whole hall around the context's origin (the dock); the motors stand already. */
    static void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        motor(level, dock.below()).generatedSpeed.setValue(CRANE_RPM);
        motor(level, dock.offset(MIXER_MOTOR)).generatedSpeed.setValue(MIXER_RPM);
        motor(level, dock.offset(MAKER_PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);
        motor(level, dock.offset(MOTOR_C)).generatedSpeed.setValue(PUMP_RPM);
        motor(level, dock.offset(PRESS_MOTOR)).generatedSpeed.setValue(PRESS_RPM);
        motor(level, dock.offset(PRESS_PUMP_MOTOR)).generatedSpeed.setValue(PUMP_RPM);

        level.setBlockAndUpdate(dock, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, AISLE));
        for (int n = 1; n <= RAILS; n++)
            level.setBlockAndUpdate(dock.relative(AISLE, n), WarehouseRailBlock.along(AISLE.getAxis()));
        level.setBlockAndUpdate(dock.relative(AISLE.getOpposite()),
                WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, AISLE));

        BranchLayout layout = layout(dock);
        requireAt(layout.rackPos(MAKER), dock.offset(MAKER_REL), "the chocolate station");
        requireAt(layout.rackPos(INTAKE_C), dock.offset(INTAKE_C_REL), "intake C");
        requireAt(layout.rackPos(PRESS_STATION), dock.offset(PRESS_STATION_REL), "the press station");
        requireAt(layout.rackPos(PRESS_INPUT), dock.offset(PRESS_INPUT_REL), "the press input");

        // The left wall: empties, the two bays, the terminal and the stores.
        for (RackPosition rack : List.of(MILK_BAY, CHOCOLATE_BAY))
            level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, layout.sideDirection(rack.side())));
        if (!bay(level, dock, MILK_BAY).setStoreFilter(new ItemStack(Items.MILK_BUCKET))
                || !bay(level, dock, CHOCOLATE_BAY).setStoreFilter(new ItemStack(chocolateBucket())))
            throw new VisualTestException("a bay refused its store filter");
        if (bay(level, dock, MILK_BAY).fill(new FluidStack(milkFluid(), MILK_MB), false) != MILK_MB)
            throw new VisualTestException("the milk bay refused the milk");
        level.setBlockAndUpdate(layout.rackPos(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, inward(layout, TERMINAL)));
        placeStorage(level, layout, EMPTIES, new ItemStack(Items.BUCKET, EMPTY_BUCKETS));
        placeStorage(level, layout, SUGAR_STORE, new ItemStack(Items.SUGAR, STOCK_ITEMS));
        placeStorage(level, layout, COCOA_STORE, new ItemStack(Items.COCOA_BEANS, STOCK_ITEMS));

        // The chocolate machine: station over a pillar, funnel, heated Basin, mixer, pump line from the station's back
        // face into the Basin, the Basin's spout into an Item Drain, a pump from the drain into Fluid Intake C.
        level.setBlockAndUpdate(dock.offset(MAKER_PILLAR), AllBlocks.ANDESITE_CASING.getDefaultState());
        level.setBlockAndUpdate(layout.rackPos(MAKER), WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, inward(layout, MAKER)));
        level.setBlockAndUpdate(layout.rackPos(INTAKE_C), WareworksBlocks.FLUID_INTAKE.getDefaultState()
                .setValue(FluidIntakeBlock.FACING, inward(layout, INTAKE_C)));
        level.setBlockAndUpdate(dock.offset(BURNER), AllBlocks.BLAZE_BURNER.getDefaultState()
                .setValue(BlazeBurnerBlock.HEAT_LEVEL, HeatLevel.SMOULDERING));
        level.setBlockAndUpdate(dock.offset(BASIN), AllBlocks.BASIN.getDefaultState()
                .setValue(BasinBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(dock.offset(FEED_FUNNEL), AllBlocks.BRASS_FUNNEL.getDefaultState()
                .setValue(AbstractDirectionalFunnelBlock.FACING, Direction.SOUTH).setValue(FunnelBlock.EXTRACTING, true));
        level.setBlockAndUpdate(dock.offset(MIXER), AllBlocks.MECHANICAL_MIXER.getDefaultState());
        level.setBlockAndUpdate(dock.offset(MIXER_COG), cog(Direction.Axis.Y));
        level.setBlockAndUpdate(dock.offset(DRAIN), AllBlocks.ITEM_DRAIN.getDefaultState());
        level.setBlockAndUpdate(dock.offset(MAKER_PUMP), pump(Direction.EAST));
        placePipes(level, dock, MAKER_PUMP, MAKER_PIPES, BASIN);
        level.setBlockAndUpdate(dock.offset(PUMP_C), pump(Direction.EAST));
        placePipes(level, dock, PUMP_C, PIPES_C, INTAKE_C_REL);

        // The chocolate press: the station, the Basin under the press, the Input under the Basin's spout, the pumps.
        level.setBlockAndUpdate(dock.offset(PRESS_PILLAR), AllBlocks.ANDESITE_CASING.getDefaultState());
        level.setBlockAndUpdate(layout.rackPos(PRESS_STATION), WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, inward(layout, PRESS_STATION)));
        level.setBlockAndUpdate(layout.rackPos(PRESS_INPUT), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, inward(layout, PRESS_INPUT)));
        level.setBlockAndUpdate(dock.offset(PRESS_BASIN), AllBlocks.BASIN.getDefaultState()
                .setValue(BasinBlock.FACING, Direction.SOUTH));
        level.setBlockAndUpdate(dock.offset(PRESS), AllBlocks.MECHANICAL_PRESS.getDefaultState()
                .setValue(MechanicalPressBlock.HORIZONTAL_FACING, Direction.NORTH));
        level.setBlockAndUpdate(dock.offset(PRESS_PUMP), pump(Direction.WEST));
        placePipes(level, dock, PRESS_PUMP, PRESS_PIPES, PRESS_BASIN);

        // Last, as in cranetank: the pumps start with everything in place.
        level.setBlockAndUpdate(dock.offset(MAKER_PUMP_COG), cog(Direction.Axis.X));
        level.setBlockAndUpdate(dock.offset(COG_C), cog(Direction.Axis.X));
        level.setBlockAndUpdate(dock.offset(PRESS_PUMP_COG), cog(Direction.Axis.X));
    }

    static BlockState pump(Direction facing) {
        return AllBlocks.MECHANICAL_PUMP.getDefaultState().setValue(BlockStateProperties.FACING, facing);
    }

    static BlockState cog(Direction.Axis axis) {
        return AllBlocks.COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS, axis);
    }

    /** A storage location: a chest behind the rack wall holding {@code stock}, a warehouse interface facing it. */
    static void placeStorage(ServerLevel level, BranchLayout layout, RackPosition rack, ItemStack stock) {
        Direction outward = layout.sideDirection(rack.side());
        BlockPos chest = chestOf(layout, rack);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING,
                outward.getOpposite()));
        level.setBlockAndUpdate(layout.rackPos(rack), WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, outward));
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, chest, null);
        if (handler == null)
            throw new VisualTestException("no inventory at " + chest);
        ItemStack rest = ItemHandlerHelper.insertItem(handler, stock.copy(), false);
        if (!rest.isEmpty())
            throw new VisualTestException("the chest at " + chest + " refused " + rest);
    }

    /**
     * The pipes from {@code from} to {@code to}, each with exactly the two connections of its path: a pipe placed beside
     * one neighbour keeps an open end that pours the fluid away (see fluidpattern).
     */
    static void placePipes(ServerLevel level, BlockPos dock, BlockPos from, List<BlockPos> pipes, BlockPos to) {
        BlockPos previous = from;
        for (int i = 0; i < pipes.size(); i++) {
            BlockPos pipe = pipes.get(i);
            BlockPos next = i + 1 < pipes.size() ? pipes.get(i + 1) : to;
            BlockState state = AllBlocks.FLUID_PIPE.getDefaultState();
            for (Direction side : Direction.values())
                state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), false);
            state = state.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(towards(pipe, previous)), true)
                    .setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(towards(pipe, next)), true);
            level.setBlock(dock.offset(pipe), state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            previous = pipe;
        }
    }

    private static Direction towards(BlockPos from, BlockPos to) {
        Direction direction = Direction.fromDelta(to.getX() - from.getX(), to.getY() - from.getY(),
                to.getZ() - from.getZ());
        if (direction == null)
            throw new VisualTestException(to + " is not next to " + from);
        return direction;
    }

    private static void requireAt(BlockPos actual, BlockPos expected, String what) {
        if (!actual.equals(expected))
            throw new VisualTestException(what + " would stand at " + actual + ", the machine expects " + expected);
    }

    /** Whether the warehouse knows every member of the hall and its stock. */
    static boolean ready(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos dock = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (controller == null || crane == null)
            return false;
        return controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked()
                && controller.inputStations().size() == 1 && controller.productionStations().size() == 2
                && controller.fluidInputStations().size() == 1 && controller.countOf(bucket()) == EMPTY_BUCKETS
                && controller.countOf(ItemKey.of(Items.SUGAR)) == STOCK_ITEMS
                && controller.countOf(ItemKey.of(Items.COCOA_BEANS)) == STOCK_ITEMS
                && controller.fluidStockIndex().count(milk()) == MILK_MB;
    }

    // --- censuses ----------------------------------------------------------------------------------------------------

    /** The items of the scene, with what the two Basins made and have not dropped yet (a buffer no capability shows). */
    static java.util.Map<ItemKey, Long> items(ServerLevel level, BlockPos dock, AABB censusBox) {
        List<ItemStack> overflow = new ArrayList<>();
        for (BlockPos basin : List.of(BASIN, PRESS_BASIN))
            if (level.getBlockEntity(dock.offset(basin)) instanceof BasinBlockEntity found)
                for (Tag tag : found.saveWithoutMetadata(level.registryAccess()).getList("Overflow",
                        Tag.TAG_COMPOUND))
                    overflow.add(ItemStack.parseOptional(level.registryAccess(), (CompoundTag) tag));
        return SceneItemCensus.plusAll(SceneItemCensus.take(level, censusBox), overflow);
    }

    /** What the mixer's Basin poured out and its spout still holds: Create keeps it in a buffer no capability shows. */
    static long overflowChocolate(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(BASIN)) instanceof BasinBlockEntity basin))
            throw new VisualTestException("the Basin is gone");
        long total = 0;
        for (Tag tag : basin.saveWithoutMetadata(level.registryAccess()).getList("FluidOverflow", Tag.TAG_COMPOUND)) {
            FluidStack stack = FluidStack.parseOptional(level.registryAccess(), (CompoundTag) tag);
            if (stack.isEmpty())
                continue;
            if (!FluidKey.of(stack).equals(chocolate()))
                throw new VisualTestException("the Basin's spout holds " + stack.getAmount() + " mB of "
                        + FluidKey.of(stack));
            total += stack.getAmount();
        }
        return total;
    }

    // --- positions, keys and block entities ------------------------------------------------------------------------

    /** Milk, looked up late: Create enables NeoForge's milk fluid while the mod is constructed. */
    static Fluid milkFluid() {
        return NeoForgeMod.MILK.get();
    }

    static FluidKey milk() {
        return FluidKey.of(milkFluid());
    }

    static String milkId() {
        return PatternFluids.idOf(milkFluid());
    }

    static Fluid chocolateFluid() {
        return AllFluids.CHOCOLATE.get().getSource();
    }

    static FluidKey chocolate() {
        return FluidKey.of(chocolateFluid());
    }

    static Item chocolateBucket() {
        return chocolateFluid().getBucket();
    }

    static ItemKey chocolateBucketKey() {
        return ItemKey.of(chocolateBucket());
    }

    static ItemKey bucket() {
        return ItemKey.of(Items.BUCKET);
    }

    static ItemKey bar() {
        return ItemKey.of(AllItems.BAR_OF_CHOCOLATE.get());
    }

    static BranchLayout layout(BlockPos dock) {
        return BranchLayout.of(dock, AISLE, AisleGeometry.of(RAILS, StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT));
    }

    static Direction inward(BranchLayout layout, RackPosition rack) {
        return layout.sideDirection(rack.side()).getOpposite();
    }

    static BlockPos chestOf(BranchLayout layout, RackPosition rack) {
        return layout.rackPos(rack).relative(layout.sideDirection(rack.side()));
    }

    static WarehouseControllerBlockEntity controller(ServerLevel level, BlockPos dock) {
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                dock.relative(AISLE.getOpposite()));
        if (controller == null)
            throw new VisualTestException("the controller of the aisle is missing");
        return controller;
    }

    static StackerCraneBlockEntity crane(ServerLevel level, BlockPos dock) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, dock);
        if (crane == null)
            throw new VisualTestException("the dock is missing");
        return crane;
    }

    static WarehouseProductionBlockEntity station(ServerLevel level, BlockPos dock, BlockPos relative) {
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION.getNullable(level,
                dock.offset(relative));
        if (station == null)
            throw new VisualTestException("the production station at " + relative + " is missing");
        return station;
    }

    static WarehouseProductionBlockEntity maker(ServerLevel level, BlockPos dock) {
        return station(level, dock, MAKER_REL);
    }

    /** The chocolate station as the client knows it. */
    static WarehouseProductionBlockEntity clientMaker(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(context.origin().offset(MAKER_REL))
                instanceof WarehouseProductionBlockEntity station))
            throw new VisualTestException("the client has no chocolate station");
        return station;
    }

    static WarehouseTerminalBlockEntity terminal(ServerLevel level, BlockPos dock) {
        WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(level,
                layout(dock).rackPos(TERMINAL));
        if (terminal == null)
            throw new VisualTestException("the terminal is missing");
        return terminal;
    }

    static FluidBayBlockEntity bay(ServerLevel level, BlockPos dock, RackPosition rack) {
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(level, layout(dock).rackPos(rack));
        if (bay == null)
            throw new VisualTestException("the fluid bay at " + rack + " is missing");
        return bay;
    }

    static FluidIntakeBlockEntity intake(ServerLevel level, BlockPos dock) {
        FluidIntakeBlockEntity intake = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(level,
                dock.offset(INTAKE_C_REL));
        if (intake == null)
            throw new VisualTestException("the fluid intake is missing");
        return intake;
    }

    static BlazeBurnerBlockEntity burner(ServerLevel level, BlockPos dock) {
        if (!(level.getBlockEntity(dock.offset(BURNER)) instanceof BlazeBurnerBlockEntity burner))
            throw new VisualTestException("the Blaze Burner is missing");
        return burner;
    }

    static HeatLevel heat(ServerLevel level, BlockPos dock) {
        BlockState state = level.getBlockState(dock.offset(BURNER));
        if (!state.hasProperty(BlazeBurnerBlock.HEAT_LEVEL))
            throw new VisualTestException("the Blaze Burner is gone: " + state);
        return state.getValue(BlazeBurnerBlock.HEAT_LEVEL);
    }

    static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos pos) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, pos);
        if (motor == null)
            throw new VisualTestException("the creative motor at " + pos + " is missing");
        return motor;
    }
}
