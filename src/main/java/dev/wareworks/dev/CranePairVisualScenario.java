package dev.wareworks.dev;

import static dev.wareworks.dev.VisualTestHarness.LOGGER;
import static dev.wareworks.dev.VisualTestHarness.PREFIX;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import org.jetbrains.annotations.Nullable;

import com.simibubi.create.AllBlockEntityTypes;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;

import dev.wareworks.client.gui.WarehouseTerminalScreen;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseLayout;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity.DrawnPose;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseOutputBlock;
import dev.wareworks.content.station.WarehouseStationBlockEntity;
import dev.wareworks.content.station.WarehouseTerminalBlock;
import dev.wareworks.content.station.WarehouseTerminalBlockEntity;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Scenario "cranepair" (issue #76, ADR-100): the reporter's video in a real client. A crane that stands still never
 * turns or moves because a controller appeared or vanished, a crane that loses its controller off its own line drives
 * back instead of jumping, and every client crane is drawn where the server has it.
 * <p>
 * <b>Act 1 (fixes A and C).</b> Two docks side by side, R (with its controller behind it) and L, face one east-west
 * rail; a third dock M ends a north aisle whose branch index shifts when L's stub leaves or rejoins R's network. A
 * creative player places a warehouse controller behind L with a real use click and breaks it with a real attack click
 * ({@link RealClicks#attack}): twice with R's and L's motors stopped, twice with the motors running and terminal orders
 * ({@link TerminalOrder}) in flight. The item census is exact around the orders.
 * <p>
 * <b>Act 2 (fix B, D4).</b> A lone crane on a T network far from the spawn works on the side aisle; its motor stops and
 * its controller is broken with a real attack click: the crane keeps its network and is to drive home. A chunk round
 * trip and a save, quit and rejoin keep the flag, the machine block and the yaw; the controller is placed again by a real
 * click while the flag is still set (R9), the motor runs again, the order is served and the crane parks.
 * <p>
 * On <b>every server tick</b> ({@link ServerTickWatch}) every crane's machine block, yaw and rest are published, and the
 * watch fails when a machine moves more than one block in a tick, a resting crane turns, a crane on its own dock with
 * nowhere else to go changes its yaw or block, a turn is faster than the turn budget, or a lost-aisle recovery or a
 * last-resort fallback is counted. On <b>every rendered frame</b> ({@link PoseFrameWatch}) each client crane's drawn
 * machine block and yaw ({@link StackerCraneBlockEntity#lastDrawnPose()}) must equal the server's when the server crane
 * has rested for a few ticks, and lie within reach of it while it moves.
 * <p>
 * Grep {@code cranepair: ALL CHECKS PASSED}.
 */
public final class CranePairVisualScenario implements VisualScenario {
    public static final String NAME = "cranepair";

    private static final String WORLD_FOLDER = "wareworks_visual_cranepair";
    private static final String TAG = NAME + ": ";

    // --- act 1, relative to the origin (R's dock) -------------------------------------------------------------------
    private static final BlockPos R = BlockPos.ZERO;
    private static final BlockPos L = new BlockPos(-1, 0, 0);
    private static final BlockPos M = new BlockPos(6, 0, -5);
    private static final BlockPos R_CONTROLLER = R.south();
    private static final BlockPos L_CONTROLLER = L.south();
    private static final int RAIL_Z = -1;
    private static final int RAIL_WEST = -5;
    private static final int RAIL_EAST = 8;
    private static final BlockPos IRON_RACK = new BlockPos(-3, 0, -2);
    private static final BlockPos GOLD_RACK = new BlockPos(3, 0, 0);
    private static final BlockPos TERMINAL = new BlockPos(1, 0, -2);
    private static final AABB ACT1_BOX_REL = new AABB(-8, -2, -9, 11, 7, 5);

    // --- act 2, relative to the origin: a T network far from the spawn, so its chunks really unload --------------------
    private static final int SITE_X = 480;
    private static final BlockPos T = new BlockPos(SITE_X, 0, 0);
    private static final BlockPos T_CONTROLLER = T.west();
    private static final int T_RAILS = 11;
    private static final int T_BRANCH_X = 8;
    private static final BlockPos T_IRON_RACK = T.offset(9, 0, -2);
    private static final BlockPos T_OUTPUT = T.offset(2, 0, 1);
    private static final AABB ACT2_BOX_REL = new AABB(SITE_X - 4, -2, -7, SITE_X + 15, 7, 5);
    /** Where the player goes for the chunk round trip: far beyond the view distance of the T site. */
    private static final double AWAY_X = SITE_X + 1100.0;

    private static final List<BlockPos> DOCKS = List.of(R, L, M, T);
    private static final int CRANE_RPM = 128;
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey GOLD = ItemKey.of(Items.GOLD_INGOT);
    private static final int ORDER = 16;
    private static final int HOTBAR_CONTROLLER = 0;

    private static final int CLEAR_HEIGHT = 7;
    private static final int SCENE_READY_TIMEOUT_TICKS = 1200;
    private static final int SYNC_TIMEOUT_TICKS = 200;
    private static final int SCREEN_TIMEOUT_TICKS = 300;
    private static final int LINK_TIMEOUT_TICKS = 600;
    private static final int WORK_TIMEOUT_TICKS = 600;
    private static final int REST_TIMEOUT_TICKS = 4000;
    private static final int UNLOAD_TIMEOUT_TICKS = 2400;
    private static final int UNLOADED_TICKS = 100;
    private static final int SETTLE_TICKS = 6;
    /** Ticks the client waits after a screen closed before an attack click (Minecraft#missTime). */
    private static final int AFTER_SCREEN_TICKS = 5;
    private static final long RUN_TIMEOUT_MILLIS = 10L * 60L * 1000L;

    /** Server ticks a crane must have rested unchanged before a drawn frame must show it exactly. */
    private static final long STABLE_TICKS = 4;
    /** Client ticks a mismatch must last before the frame check fails (a frame may see a packet before the watch). */
    private static final long MISMATCH_TICKS = 4;

    private static final CameraView HALL = CameraView.of("hall", -3.5, 6.5, 6.5, 2.5, 0.0, -2.5);
    private static final CameraView AT_TERMINAL = CameraView.of("terminal", 1.5, 3.0, 1.5, 1.5, 0.5, -1.5);
    private static final CameraView T_VIEW = CameraView.of("t-site", SITE_X + 3.5, 8.0, 7.5, SITE_X + 6.0, 0.0,
            -1.5);

    private final PoseFrameWatch frames = new PoseFrameWatch();
    /** The server's cranes as of the last server tick, by absolute dock position (written on the server thread). */
    private final Map<BlockPos, ServerCrane> published = new ConcurrentHashMap<>();
    /** The per-tick watch's last state of each dock (server thread only). */
    private final Map<BlockPos, Seen> seen = new HashMap<>();
    @Nullable
    private volatile BlockPos origin;
    @Nullable
    private volatile ServerTickWatch watch;
    private volatile int fallbacksAtStart;
    private volatile int recoveriesAtStart;
    private volatile long watchedTicks;
    private volatile Map<ItemKey, Long> act1Baseline = Map.of();
    private volatile Map<ItemKey, Long> act2Baseline = Map.of();
    private final Map<BlockPos, Double> yawAtStart = new ConcurrentHashMap<>();
    /** Act 2: the returning crane's machine block and yaw as the controller broke. */
    @Nullable
    private volatile BlockPos returningMachine;
    private volatile double returningYaw;
    @Nullable
    private volatile StackerCraneBlockEntity tBeforeUnload;
    @Nullable
    private volatile ServerLevel levelAtSave;
    private volatile boolean rejoinChecked;
    private volatile int checks;
    /** The T is watched only once its warehouse is ready: a fresh dock aligns its crane on its first refresh. */
    private volatile boolean watchT;

    /** One crane as the server had it on a tick: machine block, yaw, rest, since when unchanged, speed. */
    private record ServerCrane(BlockPos machine, double yaw, boolean resting, long since, long gameTime, double vx) {
        boolean stable() {
            return resting && gameTime - since >= STABLE_TICKS;
        }
    }

    private static final class Seen {
        BlockPos machine;
        double yaw;
        boolean resting;
        boolean onDock;
        long since;
        String state;
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public VisualWorldProfile worldProfile() {
        return VisualWorldProfile.playable(WORLD_FOLDER, WORLD_FOLDER, GameType.CREATIVE);
    }

    @Override
    public void setup(VisualScript script) {
        script.client(TAG + "give the run its own time budget",
                        context -> context.watchdog().rearm(RUN_TIMEOUT_MILLIS, "cranepair run"))
                .server(TAG + "clear the area of act 1 and place the motors", this::placeMotors)
                .server(TAG + "build the pair, the far member, the storage and the terminal", this::buildPair)
                .serverUntil(TAG + "wait until R's warehouse has three cranes parked and its storage read",
                        this::pairReady, SCENE_READY_TIMEOUT_TICKS)
                .server(TAG + "the player flies and holds a warehouse controller", CranePairVisualScenario::equipPlayer);
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CONTROLLER, "the warehouse controller",
                stack -> stack.is(WareworksBlocks.WAREHOUSE_CONTROLLER.asItem()));
        script.waitTicks(40)
                .server(TAG + "start the per-tick watch of every crane", this::startWatch)
                .client(TAG + "start the per-frame check of every drawn crane", frames::start);
    }

    @Override
    public void pass(VisualPass pass, VisualScript script) {
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(HALL).shot("cranepair-hall");
        if (pass != VisualPass.FLYWHEEL) {
            placeBehindL(script);
            GoggleShots.reach(script, NAME, 0.0);
            script.camera(HALL).shot("cranepair-placed");
            breakBehindL(script);
            restCheck(script, "after the no-Flywheel pass");
            finalChecks(script);
            return;
        }
        idleCycles(script);
        runningCycles(script);
        lonelyCrane(script);
    }

    @Override
    public String status(VisualContext context) {
        StringBuilder status = new StringBuilder("checks=" + checks + " ticks=" + watchedTicks);
        for (BlockPos dock : DOCKS) {
            ServerCrane crane = published.get(context.origin().offset(dock));
            if (crane != null)
                status.append(' ').append(name(dock)).append('=').append(crane.machine().toShortString())
                        .append('/').append(fmt(crane.yaw())).append(crane.resting() ? "/rest" : "/move");
        }
        status.append(' ').append(frames.summary());
        return status.toString();
    }

    // --- act 1 ------------------------------------------------------------------------------------------------------

    /** Twice with R's and L's motors stopped: a controller placed behind L and broken again. */
    private void idleCycles(VisualScript script) {
        script.server(TAG + "stop R's and L's motors", (server, context) -> {
            check();
            motor(server.overworld(), context.origin().offset(R).below()).generatedSpeed.setValue(0);
            motor(server.overworld(), context.origin().offset(L).below()).generatedSpeed.setValue(0);
        }).waitTicks(20).server(TAG + "note every crane's resting yaw", (server, context) -> {
            for (BlockPos dock : List.of(R, L, M))
                yawAtStart.put(dock, crane(server.overworld(), context.origin().offset(dock)).craneState().pose()
                        .yaw());
        });
        for (int cycle = 1; cycle <= 2; cycle++) {
            placeBehindL(script);
            script.serverUntil(TAG + "wait until L is a warehouse of its own behind the new controller",
                    (server, context) -> {
                        check();
                        StackerCraneBlockEntity l = crane(server.overworld(), context.origin().offset(L));
                        return !l.isMember() && l.linkedController()
                                .equals(Optional.of(context.origin().offset(L_CONTROLLER)));
                    }, LINK_TIMEOUT_TICKS);
            GoggleShots.reach(script, NAME, 0.0);
            script.camera(HALL).waitTicks(cadences(2));
            if (cycle == 1)
                script.shot("cranepair-placed");
            breakBehindL(script);
            script.serverUntil(TAG + "wait until R's relink took L in again", (server, context) -> {
                check();
                return crane(server.overworld(), context.origin().offset(L)).isMember()
                        && controller(server.overworld(), context.origin().offset(R_CONTROLLER)).craneCount() == 3;
            }, LINK_TIMEOUT_TICKS);
            GoggleShots.reach(script, NAME, 0.0);
            script.camera(HALL).waitTicks(cadences(2));
            if (cycle == 1)
                script.shot("cranepair-broken");
        }
        script.server(TAG + "CHECK the stopped cranes kept yaw and block", (server, context) -> {
            check();
            for (BlockPos dock : List.of(R, L, M)) {
                StackerCraneBlockEntity crane = crane(server.overworld(), context.origin().offset(dock));
                double yaw = crane.craneState().pose().yaw();
                if (Math.abs(CranePose.yawDelta(yawAtStart.get(dock), yaw)) > 1.0e-9
                        || !crane.machineBlock().equals(context.origin().offset(dock)))
                    throw new VisualTestException(name(dock) + " stands at " + crane.machineBlock().toShortString()
                            + " with yaw " + fmt(yaw) + ", it rested at yaw " + fmt(yawAtStart.get(dock)));
            }
            pass("every resting crane kept its yaw and its machine block across two controller place/break "
                    + "cycles behind L with the motors stopped");
        }).server(TAG + "start R's and L's motors again", (server, context) -> {
            motor(server.overworld(), context.origin().offset(R).below()).generatedSpeed.setValue(CRANE_RPM);
            motor(server.overworld(), context.origin().offset(L).below()).generatedSpeed.setValue(CRANE_RPM);
        });
    }

    /** Twice with the motors running: terminal orders in flight, a controller placed behind L and broken again. */
    private void runningCycles(VisualScript script) {
        script.serverUntil(TAG + "wait until the census box of act 1 is loaded and every crane rests",
                (server, context) -> {
                    check();
                    return SceneItemCensus.isFullyLoaded(server.overworld(), act1Box(context))
                            && allParked(server.overworld(), context.origin());
                }, REST_TIMEOUT_TICKS)
                .server(TAG + "census before the orders", (server, context) -> {
                    act1Baseline = SceneItemCensus.take(server.overworld(), act1Box(context));
                    LOGGER.info(PREFIX + TAG + "act 1 baseline {}", SceneItemCensus.describe(act1Baseline));
                });
        for (int cycle = 1; cycle <= 2; cycle++) {
            order(script);
            placeBehindL(script);
            GoggleShots.reach(script, NAME, 0.0);
            script.camera(HALL).waitTicks(cadences(2)).server(TAG + "L after the placement with cranes at work",
                    (server, context) -> {
                        check();
                        LOGGER.info(PREFIX + TAG + "L: {}",
                                describe(crane(server.overworld(), context.origin().offset(L))));
                    });
            breakBehindL(script);
            GoggleShots.reach(script, NAME, 0.0);
            script.camera(HALL).waitTicks(cadences(2));
        }
        restCheck(script, "after the orders");
        script.server(TAG + "CHECK the census of act 1 after the orders", (server, context) -> {
            check();
            SceneItemCensus.assertEquals(server.overworld(), act1Box(context), act1Baseline, TAG
                    + "after two controller place/break cycles with orders in flight");
            WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(
                    server.overworld(), context.origin().offset(TERMINAL));
            pass("census exact after two controller place/break cycles with orders in flight (terminal holds "
                    + (terminal == null ? "nothing" : terminal.bufferedItems().count(IRON) + " iron, "
                            + terminal.bufferedItems().count(GOLD) + " gold") + ")");
            if (frames.restingChecks(context.origin().offset(L)) == 0
                    || frames.restingChecks(context.origin().offset(M)) == 0
                    || frames.restingChecks(context.origin().offset(R)) == 0 || frames.movingChecks() == 0)
                throw new VisualTestException("the frame check saw too little of act 1: " + frames.summary());
            pass("every drawn crane of act 1 matched the server: " + frames.summary());
        });
    }

    /** One order of iron and one of gold, clicked in the terminal's real screen; waits until a crane works. */
    private void order(VisualScript script) {
        script.camera(AT_TERMINAL).server(TAG + "open the terminal screen", (server, context) -> {
                    WarehouseTerminalBlockEntity terminal = WareworksBlockEntityTypes.WAREHOUSE_TERMINAL.getNullable(
                            server.overworld(), context.origin().offset(TERMINAL));
                    if (terminal == null || !terminal.openScreen(context.serverPlayer(server)))
                        throw new VisualTestException("the terminal screen could not be opened");
                })
                .until(TAG + "wait until the terminal offers iron and gold",
                        context -> context.minecraft().screen instanceof WarehouseTerminalScreen terminal && terminal.hasStock() && terminal.entry(IRON).isPresent()
                                && terminal.entry(GOLD).isPresent(), SCREEN_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "scroll the requested amount to " + ORDER,
                        context -> TerminalOrder.scrollAmount(context, NAME, ORDER))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "click the iron cell", context -> TerminalOrder.clickCell(context, NAME, IRON))
                .waitTicks(SETTLE_TICKS)
                .client(TAG + "click the gold cell", context -> TerminalOrder.clickCell(context, NAME, GOLD))
                .serverUntil(TAG + "wait until a crane works on the orders", (server, context) -> {
                    check();
                    for (BlockPos dock : List.of(R, L, M))
                        if (crane(server.overworld(), context.origin().offset(dock)).currentJob().isPresent())
                            return true;
                    return false;
                }, WORK_TIMEOUT_TICKS)
                .client(TAG + "close the terminal screen", context -> {
                    LocalPlayer player = context.minecraft().player;
                    if (player != null)
                        player.closeContainer();
                })
                .until(TAG + "wait until the terminal screen is closed", context -> context.minecraft().screen == null,
                        SCREEN_TIMEOUT_TICKS)
                .waitTicks(AFTER_SCREEN_TICKS);
    }

    private void placeBehindL(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.rightClick(script, NAME, RealClicks.click("the ground behind L", L_CONTROLLER.below(),
                Direction.UP, new Vec3(0.0, 2.2, 2.5)));
        script.serverUntil(TAG + "wait until the controller stands behind L facing north", (server, context) -> {
            check();
            BlockState state = server.overworld().getBlockState(context.origin().offset(L_CONTROLLER));
            if (state.isAir())
                return false;
            if (!state.is(WareworksBlocks.WAREHOUSE_CONTROLLER.get())
                    || state.getValue(WarehouseControllerBlock.FACING) != Direction.NORTH)
                throw new VisualTestException("the click placed " + state + " behind L");
            return true;
        }, SYNC_TIMEOUT_TICKS);
    }

    private void breakBehindL(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.attack(script, NAME, "the controller behind L", L_CONTROLLER, Direction.SOUTH,
                new Vec3(0.0, 1.0, 2.5));
    }

    /** Waits until all three cranes of act 1 rest on their docks, L a member of R's warehouse again. */
    private void restCheck(VisualScript script, String when) {
        int[] polls = {0};
        script.serverUntil(TAG + "wait until every crane of act 1 rests on its dock " + when, (server, context) -> {
            check();
            boolean parked = allParked(server.overworld(), context.origin());
            if (!parked && ++polls[0] % 400 == 0)
                LOGGER.info(PREFIX + TAG + "still waiting for the pair to rest: {}",
                        describePair(server.overworld(), context.origin()));
            return parked;
        }, REST_TIMEOUT_TICKS).server(TAG + "CHECK the pair rests " + when, (server, context) -> {
            check();
            pass("R, L and M rest on their own docks, L a member of R's warehouse again, " + when);
        });
    }

    private static String describePair(ServerLevel level, BlockPos origin) {
        WarehouseControllerBlockEntity controller = controller(level, origin.offset(R_CONTROLLER));
        StringBuilder text = new StringBuilder("R's controller: " + controller.craneCount() + " cranes, status "
                + controller.status() + ", membership dirty " + controller.isMembershipDirty());
        for (BlockPos dock : List.of(R, L, M))
            text.append(" | ").append(name(dock)).append(": ").append(describe(crane(level, origin.offset(dock))));
        return text.toString();
    }

    private boolean allParked(ServerLevel level, BlockPos origin) {
        WarehouseControllerBlockEntity controller = controller(level, origin.offset(R_CONTROLLER));
        if (controller.craneCount() != 3 || controller.isMembershipDirty())
            return false;
        for (BlockPos dock : List.of(R, L, M)) {
            StackerCraneBlockEntity crane = crane(level, origin.offset(dock));
            if (!crane.parkedOnOwnDock() || crane.craneState().phase() != CranePhase.IDLE
                    || crane.currentJob().isPresent()
                    || !samePose(crane.craneState().pose(), crane.craneState().target()))
                return false;
        }
        return crane(level, origin.offset(L)).isMember();
    }

    // --- act 2 ------------------------------------------------------------------------------------------------------

    private void lonelyCrane(VisualScript script) {
        script.server(TAG + "clear the area of act 2 and build the T network", this::buildT);
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(T_VIEW)
                .serverUntil(TAG + "wait until the T's warehouse is ready", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    if (!SceneItemCensus.isFullyLoaded(level, act2Box(context)))
                        return false;
                    WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER
                            .getNullable(level, context.origin().offset(T_CONTROLLER));
                    StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level,
                            context.origin().offset(T));
                    return controller != null && crane != null && controller.status() == ControllerStatus.READY
                            && controller.pendingSnapshotCount() == 0 && crane.isControllerLinked()
                            && crane.parkedOnOwnDock() && controller.countOf(IRON) == 64;
                }, SCENE_READY_TIMEOUT_TICKS)
                .waitTicks(20)
                .server(TAG + "census and an order of iron from the branch to the main line", (server, context) -> {
                    check();
                    watchT = true;
                    act2Baseline = SceneItemCensus.take(server.overworld(), act2Box(context));
                    RequestResult result = controller(server.overworld(), context.origin().offset(T_CONTROLLER))
                            .request(context.origin().offset(T_OUTPUT), IRON, ORDER);
                    if (!result.isAccepted())
                        throw new VisualTestException("the T's order was refused: " + result);
                })
                .serverUntil(TAG + "wait until the crane is out on the branch, then stop its motor",
                        (server, context) -> {
                            check();
                            StackerCraneBlockEntity crane = crane(server.overworld(), context.origin().offset(T));
                            CranePose pose = crane.craneState().pose();
                            if (pose.branch() == 0 || pose.x() < 1.0)
                                return false;
                            motor(server.overworld(), context.origin().offset(T).below()).generatedSpeed.setValue(0);
                            return true;
                        }, WORK_TIMEOUT_TICKS)
                .waitTicks(10)
                .camera(T_VIEW).shot("cranepair-branch");
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        RealClicks.attack(script, NAME, "the T's controller", T_CONTROLLER, Direction.WEST,
                new Vec3(-2.5, 1.0, 0.0));
        script.server(TAG + "CHECK the crane keeps its network to drive home", (server, context) -> {
            check();
            StackerCraneBlockEntity crane = crane(server.overworld(), context.origin().offset(T));
            if (!crane.isReturningHome() || crane.networkGeometry().branchCount() < 2
                    || crane.craneState().pose().branch() == 0)
                throw new VisualTestException("after the break the crane is " + describe(crane));
            returningMachine = crane.machineBlock();
            returningYaw = crane.craneState().pose().yaw();
            pass("the controller broke while the crane stood on the branch at "
                    + crane.machineBlock().toShortString() + ": it keeps its network to drive home");
        });
        chunkRoundTrip(script);
        saveAndRejoin(script);
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(T_VIEW).shot("cranepair-returning");
        replaceWhileReturning(script);
        GoggleShots.reach(script, NAME, 0.0);
        script.camera(T_VIEW).shot("cranepair-parked");
    }

    private void chunkRoundTrip(VisualScript script) {
        script.server(TAG + "the player flies far away from the T", (server, context) -> {
                    check();
                    tBeforeUnload = crane(server.overworld(), context.origin().offset(T));
                    ServerPlayer player = context.serverPlayer(server);
                    BlockPos at = context.origin();
                    player.teleportTo(server.overworld(), at.getX() + AWAY_X, at.getY() + 20.0, at.getZ() + 0.5,
                            player.getYRot(), player.getXRot());
                })
                .serverUntil(TAG + "wait until the T's chunks really unload", (server, context) -> {
                    check();
                    StackerCraneBlockEntity before = tBeforeUnload;
                    return before != null && before.isRemoved()
                            && !server.overworld().isLoaded(context.origin().offset(T));
                }, UNLOAD_TIMEOUT_TICKS)
                .waitTicks(UNLOADED_TICKS)
                .camera(T_VIEW)
                .serverUntil(TAG + "wait until the T is loaded again", (server, context) -> {
                    check();
                    return SceneItemCensus.isFullyLoaded(server.overworld(), act2Box(context));
                }, SCENE_READY_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .server(TAG + "CHECK the returning crane after the chunk round trip", (server, context) -> {
                    check();
                    StackerCraneBlockEntity crane = crane(server.overworld(), context.origin().offset(T));
                    if (crane == tBeforeUnload)
                        throw new VisualTestException("the T's dock was never reloaded");
                    assertStillReturning(crane, "after the chunk round trip");
                    pass("returning crane kept its way home across a chunk round trip ("
                            + crane.machineBlock().toShortString() + ", yaw " + fmt(returningYaw) + ")");
                });
    }

    private void saveAndRejoin(VisualScript script) {
        script.server(TAG + "save the world while the crane is to drive home", (server, context) -> {
            check();
            rejoinChecked = false;
            levelAtSave = server.overworld();
            published.clear();
            server.saveEverything(true, true, true);
        });
        VisualWorld.reload(script, worldProfile());
        RealClicks.fly(script, NAME);
        script.serverUntil(TAG + "the T is loaded after the rejoin",
                        (server, context) -> SceneItemCensus.isFullyLoaded(server.overworld(), act2Box(context)),
                        SCENE_READY_TIMEOUT_TICKS)
                .waitTicks(SETTLE_TICKS)
                .server(TAG + "CHECK the returning crane after the rejoin", (server, context) -> {
                    check();
                    if (!rejoinChecked)
                        throw new VisualTestException("the per-tick watch never saw the T after the rejoin");
                    assertStillReturning(crane(server.overworld(), context.origin().offset(T)), "after the rejoin");
                    pass("the returning flag, machine block and yaw were the same on the first server tick after a "
                            + "save, quit and rejoin");
                });
        RequesterVisualScenario.selectHotbar(script, HOTBAR_CONTROLLER, "the warehouse controller",
                stack -> stack.is(WareworksBlocks.WAREHOUSE_CONTROLLER.asItem()));
    }

    private void assertStillReturning(StackerCraneBlockEntity crane, String when) {
        BlockPos machine = returningMachine;
        if (!crane.isReturningHome() || !crane.machineBlock().equals(machine)
                || Math.abs(CranePose.yawDelta(returningYaw, crane.craneState().pose().yaw())) > 1.0e-9
                || crane.networkGeometry().branchCount() < 2)
            throw new VisualTestException(when + " the crane is " + describe(crane) + ", it was to drive home from "
                    + machine + " with yaw " + fmt(returningYaw));
    }

    /** R9: the controller placed again by a real click while the crane is still to drive home (motor stopped). */
    private void replaceWhileReturning(VisualScript script) {
        GoggleShots.reach(script, NAME, GoggleShots.vanillaReach());
        script.server(TAG + "CHECK the flag is set just before the re-placement", (server, context) -> {
            check();
            assertStillReturning(crane(server.overworld(), context.origin().offset(T)), "before the re-placement");
            pass("the crane is still to drive home as the controller is placed again (motor stopped)");
        });
        RealClicks.rightClick(script, NAME, RealClicks.click("the ground behind the T", T_CONTROLLER.below(),
                Direction.UP, new Vec3(-2.5, 2.2, 0.0)));
        script.serverUntil(TAG + "wait until the T's dock is linked to the new controller", (server, context) -> {
                    check();
                    BlockState state = server.overworld().getBlockState(context.origin().offset(T_CONTROLLER));
                    if (!state.isAir() && (!state.is(WareworksBlocks.WAREHOUSE_CONTROLLER.get())
                            || state.getValue(WarehouseControllerBlock.FACING) != Direction.EAST))
                        throw new VisualTestException("the click placed " + state + " behind the T");
                    return crane(server.overworld(), context.origin().offset(T)).linkedController()
                            .equals(Optional.of(context.origin().offset(T_CONTROLLER)));
                }, LINK_TIMEOUT_TICKS)
                .server(TAG + "CHECK the new controller adopted the crane in place", (server, context) -> {
                    check();
                    StackerCraneBlockEntity crane = crane(server.overworld(), context.origin().offset(T));
                    if (crane.isReturningHome() || !crane.machineBlock().equals(returningMachine)
                            || Math.abs(CranePose.yawDelta(returningYaw, crane.craneState().pose().yaw())) > 1.0e-9)
                        throw new VisualTestException("after the re-placement the crane is " + describe(crane));
                    pass("the controller placed again while the crane was to drive home adopted it in place: the "
                            + "return ended, machine block and yaw unchanged");
                })
                .server(TAG + "start the T's motor again", (server, context) ->
                        motor(server.overworld(), context.origin().offset(T).below()).generatedSpeed
                                .setValue(CRANE_RPM))
                .serverUntil(TAG + "wait until the order is served and the crane parks", (server, context) -> {
                    check();
                    ServerLevel level = server.overworld();
                    StackerCraneBlockEntity crane = crane(level, context.origin().offset(T));
                    return level.getBlockEntity(context.origin().offset(T_OUTPUT))
                            instanceof WarehouseStationBlockEntity output && output.bufferedItems().count(IRON) == ORDER
                            && crane.parkedOnOwnDock() && crane.craneState().phase() == CranePhase.IDLE
                            && crane.currentJob().isEmpty();
                }, REST_TIMEOUT_TICKS)
                .server(TAG + "CHECK the census of act 2", (server, context) -> {
                    check();
                    SceneItemCensus.assertEquals(server.overworld(), act2Box(context), act2Baseline,
                            TAG + "after the order was served across a chunk round trip and a rejoin");
                    if (frames.restingChecks(context.origin().offset(T)) == 0)
                        throw new VisualTestException("the frame check never saw the T at rest: " + frames.summary());
                    pass("the order of " + ORDER + " iron was served, the crane parked, census exact");
                });
    }

    private void finalChecks(VisualScript script) {
        script.server(TAG + "the last per-tick and per-frame checks", (server, context) -> {
            check();
            if (StackerCraneBlockEntity.lastResortFallbacks() != fallbacksAtStart)
                throw new VisualTestException("a last-resort fallback was taken");
            pass("no machine moved more than one block in a tick, no resting crane turned, no lost-aisle recovery "
                    + "and no last-resort fallback in " + watchedTicks + " watched server ticks");
            pass("frame summary: " + frames.summary());
        }).client(TAG + "stop the per-frame check", context -> frames.stop()).server(TAG + "stop the per-tick watch",
                (server, context) -> {
                    ServerTickWatch running = watch;
                    if (running != null)
                        running.stop();
                }).client(TAG + "every check passed", context -> LOGGER.info(PREFIX + TAG
                        + "ALL CHECKS PASSED ({} checks: a controller placed and broken behind the second of two "
                        + "adjacent docks four times with real clicks, twice with orders in flight, no crane turned or "
                        + "moved; a lone crane whose controller broke on a branch kept its way home across a chunk "
                        + "round trip and a save, quit and rejoin, was adopted in place by a controller placed again "
                        + "and served its order; every drawn crane matched the server: {})", checks, frames.summary()));
    }

    // --- the per-tick watch -------------------------------------------------------------------------------------------

    private void startWatch(MinecraftServer server, VisualContext context) {
        fallbacksAtStart = StackerCraneBlockEntity.lastResortFallbacks();
        recoveriesAtStart = StackerCraneBlockEntity.lostAisleRecoveries();
        watch = ServerTickWatch.start(NAME, this::tick);
    }

    /**
     * Every server tick: each loaded dock's crane is compared with the tick before (also across a chunk reload and a
     * rejoin, so a crane can never come back elsewhere) and published for the frame check.
     */
    private void tick(MinecraftServer server) {
        BlockPos at = origin;
        if (at == null)
            return;
        watchedTicks++;
        ServerLevel level = server.overworld();
        if (StackerCraneBlockEntity.lastResortFallbacks() != fallbacksAtStart)
            throw new VisualTestException("a last-resort fallback was taken (issue76 fallback)");
        if (StackerCraneBlockEntity.lostAisleRecoveries() != recoveriesAtStart)
            throw new VisualTestException("a crane was put back on the aisle at its dock (lost-aisle recovery)");
        long now = level.getGameTime();
        for (BlockPos dock : DOCKS) {
            BlockPos pos = at.offset(dock);
            if (dock.equals(T) && !watchT)
                continue;
            // Never through Level#getBlockEntity: its chunk lookup adds a one-tick ticket, and a check on every tick
            // would keep the chunk loaded for ever.
            LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(pos.getX()),
                    SectionPos.blockToSectionCoord(pos.getZ()));
            if (chunk == null)
                continue;
            StackerCraneBlockEntity crane = chunk.getBlockEntity(pos) instanceof StackerCraneBlockEntity found
                    ? found : null;
            if (crane == null)
                throw new VisualTestException("the dock " + name(dock) + " is gone");
            ServerLevel saved = levelAtSave;
            if (dock.equals(T) && saved != null && saved != level) {
                levelAtSave = null;
                assertStillReturning(crane, "on the first server tick after the rejoin (game time " + now + ")");
                rejoinChecked = true;
            }
            CranePose pose = crane.craneState().pose();
            CranePose target = crane.craneState().target();
            BlockPos machine = crane.machineBlock();
            boolean resting = crane.craneState().phase() == CranePhase.IDLE && crane.currentJob().isEmpty()
                    && samePose(pose, target);
            boolean onDock = machine.equals(pos) && blockOf(crane.warehouse(), target).equals(pos);
            double vx = crane.currentSpeeds().vx();
            String state = describe(crane);
            Seen last = seen.get(pos);
            if (last == null) {
                last = new Seen();
                last.machine = machine;
                last.yaw = pose.yaw();
                last.resting = resting;
                last.onDock = onDock;
                last.since = now;
                last.state = state;
                seen.put(pos, last);
            } else {
                String where = name(dock) + " at game time " + now;
                double dyaw = Math.abs(CranePose.yawDelta(last.yaw, pose.yaw()));
                if (machine.distManhattan(last.machine) > 1)
                    throw new VisualTestException(where + " JUMPED from " + last.machine.toShortString() + " to "
                            + machine.toShortString() + " | " + last.state + " -> " + state);
                double penalty = WareworksConfig.turnPenaltyBlocks();
                double allowed = (penalty > 0.0 ? vx / penalty : 4.0) + 1.0e-6;
                if (dyaw > allowed)
                    throw new VisualTestException(where + " TURNED " + fmt(dyaw) + " quarter turns in one tick "
                            + "(allowed " + fmt(allowed) + ") | " + last.state + " -> " + state);
                if (last.resting && resting && dyaw > 1.0e-9)
                    throw new VisualTestException(where + " TURNED while resting | " + last.state + " -> " + state);
                if (last.onDock && onDock && (dyaw > 1.0e-9 || !machine.equals(last.machine)))
                    throw new VisualTestException(where + " TURNED on its own dock | " + last.state + " -> "
                            + state);
                if (!machine.equals(last.machine) || dyaw > 1.0e-9 || resting != last.resting)
                    last.since = now;
                if (!state.equals(last.state))
                    LOGGER.debug(PREFIX + TAG + "{}: {}", where, state);
                last.machine = machine;
                last.yaw = pose.yaw();
                last.resting = resting;
                last.onDock = onDock;
                last.state = state;
            }
            published.put(pos.immutable(), new ServerCrane(machine, pose.yaw(), resting, last.since, now, vx));
        }
    }

    private void check() {
        ServerTickWatch running = watch;
        if (running != null)
            running.check();
        frames.check();
    }

    private void pass(String what) {
        checks++;
        LOGGER.info(PREFIX + TAG + "CHECK PASS {}", what);
    }

    // --- build (server thread) ----------------------------------------------------------------------------------------

    private void placeMotors(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        if (!level.isLoaded(new BlockPos(0, level.getMinBuildHeight(), 0)))
            throw new VisualTestException("the chunk of the scene origin is not loaded");
        BlockPos dock = new BlockPos(0, level.getHeight(Heightmap.Types.WORLD_SURFACE, 0, 0), 0);
        context.setOrigin(dock);
        origin = dock;
        clear(level, dock, ACT1_BOX_REL);
        for (BlockPos crane : List.of(R, L, M))
            level.setBlockAndUpdate(dock.offset(crane).below(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                    .setValue(CreativeMotorBlock.FACING, Direction.UP));
    }

    private static void clear(ServerLevel level, BlockPos origin, AABB box) {
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset((int) box.minX, 0, (int) box.minZ),
                origin.offset((int) box.maxX, CLEAR_HEIGHT, (int) box.maxZ)))
            level.setBlockAndUpdate(pos.immutable(), Blocks.AIR.defaultBlockState());
    }

    private void buildPair(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos at = context.origin();
        for (BlockPos crane : List.of(R, L, M))
            motor(level, at.offset(crane).below()).generatedSpeed.setValue(CRANE_RPM);
        for (int x = RAIL_WEST; x <= RAIL_EAST; x++)
            level.setBlockAndUpdate(at.offset(x, 0, RAIL_Z), WarehouseRailBlock.along(Direction.Axis.X));
        for (int z = M.getZ() + 1; z < RAIL_Z; z++)
            level.setBlockAndUpdate(at.offset(M.getX(), 0, z), WarehouseRailBlock.along(Direction.Axis.Z));
        dock(level, at.offset(R), Direction.NORTH);
        dock(level, at.offset(L), Direction.NORTH);
        dock(level, at.offset(M), Direction.SOUTH);
        level.setBlockAndUpdate(at.offset(R_CONTROLLER), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.NORTH));
        storage(level, at.offset(IRON_RACK), Direction.NORTH, IRON, 128);
        storage(level, at.offset(GOLD_RACK), Direction.SOUTH, GOLD, 128);
        level.setBlockAndUpdate(at.offset(TERMINAL), WareworksBlocks.WAREHOUSE_TERMINAL.getDefaultState()
                .setValue(WarehouseTerminalBlock.FACING, Direction.SOUTH));
    }

    private void buildT(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos at = context.origin();
        clear(level, at, ACT2_BOX_REL);
        BlockPos dock = at.offset(T);
        level.setBlockAndUpdate(dock.below(), AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(CreativeMotorBlock.FACING, Direction.UP));
        motor(level, dock.below()).generatedSpeed.setValue(CRANE_RPM);
        for (int x = 1; x <= T_RAILS; x++)
            level.setBlockAndUpdate(dock.offset(x, 0, 0), WarehouseRailBlock.along(Direction.Axis.X));
        for (int z = -3; z <= -1; z++)
            level.setBlockAndUpdate(dock.offset(T_BRANCH_X, 0, z), WarehouseRailBlock.along(Direction.Axis.Z));
        dock(level, dock, Direction.EAST);
        level.setBlockAndUpdate(at.offset(T_CONTROLLER), WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState()
                .setValue(WarehouseControllerBlock.FACING, Direction.EAST));
        storage(level, at.offset(T_IRON_RACK), Direction.EAST, IRON, 64);
        level.setBlockAndUpdate(at.offset(T_OUTPUT), WareworksBlocks.WAREHOUSE_OUTPUT.getDefaultState()
                .setValue(WarehouseOutputBlock.FACING, Direction.NORTH));
    }

    private static void dock(ServerLevel level, BlockPos pos, Direction facing) {
        level.setBlockAndUpdate(pos, WareworksBlocks.STACKER_CRANE.getDefaultState()
                .setValue(HorizontalKineticBlock.HORIZONTAL_FACING, facing));
    }

    /** An interface at {@code rack} facing {@code away} with a chest beyond it holding {@code count} of {@code key}. */
    private static void storage(ServerLevel level, BlockPos rack, Direction away, ItemKey key, int count) {
        BlockPos chest = rack.relative(away);
        level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, away));
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, chest, null);
        if (handler == null)
            throw new VisualTestException("no chest at " + chest);
        for (int left = count; left > 0; left -= 64) {
            ItemStack rest = ItemHandlerHelper.insertItem(handler, key.toStack(Math.min(64, left)), false);
            if (!rest.isEmpty())
                throw new VisualTestException("the chest refused " + rest);
        }
        level.setBlockAndUpdate(rack, WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, away));
    }

    private boolean pairReady(MinecraftServer server, VisualContext context) {
        ServerLevel level = server.overworld();
        BlockPos at = context.origin();
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                at.offset(R_CONTROLLER));
        if (controller == null || controller.status() != ControllerStatus.READY
                || controller.pendingSnapshotCount() != 0 || controller.countOf(IRON) != 128
                || controller.countOf(GOLD) != 128)
            return false;
        return allParked(level, at);
    }

    private static void equipPlayer(MinecraftServer server, VisualContext context) {
        ServerPlayer player = context.serverPlayer(server);
        BlockPos above = context.origin().offset(0, 5, 5);
        player.teleportTo(server.overworld(), above.getX() + 0.5, above.getY(), above.getZ() + 0.5, player.getYRot(),
                player.getXRot());
        player.getAbilities().flying = true;
        player.onUpdateAbilities();
        player.getInventory().clearContent();
        player.getInventory().setItem(HOTBAR_CONTROLLER, new ItemStack(WareworksBlocks.WAREHOUSE_CONTROLLER.asItem()));
        player.inventoryMenu.broadcastChanges();
    }

    // --- positions and block entities -------------------------------------------------------------------------------

    private static int cadences(int n) {
        return WareworksConfig.geometryRefreshTicks() * n + 2;
    }

    private static AABB act1Box(VisualContext context) {
        return ACT1_BOX_REL.move(context.origin().getX(), context.origin().getY(), context.origin().getZ());
    }

    private static AABB act2Box(VisualContext context) {
        return ACT2_BOX_REL.move(context.origin().getX(), context.origin().getY(), context.origin().getZ());
    }

    private static BlockPos blockOf(WarehouseLayout frame, CranePose pose) {
        Vec3 offset = frame.railOffset(pose.branch(), (int) Math.rint(pose.x()));
        return frame.dock().offset((int) Math.round(offset.x), 0, (int) Math.round(offset.z));
    }

    /**
     * Whether two poses stand in the same place: {@link CranePose#equals} tells {@code -0.0} from {@code 0.0}, and a
     * relabelled crane may rest at {@code x = -0.0} with its target at {@code 0.0}.
     */
    private static boolean samePose(CranePose a, CranePose b) {
        return a.branch() == b.branch() && a.side() == b.side() && Math.abs(a.x() - b.x()) < 1.0e-9
                && Math.abs(a.y() - b.y()) < 1.0e-9 && Math.abs(a.arm() - b.arm()) < 1.0e-9
                && Math.abs(CranePose.yawDelta(a.yaw(), b.yaw())) < 1.0e-9;
    }

    private static String name(BlockPos dock) {
        return dock.equals(R) ? "R" : dock.equals(L) ? "L" : dock.equals(M) ? "M" : "T";
    }

    private static String describe(StackerCraneBlockEntity crane) {
        CranePose pose = crane.craneState().pose();
        CranePose target = crane.craneState().target();
        return "pose(b=" + pose.branch() + " x=" + fmt(pose.x()) + " yaw=" + fmt(pose.yaw()) + ") target(b="
                + target.branch() + " x=" + fmt(target.x()) + " yaw=" + fmt(target.yaw()) + ") block "
                + crane.machineBlock().toShortString() + " phase " + crane.craneState().phase() + " job "
                + crane.currentJob().isPresent() + " member " + crane.isMember() + " linked "
                + crane.linkedController().map(BlockPos::toShortString).orElse("none") + " returning "
                + crane.isReturningHome() + " kept " + crane.isRestingSenseKept() + " branches "
                + crane.networkGeometry().branchCount() + " arm " + fmt(pose.arm()) + " moving "
                + crane.craneState().isMoving() + " previous " + crane.craneState().previousPose() + " parked "
                + crane.parkedOnOwnDock();
    }

    private static String fmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    private static StackerCraneBlockEntity crane(ServerLevel level, BlockPos pos) {
        StackerCraneBlockEntity crane = WareworksBlockEntityTypes.STACKER_CRANE.getNullable(level, pos);
        if (crane == null)
            throw new VisualTestException("no dock at " + pos);
        return crane;
    }

    private static WarehouseControllerBlockEntity controller(ServerLevel level, BlockPos pos) {
        WarehouseControllerBlockEntity controller = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER.getNullable(level,
                pos);
        if (controller == null)
            throw new VisualTestException("no warehouse controller at " + pos);
        return controller;
    }

    private static CreativeMotorBlockEntity motor(ServerLevel level, BlockPos pos) {
        CreativeMotorBlockEntity motor = AllBlockEntityTypes.MOTOR.getNullable(level, pos);
        if (motor == null)
            throw new VisualTestException("the creative motor at " + pos + " is missing");
        return motor;
    }

    // =================================================================================================================
    // the per-frame check
    // =================================================================================================================

    /**
     * The check of every rendered frame (render thread, which is the client thread): before the block entities are
     * drawn it clears each dock's draw record; after they are drawn, each crane that was drawn this frame
     * ({@link StackerCraneBlockEntity#lastDrawnPose()}) is compared with the server's crane of the last server tick.
     * A server crane that has rested unchanged for {@value #STABLE_TICKS} ticks must be drawn on exactly its machine
     * block with exactly its yaw; a moving one within {@code 2 * vx + 1.5} blocks (two ticks of travel plus the
     * rounding of both machine blocks). A frame may see a sync packet a moment before the server's tick publishes it,
     * so a mismatch fails only once it lasted {@value #MISMATCH_TICKS} client ticks; a stale client crane never ends.
     */
    private final class PoseFrameWatch {
        private static final int MAX_LOGGED = 20;
        private final Consumer<RenderLevelStageEvent> listener = this::onStage;
        private final Map<BlockPos, Long> mismatchSince = new HashMap<>();
        private final Map<BlockPos, Long> resting = new ConcurrentHashMap<>();
        private boolean running;
        @Nullable
        private volatile String failure;
        private int logged;
        private volatile long frames;
        private volatile long moving;
        private volatile long mismatches;

        void start(VisualContext context) {
            if (!running)
                NeoForge.EVENT_BUS.addListener(RenderLevelStageEvent.class, listener);
            running = true;
        }

        void stop() {
            if (running)
                NeoForge.EVENT_BUS.unregister(listener);
            running = false;
            for (StackerCraneBlockEntity crane : clientCranes())
                crane.stopDrawn();
        }

        void check() {
            String found = failure;
            if (found != null)
                throw new VisualTestException(found);
        }

        long restingChecks(BlockPos dock) {
            return resting.getOrDefault(dock, 0L);
        }

        long movingChecks() {
            return moving;
        }

        String summary() {
            StringBuilder text = new StringBuilder(frames + " frames, resting draws checked");
            for (BlockPos dock : DOCKS) {
                BlockPos at = origin;
                if (at != null)
                    text.append(' ').append(name(dock)).append('=').append(restingChecks(at.offset(dock)));
            }
            return text.append(", ").append(moving).append(" moving draws checked, ").append(mismatches)
                    .append(" passing mismatches").toString();
        }

        private List<StackerCraneBlockEntity> clientCranes() {
            ClientLevel level = Minecraft.getInstance().level;
            BlockPos at = origin;
            List<StackerCraneBlockEntity> cranes = new ArrayList<>();
            if (level == null || at == null)
                return cranes;
            for (BlockPos dock : DOCKS)
                if (level.getBlockEntity(at.offset(dock)) instanceof StackerCraneBlockEntity crane)
                    cranes.add(crane);
            return cranes;
        }

        private void onStage(RenderLevelStageEvent event) {
            if (!running || failure != null)
                return;
            try {
                if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES)
                    clientCranes().forEach(StackerCraneBlockEntity::resetDrawn);
                else if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES)
                    afterBlockEntities();
            } catch (RuntimeException error) {
                fail("the frame check threw " + error);
                LOGGER.error(PREFIX + TAG + "the frame check threw", error);
            }
        }

        private void afterBlockEntities() {
            ClientLevel level = Minecraft.getInstance().level;
            if (level == null)
                return;
            frames++;
            long clientTime = level.getGameTime();
            for (StackerCraneBlockEntity crane : clientCranes()) {
                BlockPos dock = crane.getBlockPos();
                DrawnPose drawn = crane.lastDrawnPose();
                ServerCrane server = published.get(dock);
                if (drawn == null || server == null)
                    continue;
                String wrong = null;
                if (server.stable()) {
                    if (!drawn.machineBlock().equals(server.machine())
                            || Math.abs(CranePose.yawDelta(drawn.yaw(), server.yaw())) > 1.0e-6)
                        wrong = "drew the crane on " + drawn.machineBlock().toShortString() + " with yaw "
                                + fmt(drawn.yaw()) + ", the server's resting crane stands on "
                                + server.machine().toShortString() + " with yaw " + fmt(server.yaw());
                    else
                        resting.merge(dock, 1L, Long::sum);
                } else {
                    double allowed = 2.0 * server.vx() + 1.5;
                    double distance = Math.sqrt(drawn.machineBlock().distSqr(server.machine()));
                    if (distance > allowed)
                        wrong = "drew the moving crane on " + drawn.machineBlock().toShortString() + ", "
                                + fmt(distance) + " blocks from the server's " + server.machine().toShortString()
                                + " (at most " + fmt(allowed) + ")";
                    else
                        moving++;
                }
                if (wrong == null) {
                    mismatchSince.remove(dock);
                    continue;
                }
                long since = mismatchSince.computeIfAbsent(dock, key -> clientTime);
                if (clientTime - since >= MISMATCH_TICKS)
                    fail("frame " + frames + ": " + name(dock.subtract(origin)) + " " + wrong + " for "
                            + (clientTime - since) + " client ticks (client " + crane.craneState().pose() + ")");
                else if (since == clientTime)
                    mismatches++;
            }
        }

        private void fail(String message) {
            if (failure == null)
                failure = message;
            if (logged++ < MAX_LOGGED)
                LOGGER.error(PREFIX + TAG + "frame check: {}", message);
        }
    }
}
