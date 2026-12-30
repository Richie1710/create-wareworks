package dev.wareworks.core.production;

import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * What an aisle could produce right now, from the patterns of its production stations
 * ({@code docs/warehouse-system.md} §3.5, ADR-024).
 * <p>
 * <b>Stage 1 is single level.</b> An ingredient counts only as what is <i>in stock and not promised</i>; a pattern
 * whose ingredient is itself only producible yields nothing here. That is the whole recursion rule: this class never
 * looks at a second pattern to satisfy the first, so an order can never be created that waits for another order
 * ({@link #firstMissingIngredient} names the ingredient a player has to supply instead).
 * <p>
 * Pure and stateless; every query takes the availability function the controller passes
 * ({@code WarehouseControllerBlockEntity#availableStock}, which already subtracts reservations, open requests and the
 * ingredients other production orders promised). Cost per query: one pass over the patterns times their ingredients,
 * i.e. at most {@code maxProductionPatterns} × {@value ProductionPattern#MAX_INGREDIENTS} per production station.
 * Measured at the cap (issue #35, ADR-068, {@code ProductionScaleTest}): the core of the terminal's producible pass
 * (this planner over a map of stock; the controller's reservation lookup and station resolution are not included) over
 * 8 stations × 36 nine-ingredient patterns takes about 0.01 ms; it grew × 4.7 for × 4.5 the patterns of the old cap.
 * <p>
 * <b>Choice ingredients (ADR-082).</b> A filter cell is paid by {@link ChoiceAllocator} out of the keys an
 * {@link IngredientChoices} names, in whole runs, the largest stock first. The overloads without an
 * {@code IngredientChoices} use {@link IngredientChoices#none()}, so a pattern with choices makes nothing there. With
 * choices, {@link #runsPossible(ProductionPattern, ToLongFunction, IngredientChoices)} has a closed form when no two
 * ingredients can draw on the same key, and otherwise a binary search of payment probes, each of which really paid its
 * runs — so the answer never over-promises; with pathological overlaps it may under-estimate. Measured at the cap
 * ({@code ProductionScaleTest}): 8 stations × 36 patterns, each with two choices of 64 candidates over 2 000 stock keys
 * (far past a real aisle), take about 4 ms for the whole producible pass with disjoint candidate lists and about 7 ms
 * with overlapping ones (one payment probe per pattern); a plan over that aisle about 0.05 ms. A pattern without choices
 * costs what it always did.
 */
public final class ProduciblePlanner {
    private ProduciblePlanner() {
    }

    /**
     * The item keys any of {@code patterns} yields, in pattern order. This is the set a terminal marks as producible,
     * <b>whether or not the ingredients are in stock</b>: a player wants to see that an item can be made here before
     * they gather what it needs.
     */
    public static <K> Set<K> producibleKeys(Collection<? extends ProductionPattern<K>> patterns) {
        Objects.requireNonNull(patterns, "patterns");
        Set<K> keys = new LinkedHashSet<>();
        for (ProductionPattern<K> pattern : patterns)
            pattern.itemResult().ifPresent(result -> keys.add(result.key())); // a fluid result is no item key (#82)
        return keys;
    }

    /**
     * How many runs of {@code pattern} the currently available ingredients support (0 when one of them is missing).
     *
     * @param available how many items of a key a new promise may still claim; negative values count as 0
     */
    public static <K> int runsPossible(ProductionPattern<K> pattern, ToLongFunction<? super K> available) {
        return runsPossible(pattern, available, IngredientChoices.none());
    }

    /**
     * {@link #runsPossible(ProductionPattern, ToLongFunction)} with the keys that may pay a choice ingredient
     * (ADR-082): each choice is paid in whole runs out of its candidates, never with the pattern's own result.
     */
    public static <K> int runsPossible(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices) {
        return runsPossible(pattern, available, choices, FluidSupply.none());
    }

    /**
     * {@link #runsPossible(ProductionPattern, ToLongFunction, IngredientChoices)} with the fluid the warehouse can deliver
     * (issue #55, ADR-089): a pattern with a fluid cell is bounded by the fluid in the bays and by the empty containers to
     * carry it in ({@link #fluidRuns}). Without a supply that can deliver the fluid it makes nothing, and a pattern
     * without a fluid cell is untouched.
     */
    public static <K> int runsPossible(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices, FluidSupply<K> fluids) {
        return runsPossible(pattern, available, choices, fluids, FluidRoutes.buckets());
    }

    /**
     * {@link #runsPossible(ProductionPattern, ToLongFunction, IngredientChoices, FluidSupply)} with the route each fluid
     * cell takes to the pattern's station (issue #70, ADR-093), the same answer {@link ProductionPlanner} gets: a cell
     * on the {@link FluidRoute#TANK} route needs no empty container, and its millibuckets are counted against the
     * station's residue first and the bays for the rest, so a terminal's makeable count agrees with what an order of it
     * is accepted for.
     */
    public static <K> int runsPossible(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices, FluidSupply<K> fluids, FluidRoutes routes) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(choices, "choices");
        Objects.requireNonNull(fluids, "fluids");
        Objects.requireNonNull(routes, "routes");
        int items = itemRuns(pattern, available, choices);
        if (items == 0 || !pattern.hasFluids())
            return items;
        return Math.min(items, fluidRuns(pattern, available, fluids, routes));
    }

    private static <K> int itemRuns(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices) {
        if (pattern.hasChoices())
            return runsWithChoices(pattern, available, choices);
        if (pattern.ingredients().isEmpty())
            return Integer.MAX_VALUE; // a fluid-only pattern: the fluid decides
        long runs = Long.MAX_VALUE;
        for (ProductionEntry<K> ingredient : pattern.ingredients()) {
            long stock = Math.max(0L, available.applyAsLong(ingredient.key()));
            runs = Math.min(runs, stock / ingredient.count());
            if (runs == 0L)
                return 0;
        }
        return (int) Math.min(Integer.MAX_VALUE, runs);
    }

    /**
     * How many runs the fluid cells of {@code pattern} support (issue #55): the most runs whose whole containers the
     * bays can fill and whose empty containers are in stock, summed over the cells that share an empty container. 0 when
     * a fluid cannot be delivered at all. A binary search over {@link #fluidFits}, which is monotone in the runs; the
     * upper bound is the largest the fluid alone allows.
     */
    static <K> int fluidRuns(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            FluidSupply<K> fluids, FluidRoutes routes) {
        List<FluidSupply.Delivery<K>> deliveries = new java.util.ArrayList<>(pattern.fluids().size());
        List<FluidRoute> cellRoutes = new java.util.ArrayList<>(pattern.fluids().size());
        long bound = Integer.MAX_VALUE;
        for (FluidCell cell : pattern.fluids()) {
            FluidSupply.Delivery<K> delivery = fluids.delivery(cell.fluid()).orElse(null);
            if (delivery == null)
                return 0;
            FluidRoute route = Objects.requireNonNull(routes.route(cell.fluid()), "route");
            deliveries.add(delivery);
            cellRoutes.add(route);
            long reachable = delivery.fluidMb();
            if (route == FluidRoute.TANK)
                reachable = saturatedAdd(reachable, Math.max(0L, routes.residueMb(cell.fluid())));
            bound = Math.min(bound, reachable / cell.millibuckets());
        }
        int hi = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, bound));
        int lo = 0;
        while (lo < hi) {
            int mid = lo + (hi - lo + 1) / 2;
            if (fluidFits(pattern, deliveries, cellRoutes, routes, available, mid))
                lo = mid;
            else
                hi = mid - 1;
        }
        return lo;
    }

    /**
     * Whether {@code runs} runs of the fluid cells can be delivered, claimed per fluid exactly as
     * {@link ProductionPlanner}'s fluid payment does: a bucket cell takes whole containers of the bays' fluid and their
     * empties out of stock, a tank cell takes its millibuckets, the station's residue of that fluid first (once per
     * fluid) and the bays for the rest.
     */
    private static <K> boolean fluidFits(ProductionPattern<K> pattern, List<FluidSupply.Delivery<K>> deliveries,
            List<FluidRoute> cellRoutes, FluidRoutes routes, ToLongFunction<? super K> available, int runs) {
        return fluidShortfall(pattern, deliveries, cellRoutes, routes, available, runs) == null;
    }

    /**
     * The first thing {@code runs} runs of the fluid cells cannot be delivered for, or {@code null} when they all can
     * (issue #83): the claim arithmetic of {@link #fluidFits} and {@link #firstMissing} in one place, so the two never
     * drift. A cell whose claimed millibuckets exceed its delivery is short of its fluid; after every cell, the first
     * empty container (in cell order) the stock cannot cover is short.
     */
    private static <K> FluidShort<K> fluidShortfall(ProductionPattern<K> pattern,
            List<FluidSupply.Delivery<K>> deliveries, List<FluidRoute> cellRoutes, FluidRoutes routes,
            ToLongFunction<? super K> available, int runs) {
        java.util.Map<K, Long> empties = new java.util.LinkedHashMap<>();
        java.util.Map<String, Long> claimed = new java.util.HashMap<>();
        java.util.Map<String, Long> residueLeft = new java.util.HashMap<>();
        for (int index = 0; index < deliveries.size(); index++) {
            FluidCell cell = pattern.fluids().get(index);
            FluidSupply.Delivery<K> delivery = deliveries.get(index);
            long fromBays;
            if (cellRoutes.get(index) == FluidRoute.TANK) {
                long need = cell.totalFor(runs);
                long residue = residueLeft.computeIfAbsent(cell.fluid(),
                        fluid -> Math.max(0L, routes.residueMb(fluid)));
                long fromResidue = Math.min(residue, need);
                residueLeft.put(cell.fluid(), residue - fromResidue);
                fromBays = need - fromResidue;
            } else {
                long containers = cell.containersFor(runs, delivery.containerMb());
                fromBays = containers * delivery.containerMb();
                empties.merge(delivery.empty(), containers, Long::sum);
            }
            long total = claimed.merge(cell.fluid(), fromBays, Long::sum);
            if (total > delivery.fluidMb())
                return new FluidShort<>(cell.fluid(), null);
        }
        for (java.util.Map.Entry<K, Long> entry : empties.entrySet()) {
            if (Math.max(0L, available.applyAsLong(entry.getKey())) < entry.getValue())
                return new FluidShort<>(null, entry.getKey());
        }
        return null;
    }

    /** What {@link #fluidShortfall} found short: a fluid (its id), or else an empty container. */
    private record FluidShort<K>(String fluid, K empty) {
        Missing<K> missing() {
            return fluid != null ? new Missing.Fluid<>(fluid) : new Missing.EmptyContainer<>(empty);
        }
    }

    /**
     * The runs of a pattern with choices: the closed-form upper bound when no two ingredients can draw on one key, and
     * otherwise the largest run count a real payment probe achieved below that bound.
     */
    private static <K> int runsWithChoices(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices) {
        // A pattern never pays a choice with its own item result; a fluid result excludes no item (issue #82).
        Optional<K> result = pattern.itemResult().map(ProductionEntry::key);
        Predicate<K> excluded = key -> result.filter(key::equals).isPresent();
        PlanBudget<K> budget = PlanBudget.of(available);
        ChoiceAllocator.FreeMemo<K> free = new ChoiceAllocator.FreeMemo<>(choices);
        Set<K> seen = new HashSet<>();
        boolean exact = true;
        long upper = Long.MAX_VALUE;
        for (ProductionEntry<K> ingredient : pattern.ingredients()) {
            if (!pattern.isChoice(ingredient.key())) {
                exact &= seen.add(ingredient.key());
                upper = Math.min(upper, budget.available(ingredient.key()) / ingredient.count());
                continue;
            }
            // The sum of the eight largest whole-run counts bounds what any eight paying keys reach.
            long[] top = new long[ChoiceAllocator.MAX_KEYS_PER_CHOICE];
            int paying = 0;
            boolean byAvailability = true;
            boolean allFree = true;
            boolean freeIsAvailable = true;
            Set<K> own = new HashSet<>();
            for (K key : choices.candidates(pattern, ingredient.key())) {
                if (key == null || excluded.test(key) || !own.add(key))
                    continue;
                exact &= seen.add(key);
                long stock = budget.available(key);
                long freeStock = free.free(key);
                byAvailability &= choices.plain(key);
                allFree &= freeStock == Long.MAX_VALUE;
                freeIsAvailable &= freeStock == stock;
                long runs = stock / ingredient.count();
                if (runs <= 0L)
                    continue;
                paying++;
                insertTop(top, runs);
            }
            // With more paying keys than one choice may use, the pick order decides which of them pay. When that order
            // is plain availability (every key plain, and the free stock either unknown or the availability itself),
            // the keys that pay are exactly the eight largest.
            byAvailability &= allFree || freeIsAvailable;
            exact &= paying <= ChoiceAllocator.MAX_KEYS_PER_CHOICE || byAvailability;
            long sum = 0L;
            for (long runs : top)
                sum += runs;
            upper = Math.min(upper, sum);
        }
        int bound = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, upper));
        // No two ingredients draw on one key and every paying key is used: the bound is the answer.
        if (bound == 0 || exact)
            return bound;
        // Otherwise only a real payment answers: the bound itself usually pays, and a binary search below it is the
        // rare case. Either way the answer is one a probe achieved.
        if (pays(pattern, bound, budget, choices, excluded, free))
            return bound;
        int lo = 0;
        int hi = bound - 1;
        while (lo < hi) {
            int mid = lo + (hi - lo + 1) / 2;
            if (pays(pattern, mid, budget, choices, excluded, free))
                lo = mid;
            else
                hi = mid - 1;
        }
        return lo;
    }

    /** Keeps the largest values in {@code top}, descending. */
    private static void insertTop(long[] top, long value) {
        if (value <= top[top.length - 1])
            return;
        int at = top.length - 1;
        while (at > 0 && top[at - 1] < value) {
            top[at] = top[at - 1];
            at--;
        }
        top[at] = value;
    }

    /**
     * Whether {@code runs} runs of {@code pattern} can be paid in full out of a fresh ledger over {@code snapshot}'s
     * remembered availability.
     */
    private static <K> boolean pays(ProductionPattern<K> pattern, int runs, PlanBudget<K> snapshot,
            IngredientChoices<K> choices, Predicate<K> excluded, ChoiceAllocator.FreeMemo<K> free) {
        PlanBudget<K> budget = snapshot.fresh();
        List<ProductionEntry<K>> ingredients = pattern.ingredients();
        for (int index : ChoiceAllocator.payOrder(pattern, choice -> choices.candidates(pattern, choice), budget)) {
            ProductionEntry<K> ingredient = ingredients.get(index);
            long need = (long) ingredient.count() * runs;
            if (!pattern.isChoice(ingredient.key())) {
                if (budget.take(ingredient.key(), need) < need)
                    return false;
                continue;
            }
            ChoiceAllocator.Payment<K> payment = ChoiceAllocator.pay(ingredient.count(), runs,
                    choices.candidates(pattern, ingredient.key()), budget, choices, excluded, free);
            if (payment.remainderRuns() > 0)
                return false;
        }
        return true;
    }

    /** How many items of its result {@code pattern} could yield right now, 0 when an ingredient is missing. */
    public static <K> long producibleAmount(ProductionPattern<K> pattern, ToLongFunction<? super K> available) {
        return producibleAmount(pattern, available, IngredientChoices.none());
    }

    /** {@link #producibleAmount(ProductionPattern, ToLongFunction)} with the keys that may pay a choice (ADR-082). */
    public static <K> long producibleAmount(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices) {
        return producibleAmount(pattern, available, choices, FluidSupply.none());
    }

    /** {@link #producibleAmount(ProductionPattern, ToLongFunction, IngredientChoices)} with fluid (issue #55). */
    public static <K> long producibleAmount(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices, FluidSupply<K> fluids) {
        return producibleAmount(pattern, available, choices, fluids, FluidRoutes.buckets());
    }

    /**
     * {@link #producibleAmount(ProductionPattern, ToLongFunction, IngredientChoices, FluidSupply)} with the route each
     * fluid cell takes to the pattern's station (issue #70, {@link #runsPossible(ProductionPattern, ToLongFunction,
     * IngredientChoices, FluidSupply, FluidRoutes)}).
     */
    public static <K> long producibleAmount(ProductionPattern<K> pattern, ToLongFunction<? super K> available,
            IngredientChoices<K> choices, FluidSupply<K> fluids, FluidRoutes routes) {
        int runs = runsPossible(pattern, available, choices, fluids, routes);
        return runs == 0 ? 0L : (long) runs * pattern.resultPerRun();
    }

    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return ((a ^ sum) & (b ^ sum)) < 0 ? Long.MAX_VALUE : sum;
    }

    /**
     * How the fluid cells of one pattern reach <b>its</b> station (issue #70, ADR-093): the route of each fluid and the
     * millibuckets already standing in the station that a new tank line may use first. {@link #at} answers with the
     * same {@link ProductionPlanInput.FluidRouting} and {@link ProductionPlanInput.StationResidue} the
     * {@link ProductionPlanner} is given, so the makeable count and the plan agree.
     */
    public interface FluidRoutes {
        /** The route a new line of {@code fluid} (a registry id) to the station takes. */
        FluidRoute route(String fluid);

        /** Millibuckets of {@code fluid} at the station a new tank line may use; never negative. */
        long residueMb(String fluid);

        /** Every fluid goes by bucket and nothing stands in the station: the answer without crane tanks. */
        static FluidRoutes buckets() {
            return new FluidRoutes() {
                @Override
                public FluidRoute route(String fluid) {
                    return FluidRoute.BUCKET;
                }

                @Override
                public long residueMb(String fluid) {
                    return 0L;
                }
            };
        }

        /** The routes and residue of {@code station}, asked of the planner's own routing and residue. */
        static <L> FluidRoutes at(L station, ProductionPlanInput.FluidRouting<L> routing,
                ProductionPlanInput.StationResidue<L> residue) {
            Objects.requireNonNull(station, "station");
            Objects.requireNonNull(routing, "routing");
            Objects.requireNonNull(residue, "residue");
            return new FluidRoutes() {
                @Override
                public FluidRoute route(String fluid) {
                    return routing.route(fluid, station);
                }

                @Override
                public long residueMb(String fluid) {
                    return residue.usableMb(fluid, station);
                }
            };
        }
    }

    /**
     * How many items of {@code key} the aisle could produce right now: the best single pattern, never the sum of
     * several. Two patterns for one item usually compete for the same ingredients, so adding them up would promise
     * items twice; taking the best one is the amount that is certainly reachable.
     */
    public static <K> long producibleAmount(Collection<? extends ProductionPattern<K>> patterns, K key,
            ToLongFunction<? super K> available) {
        return producibleAmount(patterns, key, available, IngredientChoices.none());
    }

    /** {@link #producibleAmount(Collection, Object, ToLongFunction)} with the keys that may pay a choice (ADR-082). */
    public static <K> long producibleAmount(Collection<? extends ProductionPattern<K>> patterns, K key,
            ToLongFunction<? super K> available, IngredientChoices<K> choices) {
        Objects.requireNonNull(patterns, "patterns");
        Objects.requireNonNull(key, "key");
        long best = 0L;
        for (ProductionPattern<K> pattern : patterns) {
            if (pattern.produces(key))
                best = Math.max(best, producibleAmount(pattern, available, choices));
        }
        return best;
    }

    /**
     * The pattern that can make the most of {@code key} right now, or empty when none of them can make any. Ties keep
     * the first pattern in iteration order, so the same warehouse always picks the same pattern.
     */
    public static <K> Optional<ProductionPattern<K>> bestPatternFor(Collection<? extends ProductionPattern<K>> patterns,
            K key, ToLongFunction<? super K> available) {
        return bestPatternFor(patterns, key, available, IngredientChoices.none());
    }

    /** {@link #bestPatternFor(Collection, Object, ToLongFunction)} with the keys that may pay a choice (ADR-082). */
    public static <K> Optional<ProductionPattern<K>> bestPatternFor(Collection<? extends ProductionPattern<K>> patterns,
            K key, ToLongFunction<? super K> available, IngredientChoices<K> choices) {
        Objects.requireNonNull(patterns, "patterns");
        Objects.requireNonNull(key, "key");
        ProductionPattern<K> best = null;
        long bestAmount = 0L;
        for (ProductionPattern<K> pattern : patterns) {
            if (!pattern.produces(key))
                continue;
            long amount = producibleAmount(pattern, available, choices);
            if (amount > bestAmount) {
                best = pattern;
                bestAmount = amount;
            }
        }
        return Optional.ofNullable(best);
    }

    /**
     * The first ingredient of {@code pattern} that {@code runs} runs cannot be paid for, or empty when all of them
     * can. This is what a refusal tells the player in stage 1: the missing item is theirs to supply, because nothing
     * here will produce it ({@code docs/warehouse-system.md} §3.5).
     */
    public static <K> Optional<ProductionEntry<K>> firstMissingIngredient(ProductionPattern<K> pattern, int runs,
            ToLongFunction<? super K> available) {
        return firstMissingIngredient(pattern, runs, available, IngredientChoices.none());
    }

    /**
     * {@link #firstMissingIngredient(ProductionPattern, int, ToLongFunction)} with the keys that may pay a choice
     * (ADR-082): a choice is missing when the whole runs its candidates hold together fall short, and it is named by the
     * filter's own entry.
     */
    public static <K> Optional<ProductionEntry<K>> firstMissingIngredient(ProductionPattern<K> pattern, int runs,
            ToLongFunction<? super K> available, IngredientChoices<K> choices) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(choices, "choices");
        if (runs < 1)
            return Optional.empty();
        Optional<K> result = pattern.itemResult().map(ProductionEntry::key);
        for (ProductionEntry<K> ingredient : pattern.ingredients()) {
            if (pattern.isChoice(ingredient.key())) {
                long whole = 0L;
                Set<K> seen = new HashSet<>();
                for (K key : choices.candidates(pattern, ingredient.key())) {
                    if (result.filter(key::equals).isPresent() || !seen.add(key))
                        continue;
                    whole += Math.max(0L, available.applyAsLong(key)) / ingredient.count();
                }
                if (whole < runs)
                    return Optional.of(ingredient);
                continue;
            }
            if (Math.max(0L, available.applyAsLong(ingredient.key())) < (long) ingredient.count() * runs)
                return Optional.of(ingredient);
        }
        return Optional.empty();
    }

    /**
     * What {@code runs} runs of {@code pattern} are first short of, or empty when they can be paid (issue #83): the
     * reason a Stock Keeper row waits. Item cells come first, exactly as {@link #firstMissingIngredient} names them;
     * then the fluid cells in cell order, claimed as {@link #runsPossible(ProductionPattern, ToLongFunction,
     * IngredientChoices, FluidSupply, FluidRoutes)} claims them: a fluid no delivery reaches or whose millibuckets fall
     * short is {@link Missing.Fluid} (never its filled bucket as an item), and a bucket-route cell whose empty
     * containers are short is {@link Missing.EmptyContainer} naming the delivery's own empty, which may be a Glass
     * Bottle. Empty for {@code runs < 1}.
     */
    public static <K> Optional<Missing<K>> firstMissing(ProductionPattern<K> pattern, int runs,
            ToLongFunction<? super K> available, IngredientChoices<K> choices, FluidSupply<K> fluids,
            FluidRoutes routes) {
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(available, "available");
        Objects.requireNonNull(choices, "choices");
        Objects.requireNonNull(fluids, "fluids");
        Objects.requireNonNull(routes, "routes");
        if (runs < 1)
            return Optional.empty();
        Optional<ProductionEntry<K>> item = firstMissingIngredient(pattern, runs, available, choices);
        if (item.isPresent())
            return Optional.of(new Missing.Item<>(item.get().key()));
        if (!pattern.hasFluids())
            return Optional.empty();
        List<FluidSupply.Delivery<K>> deliveries = new java.util.ArrayList<>(pattern.fluids().size());
        List<FluidRoute> cellRoutes = new java.util.ArrayList<>(pattern.fluids().size());
        for (FluidCell cell : pattern.fluids()) {
            FluidSupply.Delivery<K> delivery = fluids.delivery(cell.fluid()).orElse(null);
            if (delivery == null)
                return Optional.of(new Missing.Fluid<>(cell.fluid()));
            deliveries.add(delivery);
            cellRoutes.add(Objects.requireNonNull(routes.route(cell.fluid()), "route"));
        }
        FluidShort<K> shortfall = fluidShortfall(pattern, deliveries, cellRoutes, routes, available, runs);
        return shortfall == null ? Optional.empty() : Optional.of(shortfall.missing());
    }
}
