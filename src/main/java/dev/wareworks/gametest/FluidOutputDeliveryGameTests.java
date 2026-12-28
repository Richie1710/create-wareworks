package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import com.simibubi.create.foundation.blockEntity.behaviour.ValueSettingsBehaviour.ValueSettings;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidOutputBlockEntity;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.core.warehouse.LocationRecord;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the <b>fluid output delivery</b> (issue #77, ADR-094, Task 6): each redstone pulse of a fluid output is a
 * {@code TANK_DELIVER} trip of exactly the ordered millibuckets from a Fluid Bay into the output's released tank, whose
 * request is the output's demand id. The pulses are owed in the pour ledger (also without any production), a stock
 * keeper's reserve holds an output back like any other automation, a "warehouse full" back-off does not hide it, a crane
 * whose output no longer wants its fluid pours it back into a bay instead of waiting, and the output says why its pulses
 * wait. Every test watches the item census and the fluid census on every tick ({@link Census}).
 * <p>
 * Layout ({@code aisle_16x10x7}, aisle along +X at z = 3, six rails): the output at rack 3 level 1 on the right; a copper
 * bay at 1 on the left (a far one at 5 for the frozen-crane test); a production station at 0, an input at 1, a stock
 * keeper at 4 and a terminal at 5 on the right; a bucket chest at 2 and full cobblestone chests at 0 and 4 on the left
 * where a test needs them.
 * <p>
 * A GameTest cannot unload its own area. The two "unloaded" tests therefore stand in for it: the crane by replacing its
 * block entity with a copy saved before the filter changed (so the cancel never reached it), the output through
 * {@link WarehouseControllerBlockEntity#setFluidOutputUnloadedForTest}. The robustness run covers real unloads.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidOutputDeliveryGameTests {
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    static final int TIMEOUT_TICKS = 2400;
    private static final int CHEST_SLOTS = 27;

    static final RackPosition OUTPUT = new RackPosition(3, 1, Side.RIGHT);
    private static final RackPosition OUTPUT_B = new RackPosition(2, 1, Side.RIGHT);
    private static final RackPosition STATION = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition INPUT = new RackPosition(1, 0, Side.RIGHT);
    static final RackPosition KEEPER = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition TERMINAL = new RackPosition(5, 0, Side.RIGHT);
    private static final RackPosition FULL_A = new RackPosition(0, 0, Side.LEFT);
    static final RackPosition BAY = new RackPosition(1, 0, Side.LEFT);
    private static final RackPosition BUCKETS = new RackPosition(2, 0, Side.LEFT);
    private static final RackPosition FULL_B = new RackPosition(4, 0, Side.LEFT);
    static final RackPosition FAR_BAY = new RackPosition(5, 0, Side.LEFT);

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final ItemKey COBBLE = ItemKey.of(Items.COBBLESTONE);
    private static final ItemKey IRON = ItemKey.of(Items.IRON_INGOT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final String WATER_ID = "minecraft:water";

    private FluidOutputDeliveryGameTests() {
    }

    // --- the trip -----------------------------------------------------------------------------------------------------

    /**
     * One pulse: one {@code TANK_DELIVER} of 1000 mB whose request is the output's demand id. The bay loses 1000, the
     * released tank gets 1000, nothing is pending, and {@code availableFluid} reads 7000 while the trip is under way.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseDeliversExactlyTheAmount(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        AtomicBoolean sawPlanned = new AtomicBoolean();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> aisle.dock().currentJob()
                .filter(job -> job.type() == JobType.TANK_DELIVER && !job.picked()).ifPresent(job -> {
                    helper.assertValueEqual(controller.availableFluid(WATER), 7000L, "7000 mB left while planned");
                    sawPlanned.set(true);
                })));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "one bucket pending");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    TransportJob<ItemKey, RackPosition> job = delivers.all().getFirst();
                    helper.assertValueEqual(job.plannedAmount(), 1000, "of 1000 mB");
                    helper.assertValueEqual(job.requestId(), Optional.of(output.demandId()), "for the demand id");
                    helper.assertValueEqual(job.key(), WATER_BUCKET, "named by the water bucket");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "the bay lost 1000");
                    helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
                    helper.assertTrue(sawPlanned.get(), "the planned trip was seen");
                    helper.assertValueEqual(aisle.controller().availableFluid(WATER), 7000L, "7000 mB left");
                })
                .thenSucceed();
    }

    /** Amount 250 mB, two pulses: 500 mB delivered in all, in one or two trips, with no rounding to buckets. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void amountBelowABucket(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    output.amountBehaviour().setValueSettings(null, new ValueSettings(1, 10), false);
                    helper.assertValueEqual(output.amountMb(), 250, "250 mB per pulse");
                    census.start();
                    pulse(aisle);
                    pulse(aisle);
                    helper.assertValueEqual(output.pendingMb(), 500, "two pulses, 500 mB");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 500))
                .thenExecuteAfter(40, () -> {
                    int total = 0;
                    for (TransportJob<ItemKey, RackPosition> job : delivers.all()) {
                        helper.assertTrue(job.plannedAmount() == 250 || job.plannedAmount() == 500,
                                "a trip of 250 or 500 mB: " + job);
                        total += job.plannedAmount();
                    }
                    helper.assertValueEqual(total, 500, "500 mB in all: " + delivers.all());
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7500, "the bay lost 500");
                    helper.assertValueEqual(output(aisle).released().millibuckets(), 500, "released 500");
                })
                .thenSucceed();
    }

    /**
     * An explicit race: the released tank is filled to 3500 mB while the crane carries 1000. The crane pours 500 and
     * waits with its request attached, no second trip is planned, and once the pipes drew 1000 it pours the rest.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fullReleasedTankMakesTheCraneWait(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        AtomicReference<UUID> demand = new AtomicReference<>();
        waitAtAFullOutput(helper, aisle, census, demand)
                .thenExecuteAfter(60, () -> {
                    helper.assertValueEqual(delivers.count(), 1, "no second trip while it waits: " + delivers.all());
                    // Waiting includes the crane's own retries of the pour (it extends and tries again).
                    helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_DELIVER
                            && job.heldAmount() == 500).isPresent(), "still holding 500 mB for the output: "
                                    + aisle.dock().currentJob());
                    IFluidHandler back = aisle.controller().getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                            aisle.absoluteRackPos(OUTPUT), Direction.UP);
                    helper.assertTrue(back != null, "a pipe face");
                    helper.assertValueEqual(back.drain(new FluidStack(Fluids.WATER, 1000), FluidAction.EXECUTE)
                            .getAmount(), 1000, "the pipes draw 1000 mB");
                    census.fluid(WATER, -1000);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                })
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(output.released().millibuckets(), 3500, "4000 - 1000 + 500");
                    helper.assertValueEqual(delivers.count(), 1, "one trip in all");
                })
                .thenSucceed();
    }

    /**
     * As above up to the wait; then the filter changes, and the waiting crane pours its 500 mB back into the bay. The
     * released tank's 4000 mB of water are no longer wanted either: a reclaim takes them back too (Task 7).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void waitingCraneReroutesWhenTheDemandEnds(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicReference<UUID> demand = new AtomicReference<>();
        waitAtAFullOutput(helper, aisle, census, demand)
                .thenExecute(() -> {
                    output(aisle).filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                    helper.assertFalse(aisle.controller().hasOpenJobOwner(demand.get()), "the old demand is over");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 11500,
                            "the 500 mB and the released 4000 came back");
                })
                .thenExecute(() -> helper.assertTrue(output(aisle).released().isEmpty(),
                        "the released water was reclaimed"))
                .thenSucceed();
    }

    /**
     * The crane carries 1000 mB to the output when the filter is changed to lava and back to water: the output wants
     * water again, but under a new demand id. The crane stands in for one that was unloaded while that happened: its
     * block entity is replaced by a copy saved before, which never heard the cancel. It arrives, the output refuses the
     * old demand, and the crane pours everything back into the bay; it never waits.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void unloadedCraneReroutesAfterAFilterChange(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicBoolean swapped = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (swapped.get())
                helper.assertFalse(aisle.dock().craneState().phase() == CranePhase.WAITING_FOR_TARGET,
                        "the crane waits for a demand that is over");
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    CompoundTag saved = dock.saveWithFullMetadata(helper.getLevel().registryAccess());
                    FluidOutputBlockEntity output = output(aisle);
                    UUID old = output.demandId();
                    output.filterBehaviour().setFilter(new ItemStack(Items.LAVA_BUCKET));
                    output.filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
                    helper.assertFalse(output.demandId().equals(old), "a new demand id");
                    helper.assertValueEqual(output.pendingMb(), 0, "the old pulses are dropped");
                    StackerCraneBlockEntity copy = loadCopy(helper, dock, saved, StackerCraneBlockEntity.class);
                    helper.getLevel().setBlockEntity(copy);
                    helper.assertTrue(aisle.dock() == copy, "the crane is replaced");
                    helper.assertValueEqual(copy.currentJob().map(TransportJob::id), Optional.of(job.id()),
                            "with its old job");
                    helper.assertValueEqual(copy.currentJob().flatMap(TransportJob::requestId), Optional.of(old),
                            "for the old demand");
                    swapped.set(true);
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000, "all of it came back");
                })
                .thenExecute(() -> helper.assertTrue(output(aisle).released().isEmpty(), "nothing was poured"))
                .thenSucceed();
    }

    /**
     * An unpicked delivery of 1000 mB from a bay of 1500 while the output is unloaded (the crane stopped): the output
     * gives no ledger line, but the bay still holds the 1000 for the trip, so only 500 mB are left to plan with and a
     * water-bucket fill waits. Loaded again, the line is back and the trip delivers.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void deliveryToAnUnloadedOutputStaysReserved(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, FAR_BAY);
        aisle.storage(BUCKETS, new ItemStack(Items.BUCKET, 16));
        aisle.terminal(TERMINAL);
        Census census = Census.watch(helper);
        AtomicBoolean stopAtTheJob = new AtomicBoolean();
        AtomicBoolean sawFill = new AtomicBoolean();
        helper.onEachTick(() -> aisle.dock().currentJob().ifPresent(job -> {
            if (job.type() == JobType.FILL)
                sawFill.set(true);
            if (stopAtTheJob.get() && job.type() == JobType.TANK_DELIVER && !job.picked()) {
                aisle.motor().generatedSpeed.setValue(0);
                stopAtTheJob.set(false);
            }
        }));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, FAR_BAY, 1500))
                .thenWaitUntil(() -> indexed(helper, aisle, 1500))
                .thenExecute(() -> {
                    census.start();
                    stopAtTheJob.set(true);
                    pulse(aisle);
                })
                .thenWaitUntil(() -> {
                    helper.assertFalse(stopAtTheJob.get(), "the delivery is planned");
                    helper.assertTrue(aisle.dock().currentSpeeds().isStopped(), "and the crane stopped");
                })
                .thenExecuteAfter(10, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_DELIVER
                            && !job.picked()).isPresent(), "the delivery has not pumped: " + aisle.dock().currentJob());
                    controller.setFluidOutputUnloadedForTest(OUTPUT, true);
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 0L, "the output owes no line");
                    helper.assertValueEqual(controller.pourLedger().reservedAtBay(FAR_BAY), 1000L,
                            "but the bay still holds the trip's 1000 mB");
                    helper.assertValueEqual(controller.tankBayFluid(WATER), 500L, "500 mB are left to plan with");
                    controller.requestFillContainers(aisle.absoluteRackPos(TERMINAL), WATER_BUCKET, 1,
                            RequestQueue.NO_AMOUNT_LIMIT, StockAccess.PLAYER);
                })
                .thenExecuteAfter(40, () -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(controller.pourLedger().reservedAtBay(FAR_BAY), 1000L, "still reserved");
                    helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type() == JobType.TANK_DELIVER)
                            .isPresent(), "the crane keeps its delivery");
                    controller.setFluidOutputUnloadedForTest(OUTPUT, false);
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 1000L, "the line is back");
                    aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(100, () -> {
                    helper.assertValueEqual(bayAt(helper, aisle, FAR_BAY).millibuckets(), 500, "500 mB stay");
                    helper.assertFalse(sawFill.get(), "no bucket was filled from the delivery's water");
                    helper.assertValueEqual(aisle.stationCount(TERMINAL, WATER_BUCKET), 0L, "no water bucket");
                })
                .thenSucceed();
    }

    // --- the ledgers and stock rules ----------------------------------------------------------------------------------

    /**
     * No production order at all: one pulse puts the output's line into the pour ledger at once, so
     * {@code availableFluid} drops by 1000 before any trip is planned.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void outputWithoutProductionIsInTheLedger(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertTrue(controller.productionOrders().isEmpty(), "no production");
                    census.start();
                    pulse(aisle);
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no trip yet");
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 1000L, "the output owes 1000");
                    helper.assertValueEqual(controller.availableFluid(WATER), 7000L, "available drops by 1000");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().pourLedger().owedFluid(WATER), 0L,
                        "nothing owed after the delivery"))
                .thenSucceed();
    }

    /** An empty bay: the pulse waits with {@code NOT_IN_STOCK} (also in the goggles) and no job; stored water comes. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void notInStockWaits(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                        Optional.of(NoJobReason.NOT_IN_STOCK), "the output waits for stock"))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job");
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().waiting(), Optional.of(NoJobReason.NOT_IN_STOCK),
                            "its goggles say so");
                    fillBay(helper, aisle, BAY, 2000);
                    census.fluid(WATER, 2000);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT), Optional.empty(),
                            "nothing waits");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 1000, "1000 mB stay");
                })
                .thenSucceed();
    }

    /**
     * Two water outputs, 1000 mB pending each, only 1000 mB in the bay: they must not wait for each other. The output
     * ranked first in {@code fluidOutputStations()} gets all 1000 mB, the other waits with {@code NOT_IN_STOCK} and
     * gets nothing.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void twoOutputsShareTooLittleStock(GameTestHelper helper) {
        twoOutputsShare(helper, 1000);
    }

    /** As {@link #twoOutputsShareTooLittleStock} with 1500 mB: the first output gets 1000, the second 500 and waits. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void twoOutputsShareAStockAndAHalf(GameTestHelper helper) {
        twoOutputsShare(helper, 1500);
    }

    private static void twoOutputsShare(GameTestHelper helper, int stockMb) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.fluidOutput(OUTPUT_B);
        aisle.fluidOutputAt(OUTPUT_B).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        Census census = Census.watch(helper);
        int second = stockMb - 1000;
        helper.startSequence()
                .thenWaitUntil(() -> {
                    CraneTankPlanGameTests.ready(helper, aisle);
                    helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 2, "both outputs joined");
                })
                .thenExecute(() -> fillBay(helper, aisle, BAY, stockMb))
                .thenWaitUntil(() -> indexed(helper, aisle, stockMb))
                .thenExecute(() -> {
                    census.start();
                    aisle.fluidOutputAt(OUTPUT).onRedstoneChanged(true);
                    aisle.fluidOutputAt(OUTPUT_B).onRedstoneChanged(true);
                })
                .thenWaitUntil(() -> {
                    List<LocationRecord> ranked = aisle.controller().fluidOutputStations();
                    FluidOutputBlockEntity first = aisle.fluidOutputAt(ranked.get(0).position());
                    FluidOutputBlockEntity last = aisle.fluidOutputAt(ranked.get(1).position());
                    helper.assertValueEqual(first.released().millibuckets(), 1000, "the first output got 1000 mB");
                    helper.assertValueEqual(last.released().millibuckets(), second,
                            "the second output got " + second + " mB");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                })
                .thenExecuteAfter(100, () -> {
                    List<LocationRecord> ranked = aisle.controller().fluidOutputStations();
                    RackPosition firstRack = ranked.get(0).position();
                    RackPosition lastRack = ranked.get(1).position();
                    FluidOutputBlockEntity first = aisle.fluidOutputAt(firstRack);
                    FluidOutputBlockEntity last = aisle.fluidOutputAt(lastRack);
                    helper.assertValueEqual(first.released().millibuckets(), 1000, "still 1000 mB in the first");
                    helper.assertValueEqual(first.pendingMb(), 0, "the first output waits for nothing");
                    helper.assertValueEqual(last.released().millibuckets(), second, "still " + second + " mB");
                    helper.assertValueEqual(last.pendingMb(), 1000 - second, "the rest of the second is pending");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 0, "the bay is empty");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no trip without stock");
                    helper.assertValueEqual(aisle.controller().outputWaitReason(firstRack), Optional.empty(),
                            "the first output waits for nothing");
                    helper.assertValueEqual(aisle.controller().outputWaitReason(lastRack),
                            Optional.of(NoJobReason.NOT_IN_STOCK), "the second output waits for stock");
                    helper.assertFalse(aisle.controller().hasFluidOutputWork(), "nothing a crane could do");
                })
                .thenSucceed();
    }

    /** 1000 mB in stock, a reserve of 400: a pulse of 1000 gets exactly 600 and the rest waits with NOT_IN_STOCK. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void keeperReserveHoldsBackTheOutput(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.stockKeeper(KEEPER);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 1000);
                    WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, WATER_BUCKET, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_RESERVE, null, 400L);
                })
                .thenWaitUntil(() -> {
                    indexed(helper, aisle, 1000);
                    helper.assertValueEqual(aisle.controller().availableFluidTo(StockAccess.AUTOMATION, WATER), 600L,
                            "600 mB left to automation");
                })
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 600))
                .thenExecuteAfter(100, () -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(output.released().millibuckets(), 600, "exactly 600 mB");
                    helper.assertValueEqual(output.pendingMb(), 400, "400 mB still pending");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 400, "the reserve stays");
                    int total = delivers.all().stream().mapToInt(TransportJob::plannedAmount).sum();
                    helper.assertValueEqual(total, 600, "600 mB planned in all: " + delivers.all());
                    helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                            Optional.of(NoJobReason.NOT_IN_STOCK), "the rest waits for stock");
                })
                .thenSucceed();
    }

    /** All item storage full and iron waiting in the input: the controller backs off, yet a pulse is served in time. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void backOffDoesNotHideDeliveries(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.storage(FULL_A, fullChest());
        aisle.storage(FULL_B, fullChest());
        aisle.input(INPUT);
        Census census = Census.watch(helper);
        AtomicLong pulsed = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> {
                    indexed(helper, aisle, 8000);
                    helper.assertValueEqual(aisle.controller().countOf(COBBLE), 2L * CHEST_SLOTS * 64, "indexed");
                })
                .thenExecute(() -> {
                    census.start();
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(INPUT)), IRON.toStack(16));
                    census.item(IRON, 16);
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().isBackingOff(helper.getLevel()
                        .getGameTime()), "the controller backs off"))
                .thenExecute(() -> {
                    pulse(aisle);
                    pulsed.set(helper.getTick());
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> {
                    long waited = helper.getTick() - pulsed.get();
                    helper.assertTrue(waited <= 200, "delivered after " + waited + " ticks");
                    helper.assertValueEqual(aisle.stationCount(INPUT, IRON), 16L, "the iron still waits");
                })
                .thenSucceed();
    }

    /**
     * A bay of 1500 mB, a terminal water-bucket request, a tank line of 750 and a pulse of 1000 at once: on every tick
     * the bay never has more promised than it holds. The bucket comes first, the line gets the 500 left, and the output
     * waits with {@code NOT_IN_STOCK}; it is never delivered fluid the others were promised.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void outputCompetesWithoutDoublePromise(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.storage(BUCKETS, new ItemStack(Items.BUCKET, 16));
        aisle.terminal(TERMINAL);
        aisle.production(STATION);
        CraneTankPlanGameTests.setMudPattern(helper, aisle.productionAt(STATION));
        // The fill turns an empty bucket into a water bucket: the item half counts both as buckets.
        Census census = Census.watch(helper).foldingWaterBuckets();
        Delivers delivers = Delivers.on(helper, aisle::dock);
        List<TransportJob<ItemKey, RackPosition>> pours = new ArrayList<>();
        AtomicBoolean started = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!started.get())
                return;
            WarehouseControllerBlockEntity controller = aisle.controller();
            long promised = controller.pourLedger().reservedAtBay(BAY) + controller.fillLedger().reservedAtBay(BAY);
            long held = bayAt(helper, aisle, BAY).millibuckets();
            helper.assertTrue(promised <= held, "the bay is promised " + promised + " mB but holds " + held);
            aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR)
                    .filter(job -> pours.stream().noneMatch(seen -> seen.id().equals(job.id()))).ifPresent(pours::add);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 1500))
                .thenWaitUntil(() -> indexed(helper, aisle, 1500))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    census.start();
                    helper.assertTrue(controller.requestFillContainers(aisle.absoluteRackPos(TERMINAL), WATER_BUCKET, 1,
                            RequestQueue.NO_AMOUNT_LIMIT, StockAccess.PLAYER).isAccepted(), "a water bucket");
                    helper.assertTrue(controller.addProductionOrderForTest(tankOnlyOrder(STATION, 750)),
                            "a tank line of 750 mB");
                    pulse(aisle);
                    helper.assertValueEqual(controller.availableFluid(WATER), 0L, "nothing left to promise");
                    started.set(true);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(TERMINAL, WATER_BUCKET), 1L,
                        "the bucket is filled and delivered"))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(pours.size(), 1, "the line's pour");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "and the crane is free again");
                })
                .thenExecuteAfter(100, () -> {
                    helper.assertValueEqual(pours.getFirst().plannedAmount(), 500, "the line got the 500 mB left");
                    helper.assertValueEqual(delivers.count(), 0, "the output got nothing: " + delivers.all());
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(output.pendingMb(), 1000, "its pulse waits");
                    helper.assertTrue(output.released().isEmpty(), "with nothing released");
                    helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                            Optional.of(NoJobReason.NOT_IN_STOCK), "for stock");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 0, "the bay is empty");
                })
                .thenSucceed();
    }

    /**
     * A stock tank is fitted into the output (Task 7, carried over from Task 6): the stock refill is a trip of the tank's
     * room for the output's demand id, and it owes nothing in the pour ledger on any tick, so it never makes a terminal
     * fill or a production tank line see less water. The stock ends full, nothing is pending or released.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void stockRefillOwesNothing(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        AtomicBoolean sawRefill = new AtomicBoolean();
        helper.onEachTick(() -> aisle.controllerIfPresent().ifPresent(controller -> aisle.dock().currentJob()
                .filter(job -> job.type() == JobType.TANK_DELIVER).ifPresent(job -> {
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 0L, "a refill owes nothing");
                    helper.assertValueEqual(controller.pourLedger().owedBy(job.requestId().orElseThrow()), 0L,
                            "not even to its own line");
                    sawRefill.set(true);
                })));
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertTrue(output.fitTank(WareworksItems.CRANE_FLUID_TANK.asStack(), null)
                            .consumesAction(), "an empty tank is fitted");
                    census.item(ItemKey.of(output.fittedTankItem()), 1);
                    helper.assertTrue(output.stockFitted(), "the output has a stock tank");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(output(aisle).stock().millibuckets(), 4000, "the stock is full");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                })
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertTrue(sawRefill.get(), "the refill was seen");
                    int total = 0;
                    for (TransportJob<ItemKey, RackPosition> job : delivers.all()) {
                        helper.assertValueEqual(job.requestId(), Optional.of(output.demandId()), "for the demand");
                        total += job.plannedAmount();
                    }
                    helper.assertValueEqual(total, 4000, "4000 mB in all: " + delivers.all());
                    helper.assertValueEqual(output.pendingMb(), 0, "nothing pending");
                    helper.assertTrue(output.released().isEmpty(), "nothing released");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 4000, "the bay lost 4000");
                    helper.assertFalse(aisle.controller().hasFluidOutputWork(), "a full stock is no work");
                })
                .thenSucceed();
    }

    // --- broken, no tank, save and load -------------------------------------------------------------------------------

    /**
     * The output is broken while the crane carries 1000 mB to it: its demand ends, the crane pours the 1000 back into the
     * bay, and only the 300 mB its released tank held are lost (with a log line).
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void outputBrokenMidCarryReroutes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicReference<UUID> demand = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    FluidOutputBlockEntity output = output(aisle);
                    output.released().set(Optional.of(WATER), 300);
                    census.fluid(WATER, 300);
                    demand.set(output.demandId());
                    pulse(aisle);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    aisle.breakBlock(aisle.rackPos(OUTPUT));
                    census.fluid(WATER, -300);
                    helper.assertFalse(aisle.controller().hasOpenJobOwner(demand.get()), "the demand is over");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000, "the 1000 mB came back");
                })
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 0,
                        "the output left the aisle"))
                .thenSucceed();
    }

    /** No crane has a tank: the pulse waits with {@code NO_TANK_CRANE} and gets no job; a tank fitted delivers it. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noTankCraneWaitsWithReason(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, false, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                        Optional.of(NoJobReason.NO_TANK_CRANE), "the output waits for a tank crane"))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job");
                    FluidOutputBlockEntity output = output(aisle);
                    output.onGoggleObserved();
                    helper.assertValueEqual(output.fluidSummary().waiting(), Optional.of(NoJobReason.NO_TANK_CRANE),
                            "its goggles say so");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().outputWaitReason(OUTPUT),
                        Optional.empty(), "the reason is gone"))
                .thenSucceed();
    }

    /**
     * Dock, output and controller saved and loaded while the crane carries 1000 mB: the same job id and mB, the same
     * pending amount and demand id; the reloaded controller learns the demand again, and the bucket is delivered once.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void deliverSurvivesSaveMidTrip(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    pulse(aisle);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    FluidOutputBlockEntity output = output(aisle);
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    UUID demand = output.demandId();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag outputTag = output.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    StackerCraneBlockEntity dockCopy = loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class);
                    helper.assertValueEqual(dockCopy.currentJob().orElse(null), job, "the job reads back");
                    helper.assertValueEqual(dockCopy.tank().millibuckets(), 1000, "with its 1000 mB");
                    FluidOutputBlockEntity outputCopy = loadCopy(helper, output, outputTag,
                            FluidOutputBlockEntity.class);
                    helper.assertValueEqual(outputCopy.pendingMb(), 1000, "the pending bucket reads back");
                    helper.assertValueEqual(outputCopy.demandId(), demand, "and the demand id");
                    level.setBlockEntity(dockCopy);
                    // An unload, not a removal: the old output must not end its demand.
                    output.onChunkUnloaded();
                    level.setBlockEntity(outputCopy);
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && output(aisle) != output
                            && aisle.controller() != controller, "all three replaced");
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().isLiveFluidDemand(output(aisle).demandId()),
                        "the reloaded controller knows the demand"))
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(60, () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one trip: " + delivers.all());
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "delivered once");
                })
                .thenSucceed();
    }

    /**
     * A lever pulse, then output and controller saved and loaded in the same tick, before any crane planned: the pulse is
     * kept, the held lever is no second pulse, and exactly one delivery of 1000 mB follows.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pulseDuringReloadIsKept(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Delivers delivers = Delivers.on(helper, aisle::dock);
        BlockPos lever = aisle.rackPos(OUTPUT).above();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, 8000);
                    helper.setBlock(lever, Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR));
                })
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    helper.pullLever(lever);
                    FluidOutputBlockEntity output = output(aisle);
                    helper.assertValueEqual(output.pendingMb(), 1000, "the lever orders a bucket");
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    CompoundTag outputTag = output.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    output.onChunkUnloaded();
                    level.setBlockEntity(loadCopy(helper, output, outputTag, FluidOutputBlockEntity.class));
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertValueEqual(output(aisle).pendingMb(), 1000, "the pulse is kept");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no crane planned yet");
                })
                .thenWaitUntil(() -> delivered(helper, aisle, 1000))
                .thenExecuteAfter(100, () -> {
                    helper.assertValueEqual(delivers.count(), 1, "one delivery: " + delivers.all());
                    helper.assertValueEqual(output(aisle).pendingMb(), 0, "nothing pending");
                    helper.assertValueEqual(output(aisle).released().millibuckets(), 1000, "one bucket, not two");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 7000, "the bay lost 1000");
                })
                .thenSucceed();
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    /**
     * Up to the wait of {@link #fullReleasedTankMakesTheCraneWait}: a pulse, the crane carries 1000 mB, the test fills
     * the released tank to 3500, the crane pours 500 and waits with its request attached and 500 in flight.
     */
    private static net.minecraft.gametest.framework.GameTestSequence waitAtAFullOutput(GameTestHelper helper,
            AisleFixture aisle, Census census, AtomicReference<UUID> demand) {
        return helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fillBay(helper, aisle, BAY, 8000))
                .thenWaitUntil(() -> indexed(helper, aisle, 8000))
                .thenExecute(() -> {
                    census.start();
                    demand.set(output(aisle).demandId());
                    pulse(aisle);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    output(aisle).released().set(Optional.of(WATER), 3500);
                    census.fluid(WATER, 3500);
                })
                .thenWaitUntil(() -> {
                    StackerCraneBlockEntity dock = aisle.dock();
                    helper.assertValueEqual(dock.craneState().phase(), CranePhase.WAITING_FOR_TARGET, "it waits");
                    helper.assertTrue(dock.currentJob().filter(job -> job.heldAmount() == 500).isPresent(),
                            "with 500 mB left: " + dock.currentJob());
                })
                .thenExecute(() -> {
                    FluidOutputBlockEntity output = output(aisle);
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    helper.assertValueEqual(output.released().millibuckets(), 4000, "the released tank is full");
                    helper.assertValueEqual(output.pendingMb(), 500, "500 mB still pending");
                    helper.assertTrue(controller.hasOpenJobOwner(demand.get()), "the demand is live");
                    helper.assertValueEqual(aisle.dock().currentJob().flatMap(TransportJob::requestId),
                            Optional.of(demand.get()), "the request is still attached");
                    helper.assertValueEqual(controller.pourLedger().inFlight(demand.get()), 500L, "500 mB in flight");
                    helper.assertValueEqual(controller.outputWaitReason(OUTPUT), Optional.empty(),
                            "nothing waits that is not on its way");
                    helper.assertFalse(controller.hasFluidOutputWork(), "a need all on its way is no work");
                });
    }

    /** Every {@code TANK_DELIVER} job the crane held, latest state by id. */
    static final class Delivers {
        private final Map<UUID, TransportJob<ItemKey, RackPosition>> jobs = new LinkedHashMap<>();

        static Delivers on(GameTestHelper helper, Supplier<StackerCraneBlockEntity> crane) {
            Delivers delivers = new Delivers();
            helper.onEachTick(() -> crane.get().currentJob().filter(job -> job.type() == JobType.TANK_DELIVER)
                    .ifPresent(job -> delivers.jobs.put(job.id(), job)));
            return delivers;
        }

        int count() {
            return jobs.size();
        }

        List<TransportJob<ItemKey, RackPosition>> all() {
            return List.copyOf(jobs.values());
        }
    }

    /** The item census and the fluid census, asserted on every tick once {@link #start()} took them. */
    static final class Census {
        private final GameTestHelper helper;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;
        private boolean foldWaterBuckets;

        private Census(GameTestHelper helper) {
            this.helper = helper;
        }

        static Census watch(GameTestHelper helper) {
            Census census = new Census(helper);
            helper.onEachTick(() -> {
                if (census.items != null)
                    census.check();
            });
            return census;
        }

        /** Counts a water bucket as an empty bucket in the item half (the fluid half still counts its water). */
        Census foldingWaterBuckets() {
            foldWaterBuckets = true;
            return this;
        }

        void start() {
            items = ItemCensus.take(helper);
            fluid = FluidCensus.take(helper, items);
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
            if (!folded(actualItems).equals(folded(items)) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(actualItems) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }

        private Map<ItemKey, Long> folded(Map<ItemKey, Long> census) {
            if (!foldWaterBuckets)
                return census;
            Map<ItemKey, Long> folded = new java.util.HashMap<>(census);
            Long filled = folded.remove(WATER_BUCKET);
            if (filled != null)
                folded.merge(ItemKey.of(Items.BUCKET), filled, Long::sum);
            return folded;
        }
    }

    /** A warehouse with a tank crane (or not), copper bays at {@code bays} and a water output at {@link #OUTPUT}. */
    static AisleFixture warehouse(GameTestHelper helper, boolean tank, RackPosition... bays) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        for (RackPosition bay : bays)
            helper.setBlock(aisle.rackPos(bay), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, aisle.sideDirection(bay)));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
        aisle.fluidOutput(OUTPUT);
        aisle.fluidOutputAt(OUTPUT).filterBehaviour().setFilter(new ItemStack(Items.WATER_BUCKET));
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    static void ready(GameTestHelper helper, AisleFixture aisle) {
        CraneTankPlanGameTests.ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().fluidOutputStations().size(), 1, "the output joined");
        helper.assertTrue(aisle.controller().isLiveFluidDemand(output(aisle).demandId()), "its demand is live");
    }

    static void indexed(GameTestHelper helper, AisleFixture aisle, long mb) {
        helper.assertValueEqual(aisle.controller().availableFluid(WATER), mb, "the water is indexed");
    }

    static FluidOutputBlockEntity output(AisleFixture aisle) {
        return aisle.fluidOutputAt(OUTPUT);
    }

    /** One rising redstone edge on the output. */
    static void pulse(AisleFixture aisle) {
        output(aisle).onRedstoneChanged(true);
    }

    static FluidBayBlockEntity bayAt(GameTestHelper helper, AisleFixture aisle, RackPosition rack) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, rack);
    }

    static void fillBay(GameTestHelper helper, AisleFixture aisle, RackPosition rack, int mb) {
        CraneTankPlanGameTests.fill(helper, bayAt(helper, aisle, rack), Fluids.WATER, mb);
    }

    /** The crane has pumped: it carries {@code mb} of water on a delivery to the output. */
    static void carrying(GameTestHelper helper, AisleFixture aisle, int mb) {
        StackerCraneBlockEntity dock = aisle.dock();
        helper.assertTrue(dock.currentJob().filter(job -> job.type() == JobType.TANK_DELIVER && job.picked()
                && job.heldAmount() == mb).isPresent() && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET,
                "the crane carries " + mb + " mB to the output: " + dock.currentJob() + " "
                        + dock.craneState().phase());
    }

    /** The released tank holds {@code mb}, nothing is pending and the crane is idle with an empty tank. */
    static void delivered(GameTestHelper helper, AisleFixture aisle, int mb) {
        FluidOutputBlockEntity output = output(aisle);
        helper.assertValueEqual(output.released().millibuckets(), mb, "the released tank holds " + mb);
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
    }

    private static ItemStack[] fullChest() {
        ItemStack[] stacks = new ItemStack[CHEST_SLOTS];
        for (int slot = 0; slot < CHEST_SLOTS; slot++)
            stacks[slot] = COBBLE.toStack(64);
        return stacks;
    }

    /** A mud order made by hand whose only line is a tank line of {@code mb} of water. */
    private static ProductionOrder<ItemKey, RackPosition> tankOnlyOrder(RackPosition station, int mb) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), WATER_BUCKET, mb, 0,
                Optional.empty(), Optional.of(WATER_ID), FluidRoute.TANK));
        return new ProductionOrder<>(UUID.randomUUID(), station, MUD, Math.max(1, mb / 250), lines,
                ProductionOrderState.WAITING_FOR_INGREDIENTS, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L,
                false, Optional.empty(), Optional.empty(), 0);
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
