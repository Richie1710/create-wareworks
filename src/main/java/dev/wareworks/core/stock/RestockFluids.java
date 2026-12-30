package dev.wareworks.core.stock;

import java.util.Objects;
import java.util.function.Function;

import dev.wareworks.core.production.FluidSupply;
import dev.wareworks.core.production.ProduciblePlanner;
import dev.wareworks.core.production.ProductionPattern;

/**
 * The fluid a restock decision may weigh (issue #83): what the warehouse can deliver of each fluid and how a pattern's
 * fluid cells reach <b>its</b> station. It is the same answer a terminal's makeable count gets
 * ({@link ProduciblePlanner#runsPossible(ProductionPattern, java.util.function.ToLongFunction,
 * dev.wareworks.core.production.IngredientChoices, FluidSupply, ProduciblePlanner.FluidRoutes)}), so a Stock Keeper row
 * and a player ordering the same item choose the same pattern.
 * <p>
 * The supply handed in is already the one that holds back a fluid another row calls for
 * ({@link dev.wareworks.core.production.CalledForFluidSupply}), so the planner needs no fluid called-for set of its own.
 *
 * @param supply what the bays can deliver of each fluid
 * @param routes how the fluid cells of one pattern reach its station; a {@code null} answer means by bucket
 * @param <K>    item key type
 */
public record RestockFluids<K>(FluidSupply<K> supply,
                               Function<ProductionPattern<K>, ProduciblePlanner.FluidRoutes> routes) {
    public RestockFluids {
        Objects.requireNonNull(supply, "supply");
        Objects.requireNonNull(routes, "routes");
    }

    /** No fluid at all: a pattern with a fluid cell makes nothing, every other pattern is untouched. */
    public static <K> RestockFluids<K> none() {
        return new RestockFluids<>(FluidSupply.none(), pattern -> ProduciblePlanner.FluidRoutes.buckets());
    }

    /** How the fluid cells of {@code pattern} reach its station; by bucket when nobody says otherwise. */
    public ProduciblePlanner.FluidRoutes routesOf(ProductionPattern<K> pattern) {
        ProduciblePlanner.FluidRoutes answer = routes.apply(pattern);
        return answer == null ? ProduciblePlanner.FluidRoutes.buckets() : answer;
    }
}
