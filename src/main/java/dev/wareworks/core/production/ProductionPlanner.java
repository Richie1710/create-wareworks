package dev.wareworks.core.production;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * Works out the <b>whole chain</b> an order needs, at the moment of the click ({@code docs/warehouse-system.md} §3.5.6,
 * ADR-032, M20, issue #4): order a chest with logs but no planks in the racks, and this is what answers "planks from
 * logs at the saw, then the chest from those planks at the crafter" — or refuses the click and <b>names the item</b>
 * that is really missing.
 * <p>
 * <b>Wareworks still crafts nothing.</b> Every step of a plan is an ordinary production order at one of the player's own
 * machines (ADR-024): the crane delivers the ingredients, the machine works, the product comes back through a warehouse
 * input into a rack, and the crane fetches it again for the next step. There is deliberately no machine-to-machine
 * shortcut and no intermediate the controller holds — every intermediate is a real crane trip through a real rack,
 * which is what keeps the stock index and every surface honest.
 * <p>
 * <b>Decided once, and then it is over.</b> The plan is computed from one availability snapshot ({@link PlanBudget}) and
 * either turned into orders in the same tick or thrown away. That is what makes a refusal actionable: the answer is
 * "Oak Log is missing" <i>before</i> the crane starts, instead of an accepted order whose logs are already in a sawmill
 * when the same sentence finally appears on a status line.
 *
 * <h2>The walk</h2>
 * Depth first, in pattern order, post-order (children before parents):
 * <ol>
 * <li>An item's patterns are tried in the order "the one that could make the most of it right now first, ties by aisle
 * order" — the first of them is exactly what {@code ProduciblePlanner#bestPatternFor} picks, so a rule, a player and a
 * step all start from the same pattern. When no pattern can make any of it — the normal case for an item the chain has
 * yet to make — that order is plain aisle order.</li>
 * <li><b>A pattern that leads nowhere is not the answer.</b> When the subtree under the preferred pattern cannot be
 * made, the next pattern for the same item is tried, and only when <i>every</i> pattern for it fails is the refusal
 * reported ({@link #MAX_EXTRA_PATTERN_ATTEMPTS} bounds how many such retries one walk may spend). Without that fallback a
 * chain the aisle really can make was refused because one pattern out of two was a dead end, and the refusal named an
 * ingredient of the pattern nobody would have used — which is the one sentence this feature is judged by (M20 review
 * fix). Two branches that need the same item therefore normally use the same pattern, and differ only when one of them
 * could not be made with it.</li>
 * <li>Every ingredient is paid for out of the racks as far as the budget reaches, and <b>only the rest</b> becomes a
 * step of its own: three planks in stock of the eight a chest needs are used, and a step makes the other five. An
 * ingredient the budget pays for in full is a leaf and is never expanded.</li>
 * <li>A step that cannot be made is not a stall but a refusal, and the refusal travels up with the item it is about
 * ({@link PlanRefusal}).</li>
 * </ol>
 * <b>A plan is a tree, not a graph</b> ({@link ProductionPlan}), and that is deliberate: two branches that need the
 * same intermediate get a step each, one per parent ingredient line, and each of them makes whole runs, so a plan
 * regularly commits more raw material than the chain strictly needs. Pooling one step's surplus into the other branch
 * would mean an order whose ingredients <i>nobody is making</i> — it would have no open child, so the rule that a
 * blocked parent fetches nothing and does not time out would not cover it, and it could time out while the step it was
 * silently waiting for was still running. The surplus is not lost either way: it lands in a rack as items nobody
 * promised.
 *
 * <h2>What bounds it</h2>
 * <b>There is no depth limit.</b> A chain may be as deep as the player's machines make it. Three things bound it
 * instead, and each of them names the item it bit on:
 * <ul>
 * <li><b>Cycles, always.</b> The result keys on the current path are carried down; a step for an item already on the
 * path, or a pattern that would <i>consume</i> what a step further up makes, is {@link PlanRefusal#LOOP} — refused
 * before anything is converted. Iron ingot to iron block and back therefore terminates by construction, and it is what
 * makes a plan finite without counting levels. A loop only rules out <b>that pattern</b>: another pattern for the same
 * item is tried before the walk gives up.</li>
 * <li><b>The step count</b> ({@link PlanLimits#maxSteps()}, and the aisle's free order slots), which also bounds how
 * deep a chain can get: every level costs at least one step.</li>
 * <li><b>The ingredient items</b> ({@link PlanLimits#maxIngredientItems()}) — what one click may hand to machines over
 * every step, which is the number that really bounds what a click can lose ({@code §3.5.4}).</li>
 * </ul>
 * <b>A bound clamps before it refuses.</b> A plan that does not fit is tried again with fewer runs of the ordered item —
 * cost is monotone in those runs, so the largest plan that fits is found by a binary search of at most 31 walks — and the
 * click is refused only when not even <b>one</b> run fits. That is the same clamp a single-level order has always had:
 * {@code startProductionOrder} bounded its runs by the ingredients that were really there rather than refusing, and the
 * request was told the amount it was granted. A refusal is therefore always about something a smaller order cannot
 * escape.
 * <p>
 * <h2>Choice ingredients (ADR-082)</h2>
 * A filter cell is paid by {@link ChoiceAllocator}: whole runs, the largest stock first, several kinds only when one is
 * short. The keys it may use come from {@link ProductionPlanInput#choices()}, never the step's own result and never an
 * item the chain is making further up (those are left out, not refused as a loop). What stock cannot pay is made from
 * <b>one</b> producible candidate, the one that could make the most right now first; a further candidate costs one of
 * the walk's extra attempts. When no allowed item is in stock and nothing makes one, the step is refused with
 * {@link PlanRefusal#NO_MATCHING_ITEM}, naming the filter. Every step carries its concrete lines ({@link PlanNode#lines()})
 * and every child the index of the line it feeds, so the orders a plan creates never hold a filter.
 * <p>
 * <b>At a step limit of 1 this is the pre-M20 planner</b>, answer for answer: one order for the ordered item, its runs
 * clamped by the ingredients in the racks, and {@link PlanRefusal#MISSING_INGREDIENT} naming the first ingredient one
 * run cannot be paid for.
 *
 * <h2>Cost</h2>
 * One bounded pass at a click, touching no inventory and no world. One walk visits at most {@code stepLimit} nodes plus
 * the one that refused, each scanning the aisle's patterns once for one item (the ranked candidates are cached per item
 * for the whole plan), each node looking at up to {@value ProductionPattern#MAX_INGREDIENTS} ingredients. A walk may
 * additionally spend a bounded number of attempts on alternative patterns ({@link #MAX_EXTRA_PATTERN_ATTEMPTS}), so its
 * work stays bounded by {@code (extra attempts + 1) × (stepLimit + 1)} node attempts however the patterns are written. One
 * plan takes at most the 31 walks of the clamp's binary search plus two per pattern of the <b>ordered</b> item that turns
 * out to be a dead end, because a root pattern that cannot make even one run is given up on after those two. The
 * availability function is asked at most once per item for the whole plan, however many walks it takes, and so is the
 * ranking of an item's patterns.
 * <p>
 * Pure Java with no Minecraft types, so every branch of it is a unit test.
 */
public final class ProductionPlanner {
    /**
     * Attempts at an <b>alternative</b> pattern one walk may spend before it gives up and reports the refusal
     * ({@code min(64, max(8, stepLimit))}).
     * <p>
     * The first pattern of every item is always tried, so this bounds only the fallback and never the walk itself: a
     * chain that works with the preferred patterns costs exactly what it cost before the fallback existed. It exists
     * because trying every pattern of every item is exponential in the depth of the chain, and a click has to answer in
     * one tick whatever a player has written into their aisle.
     */
    private static final int MAX_EXTRA_PATTERN_ATTEMPTS = 64;
    /** The smallest fallback budget, so a shallow chain can always try every pattern it has. */
    private static final int MIN_EXTRA_PATTERN_ATTEMPTS = 8;

    private ProductionPlanner() {
    }

    /**
     * The chain that would make {@code amount} items of {@code key}, or the refusal that names what is in the way.
     *
     * @param input  the aisle's patterns, the budget, the bounds, the paused items and the free order slots — one
     *               consistent snapshot, which the planner never mutates
     * @param key    the ordered item
     * @param amount result items the click asked for, at least 1. The plan may promise less
     *               ({@link ProductionPlan#rootPromise()}) when the ingredients or a bound did not allow more
     * @throws IllegalArgumentException if {@code amount < 1}
     */
    public static <K, L> ProductionPlanResult<K, L> plan(ProductionPlanInput<K, L> input, K key, long amount) {
        Objects.requireNonNull(key, "key");
        return planMade(input, Made.item(key), amount);
    }

    /**
     * The chain that would make {@code millibuckets} of the fluid {@code fluid} (issue #82, ADR-096), or the refusal
     * that names what is in the way. The same walk as {@link #plan}, rooted at a pattern that makes the fluid
     * ({@link ProductionPattern#producesFluid}); never at an item pattern whose result is the fluid's bucket. Its
     * promise ({@link ProductionPlan#rootPromise()}) is in millibuckets.
     * <p>
     * Unlike an ordered item, the fluid must fit into the bays ({@link FluidSupply#roomMb}): made fluid that no bay can
     * take would wait at a Fluid Intake for ever, so a plan is clamped to the room and refused
     * {@link PlanRefusal#NO_ROOM} when not one run fits. {@link PlanRefusal#PAUSED} when the fluid's own safety stop
     * holds ({@link FluidSupply#paused}). A refusal about the fluid names it by its bucket
     * ({@link FluidSupply#bucketOf}), or by nothing when it has none.
     *
     * @param fluid        the fluid's registry id
     * @param millibuckets what the click asked for, at least 1
     * @throws IllegalArgumentException if {@code millibuckets < 1}
     */
    public static <K, L> ProductionPlanResult<K, L> planFluid(ProductionPlanInput<K, L> input, String fluid,
            long millibuckets) {
        Objects.requireNonNull(fluid, "fluid");
        return planMade(input, Made.fluid(fluid), millibuckets);
    }

    private static <K, L> ProductionPlanResult<K, L> planMade(ProductionPlanInput<K, L> input, Made<K> target,
            long amount) {
        Objects.requireNonNull(input, "input");
        if (amount < 1L)
            throw new IllegalArgumentException("amount must be at least 1: " + amount);
        // The ordered item's own two structural answers do not depend on how much was asked for, so they are given
        // without a walk: the warehouse has stopped making it, or nothing here makes it at all.
        if (isPaused(input, target))
            return ProductionPlanResult.refused(PlanRefusal.PAUSED, aboutOf(input, target));
        PlanCache<K, L> ranked = new PlanCache<>(input.choices());
        List<StationPattern<K, L>> roots = candidatesFor(input, ranked, target);
        if (roots.isEmpty())
            return ProductionPlanResult.refused(PlanRefusal.NO_PATTERN, aboutOf(input, target));
        // The ordered item's own patterns are tried like every other item's: a chest the aisle can build two ways is
        // not refused because the first way happens to be a dead end.
        Reported<K> reported = new Reported<>();
        for (StationPattern<K, L> root : roots) {
            int wanted = root.pattern().runsFor(amount);
            Attempt<K, L> whole = attempt(input, ranked, root, target, amount, wanted);
            Attempt<K, L> best = whole;
            if (best.failed() && wanted > 1) {
                // The whole order did not fit. One run of the ordered item is the smallest thing a pattern can make, so
                // it decides whether anything at all is possible — and its refusal is the one the player is told about,
                // because it is the one no smaller order can escape.
                Attempt<K, L> smallest = attempt(input, ranked, root, target, amount, 1);
                best = smallest.failed() ? smallest
                        : largestThatFits(input, ranked, root, target, amount, smallest, wanted - 1);
            }
            // A plan smaller than the click keeps what stopped the whole of it, so the player is told why (issue #42).
            if (!best.failed())
                return whole.failed() ? ProductionPlanResult.shortened(best.plan(), whole.refusal(), whole.about())
                        : ProductionPlanResult.accepted(best.plan());
            reported.record(best.refusal(), best.about());
        }
        return ProductionPlanResult.refused(reported.reason(), reported.about());
    }

    /** Whether the warehouse has stopped making {@code target}: an item's or a fluid's safety stop. */
    private static <K, L> boolean isPaused(ProductionPlanInput<K, L> input, Made<K> target) {
        return target instanceof Made.Fluid<K> fluid ? input.fluids().paused(fluid.fluid())
                : input.isPaused(((Made.Item<K>) target).key());
    }

    /**
     * The item a refusal about {@code target} names: the item itself, or a fluid's bucket ({@link FluidSupply#bucketOf});
     * {@code null} for a fluid without one.
     */
    private static <K, L> K aboutOf(ProductionPlanInput<K, L> input, Made<K> target) {
        return target instanceof Made.Fluid<K> fluid ? input.fluids().bucketOf(fluid.fluid()).orElse(null)
                : ((Made.Item<K>) target).key();
    }

    /**
     * The largest plan that fits, between one run of the ordered item (which is known to fit) and {@code hi} runs
     * (which is known not to). Cost, step count and room use are all monotone in the ordered item's runs — fewer runs
     * need fewer ingredients, and an ingredient the racks can pay for is not expanded at all — so a binary search finds
     * the largest one in at most 31 walks instead of walking down run by run.
     */
    private static <K, L> Attempt<K, L> largestThatFits(ProductionPlanInput<K, L> input,
            PlanCache<K, L> ranked, StationPattern<K, L> root, Made<K> target, long amount,
            Attempt<K, L> fits, int hi) {
        Attempt<K, L> best = fits;
        int lo = fits.rootRuns();
        while (lo < hi) {
            int mid = lo + (hi - lo + 1) / 2;
            Attempt<K, L> tried = attempt(input, ranked, root, target, amount, mid);
            if (tried.failed()) {
                hi = mid - 1;
            } else {
                best = tried;
                lo = mid;
            }
        }
        return best;
    }

    private static <K, L> Attempt<K, L> attempt(ProductionPlanInput<K, L> input,
            PlanCache<K, L> ranked, StationPattern<K, L> root, Made<K> target, long amount, int rootRuns) {
        return new Walk<>(input, ranked).run(root, target, amount, rootRuns);
    }

    /**
     * The patterns of this aisle that make {@code target}, <b>best first</b>: the one that could make the most of it
     * against the plan's starting availability leads, ties keep aisle order, and when none of them can make any right
     * now — the normal case for an item the chain has yet to produce — the order is plain aisle order. Remembered for
     * the whole plan, so the availability is asked once per item however many walks a plan takes.
     * <p>
     * Measuring against the starting snapshot rather than against what the walk has already spent is deliberate: the
     * ranking is then the same for every branch of one plan and does not depend on the order the branches are walked in,
     * which is what makes a plan reproducible and its cost monotone in the ordered item's runs. At the head of the list
     * stands the very pattern {@code startProductionOrder} picks today.
     */
    private static <K, L> List<StationPattern<K, L>> candidatesFor(ProductionPlanInput<K, L> input,
            PlanCache<K, L> cache, Made<K> target) {
        List<StationPattern<K, L>> found = cache.ranked.get(target);
        if (found == null) {
            found = rank(input, target);
            cache.ranked.put(target, found);
        }
        return found;
    }

    /**
     * What one plan remembers across all its walks: the ranked patterns of every item, the candidates of every choice
     * of every pattern (asked of {@link IngredientChoices} once per pattern object and choice), the make candidates of
     * every choice, and the free stock memo of {@link ChoiceAllocator}.
     */
    private static final class PlanCache<K, L> {
        private final Map<Made<K>, List<StationPattern<K, L>>> ranked = new LinkedHashMap<>();
        private final Map<ProductionPattern<K>, Map<K, List<K>>> choiceCandidates = new IdentityHashMap<>();
        private final Map<ProductionPattern<K>, Map<K, List<K>>> makeCandidates = new IdentityHashMap<>();
        private final ChoiceAllocator.FreeMemo<K> free;

        private PlanCache(IngredientChoices<K> choices) {
            this.free = new ChoiceAllocator.FreeMemo<>(choices);
        }
    }

    /** The keys that may pay {@code choice} of {@code pattern}, asked once per plan. */
    private static <K, L> List<K> choiceCandidates(ProductionPlanInput<K, L> input, PlanCache<K, L> cache,
            ProductionPattern<K> pattern, K choice) {
        return cache.choiceCandidates.computeIfAbsent(pattern, p -> new HashMap<>())
                .computeIfAbsent(choice, c -> List.copyOf(input.choices().candidates(pattern, c)));
    }

    /**
     * The candidates of {@code choice} the aisle could <b>make</b>: a pattern here produces them and they are not paused,
     * the one that could make the most right now first, ties in candidate order (D8). Remembered for the whole plan.
     */
    private static <K, L> List<K> makeCandidates(ProductionPlanInput<K, L> input, PlanCache<K, L> cache,
            ProductionPattern<K> pattern, K choice) {
        Map<K, List<K>> byChoice = cache.makeCandidates.computeIfAbsent(pattern, p -> new HashMap<>());
        List<K> found = byChoice.get(choice);
        if (found != null)
            return found;
        ToLongFunction<K> snapshot = input.budget()::snapshot;
        List<K> makers = new ArrayList<>(2);
        Map<K, Long> producible = new HashMap<>();
        for (K candidate : choiceCandidates(input, cache, pattern, choice)) {
            if (input.isPaused(candidate) || producible.containsKey(candidate))
                continue;
            List<StationPattern<K, L>> patterns = candidatesFor(input, cache, Made.item(candidate));
            if (patterns.isEmpty())
                continue;
            long best = 0L;
            for (StationPattern<K, L> maker : patterns)
                best = Math.max(best, ProduciblePlanner.producibleAmount(maker.pattern(), snapshot, input.choices(),
                        input.fluids(), routesAt(input, maker.station())));
            producible.put(candidate, best);
            makers.add(candidate);
        }
        makers.sort(Comparator.comparingLong((K candidate) -> producible.get(candidate)).reversed());
        found = List.copyOf(makers);
        byChoice.put(choice, found);
        return found;
    }

    /** How the fluid cells of a pattern at {@code station} are delivered, as this plan routes them (issue #70). */
    private static <K, L> ProduciblePlanner.FluidRoutes routesAt(ProductionPlanInput<K, L> input, L station) {
        return ProduciblePlanner.FluidRoutes.at(station, input.fluidRouting(), input.stationResidue());
    }

    private static <K, L> List<StationPattern<K, L>> rank(ProductionPlanInput<K, L> input, Made<K> target) {
        ToLongFunction<K> snapshot = input.budget()::snapshot;
        List<StationPattern<K, L>> candidates = new ArrayList<>(2);
        Map<StationPattern<K, L>, Long> producible = new IdentityHashMap<>();
        for (StationPattern<K, L> candidate : input.patterns()) {
            if (!candidate.pattern().makes(target))
                continue;
            candidates.add(candidate);
            producible.put(candidate,
                    ProduciblePlanner.producibleAmount(candidate.pattern(), snapshot, input.choices(), input.fluids(),
                            routesAt(input, candidate.station())));
        }
        if (candidates.size() > 1) {
            // A stable sort, so the head is "the best, ties by aisle order" and the tail keeps aisle order too.
            candidates.sort(Comparator.comparingLong((StationPattern<K, L> candidate) -> producible.get(candidate))
                    .reversed());
        }
        return List.copyOf(candidates);
    }

    /**
     * The refusal a caller is told about when several patterns were tried and all of them failed.
     * <p>
     * The <b>first</b> pattern's refusal is the one reported, because that is the pattern the aisle would have used —
     * with one exception: a {@link PlanRefusal#LOOP} says that <i>this pattern</i> cannot be used here (it would convert
     * an item into itself), not that the item cannot be made, so a later pattern's answer is the more actionable one and
     * takes precedence over it (M20 review fix).
     */
    private static final class Reported<K> {
        private PlanRefusal reason;
        private K about;

        private void record(PlanRefusal next, K item) {
            if (next == null)
                return;
            if (reason == null || (reason == PlanRefusal.LOOP && next != PlanRefusal.LOOP)) {
                reason = next;
                about = item;
            }
        }

        private PlanRefusal reason() {
            return reason;
        }

        private K about() {
            return about;
        }
    }

    /** One walk: either a plan for a given number of runs of the ordered item, or the refusal that stopped it. */
    private record Attempt<K, L>(ProductionPlan<K, L> plan, PlanRefusal refusal, K about, int rootRuns) {
        static <K, L> Attempt<K, L> of(ProductionPlan<K, L> plan, int rootRuns) {
            return new Attempt<>(plan, null, null, rootRuns);
        }

        static <K, L> Attempt<K, L> refused(PlanRefusal refusal, K about, int rootRuns) {
            return new Attempt<>(null, refusal, about, rootRuns);
        }

        boolean failed() {
            return plan == null;
        }
    }

    /** A node while it is being built: the links are references, because its index is only known once it is flattened. */
    private static final class Draft<K, L> {
        private final StationPattern<K, L> station;
        private final int runs;
        private final long needed;
        private final int depth;
        private final Draft<K, L> parent;
        private final List<Draft<K, L>> children = new ArrayList<>(2);
        /** The concrete lines of the step, set once all its ingredients are paid (ADR-082). */
        private List<NodeLine<K>> lines = List.of();
        /** The ingredient of the parent this step feeds, and the position within that ingredient's lines. */
        private int feedsIngredient;
        private int feedsPosition;
        /**
         * The fluid cell of the parent this step makes the fluid for (issue #82), or -1 for a step that feeds an item
         * line. The parent's fluid lines follow its item lines, so it is resolved against their count.
         */
        private int feedsFluidLine = -1;
        /** The index of the parent's line this step feeds, resolved when the parent's lines are known. */
        private int parentLine = PlanNode.NO_PARENT;

        private Draft(StationPattern<K, L> station, int runs, long needed, int depth, Draft<K, L> parent) {
            this.station = station;
            this.runs = runs;
            this.needed = needed;
            this.depth = depth;
            this.parent = parent;
        }
    }

    /**
     * What one pattern attempt of a {@link Walk} may change, so that giving up on that pattern and trying the next one
     * leaves no trace of it: the steps created so far, the ingredient items committed, what the plan means to make of
     * every item, and the budget's ledger.
     */
    private record Mark<K, L>(int created, long ingredientItems, Map<Made<K>, Long> plannedOutput, Map<K, Long> spent,
                              Map<String, Long> fluidSpent, Map<Residue<L>, Long> residueSpent) {
    }

    /** One fluid at one station: the key of the residue a walk has already spent (issue #70). */
    private record Residue<L>(String fluid, L station) {
    }

    /**
     * Millibuckets of {@code fluid} the bays cannot pay for fluid line {@code line} (the cell's index) of a step, which a
     * pattern of this aisle makes first (issue #82, ADR-096).
     */
    private record FluidShortfall(int line, String fluid, long millibuckets) {
    }

    /** The fluid lines of one step and what of them has to be made first (issue #82). */
    private record FluidPayment<K>(List<NodeLine<K>> lines, List<FluidShortfall> shortfalls) {
        private static <K> FluidPayment<K> none() {
            return new FluidPayment<>(List.of(), List.of());
        }
    }

    /**
     * Item-equivalents a tank line counts against {@link PlanLimits#maxIngredientItems()} (issue #70): the buckets the
     * same fluid would have taken, so a click's bound does not depend on the route.
     */
    private static long tankLineCost(long millibuckets) {
        return (millibuckets + FluidCell.BUCKET_MB - 1L) / FluidCell.BUCKET_MB;
    }

    /**
     * One attempt's state: the fork of the budget it spends, the steps it has created, the result keys on the current
     * path, the room every intermediate has left, the ingredient items it has committed and what is left of its
     * fallback budget.
     */
    private static final class Walk<K, L> {
        private final ProductionPlanInput<K, L> input;
        private final PlanCache<K, L> ranked;
        private final PlanBudget<K> budget;
        private final int stepLimit;
        private final List<Draft<K, L>> created = new ArrayList<>();
        /** What the steps on the current path make: items and fluids, never mixed up (issue #82). */
        private final List<Made<K>> path = new ArrayList<>();
        /**
         * Result items (or millibuckets of a fluid) the plan already means to make of a target. A second step for the
         * same intermediate has to fit under the same maximum as the first one, because both of them are the plan asking
         * to store it.
         */
        private final Map<Made<K>, Long> plannedOutput = new LinkedHashMap<>();
        /**
         * Millibuckets of each fluid (registry id) the plan has already claimed in whole containers (issue #55): the
         * fluid's counterpart of the item budget's ledger, so two steps of one plan never promise the same water twice.
         */
        private final Map<String, Long> fluidSpent = new LinkedHashMap<>();
        /**
         * Millibuckets of each station's residue (issue #70, {@link ProductionPlanInput.StationResidue}) the plan has
         * already counted on, so two tank lines of one fluid at one station never use the same residue twice.
         */
        private final Map<Residue<L>, Long> residueSpent = new LinkedHashMap<>();
        private long ingredientItems;
        /**
         * Attempts at an alternative pattern this walk may still spend
         * ({@link ProductionPlanner#MAX_EXTRA_PATTERN_ATTEMPTS}).
         */
        private int extraAttempts;
        private PlanRefusal refusal;
        private K about;

        private Walk(ProductionPlanInput<K, L> input, PlanCache<K, L> ranked) {
            this.input = input;
            this.ranked = ranked;
            this.budget = input.budget().fresh();
            this.stepLimit = input.stepLimit();
            this.extraAttempts = Math.min(MAX_EXTRA_PATTERN_ATTEMPTS,
                    Math.max(MIN_EXTRA_PATTERN_ATTEMPTS, this.stepLimit));
        }

        private Attempt<K, L> run(StationPattern<K, L> root, Made<K> target, long requested, int rootRuns) {
            // A pattern makes whole runs, so the root regularly yields more than was asked for; what it is created for
            // — and what it promises the request — is never more than the request wanted, and the surplus was asked for
            // by nobody. Asking for that number rather than for the whole run still needs the same runs, because the
            // runs are what it was computed from.
            long promise = Math.min(requested, root.pattern().resultFor(rootRuns));
            Draft<K, L> top = expand(target, promise, null, 0, root);
            if (top == null)
                return Attempt.refused(refusal, about, rootRuns);
            List<PlanNode<K, L>> nodes = flatten(top);
            int depth = 0;
            for (PlanNode<K, L> node : nodes)
                depth = Math.max(depth, node.depth());
            return Attempt.of(new ProductionPlan<>(nodes, depth, ingredientItems, budget.spentByKey(), requested,
                    promise), rootRuns);
        }

        /**
         * The step that makes {@code needed} items (or millibuckets) of {@code target} for {@code parent}, with the
         * steps it needs itself, or {@code null} with {@link #refusal} set.
         * <p>
         * Every pattern for {@code target} is tried in ranking order until one of them yields a subtree, and everything a
         * failed attempt did is undone before the next one starts ({@link #tryPattern}).
         *
         * @param preset the pattern to use, for the ordered item, whose pattern is chosen before the walk so that the
         *               attempt can be parameterised by its runs; {@code null} everywhere else
         */
        private Draft<K, L> expand(Made<K> target, long needed, Draft<K, L> parent, int depth,
                StationPattern<K, L> preset) {
            // A stopped item is not planned at all (ADR-027, extended by ADR-032): otherwise this very click would
            // rebuild the same chain into the same machine that swallowed the last batch.
            if (isPaused(input, target))
                return refuse(PlanRefusal.PAUSED, aboutOf(target));
            // The chain has already promised to make this item further up, so making it out of itself is nonsense
            // whatever the racks hold. In practice the scan over the pattern's own ingredients below refuses such a
            // pattern one level earlier, and a pattern may not produce one of its own ingredients (ProductionPattern),
            // so this is the guard that keeps the walk finite if either of those two rules ever moves.
            if (path.contains(target))
                return refuse(PlanRefusal.LOOP, aboutOf(target));
            List<StationPattern<K, L>> candidates = preset != null ? List.of(preset)
                    : candidatesFor(input, ranked, target);
            if (candidates.isEmpty())
                // Nothing makes the ordered item at all, or the chain has reached an item the player has to supply.
                // The difference is the whole point of naming the item.
                return refuse(depth == 0 ? PlanRefusal.NO_PATTERN : PlanRefusal.MISSING_INGREDIENT, aboutOf(target));
            Reported<K> reported = new Reported<>();
            for (int candidate = 0; candidate < candidates.size(); candidate++) {
                // The preferred pattern is always tried; a fallback costs one of the walk's bounded extra attempts.
                if (candidate > 0 && extraAttempts-- <= 0)
                    break;
                Mark<K, L> mark = candidates.size() > 1 ? mark() : null;
                Draft<K, L> node = tryPattern(target, needed, parent, depth, candidates.get(candidate));
                if (node != null)
                    return node;
                reported.record(refusal, about);
                if (mark != null)
                    restore(mark);
            }
            return refuse(reported.reason(), reported.about());
        }

        /**
         * One attempt at making {@code needed} of {@code target} with one given pattern: the node and its whole
         * subtree, or {@code null} with {@link #refusal} set. The caller undoes what a failed attempt spent.
         */
        private Draft<K, L> tryPattern(Made<K> target, long needed, Draft<K, L> parent, int depth,
                StationPattern<K, L> station) {
            ProductionPattern<K> pattern = station.pattern();
            // A pattern that would consume what a step further up makes closes the loop the other way round — two
            // patterns that are inverses of each other. Refused even when that item is in the racks: converting it
            // into itself is never what the click meant. It rules out this pattern, not the item. A choice is never a
            // loop by itself: the items on the path are left out of what may pay it (ADR-082, D9).
            for (ProductionEntry<K> ingredient : pattern.exactIngredients()) {
                if (path.contains(Made.item(ingredient.key())))
                    return refuse(PlanRefusal.LOOP, ingredient.key());
            }
            // The same the other way round for a fluid a step further up makes (issue #82).
            for (FluidCell cell : pattern.fluids()) {
                Made<K> fluid = Made.fluid(cell.fluid());
                if (path.contains(fluid))
                    return refuse(PlanRefusal.LOOP, aboutOf(fluid));
            }
            int runs = pattern.runsFor(needed);
            // An intermediate that does not fit under its own maximum never comes back: the input would back up, the
            // step above it would starve and the chain would time out with the batch gone. The ordered item itself is
            // not checked here — a player may order past their own maximum, and the request panel says so. A fluid is
            // checked at every depth, the ordered one too (issue #82): made fluid no bay can take waits at a Fluid
            // Intake for ever instead of landing somewhere a player could still see it.
            if ((depth > 0 || target.isFluid()) && pattern.runsWithin(roomLeftFor(target)) < runs)
                return refuse(PlanRefusal.NO_ROOM, aboutOf(target));
            // The fluid lines are decided before any item line (issue #55, ADR-089): the crane must never carry iron to
            // a station that cannot get its water. They are filled containers, so the whole of them is known here.
            FluidPayment<K> fluidPayment = payFluids(pattern, target, runs, station.station());
            if (fluidPayment == null)
                return null;
            List<NodeLine<K>> fluidLines = fluidPayment.lines();
            if (created.size() >= stepLimit)
                return refuse(input.slotsBind() ? PlanRefusal.ORDERS_BUSY : PlanRefusal.TOO_MANY_STEPS,
                        aboutOf(target));
            long cost = (long) pattern.ingredientItems() * runs;
            for (NodeLine<K> line : fluidLines)
                cost += line.isTank() ? tankLineCost(line.amount()) : line.amount();
            if (ingredientItems + cost > input.limits().maxIngredientItems())
                return refuse(PlanRefusal.TOO_MANY_INGREDIENT_ITEMS, aboutOf(target));
            Draft<K, L> node = new Draft<>(station, runs, needed, depth, parent);
            created.add(node);
            ingredientItems += cost;
            plannedOutput.merge(target, (long) pattern.resultFor(runs), Long::sum);
            path.add(target);
            try {
                List<ProductionEntry<K>> ingredients = pattern.ingredients();
                List<List<NodeLine<K>>> segments = new ArrayList<>(Collections.nCopies(ingredients.size(), null));
                for (int index : payOrder(station)) {
                    ProductionEntry<K> ingredient = ingredients.get(index);
                    if (pattern.isChoice(ingredient.key())) {
                        if (!payChoice(node, station, ingredient, index, runs, depth, segments))
                            return null;
                        continue;
                    }
                    long need = (long) ingredient.count() * runs;
                    segments.set(index, List.of(NodeLine.exact(ingredient.key(), need)));
                    // What the racks can pay for is paid for and is a leaf; only what is left over becomes a step, so
                    // three planks in stock of the eight a chest needs are used rather than made a second time.
                    long remainder = need - budget.take(ingredient.key(), need);
                    if (remainder <= 0L)
                        continue;
                    Draft<K, L> child = expand(Made.item(ingredient.key()), remainder, node, depth + 1, null);
                    if (child == null)
                        return null; // the refusal of the deepest question is the one that is reported
                    child.feedsIngredient = index;
                    child.feedsPosition = 0;
                    node.children.add(child);
                }
                // A fluid cell the bays cannot pay is made first by a pattern that makes the fluid (issue #82): its
                // step feeds the cell's line, which already owes the whole fluid, so what lands is held for it.
                for (FluidShortfall shortfall : fluidPayment.shortfalls()) {
                    Draft<K, L> child = expand(Made.fluid(shortfall.fluid()), shortfall.millibuckets(), node,
                            depth + 1, null);
                    if (child == null)
                        return null;
                    child.feedsFluidLine = shortfall.line();
                    node.children.add(child);
                }
                // The lines in pattern ingredient order, and every child pointed at the line it feeds.
                int[] offsets = new int[segments.size()];
                List<NodeLine<K>> lines = new ArrayList<>(segments.size());
                for (int index = 0; index < segments.size(); index++) {
                    offsets[index] = lines.size();
                    lines.addAll(segments.get(index));
                }
                // The fluid lines come after the item lines, so every offset above is still the line's index.
                int itemLines = lines.size();
                lines.addAll(fluidLines);
                node.lines = List.copyOf(lines);
                for (Draft<K, L> child : node.children)
                    child.parentLine = child.feedsFluidLine >= 0 ? itemLines + child.feedsFluidLine
                            : offsets[child.feedsIngredient] + child.feedsPosition;
            } finally {
                path.remove(path.size() - 1);
            }
            return node;
        }

        /**
         * Pays the fluid cells of {@code pattern} for {@code runs} runs (issue #55, ADR-089): one {@link NodeLine#fluid}
         * per cell, counted in whole filled containers ({@link FluidCell#containersFor}) of the real size the supply
         * picked. Empty for a pattern without fluid cells, which costs nothing.
         * <ol>
         * <li>no delivery for a fluid (unknown, or no container): {@link PlanRefusal#FLUID_MISSING};</li>
         * <li>the item stacks of the runs plus the containers that may stand in the buffer at once
         * ({@link FluidSupply#MAX_IN_FLIGHT}) must fit the buffer's slots: {@link PlanRefusal#BUFFER_TOO_SMALL}. More
         * runs need more stacks, so the clamp of the ordered item's runs finds the largest order that fits;</li>
         * <li>the bays hold the containers' millibuckets, less what this plan already claimed:
         * {@link PlanRefusal#FLUID_MISSING} — unless a pattern of this aisle makes the fluid (issue #82, ADR-096): then
         * the bays' rest is claimed and what they lack is a {@link FluidShortfall}, which the caller expands into a step
         * that makes it first. The line is the same either way;</li>
         * <li>the empty containers, paid from the item budget like any item: {@link PlanRefusal#NO_EMPTY_CONTAINER}. Made
         * fluid needs them as much as stock fluid does.</li>
         * </ol>
         * A cell the input routes to {@code station} by <b>tank</b> ({@link ProductionPlanInput#fluidRouting()}, issue
         * #70, ADR-093) is a line of exactly {@link FluidCell#totalFor} millibuckets instead: it takes no empty container
         * and no buffer slot, and the station's still unspent residue ({@link ProductionPlanInput#stationResidue()}) is
         * counted before the bays are, so only the rest is claimed from them. The line's amount stays the whole need;
         * the residue is credited as delivered when the order starts. What neither the residue nor the bays pay is made
         * first, as above.
         *
         * @return the fluid lines and their shortfalls, or {@code null} with {@link #refusal} set
         */
        private FluidPayment<K> payFluids(ProductionPattern<K> pattern, Made<K> target, int runs, L station) {
            if (!pattern.hasFluids())
                return FluidPayment.none();
            FluidSupply<K> supply = input.fluids();
            List<FluidSupply.Delivery<K>> deliveries = new ArrayList<>(pattern.fluids().size());
            List<FluidRoute> routes = new ArrayList<>(pattern.fluids().size());
            long containersAtOnce = 0L;
            for (FluidCell cell : pattern.fluids()) {
                FluidSupply.Delivery<K> delivery = supply.delivery(cell.fluid()).orElse(null);
                if (delivery == null) {
                    refuse(PlanRefusal.FLUID_MISSING, aboutOf(target));
                    return null;
                }
                FluidRoute route = Objects.requireNonNull(input.fluidRouting().route(cell.fluid(), station), "route");
                deliveries.add(delivery);
                routes.add(route);
                if (route == FluidRoute.BUCKET)
                    containersAtOnce += cell.containersFor(runs, delivery.containerMb());
            }
            if (!fitsBuffer(pattern, supply, runs, containersAtOnce)) {
                refuse(PlanRefusal.BUFFER_TOO_SMALL, aboutOf(target));
                return null;
            }
            List<NodeLine<K>> lines = new ArrayList<>(deliveries.size());
            List<FluidShortfall> shortfalls = new ArrayList<>(0);
            for (int index = 0; index < deliveries.size(); index++) {
                FluidCell cell = pattern.fluids().get(index);
                FluidSupply.Delivery<K> delivery = deliveries.get(index);
                if (routes.get(index) == FluidRoute.TANK) {
                    if (!payTank(cell, delivery, runs, station, index, lines, shortfalls))
                        return null;
                    continue;
                }
                long containers = cell.containersFor(runs, delivery.containerMb());
                long claimed = fluidSpent.getOrDefault(cell.fluid(), 0L) + containers * delivery.containerMb();
                if (claimed > delivery.fluidMb() && !makeable(cell.fluid())) {
                    refuse(PlanRefusal.FLUID_MISSING, delivery.container());
                    return null;
                }
                if (budget.take(delivery.empty(), containers) < containers) {
                    refuse(PlanRefusal.NO_EMPTY_CONTAINER, delivery.container());
                    return null;
                }
                fluidSpent.put(cell.fluid(), claimed(cell.fluid(), claimed, delivery, index, shortfalls));
                lines.add(NodeLine.fluid(delivery.container(), containers, cell.fluid()));
            }
            return new FluidPayment<>(lines, List.copyOf(shortfalls));
        }

        /**
         * Whether a pattern of this aisle makes {@code fluid} and no step further up makes it already (issue #82): only
         * then may a fluid cell the bays cannot pay be made first. A paused pattern still counts here: the step's
         * {@link #expand} then refuses with {@link PlanRefusal#PAUSED} about the fluid's bucket, as for an item
         * ingredient whose pattern is stopped, rather than {@link PlanRefusal#FLUID_MISSING}.
         */
        private boolean makeable(String fluid) {
            Made<K> made = Made.fluid(fluid);
            return !path.contains(made) && !candidatesFor(input, ranked, made).isEmpty();
        }

        /**
         * What {@code fluidSpent} holds of {@code fluid} once a line has claimed up to {@code claimed}: all of it when the
         * bays hold that much; otherwise everything the bays hold, with the rest recorded as a shortfall of line
         * {@code line} (issue #82). The bays' fluid is spent before any is made, so a later step of the same plan sees
         * none left and makes its own.
         */
        private long claimed(String fluid, long claimed, FluidSupply.Delivery<K> delivery, int line,
                List<FluidShortfall> shortfalls) {
            if (claimed <= delivery.fluidMb())
                return claimed;
            shortfalls.add(new FluidShortfall(line, fluid, claimed - delivery.fluidMb()));
            return delivery.fluidMb();
        }

        /**
         * Pays one fluid cell by tank (issue #70): the station's unspent residue first, the bays for the rest, and what
         * they lack is made first when a pattern makes it (issue #82, a shortfall). Adds the line and returns
         * {@code true}, or refuses with {@link PlanRefusal#FLUID_MISSING}.
         */
        private boolean payTank(FluidCell cell, FluidSupply.Delivery<K> delivery, int runs, L station, int index,
                List<NodeLine<K>> lines, List<FluidShortfall> shortfalls) {
            long need = cell.totalFor(runs);
            Residue<L> at = new Residue<>(cell.fluid(), station);
            long spentHere = residueSpent.getOrDefault(at, 0L);
            long usable = Math.max(0L, input.stationResidue().usableMb(cell.fluid(), station) - spentHere);
            long fromResidue = Math.min(usable, need);
            long claimed = fluidSpent.getOrDefault(cell.fluid(), 0L) + (need - fromResidue);
            if (claimed > delivery.fluidMb() && !makeable(cell.fluid())) {
                refuse(PlanRefusal.FLUID_MISSING, delivery.container());
                return false;
            }
            fluidSpent.put(cell.fluid(), claimed(cell.fluid(), claimed, delivery, index, shortfalls));
            if (fromResidue > 0L)
                residueSpent.put(at, spentHere + fromResidue);
            lines.add(NodeLine.fluid(delivery.container(), need, cell.fluid(), FluidRoute.TANK));
            return true;
        }

        /**
         * Whether the item stacks of {@code runs} runs and the containers of the fluid cells that may be in the buffer at
         * once fit into its slots; tank lines take no slot and are not in {@code containersAtOnce}. A choice ingredient counts 64 to a stack, which is an estimate: the keys that pay it
         * are only chosen after this.
         */
        private boolean fitsBuffer(ProductionPattern<K> pattern, FluidSupply<K> supply, int runs,
                long containersAtOnce) {
            int slots = supply.bufferSlots();
            if (slots == Integer.MAX_VALUE)
                return true;
            long stacks = Math.min(containersAtOnce, FluidSupply.MAX_IN_FLIGHT);
            for (ProductionEntry<K> ingredient : pattern.ingredients()) {
                int stack = pattern.isChoice(ingredient.key()) ? 64 : Math.max(1, supply.stackSize(ingredient.key()));
                stacks += ((long) ingredient.count() * runs + stack - 1) / stack;
            }
            return stacks <= slots;
        }

        /** The order the ingredients of {@code station}'s pattern are paid in ({@link ChoiceAllocator#payOrder}). */
        private int[] payOrder(StationPattern<K, L> station) {
            ProductionPattern<K> pattern = station.pattern();
            if (!pattern.hasChoices()) {
                int[] order = new int[pattern.ingredients().size()];
                for (int i = 0; i < order.length; i++)
                    order[i] = i;
                return order;
            }
            return ChoiceAllocator.payOrder(pattern, choice -> choiceCandidates(input, ranked, pattern, choice),
                    budget);
        }

        /**
         * Pays one choice ingredient (ADR-082): out of stock in whole runs, the largest first, and what stock cannot pay
         * from one producible candidate. Sets {@code segments[index]} and adds the child, or answers {@code false} with
         * {@link #refusal} set.
         */
        private boolean payChoice(Draft<K, L> node, StationPattern<K, L> station, ProductionEntry<K> ingredient,
                int index, int runs, int depth, List<List<NodeLine<K>>> segments) {
            ProductionPattern<K> pattern = station.pattern();
            K choice = ingredient.key();
            int count = ingredient.count();
            // Never the step's own result, and never an item the chain is making further up: a filter that allows them
            // is not a loop, it simply cannot use them here (D9).
            Predicate<K> excluded = candidate -> path.contains(Made.item(candidate));
            ChoiceAllocator.Payment<K> payment = ChoiceAllocator.pay(count, runs,
                    choiceCandidates(input, ranked, pattern, choice), budget, input.choices(), excluded, ranked.free);
            List<NodeLine<K>> lines = new ArrayList<>(payment.parts().size() + 1);
            for (ChoiceAllocator.Part<K> part : payment.parts())
                lines.add(NodeLine.chosen(part.key(), (long) part.runs() * count, choice));
            if (payment.remainderRuns() > 0) {
                long rest = (long) payment.remainderRuns() * count;
                Reported<K> reported = new Reported<>();
                boolean tried = false;
                Draft<K, L> child = null;
                K made = null;
                for (K candidate : makeCandidates(input, ranked, pattern, choice)) {
                    if (excluded.test(candidate))
                        continue;
                    if (lines.size() >= ChoiceAllocator.MAX_KEYS_PER_CHOICE && positionOf(lines, candidate) < 0)
                        continue;
                    // The best candidate is always tried; a further one costs one of the walk's extra attempts (D8).
                    if (tried && extraAttempts-- <= 0)
                        break;
                    tried = true;
                    Mark<K, L> mark = mark();
                    child = expand(Made.item(candidate), rest, node, depth + 1, null);
                    if (child != null) {
                        made = candidate;
                        break;
                    }
                    reported.record(refusal, about);
                    restore(mark);
                }
                if (child == null) {
                    if (tried)
                        refuse(reported.reason(), reported.about());
                    else
                        refuse(PlanRefusal.NO_MATCHING_ITEM, choice);
                    return false;
                }
                int position = positionOf(lines, made);
                if (position < 0) {
                    lines.add(NodeLine.chosen(made, rest, choice));
                    position = lines.size() - 1;
                } else {
                    NodeLine<K> merged = lines.get(position);
                    lines.set(position, NodeLine.chosen(made, merged.amount() + rest, choice));
                }
                child.feedsIngredient = index;
                child.feedsPosition = position;
                node.children.add(child);
            }
            segments.set(index, List.copyOf(lines));
            return true;
        }

        private static <K> int positionOf(List<NodeLine<K>> lines, K key) {
            for (int i = 0; i < lines.size(); i++) {
                if (lines.get(i).key().equals(key))
                    return i;
            }
            return -1;
        }

        /**
         * Room left under {@code target}'s own maximum, minus what this plan already means to make of it: an item's
         * headroom, or the millibuckets the bays can still take of a fluid ({@link FluidSupply#roomMb}, issue #82).
         */
        private long roomLeftFor(Made<K> target) {
            long room = target instanceof Made.Fluid<K> fluid ? Math.max(0L, input.fluids().roomMb(fluid.fluid()))
                    : input.roomFor(((Made.Item<K>) target).key());
            return Math.max(0L, room - plannedOutput.getOrDefault(target, 0L));
        }

        /** The item a refusal about {@code target} names ({@link ProductionPlanner#aboutOf}). */
        private K aboutOf(Made<K> target) {
            return ProductionPlanner.aboutOf(input, target);
        }

        private Draft<K, L> refuse(PlanRefusal reason, K item) {
            refusal = reason;
            about = item;
            return null;
        }

        /** Everything a pattern attempt may change, so that giving up on it leaves no trace. */
        private Mark<K, L> mark() {
            return new Mark<>(created.size(), ingredientItems, new LinkedHashMap<>(plannedOutput),
                    budget.spentByKey(), new LinkedHashMap<>(fluidSpent), new LinkedHashMap<>(residueSpent));
        }

        /** Puts this walk back to what {@link #mark()} recorded, after a pattern attempt led nowhere. */
        private void restore(Mark<K, L> mark) {
            while (created.size() > mark.created())
                created.remove(created.size() - 1);
            ingredientItems = mark.ingredientItems();
            plannedOutput.clear();
            plannedOutput.putAll(mark.plannedOutput());
            budget.resetTo(mark.spent());
            fluidSpent.clear();
            fluidSpent.putAll(mark.fluidSpent());
            residueSpent.clear();
            residueSpent.putAll(mark.residueSpent());
        }

        /** The drafts as nodes in dependency order: children before parents, the root last. */
        private List<PlanNode<K, L>> flatten(Draft<K, L> root) {
            List<Draft<K, L>> ordered = new ArrayList<>(created.size());
            postOrder(root, ordered);
            Map<Draft<K, L>, Integer> indices = new IdentityHashMap<>();
            for (int i = 0; i < ordered.size(); i++)
                indices.put(ordered.get(i), i);
            List<PlanNode<K, L>> nodes = new ArrayList<>(ordered.size());
            for (int i = 0; i < ordered.size(); i++) {
                Draft<K, L> draft = ordered.get(i);
                int parent = draft.parent == null ? PlanNode.NO_PARENT : indices.get(draft.parent);
                nodes.add(new PlanNode<>(i, parent, draft.depth, draft.station.station(), draft.station.pattern(),
                        draft.runs, draft.needed, draft.lines,
                        draft.parent == null ? PlanNode.NO_PARENT : draft.parentLine));
            }
            return nodes;
        }

        private void postOrder(Draft<K, L> draft, List<Draft<K, L>> out) {
            for (Draft<K, L> child : draft.children)
                postOrder(child, out);
            out.add(draft);
        }
    }
}
