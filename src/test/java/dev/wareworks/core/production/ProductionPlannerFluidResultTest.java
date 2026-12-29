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

import dev.wareworks.core.warehouse.FluidRoute;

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
    /** Millibuckets of each fluid the bays hold for a plan ({@link FluidSupply.Delivery#fluidMb}). */
    private final Map<String, Long> fluidStock = new LinkedHashMap<>();

    /** 1 sugar and 1 cocoa make 250 mB of chocolate. */
    private static final ProductionPattern<String> CHOCOLATE_PATTERN = ProductionPattern.makingFluid(
            List.of(new ProductionEntry<>(SUGAR, 1), new ProductionEntry<>(COCOA, 1)), Set.of(), List.of(),
            new FluidCell(CHOCOLATE, 250));

    private FluidSupply<String> supply() {
        return new FluidSupply<>() {
            @Override
            public Optional<Delivery<String>> delivery(String fluid) {
                if (CHOCOLATE.equals(fluid))
                    return Optional.of(new Delivery<>(CHOCOLATE_BUCKET, BUCKET, 1000,
                            fluidStock.getOrDefault(CHOCOLATE, 0L)));
                if (LAVA.equals(fluid))
                    return Optional.of(new Delivery<>(LAVA_BUCKET, BUCKET, 1000, fluidStock.getOrDefault(LAVA, 0L)));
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

    // --- chains: a fluid cell the bays cannot pay is made first (issue #82, ADR-096 D6) ----------------------------

    private static final String BAR = "bar_of_chocolate";
    private static final String TRUFFLE = "truffle";
    private static final String GIFT = "gift";
    private static final String PRESS = "press";
    private static final String MOULD = "mould";
    private static final String WRAPPER = "wrapper";

    /** 250 mB of chocolate make one {@code item}: the press of the chocolate world. */
    private static ProductionPattern<String> pressed(String item) {
        return new ProductionPattern<>(List.of(), new ProductionEntry<>(item, 1), Set.of(),
                List.of(new FluidCell(CHOCOLATE, 250)));
    }

    private static ProductionPlanInput.FluidRouting<String> allTank() {
        return (fluid, at) -> FluidRoute.TANK;
    }

    private void stockSugarAndCocoa() {
        stock.put(SUGAR, 64L);
        stock.put(COCOA, 64L);
    }

    @Test
    void shortTankCellGetsItsFluidMade() {
        stockSugarAndCocoa();
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MIXER, CHOCOLATE_PATTERN));
        ProductionPlanResult<String, String> result = ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4);
        ProductionPlan<String, String> plan = planned(result);
        assertTrue(result.limit().isEmpty());
        assertEquals(2, plan.steps());
        PlanNode<String, String> chocolate = plan.node(0);
        assertEquals(Made.<String>fluid(CHOCOLATE), chocolate.made());
        assertEquals(1000L, chocolate.needed());
        assertEquals(4, chocolate.runs());
        NodeLine<String> fed = plan.root().lines().get(chocolate.parentLine());
        assertTrue(fed.isTank(), "the press's chocolate line is poured");
        assertEquals(Optional.of(CHOCOLATE), fed.fluid());
        assertEquals(1000L, fed.amount());
        assertEquals(4L, plan.leafDemand().get(SUGAR));
    }

    @Test
    void shortBucketCellStillNeedsEmpties() {
        stockSugarAndCocoa();
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MIXER, CHOCOLATE_PATTERN));
        ProductionPlanResult<String, String> refused = ProductionPlanner.plan(input(aisle), BAR, 4);
        assertTrue(refused.refusedWith(PlanRefusal.NO_EMPTY_CONTAINER), () -> "refused with " + refused.refusal());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), refused.about());

        stock.put(BUCKET, 4L);
        ProductionPlanResult<String, String> result = ProductionPlanner.plan(input(aisle), BAR, 4);
        ProductionPlan<String, String> plan = planned(result);
        assertTrue(result.limit().isEmpty());
        assertEquals(2, plan.steps());
        PlanNode<String, String> chocolate = plan.node(0);
        assertEquals(Made.<String>fluid(CHOCOLATE), chocolate.made());
        assertEquals(1000L, chocolate.needed(), "one whole bucket is filled");
        NodeLine<String> fed = plan.root().lines().get(chocolate.parentLine());
        assertFalse(fed.isTank());
        assertEquals(Optional.of(CHOCOLATE), fed.fluid());
        assertEquals(1L, fed.amount(), "one bucket of chocolate");
        assertEquals(1L, plan.leafDemand().get(BUCKET), "the empty bucket is still paid from stock");
    }

    @Test
    void partStockPartMade() {
        stockSugarAndCocoa();
        fluidStock.put(CHOCOLATE, 500L);
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MOULD, pressed(TRUFFLE)), StationPattern.of(MIXER, CHOCOLATE_PATTERN),
                StationPattern.of(WRAPPER, new ProductionPattern<>(List.of(new ProductionEntry<>(BAR, 4),
                        new ProductionEntry<>(TRUFFLE, 2)), new ProductionEntry<>(GIFT, 1), Set.of(), List.of())));
        ProductionPlan<String, String> plan = planned(ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4));
        assertEquals(2, plan.steps());
        assertEquals(500L, plan.node(0).needed(), "the bays' 500 mB are used, the other 500 are made");
        assertEquals(2, plan.node(0).runs());
        assertEquals(1000L, plan.root().lines().get(plan.node(0).parentLine()).amount());

        // The bays' chocolate is spent once: the truffles of the same plan find none of it left and make all of theirs.
        ProductionPlan<String, String> gift = planned(ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), GIFT, 1));
        long made = 0L;
        for (int i = 0; i < gift.steps(); i++) {
            if (gift.node(i).made().isFluid())
                made += gift.node(i).needed();
        }
        assertEquals(1000L, made, "1500 mB wanted, 500 in the bays");
    }

    @Test
    void fluidLoopIsRefused() {
        stockSugarAndCocoa();
        ProductionPattern<String> fromBars = ProductionPattern.makingFluid(
                List.of(new ProductionEntry<>(BAR, 1), new ProductionEntry<>(SUGAR, 1)), Set.of(), List.of(),
                new FluidCell(CHOCOLATE, 250));
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MIXER, fromBars));
        ProductionPlanResult<String, String> result = ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4);
        assertTrue(result.refusedWith(PlanRefusal.LOOP), () -> "refused with " + result.refusal());
    }

    @Test
    void roomIsCountedOncePerFluidAcrossSteps() {
        stockSugarAndCocoa();
        roomMb = 1500L;
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MOULD, pressed(TRUFFLE)), StationPattern.of(MIXER, CHOCOLATE_PATTERN),
                StationPattern.of(WRAPPER, new ProductionPattern<>(List.of(new ProductionEntry<>(BAR, 1),
                        new ProductionEntry<>(TRUFFLE, 1)), new ProductionEntry<>(GIFT, 1), Set.of(), List.of())));
        ProductionPlanResult<String, String> result = ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), GIFT, 4);
        ProductionPlan<String, String> plan = planned(result);
        assertEquals(Optional.of(PlanRefusal.NO_ROOM), result.limit(), "4 gifts need 2000 mB, the bays take 1500");
        assertEquals(Optional.of(CHOCOLATE_BUCKET), result.limitAbout());
        assertEquals(3L, plan.rootPromise(), "3 gifts need 1500 mB: both chocolate steps fit under one room");
        long made = 0L;
        for (int i = 0; i < plan.steps(); i++) {
            if (plan.node(i).made().isFluid())
                made += plan.node(i).needed();
        }
        assertEquals(1500L, made);
    }

    /**
     * A short fluid cell whose fluid has a pattern that its safety stop holds is refused as {@link PlanRefusal#PAUSED}
     * about the fluid's bucket, as an item ingredient whose pattern is stopped is: the chain would remake the fluid in
     * the machine that lost the last batch. Not {@link PlanRefusal#FLUID_MISSING}, which would hide that a pattern exists.
     */
    @Test
    void shortCellOfAPausedFluidIsRefusedAsPaused() {
        stockSugarAndCocoa();
        pausedFluids.add(CHOCOLATE);
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)),
                StationPattern.of(MIXER, CHOCOLATE_PATTERN));
        ProductionPlanResult<String, String> result = ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4);
        assertTrue(result.refusedWith(PlanRefusal.PAUSED), () -> "refused with " + result.refusal());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), result.about());

        // Whatever the bays hold is still used: a paused fluid only stops what would have to be made.
        fluidStock.put(CHOCOLATE, 1000L);
        ProductionPlan<String, String> plan = planned(ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4));
        assertEquals(1, plan.steps(), "the stock pays the press, nothing is made");
    }

    @Test
    void noFluidPatternStaysFluidMissing() {
        stockSugarAndCocoa();
        List<StationPattern<String, String>> aisle = List.of(StationPattern.of(PRESS, pressed(BAR)));
        ProductionPlanResult<String, String> tank = ProductionPlanner.plan(
                input(aisle).withFluidRouting(allTank()), BAR, 4);
        assertTrue(tank.refusedWith(PlanRefusal.FLUID_MISSING), () -> "refused with " + tank.refusal());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), tank.about());
        stock.put(BUCKET, 4L);
        ProductionPlanResult<String, String> bucket = ProductionPlanner.plan(input(aisle), BAR, 4);
        assertTrue(bucket.refusedWith(PlanRefusal.FLUID_MISSING), () -> "refused with " + bucket.refusal());
        assertEquals(Optional.of(CHOCOLATE_BUCKET), bucket.about());
    }
}
