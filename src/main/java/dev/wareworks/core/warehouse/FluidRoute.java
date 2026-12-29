package dev.wareworks.core.warehouse;

import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * How a production order's <b>fluid line</b> reaches its station (issue #70, ADR-093). {@link #name()} is the stable save
 * name.
 * <p>
 * The route is decided once, when the line is created, and saved with it: a line on the tank route never falls back to
 * buckets, so a world whose last crane tank was taken out does not mix the two ways of counting one line.
 */
public enum FluidRoute {
    /** Filled containers carried by a fill trip, counted in containers (issue #55, ADR-089). */
    BUCKET,
    /** Fluid pumped into a crane's tank at a bay and poured into the station's compartment, counted in millibuckets. */
    TANK;

    /**
     * The route rule of a new fluid line (issue #70, issue #82): by tank when a tank crane reaches the station and a bay
     * holding the fluid ({@code servesStock}). Otherwise by tank only for a fluid a pattern makes ({@code producible}) that
     * the bays do not hold at all ({@code inStock} false) and whose made fluid a tank crane could pour
     * ({@code servesMade}, asked only then). Fluid in stock that no tank crane reaches keeps the line a bucket line: the
     * planner counts that stock and makes nothing, and only a crane without a tank can fill buckets there.
     */
    public static FluidRoute forNewLine(boolean servesStock, boolean inStock, boolean producible,
            BooleanSupplier servesMade) {
        if (servesStock)
            return TANK;
        return !inStock && producible && servesMade.getAsBoolean() ? TANK : BUCKET;
    }

    /** The route with the given save name, or empty for {@code null} or unknown names. */
    public static Optional<FluidRoute> byName(String name) {
        if (name == null)
            return Optional.empty();
        for (FluidRoute route : values()) {
            if (route.name().equals(name))
                return Optional.of(route);
        }
        return Optional.empty();
    }
}
