package dev.wareworks.core.production;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import dev.wareworks.core.warehouse.FluidRoute;

/**
 * One ingredient a {@link ProductionOrder} still owes its production station ({@code docs/warehouse-system.md} §3.5):
 * deliver {@link #required()} items of {@link #key()} there, of which {@link #delivered()} have arrived.
 * <p>
 * A line is the production side's counterpart of a {@code RetrievalRequest}, and deliberately shaped like one: it has
 * its <b>own id</b>, which the {@code SUPPLY} job carries, so the reservation ledger tracks each ingredient separately
 * ({@code ReservationView#committedToRequest}) and the planner never plans a second trip for items that are already on
 * their way. One id per order would aggregate the three ingredients into one number and make that impossible.
 * <p>
 * <b>A line is always one concrete key</b> (ADR-082): a choice ingredient of a pattern is paid by one line per key
 * that was chosen, and each such line remembers the filter that chose it ({@link #choice()}). Two lines of one order may
 * therefore name the same key; every per-key question sums over the lines.
 * <p>
 * Immutable; progress creates a copy with the same id.
 *
 * @param key       the ingredient
 * @param required  items one whole order needs (pattern count times the number of runs)
 * @param delivered items the crane already dropped into the production station, {@code 0..required}
 * @param choice    the filter key of the choice ingredient this line pays, empty for an exact ingredient and for every
 *                  line saved before ADR-082
 * @param fluid     the fluid id of a <b>fluid line</b> (issue #55, ADR-089): {@code key} is then the filled container the
 *                  crane delivers and {@code required} counts containers. Empty for every item line and every line saved
 *                  before ADR-089. It is what keeps an old "water bucket as an item cell" line from being taken for a
 *                  fluid line, and what the planner routes to a fill trip instead of a retrieval out of the racks
 * @param route     how a fluid line reaches the station (issue #70, ADR-093), decided when the line was created and kept
 *                  for good: {@link FluidRoute#BUCKET} counts {@code required}/{@code delivered} in filled containers,
 *                  {@link FluidRoute#TANK} in millibuckets poured from a crane's tank. Always BUCKET for an item line
 *                  and for every line saved before ADR-093
 * @param credited  the part of {@code delivered} no crane trip brought (issue #72): fluid that already stood in the
 *                  station's compartment when the order was created, {@code 0..delivered}. Always 0 for a line that does
 *                  not go by tank, and for a line saved before issue #72
 * @param <K>       item key type
 */
public record SupplyLine<K>(UUID id, K key, int required, int delivered, Optional<K> choice, Optional<String> fluid,
                            FluidRoute route, int credited) {
    public SupplyLine {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(choice, "choice");
        Objects.requireNonNull(fluid, "fluid");
        Objects.requireNonNull(route, "route");
        if (route == FluidRoute.TANK && fluid.isEmpty())
            throw new IllegalArgumentException("only a fluid line goes by tank");
        if (required < 1)
            throw new IllegalArgumentException("required must be at least 1: " + required);
        if (delivered < 0 || delivered > required)
            throw new IllegalArgumentException("delivered must be within 0.." + required + ": " + delivered);
        if (credited < 0 || credited > delivered)
            throw new IllegalArgumentException("credited must be within 0.." + delivered + ": " + credited);
        if (credited > 0 && route != FluidRoute.TANK)
            throw new IllegalArgumentException("only a tank line is credited with residue");
    }

    /** A line that was credited with nothing: everything delivered came by crane. */
    public SupplyLine(UUID id, K key, int required, int delivered, Optional<K> choice, Optional<String> fluid,
            FluidRoute route) {
        this(id, key, required, delivered, choice, fluid, route, 0);
    }

    /** A line that goes by bucket if it is a fluid line: what every line was before ADR-093. */
    public SupplyLine(UUID id, K key, int required, int delivered, Optional<K> choice, Optional<String> fluid) {
        this(id, key, required, delivered, choice, fluid, FluidRoute.BUCKET);
    }

    /** A line of an item ingredient: what every line was before ADR-089. */
    public SupplyLine(UUID id, K key, int required, int delivered, Optional<K> choice) {
        this(id, key, required, delivered, choice, Optional.empty());
    }

    /** A line of an exact ingredient. */
    public SupplyLine(UUID id, K key, int required, int delivered) {
        this(id, key, required, delivered, Optional.empty());
    }

    /** Whether this is a fluid line (issue #55): filled containers fetched by a fill trip. */
    public boolean isFluid() {
        return fluid.isPresent();
    }

    /** Whether this is a fluid line poured from a crane's tank, counted in millibuckets (issue #70). */
    public boolean isTank() {
        return route == FluidRoute.TANK;
    }

    /** A line that has not been served yet. */
    public static <K> SupplyLine<K> of(UUID id, K key, int required) {
        return new SupplyLine<>(id, key, required, 0);
    }

    /** What crane trips really brought to the station: {@link #delivered()} without the {@link #credited()} residue. */
    public int handedOver() {
        return delivered - credited;
    }

    /** Items still to deliver. */
    public int remaining() {
        return required - delivered;
    }

    /** Whether everything this line asks for has arrived at the production station. */
    public boolean isComplete() {
        return remaining() == 0;
    }

    /**
     * This line with {@code amount} more items delivered; more than the remaining amount counts only up to it, so a
     * crane that dropped more than planned can never push the line past its own total.
     *
     * @throws IllegalArgumentException if {@code amount < 0}
     */
    public SupplyLine<K> withDelivered(int amount) {
        if (amount < 0)
            throw new IllegalArgumentException("amount must not be negative: " + amount);
        int counted = Math.min(amount, remaining());
        return counted == 0 ? this
                : new SupplyLine<>(id, key, required, delivered + counted, choice, fluid, route, credited);
    }

    /**
     * This tank line with {@code amount} millibuckets that already stood in the station's compartment (issue #72): they
     * count as delivered, at most up to what is still needed, but not as handed over by a trip.
     *
     * @throws IllegalArgumentException if {@code amount < 0}, or if the line does not go by tank
     */
    public SupplyLine<K> withCredited(int amount) {
        if (amount < 0)
            throw new IllegalArgumentException("amount must not be negative: " + amount);
        int counted = Math.min(amount, remaining());
        return counted == 0 ? this
                : new SupplyLine<>(id, key, required, delivered + counted, choice, fluid, route, credited + counted);
    }
}
