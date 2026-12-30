package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;
import dev.wareworks.content.controller.WarehouseControllerBlockEntity.AislePattern;
import dev.wareworks.content.fluid.FluidKey;
import dev.wareworks.content.item.ItemKey;
import dev.wareworks.content.station.KeeperRule;
import dev.wareworks.content.station.PatternFluids;
import dev.wareworks.core.address.RackPosition;
import dev.wareworks.core.production.CalledForFluidSupply;
import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.IngredientChoices;
import dev.wareworks.core.production.PlanLimits;
import dev.wareworks.core.production.PlanRefusal;
import dev.wareworks.core.production.ProduciblePlanner;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.production.ProductionPlanInput;
import dev.wareworks.core.production.ProductionPlanResult;
import dev.wareworks.core.production.ProductionPlanner;
import dev.wareworks.core.stock.RestockDecision;
import dev.wareworks.core.stock.RestockFluids;
import dev.wareworks.core.stock.RestockInput;
import dev.wareworks.core.stock.RestockLimits;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.RestockPass;
import dev.wareworks.core.stock.RestockPlanner;
import dev.wareworks.core.stock.RestockRefusals;
import dev.wareworks.core.stock.RuleUnit;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRuleStatus;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The rows of one restock pass (issue #83, ADR-097): the aisle's ITEMS rows and FLUID rows, merged in the aisle's rule
 * order, each a {@link RestockPass.Row} the pure {@link RestockPass#run} walks. An item row is a rule on an
 * {@link ItemKey}; a fluid row is a rule on a {@link FluidKey} counted in millibuckets, and never reaches the item
 * planner (B1: before, a FLUID row went through it keyed by its filled bucket, with its mB numbers read as items).
 * Package rows are not rows of the pass at all.
 * <p>
 * Server only, built afresh by every pass; a row keeps its decision between {@link RestockPass.Row#decide} and
 * {@link RestockPass.Row#tryStart} of the same pass and nothing longer.
 */
final class RestockRows {
    private RestockRows() {
    }

    /**
     * What every row of one pass shares, fixed before the first row decides.
     *
     * @param available       what the aisle's own automation may still be promised, per item
     *                        ({@code StockAvailability} for {@code AUTOMATION})
     * @param choices         the filter-cell candidates of the pass's plain patterns
     * @param calledForItems  items an ITEMS row of the aisle is itself below its minimum on (ADR-027)
     * @param calledForFluids fluid ids a FLUID row of the aisle is below its minimum on, paused rows included
     * @param patterns        every pattern the aisle offers this pass (empty when nothing could order)
     * @param fluidBase       the aisle's fluid as automation sees it ({@code ControllerFluidSupply} for
     *                        {@code AUTOMATION}), or {@link FluidSupply#none()} when no offered item pattern has a fluid
     *                        cell
     */
    record Pass(RestockLimits limits, int openRestockOrders, boolean queueFull, ToLongFunction<ItemKey> available,
            IngredientChoices<ItemKey> choices, Set<ItemKey> calledForItems, Set<String> calledForFluids,
            List<AislePattern> patterns, FluidSupply<ItemKey> fluidBase) {
        Pass {
            Objects.requireNonNull(limits, "limits");
            Objects.requireNonNull(available, "available");
            Objects.requireNonNull(choices, "choices");
            Objects.requireNonNull(fluidBase, "fluidBase");
            calledForItems = Set.copyOf(calledForItems);
            calledForFluids = Set.copyOf(calledForFluids);
            patterns = List.copyOf(patterns);
        }

        /** The items another row calls for, without {@code own}: a row's own key is never held back from itself (D9). */
        Set<ItemKey> calledForItemsBesides(ItemKey own) {
            if (!calledForItems.contains(own))
                return calledForItems;
            Set<ItemKey> others = new LinkedHashSet<>(calledForItems);
            others.remove(own);
            return Set.copyOf(others);
        }

        /**
         * The budget of a row on {@code own} (issue #83, D9): {@link #available} with every item another row calls for
         * at 0, so neither the decision nor the plan spends it, the empty containers of a bucket route included.
         */
        ToLongFunction<ItemKey> budgetFor(ItemKey own) {
            Set<ItemKey> others = calledForItemsBesides(own);
            if (others.isEmpty())
                return available;
            return key -> others.contains(key) ? 0L : available.applyAsLong(key);
        }

        /** {@link #fluidBase} holding back every fluid a FLUID row calls for (D9). */
        FluidSupply<ItemKey> fluids() {
            return CalledForFluidSupply.of(fluidBase, calledForFluids);
        }

        /** {@link #fluids()} for the FLUID row of {@code own}: its own fluid is never held back from itself (D9). */
        FluidSupply<ItemKey> fluidsBesides(String own) {
            if (!calledForFluids.contains(own))
                return fluids();
            Set<String> others = new LinkedHashSet<>(calledForFluids);
            others.remove(own);
            return CalledForFluidSupply.of(fluidBase, others);
        }

        /** {@link #available} with every called-for item at 0: what no other rule's order may spend. */
        ToLongFunction<ItemKey> availableWithoutCalledFor() {
            if (calledForItems.isEmpty())
                return available;
            return key -> calledForItems.contains(key) ? 0L : available.applyAsLong(key);
        }
    }

    /** One row of the pass: an ITEMS row or a FLUID row of a keeper. */
    sealed interface KeeperRow extends RestockPass.Row<ItemKey> permits ItemRow, FluidRow {
    }

    /**
     * An ITEMS row. It decides through {@link RestockPlanner#decide} over every item pattern that makes its item, those
     * with a fluid cell included (issue #83, D2): their fluid is weighed through the pass's called-for supply and the
     * route each station takes, as a terminal's makeable count weighs it. A plain chosen pattern starts through the
     * controller's {@code startRestockOrder}; one with a fluid cell through a one-pattern production plan started as a
     * restock root, whose refusal is read by {@link RestockRefusals#map}. A refused start hands the turn to the next row
     * with the reason it was refused.
     */
    static final class ItemRow implements KeeperRow {
        private final WarehouseControllerBlockEntity controller;
        private final Pass pass;
        private final RestockInput<ItemKey> input;
        private RestockDecision<ItemKey> decision;

        ItemRow(WarehouseControllerBlockEntity controller, Pass pass, RestockInput<ItemKey> input) {
            this.controller = controller;
            this.pass = pass;
            this.input = input;
        }

        ItemKey key() {
            return input.key();
        }

        @Override
        public RestockPass.Verdict<ItemKey> decide() {
            decision = RestockPlanner.decide(input, pass.limits(), pass.openRestockOrders(), pass.queueFull(),
                    pass.budgetFor(key()), pass.calledForItemsBesides(key()));
            if (decision.ordered())
                return RestockPass.Verdict.ordering();
            return RestockPass.Verdict.finalOutcome(new RestockPass.Result<>(decision.outcome(),
                    decision.missingIngredient()));
        }

        @Override
        public RestockPass.Attempt<ItemKey> tryStart() {
            Optional<ProductionPattern<ItemKey>> chosen = decision.pattern();
            if (chosen.isPresent() && chosen.get().hasFluids())
                return startThroughPlan(chosen.get());
            IngredientChoices<ItemKey> payWith = pass.choices().excluding(pass.calledForItems());
            if (controller.startRestockOrder(decision, pass.patterns(), pass.available(), payWith))
                return RestockPass.Attempt.startedOrder();
            return RestockPass.Attempt.refused(refusal(payWith));
        }

        /**
         * Starts a pattern with a fluid cell (D2): planned alone for the decided amount, under the restock bounds; a plan
         * whose first run is above the ingredient bound is planned once more for one run without it (D4, "one run is
         * always allowed"). The plan's word wins over the decision's: the decision bounds runs by item cells only, the
         * plan also counts every fluid line against the bound, and a decided amount above it comes back shortened to
         * the most runs that fit ({@link ProductionPlanResult#limit()}, issue #42), so
         * {@link PlanRefusal#TOO_MANY_INGREDIENT_ITEMS} means that not even one run fits.
         */
        private RestockPass.Attempt<ItemKey> startThroughPlan(ProductionPattern<ItemKey> chosen) {
            Optional<AislePattern> station = pass.patterns().stream().filter(candidate -> candidate.pattern() == chosen)
                    .findFirst();
            if (station.isEmpty())
                return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.NO_PATTERN));
            FluidSupply<ItemKey> fluids = pass.fluids();
            ProductionPlanResult<ItemKey, RackPosition> result = plan(station.get(), fluids, decision.amount(),
                    pass.limits().ingredientItemsPerOrder());
            if (result.refusedWith(PlanRefusal.TOO_MANY_INGREDIENT_ITEMS))
                result = plan(station.get(), fluids, chosen.resultFor(1), PlanLimits.MAX_INGREDIENT_ITEMS);
            if (!result.accepted())
                return RestockPass.Attempt.refused(RestockRefusals.map(result.refusal().orElseThrow(), result.about(),
                        List.of(chosen), key(), fluids, false, false));
            if (controller.startRestockPlan(result.orElseThrow()))
                return RestockPass.Attempt.startedOrder();
            return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.ORDERS_BUSY));
        }

        private ProductionPlanResult<ItemKey, RackPosition> plan(AislePattern station, FluidSupply<ItemKey> fluids,
                long amount, long ingredientItems) {
            ProductionPlanInput<ItemKey, RackPosition> planInput = controller.restockPlanInput(List.of(station),
                    pass.budgetFor(key()), new PlanLimits(1, ingredientItems), pass.fluidBase(), fluids,
                    pass.calledForItemsBesides(key()));
            return ProductionPlanner.plan(planInput, key(), Math.max(1L, amount));
        }

        /**
         * Why the controller did not start the decided order: the chosen pattern's station is gone
         * ({@link RestockOutcome#NO_PATTERN}), the production queue filled ({@link RestockOutcome#ORDERS_BUSY}), or
         * the ingredients no longer pay for it ({@link RestockOutcome#WAITING_FOR_INGREDIENTS}, naming the first one
         * that falls short of one run, measured without what another rule calls for).
         */
        private RestockPass.Result<ItemKey> refusal(IngredientChoices<ItemKey> payWith) {
            Optional<ProductionPattern<ItemKey>> chosen = decision.pattern();
            if (chosen.isEmpty() || pass.patterns().stream().noneMatch(candidate -> candidate.pattern() == chosen.get()))
                return RestockPass.Result.of(RestockOutcome.NO_PATTERN);
            if (controller.productionQueueFull())
                return RestockPass.Result.of(RestockOutcome.ORDERS_BUSY);
            Optional<ItemKey> missing = ProduciblePlanner.firstMissingIngredient(chosen.get(), 1,
                    pass.availableWithoutCalledFor(), payWith).map(ProductionEntry::key);
            return new RestockPass.Result<>(RestockOutcome.WAITING_FOR_INGREDIENTS, missing);
        }
    }

    /**
     * A FLUID row: a rule on its fluid, in millibuckets, restocked through the aisle's patterns whose result is that
     * fluid (issue #83, D3). It decides through the shared {@link RestockPlanner#gate}, then checks that the made fluid
     * has a way home before anything is ordered: a tank crane, room for one run in the keeper's own maximum over the
     * whole pipeline (ADR-097 P12), a bay that takes one run's output, and a tank crane reaching a Fluid Intake and such
     * a bay. Only then does it order: its start plans the fluid over its own patterns alone, with the pass's called-for
     * budget and supply, and a refusal is read by {@link RestockRefusals#map} with the fluid's filled bucket as the row's
     * key. A fluid with data components has no pattern and reads {@link RestockOutcome#NO_PATTERN}.
     */
    static final class FluidRow implements KeeperRow {
        private final WarehouseControllerBlockEntity controller;
        private final Pass pass;
        private final StockRuleEvaluation<FluidKey> evaluation;
        private final Optional<String> id;
        private final List<AislePattern> own;

        FluidRow(WarehouseControllerBlockEntity controller, Pass pass, StockRuleEvaluation<FluidKey> evaluation) {
            this.controller = Objects.requireNonNull(controller, "controller");
            this.pass = Objects.requireNonNull(pass, "pass");
            this.evaluation = Objects.requireNonNull(evaluation, "evaluation");
            this.id = idOf(evaluation.key());
            this.own = id.map(fluidId -> pass.patterns().stream()
                    .filter(candidate -> candidate.pattern().producesFluid(fluidId)).toList()).orElse(List.of());
        }

        FluidKey fluid() {
            return evaluation.key();
        }

        @Override
        public RestockPass.Verdict<ItemKey> decide() {
            boolean paused = id.map(controller::isFluidProductionPaused).orElse(false);
            int open = id.map(controller::openRestockOrdersForFluid).orElse(0);
            Optional<RestockOutcome> gated = RestockPlanner.gate(evaluation.rule(), evaluation.levels(),
                    evaluation.governs(), paused, open, !own.isEmpty(), pass.limits(), pass.openRestockOrders(),
                    pass.queueFull());
            if (gated.isPresent())
                return finalOutcome(gated.get());
            if (!controller.hasTankCrane())
                return finalOutcome(RestockOutcome.NO_TANK_CRANE);
            long run = minRunOutput();
            if (maximumBites(run))
                return finalOutcome(RestockOutcome.NO_ROOM);
            if (controller.madeFluidBayRoom(fluid()) < run)
                return finalOutcome(RestockOutcome.NO_FLUID_BAY);
            if (!controller.madeFluidCollectable(fluid()))
                return finalOutcome(RestockOutcome.NO_FLUID_INTAKE);
            return RestockPass.Verdict.ordering();
        }

        /**
         * Plans the shortfall, bounded by {@code amountPerOrder} buckets (D4), as one restock root over the row's own
         * patterns; a plan whose first run is above the ingredient bound is planned once more for one run without it.
         */
        @Override
        public RestockPass.Attempt<ItemKey> tryStart() {
            if (id.isEmpty() || own.isEmpty())
                return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.NO_PATTERN));
            String fluidId = id.get();
            FluidSupply<ItemKey> fluids = pass.fluidsBesides(fluidId);
            // The row is named by its fluid's filled bucket, as every refusal names a fluid; a fluid without one (no
            // vanilla or Create fluid) falls back to the plain Bucket, which no refusal of its own patterns is about.
            ItemKey rowKey = fluids.bucketOf(fluidId)
                    .or(() -> ItemKey.fromStack(new ItemStack(fluid().getFluid().getBucket())))
                    .orElseGet(() -> ItemKey.of(Items.BUCKET));
            ToLongFunction<ItemKey> budget = pass.budgetFor(rowKey);
            Set<ItemKey> calledFor = pass.calledForItemsBesides(rowKey);
            long amount = pass.limits().boundFluidMb(evaluation.rule().shortfall(evaluation.levels()));
            Optional<ProductionPlanResult<ItemKey, RackPosition>> planned = plan(fluids, budget, calledFor, amount,
                    pass.limits().ingredientItemsPerOrder());
            if (planned.isPresent() && planned.get().refusedWith(PlanRefusal.TOO_MANY_INGREDIENT_ITEMS))
                planned = plan(fluids, budget, calledFor, minRunOutput(), PlanLimits.MAX_INGREDIENT_ITEMS);
            if (planned.isEmpty())
                return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.NO_PATTERN));
            ProductionPlanResult<ItemKey, RackPosition> result = planned.get();
            if (!result.accepted()) {
                List<ProductionPattern<ItemKey>> patterns = own.stream().map(AislePattern::pattern).toList();
                return RestockPass.Attempt.refused(RestockRefusals.map(result.refusal().orElseThrow(), result.about(),
                        patterns, rowKey, fluids, true, maximumBites(minRunOutput())));
            }
            if (controller.startRestockPlan(result.orElseThrow()))
                return RestockPass.Attempt.startedOrder();
            return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.ORDERS_BUSY));
        }

        private Optional<ProductionPlanResult<ItemKey, RackPosition>> plan(FluidSupply<ItemKey> fluids,
                ToLongFunction<ItemKey> budget, Set<ItemKey> calledFor, long amount, long ingredientItems) {
            ProductionPlanInput<ItemKey, RackPosition> input = controller.restockPlanInput(own, budget,
                    new PlanLimits(1, ingredientItems), pass.fluidBase(), fluids, calledFor);
            return controller.planRestockFluid(input, fluid(), Math.max(1L, amount));
        }

        /** The smallest output one run of the row's own patterns makes, in millibuckets. */
        private long minRunOutput() {
            long smallest = Long.MAX_VALUE;
            for (AislePattern candidate : own)
                smallest = Math.min(smallest, Math.max(1, candidate.pattern().resultPerRun()));
            return smallest == Long.MAX_VALUE ? 1L : smallest;
        }

        /**
         * Whether the row's own maximum leaves less room than {@code run} millibuckets over the whole pipeline (P12):
         * {@code maximum - (stocked + inbound + expected)}, never {@link dev.wareworks.core.stock.StockRule#headroom(
         * dev.wareworks.core.stock.StockLevels)}, which counts the open orders as an allowance.
         */
        private boolean maximumBites(long run) {
            if (!evaluation.rule().hasMaximum())
                return false;
            long room = evaluation.rule().headroom(evaluation.levels().stocked(), evaluation.levels().inbound(), 0L);
            long expected = Math.max(0L, evaluation.levels().expected());
            return room - expected < run;
        }

        private static RestockPass.Verdict<ItemKey> finalOutcome(RestockOutcome outcome) {
            return RestockPass.Verdict.finalOutcome(RestockPass.Result.of(outcome));
        }
    }

    /**
     * Items a governing item rule is below its minimum on ({@link RestockPlanner#calledFor}). {@code items} is the
     * item-only evaluation, where a fluid or package row is an empty placeholder that governs nothing.
     */
    static Set<ItemKey> calledForItems(List<StockRuleEvaluation<ItemKey>> items) {
        Set<ItemKey> keys = new LinkedHashSet<>();
        for (StockRuleEvaluation<ItemKey> evaluation : items) {
            if (evaluation.governs() && evaluation.rule().isBelowMinimum(evaluation.levels()))
                keys.add(evaluation.key());
        }
        return keys;
    }

    /**
     * Fluid ids a governing FLUID row is below its minimum on, paused rows included; only fluids without data
     * components, the only ones a pattern names.
     */
    static Set<String> calledForFluids(List<StockRuleEvaluation<FluidKey>> fluids) {
        Set<String> ids = new LinkedHashSet<>();
        for (StockRuleEvaluation<FluidKey> evaluation : fluids) {
            if (evaluation.governs() && evaluation.rule().isBelowMinimum(evaluation.levels()))
                idOf(evaluation.key()).ifPresent(ids::add);
        }
        return ids;
    }

    /** Whether a governing FLUID row is short of its minimum and its fluid is not stopped, i.e. it could act. */
    static boolean anyFluidShort(List<StockRuleEvaluation<FluidKey>> fluids,
            Predicate<String> paused) {
        for (StockRuleEvaluation<FluidKey> evaluation : fluids) {
            if (evaluation.status() != StockRuleStatus.BELOW_MINIMUM)
                continue;
            Optional<String> id = idOf(evaluation.key());
            if (id.isPresent() && !paused.test(id.get()))
                return true;
        }
        return false;
    }

    /** The pattern id of a fluid without data components; empty for one with them. */
    static Optional<String> idOf(FluidKey fluid) {
        return fluid.equals(FluidKey.of(fluid.getFluid())) ? Optional.of(PatternFluids.idOf(fluid.getFluid()))
                : Optional.empty();
    }

    /**
     * The pass's rows in the aisle's rule order (spec D5): an index whose row is a fluid rule is that fluid rule's row,
     * an index configured as an ITEMS row is the item row of the evaluation with that index, and package rows (and
     * fluid rows beyond the cap, which govern nothing) are skipped.
     *
     * @param items  the item-only evaluation ({@code itemStockRuleEvaluations})
     * @param fluids the fluid rules' evaluation, in fluid-rule order
     */
    static List<KeeperRow> rows(WarehouseControllerBlockEntity controller, Pass pass,
            List<StockRuleEvaluation<ItemKey>> items, List<StockRuleEvaluation<FluidKey>> fluids,
            AisleStockRules rules) {
        Map<Integer, StockRuleEvaluation<ItemKey>> byIndex = new HashMap<>();
        for (StockRuleEvaluation<ItemKey> evaluation : items)
            byIndex.put(evaluation.index(), evaluation);
        // Every item pattern, those with a fluid cell included (D2); a pattern that makes a fluid is no item row's.
        Map<ItemKey, List<ProductionPattern<ItemKey>>> byResult = new LinkedHashMap<>();
        Map<ProductionPattern<ItemKey>, RackPosition> stations = new IdentityHashMap<>();
        for (AislePattern candidate : pass.patterns()) {
            ProductionPattern<ItemKey> pattern = candidate.pattern();
            if (pattern.makesFluid())
                continue;
            byResult.computeIfAbsent(pattern.result().key(), key -> new ArrayList<>()).add(pattern);
            stations.put(pattern, candidate.station());
        }
        FluidSupply<ItemKey> base = pass.fluidBase();
        RestockFluids<ItemKey> fluidContext = new RestockFluids<>(pass.fluids(), pattern -> {
            RackPosition station = stations.get(pattern);
            return station == null ? ProduciblePlanner.FluidRoutes.buckets()
                    : WarehouseControllerBlockEntity.fluidRoutesAt(base, station);
        });
        int count = rules.rules().size();
        List<KeeperRow> rows = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            OptionalInt fluidIndex = rules.fluidIndexAt(index);
            if (fluidIndex.isPresent()) {
                if (fluidIndex.getAsInt() < fluids.size())
                    rows.add(new FluidRow(controller, pass, fluids.get(fluidIndex.getAsInt())));
                continue;
            }
            Optional<KeeperRule> configured = rules.configuredAt(index);
            StockRuleEvaluation<ItemKey> evaluation = byIndex.get(index);
            if (configured.isEmpty() || configured.get().unit() != RuleUnit.ITEMS || evaluation == null)
                continue;
            ItemKey key = evaluation.key();
            List<ProductionPattern<ItemKey>> patterns = byResult.getOrDefault(key, List.of());
            RestockInput<ItemKey> input = new RestockInput<>(evaluation.rule(), evaluation.levels(),
                    evaluation.governs(), controller.stockRulePause(key).isPresent(),
                    controller.openRestockOrdersFor(key), patterns, pass.choices(), fluidContext);
            rows.add(new ItemRow(controller, pass, input));
        }
        return List.copyOf(rows);
    }
}
