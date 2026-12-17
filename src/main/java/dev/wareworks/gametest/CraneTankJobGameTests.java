package dev.wareworks.gametest;

import static dev.wareworks.gametest.CraneTankPlanGameTests.BAY_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.BUCKET_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.DIRT_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.INPUT_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.LAVA_BAY_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.OUTPUT_RACK;
import static dev.wareworks.gametest.CraneTankPlanGameTests.STATION_RACK;
import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.simibubi.create.AllItems;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.PourLedger;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CraneLampState;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.crane.TankFillAnimation;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Clearable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * GameTests of the <b>execution half</b> of the crane fluid tank (issue #70, ADR-093, Task 6): a tank crane pumps the
 * planned millibuckets at a fluid bay, pours them into the production station's compartment, waits at a full one, and
 * pumps what it holds back into a bay when the trip ends on the way. Every test watches the item census and the fluid
 * census on every tick ({@link Census}): fluid is always in exactly one of bay, crane tank and station compartment.
 * <p>
 * Layout as {@link CraneTankPlanGameTests} ({@code aisle_16x10x7}): right plane a production station at 0 (one dirt and
 * 250 mB of water make one mud), an input at 1 and an output at 2; left plane a dirt chest at 1, a chest of 16 empty
 * buckets at 2, a copper fluid bay of water at 3 and, where a test needs it, a lava bay at 4.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneTankJobGameTests {
    /** The short-timeout tests share {@link CraneTankPlanGameTests}' batch and value ({@link ConfigOverrides}). */
    private static final String TIMEOUT_BATCH = CraneTankPlanGameTests.TIMEOUT_BATCH;
    private static final int SHORT_ORDER_TIMEOUT = 120;
    private static final int TIMEOUT_TICKS = 2400;
    private static final int BAY_MB = 8000;
    private static final int TRIP_MB = 3 * 250;

    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final ItemKey BUCKET = ItemKey.of(Items.BUCKET);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final String WATER_ID = "minecraft:water";
    private static final String LAVA_ID = "minecraft:lava";

    private CraneTankJobGameTests() {
    }

    // --- the trip ------------------------------------------------------------------------------------------------------

    /**
     * An order of three mud: the crane pumps exactly 750 mB out of the bay, carries them in its tank and pours them into
     * the station's compartment; the line is complete in millibuckets, and both censuses hold on every tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pourtripmovesexactmillibuckets(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(waterLine(helper, aisle).route(), FluidRoute.TANK, "a tank line");
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB - TRIP_MB, "the bay gave 750 mB");
                    helper.assertValueEqual(station(aisle).residue(WATER), 0L, "the station has none yet");
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the line is complete"))
                .thenExecute(() -> {
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), TRIP_MB, "750 mB delivered");
                    helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB, "into the compartment");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the crane's tank is empty again");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB - TRIP_MB, "the bay is down 750");
                    helper.assertTrue(aisle.controller().pourLedger().isEmpty(), "nothing is booked any more");
                })
                .thenSucceed();
    }

    /** The tank route never touches a bucket: no fill trip, and the bucket chest keeps its 16 on every tick. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void nobucketistouched(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        CraneTankPlanGameTests.JobWatch jobs = CraneTankPlanGameTests.JobWatch.on(helper, aisle.dock());
        helper.onEachTick(() -> {
            helper.assertFalse(jobs.saw(JobType.FILL), "never a fill trip");
            helper.assertValueEqual(aisle.storedAt(BUCKET_RACK, BUCKET), 16L, "the empty buckets stay on the shelf");
            helper.assertTrue(aisle.dock().heldItems().count(WATER_BUCKET) == 0
                    && aisle.dock().heldItems().count(BUCKET) == 0, "the head never holds a bucket");
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the line is complete"))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.stationCount(STATION_RACK, WATER_BUCKET), 0L, "no bucket arrived");
                    helper.assertFalse(jobs.pours().isEmpty(), "the water came by pour");
                })
                .thenSucceed();
    }

    /**
     * The compartment fills up while the crane carries 750 mB (preset to 1800 mB): the crane pours the 200 mB that fit,
     * waits in {@code WAITING_FOR_TARGET}, and the order does not time out for twice the short timeout. Once the
     * player's pump drains 1000 mB the crane pours the rest, and the order completes when the mud comes back.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void fullstationmakesthecranewait(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    helper.assertValueEqual(station(aisle).pourIntoTank(WATER, 1800, false), 1800,
                            "somebody else's water fills the compartment to 1800 mB");
                    census.fluid(WATER, 1800);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.dock().craneState().phase(), CranePhase.DROP,
                        "the crane pours"))
                .thenExecute(() -> helper.assertValueEqual(aisle.dock().pourPreviewMb(), 200,
                        "the pour is previewed as the 200 mB that fit"))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.dock().craneState().phase(),
                        CranePhase.WAITING_FOR_TARGET, "the crane waits at the full station"))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.dock().tank().millibuckets(), TRIP_MB - 200, "it poured 200 mB");
                    helper.assertValueEqual(station(aisle).residue(WATER), 2000L, "the compartment is full");
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), 200, "200 mB are credited");
                })
                .thenIdle(2 * SHORT_ORDER_TIMEOUT)
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                            "waiting at a full station is no timeout");
                    helper.assertTrue(aisle.controller().tankWaits().contains(order.id()), "it is a tank wait");
                    helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR
                            && job.heldAmount() == TRIP_MB - 200).isPresent(), "the crane still holds the rest");
                    IFluidHandler pump = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                            aisle.absoluteRackPos(STATION_RACK), null);
                    helper.assertTrue(pump != null, "the station's tank view");
                    FluidStack drained = pump.drain(WATER.toStack(1000), IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(WATER.matches(drained) && drained.getAmount() == 1000, "the pump drains 1000 mB");
                    census.fluid(WATER, -1000);
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the rest is poured"))
                .thenExecute(() -> {
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), TRIP_MB, "750 mB in all");
                    helper.assertValueEqual(station(aisle).residue(WATER), 1000L + TRIP_MB - 200, "1550 mB stand there");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(STATION_RACK, DIRT), 3L, "the dirt"))
                .thenExecute(() -> {
                    // The player's machine: the dirt goes in, the mud comes back through the input.
                    helper.assertValueEqual(extract(aisle.handlerAt(aisle.rackPos(STATION_RACK)), DIRT), 3,
                            "the machine took the dirt");
                    census.item(DIRT, -3);
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT_RACK)), MUD.toStack(3));
                    census.item(MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(CraneTankPlanGameTests.onlyOrder(helper, aisle).state(),
                        ProductionOrderState.COMPLETE, "the order completes"))
                .thenSucceed();
    }

    /**
     * The pour preview a client animates with comes from the server, not from the client's copy of the station's tank
     * (issue #70, Task 7 review): the compartment is filled to 1800 mB while the crane carries 750 mB and then pumped
     * empty by the player's pump, which never syncs the station, so a client would still see 1800 mB and expect a pour
     * of 200. When the {@code DROP} phase starts the crane's own preview and its client packet both say 750, the pour
     * moves exactly that, and the preview is gone once the phase ends ({@link #fullstationmakesthecranewait} checks a
     * preview of the 200 mB that fit a compartment at 1800 mB).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pourpreviewcomesfromtheserver(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        AtomicReference<Integer> previewed = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.dock().pourPreviewMb(), TankFillAnimation.UNKNOWN_ROOM,
                            "no preview while the crane travels");
                    helper.assertValueEqual(station(aisle).pourIntoTank(WATER, 1800, false), 1800,
                            "somebody else's water fills the compartment to 1800 mB");
                    IFluidHandler pump = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                            aisle.absoluteRackPos(STATION_RACK), null);
                    helper.assertTrue(pump != null, "the station's tank view");
                    FluidStack drained = pump.drain(WATER.toStack(1800), IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(WATER.matches(drained) && drained.getAmount() == 1800,
                            "the pump drains the compartment empty again");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.dock().craneState().phase(), CranePhase.DROP,
                        "the crane pours"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.pourPreviewMb(), TRIP_MB, "the whole trip fits the emptied compartment");
                    CompoundTag packet = dock.getUpdateTag(helper.getLevel().registryAccess());
                    helper.assertValueEqual(packet.getInt("PourMb"), TRIP_MB, "the client packet carries the preview");
                    previewed.set(dock.pourPreviewMb());
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().craneState().phase() != CranePhase.DROP,
                        "the pour ends"))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.tank().millibuckets(), TRIP_MB - previewed.get(),
                            "the pour moved exactly the preview");
                    helper.assertValueEqual(dock.pourPreviewMb(), TankFillAnimation.UNKNOWN_ROOM,
                            "the preview ends with the phase");
                    helper.assertFalse(dock.getUpdateTag(helper.getLevel().registryAccess()).contains("PourMb"),
                            "and leaves the client packet");
                })
                .thenSucceed();
    }

    /**
     * The tank crane is on its way to the bay with an empty tank: a wrench is refused with "busy", the tank stays fitted,
     * and the trip goes on and pours.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void wrenchrefusesatankonitswaytothebay(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR
                        && !job.picked()).isPresent() && aisle.dock().craneState().phase() == CranePhase.TRAVEL_TO_SOURCE,
                        "the crane is on its way to the bay"))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                    ClickingPlayer player = ClickingPlayer.at(helper, aisle.dockPos().relative(Direction.NORTH));
                    player.setItemInHand(InteractionHand.MAIN_HAND, AllItems.WRENCH.asStack());
                    BlockPos dock = helper.absolutePos(aisle.dockPos());
                    InteractionResult refused = player.gameMode.useItemOn(player, helper.getLevel(),
                            player.getItemInHand(InteractionHand.MAIN_HAND), InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(dock).add(0, 0.5, 0), Direction.UP, dock, false));
                    helper.assertTrue(refused == InteractionResult.FAIL, "the wrench is refused: " + refused);
                    helper.assertTrue(aisle.dock().hasTank(), "the tank stays");
                    helper.assertTrue(player.toldKeys().contains(WareworksLang.key(WareworksLang.CRANE_TANK_BUSY)),
                            "the player is told why: " + player.toldKeys());
                    helper.assertValueEqual(player.getInventory().countItem(WareworksItems.CRANE_FLUID_TANK.get()), 0,
                            "and got no tank");
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the trip pours"))
                .thenExecute(() -> helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB,
                        "750 mB in the station"))
                .thenSucceed();
    }

    /**
     * The tank is taken out of a pour crane by other means than a wrench ({@code setFluidTankItem(EMPTY)}), once while it
     * travels empty to the bay and once while it carries 750 mB: each time the job ends, nothing is booked any more,
     * the carried fluid is lost with exactly one log line naming it, and the line waits with {@code NO_TANK_CRANE}.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pourjobwithoutatankaborts(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        AtomicReference<UUID> firstJob = new AtomicReference<>();
        AtomicReference<UUID> secondJob = new AtomicReference<>();
        AtomicReference<LogCapture> log = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR
                        && !job.picked()).isPresent(), "a pour on its way to the bay"))
                .thenExecute(() -> {
                    firstJob.set(aisle.dock().currentJob().orElseThrow().id());
                    removeTank(aisle, census);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(firstJob.get()::equals).isPresent(), "the empty trip ends"))
                .thenWaitUntil(() -> {
                    nothingInFlight(helper, aisle);
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB, "nothing was pumped");
                    helper.assertTrue(aisle.controller().lastPlanReasons().contains(NoJobReason.NO_TANK_CRANE),
                            "the line waits for a tank crane: " + aisle.controller().lastPlanReasons());
                })
                .thenExecute(() -> fitTank(aisle, census))
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    secondJob.set(aisle.dock().currentJob().orElseThrow().id());
                    log.set(LogCapture.ofInfo());
                    removeTank(aisle, census);
                    census.fluid(WATER, -TRIP_MB); // the fluid went with the tank, which nobody was given
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(secondJob.get()::equals).isPresent(), "the carrying trip ends"))
                .thenIdle(5)
                .thenExecute(() -> {
                    List<String> recorded = log.get().closeAndTake();
                    long lines = recorded.stream().filter(line -> line.contains(String.valueOf(TRIP_MB) + " mB")
                            && line.contains(WATER_ID)).count();
                    helper.assertValueEqual(lines, 1L, "one log line names the lost water: " + recorded);
                    nothingInFlight(helper, aisle);
                    helper.assertValueEqual(aisle.controller().pourLedger().owedFluid(WATER), (long) TRIP_MB,
                            "the open line still owes all of its water");
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), 0, "nothing was poured");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB - TRIP_MB,
                            "the bay gave the 750 mB that were lost");
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().lastPlanReasons()
                        .contains(NoJobReason.NO_TANK_CRANE), "the line waits for a tank crane again"))
                .thenSucceed();
    }

    // --- the trip ends on the way --------------------------------------------------------------------------------------

    /** The order is cancelled while the crane carries 750 mB: it pumps them back into the bay, which holds 8000 again. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void cancelpumpsitbackintoabay(GameTestHelper helper) {
        pumpedBack(helper, (aisle, census) -> {
            UUID order = CraneTankPlanGameTests.onlyOrder(helper, aisle).id();
            helper.assertTrue(aisle.controller().cancelProductionOrder(order).isPresent(), "the order is cancelled");
        });
    }

    /** The station is broken while the crane carries 750 mB: they go back into the bay. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stationbrokenpumpsitback(GameTestHelper helper) {
        pumpedBack(helper, (aisle, census) -> {
            helper.assertTrue(station(aisle).tank().compartment(0).isEmpty()
                    && station(aisle).tank().compartment(1).isEmpty(), "the station's tank is still empty");
            aisle.breakBlock(aisle.rackPos(STATION_RACK));
        });
    }

    /**
     * The station's pattern is replaced by one without water while the crane carries 750 mB: once the patterns have not
     * named the water for the grace period the order ends, and the crane pumps the water back into the bay.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void patternchangedpumpsitback(GameTestHelper helper) {
        patternEditPumpsItBack(helper, (aisle, station) -> {
            helper.assertTrue(station.clearPattern(0), "the mud pattern is removed");
            helper.assertTrue(station.setPatternEntry(0, 0, DIRT, 1), "dirt");
            helper.assertTrue(station.setPatternEntry(0, dev.wareworks.content.station.ProductionPatterns.RESULT_ENTRY,
                    ItemKey.of(Items.COARSE_DIRT), 1), "now makes coarse dirt, with no water");
        });
    }

    /**
     * As {@link #patternchangedpumpsitback}, but another pattern of the station (clay balls) uses water too: the order's
     * own pattern lost its water, so the order still ends and the crane pumps its 750 mB back.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void patternchangedwithwaterelsewherepumpsitback(GameTestHelper helper) {
        patternEditPumpsItBack(helper, (aisle, station) -> {
            CraneTankPlanGameTests.pattern(helper, station, 1, ItemKey.of(Items.CLAY_BALL), WATER_ID, 250);
            helper.assertTrue(station.clearPattern(0), "the mud pattern is removed");
            helper.assertTrue(station.setPatternEntry(0, 0, DIRT, 1), "dirt");
            helper.assertTrue(station.setPatternEntry(0, dev.wareworks.content.station.ProductionPatterns.RESULT_ENTRY,
                    ItemKey.of(Items.COARSE_DIRT), 1), "now makes coarse dirt, with no water");
        });
    }

    /**
     * A player clears the mud pattern's fluid cell and sets it again a few ticks later (two edit packets) while the
     * crane carries 750 mB: the order stays past the grace period, nothing is pumped back and the water is poured into
     * the station as planned.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void patternclearedandsetagainkeepstheorder(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        long[] edited = new long[1];
        helper.onEachTick(() -> {
            if (aisle.controller().productionOrders().stream()
                    .anyMatch(order -> order.state() == ProductionOrderState.CANCELLED))
                helper.fail("the order was cancelled although its pattern names the water again");
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    // The crane stands still while the player edits, so the grace runs out before it reaches the station.
                    aisle.motor().generatedSpeed.setValue(0);
                    helper.assertValueEqual(station(aisle).editFluidCell(0, 0, null, 250),
                            WarehouseProductionBlockEntity.EditOutcome.CHANGED, "the water cell is cleared");
                    edited[0] = helper.getTick();
                })
                .thenIdle(10)
                .thenExecute(() -> helper.assertValueEqual(station(aisle).editFluidCell(0, 0, WATER_ID, 250),
                        WarehouseProductionBlockEntity.EditOutcome.CHANGED, "and set again"))
                .thenWaitUntil(() -> helper.assertTrue(helper.getTick() - edited[0]
                        > WarehouseControllerBlockEntity.PATTERN_FLUID_GRACE_TICKS + 20, "past the grace period"))
                .thenExecute(() -> {
                    helper.assertTrue(CraneTankPlanGameTests.onlyOrder(helper, aisle).isOpen(), "the order stays");
                    helper.assertValueEqual(aisle.dock().tank().millibuckets(), TRIP_MB, "the tank still holds 750 mB");
                    aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the line is complete"))
                .thenExecute(() -> {
                    helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB, "poured into the station");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB - TRIP_MB,
                            "nothing was pumped back");
                })
                .thenSucceed();
    }

    /** The cranes's tank holds 100 mB of lava when a water pour reaches the bay: it pumps nothing and mixes nothing. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankwithotherfluidpicksnothing(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        AtomicReference<UUID> pour = new AtomicReference<>();
        AtomicBoolean ended = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (pour.get() == null)
                return;
            helper.assertFalse(aisle.dock().currentJob().filter(job -> job.id().equals(pour.get()))
                    .map(TransportJob::heldAmount).filter(held -> held > 0).isPresent(), "the pour picks nothing");
            if (aisle.dock().currentJob().filter(job -> job.id().equals(pour.get())).isEmpty())
                ended.set(true);
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR
                        && !job.picked()).isPresent() && aisle.dock().craneState().phase() == CranePhase.TRAVEL_TO_SOURCE,
                        "a pour on its way to the bay"))
                .thenExecute(() -> {
                    pour.set(aisle.dock().currentJob().orElseThrow().id());
                    aisle.dock().setTankContent(Optional.of(LAVA), 100);
                    census.fluid(LAVA, 100);
                })
                .thenWaitUntil(() -> helper.assertTrue(ended.get(), "the pour ends"))
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB, "the bay gave nothing");
                    helper.assertValueEqual(aisle.dock().tank().fluid(), Optional.of(LAVA), "the tank keeps its lava");
                    helper.assertValueEqual(aisle.dock().tank().millibuckets(), 100, "all 100 mB of it");
                    helper.assertValueEqual(station(aisle).residue(WATER) + station(aisle).residue(LAVA), 0L,
                            "and nothing reached the station");
                    // Take the lava out, as a player would with a wrench and an empty tank, so the test ends clean.
                    aisle.dock().setTankContent(Optional.empty(), 0);
                    census.fluid(LAVA, -100);
                })
                .thenSucceed();
    }

    /**
     * The only crane's tank holds 100 mB of lava when the water line is made (a tank item fitted with its fluid kept):
     * the planner never sends it to the bay (spec §5.5), so the line waits with {@code NO_TANK_CRANE} and there is no
     * pour to pick nothing. Once the lava is out the line is served.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankwithotherfluidletsthelinewait(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        AtomicBoolean waiting = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (waiting.get())
                helper.assertFalse(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR).isPresent(),
                        "no pour is planned for a tank holding lava: " + aisle.dock().currentJob());
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    aisle.dock().setTankContent(Optional.of(LAVA), 100);
                    census.start();
                    waiting.set(true);
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(waterLine(helper, aisle).route(), FluidRoute.TANK, "a tank line");
                })
                .thenExecuteAfter(200, () -> {
                    helper.assertTrue(aisle.controller().lastPlanReasons().contains(NoJobReason.NO_TANK_CRANE),
                            "the line waits for a tank that takes water: " + aisle.controller().lastPlanReasons());
                    // Final review fix: a free tank crane holding another fluid serves nothing, so the wait is planned
                    // and the order's deadline does not run.
                    helper.assertTrue(aisle.controller().tankWaits().contains(
                            CraneTankPlanGameTests.onlyOrder(helper, aisle).id()), "the wait is a planned one");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB, "the bay gave nothing");
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), 0, "nothing delivered");
                    helper.assertValueEqual(aisle.dock().tank().millibuckets(), 100, "the lava stays in the tank");
                    waiting.set(false);
                    aisle.dock().setTankContent(Optional.empty(), 0);
                    census.fluid(LAVA, -100);
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the line is served"))
                .thenExecute(() -> helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB,
                        "750 mB in the compartment"))
                .thenSucceed();
    }

    /**
     * Final review fix: the only crane's tank holds 750 mB of lava that no trip owns (a tank item fitted with its fluid
     * kept) and an empty bay takes lava. The idle crane takes the lava back into that bay on a tank return trip, which
     * pumps nothing at its pick, and then serves the water line. Item and fluid census exact on every tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void strayfluidinthetankgoesbackintoabay(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        placeBay(helper, aisle, LAVA_BAY_RACK);
        Census census = Census.watch(helper, false);
        AtomicBoolean returned = new AtomicBoolean();
        helper.onEachTick(() -> {
            Optional<TransportJob<ItemKey, RackPosition>> job = aisle.dock().currentJob();
            if (job.filter(TransportJob::isTankReturn).isPresent()) {
                returned.set(true);
                helper.assertValueEqual(job.get().target(), LAVA_BAY_RACK, "the lava goes to the bay that takes it");
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    aisle.dock().setTankContent(Optional.of(LAVA), TRIP_MB);
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(waterLine(helper, aisle).route(), FluidRoute.TANK, "a tank line");
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the line is served"))
                .thenExecute(() -> {
                    helper.assertTrue(returned.get(), "a tank return trip ran");
                    FluidBayBlockEntity lava = CraneTankPlanGameTests.bayAt(helper, aisle, LAVA_BAY_RACK);
                    helper.assertValueEqual(lava.millibuckets(), TRIP_MB, "the lava is in its bay");
                    helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB, "750 mB in the compartment");
                    helper.assertValueEqual(station(aisle).residue(LAVA), 0L, "no lava reached the station");
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB - TRIP_MB, "the water bay gave 750");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the crane's tank is empty");
                })
                .thenSucceed();
    }

    /**
     * Issue #72: two free cranes hold stray fluid, one lava and one water, and the one empty bay takes either. Only one of
     * them gets a return trip to it, also in the dispatch that asks both; the other keeps its fluid and stays free, and
     * takes it to a second bay as soon as there is one. No crane ever ends up holding. Fluid census exact on every tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tworeturntripsnevershareanemptybay(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos firstBay = line.rack(7, Side.LEFT);
        BlockPos secondBay = line.rack(9, Side.LEFT);
        Runnable[] place = new Runnable[2];
        for (int i = 0; i < 2; i++) {
            BlockPos pos = i == 0 ? firstBay : secondBay;
            place[i] = () -> helper.setBlock(pos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        }
        place[0].run();
        MultiCraneGameTests.build(helper, line, true);
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        StackerCraneBlockEntity one = MultiCraneGameTests.crane(helper, line.dock());
        StackerCraneBlockEntity two = MultiCraneGameTests.crane(helper, line.memberDock());
        Census census = Census.watch(helper, false);
        helper.onEachTick(() -> {
            Set<RackPosition> targets = new HashSet<>();
            for (StackerCraneBlockEntity crane : List.of(one, two)) {
                helper.assertFalse(crane.craneState().phase() == CranePhase.HOLDING, "no crane is left holding");
                crane.currentJob().filter(job -> job.type() == JobType.POUR).ifPresent(job -> helper.assertTrue(
                        targets.add(job.target()), "two return trips to one bay: " + job));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    for (StackerCraneBlockEntity crane : List.of(one, two))
                        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    one.setTankContent(Optional.of(LAVA), TRIP_MB);
                    two.setTankContent(Optional.of(WATER), TRIP_MB);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(CraneTankPlanGameTests.bayEntity(helper, firstBay)
                        .millibuckets(), TRIP_MB, "the first bay took one crane's fluid"))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(one.tank().isEmpty() != two.tank().isEmpty(), "the other crane kept its own");
                    place[1].run();
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(one.tank().isEmpty() && two.tank().isEmpty(), "both tanks are empty");
                    helper.assertValueEqual(CraneTankPlanGameTests.bayEntity(helper, secondBay).millibuckets(), TRIP_MB,
                            "the second bay took the other fluid");
                })
                .thenSucceed();
    }

    /**
     * Two tank cranes on one line, the one beside the bay holding 100 mB of lava: the water line is served by the clean
     * crane only, and the lava crane is never given a pour (no zero picks). Item and fluid census exact on every tick.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void cleantankcraneservesthelinebesidealavatank(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bayPos = line.rack(3, Side.LEFT);
        helper.setBlock(bayPos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        MultiCraneGameTests.build(helper, line, true);
        MultiCraneGameTests.storage(helper, line, 2, Side.LEFT, DIRT.toStack(64));
        BlockPos station = line.rack(10, Side.RIGHT);
        helper.setBlock(station, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, Direction.NORTH));
        BlockPos output = line.rack(4, Side.RIGHT);
        MultiCraneGameTests.output(helper, output, Side.RIGHT);
        MultiCraneGameTests.input(helper, line.rack(5, Side.RIGHT), Side.RIGHT);
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        StackerCraneBlockEntity lava = MultiCraneGameTests.crane(helper, line.dock());
        StackerCraneBlockEntity clean = MultiCraneGameTests.crane(helper, line.memberDock());
        Census census = Census.watch(helper, false);
        AtomicBoolean poured = new AtomicBoolean();
        helper.onEachTick(() -> {
            helper.assertFalse(lava.currentJob().filter(job -> job.type() == JobType.POUR).isPresent(),
                    "the lava crane is never given a pour: " + lava.currentJob());
            if (clean.currentJob().filter(job -> job.type() == JobType.POUR).isPresent())
                poured.set(true);
        });
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    for (StackerCraneBlockEntity crane : List.of(lava, clean))
                        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    lava.setTankContent(Optional.of(LAVA), 100);
                    CraneTankPlanGameTests.pattern(helper, MultiCraneGameTests.productionAt(helper, station), 0,
                            ItemKey.of(Items.CLAY_BALL), WATER_ID, 250);
                    CraneTankPlanGameTests.fill(helper, CraneTankPlanGameTests.bayEntity(helper, bayPos), Fluids.WATER,
                            BAY_MB);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.controller(helper, line)
                        .availableFluid(WATER), (long) BAY_MB, "indexed"))
                .thenExecute(() -> {
                    census.start();
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    helper.assertTrue(controller.request(helper.absolutePos(output), ItemKey.of(Items.CLAY_BALL), 3)
                            .isAccepted(), "the clay order is accepted");
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper,
                            controller.productionOrders().getFirst()).route(), FluidRoute.TANK, "a tank line");
                })
                .thenWaitUntil(() -> {
                    List<ProductionOrder<ItemKey, RackPosition>> orders = MultiCraneGameTests.controller(helper, line)
                            .productionOrders();
                    helper.assertValueEqual(orders.size(), 1, "the clay order is still there");
                    helper.assertTrue(CraneTankPlanGameTests.fluidLine(helper, orders.getFirst()).isComplete(),
                            "the tank line is served");
                })
                .thenExecute(() -> {
                    helper.assertTrue(poured.get(), "the clean crane poured");
                    helper.assertValueEqual(MultiCraneGameTests.productionAt(helper, station).residue(WATER),
                            (long) TRIP_MB, "750 mB at the station");
                    helper.assertValueEqual(lava.tank().millibuckets(), 100, "the lava crane still holds its lava");
                    // Take the lava out so the test ends clean.
                    lava.setTankContent(Optional.empty(), 0);
                    census.fluid(LAVA, -100);
                })
                .thenSucceed();
    }

    /**
     * Cancelled while the crane carries 750 mB, and the only bay was replaced by one holding lava: nothing takes the water
     * back, so the crane holds it ({@code HOLDING}), is stuck and shows FAULT. An empty bay placed afterwards takes it.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void nothingtakesitbacksothecraneholds(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    // The water bay goes (its water with it) and a lava bay stands in its place.
                    FluidBayBlockEntity old = bay(helper, aisle);
                    census.fluid(WATER, -old.millibuckets());
                    Clearable.tryClear(old);
                    helper.setBlock(aisle.rackPos(BAY_RACK), Blocks.AIR);
                    placeBay(helper, aisle, BAY_RACK);
                    helper.assertValueEqual(bay(helper, aisle).fill(new FluidStack(Fluids.LAVA, BAY_MB), false), BAY_MB,
                            "lava in the new bay");
                    census.fluid(LAVA, BAY_MB);
                    UUID order = CraneTankPlanGameTests.onlyOrder(helper, aisle).id();
                    helper.assertTrue(aisle.controller().cancelProductionOrder(order).isPresent(), "cancelled");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.dock().craneState().phase(), CranePhase.HOLDING,
                        "nothing takes the water back: the crane holds it"))
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().isStuck(), "the crane is stuck");
                    helper.assertValueEqual(aisle.dock().lampState(), CraneLampState.FAULT, "and shows FAULT");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.dock().tank().millibuckets(), TRIP_MB, "the tank keeps all of it");
                    placeBay(helper, aisle, LAVA_BAY_RACK);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank empties into the new bay");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "and the trip is over");
                })
                .thenExecute(() -> {
                    FluidBayBlockEntity fresh = CraneTankPlanGameTests.bayAt(helper, aisle, LAVA_BAY_RACK);
                    helper.assertValueEqual(fresh.storedFluid(), Optional.of(WATER), "water in the new bay");
                    helper.assertValueEqual(fresh.millibuckets(), TRIP_MB, "750 mB");
                })
                .thenSucceed();
    }

    /**
     * The bay is drained to 100 mB between the plan and the pump: the pump takes nothing (all or nothing), the trip ends
     * as a zero pick, and the next pour is planned for what is really there.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void baydrainedbeforethepumppicksnothing(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        CraneTankPlanGameTests.JobWatch jobs = CraneTankPlanGameTests.JobWatch.on(helper, aisle.dock());
        AtomicReference<UUID> first = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR
                        && !job.picked() && job.plannedAmount() == TRIP_MB).isPresent(), "a pour of 750 mB is planned"))
                .thenExecute(() -> {
                    first.set(aisle.dock().currentJob().orElseThrow().id());
                    FluidStack drained = bay(helper, aisle).drain(BAY_MB - 100, false);
                    helper.assertValueEqual(drained.getAmount(), BAY_MB - 100, "a pipe drains the bay to 100 mB");
                    census.fluid(WATER, -(BAY_MB - 100));
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(first.get()::equals).isPresent(), "the first pour ends"))
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), 100, "nothing was pumped");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty");
                    helper.assertValueEqual(waterLine(helper, aisle).delivered(), 0, "nothing poured");
                })
                .thenWaitUntil(() -> helper.assertTrue(jobs.pours().stream().anyMatch(job -> !job.id().equals(first.get())),
                        "the next pour is planned"))
                .thenExecute(() -> helper.assertTrue(jobs.pours().stream().filter(job -> !job.id().equals(first.get()))
                        .allMatch(job -> job.plannedAmount() <= 100), "for what is really there: " + jobs.pours()))
                .thenSucceed();
    }

    /** Dock and controller saved and loaded while the tank holds 750 mB: job, tank and line read back, and it pours. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void poursurvivessavemidtrip(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    SupplyLine<ItemKey> line = waterLine(helper, aisle);
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    StackerCraneBlockEntity dockCopy = loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class);
                    helper.assertValueEqual(dockCopy.currentJob().orElse(null), job, "the job reads back");
                    helper.assertValueEqual(dockCopy.tank().fluid(), Optional.of(WATER), "the tank's fluid");
                    helper.assertValueEqual(dockCopy.tank().millibuckets(), TRIP_MB, "and its 750 mB");
                    WarehouseControllerBlockEntity controllerCopy = loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class);
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper,
                            controllerCopy.productionOrders().getFirst()), line, "the line reads back");
                    level.setBlockEntity(loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class));
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && aisle.controller() != controller, "both replaced");
                })
                .thenWaitUntil(() -> helper.assertTrue(waterLine(helper, aisle).isComplete(), "the trip pours"))
                .thenExecute(() -> {
                    helper.assertValueEqual(station(aisle).residue(WATER), (long) TRIP_MB, "750 mB in the station");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty");
                })
                .thenSucceed();
    }

    /**
     * A pattern with 250 mB of water and 100 mB of lava: three runs are two pours, one per fluid, into compartment 0 and
     * compartment 1.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void twofluidstwotrips(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, 3, 6);
        placeBay(helper, aisle, BAY_RACK);
        placeBay(helper, aisle, LAVA_BAY_RACK);
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(128);
        aisle.storage(DIRT_RACK, DIRT.toStack(64));
        aisle.storage(BUCKET_RACK, new ItemStack(Items.BUCKET, 16));
        aisle.input(INPUT_RACK);
        aisle.output(OUTPUT_RACK);
        aisle.production(STATION_RACK);
        CraneTankPlanGameTests.setMudPattern(helper, station(aisle));
        helper.assertValueEqual(station(aisle).editFluidCell(0, 1, LAVA_ID, 100),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "and 100 mB of lava");
        aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        Census census = Census.watch(helper, false);
        CraneTankPlanGameTests.JobWatch jobs = CraneTankPlanGameTests.JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    fillWater(helper, aisle, census, BAY_MB);
                    helper.assertValueEqual(CraneTankPlanGameTests.bayAt(helper, aisle, LAVA_BAY_RACK)
                            .fill(new FluidStack(Fluids.LAVA, BAY_MB), false), BAY_MB, "lava in its bay");
                })
                .thenWaitUntil(() -> {
                    indexed(helper, aisle, BAY_MB);
                    helper.assertValueEqual(aisle.controller().availableFluid(LAVA), (long) BAY_MB, "lava indexed");
                })
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                    ProductionOrder<ItemKey, RackPosition> order = CraneTankPlanGameTests.onlyOrder(helper, aisle);
                    helper.assertValueEqual(order.lines().stream().filter(SupplyLine::isTank).count(), 2L,
                            "two tank lines");
                })
                .thenWaitUntil(() -> helper.assertTrue(CraneTankPlanGameTests.onlyOrder(helper, aisle).lines().stream()
                        .filter(SupplyLine::isTank).allMatch(SupplyLine::isComplete), "both lines are complete"))
                .thenExecute(() -> {
                    List<TransportJob<ItemKey, RackPosition>> pours = jobs.pours();
                    helper.assertValueEqual(pours.size(), 2, "two pour trips: " + pours);
                    helper.assertValueEqual(Set.of(pours.get(0).plannedAmount(), pours.get(1).plannedAmount()),
                            Set.of(TRIP_MB, 300), "750 mB of water and 300 mB of lava");
                    FluidStack first = station(aisle).tank().compartment(0);
                    FluidStack second = station(aisle).tank().compartment(1);
                    Set<String> seen = new HashSet<>();
                    for (FluidStack compartment : List.of(first, second))
                        seen.add(FluidKey.of(compartment) + "=" + compartment.getAmount());
                    helper.assertValueEqual(seen, Set.of(WATER + "=" + TRIP_MB, LAVA + "=300"),
                            "one compartment per fluid: " + first + ", " + second);
                })
                .thenSucceed();
    }

    /** An idle crane whose tank holds fluid keeps its aisle: the wrench may not turn it until the tank is empty. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fluidinthetankkeepstheaisle(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.dock().canChangeAisleDirection(), "an idle crane with an empty tank may turn");
                    aisle.dock().setTankContent(Optional.of(WATER), 500);
                    helper.assertFalse(aisle.dock().canChangeAisleDirection(), "500 mB in the tank keep the aisle");
                    aisle.dock().setTankContent(Optional.empty(), 0);
                    helper.assertTrue(aisle.dock().canChangeAisleDirection(), "empty again, it may turn");
                })
                .thenSucceed();
    }

    // --- a mixed network -----------------------------------------------------------------------------------------------

    /**
     * Two cranes on one line, only crane 2 with a tank. A bucket line made before the tank was fitted and a tank line
     * made after it are open at once: the bucket line is served by fill trips (either crane), the tank line by pours on
     * crane 2 only, and no line ever gets both kinds of trip. Item and fluid census exact on every tick (a filled bucket
     * counted as the empty bucket it was plus the fluid in it).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void mixednetworkkeepsbucketsforbucketlines(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bayPos = line.rack(3, Side.LEFT);
        helper.setBlock(bayPos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        MultiCraneGameTests.build(helper, line, true);
        MultiCraneGameTests.storage(helper, line, 2, Side.LEFT, DIRT.toStack(64));
        MultiCraneGameTests.storage(helper, line, 4, Side.LEFT, new ItemStack(Items.BUCKET, 16));
        BlockPos bucketStation = line.rack(2, Side.RIGHT);
        BlockPos tankStation = line.rack(10, Side.RIGHT);
        for (BlockPos station : List.of(bucketStation, tankStation))
            helper.setBlock(station, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                    .setValue(WarehouseProductionBlock.FACING, Direction.NORTH));
        BlockPos output = line.rack(4, Side.RIGHT);
        MultiCraneGameTests.output(helper, output, Side.RIGHT);
        MultiCraneGameTests.input(helper, line.rack(5, Side.RIGHT), Side.RIGHT);
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        StackerCraneBlockEntity tankless = MultiCraneGameTests.crane(helper, line.dock());
        StackerCraneBlockEntity tanked = MultiCraneGameTests.crane(helper, line.memberDock());
        Census census = Census.watch(helper, true);
        Map<UUID, Set<JobType>> byLine = new HashMap<>();
        helper.onEachTick(() -> {
            for (StackerCraneBlockEntity crane : List.of(tankless, tanked))
                crane.currentJob().ifPresent(job -> {
                    if (job.type() == JobType.POUR)
                        helper.assertTrue(crane == tanked, "only the tank crane pours");
                    job.requestId().ifPresent(id -> byLine.computeIfAbsent(id, key -> EnumSet.noneOf(JobType.class))
                            .add(job.type()));
                });
            for (Set<JobType> types : byLine.values())
                helper.assertFalse(types.contains(JobType.FILL) && types.contains(JobType.POUR),
                        "no line gets both a fill and a pour: " + byLine);
        });
        AtomicReference<UUID> bucketLine = new AtomicReference<>();
        AtomicReference<UUID> tankLine = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    CraneTankPlanGameTests.setMudPattern(helper, MultiCraneGameTests.productionAt(helper, bucketStation));
                    CraneTankPlanGameTests.pattern(helper, MultiCraneGameTests.productionAt(helper, tankStation), 0,
                            ItemKey.of(Items.CLAY_BALL), WATER_ID, 250);
                    CraneTankPlanGameTests.fill(helper, CraneTankPlanGameTests.bayEntity(helper, bayPos), Fluids.WATER,
                            BAY_MB);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.controller(helper, line)
                        .availableFluid(WATER), (long) BAY_MB, "indexed"))
                .thenExecute(() -> {
                    census.start();
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    helper.assertTrue(controller.request(helper.absolutePos(output), MUD, 3).isAccepted(),
                            "the mud order is accepted");
                    SupplyLine<ItemKey> water = CraneTankPlanGameTests.fluidLine(helper,
                            controller.productionOrders().getFirst());
                    helper.assertValueEqual(water.route(), FluidRoute.BUCKET, "made without a tank crane: buckets");
                    bucketLine.set(water.id());
                    tanked.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    census.item(ItemKey.of(tanked.fluidTankItem()), 1);
                    helper.assertTrue(tanked.hasTank(), "crane 2 has a tank now");
                    helper.assertTrue(controller.request(helper.absolutePos(output), ItemKey.of(Items.CLAY_BALL), 3)
                            .isAccepted(), "the clay order is accepted");
                    ProductionOrder<ItemKey, RackPosition> clay = controller.productionOrders().stream()
                            .filter(order -> order.result().equals(ItemKey.of(Items.CLAY_BALL))).findFirst()
                            .orElseThrow();
                    SupplyLine<ItemKey> tank = CraneTankPlanGameTests.fluidLine(helper, clay);
                    helper.assertValueEqual(tank.route(), FluidRoute.TANK, "made with a tank crane: a tank line");
                    tankLine.set(tank.id());
                })
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    for (ProductionOrder<ItemKey, RackPosition> order : controller.productionOrders())
                        for (SupplyLine<ItemKey> supply : order.lines())
                            if (supply.isFluid())
                                helper.assertTrue(supply.isComplete(), "every fluid line is served: " + supply);
                })
                .thenExecute(() -> {
                    helper.assertTrue(byLine.getOrDefault(bucketLine.get(), Set.of()).contains(JobType.FILL),
                            "the bucket line was served by a fill trip: " + byLine);
                    helper.assertTrue(byLine.getOrDefault(tankLine.get(), Set.of()).equals(EnumSet.of(JobType.POUR)),
                            "the tank line only by pours: " + byLine);
                    helper.assertValueEqual(MultiCraneGameTests.productionAt(helper, tankStation).residue(WATER),
                            (long) TRIP_MB, "750 mB at the tank station");
                })
                .thenSucceed();
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    /** What the trip-ending tests share: the crane carries 750 mB, {@code end} ends the trip, the water goes back. */
    private static void pumpedBack(GameTestHelper helper, java.util.function.BiConsumer<AisleFixture, Census> end) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> end.accept(aisle, census))
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty again");
                    helper.assertFalse(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR).isPresent(),
                            "and the pour is over");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB, "the bay holds 8000 mB again");
                    helper.assertTrue(aisle.controller().pourLedger().isEmpty(), "nothing is booked");
                })
                .thenSucceed();
    }

    /**
     * What the pattern-edit tests share (issue #70): the crane carries 750 mB, its motor stops, {@code edit} changes the
     * station's patterns so the order's pattern no longer names the water; the order stays open through the grace period
     * ({@link WarehouseControllerBlockEntity#PATTERN_FLUID_GRACE_TICKS}) and ends after it, then the motor runs again and
     * the crane pumps the water back into the bay.
     */
    private static void patternEditPumpsItBack(GameTestHelper helper,
            java.util.function.BiConsumer<AisleFixture, WarehouseProductionBlockEntity> edit) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        Census census = Census.watch(helper, false);
        long[] edited = new long[1];
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenExecute(() -> fillWater(helper, aisle, census, BAY_MB))
                .thenWaitUntil(() -> indexed(helper, aisle, BAY_MB))
                .thenExecute(() -> {
                    census.start();
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, TRIP_MB))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(0);
                    edit.accept(aisle, station(aisle));
                    edited[0] = helper.getTick();
                    helper.assertTrue(CraneTankPlanGameTests.onlyOrder(helper, aisle).isOpen(),
                            "the edit itself ends nothing");
                })
                .thenWaitUntil(() -> helper.assertFalse(CraneTankPlanGameTests.onlyOrder(helper, aisle).isOpen(),
                        "the order has ended"))
                .thenExecute(() -> {
                    helper.assertTrue(helper.getTick() - edited[0]
                            >= WarehouseControllerBlockEntity.PATTERN_FLUID_GRACE_TICKS, "not before the grace period: "
                            + (helper.getTick() - edited[0]) + " ticks");
                    aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty again");
                    helper.assertFalse(aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR).isPresent(),
                            "and the pour is over");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), BAY_MB, "the bay holds 8000 mB again");
                    helper.assertTrue(aisle.controller().pourLedger().isEmpty(), "nothing is booked");
                })
                .thenSucceed();
    }

    /**
     * The item census and the fluid census of the test, asserted on every tick once {@link #start()} took them. With
     * {@code mergeBuckets} a water bucket counts as the empty bucket it was (its water is in the fluid census).
     */
    private static final class Census {
        private final GameTestHelper helper;
        private final boolean mergeBuckets;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;

        private Census(GameTestHelper helper, boolean mergeBuckets) {
            this.helper = helper;
            this.mergeBuckets = mergeBuckets;
        }

        static Census watch(GameTestHelper helper, boolean mergeBuckets) {
            Census census = new Census(helper, mergeBuckets);
            helper.onEachTick(() -> {
                if (census.items != null)
                    census.check();
            });
            return census;
        }

        void start() {
            Map<ItemKey, Long> actual = ItemCensus.take(helper);
            fluid = FluidCensus.take(helper, actual);
            items = normalised(actual);
        }

        void fluid(FluidKey key, long delta) {
            if (fluid != null)
                FluidCensus.change(fluid, key, delta);
        }

        void item(ItemKey key, long delta) {
            if (items != null)
                ItemCensus.change(items, key, delta);
        }

        private void check() {
            Map<ItemKey, Long> actualItems = ItemCensus.take(helper);
            Map<FluidKey, Long> actualFluid = FluidCensus.take(helper, actualItems);
            Map<ItemKey, Long> merged = normalised(actualItems);
            if (!merged.equals(items) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(merged) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }

        private Map<ItemKey, Long> normalised(Map<ItemKey, Long> actual) {
            Map<ItemKey, Long> copy = new HashMap<>(actual);
            long filled = copy.getOrDefault(WATER_BUCKET, 0L);
            if (mergeBuckets && filled > 0) {
                ItemCensus.change(copy, WATER_BUCKET, -filled);
                ItemCensus.change(copy, BUCKET, filled);
            }
            return copy;
        }
    }

    private static void fillWater(GameTestHelper helper, AisleFixture aisle, Census census, int amount) {
        CraneTankPlanGameTests.fill(helper, bay(helper, aisle), Fluids.WATER, amount);
        census.fluid(WATER, amount);
    }

    private static void indexed(GameTestHelper helper, AisleFixture aisle, long millibuckets) {
        helper.assertValueEqual(aisle.controller().availableFluid(WATER), millibuckets, "the water is indexed");
    }

    /** The crane has pumped: it carries {@code millibuckets} of water on its way to the station. */
    private static void carrying(GameTestHelper helper, AisleFixture aisle, int millibuckets) {
        StackerCraneBlockEntity dock = aisle.dock();
        helper.assertTrue(dock.currentJob().filter(job -> job.type() == JobType.POUR && job.picked()
                && job.heldAmount() == millibuckets).isPresent()
                && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET, "the crane carries " + millibuckets
                + " mB to the station: " + dock.currentJob() + " " + dock.craneState().phase());
        helper.assertValueEqual(dock.tank().fluid(), Optional.of(WATER), "water in the tank");
        helper.assertValueEqual(dock.tank().millibuckets(), millibuckets, "exactly what the job holds");
    }

    /** No pour of the water line is planned or held any more: nothing reserved at the bay, inbound or in flight. */
    private static void nothingInFlight(GameTestHelper helper, AisleFixture aisle) {
        PourLedger<ItemKey, FluidKey, RackPosition> ledger = aisle.controller().pourLedger();
        helper.assertValueEqual(ledger.reservedAtBay(BAY_RACK), 0L, "nothing is reserved at the bay");
        helper.assertValueEqual(ledger.inboundAt(STATION_RACK, WATER), 0L, "nothing is inbound to the station");
        helper.assertValueEqual(ledger.inFlight(waterLine(helper, aisle).id()), 0L, "nothing is in flight");
    }

    private static void removeTank(AisleFixture aisle, Census census) {
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), -1);
        aisle.dock().setFluidTankItem(ItemStack.EMPTY);
    }

    private static void fitTank(AisleFixture aisle, Census census) {
        aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
    }

    private static void placeBay(GameTestHelper helper, AisleFixture aisle, RackPosition rack) {
        helper.setBlock(aisle.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, aisle.sideDirection(rack)));
    }

    private static FluidBayBlockEntity bay(GameTestHelper helper, AisleFixture aisle) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, BAY_RACK);
    }

    private static WarehouseProductionBlockEntity station(AisleFixture aisle) {
        return aisle.productionAt(STATION_RACK);
    }

    private static SupplyLine<ItemKey> waterLine(GameTestHelper helper, AisleFixture aisle) {
        return CraneTankPlanGameTests.onlyOrder(helper, aisle).lines().stream()
                .filter(line -> line.fluid().equals(Optional.of(WATER_ID))).findFirst()
                .orElseThrow(() -> new IllegalStateException("no water line"));
    }

    private static int extract(IItemHandler handler, ItemKey key) {
        int taken = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++)
            if (key.matches(handler.getStackInSlot(slot)))
                taken += handler.extractItem(slot, 64, false).getCount();
        return taken;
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
}
