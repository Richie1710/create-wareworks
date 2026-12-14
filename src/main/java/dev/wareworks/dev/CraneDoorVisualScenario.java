package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour;
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollValueBehaviour;

import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.CraneDoorBlockEntity;
import dev.wareworks.content.crane.CraneDoorSillBlock;
import dev.wareworks.content.crane.CranePauseReason;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseInputBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.address.NetworkGeometry;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.cranedoor.CraneDoorStack;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "cranedoor" (issue #64, design §5.3, §6.3): the crane door as it is drawn, closed, opening, open with a
 * crane, beside a resting crane, from both directions, for two cranes, tall, beside a parallel aisle and on a dock,
 * with and without Flywheel; a real trip through the door; a sill swap ahead of a running crane; a save, quit and
 * rejoin with the crane standing in the door; and a stack split by breaking its blocks.
 * <p>
 * <b>Build</b> (origin = crane 1's dock, every position relative to it). Aisle A runs east along {@code z = 0}: the
 * controller at {@code x = -1}, dock 1 (mast 4), rails {@code x 1..12} with a sill at {@code x 6} and four door parts
 * on it (5 high), a stone wall across the aisle at {@code x 6} around the door, crane 2's member dock at {@code x 13}
 * facing back, an input at position 2 and a rack (interface and chest) at position 9 on the north side, so a stored
 * stack crosses the door. Aisle B runs parallel along {@code z = 2} with its own controller and dock (mast 6), rails
 * {@code x 1..10}, a 7-high door at {@code x 4} between stone walls (the tall door) and another 7-high door at
 * {@code x 8}, which crane 1 passes in aisle A two blocks beside it ({@code parallel}). Three door parts stand directly
 * on dock B (the owner's ruling of 2026-11-27: a dock below counts like a rail), so they open for crane B at home.
 * Creative motors turn all three docks at {@value #MOTOR_RPM} RPM.
 * <p>
 * <b>The independent check</b> ({@link FrameWatch}): on <b>every rendered frame</b>, between the entity and block
 * entity stages of the level renderer, every door block's draw record is cleared, and after the block entities are
 * drawn each stack's lead must have drawn at most once and every other door block never. For each drawn frame the
 * scenario computes what the fixed rule requires on its own, from the docks it built ({@code level.getBlockEntity},
 * never the door code's {@code ClientDockIndex}), each crane's drawn position ({@code renderOffset} at the partial tick
 * the frame was drawn at), the mast heights it set and the stacks it placed; a frame drawn less open than that, or with
 * another {@code required} than the door computed, fails the run. Every lead over a rail must also have been drawn
 * fully open at least once while a crane stood in its cell, or the check never ran for it.
 * <p>
 * Each check logs {@code cranedoor: CHECK PASS|FAIL <what> (<numbers>)}; the run fails at the end if any failed and
 * ends with {@code cranedoor: ALL CHECKS PASSED}.
 */
public final class CraneDoorVisualScenario implements VisualScenario {
    public static final String NAME = "cranedoor";
    private static final String TAG = "cranedoor: ";
    private static final String WORLD_FOLDER = "wareworks_visual_cranedoor";
    private static final long RUN_TIMEOUT_MILLIS = 8L * 60L * 1000L;

    // --- geometry, relative to dock 1 ----------------------------------------------------------------------------
    private static final BlockPos DOCK_1 = BlockPos.ZERO;
    /** Water in crane 1's Crane Fluid Tank (issue #70). */
    private static final int TANK_1_MB = 1000;
    private static final int RAILS_A = 12;
    private static final BlockPos DOCK_2 = new BlockPos(RAILS_A + 1, 0, 0);
    private static final BlockPos CONTROLLER_A = new BlockPos(-1, 0, 0);
    private static final int DOOR_A_X = 6;
    private static final int DOOR_A_PARTS = 4;
    private static final BlockPos INPUT = new BlockPos(2, 0, -1);
    private static final BlockPos RACK = new BlockPos(9, 0, -1);
    private static final BlockPos RACK_CHEST = new BlockPos(9, 0, -2);
    /** The plain rail of aisle A the player swaps for a sill ahead of the running crane, in its path to the rack. */
    private static final BlockPos SWAP = new BlockPos(4, 0, 0);
    private static final int AISLE_B_Z = 2;
    private static final BlockPos DOCK_B = new BlockPos(0, 0, AISLE_B_Z);
    private static final BlockPos CONTROLLER_B = new BlockPos(-1, 0, AISLE_B_Z);
    private static final int RAILS_B = 10;
    private static final int DOOR_B_TALL_X = 4;
    private static final int DOOR_B_PARALLEL_X = 8;
    private static final int DOOR_B_PARTS = 6;
    private static final int DOCK_STACK_PARTS = 3;
    private static final int MAST_A = StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT;
    private static final int MAST_B = 6;
    private static final int MOTOR_RPM = 64;
    private static final int CLEAR_X_MIN = -5;
    private static final int CLEAR_X_MAX = 18;
    private static final int CLEAR_Z_MIN = -6;
    private static final int CLEAR_Z_MAX = 9;
    private static final int CLEAR_HEIGHT = 11;
    private static final int FLY_HEIGHT = 12;
    private static final int STACK = 64;

    /** The three docks the scenario built and the mast heights it gave them. */
    private record KnownDock(String name, BlockPos pos, int mast) {
    }

    private static final List<KnownDock> DOCKS = List.of(new KnownDock("crane 1", DOCK_1, MAST_A),
            new KnownDock("crane 2", DOCK_2, MAST_A), new KnownDock("crane B", DOCK_B, MAST_B));

    /**
     * A stack as the scenario placed it: its lead (relative), its height in cells, whether a rail lies below it and so
     * whether it may open at all. Every door here crosses the X axis.
     */
    private record ExpectedStack(String label, BlockPos lead, int height, boolean railBelow) {
    }

    /** What the fixed rule requires of a stack in one frame, and whether a crane stands in its cell. */
    private record Rule(double required, boolean craneInCell) {
    }

    private static final ExpectedStack STACK_A = new ExpectedStack("A6", new BlockPos(DOOR_A_X, 0, 0),
            DOOR_A_PARTS + 1, true);
    private static final ExpectedStack STACK_B_TALL = new ExpectedStack("B4", new BlockPos(DOOR_B_TALL_X, 0, AISLE_B_Z),
            DOOR_B_PARTS + 1, true);
    private static final ExpectedStack STACK_B_PARALLEL = new ExpectedStack("B8",
            new BlockPos(DOOR_B_PARALLEL_X, 0, AISLE_B_Z), DOOR_B_PARTS + 1, true);
    private static final ExpectedStack STACK_ON_DOCK = new ExpectedStack("dock-B", DOCK_B.above(), DOCK_STACK_PARTS,
            true);
    private static final ExpectedStack STACK_SWAPPED = new ExpectedStack("A4", SWAP, 1, true);
    private static final ExpectedStack SPLIT_NO_SILL = new ExpectedStack("A6-no-sill", new BlockPos(DOOR_A_X, 1, 0),
            DOOR_A_PARTS, false);
    private static final ExpectedStack SPLIT_OVER_RAIL = new ExpectedStack("A6-over-rail", new BlockPos(DOOR_A_X, 1, 0),
            DOOR_A_PARTS, true);
    private static final ExpectedStack SPLIT_LOW = new ExpectedStack("A6-low", new BlockPos(DOOR_A_X, 1, 0), 1, true);
    private static final ExpectedStack SPLIT_UPPER = new ExpectedStack("A6-upper", new BlockPos(DOOR_A_X, 3, 0), 2,
            true);

    // --- timing ----------------------------------------------------------------------------------------------------
    private static final int SCENE_READY_TIMEOUT_TICKS = 900;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    /** Longer than the door's close animation (12 ticks): afterwards a door no crane needs is drawn closed. */
    private static final int SETTLE_DOOR_TICKS = 24;
    private static final int RESCAN_TICKS = 10;
    private static final int WINDOW_TICKS = 4;
    private static final int OPENING_TIMEOUT_TICKS = 200;
    private static final int TRIP_TIMEOUT_TICKS = 2400;
    /** The idle delay before a crane drives home (default 200 ticks) plus the drive. */
    private static final int PARKED_TIMEOUT_TICKS = 2400;
    private static final int REJOIN_TIMEOUT_TICKS = 600;
    private static final int SWAP_TIMEOUT_TICKS = 80;
    /** Where the swap click is made: as soon as crane 1 carries away from the input, so the sill lands ahead of it. */
    private static final double SWAP_TRIGGER_X = 2.0;
    /** The stop window of the rejoin trip: the crane stops at most two ticks (1/3 block) after it. */
    private static final double STOP_FROM_X = DOOR_A_X - 0.55;
    private static final double STOP_TO_X = DOOR_A_X + 0.1;
    private static final double TOLERANCE = 1e-9;
    /**
     * The fixed rule, written out here rather than read from the door code: within one block, with 1e-6 of
     * rounding.
     */
    private static final double RULE_DISTANCE = 1.0;
    private static final double RULE_EPSILON = 1e-6;
    /** Half the width of a door's line across its travel axis. */
    private static final double LINE_HALF_WIDTH = 0.5;

    // --- cameras (relative to dock 1's lower corner) ----------------------------------------------------------------
    private static final CameraView WEST = CameraView.of("west", 2.0, 3.0, -2.2, 6.0, 2.0, 0.5);
    private static final CameraView EAST = CameraView.of("east", 11.0, 3.0, -2.2, 7.0, 2.0, 0.5);
    private static final CameraView FAR = CameraView.of("far", -6.0, 7.5, -9.0, 6.5, 2.0, 1.0);
    /** Inside aisle A west of the door, looking up at the door's top edge: the lip and the mast cap. */
    private static final CameraView LIP = CameraView.of("lip", 4.3, 4.2, 0.5, 6.0, 4.85, 0.5);
    private static final CameraView TALL = CameraView.of("tall", 1.0, 5.5, 4.6, 4.0, 3.5, 2.5);
    private static final CameraView PARALLEL = CameraView.of("parallel", 5.0, 6.5, 7.0, 8.5, 2.0, 1.0);
    private static final CameraView ON_DOCK = CameraView.of("dock", -3.5, 4.5, 5.5, 0.5, 2.0, 2.5);
    private static final CameraView SWAP_VIEW = CameraView.of("swapped", 0.5, 4.0, -3.0, 4.5, 0.5, 0.5);

    private static final List<String> DOOR_SOUNDS = List.of("create:frogport_open", "create:frogport_close");

    // --- goggles: what the door's goggles say, in English and German ------------------------------------------------
    private static final String ENGLISH = "en_us";
    private static final String GERMAN = "de_de";
    private static final int LANGUAGE_TIMEOUT_TICKS = 600;
    private static final int LANGUAGE_SETTLE_TICKS = 10;
    /** A rail joined to the swapped sill A4 from the north for the branch hint, removed again afterwards. */
    private static final BlockPos BRANCH = SWAP.north();
    private static final BlockPos GOGGLE_DOOR_A = new BlockPos(DOOR_A_X, 2, 0);
    private static final BlockPos GOGGLE_B_TALL = new BlockPos(DOOR_B_TALL_X, 3, AISLE_B_Z);
    private static final BlockPos GOGGLE_ON_DOCK = DOCK_B.above(2);
    private static final CameraView GOGGLE_A_VIEW = CameraView.of("goggles-door-a", 3.8, 3.0, 0.5, 6.5, 2.4, 0.5);
    private static final CameraView GOGGLE_SWAP_VIEW = CameraView.of("goggles-a4", 4.5, 2.4, -2.6, 4.5, 0.5, 0.5);
    private static final CameraView GOGGLE_B_TALL_VIEW = CameraView.of("goggles-b4", 1.8, 3.4, 2.5, 4.5, 3.4, 2.5);
    private static final CameraView GOGGLE_DOCK_VIEW = CameraView.of("goggles-dock", 2.8, 2.5, 2.5, 0.5, 2.5, 2.5);

    // --- run state ---------------------------------------------------------------------------------------------------
    private final List<String> failures = new ArrayList<>();
    private int passedChecks;
    private final FrameWatch watch = new FrameWatch();
    /** The network each client dock had from the server before the first shown pose (client thread). */
    private final Map<StackerCraneBlockEntity, NetworkGeometry> networks = new IdentityHashMap<>();
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    private volatile Map<ItemKey, Long> expectedCensus = Map.of();
    /** Crane 1's aisle length with the whole of aisle A connected, read once the scene is ready. */
    private volatile int aisleALength = -1;
    // the swap watch (server thread)
    @Nullable
    private ServerTickWatch swapWatch;
    @Nullable
    private UUID swapJob;
    @Nullable
    private RackPosition swapTarget;
    private volatile String swapLanded = "";
    private ControllerStatus lastStatus = ControllerStatus.READY;
    private volatile String stopAt = "";
    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, LANGUAGE_SETTLE_TICKS);

    @Override
    public String name() {
        return NAME;
    }

    /** Its own throw-away world: a creative player (it clicks once, with the sill) with no reach between the clicks. */
    @Override
    public VisualWorldProfile worldProfile() {
        return new VisualWorldProfile(WORLD_FOLDER, WORLD_FOLDER, GameType.CREATIVE, true);
    }

    // =================================================================================================================
    // setup
    // =================================================================================================================

    @Override
    public void setup(VisualScript script) {
        script.client(TAG + "give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, NAME + " run"))
                .server(TAG + "clear the area and place the creative motors", this::placeMotors)
                .server(TAG + "build aisles A and B, the doors, the walls, the input and the rack", this::build)
                .server(TAG + "dock B's mast to " + MAST_B, this::setMastB)
                // Issue #65: a fitted beacon changes no door; crane 1 carries one through door A's shots.
                .server(TAG + "fit an undyed Crane Beacon to crane 1", (server, context) ->
                        dock(server.overworld(), context.origin().offset(DOCK_1))
                                .setBeacon(WareworksItems.CRANE_BEACON.asStack()))
                // Issue #70: a Crane Fluid Tank changes no door either (the tank lies within the drive cog's length);
                // crane 1 carries one with 1000 mB of water through every door shot and the per-frame door check.
                .server(TAG + "fit a Crane Fluid Tank with 1000 mB of water to crane 1", (server, context) -> {
                    StackerCraneBlockEntity one = dock(server.overworld(), context.origin().offset(DOCK_1));
                    one.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    one.setTankContent(Optional.of(FluidKey.of(Fluids.WATER)), TANK_1_MB);
                })
                .serverUntil(TAG + "wait until both warehouses are ready", this::sceneReady, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "lift the player into the air", this::liftPlayer)
                .server(TAG + "the player wears Engineer's Goggles", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    player.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack());
                    player.inventoryMenu.broadcastChanges();
                });
        fly(script);
        script.until(TAG + "wait until the client has every dock and door", this::clientReady,
                SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "run the three creative motors at " + MOTOR_RPM + " RPM",
                        (server, context) -> setMotors(server, context, MOTOR_RPM))
                .client(TAG + "start the per-frame check of every door", context -> watch.start(context,
                        List.of(STACK_A, STACK_B_TALL, STACK_B_PARALLEL, STACK_ON_DOCK)))
                .waitTicks(RESCAN_TICKS)
                .client(TAG + "CHECK the stacks as the door code reads them", this::checkStacks);
    }

    private void placeMotors(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!level.isLoaded(new BlockPos(0, level.getMinBuildHeight(), 0)))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos origin = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(origin);
        censusBox = AABB.encapsulatingFullBlocks(origin.offset(-2, -1, -3), origin.offset(RAILS_A + 2, 8, 4))
                .inflate(1.0);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(CLEAR_X_MIN, 0, CLEAR_Z_MIN),
                origin.offset(CLEAR_X_MAX, CLEAR_HEIGHT, CLEAR_Z_MAX)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        for (KnownDock dock : DOCKS)
            level.setBlockAndUpdate(origin.offset(dock.pos()).below(),
                    AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP));
    }

    private void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos o = context.origin();
        for (KnownDock dock : DOCKS)
            motor(level, o.offset(dock.pos()).below()).generatedSpeed.setValue(0);

        // Aisle A: controller, dock 1, rails with the sill, crane 2's dock facing back.
        set(level, o.offset(CONTROLLER_A), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.EAST));
        set(level, o.offset(DOCK_1), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.EAST));
        for (int x = 1; x <= RAILS_A; x++)
            if (x != DOOR_A_X)
                set(level, o.offset(x, 0, 0), WarehouseRailBlock.along(Direction.Axis.X));
        placeDoor(level, o.offset(STACK_A.lead()), DOOR_A_PARTS);
        set(level, o.offset(DOCK_2), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.WEST));
        // The wall across aisle A around the door: north of it, south of it and above it.
        for (int y = 0; y <= DOOR_A_PARTS + 1; y++)
            for (int z : new int[] {-2, -1, 1})
                set(level, o.offset(DOOR_A_X, y, z), Blocks.STONE.defaultBlockState());
        set(level, o.offset(DOOR_A_X, DOOR_A_PARTS + 1, 0), Blocks.STONE.defaultBlockState());
        set(level, o.offset(INPUT), WareworksBlocks.WAREHOUSE_INPUT.getDefaultState()
                .setValue(WarehouseInputBlock.FACING, Direction.SOUTH));
        set(level, o.offset(RACK_CHEST), Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        set(level, o.offset(RACK), WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, Direction.NORTH));

        // Aisle B: its own controller and dock, the tall door between walls, the door beside aisle A's position 8.
        set(level, o.offset(CONTROLLER_B), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.EAST));
        set(level, o.offset(DOCK_B), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.EAST));
        for (int x = 1; x <= RAILS_B; x++)
            if (x != DOOR_B_TALL_X && x != DOOR_B_PARALLEL_X)
                set(level, o.offset(x, 0, AISLE_B_Z), WarehouseRailBlock.along(Direction.Axis.X));
        placeDoor(level, o.offset(STACK_B_TALL.lead()), DOOR_B_PARTS);
        placeDoor(level, o.offset(STACK_B_PARALLEL.lead()), DOOR_B_PARTS);
        for (int y = 0; y <= DOOR_B_PARTS + 1; y++)
            for (int z : new int[] {AISLE_B_Z - 1, AISLE_B_Z + 1})
                set(level, o.offset(DOOR_B_TALL_X, y, z), Blocks.STONE.defaultBlockState());
        set(level, o.offset(DOOR_B_TALL_X, DOOR_B_PARTS + 1, AISLE_B_Z), Blocks.STONE.defaultBlockState());
        // Door parts straight on dock B, as a schematic or /setblock can leave them (owner's ruling 2026-11-27).
        for (int y = 1; y <= DOCK_STACK_PARTS; y++)
            set(level, o.offset(DOCK_B).above(y), part());
        LOGGER.info(PREFIX + TAG
                + "built at {}: aisle A x 1..{} (sill {}, {} parts), crane 2's dock {}, input {}, rack {};"
                        + " aisle B z {} x 1..{} (doors at {} and {}, {} parts each), {} parts on dock B", o, RAILS_A,
                DOOR_A_X, DOOR_A_PARTS, DOCK_2, INPUT, RACK, AISLE_B_Z, RAILS_B, DOOR_B_TALL_X, DOOR_B_PARALLEL_X,
                DOOR_B_PARTS, DOCK_STACK_PARTS);
    }

    private static void placeDoor(ServerLevel level, BlockPos sill, int parts) {
        set(level, sill, WareworksBlocks.CRANE_DOOR_SILL.getDefaultState().setValue(WarehouseRailBlock.AXIS,
                Direction.Axis.X));
        for (int y = 1; y <= parts; y++)
            set(level, sill.above(y), part());
    }

    private static BlockState part() {
        return WareworksBlocks.CRANE_DOOR.getDefaultState().setValue(CraneDoorBlock.AXIS, Direction.Axis.X);
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
    }

    private void setMastB(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity dock = dock(server.overworld(), context.origin().offset(DOCK_B));
        ScrollValueBehaviour mast = BlockEntityBehaviour.get(dock, ScrollValueBehaviour.TYPE);
        if (mast == null)
            throw new VisualTestException("dock B has no mast height value box");
        mast.setValue(MAST_B);
    }

    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos o = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                o.offset(CONTROLLER_A));
        StackerCraneBlockEntity one = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, o.offset(DOCK_1));
        StackerCraneBlockEntity two = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, o.offset(DOCK_2));
        StackerCraneBlockEntity b = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, o.offset(DOCK_B));
        if (controller == null || one == null || two == null || b == null)
            return false;
        boolean ready = controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && controller.craneCount() == 2 && two.isMember()
                && two.isControllerLinked() && controller.storageLocations().size() == 1
                && controller.inputStations().size() == 1 && b.aisleLength() == RAILS_B && b.mastHeight() == MAST_B
                && one.mastHeight() == MAST_A && two.mastHeight() == MAST_A;
        if (ready) {
            aisleALength = one.aisleLength();
            LOGGER.info(PREFIX + TAG
                    + "warehouse A ready: {} cranes, crane 1's aisle {} long; crane B's aisle {} long, "
                    + "mast {}", controller.craneCount(), aisleALength, b.aisleLength(), b.mastHeight());
        }
        return ready;
    }

    private boolean clientReady(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null || aisleALength < 0)
            return false;
        BlockPos o = context.origin();
        if (!(level.getBlockEntity(o.offset(DOCK_1)) instanceof StackerCraneBlockEntity one)
                || !(level.getBlockEntity(o.offset(DOCK_2)) instanceof StackerCraneBlockEntity two)
                || !(level.getBlockEntity(o.offset(DOCK_B)) instanceof StackerCraneBlockEntity b))
            return false;
        if (one.aisleLength() != aisleALength || !two.isMember() || b.mastHeight() != MAST_B
                || b.aisleLength() != RAILS_B || one.beacon().isEmpty())
            return false;
        for (BlockPos cell : doorCells())
            if (!(level.getBlockEntity(o.offset(cell)) instanceof CraneDoorBlockEntity))
                return false;
        return true;
    }

    /** Every door block cell the scenario ever places. */
    private static List<BlockPos> doorCells() {
        List<BlockPos> cells = new ArrayList<>();
        for (int y = 0; y <= DOOR_A_PARTS; y++)
            cells.add(new BlockPos(DOOR_A_X, y, 0));
        for (int y = 0; y <= DOOR_B_PARTS; y++) {
            cells.add(new BlockPos(DOOR_B_TALL_X, y, AISLE_B_Z));
            cells.add(new BlockPos(DOOR_B_PARALLEL_X, y, AISLE_B_Z));
        }
        for (int y = 1; y <= DOCK_STACK_PARTS; y++)
            cells.add(DOCK_B.above(y));
        return cells;
    }

    private void checkStacks(VisualContext context) {
        watch.check();
        ClientLevel level = level(context);
        StringBuilder numbers = new StringBuilder();
        boolean ok = true;
        for (ExpectedStack stack : watch.expected()) {
            CraneDoorBlockEntity lead = door(context, stack.lead());
            boolean match = lead.isLead() && lead.stackHeight() == stack.height()
                    && lead.railBelow() == stack.railBelow();
            ok &= match;
            numbers.append(String.format(Locale.ROOT, "%s lead=%s height=%d railBelow=%s; ", stack.label(),
                    lead.isLead(), lead.stackHeight(), lead.railBelow()));
            for (int y = 1; y < stack.height(); y++) {
                if (level.getBlockEntity(context.origin().offset(stack.lead().above(y))) instanceof CraneDoorBlockEntity
                        part && part.isLead()) {
                    ok = false;
                    numbers.append("part ").append(stack.lead().above(y)).append(" also leads; ");
                }
            }
        }
        check(ok, "every stack is led by its lowest block with the height and rail the scenario built",
                numbers.toString());
    }

    // =================================================================================================================
    // passes
    // =================================================================================================================

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        fly(script);
        script.serverUntil(TAG + "wait until all three cranes are parked", this::parked, PARKED_TIMEOUT_TICKS);
        poses(script);
        if (pass == VisualPass.FLYWHEEL) {
            swapTrip(script);
            rejoinTrip(script);
            goggleShots(script);
            script.client(TAG + "CHECK the door was heard", this::checkSounds);
            return;
        }
        stackSplit(script);
        script.client(TAG + "verdict", this::verdict);
    }

    /** The client's crane 1. */
    private static StackerCraneBlockEntity craneOne(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level != null && level.getBlockEntity(context.origin().offset(DOCK_1)) instanceof StackerCraneBlockEntity one)
            return one;
        throw new VisualTestException("no client crane 1");
    }

    @Override
    public String status(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return "no level";
        StringBuilder status = new StringBuilder();
        for (KnownDock dock : DOCKS) {
            if (level.getBlockEntity(context.origin().offset(dock.pos())) instanceof StackerCraneBlockEntity crane) {
                Vec3 offset = crane.renderOffset(1.0F);
                status.append(String.format(Locale.ROOT, "%s x=%.2f y=%.2f phase=%s ", dock.name().replace(' ', '-'),
                        dock.pos().getX() + offset.x, crane.craneState().pose().y(), crane.craneState().phase()));
            }
        }
        for (ExpectedStack stack : watch.expected()) {
            Double shown = watch.lastDisplayed(stack.label());
            status.append(String.format(Locale.ROOT, "%s=%s ", stack.label(),
                    shown == null ? "-" : String.format(Locale.ROOT, "%.2f", shown)));
        }
        return status.toString().trim();
    }

    // --- frozen client poses -----------------------------------------------------------------------------------------

    private void poses(VisualScript script) {
        script.client(TAG + "remember each client dock's network", context -> networks.clear());
        // closed: no crane near the door
        script.client(TAG + "all cranes at home", this::allHome).waitTicks(SETTLE_DOOR_TICKS).freeze(true).camera(WEST);
        window(script);
        script.client(TAG + "CHECK closed", context -> checkShown(context, STACK_A, 0.0, 0.0, "closed: no crane near"));
        script.shot("cranedoor-closed-west").camera(EAST).shot("cranedoor-closed-east").camera(FAR)
                .shot("cranedoor-closed-far");

        // opening: crane 1 drives towards the door from the west; frozen as soon as the door starts to roll up
        script.camera(WEST).freeze(false)
                .client(TAG + "crane 1 drives from position 1 towards the rack",
                        context -> show(context, DOCK_1, 1.0, 0.0, 9.0, CranePhase.TRAVEL_TO_TARGET))
                .until(TAG + "wait until door A starts to roll up for crane 1 (then hold the client still)",
                        context -> startedOpening(context, STACK_A), OPENING_TIMEOUT_TICKS)
                .freeze(true);
        window(script);
        script.client(TAG + "CHECK opening from the west", context -> checkOpening(context, DOCK_1, -1));
        script.shot("cranedoor-opening");

        // beside: crane 1 at rest on the neighbour cell
        script.client(TAG + "crane 1 at rest beside the door", context -> rest(context, DOCK_1, DOOR_A_X - 1, 0.0));
        window(script);
        script.client(TAG + "CHECK beside", context -> checkShown(context, STACK_A, 1.0, 1.0,
                "beside: a crane at rest on the neighbour cell"));
        script.shot("cranedoor-beside");

        // open: crane 1 in the door cell, low and high
        script.client(TAG + "crane 1 in the door, level 0", context -> rest(context, DOCK_1, DOOR_A_X, 0.0));
        window(script);
        script.client(TAG + "CHECK open low", context -> checkShown(context, STACK_A, 1.0, 1.0,
                "open: crane in the door, level 0"));
        script.shot("cranedoor-open-low");
        script.client(TAG + "crane 1 in the door, level 3", context -> {
            rest(context, DOCK_1, DOOR_A_X, 3.0);
            craneOne(context).resetDrawn();
        });
        window(script);
        script.client(TAG + "CHECK open high", context -> checkShown(context, STACK_A, 1.0, 1.0,
                "open: crane in the door, level 3"));
        script.client(TAG + "CHECK crane 1 drew its tank in the door", context -> {
            StackerCraneBlockEntity one = craneOne(context);
            StackerCraneBlockEntity.DrawnTank drawn = one.lastDrawnTank();
            one.stopDrawn();
            check(drawn != null && drawn.drawn() && FluidKey.of(Fluids.WATER).equals(drawn.fluid())
                            && drawn.shownMb() == TANK_1_MB,
                    "open: the tank crane in the door drew its tank with 1000 mB of water", "drawn " + drawn);
        });
        script.shot("cranedoor-open-high").camera(LIP).shot("cranedoor-open-lip");

        // other side: crane 2 comes from the east
        script.camera(EAST).client(TAG + "cranes 1 and 2 at home", this::allHome).freeze(false)
                .waitTicks(SETTLE_DOOR_TICKS)
                .client(TAG + "crane 2 drives from position 12 towards the door",
                        context -> show(context, DOCK_2, RAILS_A, 0.0, DOOR_A_X + 1, CranePhase.TRAVEL_TO_TARGET))
                .until(TAG + "wait until door A starts to roll up for crane 2 (then hold the client still)",
                        context -> startedOpening(context, STACK_A), OPENING_TIMEOUT_TICKS)
                .freeze(true);
        window(script);
        script.client(TAG + "CHECK opening from the east", context -> checkOpening(context, DOCK_2, 1));
        script.shot("cranedoor-other-side");

        // two: both cranes on the neighbour cells
        script.client(TAG + "crane 1 west and crane 2 east of the door", context -> {
            rest(context, DOCK_1, DOOR_A_X - 1, 0.0);
            rest(context, DOCK_2, DOOR_A_X + 1, 0.0);
        }).camera(WEST);
        window(script);
        script.client(TAG + "CHECK two", context -> checkShown(context, STACK_A, 1.0, 1.0,
                "two cranes on both neighbour cells"));
        script.shot("cranedoor-two");

        // tall: crane B (mast 6) at the top of the 7-high door
        script.client(TAG + "cranes 1 and 2 home, crane B at the top of the tall door", context -> {
            allHome(context);
            rest(context, DOCK_B, DOOR_B_TALL_X, MAST_B - 1.0);
        }).camera(TALL);
        window(script);
        script.client(TAG + "CHECK tall", context -> checkShown(context, STACK_B_TALL, 1.0, 1.0,
                "tall: crane B (mast 6) at level 5 in the 7-high door"));
        script.shot("cranedoor-tall");

        // parallel: crane 1 in aisle A beside door B8; B8 stays closed
        script.client(TAG + "crane B home, crane 1 beside door B8 in aisle A", context -> {
            allHome(context);
            rest(context, DOCK_1, DOOR_B_PARALLEL_X, 0.0);
        }).freeze(false).waitTicks(SETTLE_DOOR_TICKS).freeze(true).camera(PARALLEL);
        window(script);
        script.client(TAG + "CHECK parallel", context -> checkShown(context, STACK_B_PARALLEL, 0.0, 0.0,
                "parallel: crane 1 on aisle A two blocks beside door B8"));
        script.shot("cranedoor-parallel");

        // B8 for its own crane
        script.client(TAG + "crane B in door B8", context -> rest(context, DOCK_B, DOOR_B_PARALLEL_X, 0.0));
        window(script);
        script.client(TAG + "CHECK B8 for crane B", context -> checkShown(context, STACK_B_PARALLEL, 1.0, 1.0,
                "B8 opens for its own crane"));
        script.shot("cranedoor-b-own");

        // on the dock: crane B at home under the parts on its dock
        script.client(TAG + "crane B at home", this::allHome).camera(ON_DOCK);
        window(script);
        script.client(TAG + "CHECK on the dock", context -> checkShown(context, STACK_ON_DOCK, 1.0, 1.0,
                "parts on dock B open for crane B at home"));
        script.shot("cranedoor-dock");

        script.client(TAG + "all cranes back at home", this::allHome).freeze(false).camera(WEST);
    }

    /** A short window of frames in which every expected lead must draw exactly once per frame. */
    private void window(VisualScript script) {
        script.client(TAG + "start a window of frames", context -> watch.beginWindow()).waitTicks(WINDOW_TICKS)
                .client(TAG + "CHECK every stack was drawn by its lead in the window", this::checkWindow);
    }

    private void checkWindow(VisualContext context) {
        watch.check();
        Map<String, Integer> draws = watch.windowDraws();
        Map<String, Integer> inView = watch.windowInView();
        check(watch.windowFrames() > 0 && !inView.isEmpty() && draws.equals(inView),
                "every stack in view drawn by its lead in every frame of the window",
                watch.windowFrames() + " frames; frames in view " + inView + "; draws " + draws);
    }

    private void checkShown(VisualContext context, ExpectedStack stack, double min, double max, String what) {
        watch.check();
        Double shown = watch.lastDisplayed(stack.label());
        Double required = watch.lastRequired(stack.label());
        boolean ok = shown != null && shown >= min - TOLERANCE && shown <= max + TOLERANCE;
        check(ok, what + ": " + stack.label() + " drawn " + (min == max ? "at " + min : "within " + min + ".." + max),
                "displayed " + shown + ", required (independent) " + required + "; " + status(context));
    }

    private boolean startedOpening(VisualContext context, ExpectedStack stack) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return false;
        if (level.getBlockEntity(context.origin().offset(stack.lead())) instanceof CraneDoorBlockEntity door
                && door.animated() > 0.0) {
            // Hold the client's block entities still in this very tick; the server freeze follows at once.
            level.tickRateManager().setFrozen(true);
            return true;
        }
        return false;
    }

    /** The door is part open, the crane comes from {@code sign} (-1 west, +1 east) and has not reached the rule yet. */
    private void checkOpening(VisualContext context, BlockPos dockPos, int sign) {
        watch.check();
        StackerCraneBlockEntity crane = clientDock(context, dockPos);
        double along = dockPos.getX() + crane.renderOffset(1.0F).x - STACK_A.lead().getX();
        Double shown = watch.lastDisplayed(STACK_A.label());
        boolean ok = shown != null && shown > TOLERANCE && shown < 1.0 - TOLERANCE && along * sign > 1.0
                && Math.abs(along) < 4.0;
        check(ok, "opening: door A rolls up before the crane reaches the rule's limit, coming from "
                + (sign < 0 ? "the west" : "the east"), String.format(Locale.ROOT, "displayed %s at along %.3f", shown,
                along));
    }

    private void allHome(VisualContext context) {
        for (KnownDock dock : DOCKS) {
            StackerCraneBlockEntity crane = clientDock(context, dock.pos());
            show(context, dock.pos(), crane.homePose().x(), 0.0, crane.homePose().x(), CranePhase.IDLE);
        }
    }

    private void rest(VisualContext context, BlockPos dockPos, double x, double level) {
        show(context, dockPos, x, level, x, CranePhase.IDLE);
    }

    /**
     * Shows a client crane at {@code x} (in its warehouse's frame) and {@code level}, driving to {@code targetX}, with
     * the network the server gave it, so a member keeps drawing on the warehouse's rails.
     */
    private void show(VisualContext context, BlockPos dockPos, double x, double level, double targetX,
            CranePhase phase) {
        StackerCraneBlockEntity crane = clientDock(context, dockPos);
        NetworkGeometry network = networks.computeIfAbsent(crane, StackerCraneBlockEntity::networkGeometry);
        CranePose home = crane.homePose();
        if (!crane.showClientPose(network, home.withXY(x, level), home.withXY(targetX, level), phase, List.of()))
            throw new VisualTestException("cannot show " + dockPos + " at " + x + "/" + level);
    }

    // --- the swap ahead of a running crane ---------------------------------------------------------------------------

    private void swapTrip(VisualScript script) {
        script.server(TAG + "the player holds a crane door sill", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            player.getInventory().selected = 0;
            player.setItemInHand(InteractionHand.MAIN_HAND, WareworksBlocks.CRANE_DOOR_SILL.asStack());
            player.inventoryMenu.broadcastChanges();
        }).until(TAG + "the client holds the sill too", context -> context.minecraft().player != null
                && context.minecraft().player.getMainHandItem().is(WareworksBlocks.CRANE_DOOR_SILL.asItem()),
                SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        ArmVisualScenario.Click click = RealClicks.click("the rail at position 4", SWAP, Direction.UP,
                new Vec3(0.0, 2.2, -1.6));
        RealClicks.fly(script, "cranedoor");
        script.camera(click.label(), context -> ArmVisualScenario.clickView(context, click));
        ArmVisualScenario.untilOrFail(script, TAG + "the crosshair is on the rail at position 4",
                context -> ArmVisualScenario.aimedAt(context, click), RealClicks.AIM_TIMEOUT_TICKS,
                context -> "the crosshair hits " + ArmVisualScenario.describeHit(context));
        script.serverUntil(TAG + "the server has the player's answer to every teleport",
                (server, context) -> RealClicks.teleportConfirmed(context.serverPlayer(server)),
                RealClicks.SYNC_TIMEOUT_TICKS);
        script.server(TAG + "watch crane 1 and the controller on every tick, then feed 64 iron into the input",
                (server, context) -> {
                    swapJob = null;
                    swapTarget = null;
                    swapLanded = "";
                    lastStatus = controller(server.overworld(), context).status();
                    swapWatch = ServerTickWatch.start(NAME, tick -> swapTick(tick, context));
                    feed(server, context);
                })
                .serverUntil(TAG + "wait until crane 1 carries the iron past position " + SWAP_TRIGGER_X,
                        (server, context) -> {
                            Objects.requireNonNull(swapWatch).check();
                            StackerCraneBlockEntity one = dock(server.overworld(), context.origin().offset(DOCK_1));
                            return one.craneState().phase() == CranePhase.TRAVEL_TO_TARGET
                                    && !one.heldItems().isEmpty() && one.craneState().pose().x() >= SWAP_TRIGGER_X;
                        }, TRIP_TIMEOUT_TICKS)
                .until(TAG + "the crosshair is still on the rail", context -> ArmVisualScenario.aimedAt(context, click),
                        RealClicks.AIM_TIMEOUT_TICKS);
        RequesterVisualScenario.useKey(script, "the rail at position 4 with the sill");
        script.serverUntil(TAG + "wait until the sill is on the server", (server, context) -> {
            Objects.requireNonNull(swapWatch).check();
            return !swapLanded.isEmpty();
        }, SWAP_TIMEOUT_TICKS).until(TAG + "the client has the sill", context -> level(context)
                .getBlockState(context.origin().offset(SWAP)).getBlock() instanceof CraneDoorSillBlock,
                SYNC_TIMEOUT_TICKS).waitTicks(RESCAN_TICKS)
                .client(TAG + "the swapped sill is a stack of its own: check it from now on",
                        context -> watch.addExpected(context, STACK_SWAPPED));
        GoggleShots.reach(script, NAME, 0.0);
        script.server(TAG + "empty the player's hand", (server, context) -> {
            context.serverPlayer(server).setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            context.serverPlayer(server).inventoryMenu.broadcastChanges();
        });
        fly(script);
        script.serverUntil(TAG + "wait until the iron is in the rack and crane 1 is idle", (server, context) -> {
            Objects.requireNonNull(swapWatch).check();
            return delivered(server, context, STACK);
        }, TRIP_TIMEOUT_TICKS).server(TAG + "CHECK the swap ahead of the running crane", (server, context) -> {
            ServerTickWatch watching = Objects.requireNonNull(swapWatch);
            watching.check();
            watching.stop();
            ServerLevel level = server.overworld();
            BlockState sill = level.getBlockState(context.origin().offset(SWAP));
            boolean isSill = sill.getBlock() instanceof CraneDoorSillBlock
                    && sill.getValue(WarehouseRailBlock.AXIS) == Direction.Axis.X;
            check(isSill && !swapLanded.isEmpty() && swapJob != null,
                    "a sill swapped in ahead of the running crane, in its path: no reroute, no pause, no safety stop, "
                            + "one job to its end",
                    "swap landed: " + swapLanded + "; job " + swapJob + " to " + swapTarget + "; " + watching.ticks()
                            + " ticks watched; rail now " + sill);
            census(server, "after the swap trip");
        });
        script.serverUntil(TAG + "wait until crane 1 is home again", this::parked, PARKED_TIMEOUT_TICKS)
                .waitTicks(SETTLE_DOOR_TICKS);
        script.camera(SWAP_VIEW).shot("cranedoor-swapped").camera(WEST);
    }

    /** Server, every tick of the swap trip: crane 1 never pauses, never reroutes, keeps one job; no safety stop. */
    private void swapTick(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        if (one.pauseReason() != CranePauseReason.NONE)
            throw new VisualTestException("crane 1 paused (" + one.pauseReason() + "): " + describe(one));
        CranePhase phase = one.craneState().phase();
        if (phase == CranePhase.REROUTE || phase == CranePhase.HOLDING || phase == CranePhase.WAITING_FOR_TARGET)
            throw new VisualTestException("crane 1 entered " + phase + ": " + describe(one));
        TransportJob<ItemKey, RackPosition> job = one.currentJob().orElse(null);
        if (job != null) {
            if (swapJob == null) {
                swapJob = job.id();
                swapTarget = job.target();
            } else if (!job.id().equals(swapJob)) {
                throw new VisualTestException("crane 1 has another job " + job.id() + " than " + swapJob);
            } else if (!job.target().equals(swapTarget)) {
                throw new VisualTestException("crane 1's job was rerouted from " + swapTarget + " to " + job.target());
            }
        }
        WarehouseControllerBlockEntity controller = controller(level, context);
        if (controller.pausedStockRuleCount() != 0)
            throw new VisualTestException("the safety stop holds " + controller.pausedStockRuleCount() + " rule(s)");
        if (controller.status() != lastStatus) {
            LOGGER.info(PREFIX + TAG + "INFO controller status {} -> {} at {}", lastStatus, controller.status(),
                    describe(one));
            lastStatus = controller.status();
        }
        if (swapLanded.isEmpty() && level.getBlockState(context.origin().offset(SWAP)).getBlock()
                instanceof CraneDoorSillBlock) {
            if (job == null)
                throw new VisualTestException("the sill landed while crane 1 had no job: " + describe(one));
            if (one.craneState().pose().x() > SWAP.getX() - 0.5)
                throw new VisualTestException("the sill landed after crane 1 had reached its cell, not ahead of it: "
                        + describe(one));
            swapLanded = describe(one) + " job " + job.id();
            LOGGER.info(PREFIX + TAG + "the sill landed at position 4 while {}", swapLanded);
        }
    }

    // --- a save, quit and rejoin with the crane in the door ---------------------------------------------------------

    private void rejoinTrip(VisualScript script) {
        script.server(TAG + "feed another 64 iron", this::feed)
                .serverUntil(TAG + "wait until crane 1 carries into the door cell, then stop its motor",
                        this::stopInTheDoor, TRIP_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until crane 1 stands still without rotation", (server, context) ->
                        dock(server.overworld(), context.origin().offset(DOCK_1)).pauseReason()
                                == CranePauseReason.NO_ROTATION, SYNC_TIMEOUT_TICKS)
                .waitTicks(RESCAN_TICKS)
                .server(TAG + "CHECK crane 1 stopped in the door cell", (server, context) -> {
                    StackerCraneBlockEntity one = dock(server.overworld(), context.origin().offset(DOCK_1));
                    double x = one.craneState().pose().x();
                    check(Math.abs(x - DOOR_A_X) <= 0.5 && !one.heldItems().isEmpty(),
                            "crane 1 stands in the door cell with the iron (motor stopped)",
                            "stopped at " + stopAt + ", now " + describe(one));
                    census(server, "crane 1 stopped in the door");
                });
        script.camera(WEST).shot("cranedoor-rejoin-before")
                .client(TAG + "watch the first frames after the rejoin; no checks while the world is torn down",
                        context -> {
                            watch.armRejoin(context);
                            watch.pause(true);
                        });
        VisualWorld.reload(script, worldProfile(), atTitle -> atTitle.client(TAG + "the world is gone: check every "
                + "frame of the rejoin from its first one", context -> watch.pause(false)));
        fly(script);
        script.until(TAG + "wait until the first frame draws crane 1 in the door cell", context -> {
            watch.check();
            return watch.rejoinResult() != null;
        }, REJOIN_TIMEOUT_TICKS).client(TAG + "CHECK rejoin in the door", context -> check(watch.rejoinOk(),
                "after the rejoin the first frame that draws crane 1 in the door cell draws the door fully open",
                watch.rejoinResult()));
        script.serverUntil(TAG + "wait until the scene is loaded again",
                (server, context) -> SceneItemCensus.isFullyLoaded(server.overworld(), censusBox), SYNC_TIMEOUT_TICKS)
                .server(TAG + "census after the rejoin", (server, context) -> census(server, "after the rejoin"));
        script.camera(WEST).shot("cranedoor-rejoin-in-door")
                .server(TAG + "crane 1's motor turns again",
                        (server, context) -> motor(server.overworld(), context.origin().offset(DOCK_1).below())
                                .generatedSpeed.setValue(MOTOR_RPM))
                .serverUntil(TAG + "wait until the second stack is in the rack and crane 1 is idle",
                        (server, context) -> delivered(server, context, 2 * STACK), TRIP_TIMEOUT_TICKS)
                .server(TAG + "census after the second trip", (server, context) -> census(server,
                        "after the second trip"))
                .serverUntil(TAG + "wait until crane 1 is home again", this::parked, PARKED_TIMEOUT_TICKS);
    }

    private boolean stopInTheDoor(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        double x = one.craneState().pose().x();
        if (one.craneState().phase() != CranePhase.TRAVEL_TO_TARGET || one.heldItems().isEmpty() || x < STOP_FROM_X)
            return false;
        if (x > STOP_TO_X)
            throw new VisualTestException("crane 1 passed the stop window unseen: " + describe(one));
        motor(level, context.origin().offset(DOCK_1).below()).generatedSpeed.setValue(0);
        stopAt = describe(one);
        LOGGER.info(PREFIX + TAG + "crane 1's motor stopped at {}", stopAt);
        return true;
    }

    // --- goggles ----------------------------------------------------------------------------------------------------

    /**
     * After the rejoin, with every crane parked again (pass 1): the goggles of four stacks in English, a rail joined to
     * the swapped sill from the side for the branch hint in both languages, then the four stacks in German. What the
     * client remembers since the rejoin decides the height lines: door A saw crane 1 standing in it (5 high, enough),
     * the 1-high sill A4 saw crane 1 drive home through it (too low), door B4 saw no crane (crane B stayed home), and
     * the parts on dock B stand over crane B (too low, and no sill: a dock counts like a rail).
     */
    private void goggleShots(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        fly(script);
        String de = "-de";
        stackGoggles(script, "");
        script.server(TAG + "join a rail to the sill A4 from the north",
                        (server, context) -> set(server.overworld(), context.origin().offset(BRANCH),
                                WarehouseRailBlock.along(Direction.Axis.Z)))
                .until(TAG + "the client has the rail beside A4", context -> WarehouseRailBlock.isOpenRail(
                        level(context).getBlockState(context.origin().offset(BRANCH))), SYNC_TIMEOUT_TICKS);
        branchGoggles(script, "");
        language.switchTo(script, TAG, GERMAN);
        fly(script);
        branchGoggles(script, de);
        script.server(TAG + "take the rail beside A4 away again", (server, context) -> server.overworld()
                        .setBlockAndUpdate(context.origin().offset(BRANCH), Blocks.AIR.defaultBlockState()))
                .serverUntil(TAG + "wait until warehouse A is whole again", this::aisleAWhole,
                        SCENE_READY_TIMEOUT_TICKS)
                .until(TAG + "the client lost the rail beside A4", context -> level(context)
                        .getBlockState(context.origin().offset(BRANCH)).isAir(), SYNC_TIMEOUT_TICKS);
        stackGoggles(script, de);
        language.switchTo(script, TAG, ENGLISH);
        fly(script);
        GoggleShots.reach(script, NAME, 0.0);
    }

    private void stackGoggles(VisualScript script, String suffix) {
        goggle(script, GOGGLE_A_VIEW, "cranedoor-goggles-enough" + suffix, GOGGLE_DOOR_A,
                "door A after crane 1 stood in it: high enough",
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_HIGH_ENOUGH, DOOR_A_PARTS + 1)),
                List.of(WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL, WareworksLang.GOGGLES_CRANE_DOOR_BRANCH));
        goggle(script, GOGGLE_SWAP_VIEW, "cranedoor-goggles-too-low" + suffix, SWAP,
                "the 1-high sill A4 after crane 1 drove through it: too low",
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW, STACK_SWAPPED.height(), MAST_A + 1)),
                List.of(WareworksLang.GOGGLES_CRANE_DOOR_BRANCH, WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL));
        goggle(script, GOGGLE_B_TALL_VIEW, "cranedoor-goggles-no-crane" + suffix, GOGGLE_B_TALL,
                "door B4, which no crane came near since the rejoin",
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_NO_CRANE_SEEN)),
                List.of(WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW, WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL));
        goggle(script, GOGGLE_DOCK_VIEW, "cranedoor-goggles-no-sill" + suffix, GOGGLE_ON_DOCK,
                "the parts on dock B: no sill, and lower than crane B's mast",
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL),
                        lineOf(WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW, DOCK_STACK_PARTS, MAST_B)),
                List.of(WareworksLang.GOGGLES_CRANE_DOOR_BRANCH));
    }

    private void branchGoggles(VisualScript script, String suffix) {
        goggle(script, GOGGLE_SWAP_VIEW, "cranedoor-goggles-branch" + suffix, SWAP,
                "the sill A4 with a rail joined from the side",
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_BRANCH),
                        lineOf(WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW, STACK_SWAPPED.height(), MAST_A + 1)),
                List.of(WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL));
    }

    /** Pass 2, the sill of door A broken: the parts over the open rail level say that they stay closed. */
    private void noRailGoggleShots(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        fly(script);
        List<String> absent = List.of(WareworksLang.GOGGLES_CRANE_DOOR_HIGH_ENOUGH,
                WareworksLang.GOGGLES_CRANE_DOOR_NO_CRANE_SEEN, WareworksLang.GOGGLES_CRANE_DOOR_TOO_LOW,
                WareworksLang.GOGGLES_CRANE_DOOR_NO_SILL);
        String what = "door A's parts with the sill broken: no rail below";
        goggle(script, GOGGLE_A_VIEW, "cranedoor-goggles-no-rail", GOGGLE_DOOR_A, what,
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_NO_RAIL)), absent);
        language.switchTo(script, TAG, GERMAN);
        fly(script);
        goggle(script, GOGGLE_A_VIEW, "cranedoor-goggles-no-rail-de", GOGGLE_DOOR_A, what,
                List.of(lineOf(WareworksLang.GOGGLES_CRANE_DOOR_NO_RAIL)), absent);
        language.switchTo(script, TAG, ENGLISH);
        fly(script);
        GoggleShots.reach(script, NAME, 0.0);
    }

    /** A goggle line to expect: its key and its numbers, resolved in whatever language the client has when checked. */
    private record GoggleLine(String key, int[] numbers) {
        String text() {
            Object[] args = new Object[numbers.length];
            for (int i = 0; i < numbers.length; i++)
                args[i] = WareworksLang.number(numbers[i]);
            return WareworksLang.translate(key, args).component().getString();
        }
    }

    private static GoggleLine lineOf(String key, int... numbers) {
        return new GoggleLine(key, numbers);
    }

    /**
     * One goggle shot of the stack whose block {@code block} the camera looks at: the header and {@code lines} must be
     * there, exactly as the door builds them in the selected language, and no line of any key in {@code absent} (each
     * found by its text up to its first placeholder).
     */
    private void goggle(VisualScript script, CameraView view, String label, BlockPos block, String what,
            List<GoggleLine> lines, List<String> absent) {
        GoggleShots.shot(script, NAME, view, label, origin -> origin.offset(block), context -> true, context -> {
            List<String> shown = GoggleShots.lines(context, context.origin().offset(block));
            GoggleShots.requireLine(shown, lineOf(WareworksLang.GOGGLES_CRANE_DOOR).text());
            for (GoggleLine line : lines)
                GoggleShots.requireLine(shown, line.text());
            for (String key : absent)
                GoggleShots.requireNoLine(shown, fixedPart(key));
            check(true, "goggles of " + what + " [" + context.minecraft().getLanguageManager().getSelected() + "]",
                    String.join(" / ", shown));
        });
    }

    /** The longest piece of {@code key}'s raw text between its placeholders, in the selected language. */
    private static String fixedPart(String key) {
        String text = net.minecraft.locale.Language.getInstance().getOrDefault(WareworksLang.key(key));
        String fixed = "";
        for (String piece : text.split("%(\\d+\\$)?s"))
            if (piece.trim().length() > fixed.length())
                fixed = piece.trim();
        if (fixed.isEmpty())
            throw new VisualTestException("the goggle key " + key + " has no text besides its placeholders: " + text);
        return fixed;
    }

    // --- the stack split by breaking its blocks ---------------------------------------------------------------------

    private void stackSplit(VisualScript script) {
        // 1. the sill broken: the lowest part leads, without any rail below it stays closed
        change(script, "break the sill of door A", (server, context) -> server.overworld()
                .setBlockAndUpdate(context.origin().offset(STACK_A.lead()), Blocks.AIR.defaultBlockState()),
                (server, context) -> dock(server.overworld(), context.origin().offset(DOCK_1)).aisleLength()
                        < aisleALength, List.of(SPLIT_NO_SILL));
        script.client(TAG + "CHECK the lowest part leads over the open rail level", context -> {
            CraneDoorBlockEntity lead = door(context, SPLIT_NO_SILL.lead());
            check(lead.isLead() && lead.belowCell() == CraneDoorStack.Cell.AIR
                    && !lead.railBelow(), "sill broken: the lowest part leads, the rail level is open, no rail below",
                    "lead=" + lead.isLead() + " below=" + lead.belowCell() + " railBelow=" + lead.railBelow()
                            + " height=" + lead.stackHeight());
        }).freeze(true).client(TAG + "crane 1 at the end of its now shorter aisle, beside the stack",
                context -> rest(context, DOCK_1, DOOR_A_X - 1, 0.0)).camera(WEST);
        window(script);
        script.client(TAG + "CHECK the stack without a rail stays closed", context -> checkShown(context,
                SPLIT_NO_SILL, 0.0, 0.0, "sill broken: no rail below, the stack stays closed"));
        script.shot("cranedoor-split-no-rail").client(TAG + "crane 1 home", this::allHome).freeze(false);
        noRailGoggleShots(script);

        // 2. a plain rail back under the parts: the stack opens again for the crane
        change(script, "put a plain rail under the parts", (server, context) -> server.overworld()
                .setBlockAndUpdate(context.origin().offset(STACK_A.lead()), WarehouseRailBlock.along(Direction.Axis.X)),
                (server, context) -> aisleAWhole(server, context), List.of(SPLIT_OVER_RAIL));
        script.freeze(true).client(TAG + "crane 1 in the door cell", context -> rest(context, DOCK_1, DOOR_A_X, 0.0))
                .camera(WEST);
        window(script);
        script.client(TAG + "CHECK the stack over a plain rail opens", context -> checkShown(context, SPLIT_OVER_RAIL,
                1.0, 1.0, "parts over a plain rail open for the crane"));
        script.shot("cranedoor-split-rail").client(TAG + "crane 1 home", this::allHome).freeze(false);

        // 3. the second part broken: the upper piece leads over air and opens for the mast passing below
        change(script, "break the second part of the stack", (server, context) -> server.overworld()
                .setBlockAndUpdate(context.origin().offset(DOOR_A_X, 2, 0), Blocks.AIR.defaultBlockState()),
                (server, context) -> true, List.of(SPLIT_LOW, SPLIT_UPPER));
        script.freeze(true).client(TAG + "crane 1 in the door cell", context -> rest(context, DOCK_1, DOOR_A_X, 0.0))
                .camera(WEST);
        window(script);
        script.client(TAG + "CHECK both pieces open", context -> {
            checkShown(context, SPLIT_LOW, 1.0, 1.0, "split: the lower piece opens");
            checkShown(context, SPLIT_UPPER, 1.0, 1.0, "split: the upper piece over air opens for the mast below");
        });
        script.shot("cranedoor-split-upper").client(TAG + "crane 1 home", this::allHome).freeze(false);
    }

    /**
     * A block change with the ticks running: the frame check pauses, the server changes the block, waits for
     * {@code settled}, the client's door blocks rescan, then the expectation becomes {@code after} (in place of door
     * A's stacks) and the frame check resumes.
     */
    private void change(VisualScript script, String what, VisualScript.ServerAction action,
            VisualScript.ServerCondition settled, List<ExpectedStack> after) {
        script.client(TAG + "pause the frame check: " + what, context -> watch.pause(true))
                .server(TAG + what, action)
                .serverUntil(TAG + "wait until the warehouse noticed: " + what, settled, SCENE_READY_TIMEOUT_TICKS)
                .waitTicks(RESCAN_TICKS)
                .client(TAG + "expect " + after.stream().map(ExpectedStack::label).toList() + " and resume", context
                        -> {
                    networks.clear();
                    watch.replaceDoorA(context, after);
                    watch.pause(false);
                })
                .waitTicks(WINDOW_TICKS)
                .client(TAG + "CHECK the stacks after: " + what, this::checkStacks);
    }

    private boolean aisleAWhole(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        WarehouseControllerBlockEntity controller = controller(level, context);
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        return one.aisleLength() == aisleALength && controller.status() == ControllerStatus.READY
                && !controller.isMembershipDirty() && controller.craneCount() == 2;
    }

    // =================================================================================================================
    // server helpers
    // =================================================================================================================

    private void feed(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        IItemHandler handler = handlerAt(level, context.origin().offset(INPUT));
        ItemStack rest = ItemHandlerHelper.insertItem(handler, new ItemStack(Items.IRON_INGOT, STACK), false);
        if (!rest.isEmpty())
            throw new VisualTestException("the input refused " + rest);
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box " + censusBox + " is not fully loaded");
        expectedCensus = SceneItemCensus.take(level, censusBox);
        LOGGER.info(PREFIX + TAG + "census after feeding 64 iron: {}", SceneItemCensus.describe(expectedCensus));
    }

    private void census(MinecraftServer server, String when) {
        SceneItemCensus.assertEquals(server.overworld(), censusBox, expectedCensus, TAG + when);
        check(true, "census exact " + when, SceneItemCensus.describe(expectedCensus));
    }

    private boolean delivered(MinecraftServer server, VisualContext context, int inRack) {
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        WarehouseInputBlockEntity input = WareworksBlockEntityTypes.WAREHOUSE_INPUT.getNullable(level,
                context.origin().offset(INPUT));
        if (input == null)
            throw new VisualTestException("the input is gone");
        IItemHandler chest = handlerAt(level, context.origin().offset(RACK_CHEST));
        int iron = 0;
        for (int slot = 0; slot < chest.getSlots(); slot++)
            if (chest.getStackInSlot(slot).is(Items.IRON_INGOT))
                iron += chest.getStackInSlot(slot).getCount();
        return one.craneState().phase() == CranePhase.IDLE && one.currentJob().isEmpty() && one.heldItems().isEmpty()
                && input.bufferedItems().isEmpty() && iron == inRack;
    }

    private boolean parked(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        for (KnownDock known : DOCKS) {
            StackerCraneBlockEntity crane = dock(level, context.origin().offset(known.pos()));
            CranePose pose = crane.craneState().pose();
            if (crane.craneState().phase() != CranePhase.IDLE || crane.currentJob().isPresent()
                    || Math.abs(pose.x() - crane.homePose().x()) > 1e-6 || pose.arm() != CranePose.RETRACTED)
                return false;
        }
        return true;
    }

    private void setMotors(MinecraftServer server, VisualContext context, int rpm) {
        for (KnownDock dock : DOCKS)
            motor(server.overworld(), context.origin().offset(dock.pos()).below()).generatedSpeed.setValue(rpm);
    }

    private void liftPlayer(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        BlockPos above = context.origin().above(FLY_HEIGHT);
        player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5, player.getYRot(),
                player.getXRot());
    }

    private void fly(VisualScript script) {
        script.server(TAG + "the player flies", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
        }).until(TAG + "the client flies too", context -> {
            LocalPlayer player = context.minecraft().player;
            return player != null && player.getAbilities().flying;
        }, SYNC_TIMEOUT_TICKS);
    }

    private static StackerCraneBlockEntity dock(ServerLevel level, BlockPos pos) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, pos);
        if (crane == null)
            throw new VisualTestException("the stacker crane dock at " + pos + " is missing");
        return crane;
    }

    private static WarehouseControllerBlockEntity controller(ServerLevel level, VisualContext context) {
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                context.origin().offset(CONTROLLER_A));
        if (controller == null)
            throw new VisualTestException("controller A is missing");
        return controller;
    }

    private static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos pos) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, pos);
        if (motor == null)
            throw new VisualTestException("the creative motor at " + pos + " is missing");
        return motor;
    }

    private static IItemHandler handlerAt(ServerLevel level, BlockPos pos) {
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, null);
        if (handler == null)
            throw new VisualTestException("no item handler at " + pos);
        return handler;
    }

    private static String describe(StackerCraneBlockEntity crane) {
        CranePose pose = crane.craneState().pose();
        return String.format(Locale.ROOT, "crane %d x=%.3f y=%.2f phase=%s held=%d pause=%s", crane.craneNumber(),
                pose.x(), pose.y(), crane.craneState().phase(), crane.heldItems().totalCount(), crane.pauseReason());
    }

    // =================================================================================================================
    // client helpers and verdict
    // =================================================================================================================

    private static ClientLevel level(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            throw new VisualTestException("the client is not in a world");
        return level;
    }

    private static StackerCraneBlockEntity clientDock(VisualContext context, BlockPos pos) {
        if (!(level(context).getBlockEntity(context.origin().offset(pos)) instanceof StackerCraneBlockEntity crane))
            throw new VisualTestException("no client dock at " + pos);
        return crane;
    }

    private static CraneDoorBlockEntity door(VisualContext context, BlockPos pos) {
        if (!(level(context).getBlockEntity(context.origin().offset(pos)) instanceof CraneDoorBlockEntity door))
            throw new VisualTestException("no client door block at " + pos);
        return door;
    }

    private void checkSounds(VisualContext context) {
        String heard = DOOR_SOUNDS.stream().map(sound -> sound + "=" + context.soundCount(sound)).toList().toString();
        check(DOOR_SOUNDS.stream().allMatch(sound -> context.soundCount(sound) > 0),
                "the door was heard opening and closing", heard);
    }

    private synchronized void check(boolean ok, String what, String numbers) {
        LOGGER.info(PREFIX + TAG + "CHECK {} {} ({})", ok ? "PASS" : "FAIL", what, numbers);
        if (ok)
            passedChecks++;
        else
            failures.add(what + " (" + numbers + ")");
    }

    private void verdict(VisualContext context) {
        watch.check();
        List<String> missing = watch.neverOpenedWithACrane();
        check(missing.isEmpty(),
                "never closed over a crane: every frame drawn at least as open as the independent rule, "
                        + "and every lead over a rail was drawn open with a crane in its cell",
                watch.summary() + (missing.isEmpty() ? "" : "; never opened with a crane in its cell: " + missing));
        watch.stop();
        synchronized (this) {
            if (!failures.isEmpty())
                throw new VisualTestException(failures.size() + " check(s) failed (" + passedChecks + " passed): "
                        + String.join(" | ", failures));
        }
        LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED ({} checks; {})", passedChecks, watch.summary());
    }

    // =================================================================================================================
    // the per-frame check
    // =================================================================================================================

    /**
     * The independent check of every rendered frame (render thread, which is the client thread). Before the block
     * entities are drawn it clears the draw record of every door block the scenario placed (and starts recording on a
     * block entity it has not seen, so the first frame after a rejoin counts too); after they are drawn it checks each
     * recorded frame against the rule computed here, from the scenario's own knowledge of docks, masts and stacks.
     */
    private final class FrameWatch {
        private static final int MAX_LOGGED = 20;
        private final Consumer<RenderLevelStageEvent> listener = this::onStage;
        private final Map<String, ExpectedStack> expected = new LinkedHashMap<>();
        private final Map<String, ExpectedStack> everExpected = new LinkedHashMap<>();
        private final Set<String> openedWithCrane = new LinkedHashSet<>();
        private final Map<String, Double> lastDisplayed = new HashMap<>();
        private final Map<String, Double> lastRequired = new HashMap<>();
        private final Map<String, Integer> windowDraws = new HashMap<>();
        private final Map<String, Integer> windowInView = new HashMap<>();
        private final List<BlockPos> cells = new ArrayList<>(doorCells());
        @Nullable
        private BlockPos origin;
        private boolean running;
        private boolean paused;
        @Nullable
        private String failure;
        private int logged;
        private long frames;
        private long checkedDraws;
        private long openRequired;
        private int windowFrames;
        // rejoin
        @Nullable
        private CraneDoorBlockEntity beforeRejoin;
        private boolean rejoinArmed;
        private int leadFramesBeforeCrane;
        @Nullable
        private String rejoinResult;
        private boolean rejoinOk;

        void start(VisualContext context, List<ExpectedStack> stacks) {
            origin = context.origin();
            for (ExpectedStack stack : stacks)
                put(stack);
            if (!running)
                NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
            running = true;
        }

        void stop() {
            if (running)
                NeoForge.EVENT_BUS.unregister(listener);
            running = false;
        }

        private void put(ExpectedStack stack) {
            expected.put(stack.label(), stack);
            everExpected.put(stack.label(), stack);
        }

        List<ExpectedStack> expected() {
            return List.copyOf(expected.values());
        }

        void addExpected(VisualContext context, ExpectedStack stack) {
            if (!cells.contains(stack.lead()))
                cells.add(stack.lead());
            put(stack);
        }

        /** Door A's stack (or pieces) become {@code after}. */
        void replaceDoorA(VisualContext context, List<ExpectedStack> after) {
            expected.values().removeIf(stack -> stack.lead().getX() == DOOR_A_X && stack.lead().getZ() == 0);
            for (ExpectedStack stack : after)
                put(stack);
        }

        void pause(boolean paused) {
            this.paused = paused;
        }

        /**
         * Starts a window: the draws and the last drawn values are counted afresh, so a check reads this window
         * only.
         */
        void beginWindow() {
            windowDraws.clear();
            windowInView.clear();
            windowFrames = 0;
            lastDisplayed.clear();
            lastRequired.clear();
        }

        Map<String, Integer> windowDraws() {
            return Map.copyOf(windowDraws);
        }

        Map<String, Integer> windowInView() {
            return Map.copyOf(windowInView);
        }

        int windowFrames() {
            return windowFrames;
        }

        @Nullable
        Double lastDisplayed(String label) {
            return lastDisplayed.get(label);
        }

        @Nullable
        Double lastRequired(String label) {
            return lastRequired.get(label);
        }

        void armRejoin(VisualContext context) {
            beforeRejoin = door(context, STACK_A.lead());
            rejoinArmed = true;
            leadFramesBeforeCrane = 0;
            rejoinResult = null;
            rejoinOk = false;
        }

        @Nullable
        String rejoinResult() {
            return rejoinResult;
        }

        boolean rejoinOk() {
            return rejoinOk;
        }

        void check() {
            if (failure != null)
                throw new VisualTestException(failure);
        }

        List<String> neverOpenedWithACrane() {
            List<String> missing = new ArrayList<>();
            for (ExpectedStack stack : everExpected.values())
                if (stack.railBelow() && !openedWithCrane.contains(stack.label()))
                    missing.add(stack.label());
            return missing;
        }

        String summary() {
            return frames + " frames, " + checkedDraws + " lead draws checked, " + openRequired
                    + " of them required open, opened with a crane in the cell: " + openedWithCrane;
        }

        private void onStage(RenderLevelStageEvent event) {
            if (!running || failure != null)
                return;
            try {
                if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES)
                    beforeBlockEntities();
                else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)
                    afterBlockEntities(event);
            } catch (RuntimeException error) {
                fail("the frame check threw " + error);
                LOGGER.error(PREFIX + TAG + "the frame check threw", error);
            }
        }

        private void beforeBlockEntities() {
            ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
            if (level == null || origin == null)
                return;
            for (BlockPos cell : cells)
                if (level.getBlockEntity(origin.offset(cell)) instanceof CraneDoorBlockEntity door)
                    door.resetDrawn();
        }

        private void afterBlockEntities(RenderLevelStageEvent event) {
            ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
            if (level == null || origin == null)
                return;
            noOverlap(level);
            if (paused)
                return;
            frames++;
            windowFrames++;
            Map<BlockPos, ExpectedStack> byLead = new HashMap<>();
            for (ExpectedStack stack : expected.values())
                byLead.put(stack.lead(), stack);
            for (BlockPos cell : cells) {
                if (!(level.getBlockEntity(origin.offset(cell)) instanceof CraneDoorBlockEntity door))
                    continue;
                int count = door.drawnCountSinceReset();
                ExpectedStack stack = byLead.get(cell);
                if (stack == null) {
                    if (count > 0)
                        fail("the door block at " + cell + " drew curtains but leads no stack the scenario built");
                    continue;
                }
                // A stack in view whose section is built must be drawn by its lead: never none over an open rail.
                BlockPos lead = origin.offset(stack.lead());
                AABB box = new AABB(lead).expandTowards(0.0, stack.height() - 1, 0.0);
                if (event.getFrustum().isVisible(box) && event.getLevelRenderer().isSectionCompiled(lead)) {
                    windowInView.merge(stack.label(), 1, Integer::sum);
                    if (count == 0)
                        fail(stack.label() + " is in view but its lead drew nothing (frame " + frames + ")");
                }
                if (count == 0)
                    continue;
                CraneDoorBlockEntity.DrawnFrame frame = door.drawnSinceReset().getFirst();
                Rule rule = independentRule(level, stack, frame.partialTicks());
                checkedDraws++;
                if (rule.required() >= 1.0)
                    openRequired++;
                windowDraws.merge(stack.label(), 1, Integer::sum);
                lastDisplayed.put(stack.label(), frame.displayed());
                lastRequired.put(stack.label(), rule.required());
                if (frame.displayed() + TOLERANCE < rule.required())
                    fail(String.format(Locale.ROOT, "%s drawn at %.4f with a crane within one block (frame %d, partial "
                            + "tick %.3f)", stack.label(), frame.displayed(), frames, frame.partialTicks()));
                if (Math.abs(frame.required() - rule.required()) > TOLERANCE)
                    fail(String.format(Locale.ROOT, "%s: the door computed required %.1f, the scenario %.1f (frame %d, "
                            + "partial tick %.3f)", stack.label(), frame.required(), rule.required(), frames,
                            frame.partialTicks()));
                if (rule.craneInCell() && frame.displayed() >= 1.0 - TOLERANCE)
                    openedWithCrane.add(stack.label());
                if (rejoinArmed && stack == STACK_A && door != beforeRejoin) {
                    if (rule.craneInCell()) {
                        rejoinOk = frame.displayed() >= 1.0 - TOLERANCE;
                        rejoinResult = String.format(Locale.ROOT, "first frame with crane 1 drawn in the door cell: "
                                        + "displayed %.4f, required %.1f (frame %d; the new lead drew %d frame(s) "
                                        + "before without the crane in its cell)", frame.displayed(), rule.required(),
                                frames, leadFramesBeforeCrane);
                        rejoinArmed = false;
                        LOGGER.info(PREFIX + TAG + "rejoin: {}", rejoinResult);
                    } else {
                        leadFramesBeforeCrane++;
                    }
                }
            }
        }

        /**
         * Needs no expected stack, so it also runs while the check is paused around a block change: every door block
         * that drew this frame drew at most once, and no cell of a door column is covered by the curtains of two leads.
         */
        private void noOverlap(ClientLevel level) {
            Map<BlockPos, BlockPos> coveredBy = new HashMap<>();
            for (BlockPos cell : cells) {
                if (!(level.getBlockEntity(Objects.requireNonNull(origin).offset(cell))
                        instanceof CraneDoorBlockEntity door))
                    continue;
                int count = door.drawnCountSinceReset();
                if (count == 0)
                    continue;
                if (count > 1)
                    fail("the door block at " + cell + " drew " + count + " times in one frame");
                for (int y = 0; y < Math.max(1, door.stackHeight()); y++) {
                    BlockPos covered = cell.above(y);
                    BlockPos other = coveredBy.put(covered, cell);
                    if (other != null)
                        fail("the curtains of the leads at " + other + " and " + cell + " both cover " + covered
                                + (paused ? " (during a block change)" : ""));
                }
            }
        }

        /** The fixed rule computed from the scenario's docks, their drawn positions and the stack as placed. */
        private Rule independentRule(ClientLevel level, ExpectedStack stack, float partialTicks) {
            boolean near = false;
            boolean inCell = false;
            BlockPos lead = Objects.requireNonNull(origin).offset(stack.lead());
            for (KnownDock known : DOCKS) {
                BlockPos dockPos = origin.offset(known.pos());
                if (!(level.getBlockEntity(dockPos) instanceof StackerCraneBlockEntity crane))
                    continue;
                Vec3 offset = crane.renderOffset(partialTicks);
                double along = dockPos.getX() + offset.x - lead.getX();
                double across = dockPos.getZ() + offset.z - lead.getZ();
                if (!Double.isFinite(along) || !Double.isFinite(across) || Math.abs(across) >= LINE_HALF_WIDTH)
                    continue;
                int base = (int) Math.round(dockPos.getY() + offset.y) - lead.getY();
                if (base > stack.height() - 1 || base + known.mast() < 0)
                    continue;
                near |= Math.abs(along) <= RULE_DISTANCE + RULE_EPSILON;
                inCell |= Math.abs(along) <= 0.5;
            }
            return new Rule(near && stack.railBelow() ? 1.0 : 0.0, inCell);
        }

        private void fail(String what) {
            if (logged++ < MAX_LOGGED)
                LOGGER.error(PREFIX + TAG + "FRAME CHECK FAILED: {}", what);
            if (failure == null)
                failure = "never closed over a crane: " + what;
        }
    }
}
