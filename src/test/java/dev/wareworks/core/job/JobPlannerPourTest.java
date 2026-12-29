package dev.wareworks.core.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.address.Side;
import dev.wareworks.core.inventory.InventorySnapshot;
import dev.wareworks.core.inventory.StockIndex;
import dev.wareworks.core.warehouse.FluidRoute;
import dev.wareworks.core.warehouse.LocationKind;

/**
 * The pour stage of {@link JobPlanner} (issue #70, ADR-093): a fluid line on the {@link FluidRoute#TANK} route is served
 * by one {@code POUR} trip in millibuckets from a fluid bay into the station's tank compartment, sized by
 * {@link TankTrip#size}; a line on the bucket route is planned exactly as before.
 */
class JobPlannerPourTest {
    private static final String BUCKET = "bucket";
    private static final String WATER_BUCKET = "water_bucket";
    private static final int STACK = 64;
    private static final CraneSpeeds SPEEDS = new CraneSpeeds(0.25, 0.25, 0.5);

    private static final RackPosition STATION = RackPosition.of(0, 0, Side.LEFT);
    private static final RackPosition RACK = RackPosition.of(2, 0, Side.LEFT);
    private static final RackPosition BAY = RackPosition.of(3, 0, Side.RIGHT);
    private static final RackPosition NEAR_BAY = RackPosition.of(1, 0, Side.RIGHT);
    private static final RackPosition FAR_BAY = RackPosition.of(8, 0, Side.RIGHT);

    private final StockIndex<String, RackPosition> stock = new StockIndex<>();
    private final ReservationLedger<String, RackPosition> ledger = new ReservationLedger<>();
    private final Map<RackPosition, Integer> priorities = new HashMap<>();

    private boolean canPour = true;
    private long tankRoom = TankTrip.CRANE_TANK_MB;
    private final List<PlannerInput.TankBay<RackPosition>> bays = new ArrayList<>();
    private final List<PlannerInput.TankBay<RackPosition>> returnBays = new ArrayList<>();
    private long stationRoom = 2000;
    private final Map<UUID, Long> inFlight = new HashMap<>();

    private final JobPlanner<String, RackPosition> planner = new JobPlanner<>(Function.identity(), sequentialIds());

    private static Supplier<UUID> sequentialIds() {
        long[] next = {7000};
        return () -> new UUID(0L, next[0]++);
    }

    private static UUID id(long n) {
        return new UUID(0L, n);
    }

    private PlannerInput.TankSupply<String, RackPosition> tanks() {
        return new PlannerInput.TankSupply<>() {
            @Override
            public boolean canPour() {
                return canPour;
            }

            @Override
            public long tankRoom(String key) {
                return tankRoom;
            }

            @Override
            public List<PlannerInput.TankBay<RackPosition>> bays(String key) {
                return bays;
            }

            @Override
            public long stationRoom(RackPosition station, String key) {
                return stationRoom;
            }

            @Override
            public long inFlight(UUID line) {
                return inFlight.getOrDefault(line, 0L);
            }

            @Override
            public List<PlannerInput.TankBay<RackPosition>> returnBays(String key) {
                return returnBays;
            }
        };
    }

    private PlannerInput.FillSupply<String, RackPosition> buckets() {
        return new PlannerInput.FillSupply<>() {
            @Override
            public Optional<PlannerInput.FillRecipe<String>> recipe(String filledKey) {
                return WATER_BUCKET.equals(filledKey) ? Optional.of(new PlannerInput.FillRecipe<>(BUCKET, 1000))
                        : Optional.empty();
            }

            @Override
            public List<PlannerInput.FillBay<RackPosition>> bays(String filledKey) {
                return List.of(new PlannerInput.FillBay<>(BAY, 8));
            }

            @Override
            public int liveFill(RackPosition bay, String emptyKey, int amount) {
                return amount;
            }
        };
    }

