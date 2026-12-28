package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.AllItems;
import com.simibubi.create.content.fluids.tank.CreativeFluidTankBlockEntity;
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlock;
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity;
import com.simibubi.create.content.kinetics.simpleRelays.CogWheelBlock;

import dev.wareworks.Wareworks;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.FluidIntakeBlock;
import dev.wareworks.content.station.FluidIntakeBlockEntity;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseStockKeeperBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.IntakeTrip;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.registry.WareworksBlockEntityTypes;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * GameTests of the <b>intake collect trip</b> (issue #77, ADR-094, Task 4): a crane with a Crane Fluid Tank pumps a
 * fluid intake's buffer empty into a Fluid Bay, only when the planner has nothing else for it, never two cranes at one
 * intake, never past a stock keeper's maximum, and with the intake's own wait reason when it cannot. Every test that
 * moves no endless fluid watches the item census and the fluid census on every tick ({@link Census}).
 * <p>
 * Layout ({@code aisle_16x10x7}, aisle along +X at z = 3, six rails): right plane an item input at 0, an output at 1, a
 * second intake at 2, the intake at 4 and a stock keeper at 5; left plane fluid bays at 1 and 3 and a dirt chest at 5.
 * A Create pump line on the intake stands on top of it (pump, pipe, tank going up) or, for lava, beside it to the east.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class FluidIntakeCollectGameTests {
    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    private static final int TIMEOUT_TICKS = 2400;
    private static final int PUMP_RPM = 256;
    /** {@code CraneDispatch.TANK_RETURN_RETRY_TICKS}: how long an intake no bay takes waits before it is asked again. */
    private static final int RETRY_TICKS = 100;

    private static final RackPosition ITEM_INPUT = new RackPosition(0, 0, Side.RIGHT);
    private static final RackPosition OUTPUT = new RackPosition(1, 0, Side.RIGHT);
    private static final RackPosition SECOND_INTAKE = new RackPosition(2, 0, Side.RIGHT);
    private static final RackPosition INTAKE = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition KEEPER = new RackPosition(5, 0, Side.RIGHT);
    private static final RackPosition BAY = new RackPosition(1, 0, Side.LEFT);
    private static final RackPosition SECOND_BAY = new RackPosition(3, 0, Side.LEFT);
    private static final RackPosition CHEST = new RackPosition(5, 0, Side.LEFT);

    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final String WATER_ID = "minecraft:water";

    private FluidIntakeCollectGameTests() {
    }

    // --- the trip -----------------------------------------------------------------------------------------------------

    /** 600 mB in the intake: one collect planned with the full ceiling of 4000 mB, the bay gets 600, one trip only. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void partialLoadIsCollected(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 600);
                    census.start();
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 600))
                .thenExecuteAfter(40, () -> {
                    helper.assertValueEqual(collects.count(), 1, "one trip only: " + collects.all());
                    TransportJob<ItemKey, RackPosition> job = collects.all().getFirst();
                    helper.assertValueEqual(job.plannedAmount(), IntakeTrip.BUFFER_MB, "planned with the full ceiling");
                    helper.assertValueEqual(job.pickedAmount(), 600, "and took what was there");
                    helper.assertValueEqual(job.source(), INTAKE, "from the intake");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 600, "the bay holds 600 mB");
                })
                .thenSucceed();
    }

    /**
     * A Create pump draws 8000 mB of water out of a Create Fluid Tank into the intake while the crane collects: no pick
     * is above its ceiling, a second trip takes the rest, the bay ends with all 8000 and the tank is empty.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void pipeKeepsFillingDuringTheTrip(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        BlockPos intake = aisle.rackPos(INTAKE);
        BlockPos source = pumpLine(helper, intake, Direction.UP, false);
        helper.onEachTick(() -> {
            for (TransportJob<ItemKey, RackPosition> job : collects.all())
                helper.assertTrue(job.pickedAmount() <= job.plannedAmount(), "a pick above its ceiling: " + job);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillCreateTank(helper, source, Fluids.WATER, 8000);
                    census.start();
                    startPump(helper, intake, Direction.UP, Direction.EAST);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 8000,
                        "the bay got all 8000 mB"))
                .thenExecute(() -> {
                    helper.assertTrue(createTank(helper, source).isEmpty(), "the source tank is empty");
                    helper.assertTrue(aisle.fluidIntakeAt(INTAKE).buffer().isEmpty(), "the intake is empty");
                    helper.assertTrue(collects.count() >= 2, "more than one trip: " + collects.all());
                })
                .thenSucceed();
    }

    /**
     * A creative fluid tank pumps water into the intake without end. A dirt request made meanwhile is served within 600
     * ticks, and no collect is handed out while it is open and no crane serves it. The fluid census cannot hold with an
     * endless source; the item census does.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void endlessPipeDoesNotHoldTheCrane(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.storage(CHEST, DIRT.toStack(64));
        aisle.output(OUTPUT);
        BlockPos intake = aisle.rackPos(INTAKE);
        BlockPos source = pumpLine(helper, intake, Direction.UP, true);
        Collects collects = Collects.on(helper, aisle.dock());
        AtomicReference<Map<ItemKey, Long>> items = new AtomicReference<>();
        AtomicLong requested = new AtomicLong(-1L);
        AtomicReference<java.util.Set<UUID>> before = new AtomicReference<>();
        helper.onEachTick(() -> {
            if (items.get() != null)
                ItemCensus.assertEquals(helper, items.get(), "items are conserved");
            if (requested.get() < 0L || aisle.controller().openRequestCount() == 0)
                return;
            boolean served = aisle.dock().currentJob().flatMap(TransportJob::requestId).isPresent();
            for (TransportJob<ItemKey, RackPosition> job : collects.all()) {
                if (!before.get().contains(job.id()) && !served
                        && aisle.dock().currentJob().map(TransportJob::id).filter(job.id()::equals).isPresent())
                    helper.fail("a collect was handed out while the request waited: " + job);
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    setCreativeTank(helper, source, Fluids.WATER);
                    startPump(helper, intake, Direction.UP, Direction.EAST);
                })
                .thenWaitUntil(() -> helper.assertTrue(collects.count() >= 1, "the crane collects"))
                .thenExecute(() -> {
                    items.set(ItemCensus.take(helper));
                    before.set(collects.ids());
                    RequestResult result = aisle.controller().request(aisle.absoluteRackPos(OUTPUT), DIRT, 16);
                    helper.assertTrue(result.isAccepted(), "the request is accepted: " + result);
                    requested.set(helper.getTick());
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().openRequestCount(), 0,
                        "the request is served"))
                .thenExecute(() -> helper.assertTrue(helper.getTick() - requested.get() <= 600,
                        "within 600 ticks: " + (helper.getTick() - requested.get())))
                .thenSucceed();
    }

    /**
     * Two cranes with tanks, one intake with 3000 mB: on every tick at most one collect of that intake exists, what is
     * on its way into the bays never exceeds one trip's ceiling, the one collect picked, and the bay gets all 3000.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void twoCranesNeverCollectTheSameIntake(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bay = line.rack(4, Side.LEFT);
        BlockPos intake = line.rack(9, Side.RIGHT);
        helper.setBlock(bay, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        helper.setBlock(intake, WareworksBlocks.FLUID_INTAKE.getDefaultState()
                .setValue(FluidIntakeBlock.FACING, MultiCraneGameTests.Line.away(Side.RIGHT).getOpposite()));
        MultiCraneGameTests.build(helper, line, true);
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        StackerCraneBlockEntity one = MultiCraneGameTests.crane(helper, line.dock());
        StackerCraneBlockEntity two = MultiCraneGameTests.crane(helper, line.memberDock());
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, one, two);
        AtomicBoolean started = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!started.get())
                return;
            int at = 0;
            for (StackerCraneBlockEntity crane : List.of(one, two)) {
                if (crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT).isPresent())
                    at++;
            }
            helper.assertTrue(at <= 1, "two cranes collect the same intake");
            long inbound = MultiCraneGameTests.controller(helper, line).fluidStockLevelsOf(WATER).inbound();
            helper.assertTrue(inbound <= IntakeTrip.BUFFER_MB, "more on its way than one trip: " + inbound);
        });
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    for (StackerCraneBlockEntity crane : List.of(one, two))
                        crane.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    helper.assertValueEqual(intakeAt(helper, intake).buffer().fill(WATER, 3000, false), 3000,
                            "3000 mB of water in");
                    census.start();
                    started.set(true);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(CraneTankPlanGameTests.bayEntity(helper, bay)
                        .millibuckets(), 3000, "the bay got all 3000 mB"))
                .thenExecuteAfter(40, () -> {
                    helper.assertValueEqual(collects.count(), 1, "one collect: " + collects.all());
                    helper.assertTrue(collects.all().getFirst().pickedAmount() == 3000, "it picked, no zero pick");
                    helper.assertTrue(intakeAt(helper, intake).buffer().isEmpty(), "the intake is empty");
                })
                .thenSucceed();
    }

    // --- stock keeper maxima and full bays ----------------------------------------------------------------------------

    /**
     * Water maximum 2000 mB, 1500 in the bay, 2000 in intake A: the first collect is 500. While it is planned or carried,
     * intake B gets 1000 and no collect; once it landed both wait with {@code AT_MAXIMUM}, and the bay never holds more
     * than 2000 mB.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void keeperMaximumCountsFluidInCranes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.fluidIntake(SECOND_INTAKE);
        aisle.stockKeeper(KEEPER);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        helper.onEachTick(() -> {
            helper.assertTrue(bayAt(helper, aisle, BAY).millibuckets() <= 2000, "the bay stays at the maximum");
            for (TransportJob<ItemKey, RackPosition> job : collects.all())
                helper.assertFalse(job.source().equals(SECOND_INTAKE), "intake B got a collect: " + job);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 2))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, Fluids.WATER, 1500);
                    waterMaximum(helper, aisle, 2000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 1500L,
                        "the water is indexed"))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 2000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(collects.count(), 1, "the first collect is planned"))
                .thenExecute(() -> {
                    helper.assertValueEqual(collects.all().getFirst().plannedAmount(), 500, "sized to the maximum");
                    fillIntake(helper, aisle, SECOND_INTAKE, WATER, 1000);
                    census.fluid(WATER, 1000);
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 2000))
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.controller().intakeWaitReason(SECOND_INTAKE),
                            Optional.of(NoJobReason.AT_MAXIMUM), "intake B waits for the maximum");
                    helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                            Optional.of(NoJobReason.AT_MAXIMUM), "and so does the rest of intake A");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().millibuckets(), 1500, "A keeps 1500");
                    helper.assertValueEqual(aisle.fluidIntakeAt(SECOND_INTAKE).buffer().millibuckets(), 1000,
                            "B keeps 1000");
                })
                .thenSucceed();
    }

    /**
     * The only water bay is full: the intake waits with {@code WAREHOUSE_FULL}, but the controller neither reports a
     * full warehouse nor backs off, and dirt put into a Warehouse Input meanwhile is stored.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void fullBayDoesNotBackOffItemStores(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        BlockPos chest = aisle.storage(CHEST);
        aisle.input(ITEM_INPUT);
        Census census = Census.watch(helper);
        AtomicBoolean watching = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!watching.get())
                return;
            WarehouseControllerBlockEntity controller = aisle.controller();
            helper.assertFalse(controller.isBackingOff(helper.getLevel().getGameTime()), "the controller backs off");
            helper.assertFalse(controller.lastPlanReasons().contains(NoJobReason.WAREHOUSE_FULL),
                    "the controller reports a full warehouse");
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> fillBay(helper, aisle, BAY, Fluids.WATER, (int) bayAt(helper, aisle, BAY).capacity()))
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().availableFluid(WATER) > 0, "indexed"))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                    watching.set(true);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.WAREHOUSE_FULL), "the intake waits for a bay"))
                .thenExecute(() -> {
                    aisle.insertAll(aisle.handlerAt(aisle.rackPos(ITEM_INPUT)), DIRT.toStack(16));
                    census.item(DIRT, 16);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(count(aisle.handlerAt(chest), DIRT), 16,
                        "the dirt is stored"))
                .thenExecute(() -> helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().millibuckets(), 1000,
                        "the water still waits"))
                .thenSucceed();
    }

    /**
     * The only bay is full: the intake's reason is {@code WAREHOUSE_FULL}, also in its goggles, and no job is given. An
     * empty bay placed later takes the water within one retry interval and 100 ticks.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noBayRoomWaitsAndRetries(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicLong placed = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> fillBay(helper, aisle, BAY, Fluids.WATER, (int) bayAt(helper, aisle, BAY).capacity()))
                .thenWaitUntil(() -> helper.assertTrue(aisle.controller().availableFluid(WATER) > 0, "indexed"))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.WAREHOUSE_FULL), "the intake waits for a bay"))
                .thenExecute(() -> {
                    FluidIntakeBlockEntity station = aisle.fluidIntakeAt(INTAKE);
                    station.onGoggleObserved();
                    helper.assertValueEqual(station.fluidSummary().waiting(), Optional.of(NoJobReason.WAREHOUSE_FULL),
                            "its goggles say so");
                })
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job is given");
                    placeBay(helper, aisle, SECOND_BAY);
                    placed.set(helper.getTick());
                })
                .thenWaitUntil(() -> landed(helper, aisle, SECOND_BAY, 1000))
                .thenExecute(() -> {
                    long waited = helper.getTick() - placed.get();
                    helper.assertTrue(waited <= RETRY_TICKS + 100, "collected after " + waited + " ticks");
                    helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE), Optional.empty(),
                            "the reason is gone");
                })
                .thenSucceed();
    }

    /**
     * A water maximum of 1000 mB with 500 in the bay and 2000 in the intake: one trip of exactly 500, then the intake
     * waits with {@code AT_MAXIMUM} and keeps the rest.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void keeperMaximumHoldsTheIntake(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        aisle.stockKeeper(KEEPER);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillBay(helper, aisle, BAY, Fluids.WATER, 500);
                    waterMaximum(helper, aisle, 1000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 500L,
                        "the water is indexed"))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 2000);
                    census.start();
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 1000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.AT_MAXIMUM), "the intake waits for the maximum"))
                .thenExecuteAfter(2 * RETRY_TICKS, () -> {
                    helper.assertValueEqual(collects.count(), 1, "one trip: " + collects.all());
                    helper.assertValueEqual(collects.all().getFirst().plannedAmount(), 500, "of exactly 500 mB");
                    helper.assertValueEqual(collects.all().getFirst().pickedAmount(), 500, "picked 500 mB");
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().millibuckets(), 1500,
                            "the rest stays in the buffer");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 1000, "the bay is at 1000");
                })
                .thenSucceed();
    }

    /** No crane has a tank: the intake waits with {@code NO_TANK_CRANE} and gets no job; a tank fitted collects it. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void noTankCraneWaits(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, false, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.of(NoJobReason.NO_TANK_CRANE), "the intake waits for a tank crane"))
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no job");
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().millibuckets(), 1000, "nothing taken");
                    fitTank(aisle, census);
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 1000))
                .thenExecute(() -> helper.assertValueEqual(aisle.controller().intakeWaitReason(INTAKE),
                        Optional.empty(), "the reason is gone"))
                .thenSucceed();
    }

    // --- a pipe of another fluid --------------------------------------------------------------------------------------

    /**
     * Water in the buffer and a pump with lava on the intake's east face: the lava stays in its tank while the water
     * waits (the crane's motor is off), then the water is collected, the lava gets in and goes to the other bay. No bay
     * ever holds two fluids.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void secondFluidWaitsInThePipe(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, SECOND_BAY);
        Census census = Census.watch(helper);
        BlockPos intake = aisle.rackPos(INTAKE);
        BlockPos source = pumpLine(helper, intake, Direction.EAST, false);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(0);
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    fillCreateTank(helper, source, Fluids.LAVA, 2000);
                    census.start();
                    startPump(helper, intake, Direction.EAST, Direction.SOUTH);
                })
                .thenExecuteAfter(60, () -> {
                    helper.assertValueEqual(createTank(helper, source).getAmount(), 2000, "the lava stays in its tank");
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().fluid(), Optional.of(WATER),
                            "the buffer holds the water");
                    aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
                })
                .thenWaitUntil(() -> {
                    long water = bayAt(helper, aisle, BAY).millibuckets() + bayAt(helper, aisle, SECOND_BAY)
                            .millibuckets();
                    helper.assertValueEqual(water, 3000L, "both fluids are in the bays");
                    helper.assertTrue(createTank(helper, source).isEmpty(), "the lava tank is empty");
                    helper.assertTrue(aisle.fluidIntakeAt(INTAKE).buffer().isEmpty(), "the intake is empty");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the crane's tank is empty");
                })
                .thenExecute(() -> {
                    FluidBayBlockEntity first = bayAt(helper, aisle, BAY);
                    FluidBayBlockEntity second = bayAt(helper, aisle, SECOND_BAY);
                    helper.assertTrue(first.millibuckets() == 1000 && second.millibuckets() == 2000
                            || first.millibuckets() == 2000 && second.millibuckets() == 1000,
                            "one bay per fluid: " + first.millibuckets() + " / " + second.millibuckets());
                })
                .thenSucceed();
    }

    /**
     * The buffer is drained and refilled with lava after the water collect was planned: the pump takes nothing (a zero
     * pick), and the next plan collects the lava.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void refilledWithAnotherFluidPicksNothing(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        AtomicReference<UUID> first = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type()
                        == JobType.TANK_COLLECT && !job.picked()).isPresent(), "a water collect is planned"))
                .thenExecute(() -> {
                    first.set(aisle.dock().currentJob().orElseThrow().id());
                    FluidIntakeBlockEntity intake = aisle.fluidIntakeAt(INTAKE);
                    helper.assertValueEqual(intake.craneDrain(WATER, 1000, false), 1000, "the water is drained");
                    census.fluid(WATER, -1000);
                    helper.assertValueEqual(intake.buffer().fill(LAVA, 500, false), 500, "lava in");
                    census.fluid(LAVA, 500);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(first.get()::equals).isPresent(), "the water collect ends"))
                .thenExecute(() -> {
                    TransportJob<ItemKey, RackPosition> water = collects.get(first.get());
                    helper.assertValueEqual(water.pickedAmount(), 0, "it picked nothing");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty");
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 500))
                .thenExecute(() -> helper.assertValueEqual(bayAt(helper, aisle, BAY).storedFluid(), Optional.of(LAVA),
                        "the lava is in the bay"))
                .thenSucceed();
    }

    // --- broken blocks, saves and tanks -------------------------------------------------------------------------------

    /**
     * The intake is broken while the crane drives to it: the job aborts, the census drops by exactly the logged loss,
     * and the crane is free.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void intakeBrokenWhileTheCraneComes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicReference<UUID> job = new AtomicReference<>();
        AtomicReference<LogCapture> log = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(j -> j.type()
                        == JobType.TANK_COLLECT).isPresent() && aisle.dock().craneState().phase()
                        == CranePhase.TRAVEL_TO_SOURCE, "the crane drives to the intake"))
                .thenExecute(() -> {
                    job.set(aisle.dock().currentJob().orElseThrow().id());
                    log.set(LogCapture.ofInfo());
                    census.fluid(WATER, -1000);
                    aisle.breakBlock(aisle.rackPos(INTAKE));
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the job ends"))
                .thenIdle(5)
                .thenExecute(() -> {
                    List<String> recorded = log.get().closeAndTake();
                    helper.assertTrue(LogCapture.firstContaining(recorded, "fluid intake", WATER_ID, "1000") != null,
                            "the loss is logged: " + recorded);
                    helper.assertTrue(aisle.dock().canAcceptJob(), "the crane is free");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 0, "nothing reached the bay");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty");
                })
                .thenSucceed();
    }

    /** The target bay is broken while the crane carries the water: it is rerouted into the other bay, census exact. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void bayBrokenWhileCarryingReroutes(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY, SECOND_BAY);
        Census census = Census.watch(helper);
        AtomicReference<RackPosition> broken = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    RackPosition target = aisle.dock().currentJob().orElseThrow().target();
                    broken.set(target);
                    aisle.breakBlock(aisle.rackPos(target));
                })
                .thenWaitUntil(() -> {
                    RackPosition other = broken.get().equals(BAY) ? SECOND_BAY : BAY;
                    landed(helper, aisle, other, 1000);
                })
                .thenSucceed();
    }

    /** Dock and controller saved and loaded while the tank holds the pick: the same job and mB read back, and it lands. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void collectSurvivesSaveMidTrip(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1500);
                    census.start();
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1500))
                .thenExecute(() -> {
                    ServerLevel level = helper.getLevel();
                    HolderLookup.Provider registries = level.registryAccess();
                    StackerCraneBlockEntity dock = aisle.dock();
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    TransportJob<ItemKey, RackPosition> job = dock.currentJob().orElseThrow();
                    CompoundTag dockTag = dock.saveWithFullMetadata(registries);
                    CompoundTag controllerTag = controller.saveWithFullMetadata(registries);
                    StackerCraneBlockEntity dockCopy = loadCopy(helper, dock, dockTag, StackerCraneBlockEntity.class);
                    helper.assertValueEqual(dockCopy.currentJob().orElse(null), job, "the job reads back");
                    helper.assertValueEqual(dockCopy.tank().fluid(), Optional.of(WATER), "the tank's fluid");
                    helper.assertValueEqual(dockCopy.tank().millibuckets(), 1500, "and its 1500 mB");
                    level.setBlockEntity(dockCopy);
                    level.setBlockEntity(loadCopy(helper, controller, controllerTag,
                            WarehouseControllerBlockEntity.class));
                    helper.assertTrue(aisle.dock() != dock && aisle.controller() != controller, "both replaced");
                    helper.assertValueEqual(aisle.dock().currentJob().map(TransportJob::id), Optional.of(job.id()),
                            "the same job id");
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 1500))
                .thenSucceed();
    }

    /** While the crane collects, a wrench on its dock is refused with "busy" and the tank stays. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankWrenchRefusedWhileCollecting(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type()
                        == JobType.TANK_COLLECT).isPresent(), "the crane collects"))
                .thenExecute(() -> {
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
                })
                .thenWaitUntil(() -> landed(helper, aisle, BAY, 1000))
                .thenSucceed();
    }

    /**
     * The tank is taken out (not by a wrench) of a collecting crane: before the pick the job aborts and the buffer is
     * untouched; after it the carried water is lost with exactly one log line and the job ends. No crane is stuck.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankRemovedMidCollect(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true, BAY);
        Census census = Census.watch(helper);
        AtomicReference<UUID> first = new AtomicReference<>();
        AtomicReference<UUID> second = new AtomicReference<>();
        AtomicReference<LogCapture> log = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, INTAKE, WATER, 1000);
                    census.start();
                })
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().currentJob().filter(job -> job.type()
                        == JobType.TANK_COLLECT && !job.picked()).isPresent() && aisle.dock().craneState().phase()
                        == CranePhase.TRAVEL_TO_SOURCE, "the crane drives to the intake"))
                .thenExecute(() -> {
                    first.set(aisle.dock().currentJob().orElseThrow().id());
                    removeTank(aisle, census);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(first.get()::equals).isPresent(), "the empty trip ends"))
                .thenExecuteAfter(20, () -> {
                    helper.assertValueEqual(aisle.fluidIntakeAt(INTAKE).buffer().millibuckets(), 1000,
                            "the buffer is untouched");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is free");
                    fitTank(aisle, census);
                })
                .thenWaitUntil(() -> carrying(helper, aisle, 1000))
                .thenExecute(() -> {
                    second.set(aisle.dock().currentJob().orElseThrow().id());
                    log.set(LogCapture.ofInfo());
                    removeTank(aisle, census);
                    census.fluid(WATER, -1000); // the water went with the tank, which nobody was given
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(second.get()::equals).isPresent(), "the carrying trip ends"))
                .thenIdle(5)
                .thenExecute(() -> {
                    List<String> recorded = log.get().closeAndTake();
                    long lines = recorded.stream().filter(line -> line.contains("1000 mB") && line.contains(WATER_ID))
                            .count();
                    helper.assertValueEqual(lines, 1L, "one log line names the lost water: " + recorded);
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "no crane is stuck");
                    helper.assertValueEqual(bayAt(helper, aisle, BAY).millibuckets(), 0, "nothing reached the bay");
                })
                .thenSucceed();
    }

    /**
     * A production tank line of 750 mB and an intake load of 1000 mB at once: both are served by the one crane, and the
     * pour ledger never books more at the bay than it holds.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = 4800)
    public static void stationPourAndCollectShareOneCrane(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        RackPosition intake = CraneTankPlanGameTests.SECOND_STATION_RACK;
        RackPosition bay = CraneTankPlanGameTests.BAY_RACK;
        aisle.fluidIntake(intake);
        Census census = Census.watch(helper);
        Collects collects = Collects.on(helper, aisle.dock());
        AtomicBoolean watching = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (!watching.get())
                return;
            WarehouseControllerBlockEntity controller = aisle.controller();
            long reserved = controller.pourLedger().reservedAtBay(bay);
            helper.assertTrue(reserved <= bayAt(helper, aisle, bay).millibuckets(),
                    "the bay is over-promised: " + reserved);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle, 1))
                .thenExecute(() -> fillBay(helper, aisle, bay, Fluids.WATER, 2000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 2000L,
                        "the water is indexed"))
                .thenExecute(() -> {
                    fillIntake(helper, aisle, intake, WATER, 1000);
                    census.start();
                    watching.set(true);
                    CraneTankPlanGameTests.order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(CraneTankPlanGameTests.fluidLine(helper,
                            CraneTankPlanGameTests.onlyOrder(helper, aisle)).route(), FluidRoute.TANK, "a tank line");
                })
                .thenWaitUntil(() -> {
                    helper.assertTrue(CraneTankPlanGameTests.fluidLine(helper,
                            CraneTankPlanGameTests.onlyOrder(helper, aisle)).isComplete(), "the line is served");
                    helper.assertTrue(aisle.fluidIntakeAt(intake).buffer().isEmpty(), "the intake is emptied");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is done");
                })
                .thenExecute(() -> {
                    helper.assertValueEqual(bayAt(helper, aisle, bay).millibuckets(), 2000 - 750 + 1000,
                            "the bay gave 750 and got 1000");
                    helper.assertValueEqual(aisle.productionAt(CraneTankPlanGameTests.STATION_RACK).residue(WATER),
                            750L, "750 mB in the station");
                    helper.assertTrue(collects.count() >= 1, "a collect ran");
                })
                .thenSucceed();
    }

    // --- helpers ------------------------------------------------------------------------------------------------------

    /** Every collect trip a crane held, by id, as last seen (snapshots are taken every tick). */
    private static final class Collects {
        private final Map<UUID, TransportJob<ItemKey, RackPosition>> jobs = new LinkedHashMap<>();

        static Collects on(GameTestHelper helper, StackerCraneBlockEntity... cranes) {
            Collects collects = new Collects();
            helper.onEachTick(() -> {
                for (StackerCraneBlockEntity crane : cranes)
                    crane.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT)
                            .ifPresent(job -> collects.jobs.put(job.id(), job));
            });
            return collects;
        }

        int count() {
            return jobs.size();
        }

        List<TransportJob<ItemKey, RackPosition>> all() {
            return List.copyOf(jobs.values());
        }

        java.util.Set<UUID> ids() {
            return java.util.Set.copyOf(jobs.keySet());
        }

        TransportJob<ItemKey, RackPosition> get(UUID id) {
            TransportJob<ItemKey, RackPosition> job = jobs.get(id);
            if (job == null)
                throw new IllegalStateException("no collect " + id);
            return job;
        }
    }

    /** The item census and the fluid census, asserted on every tick once {@link #start()} took them. */
    private static final class Census {
        private final GameTestHelper helper;
        private Map<ItemKey, Long> items;
        private Map<FluidKey, Long> fluid;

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
            if (!actualItems.equals(items) || !actualFluid.equals(fluid))
                helper.fail("conservation violated: items expected " + ItemCensus.describe(items) + " but found "
                        + ItemCensus.describe(actualItems) + "; fluid expected " + FluidCensus.describe(fluid)
                        + " but found " + FluidCensus.describe(actualFluid) + ", in millibuckets");
        }
    }

    /** A warehouse with a tank crane (or not), copper bays at {@code bays} and the intake at {@link #INTAKE}. */
    private static AisleFixture warehouse(GameTestHelper helper, boolean tank, RackPosition... bays) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        for (RackPosition bay : bays)
            placeBay(helper, aisle, bay);
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(CraneTankPlanGameTests.TEST_RPM);
        aisle.fluidIntake(INTAKE);
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    private static void ready(GameTestHelper helper, AisleFixture aisle, int intakes) {
        CraneTankPlanGameTests.ready(helper, aisle);
        helper.assertValueEqual(aisle.controller().fluidInputStations().size(), intakes, "the intakes joined");
    }

    private static void placeBay(GameTestHelper helper, AisleFixture aisle, RackPosition rack) {
        helper.setBlock(aisle.rackPos(rack), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, aisle.sideDirection(rack)));
    }

    private static FluidBayBlockEntity bayAt(GameTestHelper helper, AisleFixture aisle, RackPosition rack) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, rack);
    }

    private static void fillBay(GameTestHelper helper, AisleFixture aisle, RackPosition rack, Fluid fluid, int mb) {
        CraneTankPlanGameTests.fill(helper, bayAt(helper, aisle, rack), fluid, mb);
    }

    private static void fillIntake(GameTestHelper helper, AisleFixture aisle, RackPosition rack, FluidKey fluid,
            int mb) {
        helper.assertValueEqual(aisle.fluidIntakeAt(rack).buffer().fill(fluid, mb, false), mb, mb + " mB into "
                + rack);
    }

    private static FluidIntakeBlockEntity intakeAt(GameTestHelper helper, BlockPos pos) {
        FluidIntakeBlockEntity be = WareworksBlockEntityTypes.FLUID_INTAKE.getNullable(helper.getLevel(),
                helper.absolutePos(pos));
        if (be == null) {
            helper.fail("missing fluid intake", pos);
            throw new IllegalStateException("unreachable");
        }
        return be;
    }

    /** A water row with a maximum of {@code mb} on the keeper at {@link #KEEPER}. */
    private static void waterMaximum(GameTestHelper helper, AisleFixture aisle, long mb) {
        WarehouseStockKeeperBlockEntity keeper = aisle.stockKeeperAt(KEEPER);
        keeper.editRule(0, StockKeeperRules.FIELD_ITEM, WATER_BUCKET, 0L);
        keeper.editRule(0, StockKeeperRules.FIELD_MAXIMUM, null, mb);
        helper.assertValueEqual(aisle.controller().fluidKeeperHeadroom(WATER) >= 0L, true, "a water rule");
    }

    /** The collect landed: {@code rack} holds {@code mb}, the crane is idle with an empty tank. */
    private static void landed(GameTestHelper helper, AisleFixture aisle, RackPosition rack, long mb) {
        helper.assertValueEqual((long) bayAt(helper, aisle, rack).millibuckets(), mb, "the bay at " + rack + " holds " + mb);
        helper.assertTrue(aisle.dock().currentJob().isEmpty(), "the crane is idle");
        helper.assertTrue(aisle.dock().tank().isEmpty(), "with an empty tank");
    }

    /** The crane has pumped: it carries {@code mb} of water on a collect to a bay. */
    private static void carrying(GameTestHelper helper, AisleFixture aisle, int mb) {
        StackerCraneBlockEntity dock = aisle.dock();
        helper.assertTrue(dock.currentJob().filter(job -> job.type() == JobType.TANK_COLLECT && job.picked()
                && job.heldAmount() == mb).isPresent() && dock.craneState().phase() == CranePhase.TRAVEL_TO_TARGET,
                "the crane carries " + mb + " mB to a bay: " + dock.currentJob() + " " + dock.craneState().phase());
        helper.assertValueEqual(dock.tank().millibuckets(), mb, "exactly what the job holds");
    }

    private static void removeTank(AisleFixture aisle, Census census) {
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), -1);
        aisle.dock().setFluidTankItem(ItemStack.EMPTY);
    }

    private static void fitTank(AisleFixture aisle, Census census) {
        aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        census.item(ItemKey.of(aisle.dock().fluidTankItem()), 1);
    }

    private static int count(IItemHandler handler, ItemKey key) {
        int count = 0;
        for (int slot = 0; slot < handler.getSlots(); slot++)
            if (key.matches(handler.getStackInSlot(slot)))
                count += handler.getStackInSlot(slot).getCount();
        return count;
    }

    /**
     * A Create pump line into the intake at {@code intake}: a Mechanical Pump on its {@code away} face pushing into it,
     * a pipe with exactly its two connections and a Create Fluid Tank (or a creative one) after it. Not turning yet
     * ({@link #startPump}).
     *
     * @return the tank's position
     */
    private static BlockPos pumpLine(GameTestHelper helper, BlockPos intake, Direction away, boolean creative) {
        BlockPos pump = intake.relative(away);
        BlockPos pipe = pump.relative(away);
        BlockPos tank = pipe.relative(away);
        helper.setBlock(tank, creative ? AllBlocks.CREATIVE_FLUID_TANK.getDefaultState()
                : AllBlocks.FLUID_TANK.getDefaultState());
        BlockState pipeState = AllBlocks.FLUID_PIPE.getDefaultState();
        for (Direction side : Direction.values())
            pipeState = pipeState.setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side), side.getAxis() == away.getAxis());
        helper.getLevel().setBlock(helper.absolutePos(pipe), pipeState, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        helper.setBlock(pump, AllBlocks.MECHANICAL_PUMP.getDefaultState()
                .setValue(BlockStateProperties.FACING, away.getOpposite()));
        return tank;
    }

    /** Turns the pump of {@link #pumpLine}: a cogwheel on its {@code cogSide} driven by a creative motor. */
    private static void startPump(GameTestHelper helper, BlockPos intake, Direction away, Direction cogSide) {
        BlockPos cog = intake.relative(away).relative(cogSide);
        BlockPos motor = cog.relative(away);
        helper.setBlock(cog, AllBlocks.COGWHEEL.getDefaultState().setValue(CogWheelBlock.AXIS, away.getAxis()));
        helper.setBlock(motor, AllBlocks.CREATIVE_MOTOR.getDefaultState()
                .setValue(CreativeMotorBlock.FACING, away.getOpposite()));
        if (helper.getLevel().getBlockEntity(helper.absolutePos(motor)) instanceof CreativeMotorBlockEntity be)
            be.generatedSpeed.setValue(PUMP_RPM);
    }

    private static IFluidHandler createHandler(GameTestHelper helper, BlockPos tank) {
        IFluidHandler handler = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                helper.absolutePos(tank), null);
        if (handler == null) {
            helper.fail("no fluid handler on the Create tank", tank);
            throw new IllegalStateException("unreachable");
        }
        return handler;
    }

    private static void fillCreateTank(GameTestHelper helper, BlockPos tank, Fluid fluid, int mb) {
        helper.assertValueEqual(createHandler(helper, tank).fill(new FluidStack(fluid, mb), FluidAction.EXECUTE), mb,
                "the Create tank took " + mb + " mB");
    }

    private static FluidStack createTank(GameTestHelper helper, BlockPos tank) {
        return createHandler(helper, tank).getFluidInTank(0).copy();
    }

    private static void setCreativeTank(GameTestHelper helper, BlockPos tank, Fluid fluid) {
        if (!(helper.getLevel().getBlockEntity(helper.absolutePos(tank)) instanceof FluidTankBlockEntity be)
                || !(be.getControllerBE() instanceof CreativeFluidTankBlockEntity controller)
                || !(controller.getTankInventory()
                        instanceof CreativeFluidTankBlockEntity.CreativeSmartFluidTank creative)) {
            helper.fail("no creative fluid tank", tank);
            return;
        }
        creative.setContainedFluid(new FluidStack(fluid, 1000));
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
