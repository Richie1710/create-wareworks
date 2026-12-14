package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;
import com.simibubi.create.content.kinetics.speedController.SpeedControllerBlock;
import com.simibubi.create.content.kinetics.speedController.SpeedControllerBlockEntity;
import com.simibubi.create.foundation.gui.widget.ScrollInput;

import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.client.render.CraneLampColors;
import dev.wareworks.client.render.CraneModelLayout;
import dev.wareworks.config.WareworksClientConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.CraneBeaconItem;
import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.CraneGoggleInfo;
import dev.wareworks.content.crane.CranePauseReason;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnLamps;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseInputBlock;
import dev.wareworks.content.station.WarehouseStationBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.crane.CraneLampState;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.terminal.StockLine;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.animation.AnimationTickHolder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "cranelights" (issue #65, design §6): the crane's status lamp and the Crane Beacon as they are drawn in a
 * dark warehouse, at night, with no light source anywhere.
 * <p>
 * <b>Build</b> (origin = crane 1's dock, raised {@value #RAISE} blocks above the superflat surface so a water wheel power
 * train fits below it; every position relative to it). One warehouse, one comb, three cranes: aisle A runs east along
 * {@code z = 0} with the controller behind dock 1 (no beacon), {@value #RAILS_A} rails with a crane door at
 * {@code x = }{@value #DOOR_X} (a sill and four parts: exactly as high as the default mast, between stone walls) and
 * crane 2's dock at the far end facing back (an undyed beacon, fitted on the server). Aisle B runs south from
 * {@code x = }{@value #JUNCTION_X} to crane 3's dock facing back north; crane 3's beacon is dyed blue and fitted with a
 * real click. Docks 1 and 2 turn on creative motors at {@value #MOTOR_RPM} RPM; dock 3 is driven by two Large Water Wheels
 * through a Rotation Speed Controller at {@value #CRANE_3_RPM} RPM, which one wheel alone cannot carry. North of aisle A:
 * an input at 1, an empty rack at 5, a terminal at 7, a full rack of iron at 9; behind them a water tank with a stained
 * glass front and a stained glass screen, so the turning beam of a crane on aisle A sweeps in front of translucent
 * terrain.
 * <p>
 * <b>The acts</b> (pass 1): all three ready; crane 1 cut off with a load and nowhere to put it (its input and its target
 * rack broken while it carries, every other rack full) until it is stuck; a terminal order that crane 2 fetches through
 * the door (frozen in the door and again while carrying in front of the tank), then the idle crane 2 on the client is
 * READY once it is back; crane 3 overstressed by breaking one wheel (frozen in the lit half of the blink); crane 2
 * without rotation; the client config switched off for one window; the goggle line of the beacon in English and German;
 * the beacon taken out with a real wrench click. Pass 2 (no Flywheel): ready, and crane 2 shown at work over the tank.
 * <p>
 * <b>The per-frame check</b> ({@link LampWatch}): on every rendered frame, each dock's draw record is cleared before the
 * block entities are drawn and read afterwards: every crane draws its lights exactly once, and what it drew equals
 * {@link CraneLampColors} for the block entity's {@link StackerCraneBlockEntity#lampState()} at the frame's animation
 * ticks (Create's {@code AnimationTickHolder}, the clock of the blink and the beacon's turn)
 * (nothing at all while the config hides the lights). Each act then opens a window of frames in which every frame must
 * show the colours the spec writes out (literal values here, not read from the code) for the state the act expects.
 * <p>
 * Each check logs {@code cranelights: CHECK PASS|FAIL <what> (<numbers>)}; the run ends with
 * {@code cranelights: ALL CHECKS PASSED in English and German}.
 */
public final class CraneLightsVisualScenario implements VisualScenario {
    public static final String NAME = "cranelights";
    private static final String TAG = "cranelights: ";
    private static final String WORLD_FOLDER = "wareworks_visual_cranelights";
    private static final long RUN_TIMEOUT_MILLIS = 14L * 60L * 1000L;
    /** Midnight-ish: the sky is dark and nothing in the scene emits light. */
    private static final long NIGHT = 18_000L;

    // --- the spec's colours, written out (design §5.3, §5.6; global constraints) ------------------------------------
    private static final int SPEC_GREEN = 0x40FF40;
    private static final int SPEC_YELLOW = 0xFFC000;
    private static final int SPEC_RED = 0xFF2020;
    private static final int SPEC_DEFAULT_BEACON = 0xFFB000;
    private static final int SPEC_BLINK_HALF = 10;
    private static final int SPEC_READY_PERCENT = 40;
    private static final int BLUE = DyeColor.BLUE.getTextureDiffuseColor() & 0xFFFFFF;

    // --- geometry, relative to dock 1 ----------------------------------------------------------------------------
    private static final int RAISE = 3;
    private static final int RAILS_A = 12;
    private static final int DOOR_X = 10;
    private static final int DOOR_PARTS = StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT;
    private static final int JUNCTION_X = 3;
    private static final int RAILS_B = 3;
    private static final BlockPos DOCK_1 = BlockPos.ZERO;
    private static final BlockPos DOCK_2 = new BlockPos(RAILS_A + 1, 0, 0);
    private static final BlockPos DOCK_3 = new BlockPos(JUNCTION_X, 0, RAILS_B + 1);
    private static final BlockPos CONTROLLER = new BlockPos(-1, 0, 0);
    private static final BlockPos INPUT = new BlockPos(1, 0, -1);
    private static final BlockPos STUCK_RACK = new BlockPos(5, 0, -1);
    private static final BlockPos STUCK_CHEST = new BlockPos(5, 0, -2);
    private static final BlockPos TERMINAL = new BlockPos(7, 0, -1);
    private static final BlockPos IRON_RACK = new BlockPos(9, 0, -1);
    private static final BlockPos IRON_CHEST = new BlockPos(9, 0, -2);
    /** Crane 3's power train: gearbox under the dock, shafts south, cog over the speed controller, two wheels west. */
    private static final BlockPos GEARBOX = DOCK_3.below();
    private static final int TRAIN_Z = 3;
    private static final BlockPos COG = GEARBOX.south(TRAIN_Z);
    private static final BlockPos SPEED_CONTROLLER = COG.below();
    private static final int WHEELS = 2;
    private static final int CHANNEL_BEFORE = 4;
    private static final int CHANNEL_AFTER = 3;
    private static final int MOTOR_RPM = 128;
    /** Two wheels carry crane 3 at this speed (1024 su against 768), one alone cannot (512). */
    private static final int CRANE_3_RPM = 192;
    private static final int CLEAR_X_MIN = -6;
    private static final int CLEAR_X_MAX = 18;
    private static final int CLEAR_Z_MIN = -9;
    private static final int CLEAR_Z_MAX = 13;
    private static final int CLEAR_HEIGHT = 12;
    private static final int FLY_HEIGHT = 12;
    private static final int STACK = 64;
    private static final int CHEST_SLOTS = 27;

    /** The three docks, what each beacon is dyed (-1: none fitted) and their names in the log. */
    private record KnownDock(String name, BlockPos pos) {
    }

    private static final KnownDock CRANE_1 = new KnownDock("crane-1", DOCK_1);
    private static final KnownDock CRANE_2 = new KnownDock("crane-2", DOCK_2);
    private static final KnownDock CRANE_3 = new KnownDock("crane-3", DOCK_3);
    private static final List<KnownDock> DOCKS = List.of(CRANE_1, CRANE_2, CRANE_3);

    // --- timing ----------------------------------------------------------------------------------------------------
    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int PARKED_TIMEOUT_TICKS = 2400;
    private static final int TRIP_TIMEOUT_TICKS = 2400;
    private static final int STUCK_TIMEOUT_TICKS = 600;
    private static final int POWER_TIMEOUT_TICKS = 600;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int AMOUNT_TIMEOUT_TICKS = 400;
    private static final int WINDOW_TICKS = 6;
    private static final int SETTLE_TICKS = 10;
    private static final int LANGUAGE_TIMEOUT_TICKS = 600;
    /**
     * The blink runs on the client's animation ticks, which go on while the server's ticks are frozen: a lit window
     * starts at this phase of the blink (its first lit tick), so the window's frames all fall into the lit half ...
     */
    private static final int LIT_WINDOW_PHASE = 0;
    /** ... and a lit shot is taken no later than this phase, so its frame is still lit. */
    private static final int LIT_SHOT_LAST_PHASE = 5;
    /** Crane 1 is cut off while it carries, before this position (its target rack is at 5). */
    private static final double CUT_BEFORE_X = 3.5;
    /** ... and after this one, so it stands between the input and the rack. */
    private static final double CUT_FROM_X = 1.9;
    /**
     * The server freezes crane 2 this far past the door's centre (it travels towards smaller x): the client draws the
     * crane up to two ticks (2/3 of a block at 128 RPM) behind the server, so the drawn crane then stands in the door.
     */
    private static final double DOOR_LEAD_FROM = 0.25;
    private static final double DOOR_LEAD_TO = 0.85;
    /** The client's crane 2 counts as in the door this close to the door's centre. */
    private static final double IN_DOOR = 0.75;
    /** Crane 2 carries in front of the tank between these positions (iron at 9, terminal at 7). */
    private static final double TANK_FROM_X = 8.6;
    private static final double TANK_TO_X = 7.6;
    private static final double BEAM_CHECK_DISTANCE = 60.0;
    /** The frame check samples a drawn beam this often (blocks) for a block that stops light (ADR-092). */
    private static final double BEAM_SAMPLE = 0.1;
    /** A beam half this close to the full length counts as uncut. */
    private static final double BEAM_EPSILON = 1.0E-3;
    /** A cut beam's end is looked at this far around it, so an end on a cell edge or corner finds its wall. */
    private static final double BEAM_END_SLACK = 0.03;

    // --- cameras (relative to dock 1's lower corner) ----------------------------------------------------------------
    private static final CameraView OVERVIEW = CameraView.of("overview", 6.5, 10.0, 14.0, 6.5, 1.5, 0.0);
    private static final CameraView LOW = CameraView.of("low", -5.0, 3.0, 7.0, 8.0, 3.0, 0.0);
    private static final CameraView HEADS = CameraView.of("heads", 8.0, 6.5, 8.0, 6.0, 4.0, 1.0);
    private static final CameraView DOOR_WEST = CameraView.of("door-west", 6.2, 3.6, 0.5, 10.5, 3.6, 0.5);
    private static final CameraView DOOR_LIP = CameraView.of("door-lip", 8.3, 4.2, 0.5, 10.0, 4.85, 0.5);
    private static final CameraView TANK = CameraView.of("tank", 8.5, 5.0, 7.5, 8.0, 4.6, -4.5);
    private static final CameraView CRANE_3_VIEW = CameraView.of("crane-3", 7.0, 6.0, 8.0, 3.5, 3.8, 4.0);
    private static final CameraView CRANE_2_HOME = CameraView.of("crane-2", 13.5, 5.0, 5.5, 13.5, 3.0, 0.5);
    private static final CameraView AT_TERMINAL = CameraView.of("terminal", 7.5, 2.5, 2.5, 7.5, 0.6, -0.5);
    /** Dock 3's top face, on its east strip, clear of the mast-height value box in the middle. */
    private static final double DOCK_TOP = WarehouseRailBlock.HEIGHT_PIXELS / 16.0;
    private static final Vec3 DOCK_STRIP = new Vec3(0.88, DOCK_TOP, 0.5);
    private static final Vec3 DOCK_CLICK_EYE = new Vec3(2.6, 2.8, 0.0);
    private static final CameraView DOCK_3_GOGGLES = CameraView.of("goggles-dock-3", DOCK_3.getX() + 3.4, 3.0,
            DOCK_3.getZ() + 0.5, DOCK_3.getX() + DOCK_STRIP.x, DOCK_TOP, DOCK_3.getZ() + DOCK_STRIP.z);

    private static final String ENGLISH = "en_us";
    private static final String GERMAN = "de_de";

    // --- run state ---------------------------------------------------------------------------------------------------
    private final List<String> failures = new ArrayList<>();
    private int passedChecks;
    private final LampWatch watch = new LampWatch();
    private final VisualLanguage language = new VisualLanguage(LANGUAGE_TIMEOUT_TICKS, SETTLE_TICKS);
    /** Which beacon colour each dock has as the scenario fitted it ({@code -1}: none). */
    private final Map<String, Integer> fitted = new HashMap<>(Map.of(CRANE_1.name(), -1, CRANE_2.name(),
            SPEC_DEFAULT_BEACON, CRANE_3.name(), BLUE));
    private volatile AABB censusBox = new AABB(BlockPos.ZERO);
    private volatile Map<ItemKey, Long> conserved = Map.of();
    @Nullable
    private ServerTickWatch tickWatch;
    private volatile long frozenAt = -1L;
    private volatile String cutAt = "";
    private volatile double frozenX = Double.NaN;

    @Override
    public String name() {
        return NAME;
    }

    /** Its own throw-away world: a creative player that clicks with real reach between the world shots. */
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
                .server(TAG + "night, and clear the area", this::clearArea)
                .server(TAG + "build the comb, the door, the stations, the tank and crane 3's power train", this::build)
                .server(TAG + "fit an undyed Crane Beacon to crane 2 on the server", (server, context) ->
                        dock(server.overworld(), context.origin().offset(DOCK_2))
                                .setBeacon(WareworksItems.CRANE_BEACON.asStack()))
                .serverUntil(TAG + "wait until the warehouse has three cranes and every member", this::sceneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "lift the player into the air", this::liftPlayer)
                .server(TAG + "the player wears Engineer's Goggles", (server, context) -> {
                    ServerPlayer player = context.serverPlayer(server);
                    player.setItemSlot(EquipmentSlot.HEAD, AllItems.GOGGLES.asStack());
                    player.inventoryMenu.broadcastChanges();
                });
        fly(script);
        script.server(TAG + "run both creative motors at " + MOTOR_RPM + " RPM",
                        (server, context) -> setMotor(server, context, DOCK_1, MOTOR_RPM))
                .server(TAG + "crane 2's motor too", (server, context) -> setMotor(server, context, DOCK_2, MOTOR_RPM))
                .serverUntil(TAG + "wait until every dock turns and none is overstressed", this::powered,
                        POWER_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until all three cranes are parked", this::parked, PARKED_TIMEOUT_TICKS);
        fitBlueBeacon(script);
        script.until(TAG + "wait until the client has every dock and both beacons", this::clientReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "take the item census of the scene", this::takeCensus)
                .client(TAG + "start the per-frame check of every crane's lights", watch::start)
                .waitTicks(SETTLE_TICKS);
    }

    private void clearArea(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!level.isLoaded(new BlockPos(0, level.getMinBuildHeight(), 0)))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        level.setDayTime(NIGHT);
        BlockPos ground = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        BlockPos origin = ground.above(RAISE);
        context.setOrigin(origin);
        censusBox = AABB.encapsulatingFullBlocks(origin.offset(-2, -RAISE - 1, -7), origin.offset(RAILS_A + 2, 8,
                RAILS_B + 2)).inflate(1.0);
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(CLEAR_X_MIN, -RAISE, CLEAR_Z_MIN),
                origin.offset(CLEAR_X_MAX, CLEAR_HEIGHT, CLEAR_Z_MAX)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
        set(level, origin.offset(DOCK_1).below(), creativeMotor());
        set(level, origin.offset(DOCK_2).below(), creativeMotor());
    }

    private static BlockState creativeMotor() {
        return AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP);
    }

    private void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos o = context.origin();
        motor(level, o.offset(DOCK_1).below()).generatedSpeed.setValue(0);
        motor(level, o.offset(DOCK_2).below()).generatedSpeed.setValue(0);

        // Aisle A: controller, dock 1, rails with the door's sill, crane 2's dock facing back.
        set(level, o.offset(CONTROLLER), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.EAST));
        set(level, o.offset(DOCK_1), dockFacing(Direction.EAST));
        for (int x = 1; x <= RAILS_A; x++)
            if (x != DOOR_X)
                set(level, o.offset(x, 0, 0), WarehouseRailBlock.along(Direction.Axis.X));
        set(level, o.offset(DOOR_X, 0, 0), WareworksBlocks.CRANE_DOOR_SILL.getDefaultState()
                .setValue(WarehouseRailBlock.AXIS, Direction.Axis.X));
        for (int y = 1; y <= DOOR_PARTS; y++)
            set(level, o.offset(DOOR_X, y, 0), WareworksBlocks.CRANE_DOOR.getDefaultState()
                    .setValue(CraneDoorBlock.AXIS, Direction.Axis.X));
        for (int y = 0; y <= DOOR_PARTS + 1; y++)
            for (int z : new int[] {-2, -1, 1})
                set(level, o.offset(DOOR_X, y, z), Blocks.STONE.defaultBlockState());
        set(level, o.offset(DOOR_X, DOOR_PARTS + 1, 0), Blocks.STONE.defaultBlockState());
        set(level, o.offset(DOCK_2), dockFacing(Direction.WEST));

        // Aisle B: south from the junction to crane 3's dock facing back north.
        for (int z = 1; z <= RAILS_B; z++)
            set(level, o.offset(JUNCTION_X, 0, z), WarehouseRailBlock.along(Direction.Axis.Z));
        set(level, o.offset(DOCK_3), dockFacing(Direction.NORTH));

        // North of aisle A: input, the empty rack crane 1 heads for, terminal, the full rack of iron.
        set(level, o.offset(INPUT), input());
        rack(level, o.offset(STUCK_RACK), o.offset(STUCK_CHEST));
        set(level, o.offset(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, Direction.SOUTH));
        rack(level, o.offset(IRON_RACK), o.offset(IRON_CHEST));
        IItemHandler iron = handlerAt(level, o.offset(IRON_CHEST));
        for (int slot = 0; slot < CHEST_SLOTS; slot++) {
            ItemStack rest = ItemHandlerHelper.insertItem(iron, new ItemStack(Items.IRON_INGOT, STACK), false);
            if (!rest.isEmpty())
                throw new VisualTestException("the iron chest refused " + rest);
        }

        // The tank behind the beam's sweep: light blue stained glass in front of water, and a glass screen beside it.
        for (int x = 5; x <= 10; x++)
            for (int y = 0; y <= 6; y++) {
                set(level, o.offset(x, y, -6), Blocks.STONE.defaultBlockState());
                if (x == 5 || x == 10 || y == 0)
                    set(level, o.offset(x, y, -5), Blocks.STONE.defaultBlockState());
                else if (y <= 5)
                    set(level, o.offset(x, y, -5), Blocks.WATER.defaultBlockState());
                if (x > 5 && x < 10 && y > 0)
                    set(level, o.offset(x, y, -4), Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
            }
        for (int x = 11; x <= 12; x++)
            for (int y = 1; y <= 6; y++)
                set(level, o.offset(x, y, -4), Blocks.MAGENTA_STAINED_GLASS.defaultBlockState());

        buildPowerTrain(level, o);
        LOGGER.info(PREFIX + TAG + "built at {}: aisle A x 1..{} (door at {}, {} parts), crane 2 at {}, aisle B to {}; "
                + "input {}, racks {} and {}, terminal {}; crane 3 on {} wheels at {} RPM", o, RAILS_A, DOOR_X,
                DOOR_PARTS, DOCK_2, DOCK_3, INPUT, STUCK_RACK, IRON_RACK, TERMINAL, WHEELS, CRANE_3_RPM);
    }

    /** Crane 3's power train, as the {@code restart} scenario builds it: wheels last, then the water. */
    private static void buildPowerTrain(ServerLevel level, BlockPos o) {
        set(level, o.offset(GEARBOX), AllBlocks.GEARBOX.getDefaultState()
                .setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X));
        for (int z = 1; z < TRAIN_Z; z++)
            set(level, o.offset(GEARBOX.south(z)), shaft(Direction.Axis.Z));
        set(level, o.offset(COG), AllBlocks.LARGE_COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS,
                Direction.Axis.Z));
        set(level, o.offset(SPEED_CONTROLLER), AllBlocks.ROTATION_SPEED_CONTROLLER.getDefaultState()
                .setValue(SpeedControllerBlock.HORIZONTAL_AXIS, Direction.Axis.X));
        set(level, o.offset(SPEED_CONTROLLER.west()), shaft(Direction.Axis.X));
        for (int i = 0; i < WHEELS; i++)
            placeWheel(level, o, i);
        for (int i = 0; i < WHEELS; i++) {
            BlockPos wheel = o.offset(wheel(i));
            for (int z = -CHANNEL_BEFORE; z <= CHANNEL_AFTER; z++) {
                BlockPos cell = new BlockPos(wheel.getX(), o.getY() - RAISE - 1, o.getZ() + COG.getZ() + z);
                set(level, cell, z == -CHANNEL_BEFORE ? Blocks.WATER.defaultBlockState()
                        : Blocks.AIR.defaultBlockState());
            }
        }
        if (!(level.getBlockEntity(o.offset(SPEED_CONTROLLER)) instanceof SpeedControllerBlockEntity controller))
            throw new VisualTestException("the rotation speed controller is missing");
        controller.targetSpeed.setValue(CRANE_3_RPM);
    }

    private static BlockPos wheel(int index) {
        return SPEED_CONTROLLER.west(2 + index);
    }

    private static void placeWheel(ServerLevel level, BlockPos o, int index) {
        set(level, o.offset(wheel(index)), AllBlocks.LARGE_WATER_WHEEL.getDefaultState()
                .setValue(RotatedPillarKineticBlock.AXIS, Direction.Axis.X));
    }

    private static BlockState shaft(Direction.Axis axis) {
        return AllBlocks.SHAFT.getDefaultState().setValue(RotatedPillarKineticBlock.AXIS, axis);
    }

    private static BlockState dockFacing(Direction facing) {
        return WareworksBlocks.STACKER_CRANE.getDefaultState().setValue(HorizontalKineticBlock.HORIZONTAL_FACING,
                facing);
    }

    private static BlockState input() {
        return WareworksBlocks.WAREHOUSE_INPUT.getDefaultState().setValue(WarehouseInputBlock.FACING, Direction.SOUTH);
    }

    private static BlockState rackInterface() {
        return WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, Direction.NORTH);
    }

    private static void rack(ServerLevel level, BlockPos rack, BlockPos chest) {
        set(level, chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
        set(level, rack, rackInterface());
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
    }

    private boolean sceneReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos o = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                o.offset(CONTROLLER));
        if (controller == null)
            return false;
        for (KnownDock known : DOCKS)
            if (WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, o.offset(known.pos())) == null)
                return false;
        boolean ready = controller.status() == ControllerStatus.READY && !controller.isMembershipDirty()
                && controller.pendingSnapshotCount() == 0 && controller.craneCount() == DOCKS.size()
                && dock(level, o.offset(DOCK_2)).isMember() && dock(level, o.offset(DOCK_3)).isMember()
                && controller.storageLocations().size() == 2 && controller.inputStations().size() == 1
                && controller.outputStations().size() == 1;
        if (ready)
            LOGGER.info(PREFIX + TAG + "warehouse ready: {} cranes {}", controller.craneCount(),
                    controller.craneMembers());
        return ready;
    }

    private boolean powered(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        StackerCraneBlockEntity two = dock(level, context.origin().offset(DOCK_2));
        StackerCraneBlockEntity three = dock(level, context.origin().offset(DOCK_3));
        boolean ok = Math.abs(one.getSpeed()) == MOTOR_RPM && Math.abs(two.getSpeed()) == MOTOR_RPM
                && Math.abs(three.getSpeed()) == CRANE_3_RPM && !three.isOverStressed()
                && three.pauseReason() == CranePauseReason.NONE;
        if (ok)
            check(true, "every dock turns; crane 3 at " + CRANE_3_RPM + " RPM on two water wheels is not overstressed",
                    describe(three));
        return ok;
    }

    /** Crane 3's blue beacon goes in with a real click from its item on the dock's top face. */
    private void fitBlueBeacon(VisualScript script) {
        script.server(TAG + "the player holds a blue Crane Beacon", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            player.getInventory().selected = 0;
            player.setItemInHand(InteractionHand.MAIN_HAND, blueBeacon());
            player.inventoryMenu.broadcastChanges();
        }).until(TAG + "the client holds the beacon too", context -> context.minecraft().player != null
                && context.minecraft().player.getMainHandItem().is(WareworksItems.CRANE_BEACON.get()),
                SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, dockClick("dock 3 with the blue beacon"));
        script.serverUntil(TAG + "wait until dock 3 holds the blue beacon", (server, context) -> {
            ItemStack beacon = dock(server.overworld(), context.origin().offset(DOCK_3)).beacon();
            return !beacon.isEmpty() && CraneBeaconItem.colorOf(beacon) == BLUE;
        }, SYNC_TIMEOUT_TICKS).server(TAG + "CHECK the click fitted the blue beacon", (server, context) -> {
            StackerCraneBlockEntity three = dock(server.overworld(), context.origin().offset(DOCK_3));
            check(three.facing() == Direction.NORTH && three.isMember(),
                    "a real click with a blue Crane Beacon fitted it to dock 3, which kept its aisle",
                    String.format(Locale.ROOT, "beacon #%06X facing %s member %s", CraneBeaconItem.colorOf(
                            three.beacon()), three.facing(), three.isMember()));
        });
        GoggleShots.reach(script, NAME, 0.0);
        fly(script);
    }

    private static ItemStack blueBeacon() {
        ItemStack stack = WareworksItems.CRANE_BEACON.asStack();
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(BLUE, true));
        return stack;
    }

    private static ArmVisualScenario.Click dockClick(String label) {
        return new ArmVisualScenario.Click(label, DOCK_3, Direction.UP, DOCK_STRIP, DOCK_CLICK_EYE);
    }

    private boolean clientReady(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return false;
        BlockPos o = context.origin();
        if (!(level.getBlockEntity(o.offset(DOCK_1)) instanceof StackerCraneBlockEntity one)
                || !(level.getBlockEntity(o.offset(DOCK_2)) instanceof StackerCraneBlockEntity two)
                || !(level.getBlockEntity(o.offset(DOCK_3)) instanceof StackerCraneBlockEntity three))
            return false;
        return one.beacon().isEmpty() && !two.beacon().isEmpty() && CraneBeaconItem.colorOf(three.beacon()) == BLUE
                && two.isMember() && three.isMember() && !three.beacon().isEmpty();
    }

    private void takeCensus(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!SceneItemCensus.isFullyLoaded(level, censusBox))
            throw new VisualTestException("the census box " + censusBox + " is not fully loaded");
        conserved = SceneItemCensus.take(level, censusBox);
        LOGGER.info(PREFIX + TAG + "baseline census {}", SceneItemCensus.describe(conserved));
    }

    private void census(MinecraftServer server, String when) {
        SceneItemCensus.assertEquals(server.overworld(), censusBox, conserved, TAG + when);
        check(true, "census exact " + when, SceneItemCensus.describe(conserved));
    }

    // =================================================================================================================
    // passes
    // =================================================================================================================

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        fly(script);
        if (pass == VisualPass.FLYWHEEL) {
            ready(script, "");
            stuck(script);
            working(script);
            overstressed(script);
            dark(script);
            configOff(script);
            goggles(script);
            wrench(script);
            return;
        }
        script.server(TAG + "fit the blue beacon to crane 3 again for pass 2", (server, context) ->
                        dock(server.overworld(), context.origin().offset(DOCK_3)).setBeacon(blueBeacon()))
                .client(TAG + "expect the blue beacon on crane 3 again", context -> fitted.put(CRANE_3.name(), BLUE))
                .until(TAG + "the client has the blue beacon again", context -> !clientDock(context, DOCK_3).beacon()
                        .isEmpty(), SYNC_TIMEOUT_TICKS);
        ready(script, "");
        shownAtWork(script);
        script.client(TAG + "verdict", this::verdict);
    }

    @Override
    public String status(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            return "no level";
        StringBuilder status = new StringBuilder();
        for (KnownDock dock : DOCKS) {
            if (level.getBlockEntity(context.origin().offset(dock.pos())) instanceof StackerCraneBlockEntity crane) {
                status.append(String.format(Locale.ROOT, "%s x=%.2f phase=%s lamp=%s pause=%s stuck=%s beacon=%s; ",
                        dock.name(), crane.craneState().pose().x(), crane.craneState().phase(), crane.lampState(),
                        crane.pauseReason(), crane.isStuck(), crane.beacon().isEmpty() ? "-"
                                : String.format(Locale.ROOT, "%06X", CraneBeaconItem.colorOf(crane.beacon()))));
            }
        }
        status.append("gameTime=").append(level.getGameTime()).append(" lights=")
                .append(WareworksClientConfig.showCraneLights());
        return status.toString();
    }

    // --- act 1: ready -----------------------------------------------------------------------------------------------

    private void ready(VisualScript script, String suffix) {
        script.serverUntil(TAG + "wait until all three cranes are parked", this::parked, PARKED_TIMEOUT_TICKS)
                .until(TAG + "the client shows all three cranes READY", context -> allClient(context,
                        CraneLampState.READY), SYNC_TIMEOUT_TICKS)
                .camera(OVERVIEW);
        window(script, "ready", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.READY, CRANE_3,
                CraneLampState.READY), false);
        script.shot("cranelights-ready" + suffix).camera(LOW).shot("cranelights-ready-low" + suffix).camera(HEADS)
                .shot("cranelights-ready-heads" + suffix);
    }

    // --- act 2: crane 1 cut off until it is stuck --------------------------------------------------------------------

    /**
     * Crane 1 takes 64 cobblestone from the input towards the empty rack at 5. While it carries, before position
     * {@value #CUT_BEFORE_X}, a server tick breaks the input and the rack's interface: the only other rack is full,
     * so the crane holds its load with nowhere to go and is stuck after the clock's 100 ticks.
     */
    private void stuck(VisualScript script) {
        script.server(TAG + "feed 64 cobblestone into the input and watch crane 1 on every tick", (server, context) -> {
                    cutAt = "";
                    IItemHandler input = handlerAt(server.overworld(), context.origin().offset(INPUT));
                    ItemStack rest = ItemHandlerHelper.insertItem(input, new ItemStack(Items.COBBLESTONE, STACK),
                            false);
                    if (!rest.isEmpty())
                        throw new VisualTestException("the input refused " + rest);
                    conserved = SceneItemCensus.plus(conserved, ItemKey.of(Items.COBBLESTONE), STACK);
                    tickWatch = ServerTickWatch.start(NAME, tick -> cutOff(tick, context));
                })
                .serverUntil(TAG + "wait until crane 1 is cut off while it carries", (server, context) -> {
                    Objects.requireNonNull(tickWatch).check();
                    return !cutAt.isEmpty();
                }, TRIP_TIMEOUT_TICKS)
                .server(TAG + "stop the tick watch", (server, context) -> Objects.requireNonNull(tickWatch).stop())
                .serverUntil(TAG + "wait until crane 1 is stuck", (server, context) ->
                        dock(server.overworld(), context.origin().offset(DOCK_1)).isStuck(), STUCK_TIMEOUT_TICKS)
                .server(TAG + "CHECK crane 1 is stuck holding its load", (server, context) -> {
                    StackerCraneBlockEntity one = dock(server.overworld(), context.origin().offset(DOCK_1));
                    check(one.isStuck() && one.lampState() == CraneLampState.FAULT
                                    && one.heldItems().totalCount() == STACK,
                            "crane 1, cut off with a load and nowhere to put it, is stuck: lamp FAULT on the server",
                            "cut at " + cutAt + "; now " + describe(one));
                    census(server, "with crane 1 stuck");
                })
                .until(TAG + "the client knows crane 1 is stuck", context -> clientDock(context, DOCK_1).isStuck()
                        && clientDock(context, DOCK_1).lampState() == CraneLampState.FAULT, SYNC_TIMEOUT_TICKS)
                .camera(LOW);
        window(script, "stuck, blinking", Map.of(CRANE_1, CraneLampState.FAULT, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.READY), false);
        freezeAtFault(script, DOCK_1);
        script.camera("stuck", context -> stuckView(context));
        litWindow(script, "stuck, lit half", Map.of(CRANE_1, CraneLampState.FAULT, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.READY));
        litShot(script, "cranelights-stuck");
        script.freeze(false)
                .server(TAG + "put the rack's interface and the input back", (server, context) -> {
                    set(server.overworld(), context.origin().offset(STUCK_RACK), rackInterface());
                    set(server.overworld(), context.origin().offset(INPUT), input());
                })
                .serverUntil(TAG + "wait until crane 1 stored its load in the rack and is parked again",
                        (server, context) -> parked(server, context) && count(server.overworld(),
                                context.origin().offset(STUCK_CHEST), Items.COBBLESTONE) == STACK, TRIP_TIMEOUT_TICKS)
                .server(TAG + "CHECK crane 1 is no longer stuck", (server, context) -> {
                    StackerCraneBlockEntity one = dock(server.overworld(), context.origin().offset(DOCK_1));
                    check(!one.isStuck() && one.lampState() == CraneLampState.READY,
                            "with the rack back crane 1 stored its load and is READY again", describe(one));
                    census(server, "after crane 1 stored its load");
                });
    }

    private void cutOff(MinecraftServer server, VisualContext context) {
        if (!cutAt.isEmpty())
            return;
        ServerLevel level = server.overworld();
        StackerCraneBlockEntity one = dock(level, context.origin().offset(DOCK_1));
        if (one.craneState().phase() != CranePhase.TRAVEL_TO_TARGET || one.heldItems().isEmpty())
            return;
        double x = one.craneState().pose().x();
        if (x < CUT_FROM_X)
            return;
        if (x >= CUT_BEFORE_X)
            throw new VisualTestException("crane 1 passed position " + CUT_BEFORE_X + " unseen: " + describe(one));
        level.setBlockAndUpdate(context.origin().offset(INPUT), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(context.origin().offset(STUCK_RACK), Blocks.AIR.defaultBlockState());
        cutAt = describe(one);
        LOGGER.info(PREFIX + TAG + "input and rack broken with crane 1 at {}", cutAt);
    }

    private CameraView stuckView(VisualContext context) {
        double x = clientDock(context, DOCK_1).craneState().pose().x();
        return CameraView.of("stuck", x + 0.5 - 1.5, 4.2, -3.6, x + 0.5, 1.2, 0.5);
    }

    // --- act 3: a terminal order through the door --------------------------------------------------------------------

    private void working(VisualScript script) {
        script.server(TAG + "census before the order", (server, context) -> census(server, "before the order"));
        fly(script);
        script.camera(AT_TERMINAL)
                .server(TAG + "open the terminal screen", (server, context) -> {
                    WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL
                            .getNullable(server.overworld(), context.origin().offset(TERMINAL));
                    if (terminal == null || !terminal.openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the terminal screen could not be opened");
                })
                .until(TAG + "wait for the screen with the iron", context -> context.minecraft().screen
                        instanceof WarehouseTerminalScreen terminal && terminal.hasStock()
                        && !terminal.matchingEntries().isEmpty(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS);
        ArmVisualScenario.untilOrFail(script, TAG + "scroll the amount field to " + STACK, context -> {
            ScrollInput input = ScreenInput.terminalAmount(screen(context));
            int state = input.getState();
            if (state == STACK)
                return true;
            ScreenInput.scroll(context.minecraft(), ScreenInput.centre(input), state < STACK ? 1 : -1);
            return false;
        }, AMOUNT_TIMEOUT_TICKS, context -> "the amount field shows " + ScreenInput.terminalAmount(screen(context))
                .getState());
        script.server(TAG + "watch crane 2 on every tick: freeze it in the door, then in front of the tank",
                        (server, context) -> {
                            frozenAt = -1L;
                            tickWatch = ServerTickWatch.start(NAME, tick -> freezeInTheDoor(tick, context));
                        })
                .client(TAG + "click the iron at the terminal", context -> {
                    ScreenInput.Point cell = cellOf(context, ItemKey.of(Items.IRON_INGOT));
                    ScreenInput.click(context.minecraft(), cell);
                    LOGGER.info(PREFIX + TAG + "clicked the iron at {} asking for x{}", cell,
                            ScreenInput.terminalAmount(screen(context)).getState());
                })
                .client(TAG + "close the terminal screen", context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null)
                        player.closeContainer();
                })
                .until(TAG + "the screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .serverUntil(TAG + "wait until crane 2 stands in the door and the ticks are frozen", (server, context)
                        -> {
                    Objects.requireNonNull(tickWatch).check();
                    return frozenAt >= 0;
                }, TRIP_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen door moment", this::clientFrozen, SYNC_TIMEOUT_TICKS);
        ArmVisualScenario.untilOrFail(script, TAG + "the client draws crane 2 in the door at work", context -> {
                    StackerCraneBlockEntity two = clientDock(context, DOCK_2);
                    return Math.abs(two.craneState().pose().x() - DOOR_X) <= IN_DOOR
                            && two.lampState() == CraneLampState.WORKING;
                }, SYNC_TIMEOUT_TICKS, context -> "client crane 2 " + describe(clientDock(context, DOCK_2))
                        + " target " + clientDock(context, DOCK_2).craneState().target());
        script
                .server(TAG + "CHECK crane 2 took the order", (server, context) -> {
                    StackerCraneBlockEntity two = dock(server.overworld(), context.origin().offset(DOCK_2));
                    check(two.currentJob().filter(job -> job.key().equals(ItemKey.of(Items.IRON_INGOT))).isPresent()
                                    && two.lampState() == CraneLampState.WORKING,
                            "crane 2 fetches the iron through the door: lamp WORKING on the server", describe(two));
                })
                .camera(DOOR_WEST);
        window(script, "working in the door", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.WORKING,
                CRANE_3, CraneLampState.READY), false);
        script.shot("cranelights-door").camera(DOOR_LIP).shot("cranelights-door-lip")
                .server(TAG + "now freeze crane 2 when it carries in front of the tank", (server, context) -> {
                    Objects.requireNonNull(tickWatch).stop();
                    frozenAt = -1L;
                    tickWatch = ServerTickWatch.start(NAME, tick -> freezeAtTheTank(tick, context));
                })
                .freeze(false)
                .serverUntil(TAG + "wait until crane 2 carries the iron in front of the tank", (server, context) -> {
                    Objects.requireNonNull(tickWatch).check();
                    return frozenAt >= 0;
                }, TRIP_TIMEOUT_TICKS)
                .until(TAG + "the client sees the frozen tank moment", this::clientFrozen, SYNC_TIMEOUT_TICKS)
                .server(TAG + "stop the tick watch and check the census mid-carry", (server, context) -> {
                    Objects.requireNonNull(tickWatch).stop();
                    census(server, "while crane 2 carries the iron");
                })
                .camera(TANK);
        window(script, "carrying at work", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.WORKING,
                CRANE_3, CraneLampState.READY), false);
        // The beam turns with the render time: three shots a few ticks apart catch it at different angles.
        script.shot("cranelights-working-tank").waitTicks(3).shot("cranelights-working-tank-b").waitTicks(4)
                .shot("cranelights-working-tank-c").camera(OVERVIEW).shot("cranelights-working")
                .freeze(false)
                .serverUntil(TAG + "wait until the iron is in the terminal and crane 2 is parked again",
                        (server, context) -> parked(server, context) && buffered(server, context) == STACK,
                        PARKED_TIMEOUT_TICKS)
                .server(TAG + "census after the order", (server, context) -> census(server, "after the order"))
                .until(TAG + "the client has crane 2 back at rest", context -> {
                    StackerCraneBlockEntity two = clientDock(context, DOCK_2);
                    return two.craneState().phase() == CranePhase.IDLE
                            && two.craneState().pose().equals(two.craneState().target());
                }, SYNC_TIMEOUT_TICKS)
                .client(TAG + "CHECK the idle client crane 2 is READY after its real trip", context -> {
                    StackerCraneBlockEntity two = clientDock(context, DOCK_2);
                    CranePose pose = two.craneState().pose();
                    check(two.lampState() == CraneLampState.READY && pose.equals(two.craneState().target())
                                    && Math.abs(pose.x() - two.homePose().x()) < 1e-6,
                            "after a real trip the idle client crane (pose equals target, at home) shows READY",
                            "client crane 2 " + describe(two));
                })
                .camera(OVERVIEW);
        window(script, "ready after the trip", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.READY), false);
    }

    private void freezeInTheDoor(MinecraftServer server, VisualContext context) {
        if (frozenAt >= 0)
            return;
        StackerCraneBlockEntity two = dock(server.overworld(), context.origin().offset(DOCK_2));
        double lead = DOOR_X - two.craneState().pose().x();
        if (two.craneState().phase() != CranePhase.TRAVEL_TO_SOURCE || lead < DOOR_LEAD_FROM || lead > DOOR_LEAD_TO)
            return;
        freezeNow(server, two);
    }

    private void freezeAtTheTank(MinecraftServer server, VisualContext context) {
        if (frozenAt >= 0)
            return;
        StackerCraneBlockEntity two = dock(server.overworld(), context.origin().offset(DOCK_2));
        double x = two.craneState().pose().x();
        if (two.craneState().phase() != CranePhase.TRAVEL_TO_TARGET || two.heldItems().isEmpty() || x > TANK_FROM_X
                || x < TANK_TO_X)
            return;
        freezeNow(server, two);
    }

    private void freezeNow(MinecraftServer server, StackerCraneBlockEntity crane) {
        server.tickRateManager().setFrozen(true);
        frozenX = crane.craneState().pose().x();
        frozenAt = server.overworld().getGameTime();
        LOGGER.info(PREFIX + TAG + "frozen at game time {} with {}", frozenAt, describe(crane));
    }

    private int buffered(MinecraftServer server, VisualContext context) {
        if (!(server.overworld().getBlockEntity(context.origin().offset(TERMINAL))
                instanceof WarehouseStationBlockEntity terminal))
            throw new VisualTestException("the terminal is missing");
        return (int) terminal.bufferedItems().count(ItemKey.of(Items.IRON_INGOT));
    }

    private static WarehouseTerminalScreen screen(VisualContext context) {
        if (context.minecraft().screen instanceof WarehouseTerminalScreen terminal)
            return terminal;
        throw new VisualTestException("the terminal screen is not open: " + context.minecraft().screen);
    }

    private static ScreenInput.Point cellOf(VisualContext context, ItemKey key) {
        List<StockLine<ItemKey>> visible = screen(context).visibleEntries();
        for (int index = 0; index < visible.size(); index++)
            if (visible.get(index).key().equals(key))
                return ScreenInput.terminalCell(screen(context), index);
        throw new VisualTestException("the grid shows no " + key + ": " + visible.size() + " cells");
    }

    // --- act 4: crane 3 overstressed ----------------------------------------------------------------------------------

    private void overstressed(VisualScript script) {
        script.server(TAG + "break one of crane 3's two water wheels", (server, context) ->
                        server.overworld().destroyBlock(context.origin().offset(wheel(WHEELS - 1)), false))
                .serverUntil(TAG + "wait until crane 3 is overstressed", (server, context) -> dock(server.overworld(),
                        context.origin().offset(DOCK_3)).pauseReason() == CranePauseReason.OVERSTRESSED,
                        POWER_TIMEOUT_TICKS)
                .server(TAG + "CHECK crane 3 overstressed", (server, context) -> {
                    StackerCraneBlockEntity three = dock(server.overworld(), context.origin().offset(DOCK_3));
                    check(three.isOverStressed() && three.lampState() == CraneLampState.FAULT,
                            "one wheel cannot carry crane 3: overstressed, lamp FAULT on the server", describe(three));
                })
                .until(TAG + "the client shows crane 3 in FAULT", context -> clientDock(context, DOCK_3).lampState()
                        == CraneLampState.FAULT, SYNC_TIMEOUT_TICKS)
                .camera(CRANE_3_VIEW);
        window(script, "overstressed, blinking", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.FAULT), false);
        freezeAtFault(script, DOCK_3);
        litWindow(script, "overstressed, lit half", Map.of(CRANE_1, CraneLampState.READY, CRANE_2,
                CraneLampState.READY, CRANE_3, CraneLampState.FAULT));
        litShot(script, "cranelights-fault");
        script.camera(OVERVIEW);
        litShot(script, "cranelights-fault-overview");
        script.freeze(false)
                .server(TAG + "put the wheel back", (server, context) -> placeWheel(server.overworld(),
                        context.origin(), WHEELS - 1))
                .serverUntil(TAG + "wait until crane 3 runs again", (server, context) -> {
                    StackerCraneBlockEntity three = dock(server.overworld(), context.origin().offset(DOCK_3));
                    return !three.isOverStressed() && three.pauseReason() == CranePauseReason.NONE
                            && three.lampState() == CraneLampState.READY;
                }, POWER_TIMEOUT_TICKS)
                .until(TAG + "the client shows crane 3 READY again", context -> clientDock(context, DOCK_3)
                        .lampState() == CraneLampState.READY, SYNC_TIMEOUT_TICKS);
    }

    /**
     * Freezes the ticks while the crane at {@code dockPos} shows FAULT, and waits until the client has that very game
     * time (the server's time packet sets it while frozen). The blink goes on: it runs on the client's animation ticks
     * ({@code AnimationTickHolder}), not on the frozen game time.
     */
    private void freezeAtFault(VisualScript script, BlockPos dockPos) {
        script.serverUntil(TAG + "freeze the ticks while the crane shows FAULT", (server, context) -> {
            if (dock(server.overworld(), context.origin().offset(dockPos)).lampState() != CraneLampState.FAULT)
                return false;
            server.tickRateManager().setFrozen(true);
            frozenAt = server.overworld().getGameTime();
            LOGGER.info(PREFIX + TAG + "frozen in FAULT at game time {}", frozenAt);
            return true;
        }, SYNC_TIMEOUT_TICKS)
                .until(TAG + "the client is frozen at the server's game time", context -> clientFrozen(context)
                        && level(context).getGameTime() == frozenAt, SYNC_TIMEOUT_TICKS);
    }

    /** The blink's phase on the client now: {@code 0..}{@value #SPEC_BLINK_HALF}{@code -1} is the lit half. */
    private static long blinkPhase(VisualContext context) {
        return Math.floorMod(AnimationTickHolder.getTicks(level(context)), 2L * SPEC_BLINK_HALF);
    }

    /** A window of frames that starts at the first tick of the lit half, so a FAULT lamp is lit in every frame. */
    private void litWindow(VisualScript script, String what, Map<KnownDock, CraneLampState> expected) {
        script.until(TAG + "wait for the start of the lit half of the blink", context -> blinkPhase(context)
                == LIT_WINDOW_PHASE, 4 * SPEC_BLINK_HALF);
        window(script, what, expected, true);
    }

    /** A shot taken early in the lit half of the blink. */
    private void litShot(VisualScript script, String label) {
        script.until(TAG + "wait for the lit half of the blink for " + label, context -> blinkPhase(context)
                <= LIT_SHOT_LAST_PHASE, 4 * SPEC_BLINK_HALF)
                .shot(label);
    }

    private boolean clientFrozen(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        return level != null && level.tickRateManager().isFrozen();
    }

    // --- act 5: crane 2 without rotation ------------------------------------------------------------------------------

    private void dark(VisualScript script) {
        script.server(TAG + "stop crane 2's motor", (server, context) -> setMotor(server, context, DOCK_2, 0))
                .serverUntil(TAG + "wait until crane 2 has no rotation", (server, context) -> dock(server.overworld(),
                        context.origin().offset(DOCK_2)).pauseReason() == CranePauseReason.NO_ROTATION,
                        POWER_TIMEOUT_TICKS)
                .until(TAG + "the client shows crane 2 DARK", context -> clientDock(context, DOCK_2).lampState()
                        == CraneLampState.DARK, SYNC_TIMEOUT_TICKS)
                .camera(CRANE_2_HOME);
        window(script, "dark", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.DARK, CRANE_3,
                CraneLampState.READY), false);
        script.shot("cranelights-dark").camera(OVERVIEW).shot("cranelights-dark-overview")
                .server(TAG + "crane 2's motor turns again", (server, context) -> setMotor(server, context, DOCK_2,
                        MOTOR_RPM))
                .until(TAG + "the client shows crane 2 READY again", context -> clientDock(context, DOCK_2).lampState()
                        == CraneLampState.READY, POWER_TIMEOUT_TICKS);
    }

    // --- act 6: the client config switched off ----------------------------------------------------------------------

    private void configOff(VisualScript script) {
        script.client(TAG + "switch showCraneLights off, in memory only", context -> setShowLights(false))
                .camera(OVERVIEW);
        hiddenWindow(script);
        script.shot("cranelights-config-off").camera(HEADS).shot("cranelights-config-off-heads")
                .client(TAG + "switch showCraneLights on again", context -> setShowLights(true));
        window(script, "lights on again", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.READY), false);
    }

    private static void setShowLights(boolean show) {
        if (!WareworksClientConfig.CLIENT_SPEC.isLoaded())
            throw new VisualTestException("the client config wareworks-client.toml is not loaded");
        WareworksClientConfig.CLIENT.showCraneLights.set(show);
        if (WareworksClientConfig.showCraneLights() != show)
            throw new VisualTestException("showCraneLights still reads " + !show);
        LOGGER.info(PREFIX + TAG + "showCraneLights = {} (in memory, not saved)", show);
    }

    // --- act 7: goggles -----------------------------------------------------------------------------------------------

    private void goggles(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        fly(script);
        goggleShot(script, "");
        language.switchTo(script, TAG, GERMAN);
        fly(script);
        goggleShot(script, "-de");
        language.switchTo(script, TAG, ENGLISH);
        fly(script);
        GoggleShots.reach(script, NAME, 0.0);
    }

    private void goggleShot(VisualScript script, String suffix) {
        GoggleShots.shot(script, NAME, DOCK_3_GOGGLES, "cranelights-goggles" + suffix, origin -> origin.offset(DOCK_3),
                context -> !clientDock(context, DOCK_3).beacon().isEmpty(), context -> {
                    String selected = context.minecraft().getLanguageManager().getSelected();
                    List<String> three = GoggleShots.lines(context, context.origin().offset(DOCK_3));
                    String line = CraneGoggleInfo.beaconLine(clientDock(context, DOCK_3).beacon()).component()
                            .getString();
                    String blue = net.minecraft.network.chat.Component.translatable("color.minecraft.blue")
                            .getString();
                    GoggleShots.requireLine(three, line);
                    GoggleShots.requireLine(three, blue);
                    List<String> one = GoggleShots.lines(context, context.origin().offset(DOCK_1));
                    GoggleShots.requireNoLine(one, beaconLabel());
                    check(true, "dock 3's goggles name its blue beacon, dock 1's have no beacon line [" + selected
                            + "]", line + " | dock 1: " + String.join(" / ", one));
                });
    }

    /** The beacon line's text up to its placeholder, in the selected language. */
    private static String beaconLabel() {
        String text = net.minecraft.locale.Language.getInstance()
                .getOrDefault(WareworksLang.key(WareworksLang.GOGGLES_CRANE_BEACON));
        String label = text.split("%(\\d+\\$)?s")[0].trim();
        if (label.isEmpty())
            throw new VisualTestException("the beacon goggle line starts with its placeholder: " + text);
        return label;
    }

    // --- act 8: the wrench takes the beacon out -----------------------------------------------------------------------

    private void wrench(VisualScript script) {
        script.server(TAG + "the player holds a wrench", (server, context) -> {
            ServerPlayer player = context.serverPlayer(server);
            player.getInventory().selected = 0;
            player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
            player.inventoryMenu.broadcastChanges();
        }).until(TAG + "the client holds the wrench too", context -> context.minecraft().player != null
                && context.minecraft().player.getMainHandItem().is(AllItems.WRENCH.get()), SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, dockClick("dock 3 with the wrench"));
        script.serverUntil(TAG + "wait until dock 3 has no beacon", (server, context) -> dock(server.overworld(),
                        context.origin().offset(DOCK_3)).beacon().isEmpty(), SYNC_TIMEOUT_TICKS)
                .server(TAG + "CHECK the wrench gave the blue beacon back and turned nothing", (server, context) -> {
                    StackerCraneBlockEntity three = dock(server.overworld(), context.origin().offset(DOCK_3));
                    ServerPlayer player = context.serverPlayer(server);
                    int beacons = 0;
                    int color = -1;
                    for (ItemStack stack : player.getInventory().items) {
                        if (stack.is(WareworksItems.CRANE_BEACON.get())) {
                            beacons += stack.getCount();
                            color = CraneBeaconItem.colorOf(stack);
                        }
                    }
                    check(beacons == 1 && color == BLUE && three.facing() == Direction.NORTH && three.isMember(),
                            "a real wrench click took the blue beacon out into the inventory; the dock kept its aisle",
                            String.format(Locale.ROOT, "%d beacon(s) #%06X in the inventory; dock facing %s member %s",
                                    beacons, color, three.facing(), three.isMember()));
                })
                .client(TAG + "expect no beacon on crane 3", context -> fitted.put(CRANE_3.name(), -1))
                .until(TAG + "the client has no beacon on crane 3", context -> clientDock(context, DOCK_3).beacon()
                        .isEmpty(), SYNC_TIMEOUT_TICKS);
        GoggleShots.reach(script, NAME, 0.0);
        fly(script);
        script.camera(CRANE_3_VIEW);
        window(script, "beacon taken out", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.READY,
                CRANE_3, CraneLampState.READY), false);
        script.shot("cranelights-wrenched");
    }

    // --- pass 2: a shown pose at work --------------------------------------------------------------------------------

    private void shownAtWork(VisualScript script) {
        script.freeze(true).client(TAG + "show crane 2 driving in front of the tank", context -> {
            StackerCraneBlockEntity two = clientDock(context, DOCK_2);
            CranePose home = two.homePose();
            if (!two.showClientPose(two.networkGeometry(), home.withXY(8.0, 0.0), home.withXY(7.0, 0.0),
                    CranePhase.TRAVEL_TO_TARGET, List.of()))
                throw new VisualTestException("cannot show crane 2 at 8");
        }).camera(TANK);
        window(script, "shown at work", Map.of(CRANE_1, CraneLampState.READY, CRANE_2, CraneLampState.WORKING,
                CRANE_3, CraneLampState.READY), false);
        // The beam turns with the render time, so a second shot a few ticks later catches it at another angle.
        script.shot("cranelights-shown-working-tank").waitTicks(5).shot("cranelights-shown-working-tank-b")
                .client(TAG + "show crane 2 at home again", context -> {
                    StackerCraneBlockEntity two = clientDock(context, DOCK_2);
                    CranePose home = two.homePose();
                    if (!two.showClientPose(two.networkGeometry(), home, home, CranePhase.IDLE, List.of()))
                        throw new VisualTestException("cannot show crane 2 at home");
                }).freeze(false);
    }

    // =================================================================================================================
    // windows
    // =================================================================================================================

    /**
     * A window of frames in which every crane must draw in every frame, each frame with the spec's colours for the
     * state the act expects; with {@code litHalf} a FAULT lamp must be lit in every frame (the frozen lit half).
     */
    private void window(VisualScript script, String what, Map<KnownDock, CraneLampState> expected, boolean litHalf) {
        script.client(TAG + "start a window of frames: " + what, context -> watch.beginWindow())
                .waitTicks(WINDOW_TICKS)
                .client(TAG + "CHECK the window: " + what, context -> checkWindow(context, what, expected, litHalf));
    }

    private void hiddenWindow(VisualScript script) {
        script.client(TAG + "start a window of frames: lights off", context -> watch.beginWindow())
                .waitTicks(WINDOW_TICKS)
                .client(TAG + "CHECK the window: lights off", context -> {
                    watch.check();
                    StringBuilder numbers = new StringBuilder(watch.windowFrames() + " frames; ");
                    boolean ok = watch.windowFrames() > 0;
                    for (KnownDock dock : DOCKS) {
                        List<DrawnLamps> frames = watch.windowFrames(dock.name());
                        ok &= frames.size() == watch.windowFrames() && frames.stream().noneMatch(DrawnLamps::shown);
                        numbers.append(dock.name()).append(" drew ").append(frames.size()).append(" frames, shown in ")
                                .append(frames.stream().filter(DrawnLamps::shown).count()).append("; ");
                    }
                    check(ok, "with showCraneLights off no crane draws a lamp or a beacon", numbers.toString());
                });
    }

    private void checkWindow(VisualContext context, String what, Map<KnownDock, CraneLampState> expected,
            boolean litHalf) {
        watch.check();
        StringBuilder numbers = new StringBuilder(watch.windowFrames() + " frames; ");
        boolean ok = watch.windowFrames() > 0;
        for (KnownDock dock : DOCKS) {
            CraneLampState state = expected.get(dock);
            int dye = fitted.get(dock.name());
            List<DrawnLamps> frames = watch.windowFrames(dock.name());
            boolean craneOk = frames.size() == watch.windowFrames()
                    && clientDock(context, dock.pos()).lampState() == state;
            for (DrawnLamps frame : frames)
                craneOk &= matchesSpec(frame, state, dye, litHalf);
            ok &= craneOk;
            DrawnLamps last = frames.isEmpty() ? null : frames.getLast();
            numbers.append(String.format(Locale.ROOT, "%s %s: %d frames, %s; ", dock.name(), state, frames.size(),
                    last == null ? "none" : describe(last)));
        }
        check(ok, "every frame of the window drew the spec's colours: " + what, numbers.toString());
    }

    /** The spec's colours, written out here: the drawn frame for a crane in {@code state} with a beacon dyed {@code dye}. */
    private static boolean matchesSpec(DrawnLamps frame, CraneLampState state, int dye, boolean litHalf) {
        if (!frame.shown())
            return false;
        boolean statusOk = switch (state) {
            case DARK -> frame.status() == 0;
            case READY -> frame.status() == SPEC_GREEN;
            case WORKING -> frame.status() == SPEC_YELLOW;
            case FAULT -> litHalf ? frame.status() == SPEC_RED : frame.status() == SPEC_RED || frame.status() == 0;
        };
        if (!statusOk)
            return false;
        if (dye < 0)
            return !frame.beaconDrawn();
        if (!frame.beaconDrawn())
            return false;
        int beacon = switch (state) {
            case FAULT -> SPEC_RED;
            case READY -> percent(dye, SPEC_READY_PERCENT);
            case WORKING, DARK -> dye;
        };
        boolean turns = state == CraneLampState.WORKING || state == CraneLampState.FAULT;
        return frame.beacon() == beacon && frame.beaconLit() == (state != CraneLampState.DARK) && frame.beam() == turns;
    }

    private static int percent(int rgb, int percent) {
        int red = ((rgb >> 16) & 0xFF) * percent / 100;
        int green = ((rgb >> 8) & 0xFF) * percent / 100;
        int blue = (rgb & 0xFF) * percent / 100;
        return red << 16 | green << 8 | blue;
    }

    private static String describeBeam(DrawnLamps frame) {
        return String.format(Locale.ROOT, "(yaw %.1f deg, front %.2f, back %.2f)", Math.toDegrees(frame.beamYaw()),
                frame.beamFront(), frame.beamBack());
    }

    private static String describe(DrawnLamps frame) {
        if (!frame.shown())
            return "hidden";
        return String.format(Locale.ROOT, "lamp #%06X beacon %s lit %s beam %s%s at %d", frame.status(),
                frame.beaconDrawn() ? String.format(Locale.ROOT, "#%06X", frame.beacon()) : "-", frame.beaconLit(),
                frame.beam(), frame.beam() ? " " + describeBeam(frame) : "", frame.animationTicks());
    }

    // =================================================================================================================
    // server helpers
    // =================================================================================================================

    private boolean parked(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        for (KnownDock known : DOCKS) {
            StackerCraneBlockEntity crane = dock(level, context.origin().offset(known.pos()));
            CranePose pose = crane.craneState().pose();
            CranePose home = crane.homePose();
            if (crane.craneState().phase() != CranePhase.IDLE || crane.currentJob().isPresent()
                    || !crane.heldItems().isEmpty() || pose.branch() != home.branch()
                    || Math.abs(pose.x() - home.x()) > 1e-6 || pose.arm() != CranePose.RETRACTED)
                return false;
        }
        return true;
    }

    private boolean allClient(VisualContext context, CraneLampState state) {
        for (KnownDock known : DOCKS)
            if (clientDock(context, known.pos()).lampState() != state)
                return false;
        return true;
    }

    private static void setMotor(MinecraftServer server, VisualContext context, BlockPos dockPos, int rpm) {
        motor(server.overworld(), context.origin().offset(dockPos).below()).generatedSpeed.setValue(rpm);
    }

    private void liftPlayer(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        BlockPos above = context.origin().above(FLY_HEIGHT);
        player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5, player.getYRot(),
                player.getXRot());
    }

    private void fly(VisualScript script) {
        RealClicks.fly(script, NAME);
    }

    private static long count(ServerLevel level, BlockPos pos, net.minecraft.world.item.Item item) {
        IItemHandler handler = handlerAt(level, pos);
        long total = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++)
            if (handler.getStackInSlot(slot).is(item))
                total += handler.getStackInSlot(slot).getCount();
        return total;
    }

    private static StackerCraneBlockEntity dock(ServerLevel level, BlockPos pos) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, pos);
        if (crane == null)
            throw new VisualTestException("the stacker crane dock at " + pos + " is missing");
        return crane;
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
        return String.format(Locale.ROOT, "x=%.3f y=%.2f phase=%s held=%d pause=%s stuck=%s lamp=%s speed=%.0f "
                        + "overstressed=%s", pose.x(), pose.y(), crane.craneState().phase(),
                crane.heldItems().totalCount(), crane.pauseReason(), crane.isStuck(), crane.lampState(),
                crane.getSpeed(), crane.isOverStressed());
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

    private synchronized void check(boolean ok, String what, String numbers) {
        LOGGER.info(PREFIX + TAG + "CHECK {} {} ({})", ok ? "PASS" : "FAIL", what, numbers);
        if (ok)
            passedChecks++;
        else
            failures.add(what + " (" + numbers + ")");
    }

    private void verdict(VisualContext context) {
        watch.check();
        check(watch.frames() > 0, "every crane drew its lights once in every frame, as CraneLampColors says for its "
                + "lamp state", watch.summary());
        check(watch.cutBeamDraws() > 0, "every beam ended at the first solid block and walls cut it short (crane 2 in "
                + "the door's wall)", watch.summary());
        watch.stop();
        synchronized (this) {
            if (!failures.isEmpty())
                throw new VisualTestException(failures.size() + " check(s) failed (" + passedChecks + " passed): "
                        + String.join(" | ", failures));
        }
        LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED in English and German ({} checks; {})", passedChecks,
                watch.summary());
    }

    // =================================================================================================================
    // the per-frame check
    // =================================================================================================================

    /**
     * The check of every rendered frame (render thread, which is the client thread). Before the block entities are
     * drawn it clears every dock's draw record; after they are drawn every crane must have drawn its lights exactly
     * once (once its section is compiled), and what it drew must equal {@link CraneLampColors} for the block entity's
     * {@link StackerCraneBlockEntity#lampState()} at the frame's game time, or nothing while the config hides it.
     */
    private final class LampWatch {
        private static final int MAX_LOGGED = 20;
        private static final int MAX_WINDOW_FRAMES = 1024;
        private final Consumer<RenderLevelStageEvent> listener = this::onStage;
        private final Map<String, List<DrawnLamps>> window = new LinkedHashMap<>();
        @Nullable
        private BlockPos origin;
        private boolean running;
        @Nullable
        private String failure;
        private int logged;
        private long frames;
        private long checkedDraws;
        private long hiddenDraws;
        private long litFaultDraws;
        private long cutBeamDraws;
        private int windowFrames;

        void start(VisualContext context) {
            origin = context.origin();
            if (!running)
                NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
            running = true;
        }

        void stop() {
            if (running)
                NeoForge.EVENT_BUS.unregister(listener);
            running = false;
            ClientLevel level = Minecraft.getInstance().level;
            if (level != null && origin != null)
                for (KnownDock dock : DOCKS)
                    if (level.getBlockEntity(origin.offset(dock.pos())) instanceof StackerCraneBlockEntity crane)
                        crane.stopDrawn();
        }

        void beginWindow() {
            window.clear();
            windowFrames = 0;
        }

        int windowFrames() {
            return windowFrames;
        }

        List<DrawnLamps> windowFrames(String crane) {
            return List.copyOf(window.getOrDefault(crane, List.of()));
        }

        long frames() {
            return frames;
        }

        void check() {
            if (failure != null)
                throw new VisualTestException(failure);
        }

        String summary() {
            return frames + " frames, " + checkedDraws + " crane draws checked (" + hiddenDraws + " hidden by the "
                    + "config, " + litFaultDraws + " lit red, " + cutBeamDraws + " beams cut short by a wall)";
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
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null || origin == null)
                return;
            for (KnownDock dock : DOCKS)
                if (level.getBlockEntity(origin.offset(dock.pos())) instanceof StackerCraneBlockEntity crane)
                    crane.resetDrawn();
        }

        private void afterBlockEntities(RenderLevelStageEvent event) {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null || origin == null)
                return;
            frames++;
            if (windowFrames < MAX_WINDOW_FRAMES)
                windowFrames++;
            boolean shownByConfig = WareworksClientConfig.showCraneLights();
            Vec3 camera = event.getCamera().getPosition();
            for (KnownDock dock : DOCKS) {
                BlockPos pos = origin.offset(dock.pos());
                if (!(level.getBlockEntity(pos) instanceof StackerCraneBlockEntity crane))
                    continue;
                int count = crane.drawnCountSinceReset();
                if (count > 1)
                    fail(dock.name() + " drew its lights " + count + " times in frame " + frames);
                if (count == 0) {
                    if (event.getLevelRenderer().isSectionCompiled(pos))
                        fail(dock.name() + " is built but drew nothing in frame " + frames);
                    continue;
                }
                DrawnLamps frame = crane.drawnSinceReset().getFirst();
                checkedDraws++;
                List<DrawnLamps> inWindow = window.computeIfAbsent(dock.name(), name -> new ArrayList<>());
                if (inWindow.size() < MAX_WINDOW_FRAMES)
                    inWindow.add(frame);
                int ticks = AnimationTickHolder.getTicks(level);
                if (frame.animationTicks() != ticks)
                    fail(dock.name() + " drew at animation tick " + frame.animationTicks() + ", the client is at "
                            + ticks);
                if (!shownByConfig) {
                    hiddenDraws++;
                    if (frame.shown())
                        fail(dock.name() + " drew its lights while showCraneLights is off (frame " + frames + ")");
                    continue;
                }
                if (!frame.shown()) {
                    fail(dock.name() + " drew no lights while showCraneLights is on (frame " + frames + ")");
                    continue;
                }
                CraneLampState state = crane.lampState();
                int status = CraneLampColors.statusColor(state, ticks);
                if (status == CraneLampColors.RED)
                    litFaultDraws++;
                ItemStack beacon = crane.beacon();
                boolean beaconOk;
                if (beacon.isEmpty()) {
                    beaconOk = !frame.beaconDrawn();
                } else {
                    Vec3 machine = Vec3.atBottomCenterOf(pos).add(crane.renderOffset(frame.partialTicks()));
                    boolean near = camera.distanceTo(machine) < BEAM_CHECK_DISTANCE;
                    beaconOk = frame.beaconDrawn()
                            && frame.beacon() == CraneLampColors.beaconColor(state, CraneBeaconItem.colorOf(beacon))
                            && frame.beaconLit() == CraneLampColors.beaconLit(state)
                            && (!near || frame.beam() == CraneLampColors.beamVisible(state));
                }
                if (!beacon.isEmpty()) {
                    String beamProblem = beamProblem(level, crane, pos, frame);
                    if (beamProblem != null)
                        fail(String.format(Locale.ROOT, "%s drew its beam %s in frame %d: %s", dock.name(),
                                describeBeam(frame), frames, beamProblem));
                }
                if (frame.status() != status || !beaconOk)
                    fail(String.format(Locale.ROOT, "%s drew %s in frame %d, but its lamp state %s asks for lamp "
                            + "#%06X and beacon %s", dock.name(), describe(frame), frames, state, status,
                            beacon.isEmpty() ? "none" : String.format(Locale.ROOT, "#%06X lit %s beam %s",
                                    CraneLampColors.beaconColor(state, CraneBeaconItem.colorOf(beacon)),
                                    CraneLampColors.beaconLit(state), CraneLampColors.beamVisible(state))));
            }
        }

        /**
         * Whether a drawn beam ends where light would (ADR-092), checked against the world here, independently of the
         * renderer's {@code BeamReach}: no point along either drawn half lies in a block whose shape stops light, and a
         * half shorter than the full length ends at such a block. {@code null} when it does; counts beams cut short.
         */
        @Nullable
        private String beamProblem(ClientLevel level, StackerCraneBlockEntity crane, BlockPos pos, DrawnLamps frame) {
            if (!frame.beam())
                return frame.beamFront() == 0.0F && frame.beamBack() == 0.0F ? null : "lengths without a beam";
            Vec3 machine = Vec3.atBottomCenterOf(pos).add(crane.renderOffset(frame.partialTicks()));
            double y = machine.y + CraneModelLayout.mastTopY(crane.geometry().height())
                    + CraneModelLayout.BEACON_BEAM_Y_PX / CraneModelLayout.PIXELS_PER_BLOCK;
            double max = CraneModelLayout.BEACON_BEAM_LENGTH_SCALE;
            boolean cut = false;
            for (int half = 0; half < 2; half++) {
                double sign = half == 0 ? 1.0 : -1.0;
                double dx = -Math.sin(frame.beamYaw()) * sign;
                double dz = -Math.cos(frame.beamYaw()) * sign;
                double length = half == 0 ? frame.beamFront() : frame.beamBack();
                String name = half == 0 ? "front" : "back";
                if (length < 0.0 || length > max + BEAM_EPSILON)
                    return name + " length " + length + " outside 0.." + max;
                for (double t = BEAM_SAMPLE / 2.0; t < length - BEAM_SAMPLE / 2.0; t += BEAM_SAMPLE)
                    if (stopsLight(level, machine.x + dx * t, y, machine.z + dz * t))
                        return name + " passes a solid block " + String.format(Locale.ROOT, "%.2f", t)
                                + " blocks from the dome";
                if (length < max - BEAM_EPSILON) {
                    cut = true;
                    double endX = machine.x + dx * length;
                    double endZ = machine.z + dz * length;
                    boolean stopped = false;
                    for (int corner = 0; corner < 4 && !stopped; corner++)
                        stopped = stopsLight(level, endX + ((corner & 1) == 0 ? -BEAM_END_SLACK : BEAM_END_SLACK), y,
                                endZ + ((corner & 2) == 0 ? -BEAM_END_SLACK : BEAM_END_SLACK));
                    if (!stopped)
                        return name + " ends " + String.format(Locale.ROOT, "%.2f", length)
                                + " blocks from the dome with no solid block there";
                }
            }
            if (cut)
                cutBeamDraws++;
            return null;
        }

        private boolean stopsLight(ClientLevel level, double x, double y, double z) {
            BlockPos at = BlockPos.containing(x, y, z);
            return level.getBlockState(at).isSolidRender(level, at);
        }

        long cutBeamDraws() {
            return cutBeamDraws;
        }

        private void fail(String what) {
            if (logged++ < MAX_LOGGED)
                LOGGER.error(PREFIX + TAG + "FRAME CHECK FAILED: {}", what);
            if (failure == null)
                failure = "the lights drawn do not follow the lamp state: " + what;
        }
    }
}
