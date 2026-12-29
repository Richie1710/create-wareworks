package dev.wareworks.core.production;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Plans whose root makes a fluid (issue #82, ADR-096): the walk counts the fluid in millibuckets, checks the bays' room
 * for it at the root as well, and never mixes up a fluid with an item result that happens to be its bucket.
 */
class ProductionPlannerFluidResultTest {
    private static final String SUGAR = "sugar";
    private static final String COCOA = "cocoa";
    private static final String CANE = "sugar_cane";
    private static final String MAGMA = "magma_block";
    private static final String IRON = "iron";
    private static final String CHOCOLATE = "create:chocolate";
    private static final String CHOCOLATE_BUCKET = "chocolate_bucket";
    private static final String LAVA = "minecraft:lava";
    private static final String LAVA_BUCKET = "lava_bucket";
    private static final String BUCKET = "bucket";
    private static final String MIXER = "mixer";
    private static final String MILL = "mill";
    private static final String CRUCIBLE = "crucible";

    private final Map<String, Long> stock = new LinkedHashMap<>();
    private final Set<String> pausedFluids = new HashSet<>();
    private long roomMb = Long.MAX_VALUE;

    /** 1 sugar and 1 cocoa make 250 mB of chocolate. */
    private static final ProductionPattern<String> CHOCOLATE_PATTERN = ProductionPattern.makingFluid(
            List.of(new ProductionEntry<>(SUGAR, 1), new ProductionEntry<>(COCOA, 1)), Set.of(), List.of(),
            new FluidCell(CHOCOLATE, 250));

    private FluidSupply<String> supply() {
        return new FluidSupply<>() {
            @Override
            public Optional<Delivery<String>> delivery(String fluid) {
                if (CHOCOLATE.equals(fluid))
                    return Optional.of(new Delivery<>(CHOCOLATE_BUCKET, BUCKET, 1000, 0L));
                if (LAVA.equals(fluid))
                    return Optional.of(new Delivery<>(LAVA_BUCKET, BUCKET, 1000, 0L));
                return Optional.empty();
            }

            @Override
            public long roomMb(String fluid) {
                return roomMb;
            }

            @Override
            public boolean paused(String fluid) {
                return pausedFluids.contains(fluid);
            }
        };
    }

    private ProductionPlanInput<String, String> input(List<StationPattern<String, String>> patterns) {
        return ProductionPlanInput.of(patterns, PlanBudget.ofMap(stock), PlanLimits.UNBOUNDED, 16)
                .withFluids(supply());
    }

    private static ProductionPlan<String, String> planned(ProductionPlanResult<String, String> result) {
        assertTrue(result.accepted(), () -> "refused with " + result.refusal().orElse(null) + " about "
                + result.about().orElse(null));
        return result.orElseThrow();
    }

    @Test
    void fluidRootIsPlannedInMillibuckets() {
        stock.put(SUGAR, 10L);
        stock.put(COCOA, 10L);
        ProductionPlanResult<String, String> result = ProductionPlanner.planFluid(
                input(List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN))), CHOCOLATE, 1000);
        ProductionPlan<String, String> plan = planned(result);
        assertTrue(result.limit().isEmpty());
        assertEquals(1, plan.steps());
        assertEquals(4, plan.root().runs());
        assertEquals(1000L, plan.rootPromise());
        assertEquals(1000L, plan.requested());
        assertEquals(Made.<String>fluid(CHOCOLATE), plan.made());
        assertEquals(4L, plan.leafDemand().get(SUGAR));
        assertEquals(4L, plan.leafDemand().get(COCOA));
    }

    @Test
    void fluidRootIsClampedToWhatTheIngredientsAllow() {
        stock.put(SUGAR, 2L);
        stock.put(COCOA, 10L);
        ProductionPlanResult<String, String> result = ProductionPlanner.planFluid(
                input(List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN))), CHOCOLATE, 1000);
        ProductionPlan<String, String> plan = planned(result);
        assertEquals(2, plan.root().runs());
        assertEquals(500L, plan.rootPromise());
        assertEquals(Optional.of(PlanRefusal.MISSING_INGREDIENT), result.limit());
        assertEquals(Optional.of(SUGAR), result.limitAbout());
    }

    @Test
    void fluidRootWithoutRoomIsRefused() {
        stock.put(SUGAR, 10L);
        stock.put(COCOA, 10L);
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN));
        roomMb = 400L;
        ProductionPlanResult<String, String> shortened = ProductionPlanner.planFluid(input(aisle), CHOCOLATE, 1000);
        assertEquals(250L, planned(shortened).rootPromise(), "400 mB of room fit one run of 250");
        assertEquals(Optional.of(PlanRefusal.NO_ROOM), shortened.limit());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), shortened.limitAbout());

        roomMb = 100L;
        ProductionPlanResult<String, String> refused = ProductionPlanner.planFluid(input(aisle), CHOCOLATE, 1000);
        assertTrue(refused.refusedWith(PlanRefusal.NO_ROOM));
        assertEquals(Optional.of(CHOCOLATE_BUCKET), refused.about(), "the refusal names the fluid by its bucket");
    }

    @Test
    void pausedFluidIsRefused() {
        stock.put(SUGAR, 10L);
        stock.put(COCOA, 10L);
        pausedFluids.add(CHOCOLATE);
        ProductionPlanResult<String, String> result = ProductionPlanner.planFluid(
                input(List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN))), CHOCOLATE, 1000);
        assertTrue(result.refusedWith(PlanRefusal.PAUSED));
        assertEquals(Optional.of(CHOCOLATE_BUCKET), result.about());
    }

    @Test
    void noFluidPatternIsNoPattern() {
        stock.put(SUGAR, 10L);
        stock.put(COCOA, 10L);
        ProductionPlanResult<String, String> result = ProductionPlanner.planFluid(
                input(List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN))), LAVA, 1000);
        assertTrue(result.refusedWith(PlanRefusal.NO_PATTERN));
        assertEquals(Optional.of(LAVA_BUCKET), result.about());
    }

    @Test
    void aBucketItemPatternNeverMakesTheFluid() {
        stock.put(IRON, 30L);
        List<StationPattern<String, String>> aisle = List.of(
                StationPattern.of(CRUCIBLE, ProductionPattern.of(IRON, 3, LAVA_BUCKET, 1)));
        assertTrue(ProductionPlanner.planFluid(input(aisle), LAVA, 1000).refusedWith(PlanRefusal.NO_PATTERN));
        ProductionPlan<String, String> plan = planned(ProductionPlanner.plan(input(aisle), LAVA_BUCKET, 1));
        assertEquals(Made.item(LAVA_BUCKET), plan.made());
    }

    @Test
    void fluidPatternNeverServesABucketItemOrder() {
        stock.put(MAGMA, 10L);
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(CRUCIBLE, ProductionPattern
                .makingFluid(List.of(new ProductionEntry<>(MAGMA, 1)), Set.of(), List.of(), new FluidCell(LAVA,
                        1000))));
        assertTrue(ProductionPlanner.plan(input(aisle), LAVA_BUCKET, 1).refusedWith(PlanRefusal.NO_PATTERN));
        assertEquals(1000L, planned(ProductionPlanner.planFluid(input(aisle), LAVA, 1000)).rootPromise());
    }

    @Test
    void fluidRootIngredientsAreMadeFirst() {
        stock.put(CANE, 10L);
        stock.put(COCOA, 10L);
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(MIXER, CHOCOLATE_PATTERN),
                StationPattern.of(MILL, ProductionPattern.of(CANE, 1, SUGAR, 1)));
        ProductionPlan<String, String> plan = planned(ProductionPlanner.planFluid(input(aisle), CHOCOLATE, 500));
        assertEquals(2, plan.steps());
        PlanNode<String, String> sugar = plan.node(0);
        assertEquals(Made.item(SUGAR), sugar.made());
        assertEquals(2L, sugar.needed());
        assertEquals(SUGAR, plan.root().lines().get(sugar.parentLine()).key());
        assertFalse(plan.root().lines().get(sugar.parentLine()).isFluid());
        assertEquals(Made.<String>fluid(CHOCOLATE), plan.made());
        assertEquals(500L, plan.rootPromise());
    }
}
