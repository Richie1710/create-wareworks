package dev.wareworks.core.stock;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import dev.wareworks.core.production.FluidCell;
import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.PlanRefusal;
import dev.wareworks.core.production.ProductionEntry;
import dev.wareworks.core.production.ProductionPattern;

/**
 * How a production plan's refusal reads on a keeper row (issue #83). A restock row whose start is refused by the full
 * production plan answers with what the player can act on: the fluid or the empty container it waits for, a station
 * too small for one run, a full Fluid Bay. One pure function, so every branch is a unit test.
 * <p>
 * The refusal's {@code about} is first classified against the plan's patterns: <b>own</b> (the row's own key: the item
 * of an item row, the filled bucket of a fluid row's fluid), <b>fluid</b> (the filled bucket of one of the patterns'
 * fluid cells), or <b>item</b> (anything else, an empty {@code about} included). A filled bucket that is both an item
 * cell and a fluid cell's container is a fluid only for {@link PlanRefusal#FLUID_MISSING} and
 * {@link PlanRefusal#NO_EMPTY_CONTAINER}, the two refusals only a fluid cell gives; for every other refusal it is the
 * item.
 */
public final class RestockRefusals {
    private RestockRefusals() {
    }

    private enum About {
        OWN,
        FLUID,
        ITEM
    }

    /**
     * The row's answer to {@code refusal}.
     *
     * @param refusal          why the plan was refused
     * @param about            what the refusal names ({@code ProductionPlanResult#about})
     * @param patterns         the patterns the plan was made from
     * @param rowKey           the item row's key, or a fluid row's fluid as its filled bucket
     * @param supply           the fluid supply the plan was made with (for the filled buckets and the empties)
     * @param fluidRow         whether the row keeps a fluid (minimum in mB)
     * @param ruleMaximumBites for a fluid row: whether the row's own maximum leaves less room than one run makes, so a
     *                         {@link PlanRefusal#NO_ROOM} is the rule's and not the bays'
     */
    public static <K> RestockPass.Result<K> map(PlanRefusal refusal, Optional<K> about,
            List<ProductionPattern<K>> patterns, K rowKey, FluidSupply<K> supply, boolean fluidRow,
            boolean ruleMaximumBites) {
        Objects.requireNonNull(refusal, "refusal");
        Objects.requireNonNull(patterns, "patterns");
        Objects.requireNonNull(rowKey, "rowKey");
        Objects.requireNonNull(supply, "supply");
        Optional<K> named = about == null ? Optional.empty() : about;
        About kind = classify(refusal, named, patterns, rowKey, supply);
        return switch (refusal) {
            case FLUID_MISSING -> kind == About.OWN || named.isEmpty()
                    ? waitingForFluid(undeliveredBucket(patterns, supply)
                            .or(() -> named.filter(key -> isFluidCellBucket(key, patterns, supply))))
                    : waitingForFluid(named);
            case NO_EMPTY_CONTAINER -> waitingFor(named.flatMap(filled -> emptyOf(filled, patterns, supply)));
            case MISSING_INGREDIENT, NO_MATCHING_ITEM -> waitingFor(named);
            case PAUSED -> switch (kind) {
                case OWN -> RestockPass.Result.of(RestockOutcome.PAUSED);
                case FLUID -> waitingForFluid(named);
                case ITEM -> waitingFor(named);
            };
            case TOO_MANY_STEPS -> {
                if (kind == About.FLUID)
                    yield waitingForFluid(named);
                if (kind == About.ITEM && named.isPresent())
                    yield waitingFor(named);
                yield RestockPass.Result.of(RestockOutcome.NO_PATTERN);
            }
            case LOOP, NO_PATTERN -> RestockPass.Result.of(RestockOutcome.NO_PATTERN);
            case TOO_MANY_INGREDIENT_ITEMS, BUFFER_TOO_SMALL -> RestockPass.Result.of(RestockOutcome.STATION_TOO_SMALL);
            case NO_ROOM -> RestockPass.Result.of(!fluidRow || ruleMaximumBites ? RestockOutcome.NO_ROOM
                    : RestockOutcome.NO_FLUID_BAY);
            case ORDERS_BUSY -> RestockPass.Result.of(RestockOutcome.ORDERS_BUSY);
        };
    }

    private static <K> About classify(PlanRefusal refusal, Optional<K> about, List<ProductionPattern<K>> patterns,
            K rowKey, FluidSupply<K> supply) {
        if (about.isEmpty())
            return About.ITEM;
        K key = about.get();
        if (key.equals(rowKey))
            return About.OWN;
        if (!isFluidCellBucket(key, patterns, supply))
            return About.ITEM;
        boolean fluidKind = refusal == PlanRefusal.FLUID_MISSING || refusal == PlanRefusal.NO_EMPTY_CONTAINER;
        return fluidKind || !isItemCell(key, patterns) ? About.FLUID : About.ITEM;
    }

    private static <K> boolean isFluidCellBucket(K key, List<ProductionPattern<K>> patterns, FluidSupply<K> supply) {
        for (ProductionPattern<K> pattern : patterns) {
            for (FluidCell cell : pattern.fluids()) {
                if (supply.bucketOf(cell.fluid()).filter(key::equals).isPresent())
                    return true;
            }
        }
        return false;
    }

    private static <K> boolean isItemCell(K key, List<ProductionPattern<K>> patterns) {
        for (ProductionPattern<K> pattern : patterns) {
            for (ProductionEntry<K> ingredient : pattern.ingredients()) {
                if (ingredient.key().equals(key))
                    return true;
            }
        }
        return false;
    }

    /**
     * The empty container of the fluid cell whose filled bucket is {@code filled}: a Glass Bottle for honey, never a
     * Bucket guessed at. Empty when no cell of the plan is delivered in {@code filled}.
     */
    private static <K> Optional<K> emptyOf(K filled, List<ProductionPattern<K>> patterns, FluidSupply<K> supply) {
        for (ProductionPattern<K> pattern : patterns) {
            for (FluidCell cell : pattern.fluids()) {
                if (supply.bucketOf(cell.fluid()).filter(filled::equals).isPresent())
                    return supply.delivery(cell.fluid()).map(FluidSupply.Delivery::empty);
            }
        }
        return Optional.empty();
    }

    /**
     * The filled bucket of the first fluid cell (pattern order, cell order) the supply has no delivery for: what a
     * {@link PlanRefusal#FLUID_MISSING} about the row itself is really about. Empty when every cell is delivered or the
     * undelivered fluid has no bucket. When every cell is delivered, the caller still names the row's own key if it is
     * a fluid cell's filled container (a Honey Bottle row filled from honey): the fluid is then only short, and the
     * plan named that cell's container.
     */
    private static <K> Optional<K> undeliveredBucket(List<ProductionPattern<K>> patterns, FluidSupply<K> supply) {
        for (ProductionPattern<K> pattern : patterns) {
            for (FluidCell cell : pattern.fluids()) {
                if (supply.delivery(cell.fluid()).isEmpty())
                    return supply.bucketOf(cell.fluid());
            }
        }
        return Optional.empty();
    }

    private static <K> RestockPass.Result<K> waitingForFluid(Optional<K> bucket) {
        return new RestockPass.Result<>(RestockOutcome.WAITING_FOR_FLUID, bucket);
    }

    private static <K> RestockPass.Result<K> waitingFor(Optional<K> item) {
        return new RestockPass.Result<>(RestockOutcome.WAITING_FOR_INGREDIENTS, item);
    }
}
