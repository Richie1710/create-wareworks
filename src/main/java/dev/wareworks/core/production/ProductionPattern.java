package dev.wareworks.core.production;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What one run of a player's machine turns into what ({@code docs/warehouse-system.md} §3.5, ADR-024): the ingredients
 * of one run and exactly one result, an item or a fluid (issue #82).
 * <p>
 * <b>Wareworks does not craft.</b> A pattern is not a recipe the mod executes: it only says which items have to be
 * <i>delivered</i> to a production station and which item is expected to come back into the warehouse through a normal
 * warehouse input afterwards. The crafting itself is done by the player's Create machinery, and nothing here checks
 * that the pattern matches a real recipe — a wrong pattern simply never produces its result and the order times out.
 * <p>
 * <b>Authored as a 3 x 3 grid, planned as a multiset.</b> A player fills a {@value #GRID_SIZE}-cell grid that reads
 * like a vanilla crafting recipe, because that is how recipes are written down. What the planner needs is something
 * else: <i>how many of each item</i> one run costs, because the machine arranges them itself and the crane carries one
 * item key per trip. {@link #fromGrid} is the bridge — it merges cells naming the same item into one
 * {@link ProductionEntry}, so three cells of one plank each become "3 planks" and cost <b>one</b> crane trip instead
 * of three.
 * <p>
 * Two rules make the pattern usable for planning, both enforced at construction:
 * <ul>
 * <li><b>the ingredients are distinct</b> after merging, so the amount needed for a run is one number per item;</li>
 * <li><b>the result must not be one of the ingredients.</b> Such a pattern would let {@link ProduciblePlanner} promise
 * an item out of itself, and stage 1 has no recursion that could ever resolve it (the result would be produced from a
 * result that is produced from …). Refusing it at construction keeps that loop unrepresentable instead of guarding
 * against it in every reader.</li>
 * </ul>
 * <b>Choice ingredients (ADR-082).</b> A cell may hold a Create List or Attribute Filter instead of an exact item. Its
 * key is then the <i>filter's own</i> key, and that key is one of {@link #choices()}: an ingredient that any item the
 * filter allows may pay for. The pattern stays a value — equal filters merge in {@link #fromGrid} like equal items,
 * different filters stay apart — and it never resolves a filter itself: the planners ask an
 * {@link IngredientChoices} which keys may pay for a choice, and {@link ChoiceAllocator} pays it in whole runs, the
 * largest stock first. An order is always created from the concrete keys that were chosen ({@link NodeLine}), never
 * from a choice, so nothing downstream of a plan ever sees a filter key. An item result is always one exact item.
 * <p>
 * <b>Fluid cells (issue #55, ADR-089).</b> A pattern may also name up to {@value FluidCell#MAX_PER_PATTERN}
 * {@link FluidCell}s: a fluid and the millibuckets one run takes. They are no ingredient entries (never part of the item
 * multiset, of {@link #choices()} or of {@link #ingredientItems()}); a pattern needs at least one item ingredient
 * <i>or</i> one fluid cell. A pattern without fluid cells is exactly what it was before.
 * <p>
 * <b>Fluid results (issue #82, ADR-096).</b> Instead of an item a pattern may make one fluid: {@link #fluidResult()},
 * a {@link FluidCell} naming the fluid and the millibuckets one run yields (1..{@value FluidCell#MAX_MB}). Exactly one
 * of {@link #result()} and {@link #fluidResult()} is present. For a fluid pattern the item component is {@code null}
 * and its accessor {@link #result()} throws, so a reader that forgot the fluid case fails loudly instead of mixing an
 * item count with millibuckets; what a pattern makes is asked through {@link #made()}, {@link #itemResult()} and
 * {@link #resultPerRun()}. A fluid result must not be the fluid of one of its own fluid cells, for the same reason the
 * item result must not be an ingredient.
 * <p>
 * Immutable and pure: no Minecraft types, so the whole producible computation is unit tested without a game.
 *
 * @param ingredients what one run consumes, 1..{@value #MAX_INGREDIENTS} entries with distinct keys (none only when the
 *                    pattern has a fluid cell)
 * @param result      the item one run is expected to yield; {@code null} for a pattern that makes a fluid, whose
 *                    accessor {@link #result()} then throws
 * @param choices     the ingredient keys that are choices (filters) rather than exact items; every one of them is an
 *                    ingredient key. Empty for a pattern of exact items, which is every pattern before ADR-082
 * @param fluids      the fluid cells (issue #55), at most {@value FluidCell#MAX_PER_PATTERN} with distinct fluids; empty
 *                    for every pattern before ADR-089
 * @param fluidResult the fluid one run is expected to yield (issue #82); empty for an item pattern, which is every
 *                    pattern before ADR-096
 * @param <K>         item key type
 */
public record ProductionPattern<K>(List<ProductionEntry<K>> ingredients, ProductionEntry<K> result, Set<K> choices,
                                   List<FluidCell> fluids, Optional<FluidCell> fluidResult) {
    /** Edge length of the authoring grid: a pattern reads like a vanilla crafting recipe. */
    public static final int GRID_WIDTH = 3;
    /** Cells of the authoring grid, {@value #GRID_WIDTH} x {@value #GRID_WIDTH}. */
    public static final int GRID_SIZE = GRID_WIDTH * GRID_WIDTH;
    /**
     * Distinct ingredients one pattern may name. It equals {@link #GRID_SIZE}, because that is the most distinct items
     * the grid can hold — cells naming the same item merge into one ingredient ({@link #fromGrid}).
     */
    public static final int MAX_INGREDIENTS = GRID_SIZE;

    public ProductionPattern {
        ingredients = List.copyOf(Objects.requireNonNull(ingredients, "ingredients"));
        Objects.requireNonNull(fluidResult, "fluidResult");
        if ((result == null) == fluidResult.isEmpty())
            throw new IllegalArgumentException("a pattern makes exactly one item or one fluid");
        fluids = List.copyOf(Objects.requireNonNull(fluids, "fluids"));
        if (fluids.size() > FluidCell.MAX_PER_PATTERN)
            throw new IllegalArgumentException("a pattern holds at most " + FluidCell.MAX_PER_PATTERN
                    + " fluid cells: " + fluids.size());
        if (fluids.size() == 2 && fluids.get(0).fluid().equals(fluids.get(1).fluid()))
            throw new IllegalArgumentException("a fluid may appear only once: " + fluids.get(0).fluid());
        if (ingredients.size() > MAX_INGREDIENTS || (ingredients.isEmpty() && fluids.isEmpty()))
            throw new IllegalArgumentException("a pattern needs 1.." + MAX_INGREDIENTS + " ingredients: "
                    + ingredients.size());
        List<K> seen = new ArrayList<>(ingredients.size());
        for (ProductionEntry<K> ingredient : ingredients) {
            if (seen.contains(ingredient.key()))
                throw new IllegalArgumentException("an ingredient may appear only once: " + ingredient.key());
            seen.add(ingredient.key());
        }
        if (result != null && seen.contains(result.key()))
            throw new IllegalArgumentException("a pattern must not produce one of its own ingredients: "
                    + result.key());
        if (fluidResult.isPresent()) {
            String made = fluidResult.get().fluid();
            for (FluidCell fluid : fluids) {
                if (fluid.fluid().equals(made))
                    throw new IllegalArgumentException("a pattern must not produce one of its own fluids: " + made);
            }
        }
        choices = Set.copyOf(Objects.requireNonNull(choices, "choices"));
        for (K choice : choices) {
            if (!seen.contains(choice))
                throw new IllegalArgumentException("a choice must be one of the ingredients: " + choice);
        }
    }

    /** A pattern that makes an item, as every pattern did before ADR-096. */
    public ProductionPattern(List<ProductionEntry<K>> ingredients, ProductionEntry<K> result, Set<K> choices,
            List<FluidCell> fluids) {
        this(ingredients, result, choices, fluids, Optional.empty());
    }

    /**
     * A pattern that makes the fluid {@code result} (issue #82): {@code result.millibuckets()} per run.
     *
     * @throws IllegalArgumentException if nothing is consumed, or the result is the fluid of one of {@code fluids}
     */
    public static <K> ProductionPattern<K> makingFluid(List<ProductionEntry<K>> ingredients, Set<K> choices,
            List<FluidCell> fluids, FluidCell result) {
        return new ProductionPattern<>(ingredients, null, choices, fluids,
                Optional.of(Objects.requireNonNull(result, "result")));
    }

    /**
     * {@link #fromGrid(List, ProductionEntry, Set, List)} for a pattern that makes the fluid {@code result} (issue
     * #82): the same merge of equal cells and the same choice rule.
     */
    public static <K> ProductionPattern<K> fromGridMakingFluid(List<ProductionEntry<K>> cells, Set<K> choices,
            List<FluidCell> fluids, FluidCell result) {
        Objects.requireNonNull(result, "result");
        return merged(cells, choices, fluids, (ingredients, used) -> makingFluid(ingredients, used, fluids, result));
    }

    /** A pattern without fluid cells, as every pattern was before ADR-089. */
    public ProductionPattern(List<ProductionEntry<K>> ingredients, ProductionEntry<K> result, Set<K> choices) {
        this(ingredients, result, choices, List.of());
    }

    /** A pattern of exact ingredients only, as every pattern was before ADR-082. */
    public ProductionPattern(List<ProductionEntry<K>> ingredients, ProductionEntry<K> result) {
        this(ingredients, result, Set.of());
    }

    /**
     * The pattern a filled 3 x 3 grid describes: the cells that name the same item are merged into one ingredient,
     * keeping the order in which the items first appear in the grid (so the list reads the way the grid does).
     * <p>
     * This is the only place the grid layout matters. Everything downstream — the producible computation, the supply
     * lines, the crane — sees the merged multiset.
     *
     * @param cells  the filled cells in grid order, 1..{@value #GRID_SIZE} entries; keys may repeat, and the merged
     *               total of an item saturates at {@link ProductionEntry#MAX_COUNT}
     * @param result what one run is expected to yield
     * @throws IllegalArgumentException if there are no cells, more than {@value #GRID_SIZE} of them, or the result is
     *                                  one of the ingredients
     */
    public static <K> ProductionPattern<K> fromGrid(List<ProductionEntry<K>> cells, ProductionEntry<K> result) {
        return fromGrid(cells, result, Set.of());
    }

    /**
     * {@link #fromGrid(List, ProductionEntry)} with filter cells (ADR-082): the keys in {@code choices} are filters,
     * and cells holding the same filter merge into one choice ingredient exactly as equal items merge — four cells of
     * "any plank" become one choice of 4. Two different filters stay two ingredients even when they allow the same
     * items; the planner resolves the overlap ({@link ChoiceAllocator#payOrder}).
     *
     * @param choices the cell keys that are filters; keys that no cell holds are ignored
     */
    public static <K> ProductionPattern<K> fromGrid(List<ProductionEntry<K>> cells, ProductionEntry<K> result,
            Set<K> choices) {
        return fromGrid(cells, result, choices, List.of());
    }

    /**
     * {@link #fromGrid(List, ProductionEntry, Set)} with fluid cells (issue #55): the grid may then be empty, because a
     * fluid cell is an ingredient too.
     */
    public static <K> ProductionPattern<K> fromGrid(List<ProductionEntry<K>> cells, ProductionEntry<K> result,
            Set<K> choices, List<FluidCell> fluids) {
        return merged(cells, choices, fluids,
                (ingredients, used) -> new ProductionPattern<>(ingredients, result, used, fluids));
    }

    /** The grid merge both result kinds share: equal cells become one ingredient, unused choices are dropped. */
    private static <K> ProductionPattern<K> merged(List<ProductionEntry<K>> cells, Set<K> choices,
            List<FluidCell> fluids,
            java.util.function.BiFunction<List<ProductionEntry<K>>, Set<K>, ProductionPattern<K>> build) {
        Objects.requireNonNull(cells, "cells");
        Objects.requireNonNull(choices, "choices");
        Objects.requireNonNull(fluids, "fluids");
        if ((cells.isEmpty() && fluids.isEmpty()) || cells.size() > GRID_SIZE)
            throw new IllegalArgumentException("a pattern grid holds 1.." + GRID_SIZE + " filled cells: "
                    + cells.size());
        Map<K, ProductionEntry<K>> merged = new LinkedHashMap<>();
        for (ProductionEntry<K> cell : cells) {
            Objects.requireNonNull(cell, "cell");
            merged.merge(cell.key(), cell, (existing, added) -> existing.plus(added.count()));
        }
        Set<K> used = new LinkedHashSet<>();
        for (K choice : choices) {
            if (merged.containsKey(choice))
                used.add(choice);
        }
        return build.apply(List.copyOf(merged.values()), used);
    }

    /** A pattern of one ingredient, e.g. one log to four planks. */
    public static <K> ProductionPattern<K> of(K ingredient, int ingredientCount, K result, int resultCount) {
        return new ProductionPattern<>(List.of(new ProductionEntry<>(ingredient, ingredientCount)),
                new ProductionEntry<>(result, resultCount));
    }

    /**
     * The item one run yields.
     *
     * @throws IllegalStateException for a pattern that makes a fluid: use {@link #made()} or {@link #itemResult()}
     */
    @Override
    public ProductionEntry<K> result() {
        if (result == null)
            throw new IllegalStateException("makes a fluid: use made()");
        return result;
    }

    /** Whether this pattern makes a fluid rather than an item (issue #82). */
    public boolean makesFluid() {
        return fluidResult.isPresent();
    }

    /** The item result, empty for a pattern that makes a fluid. */
    public Optional<ProductionEntry<K>> itemResult() {
        return Optional.ofNullable(result);
    }

    /** What one run makes: the result item, or the result fluid. */
    public Made<K> made() {
        return result != null ? Made.item(result.key()) : Made.fluid(fluidResult.get().fluid());
    }

    /** Whether one run of this pattern makes {@code target}. */
    public boolean makes(Made<K> target) {
        return made().equals(target);
    }

    /** Whether one run of this pattern yields the item {@code key}; never true for a pattern that makes a fluid. */
    public boolean produces(K key) {
        return result != null && result.key().equals(key);
    }

    /** Whether one run of this pattern yields the fluid {@code fluid}; never true for an item pattern. */
    public boolean producesFluid(String fluid) {
        return fluidResult.isPresent() && fluidResult.get().fluid().equals(fluid);
    }

    /**
     * What one run yields in the result's own unit: items for an item result, millibuckets for a fluid result. The
     * run arithmetic below ({@link #runsFor}, {@link #runsWithin}, {@link #resultFor}) counts in this unit.
     */
    public int resultPerRun() {
        return result != null ? result.count() : fluidResult.get().millibuckets();
    }

    /**
     * Whether one run of this pattern consumes exactly {@code key}: an exact ingredient. Never true for a choice
     * (ADR-082), whose key is a filter no rack holds; what a choice may consume is the planner's question
     * ({@link IngredientChoices}).
     */
    public boolean consumes(K key) {
        for (ProductionEntry<K> ingredient : ingredients) {
            if (ingredient.key().equals(key) && !choices.contains(key))
                return true;
        }
        return false;
    }

    /** Whether {@code key} is one of this pattern's choice ingredients (a filter cell, ADR-082). */
    public boolean isChoice(K key) {
        return choices.contains(key);
    }

    /** Whether any ingredient of this pattern is a choice (ADR-082). */
    public boolean hasChoices() {
        return !choices.isEmpty();
    }

    /** The exact ingredients, in pattern order. */
    public List<ProductionEntry<K>> exactIngredients() {
        if (choices.isEmpty())
            return ingredients;
        List<ProductionEntry<K>> exact = new ArrayList<>(ingredients.size());
        for (ProductionEntry<K> ingredient : ingredients) {
            if (!choices.contains(ingredient.key()))
                exact.add(ingredient);
        }
        return List.copyOf(exact);
    }

    /** The choice ingredients (ADR-082), in pattern order. */
    public List<ProductionEntry<K>> choiceIngredients() {
        if (choices.isEmpty())
            return List.of();
        List<ProductionEntry<K>> chosen = new ArrayList<>(choices.size());
        for (ProductionEntry<K> ingredient : ingredients) {
            if (choices.contains(ingredient.key()))
                chosen.add(ingredient);
        }
        return List.copyOf(chosen);
    }

    /** Whether this pattern names any fluid cell (issue #55). */
    public boolean hasFluids() {
        return !fluids.isEmpty();
    }

    /** Items one run consumes in total, over all item ingredients (fluid cells are no items). */
    public int ingredientItems() {
        long total = 0;
        for (ProductionEntry<K> ingredient : ingredients)
            total += ingredient.count();
        return (int) Math.min(Integer.MAX_VALUE, total);
    }

    /**
     * How many runs are needed for at least {@code amount} of the result (at least 1), in items or millibuckets
     * ({@link #resultPerRun()}). Saturates instead of
     * overflowing, so an absurd amount asks for as many runs as fit into an {@code int}.
     */
    public int runsFor(long amount) {
        if (amount <= 0L)
            return 1;
        int perRun = resultPerRun();
        long runs = (amount + perRun - 1) / perRun;
        return (int) Math.min(Integer.MAX_VALUE, Math.max(1L, runs));
    }

    /**
     * How many whole runs of this pattern fit into {@code room} of the result (items or millibuckets) — what a maximum leaves space for
     * ({@code StockRule#headroom}), rounded <b>down</b>, because a pattern cannot be cut in half.
     * <p>
     * It is the shared form of one rule used in two places: an automatic restock order never overshoots its rule's own
     * maximum ({@code RestockPlanner}, M15 review fix), and a step of a production plan is refused when its product
     * would not fit under the maximum of the intermediate it makes ({@link PlanRefusal#NO_ROOM}, M20). Two
     * implementations of it would be two answers to the same question.
     *
     * @param room result items there is space for; 0 or less fits no run at all
     */
    public int runsWithin(long room) {
        if (room <= 0L)
            return 0;
        return (int) Math.min(Integer.MAX_VALUE, room / resultPerRun());
    }

    /**
     * What {@code runs} runs are expected to yield, in items or millibuckets, saturating at {@link Integer#MAX_VALUE}.
     * <p>
     * There is deliberately no counterpart that returns the ingredient <b>totals</b> as {@link ProductionEntry}s: an
     * entry's count is bounded by one pattern's worth, while a total over many runs is not. Totals are computed where
     * they are used, as the {@code required} amount of a {@link SupplyLine} ({@link ProductionOrder#start}).
     */
    public int resultFor(int runs) {
        if (runs < 1)
            throw new IllegalArgumentException("runs must be at least 1: " + runs);
        return (int) Math.min(Integer.MAX_VALUE, (long) resultPerRun() * runs);
    }
}
