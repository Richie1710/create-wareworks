package dev.wareworks.gametest;

import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import com.simibubi.create.AllFluids;

import dev.wareworks.Wareworks;
import dev.wareworks.config.WareworksConfig;
import dev.wareworks.content.controller.ControllerGoggleSummary;
import dev.wareworks.content.controller.ControllerStatus;
import dev.wareworks.content.controller.PourLedger;
import dev.wareworks.content.controller.RequestResult;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity;
import dev.wareworks.content.crane.StackerCraneBlockEntity;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.selector.SelectorMachine;
import dev.wareworks.content.selector.SelectorRecipeCheck;
import dev.wareworks.content.station.ProductionPatterns;
import dev.wareworks.content.station.StockKeeperRules;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.NoJobReason;
import dev.wareworks.core.job.RequestQueue;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.production.Made;
import dev.wareworks.core.production.ProductionOrder;
import dev.wareworks.core.production.ProductionOrderState;
import dev.wareworks.core.production.SelectorMode;
import dev.wareworks.core.production.SupplyLine;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.StockAccess;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import dev.wareworks.registry.WareworksItems;
import dev.wareworks.util.WareworksLang;
import net.createmod.catnip.lang.LangBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.gametest.framework.AfterBatch;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the <b>planning half</b> of the crane fluid tank (issue #70, ADR-093, Task 5): which route a new fluid line
 * takes, how pour trips are booked in millibuckets, which crane gets them, and which waits are planned and therefore
 * never time an order out. The crane's pump and pour at the bay and the station are Task 6's; until then a pour trip
 * reaches its bay and picks nothing, so these tests watch what is <b>planned</b> and assigned, never a finished order.
 * <p>
 * Layout ({@code aisle_16x10x7}), as {@code FluidSupplyGameTests}: right plane a production station at 0 (one dirt and
 * 250 mB of water make one mud), an input at 1, an output at 2, a second station at 4 and a terminal at 5; left plane a
 * dirt chest at 1, a chest of 16 empty buckets at 2 and a copper fluid bay of water at 3 (lava at 4 and honey at 5 where
 * a test needs them).
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneTankPlanGameTests {
    /** The tests that shorten the order timeout share one batch with one value ({@link ConfigOverrides}). */
    static final String TIMEOUT_BATCH = "wareworkscranetankplantimeouts";
    private static final int SHORT_ORDER_TIMEOUT = 120;

    private static final int AISLE_Z = 3;
    private static final int RAILS = 6;
    static final int TEST_RPM = 128;
    private static final int TIMEOUT_TICKS = 2400;
    /** How soon a pour is planned once nothing stands in its way any more. */
    private static final int POUR_WITHIN = 100;

    static final RackPosition STATION_RACK = new RackPosition(0, 0, Side.RIGHT);
    static final RackPosition INPUT_RACK = new RackPosition(1, 0, Side.RIGHT);
    static final RackPosition OUTPUT_RACK = new RackPosition(2, 0, Side.RIGHT);
    static final RackPosition SECOND_STATION_RACK = new RackPosition(4, 0, Side.RIGHT);
    private static final RackPosition TERMINAL_RACK = new RackPosition(5, 0, Side.RIGHT);
    static final RackPosition DIRT_RACK = new RackPosition(1, 0, Side.LEFT);
    static final RackPosition BUCKET_RACK = new RackPosition(2, 0, Side.LEFT);
    static final RackPosition BAY_RACK = new RackPosition(3, 0, Side.LEFT);
    static final RackPosition LAVA_BAY_RACK = new RackPosition(4, 0, Side.LEFT);
    private static final RackPosition HONEY_BAY_RACK = new RackPosition(5, 0, Side.LEFT);

    private static final ItemKey DIRT = ItemKey.of(Items.DIRT);
    private static final ItemKey MUD = ItemKey.of(Items.MUD);
    private static final ItemKey MAGMA = ItemKey.of(Items.MAGMA_BLOCK);
    private static final ItemKey HONEY_BLOCK = ItemKey.of(Items.HONEY_BLOCK);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final String WATER_ID = "minecraft:water";
    private static final String LAVA_ID = "minecraft:lava";
    private static final String HONEY_ID = "create:honey";

    private CraneTankPlanGameTests() {
    }

    @AfterBatch(batch = TIMEOUT_BATCH)
    public static void restoreTimeoutConfig(ServerLevel level) {
        ConfigOverrides.restoreAll();
    }

    // --- the route of a new line -------------------------------------------------------------------------------------

    /**
     * With a tank crane the water of three mud is one tank line of exactly 750 mB (no rounding to buckets), and the
     * crane is sent with one pour trip of 750 mB from the bay to the station; no fill trip, no bucket.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void orderwithatankcranemakesatankline(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "the water is indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    SupplyLine<ItemKey> water = fluidLine(helper, onlyOrder(helper, aisle));
                    helper.assertValueEqual(water.route(), FluidRoute.TANK, "a tank crane serves it");
                    helper.assertValueEqual(water.required(), 3 * 250, "counted in millibuckets");
                    helper.assertValueEqual(water.delivered(), 0, "nothing poured yet");
                    helper.assertValueEqual(water.key(), WATER_BUCKET, "its key is the fluid's bucket");
                    helper.assertValueEqual(water.fluid(), Optional.of(WATER_ID), "and it knows its fluid");
                })
                .thenWaitUntil(() -> helper.assertTrue(jobs.pours().stream().anyMatch(job -> job.plannedAmount() == 750
                        && job.source().equals(BAY_RACK) && job.target().equals(STATION_RACK)),
                        "one pour of 750 mB from the bay to the station: " + jobs.pours()))
                .thenExecute(() -> helper.assertFalse(jobs.saw(JobType.FILL), "and never a fill trip"))
                .thenSucceed();
    }

    /** Without a tank crane the same order is a bucket line of one container, served by a fill trip as ever. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void orderwithoutatankcranestaysbuckets(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, false);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    SupplyLine<ItemKey> water = fluidLine(helper, onlyOrder(helper, aisle));
                    helper.assertValueEqual(water.route(), FluidRoute.BUCKET, "no tank crane: buckets");
                    helper.assertValueEqual(water.required(), 1, "750 mB is one bucket");
                })
                .thenWaitUntil(() -> helper.assertTrue(jobs.saw(JobType.FILL), "the fill trip is planned"))
                .thenExecute(() -> helper.assertTrue(jobs.pours().isEmpty(), "and no pour"))
                .thenSucceed();
    }

    /**
     * Two cranes on one line; the only tank is on crane 2, and a rail closed between the cranes cuts it off from the
     * station and the bay at crane 1's end. The line goes by bucket and crane 1 fills; crane 2 is never given a job.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void tankcraneoutofreachstaysbuckets(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bayPos = line.rack(3, Side.LEFT);
        helper.setBlock(bayPos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        MultiCraneGameTests.build(helper, line, true);
        MultiCraneGameTests.storage(helper, line, 2, Side.LEFT, DIRT.toStack(64));
        MultiCraneGameTests.storage(helper, line, 4, Side.LEFT, new ItemStack(Items.BUCKET, 16));
        BlockPos station = line.rack(2, Side.RIGHT);
        helper.setBlock(station, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, Direction.NORTH));
        BlockPos output = line.rack(4, Side.RIGHT);
        MultiCraneGameTests.output(helper, output, Side.RIGHT);
        MultiCraneGameTests.input(helper, line.rack(5, Side.RIGHT), Side.RIGHT);
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        JobWatch one = JobWatch.on(helper, MultiCraneGameTests.crane(helper, line.dock()));
        JobWatch two = JobWatch.on(helper, MultiCraneGameTests.crane(helper, line.memberDock()));
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    MultiCraneGameTests.crane(helper, line.memberDock())
                            .setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    setMudPattern(helper, MultiCraneGameTests.productionAt(helper, station));
                    fill(helper, bayEntity(helper, bayPos), Fluids.WATER, 8000);
                    MultiCraneGameTests.wrench(helper, line.cell(8));
                })
                .thenIdle(20)
                .thenWaitUntil(() -> {
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    helper.assertTrue(controller.craneMembers().stream().noneMatch(member -> member.number() == 2
                            && !member.stranded()), "crane 2 is cut off: " + controller.craneMembers());
                    helper.assertValueEqual(controller.status(), ControllerStatus.READY, "ready after the cut");
                    helper.assertFalse(controller.isMembershipDirty(), "membership processed");
                    helper.assertValueEqual(controller.availableFluid(WATER), 8000L, "the water is indexed");
                })
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    helper.assertTrue(controller.request(helper.absolutePos(output), MUD, 3).isAccepted(),
                            "the order is accepted");
                    SupplyLine<ItemKey> water = fluidLine(helper, controller.productionOrders().getFirst());
                    helper.assertValueEqual(water.route(), FluidRoute.BUCKET,
                            "the tank crane cannot reach the station and the bay: buckets");
                })
                .thenWaitUntil(() -> helper.assertTrue(one.saw(JobType.FILL), "crane 1 fills a bucket"))
                .thenExecute(() -> {
                    helper.assertTrue(one.pours().isEmpty() && two.pours().isEmpty(), "nobody pours");
                    helper.assertTrue(two.seen().isEmpty(), "and the cut-off tank crane is given nothing");
                })
                .thenSucceed();
    }

    /**
     * The tank crane's motor is off when the order is made: the line still goes by tank (power decides when, not which
     * route), no fill trip and no pour is planned while it stands, and a pour follows within {@value #POUR_WITHIN} ticks
     * of the power coming back.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void unpoweredtankcranestillmakesatankline(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        AtomicLong powered = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000);
                    aisle.motor().generatedSpeed.setValue(0);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenIdle(20)
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(fluidLine(helper, onlyOrder(helper, aisle)).route(), FluidRoute.TANK,
                            "an unpowered tank crane still decides the route");
                })
                .thenIdle(200)
                .thenExecute(() -> {
                    helper.assertTrue(jobs.seen().isEmpty(), "nothing is planned while the crane stands: "
                            + jobs.seen());
                    helper.assertTrue(onlyOrder(helper, aisle).isOpen(), "and the order waits");
                    aisle.motor().generatedSpeed.setValue(TEST_RPM);
                    powered.set(helper.getTick());
                })
                .thenWaitUntil(() -> helper.assertFalse(jobs.pours().isEmpty(), "a pour once it turns"))
                .thenExecute(() -> {
                    helper.assertTrue(jobs.firstPourTick() - powered.get() <= POUR_WITHIN,
                            "within " + POUR_WITHIN + " ticks: " + (jobs.firstPourTick() - powered.get()));
                    helper.assertFalse(jobs.saw(JobType.FILL), "never a fill trip");
                })
                .thenSucceed();
    }

    // --- which crane ---------------------------------------------------------------------------------------------------

    /**
     * Two cranes on one line, the tankless crane 1 nearer the bay and the station: the pour goes to crane 2, the one with
     * the tank, and crane 1 never holds one.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void pourgoesonlytothetankcrane(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bayPos = line.rack(3, Side.LEFT);
        helper.setBlock(bayPos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        MultiCraneGameTests.build(helper, line, true);
        MultiCraneGameTests.storage(helper, line, 2, Side.LEFT, DIRT.toStack(64));
        BlockPos station = line.rack(2, Side.RIGHT);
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
        JobWatch one = JobWatch.on(helper, tankless);
        JobWatch two = JobWatch.on(helper, tanked);
        helper.onEachTick(() -> helper.assertTrue(one.pours().isEmpty(), "the tankless crane never holds a pour"));
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    tanked.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    setMudPattern(helper, MultiCraneGameTests.productionAt(helper, station));
                    fill(helper, bayEntity(helper, bayPos), Fluids.WATER, 8000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.controller(helper, line)
                        .availableFluid(WATER), 8000L, "indexed"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    helper.assertTrue(controller.request(helper.absolutePos(output), MUD, 3).isAccepted(), "accepted");
                    helper.assertValueEqual(fluidLine(helper, controller.productionOrders().getFirst()).route(),
                            FluidRoute.TANK, "a tank line");
                })
                .thenWaitUntil(() -> helper.assertTrue(tanked.currentJob().map(TransportJob::type)
                        .filter(JobType.POUR::equals).isPresent(), "the tank crane pours"))
                .thenExecute(() -> helper.assertFalse(two.saw(JobType.FILL) || one.saw(JobType.FILL),
                        "nobody fetches a bucket"))
                .thenSucceed();
    }

    // --- planned waits -------------------------------------------------------------------------------------------------

    /**
     * The controller's goggles name a fluid line's planned wait (issue #70): after an observation the synced summary
     * carries it, through a save-format round trip, and one of the planning lines is "Last planning: {@code reason}",
     * also while the first reason of the run is the {@code NOT_IN_STOCK} of the request waiting for the product.
     */
    private static void assertGogglesName(GameTestHelper helper, WarehouseControllerBlockEntity controller,
            NoJobReason reason) {
        controller.onGoggleObserved();
        CompoundTag synced = new CompoundTag();
        controller.summary().write(synced);
        ControllerGoggleSummary shown = ControllerGoggleSummary.read(synced);
        helper.assertTrue(shown.planReasons().contains(reason),
                "the goggles carry " + reason + ": " + shown.planReasons() + " (last " + shown.lastPlanReason() + ")");
        String lastPlanKey = Wareworks.ID + "." + WareworksLang.GOGGLES_LAST_PLAN;
        String reasonKey = Wareworks.ID + "." + WareworksLang.noJobReasonKey(reason);
        boolean named = false;
        for (LangBuilder line : WarehouseControllerBlockEntity.planLines(shown)) {
            if (line.component().getContents() instanceof TranslatableContents outer && outer.getKey().equals(lastPlanKey)
                    && outer.getArgs().length == 1 && outer.getArgs()[0] instanceof Component argument
                    && argument.getContents() instanceof TranslatableContents inner && inner.getKey().equals(reasonKey))
                named = true;
        }
        helper.assertTrue(named, "a goggle line reads " + lastPlanKey + " with " + reasonKey);
    }

    /**
     * The last tank is taken out right after a tank line was made: the line waits with {@code NO_TANK_CRANE}, no fill
     * trip is ever planned for it, and the order does not time out for twice the short timeout. A tank fitted again is
     * sent with a pour within {@value #POUR_WITHIN} ticks.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void tanklinewaitswithoutatankcrane(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        AtomicLong refitted = new AtomicLong();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(fluidLine(helper, onlyOrder(helper, aisle)).route(), FluidRoute.TANK,
                            "a tank line");
                    aisle.dock().setFluidTankItem(ItemStack.EMPTY);
                    helper.assertFalse(aisle.dock().hasTank(), "and the last tank is out");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(STATION_RACK, DIRT), 3L, "the dirt still comes");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "then nothing");
                    helper.assertTrue(aisle.controller().lastPlanReasons().contains(NoJobReason.NO_TANK_CRANE),
                            "the planner names the missing tank crane: " + aisle.controller().lastPlanReasons());
                    assertGogglesName(helper, aisle.controller(), NoJobReason.NO_TANK_CRANE);
                })
                .thenIdle(2 * SHORT_ORDER_TIMEOUT)
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = onlyOrder(helper, aisle);
                    helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                            "a planned wait does not time out");
                    helper.assertTrue(aisle.controller().tankWaits().contains(order.id()), "it is a tank wait");
                    helper.assertFalse(jobs.saw(JobType.FILL), "no bucket was ever fetched for it");
                    helper.assertTrue(jobs.pours().isEmpty(), "and nothing poured");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    refitted.set(helper.getTick());
                })
                .thenWaitUntil(() -> helper.assertFalse(jobs.pours().isEmpty(), "a pour once a tank is back"))
                .thenExecute(() -> helper.assertTrue(jobs.firstPourTick() - refitted.get() <= POUR_WITHIN,
                        "within " + POUR_WITHIN + " ticks: " + (jobs.firstPourTick() - refitted.get())))
                .thenSucceed();
    }

    /**
     * Both compartments hold honey and lava and no order is open; a water order waits with {@code STATION_TANK_BOUND} past
     * its short deadline. Once the player's pump drains the lava compartment through the top face, the pour is planned.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void boundstationwaitsuntilacompartmentispumpedempty(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    helper.assertValueEqual(station.pourIntoTank(honey(), 500, false), 500, "honey in compartment 1");
                    helper.assertValueEqual(station.pourIntoTank(LAVA, 500, false), 500, "lava in compartment 2");
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(fluidLine(helper, onlyOrder(helper, aisle)).route(), FluidRoute.TANK,
                            "a tank line");
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.stationCount(STATION_RACK, DIRT), 3L, "the dirt comes");
                    helper.assertTrue(aisle.dock().currentJob().isEmpty(), "then nothing");
                    helper.assertTrue(aisle.controller().lastPlanReasons().contains(NoJobReason.STATION_TANK_BOUND),
                            "the planner names the bound station: " + aisle.controller().lastPlanReasons());
                    assertGogglesName(helper, aisle.controller(), NoJobReason.STATION_TANK_BOUND);
                })
                .thenIdle(2 * SHORT_ORDER_TIMEOUT)
                .thenExecute(() -> {
                    helper.assertValueEqual(onlyOrder(helper, aisle).state(),
                            ProductionOrderState.WAITING_FOR_INGREDIENTS, "past its deadline, still waiting");
                    helper.assertTrue(jobs.pours().isEmpty(), "nothing was poured into a third fluid's place");
                    IFluidHandler top = helper.getLevel().getCapability(Capabilities.FluidHandler.BLOCK,
                            aisle.absoluteRackPos(STATION_RACK), Direction.UP);
                    helper.assertTrue(top != null, "the station's top face");
                    FluidStack drained = top.drain(2000, IFluidHandler.FluidAction.EXECUTE);
                    helper.assertTrue(LAVA.matches(drained) && drained.getAmount() == 500,
                            "the pump drains the lava: " + drained);
                })
                .thenWaitUntil(() -> helper.assertTrue(jobs.pours().stream().anyMatch(job ->
                        job.target().equals(STATION_RACK) && job.plannedAmount() == 750),
                        "the water is poured into the emptied compartment"))
                .thenSucceed();
    }

    /**
     * Review fix: a tank crane that cannot take a job is a planned wait only while a pour of the line could otherwise be
     * planned. The only tank crane stands (motor off) and the bays hold no water at all: the line's deadline runs and
     * the order times out, however long the crane stands.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void tanklinewithoutfluidtimesoutwhilethetankcranestands(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true);
        AtomicReference<UUID> order = new AtomicReference<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    aisle.motor().generatedSpeed.setValue(0);
                    helper.assertValueEqual(aisle.controller().tankBayFluid(WATER), 0L, "no water in any bay");
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().canAcceptJob(), "the tank crane stands"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> tankOnly = tankOnlyOrder(STATION_RACK, 500,
                            helper.getLevel().getGameTime() + SHORT_ORDER_TIMEOUT);
                    order.set(tankOnly.id());
                    helper.assertTrue(aisle.controller().addProductionOrderForTest(tankOnly), "a tank line of 500 mB");
                    helper.assertFalse(aisle.controller().tankWaits().contains(tankOnly.id()),
                            "no water to pour: not a planned wait");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(onlyOrder(helper, aisle).state(),
                        ProductionOrderState.TIMED_OUT, "the order times out"))
                .thenExecute(() -> helper.assertValueEqual(onlyOrder(helper, aisle).id(), order.get(), "that order"))
                .thenSucceed();
    }

    /**
     * The control of {@link #tanklinewithoutfluidtimesoutwhilethetankcranestands}: the same standing tank crane with water
     * in the bay is a planned wait, and the order is still waiting at twice its short deadline.
     */
    @GameTest(template = AISLE_16X10X7, batch = TIMEOUT_BATCH, timeoutTicks = TIMEOUT_TICKS)
    public static void tanklinewaitswhilethetankcranestands(GameTestHelper helper) {
        ConfigOverrides.set(helper, WareworksConfig.SERVER.productionOrderTimeoutTicks, SHORT_ORDER_TIMEOUT);
        AisleFixture aisle = warehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 1000);
                    aisle.motor().generatedSpeed.setValue(0);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.controller().tankBayFluid(WATER), 1000L, "the water is indexed");
                    helper.assertFalse(aisle.dock().canAcceptJob(), "the tank crane stands");
                })
                .thenExecute(() -> helper.assertTrue(aisle.controller().addProductionOrderForTest(tankOnlyOrder(
                        STATION_RACK, 500, helper.getLevel().getGameTime() + SHORT_ORDER_TIMEOUT)),
                        "a tank line of 500 mB"))
                .thenIdle(2 * SHORT_ORDER_TIMEOUT)
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = onlyOrder(helper, aisle);
                    helper.assertValueEqual(order.state(), ProductionOrderState.WAITING_FOR_INGREDIENTS,
                            "a pour could be planned once the crane turns: it waits");
                    helper.assertTrue(aisle.controller().tankWaits().contains(order.id()), "as a tank wait");
                })
                .thenSucceed();
    }

    /**
     * Water residue in compartment 1 and a lava pour on its way to compartment 2 (its crane stopped on the way): a honey
     * line made now has no compartment ({@code tankStationRoom} answers −1), waits as a tank wait, and the only fluid
     * claimed at the station is lava.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void thirdfluidwaitswhiletwoareinbound(GameTestHelper helper) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        for (RackPosition bay : List.of(BAY_RACK, LAVA_BAY_RACK, HONEY_BAY_RACK))
            helper.setBlock(aisle.rackPos(bay), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                    .setValue(FluidBayBlock.FACING, aisle.sideDirection(bay)));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(TEST_RPM);
        aisle.storage(DIRT_RACK, DIRT.toStack(64));
        aisle.storage(BUCKET_RACK);
        aisle.input(INPUT_RACK);
        aisle.output(OUTPUT_RACK);
        aisle.production(STATION_RACK);
        AtomicBoolean stopped = new AtomicBoolean();
        helper.onEachTick(() -> {
            // The crane is stopped on its way to the lava bay the tick its pour is assigned.
            if (!stopped.get() && aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR).isPresent()) {
                aisle.motor().generatedSpeed.setValue(0);
                stopped.set(true);
            }
        });
        AtomicInteger honeyOrder = new AtomicInteger();
        List<UUID> honeyOrders = new ArrayList<>();
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    WarehouseProductionBlockEntity station = aisle.productionAt(STATION_RACK);
                    pattern(helper, station, 0, MAGMA, LAVA_ID, 100);
                    pattern(helper, station, 1, HONEY_BLOCK, HONEY_ID, 100);
                    helper.assertValueEqual(station.pourIntoTank(WATER, 500, false), 500, "water residue");
                    fill(helper, bayAt(helper, aisle, LAVA_BAY_RACK), Fluids.LAVA, 4000);
                    fill(helper, bayAt(helper, aisle, HONEY_BAY_RACK), AllFluids.HONEY.get().getSource(), 4000);
                })
                .thenWaitUntil(() -> {
                    helper.assertValueEqual(aisle.controller().availableFluid(LAVA), 4000L, "lava indexed");
                    helper.assertValueEqual(aisle.controller().availableFluid(honey()), 4000L, "honey indexed");
                })
                .thenExecute(() -> order(helper, aisle, MAGMA, 10))
                .thenWaitUntil(() -> helper.assertTrue(stopped.get(), "the lava pour is on its way"))
                .thenExecute(() -> {
                    order(helper, aisle, HONEY_BLOCK, 10);
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    for (ProductionOrder<ItemKey, RackPosition> order : controller.productionOrders()) {
                        if (order.result().equals(HONEY_BLOCK)) {
                            honeyOrders.add(order.id());
                            honeyOrder.incrementAndGet();
                            helper.assertValueEqual(fluidLine(helper, order).route(), FluidRoute.TANK, "honey by tank");
                        }
                    }
                    helper.assertValueEqual(honeyOrder.get(), 1, "one honey order");
                    PourLedger<ItemKey, FluidKey, RackPosition> pours = controller.pourLedger();
                    helper.assertValueEqual(pours.inboundFluids(STATION_RACK), Set.of(LAVA),
                            "the lava pour claims the empty compartment");
                    helper.assertValueEqual(controller.tankStationRoom(STATION_RACK, honey(), pours), -1L,
                            "honey has no compartment left");
                    helper.assertValueEqual(controller.tankStationRoom(STATION_RACK, LAVA, pours), 1000L,
                            "lava has its compartment less its own pour");
                    helper.assertValueEqual(controller.tankStationRoom(STATION_RACK, WATER, pours), 1500L,
                            "water keeps its own");
                    helper.assertTrue(controller.tankWaits().containsAll(honeyOrders), "honey waits");
                })
                .thenSucceed();
    }

    // --- booking -----------------------------------------------------------------------------------------------------

    /**
     * One bay of 1250 mB, a terminal's water-bucket request and a tank line of 750 mB at once: the fill takes its 1000 mB
     * and no pour is ever sized past what the bay holds net of it. Every tick: the water is in the bay, a bucket or a
     * tank, never in two places.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void bayshareisnotoverbooked(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        aisle.terminal(TERMINAL_RACK);
        FluidBayBlockEntity bay = bayAt(helper, aisle, BAY_RACK);
        Map<FluidKey, Long> fluid = FluidCensus.of();
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        AtomicInteger largestPour = new AtomicInteger();
        helper.onEachTick(() -> {
            FluidCensus.assertEquals(helper, fluid, "the water is in the bay, a bucket or a tank");
            aisle.dock().currentJob().filter(job -> job.type() == JobType.POUR && !job.picked()).ifPresent(job -> {
                largestPour.accumulateAndGet(job.plannedAmount(), Math::max);
                long fills = aisle.controller().fillLedger().reservedAtBay(BAY_RACK);
                helper.assertTrue(job.plannedAmount() + fills <= bay.millibuckets(),
                        "a pour never takes what the bay does not have: " + job.plannedAmount() + " + " + fills
                                + " > " + bay.millibuckets());
            });
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(bay.fill(new FluidStack(Fluids.WATER, 1250), false), 1250, "1250 mB");
                    FluidCensus.change(fluid, WATER, 1250);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 1250L,
                        "indexed"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = aisle.controller();
                    RequestResult fillRequest = controller.requestFillContainers(aisle.absoluteRackPos(TERMINAL_RACK),
                            WATER_BUCKET, 1, RequestQueue.NO_AMOUNT_LIMIT, StockAccess.PLAYER);
                    helper.assertTrue(fillRequest.isAccepted(), "one water bucket at the terminal: " + fillRequest);
                    helper.assertTrue(controller.addProductionOrderForTest(tankOrder(STATION_RACK, 750, 3)),
                            "and a tank line of 750 mB at the same time");
                    helper.assertValueEqual(controller.availableFluid(WATER), 0L,
                            "1000 mB owed to the fill and 750 to the line: nothing more to promise");
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 750L, "the line owes 750");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(TERMINAL_RACK, WATER_BUCKET), 1L,
                        "the bucket is filled and delivered"))
                .thenWaitUntil(() -> helper.assertFalse(jobs.pours().isEmpty(), "then the pour is planned"))
                .thenExecute(() -> {
                    helper.assertTrue(largestPour.get() <= 250, "never more than the 250 mB left: " + largestPour);
                    helper.assertValueEqual(largestPour.get(), 250, "and exactly that");
                })
                .thenSucceed();
    }

    /**
     * Two tank cranes, one bay of 750 mB in the middle and two tank lines of 500 mB at stations at either end: the first
     * pour planned reserves its 500 at the bay ({@link PourLedger#reservedAtBay}), so the second is sized to the 250
     * left. While both are on their way the pours total exactly 750, no fluid is left to plan for the rest, which waits,
     * and on every tick the unpicked pours never promise more than the bay holds. Item and fluid census exact throughout.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void twotanklinesshareonebay(GameTestHelper helper) {
        MultiCraneGameTests.Line line = new MultiCraneGameTests.Line(3, 13);
        BlockPos bayPos = line.rack(7, Side.LEFT);
        helper.setBlock(bayPos, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, MultiCraneGameTests.Line.away(Side.LEFT)));
        MultiCraneGameTests.build(helper, line, true);
        BlockPos west = line.rack(2, Side.RIGHT);
        BlockPos east = line.rack(12, Side.RIGHT);
        for (BlockPos station : List.of(west, east))
            helper.setBlock(station, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                    .setValue(WarehouseProductionBlock.FACING, Direction.NORTH));
        if (!MultiCraneGameTests.severalCranes()) {
            MultiCraneGameTests.assertLegacy(helper, line);
            return;
        }
        StackerCraneBlockEntity one = MultiCraneGameTests.crane(helper, line.dock());
        StackerCraneBlockEntity two = MultiCraneGameTests.crane(helper, line.memberDock());
        AtomicReference<Map<ItemKey, Long>> items = new AtomicReference<>();
        Map<FluidKey, Long> fluid = FluidCensus.of();
        AtomicReference<RackPosition> bayRack = new AtomicReference<>();
        Set<Integer> pairs = new HashSet<>();
        AtomicLong restAtPair = new AtomicLong(-1L);
        AtomicLong owedAtPair = new AtomicLong(-1L);
        helper.onEachTick(() -> {
            if (items.get() == null)
                return;
            ItemCensus.assertEquals(helper, items.get(), "no item moves");
            FluidCensus.assertEquals(helper, fluid, "the water is in the bay or a tank");
            FluidBayBlockEntity bay = bayEntity(helper, bayPos);
            List<TransportJob<ItemKey, RackPosition>> unpicked = new ArrayList<>();
            for (StackerCraneBlockEntity crane : List.of(one, two))
                crane.currentJob().filter(job -> job.type() == JobType.POUR && !job.picked()
                        && job.source().equals(bayRack.get())).ifPresent(unpicked::add);
            int promised = unpicked.stream().mapToInt(TransportJob::plannedAmount).sum();
            helper.assertTrue(promised <= bay.millibuckets(), "the pours on their way promise no more than the bay"
                    + " holds: " + promised + " > " + bay.millibuckets());
            for (TransportJob<ItemKey, RackPosition> job : unpicked)
                helper.assertTrue(job.plannedAmount() <= 500, "no pour is larger than its line: " + job);
            if (unpicked.size() == 2 && pairs.isEmpty()) {
                pairs.add(promised);
                WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                restAtPair.set(controller.tankBayFluid(WATER));
                owedAtPair.set(controller.pourLedger().owedFluid(WATER));
            }
        });
        helper.startSequence()
                .thenWaitUntil(() -> MultiCraneGameTests.assertReady(helper, line))
                .thenExecute(() -> {
                    one.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    two.setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    for (BlockPos station : List.of(west, east))
                        setMudPattern(helper, MultiCraneGameTests.productionAt(helper, station));
                    fill(helper, bayEntity(helper, bayPos), Fluids.WATER, 750);
                    FluidCensus.change(fluid, WATER, 750);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(MultiCraneGameTests.controller(helper, line)
                        .availableFluid(WATER), 750L, "indexed"))
                .thenExecute(() -> {
                    WarehouseControllerBlockEntity controller = MultiCraneGameTests.controller(helper, line);
                    bayRack.set(controller.locationAt(helper.absolutePos(bayPos)).orElseThrow().position());
                    long deadline = helper.getLevel().getGameTime() + 100_000L;
                    for (BlockPos station : List.of(west, east)) {
                        RackPosition rack = controller.locationAt(helper.absolutePos(station)).orElseThrow()
                                .position();
                        helper.assertTrue(controller.addProductionOrderForTest(tankOnlyOrder(rack, 500, deadline)),
                                "a tank line of 500 mB at " + rack);
                    }
                    helper.assertValueEqual(controller.pourLedger().owedFluid(WATER), 1000L, "1000 mB owed");
                    items.set(ItemCensus.take(helper));
                })
                .thenWaitUntil(() -> helper.assertFalse(pairs.isEmpty(), "both tank cranes pour at once"))
                .thenExecute(() -> {
                    helper.assertValueEqual(pairs, Set.of(750), "the two pours total the bay's 750 mB");
                    helper.assertValueEqual(restAtPair.get(), 0L, "nothing is left to plan for the rest");
                    helper.assertValueEqual(owedAtPair.get(), 1000L, "both lines still owe all of it");
                })
                .thenSucceed();
    }

    /**
     * A bucket line made without a tank crane keeps its route after a tank is fitted and after a save: it is still served
     * by a fill trip. The next order of the same pattern is a tank line.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void savedbucketlinestaysbucketafteratankisfitted(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, false);
        aisle.production(SECOND_STATION_RACK);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        AtomicBoolean fitted = new AtomicBoolean();
        Set<JobType> afterFitting = new HashSet<>();
        helper.onEachTick(() -> {
            if (fitted.get())
                aisle.dock().currentJob().map(TransportJob::type).ifPresent(afterFitting::add);
        });
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    setMudPattern(helper, aisle.productionAt(SECOND_STATION_RACK));
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(fluidLine(helper, onlyOrder(helper, aisle)).route(), FluidRoute.BUCKET,
                            "made without a tank crane: buckets");
                    aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
                    fitted.set(true);
                    WarehouseControllerBlockEntity copy = loadCopy(helper, aisle.controller());
                    SupplyLine<ItemKey> saved = fluidLine(helper, copy.productionOrders().getFirst());
                    helper.assertValueEqual(saved.route(), FluidRoute.BUCKET, "saved and loaded: still buckets");
                    helper.assertValueEqual(saved.required(), 1, "one container");
                })
                .thenWaitUntil(() -> helper.assertTrue(afterFitting.contains(JobType.FILL),
                        "the old line is served by a fill trip although a tank is fitted"))
                .thenExecute(() -> {
                    helper.assertTrue(jobs.pours().isEmpty(), "and never by a pour");
                    UUID first = onlyOrder(helper, aisle).id();
                    order(helper, aisle, MUD, 3);
                    ProductionOrder<ItemKey, RackPosition> second = aisle.controller().productionOrders().stream()
                            .filter(order -> !order.id().equals(first)).findFirst().orElseThrow();
                    helper.assertValueEqual(fluidLine(helper, second).route(), FluidRoute.TANK,
                            "the next order goes by tank");
                    helper.assertValueEqual(fluidLine(helper, second).required(), 750, "in millibuckets");
                })
                .thenSucceed();
    }

    /**
     * 500 mB of water stand in the station's compartment with no order open and the bay holds only 250 mB: an order that
     * needs 750 mB is planned, counts the 500 mB as delivered, and the one pour is 250 mB.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void residueisusedfirst(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.productionAt(STATION_RACK).pourIntoTank(WATER, 500, false), 500,
                            "500 mB left over in the station");
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 250);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 250L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    SupplyLine<ItemKey> water = fluidLine(helper, onlyOrder(helper, aisle));
                    helper.assertValueEqual(water.route(), FluidRoute.TANK, "a tank line");
                    helper.assertValueEqual(water.required(), 750, "of 750 mB");
                    helper.assertValueEqual(water.delivered(), 500, "the residue is used first");
                    helper.assertValueEqual(water.credited(), 500, "and no trip brought it");
                    helper.assertFalse(onlyOrder(helper, aisle).machineMayWork(), "so the order has not begun");
                })
                .thenWaitUntil(() -> helper.assertFalse(jobs.pours().isEmpty(), "the rest is poured"))
                .thenExecute(() -> helper.assertTrue(jobs.pours().stream().allMatch(job -> job.plannedAmount() == 250),
                        "in one pour of 250 mB: " + jobs.pours()))
                .thenSucceed();
    }

    /**
     * Final review fix: residue credited to a new order is no handed-over ingredient. The order is cancelled before any
     * crane trip: it did not lose ingredients, mud production is not paused, and the 500 mB stay in the compartment.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void cancelledorderwithresiduepausesnothing(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.productionAt(STATION_RACK).pourIntoTank(WATER, 500, false), 500,
                            "500 mB left over in the station");
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    // Cancelled in the tick it was made, before any crane trip.
                    order(helper, aisle, MUD, 3);
                    ProductionOrder<ItemKey, RackPosition> order = onlyOrder(helper, aisle);
                    helper.assertValueEqual(fluidLine(helper, order).delivered(), 500, "credited with the residue");
                    helper.assertValueEqual(order.lostIngredients(), 0, "nothing handed over");
                    helper.assertTrue(aisle.controller().cancelProductionOrder(order.id()).isPresent(), "cancelled");
                })
                .thenExecute(() -> {
                    helper.assertTrue(aisle.controller().stockRulePause(MUD).isEmpty(),
                            "mud production is not paused: " + aisle.controller().stockRulePause(MUD));
                    helper.assertValueEqual(aisle.productionAt(STATION_RACK).residue(WATER), 500L,
                            "the residue stays for the next order");
                })
                .thenSucceed();
    }

    /** A tank line is saved with its route, its millibuckets and what was delivered, and loads back exactly. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void routesurvivessaveandload(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertValueEqual(aisle.productionAt(STATION_RACK).pourIntoTank(WATER, 100, false), 100,
                            "a little residue, so something is delivered");
                    fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000);
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    SupplyLine<ItemKey> live = fluidLine(helper, onlyOrder(helper, aisle));
                    CompoundTag tag = aisle.controller().saveWithFullMetadata(helper.getLevel().registryAccess());
                    SupplyLine<ItemKey> loaded = fluidLine(helper,
                            loadCopy(helper, aisle.controller(), tag).productionOrders().getFirst());
                    helper.assertValueEqual(loaded.route(), FluidRoute.TANK, "the route");
                    helper.assertValueEqual(loaded.required(), 750, "the millibuckets");
                    helper.assertValueEqual(loaded.delivered(), 100, "what was delivered");
                    helper.assertValueEqual(loaded.credited(), 100, "all of it residue");
                    helper.assertValueEqual(loaded, live, "the whole line");
                    // A save from before ADR-093 has no route: the same line reads back as a bucket line.
                    tag.getList("ProductionOrders", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(0)
                            .getList("Lines", net.minecraft.nbt.Tag.TAG_COMPOUND).getCompound(1).remove("Route");
                    helper.assertValueEqual(fluidLine(helper, loadCopy(helper, aisle.controller(), tag)
                            .productionOrders().getFirst()).route(), FluidRoute.BUCKET, "no route tag is buckets");
                })
                .thenSucceed();
    }

    /** An open tank line owes its millibuckets the moment it exists, before any pump: 8000 − 750 are left to promise. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void availablefluidcountsopentanklines(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> {
                    order(helper, aisle, MUD, 3);
                    helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L - 750L,
                            "750 mB are owed to the tank line");
                    helper.assertTrue(aisle.controller().fillLedger().isEmpty(), "and none of it to a bucket");
                })
                .thenSucceed();
    }

    // --- what stays by bucket ----------------------------------------------------------------------------------------

    /** A terminal's water-bucket request is a fill request with a tank crane present too: a fill trip, never a pour. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void terminalfluidrequeststaysbucketwithatankcrane(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        aisle.terminal(TERMINAL_RACK);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "indexed"))
                .thenExecute(() -> helper.assertTrue(aisle.controller().requestFillContainers(
                        aisle.absoluteRackPos(TERMINAL_RACK), WATER_BUCKET, 1, RequestQueue.NO_AMOUNT_LIMIT,
                        StockAccess.PLAYER).isAccepted(), "a water bucket at the terminal"))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.stationCount(TERMINAL_RACK, WATER_BUCKET), 1L,
                        "filled and delivered"))
                .thenExecute(() -> {
                    helper.assertTrue(jobs.saw(JobType.FILL), "by a fill trip");
                    helper.assertTrue(jobs.pours().isEmpty(), "never a pour");
                })
                .thenSucceed();
    }

    /** A station of an Ender Recipe Selector still refuses a fluid cell with {@code FLUID_FAR} beside a tank crane. */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void enderselectorstaysfluidfarwithatankcrane(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        aisle.production(SECOND_STATION_RACK);
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.dock().hasTank(), "a tank crane");
                    WarehouseProductionBlockEntity far = aisle.productionAt(SECOND_STATION_RACK);
                    setMudPattern(helper, far);
                    helper.assertValueEqual(far.setSelectorMode(SelectorMode.SLIPS,
                            Optional.of(SelectorMachine.Kind.MIXER_BASIN)),
                            WarehouseProductionBlockEntity.SelectorModeChange.ACCEPTED, "an Ender selector");
                    helper.assertValueEqual(far.selectorCheck(0), Optional.of(SelectorRecipeCheck.Verdict.FLUID_FAR),
                            "its fluid cell is refused as before");
                    helper.assertValueEqual(far.activePatterns().size(), 0, "and never offered");
                })
                .thenSucceed();
    }

    /**
     * Automatic restocking orders a pattern with a fluid cell beside a tank crane (issue #83, D2): one restock order
     * whose water line goes by tank, 8 x 250 mB; the crane pours it and never fetches a bucket, and the rule then says
     * its order is open.
     * <p>
     * <b>Teeth:</b> leave patterns with a fluid cell out of the item decision again and nothing is ordered; start the
     * plan's root as an ordinary order and it is not a restock order.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void restockordersfluidpatternsbytank(GameTestHelper helper) {
        AisleFixture aisle = warehouse(helper, true);
        RackPosition keeperRack = LAVA_BAY_RACK; // a free rack position in this test
        aisle.stockKeeper(keeperRack);
        JobWatch jobs = JobWatch.on(helper, aisle.dock());
        helper.startSequence()
                .thenWaitUntil(() -> ready(helper, aisle))
                .thenExecute(() -> fill(helper, bayAt(helper, aisle, BAY_RACK), Fluids.WATER, 8000))
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().availableFluid(WATER), 8000L,
                        "the water is indexed"))
                .thenExecute(() -> {
                    var keeper = aisle.stockKeeperAt(keeperRack);
                    keeper.editRule(0, StockKeeperRules.FIELD_ITEM, MUD, 0L);
                    keeper.editRule(0, StockKeeperRules.FIELD_MINIMUM, null, 8L);
                })
                .thenWaitUntil(() -> helper.assertFalse(aisle.controller().productionOrders().isEmpty(),
                        "the rule orders"))
                .thenExecute(() -> {
                    ProductionOrder<ItemKey, RackPosition> order = onlyOrder(helper, aisle);
                    helper.assertTrue(order.isRestock(), "a restock order");
                    helper.assertTrue(order.makes(Made.item(MUD)), "for mud");
                    SupplyLine<ItemKey> water = fluidLine(helper, order);
                    helper.assertValueEqual(water.route(), FluidRoute.TANK, "the tank crane serves it");
                    helper.assertValueEqual(water.required(), 8 * 250, "8 x 250 mB");
                })
                .thenWaitUntil(() -> helper.assertValueEqual(aisle.controller().restockOutcomeOf(MUD),
                        RestockOutcome.ORDER_OPEN, "the rule says its order is open"))
                .thenWaitUntil(() -> helper.assertFalse(jobs.pours().isEmpty(), "the crane pours the water"))
                .thenExecute(() -> {
                    helper.assertFalse(jobs.saw(JobType.FILL), "and never fetches a bucket");
                    helper.assertValueEqual(aisle.controller().productionOrders().size(), 1, "still one order");
                })
                .thenSucceed();
    }

    // --- helpers -------------------------------------------------------------------------------------------------------

    /** Every job a crane held, recorded each tick; pour trips by id with the tick they were first seen. */
    static final class JobWatch {
        private final Set<JobType> seen = new HashSet<>();
        private final Map<UUID, TransportJob<ItemKey, RackPosition>> pours = new java.util.LinkedHashMap<>();
        private long firstPourTick = -1L;

        static JobWatch on(GameTestHelper helper, StackerCraneBlockEntity crane) {
            JobWatch watch = new JobWatch();
            helper.onEachTick(() -> crane.currentJob().ifPresent(job -> {
                watch.seen.add(job.type());
                if (job.type() == JobType.POUR && !watch.pours.containsKey(job.id())) {
                    watch.pours.put(job.id(), job);
                    if (watch.firstPourTick < 0)
                        watch.firstPourTick = helper.getTick();
                }
            }));
            return watch;
        }

        boolean saw(JobType type) {
            return seen.contains(type);
        }

        Set<JobType> seen() {
            return Set.copyOf(seen);
        }

        List<TransportJob<ItemKey, RackPosition>> pours() {
            return List.copyOf(pours.values());
        }

        long firstPourTick() {
            return firstPourTick;
        }
    }

    static AisleFixture warehouse(GameTestHelper helper, boolean tank) {
        AisleFixture aisle = new AisleFixture(helper, AISLE_Z, RAILS);
        helper.setBlock(aisle.rackPos(BAY_RACK), WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, aisle.sideDirection(BAY_RACK)));
        aisle.build(true);
        aisle.motor().generatedSpeed.setValue(TEST_RPM);
        aisle.storage(DIRT_RACK, DIRT.toStack(64));
        aisle.storage(BUCKET_RACK, new ItemStack(Items.BUCKET, 16));
        aisle.input(INPUT_RACK);
        aisle.output(OUTPUT_RACK);
        aisle.production(STATION_RACK);
        setMudPattern(helper, aisle.productionAt(STATION_RACK));
        if (tank)
            aisle.dock().setFluidTankItem(WareworksItems.CRANE_FLUID_TANK.asStack());
        return aisle;
    }

    static void ready(GameTestHelper helper, AisleFixture aisle) {
        WarehouseControllerBlockEntity controller = aisle.controller();
        helper.assertValueEqual(controller.status(), ControllerStatus.READY, "controller status");
        helper.assertFalse(controller.isMembershipDirty(), "membership processed");
        helper.assertValueEqual(controller.pendingSnapshotCount(), 0, "storage locations read");
        helper.assertTrue(aisle.dock().isControllerLinked(), "dock linked");
    }

    /** One dirt and 250 mB of water make one mud. */
    static void setMudPattern(GameTestHelper helper, WarehouseProductionBlockEntity station) {
        helper.assertTrue(station.setPatternEntry(0, 0, DIRT, 1), "dirt");
        helper.assertTrue(station.setPatternEntry(0, ProductionPatterns.RESULT_ENTRY, MUD, 1), "makes mud");
        helper.assertValueEqual(station.editFluidCell(0, 0, WATER_ID, 250),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "from 250 mB of water");
    }

    /** Pattern {@code slot}: one dirt and {@code mb} of {@code fluid} make one {@code result}. */
    static void pattern(GameTestHelper helper, WarehouseProductionBlockEntity station, int slot, ItemKey result,
            String fluid, int mb) {
        helper.assertTrue(station.setPatternEntry(slot, 0, DIRT, 1), "dirt");
        helper.assertTrue(station.setPatternEntry(slot, ProductionPatterns.RESULT_ENTRY, result, 1), "makes " + result);
        helper.assertValueEqual(station.editFluidCell(slot, 0, fluid, mb),
                WarehouseProductionBlockEntity.EditOutcome.CHANGED, "from " + mb + " mB of " + fluid);
    }

    private static FluidKey honey() {
        return FluidKey.of(AllFluids.HONEY.get().getSource());
    }

    static FluidBayBlockEntity bayAt(GameTestHelper helper, AisleFixture aisle, RackPosition rack) {
        return bayEntity(helper, aisle.rackPos(rack));
    }

    static FluidBayBlockEntity bayEntity(GameTestHelper helper, BlockPos pos) {
        FluidBayBlockEntity be = WareworksBlockEntityTypes.FLUID_BAY.getNullable(helper.getLevel(),
                helper.absolutePos(pos));
        if (be == null) {
            helper.fail("missing fluid bay block entity", pos);
            throw new IllegalStateException("unreachable");
        }
        return be;
    }

    static void fill(GameTestHelper helper, FluidBayBlockEntity bay, Fluid fluid, int amount) {
        helper.assertValueEqual(bay.fill(new FluidStack(fluid, amount), false), amount, "the bay took the fluid");
    }

    static void order(GameTestHelper helper, AisleFixture aisle, ItemKey result, int amount) {
        RequestResult request = aisle.controller().request(aisle.absoluteRackPos(OUTPUT_RACK), result, amount);
        helper.assertTrue(request.isAccepted(), "the order is accepted: " + request);
        helper.assertValueEqual(request.producing(), amount, "all of it is made");
    }

    static ProductionOrder<ItemKey, RackPosition> onlyOrder(GameTestHelper helper, AisleFixture aisle) {
        List<ProductionOrder<ItemKey, RackPosition>> orders = aisle.controller().productionOrders();
        helper.assertValueEqual(orders.size(), 1, "exactly one order");
        return orders.getFirst();
    }

    static SupplyLine<ItemKey> fluidLine(GameTestHelper helper, ProductionOrder<ItemKey, RackPosition> order) {
        Optional<SupplyLine<ItemKey>> line = order.lines().stream().filter(SupplyLine::isFluid).findFirst();
        if (line.isEmpty()) {
            helper.fail("the order has no fluid line: " + order.lines());
            throw new IllegalStateException("unreachable");
        }
        return line.get();
    }

    /** A mud order made by hand: {@code dirt} dirt and a tank line of {@code mb} of water. */
    private static ProductionOrder<ItemKey, RackPosition> tankOrder(RackPosition station, int mb, int dirt) {
        List<SupplyLine<ItemKey>> lines = List.of(
                new SupplyLine<>(UUID.randomUUID(), DIRT, dirt, 0),
                new SupplyLine<>(UUID.randomUUID(), WATER_BUCKET, mb, 0, Optional.empty(), Optional.of(WATER_ID),
                        FluidRoute.TANK));
        return new ProductionOrder<>(UUID.randomUUID(), station, MUD, dirt, lines,
                ProductionOrderState.WAITING_FOR_INGREDIENTS, Long.MAX_VALUE / 2, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.empty(), 0);
    }

    /** A mud order made by hand whose only line is a tank line of {@code mb} of water, due at {@code deadline}. */
    private static ProductionOrder<ItemKey, RackPosition> tankOnlyOrder(RackPosition station, int mb, long deadline) {
        List<SupplyLine<ItemKey>> lines = List.of(new SupplyLine<>(UUID.randomUUID(), WATER_BUCKET, mb, 0,
                Optional.empty(), Optional.of(WATER_ID), FluidRoute.TANK));
        return new ProductionOrder<>(UUID.randomUUID(), station, MUD, Math.max(1, mb / 250), lines,
                ProductionOrderState.WAITING_FOR_INGREDIENTS, deadline, 0L, 0L, Optional.empty(), 0L, false,
                Optional.empty(), Optional.empty(), 0);
    }

    private static WarehouseControllerBlockEntity loadCopy(GameTestHelper helper, WarehouseControllerBlockEntity live) {
        HolderLookup.Provider registries = helper.getLevel().registryAccess();
        return loadCopy(helper, live, live.saveWithFullMetadata(registries));
    }

    private static WarehouseControllerBlockEntity loadCopy(GameTestHelper helper, WarehouseControllerBlockEntity live,
            CompoundTag tag) {
        BlockEntity loaded = BlockEntity.loadStatic(live.getBlockPos(), live.getBlockState(), tag,
                helper.getLevel().registryAccess());
        if (!(loaded instanceof WarehouseControllerBlockEntity controller)) {
            helper.fail("a saved controller must load again as one");
            return live;
        }
        return controller;
    }
}
