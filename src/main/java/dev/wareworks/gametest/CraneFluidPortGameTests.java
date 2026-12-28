package dev.wareworks.gametest;

import static dev.wareworks.gametest.CraneTankPlanGameTests.BAY_RACK;
import static dev.wareworks.gametest.WareworksGameTests.AISLE_16X10X7;
import static dev.wareworks.gametest.WareworksGameTests.EMPTY_7X5X7;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import dev.wareworks.Wareworks;
import dev.wareworks.content.fluid.CraneFluidPort;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.WarehouseProductionBlock;
import dev.wareworks.content.station.WarehouseProductionBlockEntity;
import dev.wareworks.content.storage.FluidBayBlock;
import dev.wareworks.content.storage.FluidBayBlockEntity;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.crane.CranePhase;
import dev.wareworks.core.job.JobType;
import dev.wareworks.core.job.TransportJob;
import dev.wareworks.core.warehouse.LocationKind;
import dev.wareworks.registry.WareworksBlockEntityTypes;
import dev.wareworks.registry.WareworksBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * GameTests of the one interface the crane pumps and pours through (issue #77, ADR-094, Task 2):
 * {@link CraneFluidPort}. A fluid bay answers through its ungated fill and drain, a production station takes fluid and
 * never gives any back (ADR-093 D3), and the pump of a delivery trip stays all or nothing, like a pour trip's. The
 * fluid census holds in every test.
 */
@GameTestHolder(Wareworks.ID)
@PrefixGameTestTemplate(false)
public final class CraneFluidPortGameTests {
    private static final int TIMEOUT_TICKS = 2400;
    private static final BlockPos LONE = new BlockPos(3, 1, 3);
    private static final FluidKey WATER = FluidKey.of(Fluids.WATER);
    private static final FluidKey LAVA = FluidKey.of(Fluids.LAVA);
    private static final ItemKey WATER_BUCKET = ItemKey.of(Items.WATER_BUCKET);
    private static final int DELIVERY_MB = 1000;
    private static final int LEFT_MB = 600;

    private CraneFluidPortGameTests() {
    }

    /**
     * A copper bay with 2000 mB of water is a port: it offers exactly the water asked for and nothing of lava, takes a
     * pour of water, and an executed drain and pour leave 1750 mB, the fluid census following every step.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void bayAnswersAsAPort(GameTestHelper helper) {
        helper.setBlock(LONE, WareworksBlocks.FLUID_BAY_COPPER.getDefaultState()
                .setValue(FluidBayBlock.FACING, Direction.NORTH));
        FluidBayBlockEntity bay = WareworksBlockEntityTypes.FLUID_BAY.getNullable(helper.getLevel(),
                helper.absolutePos(LONE));
        helper.assertTrue(bay != null, "a fluid bay stands there");
        helper.assertTrue(bay instanceof CraneFluidPort, "a fluid bay is a crane fluid port");
        helper.assertValueEqual(bay.fill(new FluidStack(Fluids.WATER, 2000), false), 2000, "the bay took the water");
        Map<FluidKey, Long> fluid = FluidCensus.of(WATER, 2000);
        FluidCensus.assertEquals(helper, fluid, "the bay holds 2000 mB of water");

        CraneFluidPort port = bay;
        helper.assertValueEqual(port.craneDrain(WATER, 750, true), 750, "750 mB of water are offered");
        helper.assertValueEqual(port.craneDrain(LAVA, 750, true), 0, "no lava is offered from a water bay");
        helper.assertValueEqual(port.craneDrain(WATER, 0, true), 0, "nothing for nothing");
        helper.assertValueEqual(port.cranePour(WATER, 500, true), 500, "a pour of 500 mB of water fits");
        helper.assertValueEqual(port.cranePour(LAVA, 500, true), 0, "lava never goes into a water bay");
        FluidCensus.assertEquals(helper, fluid, "simulations moved nothing");

        helper.assertValueEqual(port.craneDrain(WATER, 750, false), 750, "750 mB pumped");
        FluidCensus.change(fluid, WATER, -750);
        FluidCensus.assertEquals(helper, fluid, "after the pump");
        helper.assertValueEqual(port.cranePour(WATER, 500, false), 500, "500 mB poured back");
        FluidCensus.change(fluid, WATER, 500);
        FluidCensus.assertEquals(helper, fluid, "after the pour");
        helper.assertValueEqual(bay.millibuckets(), 1750, "the bay holds 1750 mB");
        helper.succeed();
    }

    /**
     * A production station's compartment preset through {@code pourIntoTank} gives nothing back to a crane, of any
     * fluid, simulated or not (ADR-093 D3); a pour through the port still lands in the compartment.
     */
    @GameTest(template = EMPTY_7X5X7)
    public static void stationNeverGivesFluidBack(GameTestHelper helper) {
        helper.setBlock(LONE, WareworksBlocks.WAREHOUSE_PRODUCTION.getDefaultState()
                .setValue(WarehouseProductionBlock.FACING, Direction.NORTH));
        WarehouseProductionBlockEntity station = WareworksBlockEntityTypes.WAREHOUSE_PRODUCTION
                .getNullable(helper.getLevel(), helper.absolutePos(LONE));
        helper.assertTrue(station != null, "a production station stands there");
        helper.assertTrue(station instanceof CraneFluidPort, "a production station is a crane fluid port");
        helper.assertValueEqual(station.pourIntoTank(WATER, 1000, false), 1000, "a compartment of water");
        Map<FluidKey, Long> fluid = FluidCensus.of(WATER, 1000);
        FluidCensus.assertEquals(helper, fluid, "the station holds 1000 mB of water");

        CraneFluidPort port = station;
        for (FluidKey kind : new FluidKey[] { WATER, LAVA }) {
            helper.assertValueEqual(port.craneDrain(kind, 1000, true), 0, "no " + kind + " offered");
            helper.assertValueEqual(port.craneDrain(kind, 1000, false), 0, "no " + kind + " drained");
        }
        FluidCensus.assertEquals(helper, fluid, "nothing left the station");
        helper.assertValueEqual(port.cranePour(WATER, 250, false), 250, "a crane still pours water in");
        FluidCensus.change(fluid, WATER, 250);
        FluidCensus.assertEquals(helper, fluid, "after the pour");
        helper.assertValueEqual(station.residue(WATER), 1250L, "the compartment holds 1250 mB");
        helper.succeed();
    }

    /**
     * A delivery trip of 1000 mB is handed to the crane while its bay holds 1000, and a pipe drains 400 before the crane
     * gets there: the pump is all or nothing, as a pour trip's is, so it takes nothing (the trip ends as a zero pick),
     * the bay keeps its 600 mB, the tank stays empty, and the fluid census holds on every tick.
     * <p>
     * The trip is built directly and its target is the bay itself, a stop the pump never reaches: no fluid output
     * exists yet, and a delivery aimed at a rack position without one would end as a missing target before the pump.
     */
    @GameTest(template = AISLE_16X10X7, timeoutTicks = TIMEOUT_TICKS)
    public static void deliverPumpIsAllOrNothing(GameTestHelper helper) {
        AisleFixture aisle = CraneTankPlanGameTests.warehouse(helper, true);
        AtomicReference<Map<FluidKey, Long>> fluid = new AtomicReference<>();
        AtomicBoolean pumpReached = new AtomicBoolean();
        UUID id = UUID.randomUUID();
        helper.onEachTick(() -> {
            if (fluid.get() != null)
                FluidCensus.assertEquals(helper, fluid.get(), "while the delivery trip runs");
            if (aisle.dock().currentJob().map(TransportJob::id).filter(id::equals).isPresent()
                    && aisle.dock().craneState().phase() == CranePhase.PICK)
                pumpReached.set(true);
        });
        helper.startSequence()
                .thenWaitUntil(() -> CraneTankPlanGameTests.ready(helper, aisle))
                .thenWaitUntil(() -> helper.assertTrue(aisle.dock().canAcceptJob(), "the crane is free"))
                .thenExecute(() -> {
                    helper.assertTrue(aisle.dock().hasTank(), "the crane has a tank");
                    CraneTankPlanGameTests.fill(helper, bay(helper, aisle), Fluids.WATER, DELIVERY_MB);
                    fluid.set(FluidCensus.take(helper));
                    TransportJob<ItemKey, RackPosition> job = new TransportJob<>(id, JobType.TANK_DELIVER, BAY_RACK,
                            BAY_RACK, LocationKind.STORAGE, WATER_BUCKET, DELIVERY_MB, Optional.empty(), false, 0, 0);
                    helper.assertTrue(aisle.dock().assignJob(job), "the crane took the delivery trip");
                    FluidStack drained = bay(helper, aisle).drain(DELIVERY_MB - LEFT_MB, false);
                    helper.assertValueEqual(drained.getAmount(), DELIVERY_MB - LEFT_MB, "a pipe drains 400 mB");
                    FluidCensus.change(fluid.get(), WATER, -(DELIVERY_MB - LEFT_MB));
                })
                .thenWaitUntil(() -> helper.assertTrue(pumpReached.get(), "the crane reaches the pump"))
                .thenWaitUntil(() -> helper.assertFalse(aisle.dock().currentJob().map(TransportJob::id)
                        .filter(id::equals).isPresent(), "the delivery trip ends"))
                .thenExecute(() -> {
                    helper.assertValueEqual(bay(helper, aisle).millibuckets(), LEFT_MB, "nothing was pumped");
                    helper.assertTrue(aisle.dock().tank().isEmpty(), "the tank is empty");
                    FluidCensus.assertEquals(helper, fluid.get(), "after the zero pick");
                })
                .thenSucceed();
    }

    private static FluidBayBlockEntity bay(GameTestHelper helper, AisleFixture aisle) {
        return CraneTankPlanGameTests.bayAt(helper, aisle, BAY_RACK);
    }
}
