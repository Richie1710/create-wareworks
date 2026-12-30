package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.BASE_Y;
import static dev.wareworks.gametest.WareworksGameTests.FLOOR_Y;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.kinetics.base.HorizontalKineticBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlock;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.controller.WarehouseLayout;
import dev.wareworks.content.crane.CraneMembership;
import dev.wareworks.content.crane.StackerCraneBlock;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseHomePointBlock;
import dev.wareworks.content.station.WarehouseOutputBlock;
import dev.wareworks.content.storage.WarehouseInterfaceBlock;
import dev.wareworks.core.crane.CraneMotion;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CranePose;
import dev.wareworks.core.job.CraneSpeeds;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.util.Headings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/**
 * Issue #76 regressions: cranes must neither jump nor turn when a controller is placed and broken behind one of two
 * docks standing side by side (the reporter's video), when a dock joins a running warehouse, or when the controller of a
 * one-crane warehouse is broken. Every watch records each crane's machine block and yaw on every server tick and fails
 * when a machine moves more than one block in a tick, stands off its rails, turns faster than its turn budget allows,
 * turns while it rests, or turns or moves while it stands on its own dock with nowhere else to go (ADR-100). It also
 * fails when a watched dock took the last-resort park fallback or the lost-aisle recovery while it ran. Log lines carry the
 * prefix {@code [issue76]}.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneTurnGameTests {
    private static final int RPM = 128;
    private static final int TIMEOUT = 3600;
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey GOLD = ItemKey.of(Items.GOLD_INGOT);

    private CraneTurnGameTests() {
    }

    /** Ticks a watch runs past the last change, so a home return after the idle delay is seen too. */
    private static int settle() {
        return Math.max(WareworksConfig.geometryRefreshTicks() * 4, WareworksConfig.returnHomeIdleTicks() + 100);
    }

    private static int cadences(int n) {
        return WareworksConfig.geometryRefreshTicks() * n + 2;
    }

    // --- the side-by-side fixture of the video -----------------------------------------------------------------------

    /**
     * Two docks side by side at z = 5 facing north into one east-west rail at z = 4: R (x = 6, with controller behind)
     * and L (x = 5, no controller, so crane 2 of R). Optionally a north aisle at x = 12 ending in dock M (facing south,
     * crane 3) and two chests and two outputs; optionally without L.
     */
    private record Pair(boolean third, boolean goods, boolean left) {
        static final BlockPos R = new BlockPos(6, BASE_Y, 5);
        static final BlockPos L = new BlockPos(5, BASE_Y, 5);
        static final BlockPos M = new BlockPos(12, BASE_Y, 0);
        static final BlockPos R_CONTROLLER = R.south();
        static final BlockPos L_CONTROLLER = L.south();
        static final BlockPos OUT_NORTH = new BlockPos(11, BASE_Y, 1);
        static final BlockPos OUT_WEST = new BlockPos(2, BASE_Y, 5);

        Pair(boolean third, boolean goods) {
            this(third, goods, true);
        }

        List<BlockPos> docks() {
            return third ? List.of(R, L, M) : List.of(R, L);
        }

        void build(GameTestHelper helper) {
            for (int x = 1; x <= 14; x++)
                helper.setBlock(new BlockPos(x, BASE_Y, 4), WarehouseRailBlock.along(Direction.Axis.X));
            dock(helper, R, Direction.NORTH);
            if (left)
                dock(helper, L, Direction.NORTH);
            helper.setBlock(R_CONTROLLER, controllerState(Direction.NORTH));
            if (third) {
                for (int z = 1; z <= 3; z++)
                    helper.setBlock(new BlockPos(12, BASE_Y, z), WarehouseRailBlock.along(Direction.Axis.Z));
                dock(helper, M, Direction.SOUTH);
            }
            if (goods) {
                // Iron beside the cross rail (north side), gold beside it on the dock side.
                chest(helper, new BlockPos(3, BASE_Y, 3), Direction.NORTH, IRON.toStack(64), IRON.toStack(64));
                chest(helper, new BlockPos(9, BASE_Y, 5), Direction.SOUTH, GOLD.toStack(64), GOLD.toStack(64));
                helper.setBlock(OUT_NORTH, outputState(Direction.EAST));
                helper.setBlock(OUT_WEST, outputState(Direction.NORTH));
            }
        }
    }

    /** Waits until R's warehouse is ready with both docks and its storage read. */
    private static void assertPairReady(GameTestHelper helper) {
        assertPairParked(helper);
        WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.R_CONTROLLER);
        helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready");
        helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
    }

    /** Waits until R's warehouse has both docks and L rests on its dock as crane 2. */
    private static void assertPairParked(GameTestHelper helper) {
        helper.assertValueEqual(controllerAt(helper, Pair.R_CONTROLLER).craneCount(), 2, "two cranes");
        StackerCraneBlockEntity member = MultiCraneGameTests.crane(helper, Pair.L);
        helper.assertTrue(member.isMember() && member.parkedOnOwnDock(), "L parked as a member");
    }

    /**
     * Gives both cranes of the pair a trip (iron west, nearer L; gold east, nearer R) and waits until L rests on its
     * dock again, back in its stub's heading (into its dock) after its home return. That is how a member rests after its
     * first job, and the pose a controller placed behind L finds (the reporter's case).
     */
    private static void sendBothCranesOut(GameTestHelper helper, AtomicReference<Map<ItemKey, Long>> census) {
        WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.R_CONTROLLER);
        census.set(ItemCensus.take(helper));
        helper.assertTrue(controller.request(helper.absolutePos(Pair.OUT_WEST), IRON, 16).isAccepted(), "iron west");
        helper.assertTrue(controller.request(helper.absolutePos(Pair.OUT_WEST), GOLD, 16).isAccepted(), "gold west");
    }

    private static void assertLeftRestsIntoItsDock(GameTestHelper helper) {
        helper.assertValueEqual(MultiCraneGameTests.stationCount(helper, Pair.OUT_WEST, IRON), 16L, "iron arrived");
        helper.assertValueEqual(MultiCraneGameTests.stationCount(helper, Pair.OUT_WEST, GOLD), 16L, "gold arrived");
        StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
        CranePose pose = l.craneState().pose();
        helper.assertTrue(l.isMember() && l.parkedOnOwnDock() && pose.equals(l.craneState().target())
                && pose.yaw() == CranePose.yawOf(Headings.of(l.facing().getOpposite())),
                "L rests on its dock facing into it (" + pose + ", " + l.craneState().phase() + ")");
    }

    /** Waits until L is a warehouse by itself behind its own controller and keeps its sense on its dock. */
    private static void assertLeftKeepsItsSense(GameTestHelper helper) {
        StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
        helper.assertTrue(!l.isMember() && l.linkedController().equals(Optional.of(helper.absolutePos(
                Pair.L_CONTROLLER))), "L is linked to its own controller (" + l.membership() + ")");
        helper.assertTrue(l.isRestingSenseKept(), "L keeps its sense (pose " + l.craneState().pose() + ")");
    }

    /** A parked member keeps its yaw and its machine block when its warehouse relinks. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76memberrestsunchangedafterrelink(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, false);
        pair.build(helper);
        AtomicReference<Double> yaw = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairParked(helper))
                .thenExecuteAfter(20, () -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    yaw.set(l.craneState().pose().yaw());
                    helper.assertValueEqual(l.machineBlock(), helper.absolutePos(Pair.L), "L on its dock");
                    MultiCraneGameTests.crane(helper, Pair.R).requestGeometryRefresh();
                })
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertValueEqual(l.craneState().pose().yaw(), yaw.get(), "L's yaw after the relink");
                    helper.assertValueEqual(l.machineBlock(), helper.absolutePos(Pair.L), "L's machine block");
                })
                .thenSucceed();
    }

    /**
     * The video's actions with every crane parked: a controller is placed behind L and broken again, twice; crane 3 (M)
     * parks at the far end of a north aisle whose index shifts when L's stub leaves or rejoins R's network.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76controllertoggledbehindleftdockidle(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(true, false);
        pair.build(helper);
        Watch watch = new Watch(helper, "issue76controllertoggledbehindleftdockidle", pair.docks());
        int cycle = WareworksConfig.geometryRefreshTicks() * 4;
        helper.startSequence()
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(controllerAt(helper, Pair.R_CONTROLLER).craneCount(), 3, "three cranes");
                    for (BlockPos dock : pair.docks())
                        helper.assertTrue(MultiCraneGameTests.crane(helper, dock).parkedOnOwnDock(), "parked");
                })
                .thenExecuteAfter(20, () -> {
                    watch.start();
                    watch.mark("placing a controller behind L");
                    helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH));
                })
                .thenExecuteAfter(cycle, () -> {
                    watch.mark("breaking the controller behind L");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                })
                .thenExecuteAfter(cycle, () -> {
                    watch.mark("placing a controller behind L again");
                    helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH));
                })
                .thenExecuteAfter(cycle, () -> {
                    watch.mark("breaking it again");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                })
                .thenExecuteAfter(settle(), () -> watch.mark("end"))
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /** A dock placed beside a running warehouse joins it without a turn, and the warehouse's crane does not turn. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76dockplacedbesiderunningwarehousejoinswithoutturn(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, false, false);
        pair.build(helper);
        Watch watch = new Watch(helper, "issue76dockplacedbesiderunningwarehousejoinswithoutturn", List.of(Pair.R,
                Pair.L));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.R_CONTROLLER);
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready");
                    helper.assertValueEqual(controller.craneCount(), 1, "one crane");
                    helper.assertTrue(MultiCraneGameTests.crane(helper, Pair.R).parkedOnOwnDock(), "R parked");
                })
                .thenExecute(() -> {
                    watch.start();
                    watch.mark("placing L's dock");
                    dock(helper, Pair.L, Direction.NORTH);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(controllerAt(helper, Pair.R_CONTROLLER).craneCount(), 2,
                        "L joined"))
                .thenExecuteAfter(settle(), () -> {
                    watch.mark("end");
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertTrue(l.isMember(), "L is crane 2");
                    helper.assertValueEqual(l.craneState().pose().yaw(), watch.firstYaw(Pair.L),
                            "L's yaw after the join");
                    helper.assertValueEqual(l.machineBlock(), helper.absolutePos(Pair.L), "L on its dock");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /** A fresh dock facing south still turns half a turn on its first refresh and keeps no sense (R1). */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76freshsouthdockturnsonce(GameTestHelper helper) {
        BlockPos dock = new BlockPos(3, BASE_Y, 1);
        for (int z = 2; z <= 5; z++)
            helper.setBlock(new BlockPos(3, BASE_Y, z), WarehouseRailBlock.along(Direction.Axis.Z));
        dock(helper, dock, Direction.SOUTH);
        helper.setBlock(dock.north(), controllerState(Direction.SOUTH));
        helper.startSequence()
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity crane = MultiCraneGameTests.crane(helper, dock);
                    helper.assertValueEqual(crane.craneState().pose().yaw(), 2.0, "the south dock's crane faces south");
                    helper.assertFalse(crane.isRestingSenseKept(), "and keeps no sense");
                })
                .thenSucceed();
    }

    /** A wrench turn of a dock that keeps its sense re-aligns the crane (a quarter turn) and clears the flag. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76wrenchturnrealignskeptsense(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, true);
        pair.build(helper);
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairReady(helper))
                .thenExecute(() -> sendBothCranesOut(helper, census))
                .thenWaitUntil(() -> assertLeftRestsIntoItsDock(helper))
                .thenExecute(() -> helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH)))
                .thenWaitUntil(() -> assertLeftKeepsItsSense(helper))
                .thenExecute(() -> {
                    ClickingPlayer player = ClickingPlayer.at(helper, new BlockPos(4, BASE_Y, 6));
                    player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
                    BlockPos absolute = helper.absolutePos(Pair.L);
                    BlockHitResult top = new BlockHitResult(Vec3.atCenterOf(absolute).add(0, 0.5, 0), Direction.UP,
                            absolute, false);
                    player.gameMode.useItemOn(player, helper.getLevel(), player.getItemInHand(InteractionHand.MAIN_HAND),
                            InteractionHand.MAIN_HAND, top);
                    helper.assertTrue(MultiCraneGameTests.crane(helper, Pair.L).facing() != Direction.NORTH,
                            "the wrench turned L's dock");
                })
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertValueEqual(l.craneState().pose().yaw(), CranePose.yawOf(Headings.of(l.facing())),
                            "L faces its turned dock");
                    helper.assertFalse(l.isRestingSenseKept(), "and keeps no sense");
                })
                .thenSucceed();
    }

    /** The kept sense is saved, read back by a fresh block entity, and kept on the next refresh (R1). */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76keptsensesurvivesreload(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, true);
        pair.build(helper);
        AtomicReference<Double> yaw = new AtomicReference<>();
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairReady(helper))
                .thenExecute(() -> sendBothCranesOut(helper, census))
                .thenWaitUntil(() -> assertLeftRestsIntoItsDock(helper))
                .thenExecute(() -> helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH)))
                .thenWaitUntil(() -> assertLeftKeepsItsSense(helper))
                .thenExecute(() -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    CompoundTag tag = l.saveWithFullMetadata(helper.getLevel().registryAccess());
                    helper.assertTrue(tag.getBoolean(StackerCraneBlockEntity.RESTING_SENSE_KEPT_TAG),
                            "the save carries the kept sense");
                    helper.assertFalse(tag.contains("ReturningHome"), "and no return home");
                    StackerCraneBlockEntity fresh = (StackerCraneBlockEntity) l.getType().create(l.getBlockPos(),
                            l.getBlockState());
                    helper.assertTrue(fresh != null && !fresh.isRestingSenseKept(), "a fresh dock keeps nothing");
                    fresh.loadWithComponents(tag, helper.getLevel().registryAccess());
                    helper.assertTrue(fresh.isRestingSenseKept(), "a loaded dock keeps its sense");
                    yaw.set(l.craneState().pose().yaw());
                    l.requestGeometryRefresh();
                })
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertValueEqual(l.craneState().pose().yaw(), yaw.get(), "L's yaw after the refresh");
                    helper.assertTrue(l.isRestingSenseKept(), "still kept");
                })
                .thenSucceed();
    }

    /**
     * The first job after a kept sense turns the machine half a turn, animated within the turn budget; the order is
     * delivered and the crane parks back on its dock without a snap (Review Focus 4).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76keptsensecranefirstjobturnsanimated(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        double penalty = WareworksConfig.turnPenaltyBlocks();
        if (penalty <= 0.0) {
            helper.fail("crane.turnPenaltyBlocks is " + penalty + ": turns are instant and this test would prove nothing");
            return;
        }
        Pair pair = new Pair(false, true);
        pair.build(helper);
        AtomicBoolean watching = new AtomicBoolean();
        AtomicBoolean partialStep = new AtomicBoolean();
        AtomicReference<Double> lastYaw = new AtomicReference<>();
        AtomicReference<String> fault = new AtomicReference<>();
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        helper.onEachTick(() -> {
            if (!watching.get())
                return;
            StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
            double yaw = l.craneState().pose().yaw();
            Double before = lastYaw.getAndSet(yaw);
            if (before != null && fault.get() == null) {
                double step = Math.abs(CranePose.yawDelta(before, yaw));
                double allowed = CraneMotion.turnSpeed(l.currentSpeeds(), penalty) + 1.0e-6;
                if (step > allowed)
                    fault.set("tick " + helper.getTick() + ": L turned " + step + " quarter turns in one tick (allowed "
                            + allowed + ")");
                if (step > 1.0e-9 && step < 2.0 - 1.0e-9)
                    partialStep.set(true);
            }
            if (l.craneState().phase() != CranePhase.IDLE && l.isRestingSenseKept() && fault.get() == null)
                fault.set("tick " + helper.getTick() + ": L keeps its sense in phase " + l.craneState().phase());
            if (census.get() != null)
                ItemCensus.assertEquals(helper, census.get(), "while L works");
        });
        AtomicReference<Double> parkedYaw = new AtomicReference<>();
        AtomicReference<Map<ItemKey, Long>> first = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairReady(helper))
                .thenExecute(() -> sendBothCranesOut(helper, first))
                .thenWaitUntil(() -> assertLeftRestsIntoItsDock(helper))
                .thenExecute(() -> helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH)))
                .thenWaitUntil(() -> {
                    assertLeftKeepsItsSense(helper);
                    WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.L_CONTROLLER);
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "L's warehouse is ready");
                    helper.assertValueEqual(controller.craneCount(), 1, "L is a warehouse by itself");
                    helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
                })
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watching.set(true);
                    RequestResult result = controllerAt(helper, Pair.L_CONTROLLER)
                            .request(helper.absolutePos(Pair.OUT_WEST), IRON, 16);
                    helper.assertTrue(result.isAccepted(), "L's warehouse takes the order: " + result);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.stationCount(helper, Pair.OUT_WEST,
                        IRON), 32L, "the iron arrived"))
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertTrue(l.parkedOnOwnDock() && l.craneState().pose().equals(l.craneState().target()),
                            "L parked on its dock again (" + l.craneState().pose() + ")");
                    helper.assertValueEqual(l.machineBlock(), helper.absolutePos(Pair.L), "L's machine block");
                    parkedYaw.set(l.craneState().pose().yaw());
                })
                .thenExecuteAfter(WareworksConfig.returnHomeIdleTicks() + 100, () -> {
                    if (fault.get() != null)
                        helper.fail(fault.get());
                    helper.assertTrue(partialStep.get(), "the half turn was animated, not a snap");
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertValueEqual(l.craneState().pose().yaw(), parkedYaw.get(), "L rests without a turn");
                    helper.assertValueEqual(l.machineBlock(), helper.absolutePos(Pair.L), "and on its dock");
                    ItemCensus.assertEquals(helper, census.get(), "after the order");
                })
                .thenSucceed();
    }

    /**
     * The video with the cranes at work: three cranes on one network carry iron and gold while a controller is placed
     * behind L and broken twice, L's dock is broken and placed again, and the motor under L is broken and placed again.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76controllertoggledwhilecraneswork(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(true, true);
        pair.build(helper);
        Watch watch = new Watch(helper, "issue76controllertoggledwhilecraneswork", pair.docks());
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        Runnable orders = () -> {
            WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.R_CONTROLLER);
            watch.mark("orders: iron " + controller.request(helper.absolutePos(Pair.OUT_NORTH), IRON, 16)
                    + ", gold " + controller.request(helper.absolutePos(Pair.OUT_WEST), GOLD, 16));
        };
        helper.startSequence()
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.R_CONTROLLER);
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready");
                    helper.assertValueEqual(controller.craneCount(), 3, "three cranes");
                    helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
                })
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    orders.run();
                })
                .thenWaitUntil(() -> helper.assertTrue(pair.docks().stream()
                        .anyMatch(dock -> MultiCraneGameTests.crane(helper, dock).craneState().phase()
                                != CranePhase.IDLE), "a crane works"))
                .thenExecuteAfter(5, () -> {
                    watch.mark("placing a controller behind L (cranes at work)");
                    helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH));
                })
                .thenExecuteAfter(60, () -> {
                    watch.mark("breaking the controller behind L");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                    orders.run();
                })
                .thenExecuteAfter(120, () -> {
                    watch.mark("placing a controller behind L again");
                    helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH));
                    orders.run();
                })
                .thenExecuteAfter(60, () -> {
                    watch.mark("breaking it again");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                })
                .thenExecuteAfter(160, () -> {
                    orders.run();
                    watch.mark("breaking L's dock");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L), false);
                })
                .thenExecuteAfter(40, () -> {
                    ItemCensus.assertEquals(helper, census.get(), "after L's dock broke (its load dropped)");
                    watch.mark("placing L's dock again (facing north)");
                    helper.setBlock(Pair.L, dockState(Direction.NORTH));
                })
                .thenExecuteAfter(160, () -> {
                    watch.mark("breaking the motor under L");
                    helper.getLevel().destroyBlock(helper.absolutePos(new BlockPos(Pair.L.getX(), FLOOR_Y,
                            Pair.L.getZ())), false);
                    orders.run();
                })
                .thenExecuteAfter(40, () -> {
                    watch.mark("placing the motor under L again");
                    BlockPos motor = new BlockPos(Pair.L.getX(), FLOOR_Y, Pair.L.getZ());
                    placeMotor(helper, motor);
                    MultiCraneGameTests.motor(helper, motor).generatedSpeed.setValue(RPM);
                })
                .thenExecuteAfter(Math.max(400, settle()), () -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "at the end");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    // --- one crane, a bent network ----------------------------------------------------------------------------------

    /**
     * A dock at x = 1 facing east with its controller, rails x = 2..12 at z = 3 and a branch north at x = 9 (z = 0..2),
     * iron in a chest beside the branch and an output on the main line.
     */
    private static final BlockPos T_DOCK = new BlockPos(1, BASE_Y, 3);
    private static final BlockPos T_CONTROLLER = new BlockPos(0, BASE_Y, 3);
    private static final BlockPos T_MEMBER = new BlockPos(13, BASE_Y, 3);
    private static final BlockPos T_MEMBER_CONTROLLER = new BlockPos(14, BASE_Y, 3);
    private static final BlockPos T_OUTPUT = new BlockPos(3, BASE_Y, 4);
    private static final BlockPos T_MEMBER_OUTPUT = new BlockPos(12, BASE_Y, 4);
    private static final BlockPos T_HOME = new BlockPos(8, BASE_Y, 0);

    private static void buildT(GameTestHelper helper, boolean member) {
        dock(helper, T_DOCK, Direction.EAST);
        helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
        for (int x = 2; x <= 12; x++)
            helper.setBlock(new BlockPos(x, BASE_Y, 3), WarehouseRailBlock.along(Direction.Axis.X));
        for (int z = 0; z <= 2; z++)
            helper.setBlock(new BlockPos(9, BASE_Y, z), WarehouseRailBlock.along(Direction.Axis.Z));
        chest(helper, new BlockPos(10, BASE_Y, 1), Direction.EAST, IRON.toStack(64));
        helper.setBlock(T_OUTPUT, outputState(Direction.NORTH));
        if (member) {
            dock(helper, T_MEMBER, Direction.WEST);
            helper.setBlock(T_MEMBER_OUTPUT, outputState(Direction.NORTH));
        }
    }

    private static final BlockPos T_MOTOR = new BlockPos(T_DOCK.getX(), FLOOR_Y, T_DOCK.getZ());

    private static void assertTReady(GameTestHelper helper) {
        WarehouseControllerBlockEntity controller = controllerAt(helper, T_CONTROLLER);
        helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready");
        helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
    }

    private static StackerCraneBlockEntity tCrane(GameTestHelper helper) {
        return MultiCraneGameTests.crane(helper, T_DOCK);
    }

    private static void orderIronT(GameTestHelper helper, Watch watch) {
        RequestResult result = controllerAt(helper, T_CONTROLLER).request(helper.absolutePos(T_OUTPUT), IRON, 16);
        helper.assertTrue(result.isAccepted(), "the order is taken: " + result);
        if (watch != null)
            watch.mark("order iron: " + result);
    }

    private static void assertTCraneOnBranch(GameTestHelper helper) {
        CranePose pose = tCrane(helper).craneState().pose();
        helper.assertTrue(pose.branch() != 0 && pose.x() >= 1.0, "the crane is out on the branch (" + pose + ")");
    }

    private static void setMotor(GameTestHelper helper, BlockPos motor, int rpm) {
        MultiCraneGameTests.motor(helper, motor).generatedSpeed.setValue(rpm);
    }

    /** Breaks the T's controller and requires the crane to drive home on the kept network (issue #76, fix B). */
    private static void breakTControllerWhileOut(GameTestHelper helper, Watch watch) {
        if (watch != null)
            watch.mark("breaking the controller while the crane is out on the branch");
        helper.getLevel().destroyBlock(helper.absolutePos(T_CONTROLLER), false);
        StackerCraneBlockEntity crane = tCrane(helper);
        helper.assertTrue(crane.isReturningHome(), "the crane drives home on the kept network ("
                + crane.craneState().pose() + ")");
        helper.assertTrue(crane.networkGeometry().branchCount() > 1, "and keeps the bent network");
    }

    /** The crane parked on its own dock and, within one cadence, dropped the kept network. */
    private static void assertTCraneParkedAndDropped(GameTestHelper helper) {
        StackerCraneBlockEntity crane = tCrane(helper);
        helper.assertTrue(crane.parkedOnOwnDock(), "the crane is parked on its dock (" + crane.craneState().pose()
                + ")");
        helper.assertFalse(crane.isReturningHome(), "the return ended");
        helper.assertValueEqual(crane.networkGeometry().branchCount(), 1, "the kept network is dropped");
        helper.assertValueEqual(crane.machineBlock(), helper.absolutePos(T_DOCK), "on its own dock block");
    }

    /**
     * The controller of a one-crane warehouse broken while its crane works on the branch: the crane keeps the network,
     * finishes its carry and drives home (the flag survives a save), parks, drops the network; the controller is then
     * placed again.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76lonecranecontrollerbrokenonbranch(GameTestHelper helper) {
        buildT(helper, false);
        Watch watch = new Watch(helper, "issue76lonecranecontrollerbrokenonbranch", List.of(T_DOCK));
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicInteger recoveriesBefore = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    recoveriesBefore.set(tCrane(helper).lostAisleRecoveryCount());
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    orderIronT(helper, watch);
                })
                .thenWaitUntil(() -> assertTCraneOnBranch(helper))
                .thenExecute(() -> breakTControllerWhileOut(helper, watch))
                .thenExecuteAfter(1, () -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    CompoundTag tag = crane.saveWithFullMetadata(helper.getLevel().registryAccess());
                    helper.assertTrue(tag.getBoolean(StackerCraneBlockEntity.RETURNING_HOME_TAG),
                            "the save carries the return home");
                    StackerCraneBlockEntity fresh = (StackerCraneBlockEntity) crane.getType().create(
                            crane.getBlockPos(), crane.getBlockState());
                    helper.assertTrue(fresh != null && !fresh.isReturningHome(), "a fresh dock returns nowhere");
                    fresh.loadWithComponents(tag, helper.getLevel().registryAccess());
                    helper.assertTrue(fresh.isReturningHome(), "a loaded dock drives home");
                    helper.assertTrue(fresh.networkGeometry().branchCount() > 1, "on the kept network");
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).parkedOnOwnDock(), "parked"))
                .thenExecuteAfter(cadences(1), () -> assertTCraneParkedAndDropped(helper))
                .thenExecuteAfter(200, () -> {
                    watch.mark("placing the controller again");
                    helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
                })
                .thenExecuteAfter(settle(), () -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "after the order");
                    helper.assertValueEqual(tCrane(helper).lostAisleRecoveryCount(), recoveriesBefore.get(),
                            "no lost-aisle recovery");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /** Idle: the crane rests at a home point on the branch when its controller is broken; it drives home. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76lonecranecontrollerbrokenathomepoint(GameTestHelper helper) {
        buildT(helper, false);
        helper.setBlock(T_HOME, WareworksBlocks.WAREHOUSE_HOME_POINT.getDefaultState()
                .setValue(WarehouseHomePointBlock.FACING, Direction.EAST));
        Watch watch = new Watch(helper, "issue76lonecranecontrollerbrokenathomepoint", List.of(T_DOCK));
        helper.startSequence()
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    CranePose pose = crane.craneState().pose();
                    helper.assertTrue(pose.branch() != 0 && crane.craneState().phase() == CranePhase.IDLE
                            && crane.craneState().pose().equals(crane.craneState().target()),
                            "the crane rests at the home point on the branch (" + pose + ", "
                                    + crane.craneState().phase() + ")");
                })
                .thenExecuteAfter(20, () -> {
                    watch.start();
                    breakTControllerWhileOut(helper, watch);
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).parkedOnOwnDock(), "parked"))
                .thenExecuteAfter(cadences(1), () -> assertTCraneParkedAndDropped(helper))
                .thenExecuteAfter(200, () -> {
                    watch.mark("placing the controller again");
                    helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
                })
                .thenExecuteAfter(settle(), () -> watch.mark("end"))
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /**
     * R9: the controller is placed again while the crane still drives home (motor stopped): the same network is
     * adopted, the return ends in that relink, and nothing moves or turns.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76controllerreplacedwhilereturning(GameTestHelper helper) {
        replacedWhileReturning(helper, "issue76controllerreplacedwhilereturning", false);
    }

    /**
     * R9 with another numbering: a branch is added at x = 5 while the crane drives home, so the fresh controller names
     * the crane's branch differently; the crane is relabelled onto the same world block.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76controllerreplacedrenumberedwhilereturning(GameTestHelper helper) {
        replacedWhileReturning(helper, "issue76controllerreplacedrenumberedwhilereturning", true);
    }

    private static void replacedWhileReturning(GameTestHelper helper, String test, boolean renumber) {
        buildT(helper, false);
        Watch watch = new Watch(helper, test, List.of(T_DOCK));
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicReference<BlockPos> machine = new AtomicReference<>();
        AtomicReference<Double> yaw = new AtomicReference<>();
        AtomicInteger branch = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    orderIronT(helper, watch);
                })
                .thenWaitUntil(() -> assertTCraneOnBranch(helper))
                .thenExecute(() -> {
                    watch.mark("stopping the motor");
                    setMotor(helper, T_MOTOR, 0);
                    breakTControllerWhileOut(helper, watch);
                })
                .thenExecuteAfter(5, () -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertTrue(crane.isReturningHome(), "still driving home");
                    if (renumber) {
                        watch.mark("adding a branch at x = 5");
                        for (int z = 0; z <= 2; z++)
                            helper.setBlock(new BlockPos(5, BASE_Y, z), WarehouseRailBlock.along(Direction.Axis.Z));
                    }
                })
                .thenExecuteAfter(cadences(1), () -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertTrue(crane.isReturningHome(), "the return is set at the re-placement");
                    machine.set(crane.machineBlock());
                    yaw.set(crane.craneState().pose().yaw());
                    branch.set(crane.craneState().pose().branch());
                    watch.mark("placing the controller again while the crane drives home");
                    helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).linkedController().isPresent(), "relinked"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertFalse(crane.isReturningHome(), "the return ended in the relink");
                    helper.assertFalse(crane.saveWithFullMetadata(helper.getLevel().registryAccess())
                            .contains(StackerCraneBlockEntity.RETURNING_HOME_TAG), "and is not saved");
                    helper.assertValueEqual(crane.machineBlock(), machine.get(), "the machine block");
                    helper.assertValueEqual(crane.craneState().pose().yaw(), yaw.get(), "the yaw");
                    WarehouseLayout adopted = controllerAt(helper, T_CONTROLLER).warehouse().orElseThrow();
                    int height = adopted.network().height();
                    helper.assertTrue(crane.networkGeometry().withHeight(height).equals(adopted.network()),
                            "the controller's network is adopted");
                    if (renumber)
                        helper.assertTrue(crane.craneState().pose().branch() != branch.get(),
                                "the crane's branch is named anew (" + branch.get() + " -> "
                                        + crane.craneState().pose().branch() + ")");
                    watch.mark("starting the motor");
                    setMotor(helper, T_MOTOR, RPM);
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertValueEqual(MultiCraneGameTests.stationCount(helper, T_OUTPUT, IRON), 16L,
                            "the iron arrived");
                    helper.assertTrue(crane.parkedOnOwnDock(), "the crane is home (" + crane.craneState().pose()
                            + ")");
                })
                .thenExecute(() -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "after the order");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /**
     * R3: a returning crane taken in by a neighbouring warehouse becomes its member and the return ends there. L has its
     * own controller and carries gold east of its dock; L's motor stops, L's controller is broken, and R's relink takes
     * L in.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76returningcranetakeninbyneighbourclearsflag(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, true);
        pair.build(helper);
        BlockPos leftMotor = new BlockPos(Pair.L.getX(), FLOOR_Y, Pair.L.getZ());
        Watch watch = new Watch(helper, "issue76returningcranetakeninbyneighbourclearsflag", pair.docks());
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicReference<BlockPos> machine = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairReady(helper))
                .thenExecute(() -> helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH)))
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = controllerAt(helper, Pair.L_CONTROLLER);
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "L's warehouse is ready");
                    helper.assertValueEqual(controller.craneCount(), 1, "L is a warehouse by itself");
                    helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
                    helper.assertTrue(MultiCraneGameTests.crane(helper, Pair.L).parkedOnOwnDock(), "L parked");
                })
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    RequestResult result = controllerAt(helper, Pair.L_CONTROLLER)
                            .request(helper.absolutePos(Pair.OUT_WEST), GOLD, 16);
                    helper.assertTrue(result.isAccepted(), "L's warehouse takes the order: " + result);
                    watch.mark("gold through L's controller: " + result);
                })
                .thenWaitUntil(() -> {
                    BlockPos block = MultiCraneGameTests.crane(helper, Pair.L).machineBlock();
                    helper.assertTrue(block.getZ() == helper.absolutePos(Pair.L).getZ() - 1
                            && block.getX() >= helper.absolutePos(Pair.L).getX() + 2,
                            "L is out east on the shared rail (" + block.toShortString() + ")");
                })
                .thenExecute(() -> {
                    watch.mark("stopping L's motor and breaking L's controller");
                    setMotor(helper, leftMotor, 0);
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertTrue(l.isReturningHome(), "L drives home on the kept network");
                    machine.set(l.machineBlock());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(controllerAt(helper, Pair.R_CONTROLLER).craneCount(), 2,
                        "R takes L in"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertTrue(l.isMember(), "L is crane 2 of R");
                    helper.assertFalse(l.isReturningHome(), "the return ended");
                    helper.assertFalse(l.saveWithFullMetadata(helper.getLevel().registryAccess())
                            .contains(StackerCraneBlockEntity.RETURNING_HOME_TAG), "and is not saved");
                    helper.assertValueEqual(l.machineBlock(), machine.get(), "L's machine block");
                    watch.mark("starting L's motor");
                    setMotor(helper, leftMotor, RPM);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.stationCount(helper, Pair.OUT_WEST,
                        GOLD), 16L, "the gold arrived"))
                .thenExecuteAfter(settle(), () -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "after the order");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /**
     * Review Focus 1: a rail on the way home is broken while the crane drives home: the next cadence takes the
     * logged last-resort park once, the return ends, and no item is lost.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76returningcranerailbrokentakesfallback(GameTestHelper helper) {
        buildT(helper, false);
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicInteger fallbacks = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    orderIronT(helper, null);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(tCrane(helper).machineBlock(),
                        helper.absolutePos(new BlockPos(9, BASE_Y, 1)), "the crane is at the chest"))
                .thenExecute(() -> {
                    setMotor(helper, T_MOTOR, 0);
                    fallbacks.set(tCrane(helper).lastResortFallbackCount());
                    breakTControllerWhileOut(helper, null);
                    helper.getLevel().destroyBlock(helper.absolutePos(new BlockPos(9, BASE_Y, 2)), false);
                })
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertValueEqual(crane.lastResortFallbackCount(), fallbacks.get() + 1,
                            "exactly one last-resort park");
                    helper.assertFalse(crane.isReturningHome(), "the return ended");
                    helper.assertValueEqual(crane.networkGeometry().branchCount(), 1, "the kept network is dropped");
                    ItemCensus.assertEquals(helper, census.get(), "after the fallback");
                })
                .thenSucceed();
    }

    /**
     * Only the pose decides the last resort at an adoption: a crane carrying iron on the branch towards an output at
     * x = 12 drives home on the kept network (motor stopped), the rail in front of that output is broken and the
     * controller placed again. The crane's own block is still a rail of the new network, so it is relabelled where it
     * stands (machine block and yaw unchanged, no last-resort park); its lost target is left to the location check.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76returningcranelosttargetrelabelledinplace(GameTestHelper helper) {
        buildT(helper, false);
        BlockPos farOutput = T_MEMBER_OUTPUT;
        helper.setBlock(farOutput, outputState(Direction.NORTH));
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicInteger fallbacks = new AtomicInteger();
        AtomicReference<BlockPos> machine = new AtomicReference<>();
        AtomicReference<Double> yaw = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    RequestResult result = controllerAt(helper, T_CONTROLLER).request(helper.absolutePos(farOutput),
                            IRON, 16);
                    helper.assertTrue(result.isAccepted(), "the order is taken: " + result);
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    assertTCraneOnBranch(helper);
                    helper.assertFalse(crane.heldItems().isEmpty(), "the crane carries");
                })
                .thenExecute(() -> {
                    setMotor(helper, T_MOTOR, 0);
                    fallbacks.set(tCrane(helper).lastResortFallbackCount());
                    breakTControllerWhileOut(helper, null);
                    // The output's rail: the job's target and the crane's target leave the network, its pose does not.
                    helper.getLevel().destroyBlock(helper.absolutePos(new BlockPos(12, BASE_Y, 3)), false);
                })
                .thenExecuteAfter(cadences(1), () -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertTrue(crane.isReturningHome(), "still driving home (the way home is intact)");
                    machine.set(crane.machineBlock());
                    yaw.set(crane.craneState().pose().yaw());
                    helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).linkedController().isPresent(), "relinked"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    helper.assertValueEqual(crane.lastResortFallbackCount(), fallbacks.get(), "no last-resort park");
                    helper.assertFalse(crane.isReturningHome(), "the return ended in the relink");
                    helper.assertValueEqual(crane.machineBlock(), machine.get(), "the machine block");
                    helper.assertValueEqual(crane.craneState().pose().yaw(), yaw.get(), "the yaw");
                    helper.assertFalse(crane.heldItems().isEmpty(), "the crane still holds the iron");
                    ItemCensus.assertEquals(helper, census.get(), "after the relink");
                })
                .thenSucceed();
    }

    /** Review Focus 2: the dock is broken while its crane carries home on a kept network: every item drops. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76returningdockbrokendropsitems(GameTestHelper helper) {
        buildT(helper, false);
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicInteger fallbacks = new AtomicInteger();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    orderIronT(helper, null);
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity crane = tCrane(helper);
                    assertTCraneOnBranch(helper);
                    helper.assertFalse(crane.heldItems().isEmpty(), "the crane carries");
                })
                .thenExecute(() -> {
                    setMotor(helper, T_MOTOR, 0);
                    fallbacks.set(tCrane(helper).lastResortFallbackCount());
                    breakTControllerWhileOut(helper, null);
                })
                .thenExecuteAfter(5, () -> {
                    helper.assertValueEqual(tCrane(helper).lastResortFallbackCount(), fallbacks.get(),
                            "no last-resort park");
                    // Without drops: the head's items drop in the dock's destroy() all the same (no dock item counted).
                    helper.getLevel().destroyBlock(helper.absolutePos(T_DOCK), false);
                })
                .thenExecuteAfter(5, () -> ItemCensus.assertEquals(helper, census.get(), "after the dock broke"))
                .thenSucceed();
    }

    /**
     * The adoption's align rule: a controller behind L relinks three times with an equal network (no align, the kept
     * sense stays), then it is broken (a frame change with the flag); L's yaw and block never change.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT * 2)
    public static void issue76keptsensesurvivesrelinks(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        Pair pair = new Pair(false, true);
        pair.build(helper);
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicReference<Double> yaw = new AtomicReference<>();
        AtomicReference<BlockPos> machine = new AtomicReference<>();
        AtomicReference<String> fault = new AtomicReference<>();
        helper.onEachTick(() -> {
            if (yaw.get() == null || fault.get() != null)
                return;
            StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
            if (l.craneState().pose().yaw() != yaw.get() || !l.machineBlock().equals(machine.get()))
                fault.set("tick " + helper.getTick() + ": L moved or turned: " + l.craneState().pose() + " block "
                        + l.machineBlock().toShortString());
        });
        int cadence = cadences(1);
        Runnable relink = () -> controllerAt(helper, Pair.L_CONTROLLER).relinkNow();
        helper.startSequence()
                .thenWaitUntil(() -> assertPairReady(helper))
                .thenExecute(() -> sendBothCranesOut(helper, census))
                .thenWaitUntil(() -> assertLeftRestsIntoItsDock(helper))
                .thenExecute(() -> {
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    yaw.set(l.craneState().pose().yaw());
                    machine.set(l.machineBlock());
                    helper.setBlock(Pair.L_CONTROLLER, controllerState(Direction.NORTH));
                })
                .thenWaitUntil(() -> assertLeftKeepsItsSense(helper))
                .thenExecuteAfter(cadence, relink)
                .thenExecuteAfter(cadence, relink)
                .thenExecuteAfter(cadence, relink)
                .thenExecuteAfter(cadence, () -> {
                    helper.assertTrue(MultiCraneGameTests.crane(helper, Pair.L).isRestingSenseKept(),
                            "L still keeps its sense after three relinks");
                    helper.getLevel().destroyBlock(helper.absolutePos(Pair.L_CONTROLLER), false);
                })
                .thenExecuteAfter(cadences(2), () -> {
                    if (fault.get() != null)
                        helper.fail(fault.get());
                    StackerCraneBlockEntity l = MultiCraneGameTests.crane(helper, Pair.L);
                    helper.assertValueEqual(l.craneState().pose().yaw(), yaw.get(), "L's yaw");
                    helper.assertValueEqual(l.machineBlock(), machine.get(), "L's machine block");
                    helper.assertValueEqual(l.lastResortFallbackCount(), 0, "no last-resort park");
                })
                .thenSucceed();
    }

    /** Review Focus 3: break, place and break the controller again while the crane is still out: it still drives home. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76controllertoggledtwicewhilereturning(GameTestHelper helper) {
        buildT(helper, false);
        Watch watch = new Watch(helper, "issue76controllertoggledtwicewhilereturning", List.of(T_DOCK));
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> assertTReady(helper))
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    orderIronT(helper, watch);
                })
                .thenWaitUntil(() -> assertTCraneOnBranch(helper))
                .thenExecute(() -> {
                    watch.mark("stopping the motor");
                    setMotor(helper, T_MOTOR, 0);
                    breakTControllerWhileOut(helper, watch);
                })
                .thenExecuteAfter(20, () -> {
                    watch.mark("placing the controller again");
                    helper.setBlock(T_CONTROLLER, controllerState(Direction.EAST));
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).linkedController().isPresent(), "relinked"))
                .thenExecute(() -> helper.assertFalse(tCrane(helper).isReturningHome(), "the return ended"))
                .thenExecuteAfter(20, () -> breakTControllerWhileOut(helper, watch))
                .thenExecuteAfter(20, () -> {
                    watch.mark("starting the motor");
                    setMotor(helper, T_MOTOR, RPM);
                })
                .thenWaitUntil(() -> helper.assertTrue(tCrane(helper).parkedOnOwnDock(), "parked"))
                .thenExecuteAfter(cadences(1), () -> assertTCraneParkedAndDropped(helper))
                .thenExecuteAfter(settle(), () -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "at the end");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /**
     * Candidate 7 (issue #76, D5): crane 2 carries on the T's branch (x = 9, z <= 2), a block that is not on its own
     * dock's line; the first warehouse's controller is broken (crane 2 holds out there, its motor is then stopped), and
     * a controller is placed behind crane 2's dock. Its scan reaches the branch from crane 2's own dock, so the crane is
     * relabelled into the new frame on the very block it stands on, instead of being put back on its dock.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT)
    public static void issue76memberofgonewarehousegetscontrolleronbranch(GameTestHelper helper) {
        if (!MultiCraneGameTests.severalCranes()) {
            helper.succeed();
            return;
        }
        buildT(helper, true);
        BlockPos memberMotor = new BlockPos(T_MEMBER.getX(), FLOOR_Y, T_MEMBER.getZ());
        Watch watch = new Watch(helper, "issue76memberofgonewarehousegetscontrolleronbranch",
                List.of(T_DOCK, T_MEMBER));
        AtomicReference<Map<ItemKey, Long>> census = new AtomicReference<>();
        AtomicReference<BlockPos> machine = new AtomicReference<>();
        AtomicReference<Double> yaw = new AtomicReference<>();
        int branchZ = helper.absolutePos(new BlockPos(9, BASE_Y, 2)).getZ();
        helper.startSequence()
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = controllerAt(helper, T_CONTROLLER);
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready");
                    helper.assertValueEqual(controller.craneCount(), 2, "two cranes");
                    helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage read");
                })
                .thenExecute(() -> {
                    census.set(ItemCensus.take(helper));
                    watch.start();
                    watch.mark("order iron to the member's output: " + controllerAt(helper, T_CONTROLLER)
                            .request(helper.absolutePos(T_MEMBER_OUTPUT), IRON, 16));
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity member = MultiCraneGameTests.crane(helper, T_MEMBER);
                    helper.assertTrue(member.isMember() && member.craneState().job().isPresent(),
                            "crane 2 has the job");
                    BlockPos block = member.machineBlock();
                    helper.assertTrue(block.getX() == helper.absolutePos(new BlockPos(9, BASE_Y, 0)).getX()
                            && block.getZ() <= branchZ, "crane 2 is out on the branch (" + block.toShortString()
                                    + ")");
                })
                .thenExecute(() -> {
                    watch.mark("breaking the first warehouse's controller");
                    helper.getLevel().destroyBlock(helper.absolutePos(T_CONTROLLER), false);
                })
                .thenExecuteAfter(5, () -> {
                    watch.mark("stopping crane 2's motor");
                    setMotor(helper, memberMotor, 0);
                })
                .thenExecuteAfter(cadences(2), () -> {
                    StackerCraneBlockEntity member = MultiCraneGameTests.crane(helper, T_MEMBER);
                    BlockPos block = member.machineBlock();
                    helper.assertTrue(block.getZ() <= branchZ, "crane 2 still stands on the branch ("
                            + block.toShortString() + ")");
                    machine.set(block);
                    yaw.set(member.craneState().pose().yaw());
                    watch.mark("placing a controller behind crane 2's dock");
                    helper.setBlock(T_MEMBER_CONTROLLER, controllerState(Direction.WEST));
                })
                .thenWaitUntil(() -> helper.assertTrue(MultiCraneGameTests.crane(helper, T_MEMBER).linkedController()
                        .equals(Optional.of(helper.absolutePos(T_MEMBER_CONTROLLER))), "linked to the new controller"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity member = MultiCraneGameTests.crane(helper, T_MEMBER);
                    WarehouseLayout adopted = controllerAt(helper, T_MEMBER_CONTROLLER).warehouse().orElseThrow();
                    helper.assertTrue(contains(adopted, machine.get()), "the new controller's network reaches "
                            + machine.get().toShortString());
                    helper.assertValueEqual(member.machineBlock(), machine.get(), "the machine block");
                    helper.assertValueEqual(member.craneState().pose().yaw(), yaw.get(), "the yaw");
                    helper.assertTrue(member.membership().map(m -> m.number() == 1).orElse(true),
                            "crane 2 is the new warehouse's own crane");
                    helper.assertValueEqual(member.lastResortFallbackCount(), 0, "no last-resort park");
                    watch.mark("starting crane 2's motor");
                    setMotor(helper, memberMotor, RPM);
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity member = MultiCraneGameTests.crane(helper, T_MEMBER);
                    helper.assertTrue(member.craneState().job().isEmpty() && member.heldItems().isEmpty()
                            && member.craneState().phase() == CranePhase.IDLE, "crane 2 is done");
                })
                .thenExecuteAfter(settle(), () -> {
                    watch.mark("end");
                    ItemCensus.assertEquals(helper, census.get(), "after the order");
                })
                .thenExecute(watch::assertClean)
                .thenSucceed();
    }

    /** Whether {@code block} is a rail position of any aisle of {@code layout}. */
    private static boolean contains(WarehouseLayout layout, BlockPos block) {
        for (int branch = 0; branch < layout.branchCount(); branch++) {
            int count = layout.network().branch(branch).positionCount();
            for (int x = 0; x < count; x++) {
                Vec3 offset = layout.railOffset(branch, x);
                if (layout.dock().offset((int) Math.round(offset.x), 0, (int) Math.round(offset.z)).equals(block))
                    return true;
            }
        }
        return false;
    }

    // --- the per-tick watch ------------------------------------------------------------------------------------------

    /** What one crane looked like on the previous tick. */
    private static final class Seen {
        BlockEntity be;
        BlockPos machine;
        double yaw;
        double firstYaw;
        boolean resting;
        boolean onDock;
        int recoveries;
        int fallbacks;
        CranePose pose;
        String state;
    }

    private static final class Watch {
        private final GameTestHelper helper;
        private final String test;
        private final List<BlockPos> docks;
        private final Map<BlockPos, Seen> seen = new HashMap<>();
        private final List<String> faults = new ArrayList<>();
        private final AtomicInteger logged = new AtomicInteger();
        private boolean running;

        Watch(GameTestHelper helper, String test, List<BlockPos> docks) {
            this.helper = helper;
            this.test = test;
            this.docks = docks;
            helper.onEachTick(this::tick);
        }

        void start() {
            running = true;
            tick();
        }

        void mark(String what) {
            log(helper, test, "---- " + what);
        }

        /** The yaw a dock's crane had on the first tick the watch saw it. */
        double firstYaw(BlockPos dock) {
            Seen first = seen.get(dock);
            if (first == null) {
                helper.fail("the watch never saw a crane at " + dock);
                throw new AssertionError("unreachable");
            }
            return first.firstYaw;
        }

        void assertClean() {
            log(helper, test, "faults: " + faults.size());
            if (!faults.isEmpty())
                helper.fail("issue 76 (" + faults.size() + " faults), first: " + String.join(" || ",
                        faults.subList(0, Math.min(4, faults.size()))));
        }

        private void fault(String line) {
            faults.add(line);
            if (logged.incrementAndGet() <= 60)
                log(helper, test, "FAULT " + line);
        }

        private void tick() {
            if (!running)
                return;
            for (BlockPos dock : docks) {
                BlockEntity be = helper.getLevel().getBlockEntity(helper.absolutePos(dock));
                Seen last = seen.get(dock);
                if (!(be instanceof StackerCraneBlockEntity crane) || crane.isRemoved()) {
                    if (last != null && last.be != null)
                        log(helper, test, "t=" + helper.getTick() + " dock " + dock + ": no crane");
                    if (last != null)
                        last.be = null;
                    continue;
                }
                WarehouseLayout frame = crane.warehouse();
                CranePose pose = crane.craneState().pose();
                CranePose target = crane.craneState().target();
                BlockPos machine = crane.machineBlock();
                BlockPos own = helper.absolutePos(dock);
                CraneSpeeds speeds = crane.currentSpeeds();
                // Resting: idle, no job and no motion target elsewhere (an idle crane may still drive home).
                boolean resting = crane.craneState().phase() == CranePhase.IDLE
                        && crane.craneState().job().isEmpty() && pose.equals(target);
                // On its own dock with nowhere else to go: pose and target on the dock's own machine block.
                boolean onDock = machine.equals(own) && blockOf(frame, target).equals(own);
                String state = describe(crane, pose, machine);
                if (last == null || last.be != be) {
                    Seen fresh = new Seen();
                    fresh.be = be;
                    fresh.machine = machine;
                    fresh.yaw = pose.yaw();
                    fresh.firstYaw = last == null ? pose.yaw() : last.firstYaw;
                    fresh.resting = resting;
                    fresh.onDock = onDock;
                    fresh.recoveries = crane.lostAisleRecoveryCount();
                    fresh.fallbacks = crane.lastResortFallbackCount();
                    fresh.pose = pose;
                    fresh.state = state;
                    seen.put(dock, fresh);
                    log(helper, test, "t=" + helper.getTick() + " dock " + dock + (last == null ? " first" : " NEW BE")
                            + ": " + state);
                    continue;
                }
                String where = "t=" + helper.getTick() + " dock " + dock + " crane " + crane.craneNumber();
                if (!state.equals(last.state))
                    log(helper, test, where + ": " + state);
                // Position: never more than one block in a tick.
                if (machine.distManhattan(last.machine) > 1)
                    fault(where + " JUMP from " + last.machine.toShortString() + " " + last.pose + " to "
                            + machine.toShortString() + " " + pose + " | " + state);
                // On its rails: the machine block is an open rail or a dock.
                BlockState under = helper.getLevel().getBlockState(machine);
                if (!WarehouseRailBlock.isOpenRail(under) && !(under.getBlock() instanceof StackerCraneBlock))
                    fault(where + " OFF RAILS at " + machine.toShortString() + " (" + under + ") | " + state);
                // Yaw: no turn while resting, and never faster than the turn budget.
                double dyaw = Math.abs(CranePose.yawDelta(last.yaw, pose.yaw()));
                double penalty = WareworksConfig.turnPenaltyBlocks();
                double allowedYaw = (penalty > 0.0 ? speeds.vx() / penalty : 4.0) + 1.0e-6;
                if (dyaw > allowedYaw || (last.resting && resting && dyaw > 1.0e-9))
                    fault(where + " TURN " + fmt(dyaw) + " quarter turns in one tick (allowed "
                            + (last.resting && resting ? "0 while resting" : fmt(allowedYaw)) + ") yaw "
                            + fmt(last.yaw) + " -> " + fmt(pose.yaw()) + " | " + state);
                // On its own dock with nowhere else to go, nothing changes (R8).
                if (last.onDock && onDock && (dyaw > 1.0e-9 || !machine.equals(last.machine)))
                    fault(where + " DOCK TURN yaw " + fmt(last.yaw) + " -> " + fmt(pose.yaw()) + " on its own dock | "
                            + state);
                // Neither the lost-aisle recovery nor the last-resort fallback may put the machine anywhere.
                if (crane.lostAisleRecoveryCount() != last.recoveries)
                    fault(where + " LOST AISLE recovery | " + state);
                if (crane.lastResortFallbackCount() != last.fallbacks)
                    fault(where + " LAST RESORT fallback | " + state);
                last.recoveries = crane.lostAisleRecoveryCount();
                last.fallbacks = crane.lastResortFallbackCount();
                last.machine = machine;
                last.yaw = pose.yaw();
                last.resting = resting;
                last.onDock = onDock;
                last.pose = pose;
                last.state = state;
            }
        }
    }

    private static BlockPos blockOf(WarehouseLayout frame, CranePose pose) {
        Vec3 offset = frame.railOffset(pose.branch(), (int) Math.rint(pose.x()));
        return frame.dock().offset((int) Math.round(offset.x), 0, (int) Math.round(offset.z));
    }

    private static String describe(StackerCraneBlockEntity crane, CranePose pose, BlockPos machine) {
        Optional<CraneMembership> membership = crane.membership();
        CranePose target = crane.craneState().target();
        return "pose(b=" + pose.branch() + " x=" + fmt(pose.x()) + " yaw=" + fmt(pose.yaw()) + ") target(b="
                + target.branch() + " x=" + fmt(target.x()) + " yaw=" + fmt(target.yaw()) + ") block "
                + machine.toShortString() + " phase " + crane.craneState().phase() + " job "
                + crane.craneState().job().isPresent() + " frame " + crane.warehouse().dock().toShortString() + "/"
                + crane.warehouse().facing() + " branches " + crane.networkGeometry().branchCount() + " membership "
                + membership.map(m -> (m.isMember() ? "member" : "primary") + "@" + m.controller().toShortString()
                        + " site(" + m.siteBranch() + "," + m.siteX() + ")").orElse("none")
                + " linked " + crane.linkedController().map(BlockPos::toShortString).orElse("none")
                + " kept " + crane.isRestingSenseKept() + " facing " + crane.facing();
    }

    private static String fmt(double value) {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    private static void log(GameTestHelper helper, String test, String line) {
        Wareworks.LOGGER.info("[issue76] {} {}", test, line);
    }

    // --- building ----------------------------------------------------------------------------------------------------

    private static void dock(GameTestHelper helper, BlockPos pos, Direction facing) {
        BlockPos motor = new BlockPos(pos.getX(), FLOOR_Y, pos.getZ());
        placeMotor(helper, motor);
        helper.setBlock(pos, dockState(facing));
        MultiCraneGameTests.motor(helper, motor).generatedSpeed.setValue(RPM);
    }

    private static void placeMotor(GameTestHelper helper, BlockPos pos) {
        helper.setBlock(pos, AllBlocks.CREATIVE_MOTOR.getDefaultState().setValue(CreativeMotorBlock.FACING,
                Direction.UP));
    }

    private static BlockState dockState(Direction facing) {
        return WareworksBlocks.STACKER_CRANE.getDefaultState().setValue(HorizontalKineticBlock.HORIZONTAL_FACING,
                facing);
    }

    private static BlockState controllerState(Direction facing) {
        return WareworksBlocks.WAREHOUSE_CONTROLLER.getDefaultState().setValue(WarehouseControllerBlock.FACING, facing);
    }

    private static BlockState outputState(Direction towardsAisle) {
        return WareworksBlocks.WAREHOUSE_OUTPUT.getDefaultState().setValue(WarehouseOutputBlock.FACING, towardsAisle);
    }

    /** An interface at {@code rack} facing {@code away} with a chest beyond it holding {@code contents}. */
    private static void chest(GameTestHelper helper, BlockPos rack, Direction away, ItemStack... contents) {
        BlockPos chest = rack.relative(away);
        helper.setBlock(chest, Blocks.CHEST);
        IItemHandler handler = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK,
                helper.absolutePos(chest), null);
        for (ItemStack stack : contents)
            ItemHandlerHelper.insertItem(handler, stack.copy(), false);
        helper.setBlock(rack, WareworksBlocks.WAREHOUSE_INTERFACE.getDefaultState()
                .setValue(WarehouseInterfaceBlock.FACING, away));
    }

    private static WarehouseControllerBlockEntity controllerAt(GameTestHelper helper, BlockPos pos) {
        WarehouseControllerBlockEntity be = WareworksBlockEntityTypes.WAREHOUSE_CONTROLLER
                .getNullable(helper.getLevel(), helper.absolutePos(pos));
        if (be == null) {
            helper.fail("missing warehouse controller", pos);
            throw new AssertionError("unreachable");
        }
        return be;
    }
}
