package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import dev.wareworks.Wareworks;
import dev.wareworks.content.crane.CranePauseReason;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.crane.WarehouseRailBlock;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CraneLampState;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.CraneStuckClock;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the crane's lamp state and its stuck signal (crane lights, spec §5.1-5.2): the lamp state read through
 * the server block entity, and the stuck flag that goes up once a crane cannot proceed for
 * {@value CraneStuckClock#STUCK_TICKS} ticks and comes down once it proceeds again. The flag is synced in the client
 * packet only (key {@code "Stuck"}, written only while true) and never saved.
 * <p>
 * Layout on the {@code aisle_16x10x7} floor as in {@link CraneJobGameTests} ({@link AisleFixture}): controller at x = 0,
 * dock at x = 1 (z = 3, aisle along +X), six rails; input at position 0 on the right, storage at position 5 on the left.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneLampGameTests {
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final RackPosition INPUT = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition FAR = new RackPosition(5, 0, Side.LEFT);
    private static final int TEST_RPM = 128;
    private static final int TIMEOUT_TICKS = 1200;
    private static final int STORED_IRON = 32;
    /** Ticks without rotation before the lamp is read: the pause reason is derived on the next crane tick. */
    private static final int NO_ROTATION_IDLE_TICKS = 40;
    /** The stuck flag must be up this many ticks after the crane had nowhere to go (clock plus reroute and margin). */
    private static final int STUCK_WITHIN_TICKS = 140;
    /** The stuck flag must be down this many ticks after the crane moves again. */
    private static final int CLEARS_WITHIN_TICKS = 40;
    private static final String STUCK_TAG = "Stuck";

    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);

    private CraneLampGameTests() {
    }

    /** An idle crane with rotation, at its resting target and without a job, shows READY. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void lampIsReadyWhenIdle(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(true);
        aisle.storage(FAR);

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 0, 0))
                .thenExecute(() -> aisle.motor().generatedSpeed.setValue(TEST_RPM))
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.pauseReason(), CranePauseReason.NONE, "running");
                    helper.assertValueEqual(dock.lampState(), CraneLampState.READY, "lamp state of an idle crane");
                })
                .thenExecute(() -> helper.assertFalse(aisle.dock().isStuck(), "an idle crane is never stuck"))
                .thenSucceed();
    }

    /** A crane without rotation shows DARK. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void lampIsDarkWithoutRotation(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(true);
        aisle.storage(FAR);

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 0, 0))
                .thenExecute(() -> aisle.motor().generatedSpeed.setValue(0))
                .thenIdle(NO_ROTATION_IDLE_TICKS)
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.pauseReason(), CranePauseReason.NO_ROTATION, "no rotation");
                    helper.assertValueEqual(dock.lampState(), CraneLampState.DARK, "lamp state without rotation");
                })
                .thenSucceed();
    }

    /**
     * A crane carrying iron whose way to the target is cut (the rail at the target broken) and that has nowhere else to
     * put it (the input broken too) holds the iron: its stuck flag goes up within {@value #STUCK_WITHIN_TICKS} ticks,
     * the lamp shows FAULT, and the client packet carries {@code "Stuck"} while the save does not. With the rail back
     * the hold retry sends it on, and the flag comes down within {@value #CLEARS_WITHIN_TICKS} ticks of the first
     * motion. A broken rail alone does not make a crane stuck: it reroutes back to the input
     * ({@link #brokenRailAloneReroutesWithoutGettingStuck}).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void cutOffCraneWithNowhereToGoGetsStuck(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(true);
        aisle.storage(FAR);
        aisle.input(INPUT);
        BlockPos targetRail = aisle.dockPos().relative(AisleFixture.AISLE, FAR.x());
        Map<ItemKey, Long> expected = ItemCensus.of();
        AtomicLong cutAt = new AtomicLong(-1);
        AtomicLong stuckAt = new AtomicLong(-1);
        AtomicLong movedAt = new AtomicLong(-1);
        AtomicLong clearedAt = new AtomicLong(-1);
        helper.onEachTick(() -> {
            ItemCensus.assertEquals(helper, expected, "cut-off crane");
            StackerCraneBlockEntity dock = aisle.dock();
            long now = helper.getTick();
            if (cutAt.get() >= 0 && stuckAt.get() < 0 && dock.isStuck())
                stuckAt.set(now);
            if (stuckAt.get() >= 0 && movedAt.get() < 0 && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET
                    && !dock.craneState().pose().equals(dock.craneState().previousPose()))
                movedAt.set(now);
            if (movedAt.get() >= 0 && clearedAt.get() < 0 && !dock.isStuck())
                clearedAt.set(now);
        });

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 1, 0))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(TEST_RPM);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), IRON.toStack(STORED_IRON));
                    ItemCensus.change(expected, IRON, STORED_IRON);
                })
                .thenWaitUntil(() -> aisle.assertCarrying(CranePhase.TRAVEL_TO_TARGET, IRON, STORED_IRON))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertTrue(dock.craneState().pose().x() < FAR.x() - 1,
                            "the crane is still short of the rail that is cut: " + dock.craneState().pose());
                    helper.assertFalse(aisle.inputAt(INPUT).hasBufferedItems(), "the input was emptied by the pick");
                    aisle.breakBlock(aisle.rackPos(INPUT));
                    aisle.breakBlock(targetRail);
                    cutAt.set(helper.getTick());
                })
                .thenWaitUntil(() -> aisle.assertCarrying(CranePhase.HOLDING, IRON, STORED_IRON))
                .thenWaitUntil(() -> helper.assertTrue(stuckAt.get() >= 0, "stuck"))
                .thenExecute(() -> {
                    helper.assertTrue(stuckAt.get() - cutAt.get() <= STUCK_WITHIN_TICKS,
                            "stuck within " + STUCK_WITHIN_TICKS + " ticks, took " + (stuckAt.get() - cutAt.get()));
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.lampState(), CraneLampState.FAULT, "a stuck crane's lamp");
                    HolderLookup.Provider registries = helper.getLevel().registryAccess();
                    CompoundTag update = dock.getUpdateTag(registries);
                    helper.assertTrue(update.getBoolean(STUCK_TAG), "the client packet says stuck");
                    helper.assertFalse(dock.saveWithFullMetadata(registries).contains(STUCK_TAG), "never saved");
                    helper.setBlock(targetRail, WareworksBlocks.WAREHOUSE_RAIL.getDefaultState()
                            .setValue(WarehouseRailBlock.AXIS, AisleFixture.AISLE.getAxis()));
                })
                .thenWaitUntil(() -> helper.assertTrue(clearedAt.get() >= 0, "the stuck flag cleared"))
                .thenExecute(() -> {
                    helper.assertTrue(clearedAt.get() - movedAt.get() <= CLEARS_WITHIN_TICKS,
                            "cleared within " + CLEARS_WITHIN_TICKS + " ticks of moving, took "
                                    + (clearedAt.get() - movedAt.get()));
                    HolderLookup.Provider registries = helper.getLevel().registryAccess();
                    helper.assertFalse(aisle.dock().getUpdateTag(registries).contains(STUCK_TAG),
                            "the client packet carries no stuck key once it cleared");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.storedAt(FAR, IRON), (long) STORED_IRON, "stored after all");
                    aisle.assertIdleAndEmpty();
                    helper.assertFalse(aisle.dock().isStuck(), "not stuck at the end");
                })
                .thenSucceed();
    }

    /**
     * The same cut without breaking the input: the crane reroutes and takes the iron back to the input. It always has
     * somewhere to go, so it never gets stuck on the way.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void brokenRailAloneReroutesWithoutGettingStuck(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(true);
        aisle.storage(FAR);
        aisle.input(INPUT);
        BlockPos targetRail = aisle.dockPos().relative(AisleFixture.AISLE, FAR.x());
        Map<ItemKey, Long> expected = ItemCensus.of();
        helper.onEachTick(() -> {
            ItemCensus.assertEquals(helper, expected, "broken rail alone");
            helper.assertFalse(aisle.dock().isStuck(), "a crane that reroutes is never stuck");
        });

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 1, 0))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(TEST_RPM);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), IRON.toStack(STORED_IRON));
                    ItemCensus.change(expected, IRON, STORED_IRON);
                })
                .thenWaitUntil(() -> aisle.assertCarrying(CranePhase.TRAVEL_TO_TARGET, IRON, STORED_IRON))
                .thenExecute(() -> aisle.breakBlock(targetRail))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(INPUT, IRON), (long) STORED_IRON, "back in the input");
                    aisle.assertIdleAndEmpty();
                })
                .thenSucceed();
    }

    /** A full store job end to end: the crane is never stuck on any tick, and its lamp shows WORKING on the way. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void normalStoreNeverGetsStuck(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS).build(true);
        aisle.storage(FAR);
        aisle.input(INPUT);
        boolean[] sawWorking = new boolean[1];
        helper.onEachTick(() -> {
            StackerCraneBlockEntity dock = aisle.dock();
            helper.assertFalse(dock.isStuck(), "a working crane is never stuck");
            if (dock.lampState() == CraneLampState.WORKING)
                sawWorking[0] = true;
        });

        helper.startSequence()
                .thenWaitUntil(() -> aisle.assertReady(1, 1, 0))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(TEST_RPM);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), IRON.toStack(STORED_IRON));
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().isPresent(), "store job assigned"))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.storedAt(FAR, IRON), (long) STORED_IRON, "iron stored");
                    aisle.assertIdleAndEmpty();
                })
                .thenExecute(() -> helper.assertTrue(sawWorking[0], "the lamp showed WORKING during the job"))
                .thenSucceed();
    }
}
