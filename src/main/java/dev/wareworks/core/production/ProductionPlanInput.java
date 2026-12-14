package dev.wareworks.core.production;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * Everything {@link ProductionPlanner} needs to know about an aisle to work out a chain
 * ({@code docs/warehouse-system.md} §3.5.6, ADR-032) — the snapshot a click is decided from.
 * <p>
 * <b>One snapshot per click.</b> The controller already builds all of this once per request: the patterns of its
 * production stations, the availability of every key behind the taker's own reserve, the paused items and the free order
 * slots. Bundling it keeps the planner's signature honest about the fact that a plan is computed from <b>one</b>
 * consistent view of the aisle, and it is what lets the planner try a smaller plan without asking the world anything
 * again ({@link PlanBudget#fresh()}).
 * <p>
 * <b>Nothing in here is mutated.</b> The planner spends forks of {@link #budget()}, never the budget itself, so a caller
 * may plan twice with the same input and get the same answer.
 *
 * @param patterns      every pattern of every production station of the aisle, in aisle order
 *                      ({@link StationPattern}); ties between two patterns for one item are resolved by this order
 * @param budget        what the plan may pay with, and the ledger of what it has spent
 * @param limits        the configured bounds
 * @param freeOrderSlots production orders the aisle could still open ({@code maxProductionOrders} minus the open ones).
 *                      A plan that does not fit into them is made smaller, and refused with
 *                      {@link PlanRefusal#ORDERS_BUSY} when not even one run of the ordered item fits
 * @param orderSlots    production orders the aisle may run at all ({@code maxProductionOrders}), never less than
 *                      {@link #freeOrderSlots()}. It is here for one reason: to tell "the orders are busy right now"
 *                      apart from "the configuration is too small for this chain" ({@link #slotsBind()}). Without it a
 *                      chain that is too long for the configured caps told a player with an <b>idle</b> aisle to wait
 *                      for an order to finish (M20 review fix)
 * @param pausedResults whether the warehouse has <b>stopped making</b> an item (ADR-027, extended by ADR-032). A paused
 *                      item is never planned — neither as the ordered item nor as a step — so the next click cannot
 *                      rebuild the same chain into the same broken machine
 * @param headroom      room left under an item's own maximum: its {@code maximum} minus what the racks hold and what a
 *                      transport job is carrying in, and {@link Long#MAX_VALUE} for an item no rule caps. Checked for
 *                      every <b>intermediate</b>, so that a chain does not quietly make four times what a player capped.
 *                      It is deliberately <b>not</b> {@code StockRule#headroom}'s own answer, which adds the expected
 *                      result of every open order ("the warehouse always takes back what it sent out for") and would
 *                      make the question depend on unrelated orders that are in flight rather than on this click
 *                      (M20 review fix)
 * @param choices       which keys may pay a choice ingredient (a filter cell, ADR-082), built by the content layer for
 *                      the access of this click; {@link IngredientChoices#none()} where nobody passed any, so a pattern
 *                      with choices cannot be paid there
 * @param fluids        what the warehouse can deliver of fluid (issue #55, {@link FluidSupply}); {@link FluidSupply#none()}
 *                      where nobody passed any, so a pattern with a fluid cell is refused there
 * @param fluidRouting  how a fluid cell reaches each station (issue #70, ADR-093): by bucket, or poured from a crane's
 *                      tank in exact millibuckets; {@link FluidRouting#buckets()} where nobody passed any
 * @param stationResidue fluid already standing in a station's compartment that a new tank line may use first (issue
 *                      #70); {@link StationResidue#none()} where nobody passed any
 * @param <K>           item key type
 * @param <L>           location type
 */
public record ProductionPlanInput<K, L>(List<StationPattern<K, L>> patterns, PlanBudget<K> budget, PlanLimits limits,
                                        int freeOrderSlots, int orderSlots, Predicate<? super K> pausedResults,
                                        ToLongFunction<? super K> headroom, IngredientChoices<K> choices,
                                        FluidSupply<K> fluids, FluidRouting<L> fluidRouting,
                                        StationResidue<L> stationResidue) {
    /** What {@link #headroom()} answers for an item no rule caps: as much room as anyone could ask for. */
    public static final long UNLIMITED_ROOM = Long.MAX_VALUE;

    public ProductionPlanInput {
        patterns = List.copyOf(Objects.requireNonNull(patterns, "patterns"));
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(pausedResults, "pausedResults");
        Objects.requireNonNull(headroom, "headroom");
        if (choices == null)
            choices = IngredientChoices.none();
        if (fluids == null)
            fluids = FluidSupply.none();
        if (fluidRouting == null)
            fluidRouting = FluidRouting.buckets();
        if (stationResidue == null)
            stationResidue = StationResidue.none();
        freeOrderSlots = Math.max(0, freeOrderSlots);
        orderSlots = Math.max(freeOrderSlots, orderSlots);
    }

    /** An input whose fluid goes by bucket and finds no residue at any station: what every input was before ADR-093. */
    public ProductionPlanInput(List<StationPattern<K, L>> patterns, PlanBudget<K> budget, PlanLimits limits,
            int freeOrderSlots, int orderSlots, Predicate<? super K> pausedResults,
            ToLongFunction<? super K> headroom, IngredientChoices<K> choices, FluidSupply<K> fluids) {
        this(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults, headroom, choices, fluids,
                FluidRouting.buckets(), StationResidue.none());
    }

    /** An input without choices ({@link IngredientChoices#none()}), as every input was before ADR-082. */
    public ProductionPlanInput(List<StationPattern<K, L>> patterns, PlanBudget<K> budget, PlanLimits limits,
            int freeOrderSlots, int orderSlots, Predicate<? super K> pausedResults,
            ToLongFunction<? super K> headroom) {
        this(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults, headroom,
                IngredientChoices.none());
    }

    /** An input without fluid (issue #55): what every input was before ADR-089. */
    public ProductionPlanInput(List<StationPattern<K, L>> patterns, PlanBudget<K> budget, PlanLimits limits,
            int freeOrderSlots, int orderSlots, Predicate<? super K> pausedResults,
            ToLongFunction<? super K> headroom, IngredientChoices<K> choices) {
        this(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults, headroom, choices,
                FluidSupply.none());
    }

    /**
     * An input with nothing paused, no maximum in the way and an <b>idle</b> aisle — the shape a warehouse without stock
     * rules and without a safety stop has, and the one most tests want.
     */
    public static <K, L> ProductionPlanInput<K, L> of(List<StationPattern<K, L>> patterns, PlanBudget<K> budget,
            PlanLimits limits, int freeOrderSlots) {
        return of(patterns, budget, limits, freeOrderSlots, freeOrderSlots);
    }

    /**
     * {@link #of(List, PlanBudget, PlanLimits, int)} for an aisle that already has orders open: {@code orderSlots} is
     * the configured cap and {@code freeOrderSlots} what is left of it.
     */
    public static <K, L> ProductionPlanInput<K, L> of(List<StationPattern<K, L>> patterns, PlanBudget<K> budget,
            PlanLimits limits, int freeOrderSlots, int orderSlots) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, key -> false,
                key -> UNLIMITED_ROOM);
    }

    /** This input with the items the warehouse has stopped making. */
    public ProductionPlanInput<K, L> withPaused(Predicate<? super K> paused) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, paused, headroom,
                choices, fluids, fluidRouting, stationResidue);
    }

    /** This input with a fixed set of paused items. */
    public ProductionPlanInput<K, L> withPaused(Set<K> paused) {
        Objects.requireNonNull(paused, "paused");
        return withPaused(paused::contains);
    }

    /** This input with the room every item's own maximum leaves. */
    public ProductionPlanInput<K, L> withHeadroom(ToLongFunction<? super K> room) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults, room,
                choices, fluids, fluidRouting, stationResidue);
    }

    /** This input with the keys that may pay a choice ingredient (ADR-082). */
    public ProductionPlanInput<K, L> withChoices(IngredientChoices<K> next) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults,
                headroom, Objects.requireNonNull(next, "choices"), fluids, fluidRouting, stationResidue);
    }

    /** This input with {@code supply} as what the warehouse can deliver of fluid (issue #55). */
    public ProductionPlanInput<K, L> withFluids(FluidSupply<K> supply) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults,
                headroom, choices, Objects.requireNonNull(supply, "fluids"), fluidRouting, stationResidue);
    }

    /** This input with {@code routing} deciding, per fluid and station, whether a fluid line goes by tank (issue #70). */
    public ProductionPlanInput<K, L> withFluidRouting(FluidRouting<L> routing) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults,
                headroom, choices, fluids, Objects.requireNonNull(routing, "fluidRouting"), stationResidue);
    }

    /** This input with {@code residue} as the fluid a tank line may take from a station's compartment (issue #70). */
    public ProductionPlanInput<K, L> withStationResidue(StationResidue<L> residue) {
        return new ProductionPlanInput<>(patterns, budget, limits, freeOrderSlots, orderSlots, pausedResults,
                headroom, choices, fluids, fluidRouting, Objects.requireNonNull(residue, "stationResidue"));
    }

    /** Whether the warehouse has stopped making {@code key}. */
    public boolean isPaused(K key) {
        return pausedResults.test(key);
    }

    /** Room left under {@code key}'s own maximum, never negative. */
    public long roomFor(K key) {
        return Math.max(0L, headroom.applyAsLong(key));
    }

    /**
     * How many steps a plan may hold at all: the smaller of the configured step count and the free order slots. Both
     * bound the same thing — orders that have to exist at the same time — and taking the smaller one is what lets the
     * planner say <i>which</i> of them bit ({@link #slotsBind()}).
     */
    public int stepLimit() {
        return Math.min(limits.maxSteps(), freeOrderSlots);
    }

    /**
     * Whether {@link #stepLimit()} is short because <b>orders are open right now</b> rather than because the
     * configuration is what it is — i.e. whether waiting for an order to finish would let a longer chain through.
     * <p>
     * It is the free slots against the configured ceiling, not against {@link PlanLimits#maxSteps()} alone. With the
     * shipped defaults ({@code maxProductionOrders} 12, {@code maxProductionPlanSteps} 32) the free slots are always
     * fewer than the step count, so the older test could never be false: a chain of 13 steps in a completely idle aisle
     * was refused with "too many production orders are running; wait for one or give one up" while nothing at all was
     * running (M20 review fix).
     */
    public boolean slotsBind() {
        return freeOrderSlots < Math.min(limits.maxSteps(), orderSlots);
    }

    /**
     * How a fluid cell reaches a station (issue #70, ADR-093), asked once per fluid line when it is planned. The content
     * layer answers {@link FluidRoute#TANK} when a crane with a tank of this warehouse reaches the station and a bay
     * holding the fluid; the answer is saved with the line and never changes afterwards.
     *
     * @param <L> location type
     */
    @FunctionalInterface
    public interface FluidRouting<L> {
        /** The route a new fluid line of {@code fluid} (a registry id) to {@code station} takes. */
        FluidRoute route(String fluid, L station);

        /** Every fluid line goes by bucket: the answer of an input built without crane tanks. */
        static <L> FluidRouting<L> buckets() {
            return (fluid, station) -> FluidRoute.BUCKET;
        }
    }

    /**
     * Fluid already standing in a station's compartment that a new tank line may count on (issue #70, ADR-093): the
     * compartment's content of that fluid less what the open tank lines of that fluid there still count on
     * ({@code TankTrip#residueCredit}'s surplus). A plan spends it once, before it claims anything from the bays.
     *
     * @param <L> location type
     */
    @FunctionalInterface
    public interface StationResidue<L> {
        /** Millibuckets of {@code fluid} at {@code station} a new tank line may use; never negative. */
        long usableMb(String fluid, L station);

        /** No station holds anything usable: the answer of an input built without crane tanks. */
        static <L> StationResidue<L> none() {
            return (fluid, station) -> 0L;
        }
    }
}
