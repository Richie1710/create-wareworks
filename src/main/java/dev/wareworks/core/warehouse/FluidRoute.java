package dev.wareworks.core.warehouse;

import java.util.Optional;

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
