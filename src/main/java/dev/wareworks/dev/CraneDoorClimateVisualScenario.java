package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.UUID;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;

import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.crane.CraneDoorBlock;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * Scenario "cranedoor-climate" (issue #64, design §6.1): the in-game probe of the crane door against Cold Sweat and
 * Tough As Nails, plus the crane's look inside the door cell and small mobs at the door.
 * <p>
 * Needs both mods on the dev runtime ({@code -Pwareworks.coldsweat -Pwareworks.tan}) and fails at once without them.
 * Neither mod is compiled against: their blocks are looked up by id and their block entities read through public
 * methods by name ({@link #call}), so a renamed method stops the run with the class's public method list instead of
 * reading as empty.
 * <p>
 * <b>Build</b> (origin = the sill, wall plane {@code x = 0}): two roofed rooms A (west, {@code x -7..-1}) and B (east,
 * {@code x 1..7}), interior 7 x 5 x 7, a stone wall at {@code x = 0}. The rail line runs west-east at origin height
 * through both rooms (controller and dock with a creative motor in A, the sill in the wall, four door parts above it,
 * rails on in B). A Cold Sweat hearth (with its own top, a smokestack block, and a redstone block on its heating sides)
 * and a Tough As Nails thermoregulator heat A; a lantern lights the door cell from A. A free-standing door outdoors
 * measures sky light.
 * <p>
 * <b>Honesty rule:</b> a sealed read only counts next to a control in which the same read reports B (4a: the sill
 * swapped for a plain rail; 4b: the whole column open). Every read must also see room A. A closing check follows 4b:
 * the door put back on a passage both mods already heat, without rebuilding Cold Sweat, must leave B clear by itself
 * ({@link #closeOnHeatedPassage}). Checks are collected and the run
 * fails at the end if any failed, so one failure does not hide the other numbers. Every check logs
 * {@code cranedoor-climate: CHECK PASS|FAIL <what> <numbers>}; informational reads log {@code INFO}.
 * <p>
 * <b>Measurement note (Cold Sweat):</b> {@code HearthBlockEntity#getPathLookup()} also holds the positions a path tried
 * and failed to enter, with a {@code null} value (2.4.5, {@code tickPaths}); {@code areaContainsPos} itself only counts
 * non-null entries. The reads therefore count the non-null entries only, otherwise every cell the door blocked would
 * read as a leak. After every change of the door column Cold Sweat's area is rebuilt from scratch
 * ({@link #rebuildColdSweat}), because the mod does not notice a changed block its paths never touched.
 * <p>
 * <b>Logged only, by the owner's ruling of 2026-11-29</b> (Cold Sweat 2.4.5): the player pressed against the door from
 * B, because Cold Sweat counts a player as inside its area within about 0.7 blocks of any cell its paths entered, wall
 * cells included, and reads the same against the plain stone wall beside it (logged as a reference); and Cold Sweat in
 * control 4a, because it never spreads sideways through a lone 3 px rail even in a fresh rebuild. Every other read
 * stays a check. The slab above the door was dropped from the claim and from the build.
 */
public final class CraneDoorClimateVisualScenario implements VisualScenario {
    public static final String NAME = "cranedoor-climate";
    private static final String TAG = "cranedoor-climate: ";
    /** Why Cold Sweat's B-side player read is logged only (owner's ruling 2026-11-29). */
    private static final String CS_PLAYER_REASON = "logged only (owner, 2026-11-29): Cold Sweat counts a "
            + "player within about 0.7 blocks of any cell its paths entered, wall cells included, so it reads "
            + "the same against the plain stone wall (reference below)";
    /** Why Cold Sweat's control 4a is logged only (owner's ruling 2026-11-29). */
    private static final String CS_4A_REASON = "logged only (owner, 2026-11-29): in this build Cold Sweat "
            + "never spreads sideways through a lone rail cell, even in a fresh rebuild (an ordering artefact "
            + "of its spread), so this control cannot leak for it";
    private static final String WORLD_FOLDER = "wareworks_visual_cranedoor_climate";
    private static final String LEVEL_NAME = "Wareworks Crane Door Probe";
    private static final long RUN_TIMEOUT_MILLIS = 25L * 60L * 1000L;

    private static final String COLD_SWEAT = "cold_sweat";
    private static final String TAN = "toughasnails";
    private static final ResourceLocation HEARTH_BOTTOM = ResourceLocation.fromNamespaceAndPath(COLD_SWEAT,
            "hearth_bottom");
    private static final ResourceLocation HEARTH_TOP = ResourceLocation.fromNamespaceAndPath(COLD_SWEAT, "hearth_top");
    private static final ResourceLocation THERMOREGULATOR = ResourceLocation.fromNamespaceAndPath(TAN,
            "thermoregulator");
    private static final TagKey<Item> TAN_HEATING_FUEL = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(TAN, "thermoregulator_heating_fuel"));

    // --- geometry, relative to the origin (the sill) -----------------------------------------------------------------
    /** Interior half width of a room across the line ({@code z -3..3}). */
    private static final int HALF_DEPTH = 3;
    /** Interior length of a room along the line ({@code x 1..7} for B, {@code -7..-1} for A). */
    private static final int ROOM_LENGTH = 7;
    /** Interior height of a room ({@code y 0..4}); the roof is at {@code y 5}. */
    private static final int ROOM_HEIGHT = 5;
    /** Door parts above the sill: mast height 4, so the opening is 5 cells including the rail cell. */
    private static final int DOOR_PARTS = StackerCraneBlockEntity.DEFAULT_MAST_HEIGHT;
    private static final BlockPos SILL = BlockPos.ZERO;
    private static final BlockPos DOCK = new BlockPos(-6, 0, 0);
    private static final BlockPos CONTROLLER = new BlockPos(-7, 0, 0);
    private static final int LAST_RAIL_X = ROOM_LENGTH;
    /** Rack positions of the aisle: from the dock to the last rail in B. */
    private static final int AISLE_LENGTH = LAST_RAIL_X - DOCK.getX();
    private static final int SILL_POSITION = -DOCK.getX();
    private static final BlockPos HEARTH = new BlockPos(-4, 0, -2);
    private static final BlockPos THERMO = new BlockPos(-7, 0, 3);
    private static final BlockPos LANTERN = new BlockPos(-2, 1, 0);
    /** In the air above A's floor: the player flies there, so the camera teleports of the passes stay put. */
    private static final BlockPos PARKING = new BlockPos(-6, 2, -2);
    private static final BlockPos OUTDOOR_SILL = new BlockPos(0, 0, 10);
    private static final BlockPos LIGHT_DOOR_CELL = new BlockPos(0, 1, 0);
    private static final BlockPos LIGHT_B_CELL = new BlockPos(1, 1, 0);
    private static final Vec3 B_CENTRE = new Vec3(4.5, 0.2, 0.5);
    private static final int CLEAR_X = 11;
    private static final int CLEAR_Z_MIN = -6;
    private static final int CLEAR_Z_MAX = 13;
    private static final int CLEAR_HEIGHT = 9;

    // --- timing ----------------------------------------------------------------------------------------------------
    private static final int SCENE_READY_TIMEOUT_TICKS = 600;
    /** Cold Sweat rebuilds with a 100-tick cooldown, so its paths count as settled after 200 unchanged ticks. */
    private static final int COLD_SWEAT_STABLE_TICKS = 200;
    /** Tough As Nails refills every 20 ticks; three fills. */
    private static final int TAN_FILL_TICKS = 60;
    private static final int CHANGE_TIMEOUT_TICKS = 1200;
    /**
     * How long B must stay clear with A heated after the door closed on a heated passage: Cold Sweat wipes its blocked
     * marks on a 200-tick cycle, so a relapse would show within this time.
     */
    private static final int CLOSED_HOLD_TICKS = 200;
    /** Upper bound of one settle wait in client ticks (a change, then 200 stable ticks). */
    private static final int SETTLE_TIMEOUT_TICKS = CHANGE_TIMEOUT_TICKS + COLD_SWEAT_STABLE_TICKS + 400;
    private static final int MOB_EACH_TICKS = 100;
    private static final List<EntityType<? extends Mob>> MOB_TYPES = List.of(EntityType.SILVERFISH,
            EntityType.ENDERMITE, EntityType.ZOMBIE, EntityType.CHICKEN, EntityType.SLIME, EntityType.CAVE_SPIDER);
    private static final int MOB_RUN_TICKS = MOB_EACH_TICKS * 6;
    private static final int MOB_ORDER_INTERVAL = 20;
    private static final int HOT_FUEL = 1000;
    private static final int HOT_FUEL_TOP_UP_BELOW = 500;
    private static final int MOTOR_RPM = 32;
    private static final int FULL_SKY = 15;

    // --- cameras (relative to the sill's lower corner) --------------------------------------------------------------
    private static final CameraView FROM_A = CameraView.of("a", -3.2, 2.6, 3.4, 0.5, 1.6, 0.5);
    private static final CameraView FROM_B = CameraView.of("b", 4.2, 2.6, 3.4, 0.5, 1.6, 0.5);
    private static final CameraView FROM_TOP = CameraView.of("top", 2.4, 4.7, 1.6, 0.5, 0.0, 0.5);
    private static final CameraView BESIDE = CameraView.of("beside", -3.6, 2.6, 3.4, -0.5, 1.6, 0.5);

    /** What a climate read sees. */
    private record Climate(Set<BlockPos> coldSweat, int coldSweatBlockedMarks, Set<BlockPos> tan) {
    }

    /** Where a mob ended after its turn at the door, relative to the sill. */
    private record MobResult(String name, double x, double y, double z, String path, boolean reaches) {
    }

    /** One player read: Cold Sweat's area test and Tough As Nails' effect at the feet and the head cell. */
    private record PlayerRead(boolean coldSweatInside, String tanFeet, String tanHead) {
        boolean tanInside() {
            return !"NONE".equals(tanFeet) || !"NONE".equals(tanHead);
        }
    }

    private final List<String> failures = Collections.synchronizedList(new ArrayList<>());
    private final List<String> passed = Collections.synchronizedList(new ArrayList<>());
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private Block hearthBottom;
    @Nullable
    private Block hearthTop;
    @Nullable
    private Block thermoregulator;
    // settle-wait state (server thread)
    private long changeTick;
    private long lastCountChangeTick;
    private int lastCount = -1;
    private boolean changeSeen;
    // mob run state (server thread)
    private final List<UUID> mobs = new ArrayList<>();
    private final List<MobResult> mobResults = new ArrayList<>();
    private long mobStartTick;
    private long mobLastOrderTick;
    // saved states of the door column for the controls
    private final List<BlockState> savedColumn = new ArrayList<>();
    private int lightDoorWithDoor = -1;
    private int lightBWithDoor = -1;
    private String serverStatus = "building";
    // closing check (server thread)
    private long closeTick;
    private long coldClearTick;
    private long tanClearTick;
    private long holdStartTick;
    private int holdBreaks;

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, LEVEL_NAME, GameType.CREATIVE);
    }

    // =================================================================================================================
    // setup: build, then every measurement
    // =================================================================================================================

    @Override
    public void setup(VisualScript script) {
        script.client(TAG + "give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, NAME + " run"))
                .server(TAG + "CHECK Cold Sweat and Tough As Nails are loaded", this::checkMods)
                .server(TAG + "build the two rooms, the line and the door", this::build)
                .serverUntil(TAG + "wait until the dock counted its aisle through the sill", this::craneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "fuel the hearth and the thermoregulator", this::startClimate);
        settle(script, "the first heat in A", Expect.SEALED);
        sealedReads(script, "initial");
        mobRun(script, "sealed", MobExpect.NONE_CROSS);

        // Control 4a: the sill swapped for a plain rail, the four parts stay.
        script.server(TAG + "control 4a: the sill becomes a plain rail", this::openRailLevel);
        settle(script, "control 4a (rail level open)", Expect.LEAK_TAN_ONLY);
        script.server(TAG + "control 4a: reads", (server, context) -> controlReads(server, "4a", false));
        mobRun(script, "4a", MobExpect.INFORMATION);
        script.server(TAG + "control 4a: put the sill back", this::restoreColumn);
        settle(script, "after control 4a", Expect.SEALED);
        sealedReads(script, "after-4a");

        // Control 4b: sill and parts gone, only a plain rail.
        script.server(TAG + "control 4b: the whole column open", this::openColumn);
        settle(script, "control 4b (column open)", Expect.LEAK);
        script.server(TAG + "control 4b: reads", (server, context) -> controlReads(server, "4b", true));
        mobRun(script, "4b", MobExpect.SOME_CROSS);
        closeOnHeatedPassage(script);
        script.server(TAG + "after the closing check: rebuild Cold Sweat for the following reads",
                (server, context) -> rebuildColdSweat(server.overworld(), "after the closing check"));
        settle(script, "after control 4b", Expect.SEALED);
        sealedReads(script, "after-4b");

        script.server(TAG + "sky light through a door outdoors", this::outdoorSkyLight)
                .server(TAG + "park the player in A", (server, context) -> park(server))
                .until(TAG + "the client flies too", context -> context.minecraft().player != null
                        && context.minecraft().player.getAbilities().flying, SCENE_READY_TIMEOUT_TICKS)
                .until(TAG + "wait until the client has the dock with its aisle", this::clientCraneReady,
                        SCENE_READY_TIMEOUT_TICKS)
                .client(TAG + "client light colour of the door cell", this::clientLight);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        script.freeze(true);
        for (boolean high : new boolean[] {false, true}) {
            String level = high ? "high" : "low";
            script.client(TAG + "crane in the door, " + level, context -> showCrane(context, SILL_POSITION,
                    high ? 3 : 0));
            for (CameraView view : List.of(FROM_A, FROM_B, FROM_TOP))
                script.camera(view).shot("probe-in-door-" + view.label() + "-" + level);
        }
        script.client(TAG + "crane beside the door", context -> showCrane(context, SILL_POSITION - 1, 0));
        script.camera(BESIDE).shot("probe-beside");
        script.freeze(false);
        if (pass != VisualPass.NO_FLYWHEEL)
            return;
        script.server(TAG + "discard leftover mobs and park the player", (server, context) -> {
            discardMobs(server.overworld());
            park(server);
        });
        VisualWorld.saveAndQuit(script);
        script.client(TAG + "verdict", context -> verdict());
    }

    @Override
    public String status(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        BlockPos base = origin;
        String crane = "crane=missing";
        if (level != null && base != null
                && level.getBlockEntity(base.offset(DOCK)) instanceof StackerCraneBlockEntity dock) {
            CranePose pose = dock.craneState().pose();
            crane = String.format(Locale.ROOT, "crane=%.1f/%.1f aisle=%d", pose.x(), pose.y(), dock.aisleLength());
        }
        return crane + " " + serverStatus;
    }

    // =================================================================================================================
    // build
    // =================================================================================================================

    private void checkMods(MinecraftServer server, VisualContext context) {
        boolean coldSweat = ModList.get().isLoaded(COLD_SWEAT);
        boolean tan = ModList.get().isLoaded(TAN);
        if (!coldSweat || !tan)
            throw new VisualTestException("the crane door probe needs Cold Sweat and Tough As Nails on the dev runtime "
                    + "(run with -Pwareworks.coldsweat -Pwareworks.tan): cold_sweat loaded=" + coldSweat
                    + ", toughasnails loaded=" + tan);
        hearthBottom = blockOf(HEARTH_BOTTOM);
        hearthTop = blockOf(HEARTH_TOP);
        thermoregulator = blockOf(THERMOREGULATOR);
        LOGGER.info(PREFIX + TAG + "CHECK PASS both mods are loaded: cold_sweat {}, toughasnails {}, glitchcore {}",
                modVersion(COLD_SWEAT), modVersion(TAN), modVersion("glitchcore"));
    }

    /** The block of {@code id}; a missing id fails the run and logs every block id of that namespace. */
    private static Block blockOf(ResourceLocation id) {
        return BuiltInRegistries.BLOCK.getOptional(id).orElseThrow(() -> {
            Set<String> known = new TreeSet<>();
            for (ResourceLocation key : BuiltInRegistries.BLOCK.keySet())
                if (key.getNamespace().equals(id.getNamespace()))
                    known.add(key.toString());
            return new VisualTestException("no block " + id + "; the blocks of " + id.getNamespace() + " are " + known);
        });
    }

    private void build(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!level.isLoaded(new BlockPos(0, level.getMinBuildHeight(), 0)))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos base = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        origin = base;
        context.setOrigin(base);
        // Hostile small mobs must stay for the mob check; nothing spawns by itself (doMobSpawning is off).
        server.setDifficulty(Difficulty.NORMAL, true);

        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-CLEAR_X, 0, CLEAR_Z_MIN),
                base.offset(CLEAR_X, CLEAR_HEIGHT, CLEAR_Z_MAX)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());

        int outer = ROOM_LENGTH + 1;
        int side = HALF_DEPTH + 1;
        for (int x = -outer; x <= outer; x++) {
            for (int z = -side; z <= side; z++) {
                for (int y = 0; y <= ROOM_HEIGHT; y++) {
                    boolean shell = x == -outer || x == outer || z == -side || z == side || x == 0 || y == ROOM_HEIGHT;
                    if (shell)
                        set(level, base.offset(x, y, z), Blocks.STONE.defaultBlockState());
                }
            }
        }
        // Light for the shots, in the far corners of the roofs, so it adds at most 2 to the measured cells.
        for (int x : new int[] {-ROOM_LENGTH, ROOM_LENGTH})
            for (int z : new int[] {-HALF_DEPTH, HALF_DEPTH})
                set(level, base.offset(x, ROOM_HEIGHT, z), Blocks.GLOWSTONE.defaultBlockState());

        // The line: controller and dock in A, rails, the sill in the wall, rails on in B.
        set(level, base.offset(DOCK).below(),
                AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING, Direction.UP));
        set(level, base.offset(DOCK), WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, Direction.EAST));
        set(level, base.offset(CONTROLLER), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.EAST));
        for (int x = DOCK.getX() + 1; x <= LAST_RAIL_X; x++) {
            if (x != 0)
                set(level, base.offset(x, 0, 0), WarehouseRailBlock.along(Direction.Axis.X));
        }
        placeDoor(level, base.offset(SILL));
        if (level.getBlockEntity(base.offset(DOCK).below()) instanceof CreativeMotorBlockEntity motor)
            motor.generatedSpeed.setValue(MOTOR_RPM);

        // Heat in A: the hearth with its own top (a smokestack block) and redstone on its heating sides, facing north
        // (heating sides east and south, HearthBlockEntity#getHeatingSides), and a thermoregulator facing into A.
        Block bottom = require(hearthBottom, "hearth bottom");
        Block top = require(hearthTop, "hearth top");
        set(level, base.offset(HEARTH), withProperty(bottom.defaultBlockState(), "facing", "north"));
        set(level, base.offset(HEARTH).above(), top.defaultBlockState());
        set(level, base.offset(HEARTH).east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        set(level, base.offset(HEARTH).south(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        BlockState thermo = withProperty(require(thermoregulator, "thermoregulator").defaultBlockState(), "facing",
                "east");
        thermo = withPropertyIfPresent(thermo, "enabled", "true");
        set(level, base.offset(THERMO), thermo);
        set(level, base.offset(LANTERN), Blocks.LANTERN.defaultBlockState());

        // A free-standing door outdoors, under open sky, for the sky light read.
        placeDoor(level, base.offset(OUTDOOR_SILL));
        park(server);
        LOGGER.info(PREFIX + TAG + "built at {}: rooms A x -7..-1 and B x 1..7, wall x 0, sill {}, {} parts", base,
                base.offset(SILL), DOOR_PARTS);
    }

    private static void placeDoor(ServerLevel level, BlockPos sill) {
        set(level, sill, WareworksBlocks.CRANE_DOOR_SILL.getDefaultState().setValue(WarehouseRailBlock.AXIS,
                Direction.Axis.X));
        for (int y = 1; y <= DOOR_PARTS; y++)
            set(level, sill.above(y), WareworksBlocks.CRANE_DOOR.getDefaultState().setValue(CraneDoorBlock.AXIS,
                    Direction.Axis.X));
    }

    private static void set(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlockAndUpdate(pos, state);
    }

    private static <T> T require(@Nullable T value, String what) {
        if (value == null)
            throw new VisualTestException("the " + what + " was not resolved");
        return value;
    }

    private static BlockState withProperty(BlockState state, String name, String value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        if (property == null)
            throw new VisualTestException(BuiltInRegistries.BLOCK.getKey(state.getBlock()) + " has no property " + name
                    + "; it has " + state.getProperties());
        return withValue(state, property, value);
    }

    private static BlockState withPropertyIfPresent(BlockState state, String name, String value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        return property == null ? state : withValue(state, property, value);
    }

    private static <T extends Comparable<T>> BlockState withValue(BlockState state, Property<T> property,
            String value) {
        T parsed = property.getValue(value).orElseThrow(() -> new VisualTestException(
                "property " + property.getName() + " has no value " + value));
        return state.setValue(property, parsed);
    }

    private boolean craneReady(MinecraftServer server, VisualContext context) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(server.overworld(),
                base().offset(DOCK));
        return crane != null && crane.aisleLength() == AISLE_LENGTH;
    }

    private void startClimate(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        Object hearth = hearth(level);
        call(hearth, "addHotFuel", new Class<?>[] {int.class, boolean.class}, HOT_FUEL, true);
        boolean smokestack = (Boolean) call(hearth, "checkForSmokestack", new Class<?>[0]);
        call(hearth, "checkInputSignal", new Class<?>[0]);
        boolean heating = (Boolean) call(hearth, "isHeatingOn", new Class<?>[0]);
        boolean usingHot = (Boolean) call(hearth, "isUsingHotFuel", new Class<?>[0]);
        int hotFuel = (Integer) call(hearth, "getHotFuel", new Class<?>[0]);
        LOGGER.info(PREFIX + TAG + "hearth {}: top {}, smokestack={} heating={} usingHotFuel={} hotFuel={} "
                        + "spreadRange={} maxRange={} maxPaths={}", base().offset(HEARTH),
                level.getBlockState(base().offset(HEARTH).above()), smokestack, heating, usingHot, hotFuel,
                call(hearth, "getSpreadRange", new Class<?>[0]), call(hearth, "getMaxRange", new Class<?>[0]),
                call(hearth, "getMaxPaths", new Class<?>[0]));
        if (!smokestack || !heating || !usingHot)
            throw new VisualTestException("the hearth does not heat (smokestack=" + smokestack + ", heating=" + heating
                    + ", usingHotFuel=" + usingHot + ")");

        BlockEntity thermo = level.getBlockEntity(base().offset(THERMO));
        if (!(thermo instanceof Container container))
            throw new VisualTestException("no thermoregulator container at " + base().offset(THERMO) + ": " + thermo);
        int slot = staticInt(thermo.getClass(), "SLOT_HEATING");
        Item fuel = BuiltInRegistries.ITEM.getTag(TAN_HEATING_FUEL).map(HolderSet.Named::stream)
                .flatMap(stream -> stream.findFirst()).map(holder -> holder.value())
                .orElseThrow(() -> new VisualTestException("the tag " + TAN_HEATING_FUEL.location() + " is empty"));
        ItemStack stack = new ItemStack(fuel, fuel.getDefaultMaxStackSize());
        container.setItem(slot, stack);
        thermo.setChanged();
        LOGGER.info(PREFIX + TAG + "thermoregulator {} ({}): slot SLOT_HEATING={} filled with {} x{} from #{}",
                base().offset(THERMO), level.getBlockState(base().offset(THERMO)), slot,
                BuiltInRegistries.ITEM.getKey(fuel), stack.getCount(), TAN_HEATING_FUEL.location());
    }

    // =================================================================================================================
    // climate reads
    // =================================================================================================================

    private enum Expect {
        /** Room B clear for both mods. */
        SEALED,
        /** Room B reached by both mods. */
        LEAK,
        /** Room B reached by Tough As Nails; Cold Sweat's B is only logged (control 4a, owner's ruling 2026-11-29). */
        LEAK_TAN_ONLY
    }

    /**
     * Waits until both mods have rebuilt after a change: the expected state reached (B clear or B reached, A seen),
     * Tough As Nails filled at least three times since the change, and Cold Sweat's path count unchanged for 200 ticks.
     * A wait that does not reach the expected state within 1200 ticks is a failure (recorded, and the run goes on so
     * the other numbers are still measured).
     */
    private void settle(VisualScript script, String what, Expect expect) {
        script.server(TAG + "start waiting: " + what, (server, context) -> {
            changeTick = server.overworld().getGameTime();
            lastCountChangeTick = changeTick;
            lastCount = -1;
            changeSeen = false;
        });
        script.serverUntil(TAG + "wait until both mods settled: " + what, (server, context) -> {
            ServerLevel level = server.overworld();
            long now = level.getGameTime();
            topUpHearth(level);
            Climate climate = readClimate(level);
            int count = climate.coldSweat().size();
            if (count != lastCount) {
                lastCount = count;
                lastCountChangeTick = now;
            }
            boolean aSeen = !inA(climate.coldSweat()).isEmpty() && !inA(climate.tan()).isEmpty();
            boolean bCold = !inB(climate.coldSweat()).isEmpty();
            boolean bTan = !inB(climate.tan()).isEmpty();
            boolean reached = aSeen && switch (expect) {
                case SEALED -> !bCold && !bTan;
                case LEAK -> bCold && bTan;
                case LEAK_TAN_ONLY -> bTan;
            };
            serverStatus = String.format(Locale.ROOT, "waiting=%s cs=%d(B%d) tan=%d(B%d)", what.replace(' ', '_'),
                    count,
                    inB(climate.coldSweat()).size(), climate.tan().size(), inB(climate.tan()).size());
            if (reached && !changeSeen) {
                changeSeen = true;
                LOGGER.info(PREFIX + TAG + "{}: expected state ({}) reached after {} ticks", what, expect,
                        now - changeTick);
            }
            boolean settled = reached && now - changeTick >= TAN_FILL_TICKS
                    && now - lastCountChangeTick >= COLD_SWEAT_STABLE_TICKS;
            if (settled) {
                LOGGER.info(PREFIX + TAG + "{}: settled after {} ticks ({})", what, now - changeTick,
                        describe(climate));
                return true;
            }
            if (!reached && now - changeTick >= CHANGE_TIMEOUT_TICKS) {
                fail(what + ": the expected state " + expect + " was not reached within " + CHANGE_TIMEOUT_TICKS
                        + " ticks (" + describe(climate) + ")");
                return true;
            }
            return false;
        }, SETTLE_TIMEOUT_TICKS);
    }

    private void topUpHearth(ServerLevel level) {
        Object hearth = hearth(level);
        if ((Integer) call(hearth, "getHotFuel", new Class<?>[0]) < HOT_FUEL_TOP_UP_BELOW)
            call(hearth, "addHotFuel", new Class<?>[] {int.class, boolean.class}, HOT_FUEL, true);
    }

    private Climate readClimate(ServerLevel level) {
        Object hearth = hearth(level);
        Map<?, ?> lookup = (Map<?, ?>) call(hearth, "getPathLookup", new Class<?>[0]);
        Set<BlockPos> heated = new HashSet<>();
        int blocked = 0;
        for (Map.Entry<?, ?> entry : lookup.entrySet()) {
            if (!(entry.getKey() instanceof BlockPos pos))
                continue;
            if (entry.getValue() != null)
                heated.add(pos.immutable());
            else if (pos.getX() > base().getX())
                blocked++;
        }
        Object thermo = level.getBlockEntity(base().offset(THERMO));
        if (thermo == null)
            throw new VisualTestException("the thermoregulator is gone");
        Collection<?> filled = (Collection<?>) call(thermo, "getFilledBlocks", new Class<?>[0]);
        Set<BlockPos> tan = new HashSet<>();
        for (Object pos : filled)
            if (pos instanceof BlockPos blockPos)
                tan.add(blockPos.immutable());
        return new Climate(heated, blocked, tan);
    }

    private Set<BlockPos> inA(Set<BlockPos> positions) {
        BlockPos base = base();
        Set<BlockPos> result = new HashSet<>();
        for (BlockPos pos : positions) {
            int x = pos.getX() - base.getX();
            int y = pos.getY() - base.getY();
            int z = pos.getZ() - base.getZ();
            if (x >= -ROOM_LENGTH && x <= -1 && y >= 0 && y < ROOM_HEIGHT && Math.abs(z) <= HALF_DEPTH)
                result.add(pos);
        }
        return result;
    }

    /** Everything east of the wall plane, at every height: room B, its walls, its roof. */
    private Set<BlockPos> inB(Set<BlockPos> positions) {
        Set<BlockPos> result = new HashSet<>();
        for (BlockPos pos : positions)
            if (pos.getX() > base().getX())
                result.add(pos);
        return result;
    }

    private Set<BlockPos> inColumn(Set<BlockPos> positions) {
        Set<BlockPos> result = new HashSet<>();
        for (int y = 0; y <= DOOR_PARTS; y++)
            if (positions.contains(base().offset(SILL).above(y)))
                result.add(base().offset(SILL).above(y));
        return result;
    }

    private String describe(Climate climate) {
        return String.format(Locale.ROOT,
                "coldsweat paths=%d A=%d B=%d column=%d blockedMarksB=%d; tan filled=%d A=%d B=%d column=%d",
                climate.coldSweat().size(), inA(climate.coldSweat()).size(),
                inB(climate.coldSweat()).size(), inColumn(climate.coldSweat()).size(),
                climate.coldSweatBlockedMarks(), climate.tan().size(),
                inA(climate.tan()).size(), inB(climate.tan()).size(), inColumn(climate.tan()).size());
    }

    /** Reads 1-3 and the light with the door in place. */
    private void sealedReads(VisualScript script, String moment) {
        script.server(TAG + "sealed reads (" + moment + ")", (server, context) -> {
            ServerLevel level = server.overworld();
            Climate climate = readClimate(level);
            String numbers = describe(climate);
            logColumn(level, moment);
            check(!inA(climate.coldSweat()).isEmpty() && inB(climate.coldSweat()).isEmpty(),
                    "[" + moment + "] Cold Sweat heats A, nothing in B",
                    numbers + " columnCells=" + positionsOf(inColumn(climate.coldSweat())));
            check(!inA(climate.tan()).isEmpty() && inB(climate.tan()).isEmpty(),
                    "[" + moment + "] Tough As Nails fills A, nothing in B", numbers);

            for (int feet = 0; feet <= 1; feet++) {
                PlayerRead inB = playerRead(server, 1.30, feet, 0.5);
                PlayerRead inA = playerRead(server, -0.30, feet, 0.5);
                String where = "feet y0+" + feet;
                LOGGER.info(PREFIX + TAG + "INFO [{}] Cold Sweat: player in B pressed against the door ({}): "
                                + "areaContainsEntity={} (A side: {}); " + CS_PLAYER_REASON, moment, where,
                        inB.coldSweatInside(), inA.coldSweatInside());
                check(!inB.tanInside(), "[" + moment + "] Tough As Nails: player in B pressed against the door ("
                        + where + ") has no effect", "feet=" + inB.tanFeet() + " head=" + inB.tanHead()
                                + " (A side: feet="
                        + inA.tanFeet() + " head=" + inA.tanHead() + ")");
                check(inA.coldSweatInside() && inA.tanInside(), "[" + moment + "] both reads see the player in A "
                        + "pressed against the door (" + where + ")", "coldsweat=" + inA.coldSweatInside()
                                + " tan feet="
                        + inA.tanFeet() + " head=" + inA.tanHead());
                // Reference, not a check: the same read against the plain stone wall two cells beside the door.
                PlayerRead wall = playerRead(server, 1.30, feet, 2.5);
                LOGGER.info(PREFIX + TAG + "INFO [{}] reference: player in B pressed against the stone wall beside the "
                                + "door ({}): coldsweat areaContainsEntity={} tan feet={} head={}", moment, where,
                        wall.coldSweatInside(), wall.tanFeet(), wall.tanHead());
            }
            park(server);

            int door = level.getBrightness(LightLayer.BLOCK, base().offset(LIGHT_DOOR_CELL));
            int b = level.getBrightness(LightLayer.BLOCK, base().offset(LIGHT_B_CELL));
            int a = level.getBrightness(LightLayer.BLOCK, base().offset(LIGHT_DOOR_CELL).west());
            LOGGER.info(PREFIX + TAG + "INFO [{}] block light with the door: A cell {} door cell {} B cell {}", moment,
                    a,
                    door, b);
            if (lightDoorWithDoor < 0) {
                lightDoorWithDoor = door;
                lightBWithDoor = b;
            }
        });
    }

    /** The reads of a control, which must see B. */
    private void controlReads(MinecraftServer server, String control, boolean openColumn) {
        ServerLevel level = server.overworld();
        Climate climate = readClimate(level);
        String numbers = describe(climate);
        logColumn(level, "control " + control);
        boolean coldLeaks = !inA(climate.coldSweat()).isEmpty() && !inB(climate.coldSweat()).isEmpty();
        if (openColumn)
            check(coldLeaks, "[control " + control + "] Cold Sweat reaches B", numbers);
        else
            LOGGER.info(PREFIX + TAG + "INFO [control {}] Cold Sweat reaches B: {} ({}); " + CS_4A_REASON, control,
                    coldLeaks, numbers);
        check(!inA(climate.tan()).isEmpty() && !inB(climate.tan()).isEmpty(),
                "[control " + control + "] Tough As Nails reaches B", numbers);
        if (!openColumn)
            return;
        for (int feet = 0; feet <= 1; feet++) {
            PlayerRead inB = playerRead(server, 1.30, feet, 0.5);
            check(inB.coldSweatInside() && inB.tanInside(), "[control " + control + "] player in B at the former door "
                    + "cell (feet y0+" + feet + ") is inside both areas", "coldsweat=" + inB.coldSweatInside()
                    + " tan feet=" + inB.tanFeet() + " head=" + inB.tanHead());
        }
        park(server);

        int door = level.getBrightness(LightLayer.BLOCK, base().offset(LIGHT_DOOR_CELL));
        int b = level.getBrightness(LightLayer.BLOCK, base().offset(LIGHT_B_CELL));
        check(door == lightDoorWithDoor && b == lightBWithDoor, "block light is the same with the door and with the "
                        + "open column", "door cell " + lightDoorWithDoor + " with the door, " + door + " open; B cell "
                        + lightBWithDoor + " with the door, " + b + " open");
    }

    /**
     * A player read with the feet in the cell {@code y0 + feet}: on the rail ({@code y0 + 3/16}) for the rail level,
     * where a player really stands, and at the bottom of the cell above it.
     */
    private PlayerRead playerRead(MinecraftServer server, double x, int feet, double z) {
        ServerLevel level = server.overworld();
        ServerPlayer player = playerOf(server);
        BlockPos base = base();
        double feetY = feet == 0 ? WarehouseRailBlock.HEIGHT_PIXELS / 16.0 : feet;
        player.teleportTo(level, base.getX() + x, base.getY() + feetY, base.getZ() + z, player.getYRot(),
                player.getXRot());
        boolean inside = (Boolean) call(hearth(level), "areaContainsEntity",
                new Class<?>[] {net.minecraft.world.entity.Entity.class}, player);
        Object thermo = level.getBlockEntity(base.offset(THERMO));
        if (thermo == null)
            throw new VisualTestException("the thermoregulator is gone");
        String feetEffect = String.valueOf(call(thermo, "getEffectAtPos", new Class<?>[] {BlockPos.class},
                player.blockPosition()));
        String headEffect = String.valueOf(call(thermo, "getEffectAtPos", new Class<?>[] {BlockPos.class},
                player.blockPosition().above()));
        return new PlayerRead(inside, feetEffect, headEffect);
    }

    private void park(MinecraftServer server) {
        ServerPlayer player = playerOf(server);
        BlockPos base = base();
        player.teleportTo(server.overworld(), base.getX() + PARKING.getX() + 0.5, base.getY() + PARKING.getY(),
                base.getZ() + PARKING.getZ() + 0.5, player.getYRot(), player.getXRot());
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
    }

    private static ServerPlayer playerOf(MinecraftServer server) {
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        if (players.isEmpty())
            throw new VisualTestException("no player on the integrated server");
        return players.getFirst();
    }

    // =================================================================================================================
    // controls
    // =================================================================================================================

    private void saveColumn(ServerLevel level) {
        savedColumn.clear();
        for (int y = 0; y <= DOOR_PARTS; y++)
            savedColumn.add(level.getBlockState(base().offset(SILL).above(y)));
    }

    private void openRailLevel(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        saveColumn(level);
        Direction.Axis axis = savedColumn.getFirst().getValue(WarehouseRailBlock.AXIS);
        set(level, base().offset(SILL), WarehouseRailBlock.along(axis));
        LOGGER.info(PREFIX + TAG + "control 4a: sill {} replaced by {}", savedColumn.getFirst(),
                level.getBlockState(base().offset(SILL)));
        rebuildColdSweat(level, "control 4a");
    }

    private void openColumn(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        saveColumn(level);
        Direction.Axis axis = savedColumn.getFirst().getValue(WarehouseRailBlock.AXIS);
        set(level, base().offset(SILL), WarehouseRailBlock.along(axis));
        for (int y = 1; y <= DOOR_PARTS; y++)
            set(level, base().offset(SILL).above(y), Blocks.AIR.defaultBlockState());
        LOGGER.info(PREFIX + TAG + "control 4b: sill and {} parts replaced by a plain rail and air", DOOR_PARTS);
        rebuildColdSweat(level, "control 4b");
    }

    private void restoreColumn(MinecraftServer server, VisualContext context) {
        restoreColumn(server.overworld(), true);
    }

    private void restoreColumn(ServerLevel level, boolean rebuild) {
        if (savedColumn.size() != DOOR_PARTS + 1)
            throw new VisualTestException("no saved door column to restore");
        for (int y = 0; y <= DOOR_PARTS; y++)
            set(level, base().offset(SILL).above(y), savedColumn.get(y));
        for (int y = 0; y <= DOOR_PARTS; y++) {
            BlockState now = level.getBlockState(base().offset(SILL).above(y));
            BlockState expected = savedColumn.get(y);
            boolean same = now.getBlock() == expected.getBlock() && (y == 0
                    ? now.getValue(WarehouseRailBlock.AXIS) == expected.getValue(WarehouseRailBlock.AXIS)
                    : now.getValue(CraneDoorBlock.AXIS) == expected.getValue(CraneDoorBlock.AXIS));
            if (!same)
                throw new VisualTestException("the door column was not restored at y0+" + y + ": " + now
                        + " instead of "
                        + expected);
        }
        LOGGER.info(PREFIX + TAG + "door column restored: {}", savedColumn);
        if (rebuild)
            rebuildColdSweat(level, "door restored");
    }

    /**
     * After every change of the column, Cold Sweat's heat area is rebuilt from scratch with the mod's own
     * {@code HearthBlockEntity#resetPaths()}, as for a hearth placed in that build. The first run showed why: Cold
     * Sweat only rebuilds around a changed block that its paths or blocked marks already touch, and its paths had never
     * touched the sill, so swapping the sill for a rail (control 4a) changed nothing in 1200 ticks. A stale heat area
     * would make every read after a change prove nothing, so the reads always see a fresh one. The dump before the
     * reset is logged.
     */
    private void rebuildColdSweat(ServerLevel level, String why) {
        logColumn(level, why + ", before Cold Sweat's rebuild");
        call(hearth(level), "resetPaths", new Class<?>[0]);
        LOGGER.info(PREFIX + TAG + "{}: Cold Sweat's heat area reset (HearthBlockEntity#resetPaths), it rebuilds now",
                why);
    }

    /**
     * Cold Sweat's view of the cells around the door column, in the line's plane ({@code z = 0}), one row per height
     * from the floor below to the cell above the roof: {@code P} a path, {@code F} a frozen path (spread finished),
     * {@code x} a blocked mark (a path tried to enter and was refused), {@code .} nothing.
     */
    private void logColumn(ServerLevel level, String moment) {
        Map<?, ?> lookup = (Map<?, ?>) call(hearth(level), "getPathLookup", new Class<?>[0]);
        StringJoiner rows = new StringJoiner(" | ");
        for (int y = ROOM_HEIGHT + 1; y >= -1; y--) {
            StringBuilder row = new StringBuilder("y0" + (y >= 0 ? "+" : "") + y + " ");
            for (int x = -2; x <= 2; x++) {
                BlockPos pos = base().offset(x, y, 0);
                if (!lookup.containsKey(pos)) {
                    row.append('.');
                    continue;
                }
                Object path = lookup.get(pos);
                row.append(path == null ? 'x' : frozen(path) ? 'F' : 'P');
            }
            rows.add(row);
        }
        LOGGER.info(PREFIX + TAG + "INFO [{}] Cold Sweat cells x -2..2 at z 0 (wall at the middle): {}", moment, rows);
    }

    private static boolean frozen(Object path) {
        try {
            return path.getClass().getField("frozen").getBoolean(path);
        } catch (NoSuchFieldException | IllegalAccessException error) {
            throw new VisualTestException(path.getClass().getName() + " has no public boolean frozen: " + error);
        }
    }

    /**
     * Check 3 (owner, 2026-11-29): the door closed on a passage that is already heated, the realistic retrofit. Both
     * mods must reach B through the open column first; then sill and parts go back by {@code setBlock} with nothing
     * that rebuilds Cold Sweat, and within {@value #CHANGE_TIMEOUT_TICKS} ticks both mods must have left B on their own
     * while still heating A (an area that vanished would read B 0 too), and stay so for {@value #CLOSED_HOLD_TICKS}
     * ticks. A Cold Sweat that keeps heat in B is a failed check with its cell map, not something to work around.
     */
    private void closeOnHeatedPassage(VisualScript script) {
        script.server(TAG + "closing check: both mods heat B through the open column, then the door is closed",
                (server, context) -> {
                    ServerLevel level = server.overworld();
                    topUpHearth(level);
                    Climate before = readClimate(level);
                    int coldB = inB(before.coldSweat()).size();
                    int tanB = inB(before.tan()).size();
                    check(coldB > 0 && tanB > 0, "[closing] both mods heat B before the door is closed",
                            describe(before));
                    restoreColumn(level, false);
                    closeTick = level.getGameTime();
                    coldClearTick = -1;
                    tanClearTick = -1;
                    holdStartTick = -1;
                    holdBreaks = 0;
                });
        script.serverUntil(TAG + "closing check: wait until B is clear for both mods (A still heated), at most "
                + CHANGE_TIMEOUT_TICKS + " ticks, then held for " + CLOSED_HOLD_TICKS + " ticks", (server, context) -> {
            ServerLevel level = server.overworld();
            long now = level.getGameTime();
            topUpHearth(level);
            Climate climate = readClimate(level);
            int coldA = inA(climate.coldSweat()).size();
            int tanA = inA(climate.tan()).size();
            int coldB = inB(climate.coldSweat()).size();
            int tanB = inB(climate.tan()).size();
            // A mod whose whole area vanished would also read B 0: a clear B only counts while that mod still heats A.
            boolean coldSealed = coldB == 0 && coldA > 0;
            boolean tanSealed = tanB == 0 && tanA > 0;
            if (coldSealed && coldClearTick < 0)
                coldClearTick = now;
            if (tanSealed && tanClearTick < 0)
                tanClearTick = now;
            boolean sealed = coldSealed && tanSealed;
            if (sealed && holdStartTick < 0) {
                holdStartTick = now;
            } else if (!sealed && holdStartTick >= 0) {
                holdBreaks++;
                LOGGER.info(PREFIX + TAG + "INFO [closing] B heated again {} ticks after closing ({})", now - closeTick,
                        describe(climate));
                holdStartTick = -1;
            }
            serverStatus = String.format(Locale.ROOT, "closing t=%d csA=%d csB=%d tanA=%d tanB=%d", now - closeTick,
                    coldA, coldB, tanA, tanB);
            boolean held = sealed && now - holdStartTick >= CLOSED_HOLD_TICKS;
            boolean outOfTime = holdStartTick < 0 && now - closeTick >= CHANGE_TIMEOUT_TICKS + CLOSED_HOLD_TICKS;
            if (!held && !outOfTime)
                return false;
            logColumn(level, "closing, " + (now - closeTick) + " ticks after the door went back");
            if (held)
                LOGGER.info(PREFIX + TAG
                        + "INFO [closing] B stayed clear with A heated for {} ticks (from tick {} to {} "
                        + "after closing, {} relapse(s) before)", now - holdStartTick, holdStartTick - closeTick,
                        now - closeTick, holdBreaks);
            String numbers = String.format(Locale.ROOT,
                    "Cold Sweat B clear (A heated) after %s, Tough As Nails after %s "
                            + "(ticks after closing); held %s ticks; relapses %d; %s; Cold Sweat door-column cells %s",
                    coldClearTick < 0 ? "never" : String.valueOf(coldClearTick - closeTick),
                    tanClearTick < 0 ? "never" : String.valueOf(tanClearTick - closeTick),
                    holdStartTick < 0 ? "0" : String.valueOf(now - holdStartTick), holdBreaks, describe(climate),
                    positionsOf(inColumn(climate.coldSweat())));
            check(held && coldSealed, "[closing] Cold Sweat leaves B and keeps heating A when the door is closed on a "
                    + "heated passage, without a rebuild, for " + CLOSED_HOLD_TICKS + " ticks", numbers);
            check(held && tanSealed,
                    "[closing] Tough As Nails leaves B and keeps filling A when the door is closed on a "
                    + "heated passage, for " + CLOSED_HOLD_TICKS + " ticks", numbers);
            return true;
        }, CHANGE_TIMEOUT_TICKS + CLOSED_HOLD_TICKS + 400);
    }

    private void outdoorSkyLight(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos sill = base().offset(OUTDOOR_SILL);
        StringJoiner column = new StringJoiner(", ");
        for (int y = 0; y <= DOOR_PARTS; y++)
            column.add("y0+" + y + "=" + level.getBrightness(LightLayer.SKY, sill.above(y)));
        int skyAtSill = level.getBrightness(LightLayer.SKY, sill);
        check(skyAtSill == FULL_SKY, "sky light falls through a door under open sky onto its sill",
                "sill sky light " + skyAtSill + " (column " + column + "; ground beside "
                        + level.getBrightness(LightLayer.SKY, sill.east()) + ")");
    }

    // =================================================================================================================
    // mobs
    // =================================================================================================================

    private enum MobExpect {
        /** The door: no mob may enter the door cell, no path may reach B. */
        NONE_CROSS,
        /** The open column: at least one mob must reach B (the control of the mob check). */
        SOME_CROSS,
        /** The rail-level gap: only logged. */
        INFORMATION
    }

    /**
     * Six small mobs, one at a time (a mob alone at the door; six in a one-wide door jam each other, which in the first
     * run let only the baby zombie through the open column), each for {@value #MOB_EACH_TICKS} ticks with a walk order
     * to the centre of B every {@value #MOB_ORDER_INTERVAL} ticks: {@value #MOB_RUN_TICKS} ticks for the six.
     */
    private void mobRun(VisualScript script, String moment, MobExpect expect) {
        script.server(TAG + "mobs (" + moment + "): start", (server, context) -> {
            discardMobs(server.overworld());
            mobResults.clear();
        });
        for (EntityType<? extends Mob> type : MOB_TYPES) {
            String name = BuiltInRegistries.ENTITY_TYPE.getKey(type).getPath();
            script.server(TAG + "mobs (" + moment + "): a " + name + " in A at the door", (server, context) -> {
                ServerLevel level = server.overworld();
                spawn(level, type);
                mobStartTick = level.getGameTime();
                mobLastOrderTick = mobStartTick - MOB_ORDER_INTERVAL; // the first walk order on the first poll
            });
            script.serverUntil(TAG + "mobs (" + moment + "): the " + name + " walks towards B", (server, context) -> {
                ServerLevel level = server.overworld();
                long now = level.getGameTime();
                if (now - mobLastOrderTick >= MOB_ORDER_INTERVAL) {
                    mobLastOrderTick = now;
                    Vec3 target = Vec3.atLowerCornerOf(base()).add(B_CENTRE);
                    for (Mob mob : liveMobs(level))
                        mob.getNavigation().moveTo(target.x, target.y, target.z, 1.0);
                }
                serverStatus = "mobs=" + moment + " " + name + " t=" + (now - mobStartTick);
                return now - mobStartTick >= MOB_EACH_TICKS;
            }, MOB_EACH_TICKS * 3);
            script.server(TAG + "mobs (" + moment + "): where the " + name + " is",
                    (server, context) -> recordMob(server.overworld()));
        }
        script.server(TAG + "mobs (" + moment + "): evaluate", (server, context) -> evaluateMobs(moment, expect));
    }

    private void spawn(ServerLevel level, EntityType<? extends Mob> type) {
        Mob mob = type.create(level);
        if (mob == null)
            throw new VisualTestException("could not create a " + BuiltInRegistries.ENTITY_TYPE.getKey(type));
        if (mob instanceof Zombie zombie)
            zombie.setBaby(true);
        if (mob instanceof Slime slime)
            slime.setSize(1, true);
        // Only the probe moves them: no goals, so nothing wanders off, attacks or hides in stone.
        mob.goalSelector.removeAllGoals(goal -> true);
        mob.targetSelector.removeAllGoals(goal -> true);
        mob.setPersistenceRequired();
        double halfWidth = mob.getBbWidth() / 2.0;
        BlockPos base = base();
        // Touching the door from A: the mob's east face on the wall plane, standing on the rail.
        mob.moveTo(base.getX() - halfWidth - 0.01, base.getY() + WarehouseRailBlock.HEIGHT_PIXELS / 16.0,
                base.getZ() + 0.5, -90.0F, 0.0F);
        if (!level.addFreshEntity(mob))
            throw new VisualTestException("could not add a " + BuiltInRegistries.ENTITY_TYPE.getKey(type));
        mobs.add(mob.getUUID());
    }

    private List<Mob> liveMobs(ServerLevel level) {
        List<Mob> live = new ArrayList<>();
        for (UUID id : mobs)
            if (level.getEntity(id) instanceof Mob mob && mob.isAlive())
                live.add(mob);
        return live;
    }

    /** Where the mob of this turn ended and whether a path to B exists for it; then it is discarded. */
    private void recordMob(ServerLevel level) {
        BlockPos base = base();
        BlockPos target = BlockPos.containing(Vec3.atLowerCornerOf(base).add(B_CENTRE));
        List<Mob> live = liveMobs(level);
        if (live.size() != 1)
            throw new VisualTestException("expected one tracked mob, found " + live.size());
        Mob mob = live.getFirst();
        Path path = mob.getNavigation().createPath(target, 1);
        boolean reaches = path != null && path.canReach();
        mobResults.add(new MobResult(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getPath(),
                mob.getX() - base.getX(), mob.getY() - base.getY(), mob.getZ() - base.getZ(),
                path == null ? "none" : (reaches ? "reaches B" : "ends short"), reaches));
        discardMobs(level);
    }

    private void evaluateMobs(String moment, MobExpect expect) {
        StringJoiner positions = new StringJoiner("; ");
        int intoDoor = 0;
        int inB = 0;
        int reachingPaths = 0;
        for (MobResult result : mobResults) {
            if (result.x() > 0.0)
                intoDoor++;
            if (result.x() > 1.0)
                inB++;
            if (result.reaches())
                reachingPaths++;
            positions.add(String.format(Locale.ROOT, "%s x=%.2f y=%.2f z=%.2f path=%s", result.name(), result.x(),
                    result.y(), result.z(), result.path()));
        }
        String numbers = mobResults.size() + " of " + MOB_TYPES.size() + " mobs; " + positions;
        switch (expect) {
            case NONE_CROSS -> check(mobResults.size() == MOB_TYPES.size() && intoDoor == 0 && reachingPaths == 0,
                    "[mobs " + moment + "] no small mob enters the door cell or finds a path to B", numbers);
            case SOME_CROSS -> check(inB > 0, "[mobs " + moment + "] control: at least one small mob reaches B through "
                    + "the open column", inB + " in B, " + reachingPaths + " with a path to B; " + numbers);
            case INFORMATION -> LOGGER.info(PREFIX + TAG + "INFO [mobs {}] {} in B, {} with a path to B: {}", moment,
                    inB,
                    reachingPaths, numbers);
        }
    }

    private void discardMobs(ServerLevel level) {
        for (Mob mob : liveMobs(level))
            mob.discard();
        mobs.clear();
    }

    // =================================================================================================================
    // client
    // =================================================================================================================

    private boolean clientCraneReady(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        return level != null && level.getBlockEntity(base().offset(DOCK)) instanceof StackerCraneBlockEntity crane
                && crane.aisleLength() == AISLE_LENGTH;
    }

    private void clientLight(VisualContext context) {
        ClientLevel level = context.minecraft().level;
        if (level == null)
            throw new VisualTestException("no client level for the light colour");
        for (BlockPos offset : List.of(LIGHT_DOOR_CELL, LIGHT_DOOR_CELL.west(), LIGHT_B_CELL, SILL)) {
            int packed = LevelRenderer.getLightColor(level, base().offset(offset));
            LOGGER.info(PREFIX + TAG
                    + "INFO client LevelRenderer.getLightColor at {} (relative {}): packed {} block {} "
                            + "sky {}", base().offset(offset), offset, packed, LightTexture.block(packed),
                    LightTexture.sky(packed));
        }
    }

    private void showCrane(VisualContext context, int position, int craneLevel) {
        ClientLevel level = context.minecraft().level;
        if (level == null || !(level.getBlockEntity(base().offset(DOCK)) instanceof StackerCraneBlockEntity crane)
                || !crane.showClientPose(new CranePose(position, craneLevel, CranePose.RETRACTED, Side.LEFT),
                CranePhase.TRAVEL_TO_TARGET, List.of()))
            throw new VisualTestException("cannot show the crane at position " + position + " level " + craneLevel);
    }

    // =================================================================================================================
    // helpers
    // =================================================================================================================

    private BlockPos base() {
        BlockPos value = origin;
        if (value == null)
            throw new VisualTestException("the probe has not been built yet");
        return value;
    }

    private Object hearth(ServerLevel level) {
        BlockEntity hearth = level.getBlockEntity(base().offset(HEARTH));
        if (hearth == null)
            throw new VisualTestException("no hearth block entity at " + base().offset(HEARTH));
        return hearth;
    }

    private void check(boolean ok, String what, String numbers) {
        LOGGER.info(PREFIX + TAG + "CHECK {} {} {}", ok ? "PASS" : "FAIL", what, numbers);
        if (ok)
            passed.add(what);
        else
            fail(what + " (" + numbers + ")");
    }

    private void fail(String what) {
        LOGGER.error(PREFIX + TAG + "FAILED CHECK: {}", what);
        failures.add(what);
    }

    private void verdict() {
        if (!failures.isEmpty())
            throw new VisualTestException(failures.size() + " probe check(s) failed (" + passed.size() + " passed): "
                    + String.join(" | ", failures));
        LOGGER.info(PREFIX + TAG + "ALL CHECKS PASSED ({} checks)", passed.size());
    }

    private static String modVersion(String modId) {
        return ModList.get().getModContainerById(modId).map(container -> container.getModInfo().getVersion().toString())
                .orElse("not loaded");
    }

    private static String positionsOf(Set<BlockPos> positions) {
        return positions.stream().map(pos -> pos.toShortString()).sorted().toList().toString();
    }

    /**
     * Calls the public method {@code name} of {@code target} by reflection. A missing method fails the run with the
     * class's public method names, so a renamed method can never read as an empty answer.
     */
    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        Method method;
        try {
            method = target.getClass().getMethod(name, types);
        } catch (NoSuchMethodException missing) {
            Set<String> names = new TreeSet<>();
            for (Method candidate : target.getClass().getMethods())
                names.add(candidate.getName());
            throw new VisualTestException(target.getClass().getName() + " has no public " + name
                    + Arrays.toString(types) + "; its public methods are " + names);
        }
        try {
            return method.invoke(target, args);
        } catch (IllegalAccessException | InvocationTargetException error) {
            throw new VisualTestException("calling " + target.getClass().getName() + "#" + name + " failed: " + error);
        }
    }

    private static int staticInt(Class<?> type, String field) {
        try {
            return type.getField(field).getInt(null);
        } catch (NoSuchFieldException | IllegalAccessException error) {
            throw new VisualTestException(type.getName() + " has no public static int " + field + ": " + error);
        }
    }
}
