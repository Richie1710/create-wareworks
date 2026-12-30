package dev.wareworks.content.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
import dev.wareworks.core.production.IngredientChoices;
import dev.wareworks.core.production.ProduciblePlanner;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;
import dev.wareworks.core.stock.RestockDecision;
import dev.wareworks.core.stock.RestockInput;
import dev.wareworks.core.stock.RestockLimits;
import dev.wareworks.core.stock.RestockOutcome;
import dev.wareworks.core.stock.RestockPass;
import dev.wareworks.core.stock.RestockPlanner;
import dev.wareworks.core.stock.RuleUnit;
import dev.wareworks.core.stock.StockRuleEvaluation;
import dev.wareworks.core.stock.StockRuleStatus;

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
     */
    record Pass(RestockLimits limits, int openRestockOrders, boolean queueFull, ToLongFunction<ItemKey> available,
            IngredientChoices<ItemKey> choices, Set<ItemKey> calledForItems, Set<String> calledForFluids,
            List<AislePattern> patterns) {
        Pass {
            Objects.requireNonNull(limits, "limits");
            Objects.requireNonNull(available, "available");
            Objects.requireNonNull(choices, "choices");
            calledForItems = Set.copyOf(calledForItems);
            calledForFluids = Set.copyOf(calledForFluids);
            patterns = List.copyOf(patterns);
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
     * An ITEMS row. It decides through {@link RestockPlanner#decide} over the plain patterns that make its item, and
     * starts through the controller's {@code startRestockOrder}; a start the controller refuses hands the turn to the
     * next row with the reason it was refused.
     * <p>
     * Patterns with a fluid cell are still left out of the decision (until the fluid-aware item decision lands): a row
     * whose only patterns have one reads {@link RestockOutcome#WAITING_FOR_FLUID} instead of
     * {@link RestockOutcome#NO_PATTERN}.
     */
    static final class ItemRow implements KeeperRow {
        private final WarehouseControllerBlockEntity controller;
        private final Pass pass;
        private final RestockInput<ItemKey> input;
        private final boolean onlyFluidPatterns;
        private RestockDecision<ItemKey> decision;

        ItemRow(WarehouseControllerBlockEntity controller, Pass pass, RestockInput<ItemKey> input,
                boolean onlyFluidPatterns) {
            this.controller = controller;
            this.pass = pass;
            this.input = input;
            this.onlyFluidPatterns = onlyFluidPatterns;
        }

        ItemKey key() {
            return input.key();
        }

        @Override
        public RestockPass.Verdict<ItemKey> decide() {
            decision = RestockPlanner.decide(input, pass.limits(), pass.openRestockOrders(), pass.queueFull(),
                    pass.available(), pass.calledForItems());
            if (decision.ordered())
                return RestockPass.Verdict.ordering();
            RestockOutcome outcome = decision.outcome();
            if (outcome == RestockOutcome.NO_PATTERN && onlyFluidPatterns)
                // The interim reading of a row whose patterns all use a fluid: no missing key to name yet.
                return RestockPass.Verdict.finalOutcome(RestockPass.Result.of(RestockOutcome.WAITING_FOR_FLUID));
            return RestockPass.Verdict.finalOutcome(new RestockPass.Result<>(outcome, decision.missingIngredient()));
        }

        @Override
        public RestockPass.Attempt<ItemKey> tryStart() {
            IngredientChoices<ItemKey> payWith = pass.choices().excluding(pass.calledForItems());
            if (controller.startRestockOrder(decision, pass.patterns(), pass.available(), payWith))
                return RestockPass.Attempt.startedOrder();
            return RestockPass.Attempt.refused(refusal(payWith));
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
     * A FLUID row: a rule on its fluid, in millibuckets. It reads {@link RestockOutcome#NOT_GOVERNING} until fluid
     * rows restock through fluid-result patterns, and is never started.
     */
    static final class FluidRow implements KeeperRow {
        private final FluidKey fluid;

        FluidRow(FluidKey fluid) {
            this.fluid = Objects.requireNonNull(fluid, "fluid");
        }

        FluidKey fluid() {
            return fluid;
        }

        @Override
        public RestockPass.Verdict<ItemKey> decide() {
            return RestockPass.Verdict.finalOutcome(RestockPass.Result.of(RestockOutcome.NOT_GOVERNING));
        }

        @Override
        public RestockPass.Attempt<ItemKey> tryStart() {
            return RestockPass.Attempt.refused(RestockPass.Result.of(RestockOutcome.NOT_GOVERNING));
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
        Map<ItemKey, List<ProductionPattern<ItemKey>>> plainByResult = new LinkedHashMap<>();
        Set<ItemKey> madeWithFluid = new HashSet<>();
        for (AislePattern candidate : pass.patterns()) {
            ProductionPattern<ItemKey> pattern = candidate.pattern();
            if (pattern.makesFluid())
                continue;
            if (pattern.hasFluids()) {
                pattern.itemResult().ifPresent(result -> madeWithFluid.add(result.key()));
                continue;
            }
            plainByResult.computeIfAbsent(pattern.result().key(), key -> new ArrayList<>()).add(pattern);
        }
        int count = rules.rules().size();
        List<KeeperRow> rows = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            OptionalInt fluidIndex = rules.fluidIndexAt(index);
            if (fluidIndex.isPresent()) {
                if (fluidIndex.getAsInt() < fluids.size())
                    rows.add(new FluidRow(fluids.get(fluidIndex.getAsInt()).key()));
                continue;
            }
            Optional<KeeperRule> configured = rules.configuredAt(index);
            StockRuleEvaluation<ItemKey> evaluation = byIndex.get(index);
            if (configured.isEmpty() || configured.get().unit() != RuleUnit.ITEMS || evaluation == null)
                continue;
            ItemKey key = evaluation.key();
            List<ProductionPattern<ItemKey>> patterns = plainByResult.getOrDefault(key, List.of());
            RestockInput<ItemKey> input = new RestockInput<>(evaluation.rule(), evaluation.levels(),
                    evaluation.governs(), controller.stockRulePause(key).isPresent(),
                    controller.openRestockOrdersFor(key), patterns, pass.choices());
            rows.add(new ItemRow(controller, pass, input, patterns.isEmpty() && madeWithFluid.contains(key)));
        }
        return List.copyOf(rows);
    }
}