    private PlannerInput.Builder<String, RackPosition> input() {
        InventorySnapshot.Builder<String> slots = InventorySnapshot.builder(2);
        slots.add(BUCKET, 16, STACK, STACK);
        slots.addEmpty(STACK);
        stock.update(RACK, slots.build());
        return PlannerInput.builder(stock.readOnlyView(), ledger.readOnlyView())
                .crane(0, 0)
                .speeds(SPEEDS)
                .transferTicks(10)
                .carryLimit(key -> WATER_BUCKET.equals(key) ? 1 : STACK)
                .liveExtract((location, key, max) -> max)
                .liveInsert((location, key, amount) -> amount)
                .storePriority(location -> priorities.getOrDefault(location, 0))
                .fillSupply(buckets())
                .tankSupply(tanks());
    }

    private static PlannerInput.SupplyNeed<String, RackPosition> tankLine(long line, int millibuckets) {
        return new PlannerInput.SupplyNeed<>(id(line), WATER_BUCKET, millibuckets, STATION, true, FluidRoute.TANK);
    }

    private PlanResult<String, RackPosition> plan(PlannerInput.SupplyNeed<String, RackPosition> need) {
        return planner.plan(input().supplies(List.of(need)).build());
    }

    // --- the trip ---------------------------------------------------------------------------------------------------

    @Test
    void tankLinePlansOnePourOfTheTripSize() {
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        TransportJob<String, RackPosition> job = result.job().orElseThrow().job();
        assertEquals(JobType.POUR, job.type());
        assertEquals(BAY, job.source());
        assertEquals(STATION, job.target());
        assertEquals(LocationKind.PRODUCTION, job.targetKind());
        assertEquals(WATER_BUCKET, job.key(), "the line's key, its identity");
        assertEquals(2000, job.plannedAmount(), "the station compartment's room is the smallest limit");
        assertEquals(Optional.of(id(1)), job.requestId());
    }

    @Test
    void bucketLineStillPlansAFill() {
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(
                new PlannerInput.SupplyNeed<>(id(1), WATER_BUCKET, 2, STATION, true, FluidRoute.BUCKET));
        assertEquals(JobType.FILL, result.job().orElseThrow().job().type());
        PlanResult<String, RackPosition> legacy = plan(
                new PlannerInput.SupplyNeed<>(id(2), WATER_BUCKET, 2, STATION, true));
        assertEquals(JobType.FILL, legacy.job().orElseThrow().job().type(), "the old constructor is the bucket route");
    }

    @Test
    void noTankCraneWaits() {
        canPour = false;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertTrue(result.reasons().contains(NoJobReason.NO_TANK_CRANE), result.reasons().toString());
    }

    @Test
    void aTankHoldingAnotherFluidWaits() {
        tankRoom = 0;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent(), "no pump the tank must refuse is planned");
        assertTrue(result.reasons().contains(NoJobReason.NO_TANK_CRANE), result.reasons().toString());
    }

    @Test
    void theTanksRoomBoundsTheTrip() {
        tankRoom = 3900;
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        assertEquals(3900, plan(tankLine(1, 4000)).job().orElseThrow().job().plannedAmount(),
                "a tank with 100 mB of the same fluid left takes the rest");
    }

    @Test
    void boundStationWaits() {
        stationRoom = -1;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertTrue(result.reasons().contains(NoJobReason.STATION_TANK_BOUND), result.reasons().toString());
        assertFalse(result.reasons().contains(NoJobReason.PRODUCTION_FULL));
    }

    @Test
    void fullCompartmentWaits() {
        stationRoom = 0;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertTrue(result.reasons().contains(NoJobReason.PRODUCTION_FULL), result.reasons().toString());
        assertFalse(result.reasons().contains(NoJobReason.STATION_TANK_BOUND));
    }

    @Test
    void inFlightCountsAgainstTheLine() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        inFlight.put(id(1), 2000L);
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertEquals(1000, result.job().orElseThrow().job().plannedAmount());

        inFlight.put(id(1), 3000L);
        assertFalse(plan(tankLine(1, 3000)).job().isPresent(), "everything the line needs is already on its way");
    }

    @Test
    void aFullyInFlightLineAloneIsNoWork() {
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        inFlight.put(id(1), 3000L);
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertEquals(Set.of(NoJobReason.NO_WORK), result.reasons(),
                "a line whose whole remainder is on its way is no work, not work without a reason");
    }

    @Test
    void noFluidInAnyBayIsNotInStock() {
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertTrue(result.reasons().contains(NoJobReason.NOT_IN_STOCK), result.reasons().toString());
    }

    @Test
    void baysRankByPriorityThenTravel() {
        bays.add(new PlannerInput.TankBay<>(NEAR_BAY, 8000));
        bays.add(new PlannerInput.TankBay<>(FAR_BAY, 8000));
        priorities.put(NEAR_BAY, 5);
        priorities.put(FAR_BAY, 0);
        assertEquals(FAR_BAY, plan(tankLine(1, 1000)).job().orElseThrow().job().source(), "lower priority first");

        priorities.clear();
        assertEquals(NEAR_BAY, plan(tankLine(1, 1000)).job().orElseThrow().job().source(), "then the nearer one");
    }

    @Test
    void theBaysFluidBoundsTheTrip() {
        bays.add(new PlannerInput.TankBay<>(BAY, 300));
        assertEquals(300, plan(tankLine(1, 3000)).job().orElseThrow().job().plannedAmount());
    }

    @Test
    void boundStationWaitsEvenWithAPourInbound() {
        stationRoom = -1;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        inFlight.put(id(1), 1000L);
        ledger.track(TransportJob.pour(id(50), BAY, STATION, WATER_BUCKET, 1000, id(1)));
        PlanResult<String, RackPosition> result = plan(tankLine(1, 3000));
        assertFalse(result.job().isPresent());
        assertTrue(result.reasons().contains(NoJobReason.STATION_TANK_BOUND), result.reasons().toString());
        assertFalse(result.reasons().contains(NoJobReason.PRODUCTION_FULL));
    }

    // --- the reroute ------------------------------------------------------------------------------------------------

    private TransportJob<String, RackPosition> pouring(int millibuckets) {
        return TransportJob.pour(id(60), BAY, STATION, WATER_BUCKET, millibuckets, id(1)).withPicked(millibuckets);
    }

    private Optional<RerouteTarget<RackPosition>> reroute(int millibuckets, RackPosition failed) {
        return planner.planPourReroute(input().build(), pouring(millibuckets), failed, millibuckets);
    }

    @Test
    void rerouteGoesToTheNearestBayWithRoom() {
        returnBays.add(new PlannerInput.TankBay<>(STATION, 4000));
        returnBays.add(new PlannerInput.TankBay<>(NEAR_BAY, 500));
        returnBays.add(new PlannerInput.TankBay<>(FAR_BAY, 4000));
        RerouteTarget<RackPosition> target = reroute(750, STATION).orElseThrow();
        assertEquals(FAR_BAY, target.location(), "the failed target is excluded, the bay without room skipped");
        assertEquals(LocationKind.STORAGE, target.kind());
        assertEquals(750, target.amount());

        returnBays.add(new PlannerInput.TankBay<>(BAY, 750));
        assertEquals(NEAR_BAY, reroute(500, STATION).orElseThrow().location(), "the nearest with room");
    }

    @Test
    void rerouteFindsNothing() {
        assertFalse(reroute(750, STATION).isPresent());
        returnBays.add(new PlannerInput.TankBay<>(NEAR_BAY, 500));
        assertFalse(reroute(750, null).isPresent());
    }

    @Test
    void aPourIsNeverReroutedThroughTheItemLadder() {
        assertFalse(planner.planReroute(input().storageLocations(List.of(RACK)).build(), WATER_BUCKET, 750,
                JobType.POUR, STATION).isPresent());
    }

    // --- fluid outputs (issue #77, ADR-094) -------------------------------------------------------------------------

    private static final RackPosition OUTPUT = RackPosition.of(5, 0, Side.LEFT);

    private static PlannerInput.SupplyNeed<String, RackPosition> outputNeed(long demand, int millibuckets) {
        return PlannerInput.SupplyNeed.forFluidOutput(id(demand), WATER_BUCKET, millibuckets, OUTPUT);
    }

    @Test
    void fluidOutputNeedPlansADeliverTrip() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        TransportJob<String, RackPosition> job = plan(outputNeed(9, 1000)).job().orElseThrow().job();
        assertEquals(JobType.TANK_DELIVER, job.type());
        assertEquals(BAY, job.source());
        assertEquals(OUTPUT, job.target());
        assertEquals(LocationKind.FLUID_OUTPUT, job.targetKind());
        assertEquals(1000, job.plannedAmount());
        assertEquals(Optional.of(id(9)), job.requestId(), "the request is the output's demand id");
        assertTrue(outputNeed(9, 1000).poured());
        assertTrue(outputNeed(9, 1000).fluidOutput());
    }

    @Test
    void deliverSizeHonoursInFlight() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        inFlight.put(id(9), 2000L);
        assertEquals(1000, plan(outputNeed(9, 3000)).job().orElseThrow().job().plannedAmount());
    }

    @Test
    void deliverRerouteGoesToABayWithRoomForAll() {
        returnBays.add(new PlannerInput.TankBay<>(NEAR_BAY, 500));
        returnBays.add(new PlannerInput.TankBay<>(FAR_BAY, 4000));
        TransportJob<String, RackPosition> carrying = TransportJob.tankDeliver(id(61), BAY, OUTPUT, WATER_BUCKET, 750,
                id(9)).withPicked(750);
        RerouteTarget<RackPosition> target = planner.planPourReroute(input().build(), carrying, OUTPUT, 750)
                .orElseThrow();
        assertEquals(FAR_BAY, target.location(), "the near bay has no room for all of it");
        assertEquals(LocationKind.STORAGE, target.kind());
        assertEquals(750, target.amount());
        TransportJob<String, RackPosition> reclaim = TransportJob.tankReclaim(id(62), OUTPUT, BAY, WATER_BUCKET, 750)
                .withPicked(300);
        assertEquals(NEAR_BAY, planner.planPourReroute(input().build(), reclaim, BAY, 300).orElseThrow().location(),
                "a reclaim is rerouted the same way");
    }

    @Test
    void productionNeedStillPlansAPour() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        TransportJob<String, RackPosition> job = plan(tankLine(1, 1000)).job().orElseThrow().job();
        assertEquals(JobType.POUR, job.type());
        assertEquals(LocationKind.PRODUCTION, job.targetKind());
        assertFalse(tankLine(1, 1000).fluidOutput());
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PlannerInput.SupplyNeed<>(id(3), WATER_BUCKET, 1, OUTPUT, true, FluidRoute.BUCKET, true),
                "a fluid output is served on the tank route only");
    }

    // --- filling station portions (ADR-095) ----------------------------------------------------------------------------

    private static PlannerInput.SupplyNeed<String, RackPosition> portionNeed(int millibuckets, int portion) {
        return PlannerInput.SupplyNeed.forFluidOutput(id(9), WATER_BUCKET, millibuckets, OUTPUT, portion);
    }

    @Test
    void aPortionedTripIsAWholeMultiple() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 2500));
        assertEquals(2000, plan(portionNeed(4000, 1000)).job().orElseThrow().job().plannedAmount(),
                "2500 mB in the bay fill two buckets, not two and a half");
    }

    @Test
    void aBottlePortionRoundsTheBayDown() {
        stationRoom = 1000;
        bays.add(new PlannerInput.TankBay<>(BAY, 600));
        assertEquals(500, plan(portionNeed(1000, 250)).job().orElseThrow().job().plannedAmount(),
                "600 mB fill two bottles of 250");
    }

    @Test
    void aBayBelowOnePortionIsNoSource() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 500));
        bays.add(new PlannerInput.TankBay<>(NEAR_BAY, 500));
        PlanResult<String, RackPosition> result = plan(portionNeed(1000, 1000));
        assertFalse(result.job().isPresent(), "no bay holds a whole bucket");
        assertTrue(result.reasons().contains(NoJobReason.NOT_IN_STOCK), result.reasons().toString());
    }

    @Test
    void lessThanOnePortionOpenIsNoWork() {
        stationRoom = 4000;
        bays.add(new PlannerInput.TankBay<>(BAY, 8000));
        inFlight.put(id(9), 1000L);
        PlanResult<String, RackPosition> result = plan(portionNeed(1500, 1000));
        assertFalse(result.job().isPresent(), "500 mB open is less than a bucket");
    }

    @Test
    void onlyAFluidOutputNeedComesInPortions() {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> new PlannerInput.SupplyNeed<>(id(3), WATER_BUCKET, 1000, STATION, true, FluidRoute.TANK, false,
                        1000));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class, () -> portionNeed(1000, 0));
        assertEquals(1, tankLine(1, 1000).portionMb());
    }
}
